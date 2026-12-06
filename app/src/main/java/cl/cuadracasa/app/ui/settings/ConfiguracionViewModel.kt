package cl.cuadracasa.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConfiguracionUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val enabledBankIds: Set<String> = emptySet(),
    val currentUserEmail: String = "",
    val integrantes: List<Integrante> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val canAddMoreMembers: Boolean
        get() = integrantes.size < Constants.MAX_HOUSEHOLD_MEMBERS

    val canRemoveMembers: Boolean
        get() = integrantes.size > 1
}

@HiltViewModel
class ConfiguracionViewModel @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val sheetsRepository: SheetsRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val syncScheduler: SyncScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConfiguracionUiState())
    val uiState: StateFlow<ConfiguracionUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>()
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L

    init {
        viewModelScope.launch {
            combine(
                preferencesRepository.themeModeFlow,
                preferencesRepository.dynamicColorFlow,
                preferencesRepository.userEmailFlow,
                preferencesRepository.enabledBankNotificationIdsFlow
            ) { themeMode, dynamicColor, email, enabledBankIds ->
                LocalSettingsSnapshot(
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    email = email.orEmpty(),
                    enabledBankIds = enabledBankIds
                )
            }.collect { snapshot ->
                _uiState.update {
                    it.copy(
                        themeMode = snapshot.themeMode,
                        dynamicColor = snapshot.dynamicColor,
                        currentUserEmail = snapshot.email,
                        enabledBankIds = snapshot.enabledBankIds
                    )
                }
            }
        }
    }

    fun onThemeModeSelected(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.saveThemeMode(mode)
        }
    }

    fun onDynamicColorChanged(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.saveDynamicColor(enabled)
        }
    }

    fun onBankNotificationToggled(bankId: String) {
        val currentlyEnabled = bankId in _uiState.value.enabledBankIds
        viewModelScope.launch {
            preferencesRepository.setBankNotificationEnabled(
                bankId = bankId,
                enabled = !currentlyEnabled
            )
        }
    }

    fun loadMembers(onRequireReauth: (onAuthorized: () -> Unit) -> Unit, force: Boolean = true) {
        val now = System.currentTimeMillis()
        if (!force &&
            lastLoadedAtMillis > 0L &&
            lastConfigVersion == householdConfigRepository.configVersion &&
            now - lastLoadedAtMillis < Constants.TAB_AUTO_REFRESH_TTL_MS
        ) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                _uiState.update {
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para ver los integrantes.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val members = householdConfigRepository.getConfiguracion(spreadsheetId)
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                _uiState.update {
                    it.copy(
                        integrantes = members,
                        isLoading = false,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "No se pudieron cargar los integrantes."
                    )
                }
            }
        }
    }

    fun addMember(
        email: String,
        nombre: String,
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit
    ) {
        if (_uiState.value.isSaving) return
        val cleanEmail = email.trim()
        val currentMembers = _uiState.value.integrantes

        if (!ValidationUtils.isValidEmail(cleanEmail)) {
            emitSnackbar("Ingresa un correo electrónico válido.")
            return
        }
        if (currentMembers.size >= Constants.MAX_HOUSEHOLD_MEMBERS) {
            emitSnackbar(
                "El hogar ya tiene el máximo de ${Constants.MAX_HOUSEHOLD_MEMBERS} integrantes."
            )
            return
        }
        if (currentMembers.any { it.email.equals(cleanEmail, ignoreCase = true) }) {
            emitSnackbar("Ese correo ya está registrado como integrante.")
            return
        }

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para guardar los cambios.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val result = householdConfigRepository.addMemberAndShare(
                    spreadsheetId = spreadsheetId,
                    email = cleanEmail,
                    nombre = nombre
                )
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                syncScheduler.enqueueSync()
                _uiState.update {
                    it.copy(
                        integrantes = result.integrantes,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                val message = if (result.unsharedEmails.isNotEmpty()) {
                    "Integrante agregado correctamente. Comparte el enlace de la planilla con " +
                        "${result.unsharedEmails.joinToString()}."
                } else {
                    "Integrante agregado correctamente."
                }
                _snackbarMessages.emit(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.emit("No se pudieron guardar los integrantes: ${e.message}")
            }
        }
    }

    fun updateMember(
        originalEmail: String,
        newEmail: String,
        newNombre: String,
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit
    ) {
        if (_uiState.value.isSaving) return
        val cleanNewEmail = newEmail.trim()
        val cleanNewName = newNombre.trim().ifBlank {
            ValidationUtils.localPartOfEmail(cleanNewEmail)
        }
        val currentMembers = _uiState.value.integrantes

        if (!ValidationUtils.isValidEmail(cleanNewEmail)) {
            emitSnackbar("Ingresa un correo electrónico válido.")
            return
        }
        val duplicate = currentMembers.any {
            !it.email.equals(originalEmail, ignoreCase = true) &&
                it.email.equals(cleanNewEmail, ignoreCase = true)
        }
        if (duplicate) {
            emitSnackbar("Ya existe otro integrante con ese correo.")
            return
        }

        val emailChanged = !originalEmail.equals(cleanNewEmail, ignoreCase = true)
        val selfProfile = if (originalEmail.equals(
                _uiState.value.currentUserEmail,
                ignoreCase = true
            )
        ) {
            cleanNewEmail to cleanNewName
        } else {
            null
        }

        saveMembersMutation(
            shareNewEmails = if (emailChanged) listOf(cleanNewEmail) else emptyList(),
            emailsChanged = emailChanged,
            checkUnsettledEmail = if (emailChanged) originalEmail else null,
            updatedSelfProfile = selfProfile,
            successMessage = "Integrante actualizado correctamente.",
            onRequireReauth = onRequireReauth
        ) { liveMembers ->
            val duplicateLive = liveMembers.any {
                !it.email.equals(originalEmail, ignoreCase = true) &&
                    it.email.equals(cleanNewEmail, ignoreCase = true)
            }
            require(!duplicateLive) { "Ya existe otro integrante con ese correo." }
            liveMembers.map { member ->
                if (member.email.equals(originalEmail, ignoreCase = true)) {
                    Integrante(email = cleanNewEmail, nombre = cleanNewName)
                } else {
                    member
                }
            }
        }
    }

    fun removeMember(email: String, onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        if (_uiState.value.isSaving) return
        if (_uiState.value.integrantes.size <= 1) {
            emitSnackbar("Debe quedar al menos un integrante en el hogar.")
            return
        }

        saveMembersMutation(
            shareNewEmails = emptyList(),
            emailsChanged = true,
            checkUnsettledEmail = email,
            updatedSelfProfile = null,
            successMessage = "Integrante eliminado correctamente.",
            onRequireReauth = onRequireReauth
        ) { liveMembers ->
            require(liveMembers.size > 1) {
                "Debe quedar al menos un integrante en el hogar."
            }
            liveMembers.filterNot { it.email.equals(email, ignoreCase = true) }
        }
    }

    private fun saveMembersMutation(
        shareNewEmails: List<String>,
        emailsChanged: Boolean,
        checkUnsettledEmail: String?,
        updatedSelfProfile: Pair<String, String>?,
        successMessage: String,
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
        transform: (List<Integrante>) -> List<Integrante>
    ) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para guardar los cambios.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                // Evitar descuadrar Liquidacion con pendientes locales o saldo distinto de 0
                if (checkUnsettledEmail != null) {
                    val cleanTarget = checkUnsettledEmail.trim()
                    val pendingError = validateMemberMutationAllowed(
                        pendingCount = pendingMovimientoDao.countPending(),
                        saldoNetoClp = null,
                        memberLabel = cleanTarget
                    )
                    if (pendingError != null) {
                        _uiState.update { it.copy(isSaving = false) }
                        _snackbarMessages.emit(pendingError)
                        return@launchWithReauthRetry
                    }
                    val liquidacion = sheetsRepository.getLiquidacion(spreadsheetId)
                    val saldo = liquidacion.saldos.firstOrNull {
                        it.integrante.equals(cleanTarget, ignoreCase = true)
                    }
                    val balanceError = validateMemberMutationAllowed(
                        pendingCount = 0,
                        saldoNetoClp = saldo?.saldoNetoClp,
                        memberLabel = saldo?.integrante ?: cleanTarget
                    )
                    if (balanceError != null) {
                        _uiState.update { it.copy(isSaving = false) }
                        _snackbarMessages.emit(balanceError)
                        return@launchWithReauthRetry
                    }
                }

                val result = householdConfigRepository.updateMembersLive(
                    spreadsheetId = spreadsheetId,
                    shareNewEmails = shareNewEmails,
                    transform = transform
                )
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                if (updatedSelfProfile != null) {
                    preferencesRepository.saveUserProfile(
                        email = updatedSelfProfile.first,
                        name = updatedSelfProfile.second
                    )
                }
                if (emailsChanged) {
                    syncScheduler.enqueueSync()
                }
                _uiState.update {
                    it.copy(
                        integrantes = result.integrantes,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                val message = if (result.unsharedEmails.isNotEmpty()) {
                    "$successMessage Comparte el enlace de la planilla con " +
                        "${result.unsharedEmails.joinToString()}."
                } else {
                    successMessage
                }
                _snackbarMessages.emit(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.emit("No se pudieron guardar los integrantes: ${e.message}")
            }
        }
    }

    fun resetAllData(
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
        onResetCompleted: () -> Unit
    ) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.emit(
                    "Sesión expirada. Reautoriza para borrar los datos de la planilla."
                )
            }
        ) {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            syncScheduler.cancelSync()
            try {
                val spreadsheetId = preferencesRepository.getSpreadsheetId()
                if (!spreadsheetId.isNullOrBlank()) {
                    try {
                        householdConfigRepository.resetSpreadsheetData(spreadsheetId)
                    } catch (e: SheetAccessDeniedException) {
                        if (e.statusCode != 404) throw e
                    }
                }
                _uiState.update { it.copy(isSaving = false) }
                onResetCompleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.emit(
                    "No se pudieron borrar los datos de la planilla: " +
                        (e.message ?: "Error de conexión")
                )
            }
        }
    }

    private fun emitSnackbar(message: String) {
        viewModelScope.launch {
            _snackbarMessages.emit(message)
        }
    }

    private data class LocalSettingsSnapshot(
        val themeMode: ThemeMode,
        val dynamicColor: Boolean,
        val email: String,
        val enabledBankIds: Set<String>
    )

    companion object {
        internal fun validateMemberMutationAllowed(
            pendingCount: Int,
            saldoNetoClp: Long?,
            memberLabel: String
        ): String? {
            if (pendingCount > 0) {
                return "Hay $pendingCount movimiento(s) pendiente(s) por sincronizar. " +
                    "Sincroniza antes de quitar o cambiar el correo de $memberLabel."
            }
            if (saldoNetoClp != null && abs(saldoNetoClp) > 1L) {
                val formattedSaldo = ValidationUtils.formatClp(saldoNetoClp)
                return "No se puede quitar ni cambiar el correo de $memberLabel " +
                    "porque tiene un saldo pendiente de $formattedSaldo."
            }
            return null
        }
    }
}
