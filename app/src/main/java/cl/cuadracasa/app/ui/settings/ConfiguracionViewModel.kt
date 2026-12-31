package cl.cuadracasa.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseDao
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.HouseholdFullException
import cl.cuadracasa.app.data.remote.MissingEmailException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.ArchivePlan
import cl.cuadracasa.app.domain.logic.ArchiveProgressStep
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.domain.model.BalancePersonalSection
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.PresupuestoSection
import cl.cuadracasa.app.domain.model.ResumenSection
import cl.cuadracasa.app.domain.model.SaldosSection
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ArchiveHistoryUiState(
    val isOpen: Boolean = false,
    val isAnalyzing: Boolean = false,
    val isArchiving: Boolean = false,
    val progressStep: ArchiveProgressStep? = null,
    val plan: ArchivePlan? = null,
    val errorMessage: String? = null
)

data class ConfiguracionUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appTheme: AppThemeOption = AppThemeOption.Default,
    val analyticsEnabled: Boolean = false,
    val layoutConfig: AppLayoutConfig = AppLayoutConfig.Default,
    val enabledBankIds: Set<String> = emptySet(),
    val currentUserEmail: String = "",
    val currentUserName: String = "",
    val activeSpreadsheetId: String = "",
    val savedHouseholds: List<HogarOrigen> = emptyList(),
    val integrantes: List<Integrante> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val archiveState: ArchiveHistoryUiState = ArchiveHistoryUiState()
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
    private val recurringExpenseDao: RecurringExpenseDao,
    private val syncScheduler: SyncScheduler,
    private val topBarStateRepository: TopBarStateRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val analyticsTracker: AnalyticsTracker,
    private val reauthCoordinator: ReauthCoordinator,
    private val archiveHistoryCoordinator: ArchiveHistoryCoordinator,
    @param:DefaultDispatcher
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConfiguracionUiState())
    val uiState: StateFlow<ConfiguracionUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val refreshGate = RefreshGate()

    init {
        viewModelScope.launch {
            archiveHistoryCoordinator.state.collect { archiveState ->
                _uiState.update { it.copy(archiveState = archiveState) }
            }
        }
        viewModelScope.launch {
            val prefsFlow = combine(
                preferencesRepository.themeModeFlow,
                preferencesRepository.appThemeFlow,
                preferencesRepository.userEmailFlow,
                preferencesRepository.userNameFlow,
                preferencesRepository.enabledBankNotificationIdsFlow
            ) { themeMode, appTheme, email, name, enabledBankIds ->
                LocalSettingsSnapshot(
                    themeMode = themeMode,
                    appTheme = appTheme,
                    email = email.orEmpty(),
                    name = name.orEmpty(),
                    enabledBankIds = enabledBankIds
                )
            }
            combine(
                prefsFlow,
                preferencesRepository.spreadsheetIdFlow,
                preferencesRepository.savedHouseholdsFlow,
                preferencesRepository.layoutConfigFlow,
                preferencesRepository.analyticsEnabledFlow
            ) { snapshot, activeSpreadsheetId, savedHouseholds, layoutConfig, analyticsEnabled ->
                SettingsCombinedSnapshot(
                    local = snapshot,
                    activeSpreadsheetId = activeSpreadsheetId.orEmpty(),
                    savedHouseholds = savedHouseholds,
                    layoutConfig = layoutConfig,
                    analyticsEnabled = analyticsEnabled
                )
            }.collect { combined ->
                _uiState.update {
                    it.copy(
                        themeMode = combined.local.themeMode,
                        appTheme = combined.local.appTheme,
                        analyticsEnabled = combined.analyticsEnabled,
                        layoutConfig = combined.layoutConfig,
                        currentUserEmail = combined.local.email,
                        currentUserName = combined.local.name,
                        enabledBankIds = combined.local.enabledBankIds,
                        activeSpreadsheetId = combined.activeSpreadsheetId,
                        savedHouseholds = combined.savedHouseholds
                    )
                }
            }
        }
    }

    fun switchHousehold(target: HogarOrigen) {
        if (_uiState.value.isSaving) return
        if (target.spreadsheetId == _uiState.value.activeSpreadsheetId) return
        val email = _uiState.value.currentUserEmail.trim()
        val name = _uiState.value.currentUserName.trim()
        if (email.isBlank()) {
            emitSnackbar("No se encontró tu correo configurado para validar esta planilla.")
            return
        }

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para cambiar de casa.")
            }
        ) {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val pendingError = validateHouseholdSwitchAllowed(
                    pendingMovimientoDao.countPending()
                )
                if (pendingError != null) {
                    _uiState.update { it.copy(isSaving = false) }
                    _snackbarMessages.trySend(pendingError)
                    return@launchWithReauthRetry
                }

                syncScheduler.cancelSync()
                topBarStateRepository.clear()
                crossTabNavigationRepository.clear()
                archiveHistoryCoordinator.reset()
                householdConfigRepository.linkExistingSpreadsheet(
                    spreadsheetId = target.spreadsheetId,
                    userEmail = email,
                    userName = name,
                    houseName = target.nombre
                )
                val members = householdConfigRepository.getConfiguracion(target.spreadsheetId)
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                _uiState.update {
                    it.copy(
                        integrantes = members,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.trySend("Cambiaste a \"${target.nombre}\".")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (_: SheetAccessDeniedException) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    "Sin acceso a \"${target.nombre}\". Si la creó otra persona, " +
                        "vuelve a vincularla desde Google Drive para autorizar el archivo."
                )
            } catch (e: HouseholdFullException) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    e.message ?: "La planilla alcanzó el máximo de integrantes."
                )
            } catch (e: MissingEmailException) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(e.message ?: "Se requiere tu correo para acceder.")
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo cambiar a \"${target.nombre}\".")
                )
            }
        }
    }

    fun linkNewHousehold(name: String, spreadsheetId: String) {
        if (_uiState.value.isSaving) return
        val cleanName = name.trim()
        val cleanId = ValidationUtils.extractSpreadsheetId(spreadsheetId) ?: spreadsheetId.trim()
        if (cleanName.isBlank()) {
            emitSnackbar("Ingresa un nombre para identificar esta casa.")
            return
        }
        if (cleanId.isBlank() || !SPREADSHEET_ID_REGEX.matches(cleanId)) {
            emitSnackbar("Selecciona una planilla válida de Google Sheets.")
            return
        }
        val email = _uiState.value.currentUserEmail.trim()
        val userName = _uiState.value.currentUserName.trim()
        if (email.isBlank()) {
            emitSnackbar("No se encontró tu correo configurado para vincular la planilla.")
            return
        }

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para vincular la casa.")
            }
        ) {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val pendingError = validateHouseholdSwitchAllowed(
                    pendingMovimientoDao.countPending()
                )
                if (pendingError != null) {
                    _uiState.update { it.copy(isSaving = false) }
                    _snackbarMessages.trySend(pendingError)
                    return@launchWithReauthRetry
                }

                syncScheduler.cancelSync()
                topBarStateRepository.clear()
                crossTabNavigationRepository.clear()
                archiveHistoryCoordinator.reset()
                householdConfigRepository.linkExistingSpreadsheet(
                    spreadsheetId = cleanId,
                    userEmail = email,
                    userName = userName,
                    houseName = cleanName
                )
                val members = householdConfigRepository.getConfiguracion(cleanId)
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                _uiState.update {
                    it.copy(
                        integrantes = members,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.trySend("Casa \"$cleanName\" vinculada y activada.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (_: SheetAccessDeniedException) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    "No tienes acceso a esa planilla. Pide permiso de Editor y " +
                        "selecciónala desde Google Drive."
                )
            } catch (e: HouseholdFullException) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    e.message ?: "La planilla alcanzó el máximo de integrantes."
                )
            } catch (e: MissingEmailException) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(e.message ?: "Se requiere tu correo para vincular.")
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo vincular la planilla.")
                )
            }
        }
    }

    fun createNewHousehold(name: String) {
        if (_uiState.value.isSaving) return
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            emitSnackbar("Ingresa un nombre para la nueva casa.")
            return
        }
        val email = _uiState.value.currentUserEmail.trim()
        val userName = _uiState.value.currentUserName.trim()
        if (email.isBlank()) {
            emitSnackbar("No se encontró tu correo configurado para crear la planilla.")
            return
        }

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para crear la nueva casa.")
            }
        ) {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val pendingError = validateHouseholdSwitchAllowed(
                    pendingMovimientoDao.countPending()
                )
                if (pendingError != null) {
                    _uiState.update { it.copy(isSaving = false) }
                    _snackbarMessages.trySend(pendingError)
                    return@launchWithReauthRetry
                }

                syncScheduler.cancelSync()
                topBarStateRepository.clear()
                crossTabNavigationRepository.clear()
                archiveHistoryCoordinator.reset()
                val result = householdConfigRepository.createHouseholdSpreadsheet(
                    creatorEmail = email,
                    creatorName = userName,
                    additionalEmails = emptyList(),
                    houseName = cleanName
                )
                val members = householdConfigRepository.getConfiguracion(result.spreadsheetId)
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                _uiState.update {
                    it.copy(
                        integrantes = members,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.trySend("Casa \"$cleanName\" creada y activada.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: MissingEmailException) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    e.message ?: "Se requiere tu correo para crear la planilla."
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo crear la nueva casa.")
                )
            }
        }
    }

    fun renameHousehold(spreadsheetId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) {
            emitSnackbar("El nombre de la casa no puede estar vacío.")
            return
        }
        viewModelScope.launch {
            preferencesRepository.renameHousehold(spreadsheetId, cleanName)
            _snackbarMessages.trySend("Nombre actualizado a \"$cleanName\".")
        }
    }

    fun removeSavedHousehold(spreadsheetId: String) {
        if (spreadsheetId == _uiState.value.activeSpreadsheetId) {
            emitSnackbar("No puedes quitar la casa activa. Cambia primero a otra.")
            return
        }
        viewModelScope.launch {
            preferencesRepository.removeHousehold(spreadsheetId)
            recurringExpenseDao.deleteByHousehold(spreadsheetId)
            _snackbarMessages.trySend(
                "Casa quitada de la lista. La planilla en Google Drive no fue eliminada."
            )
        }
    }

    fun onThemeModeSelected(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.saveThemeMode(mode)
        }
    }

    fun onAppThemeSelected(option: AppThemeOption) {
        viewModelScope.launch {
            preferencesRepository.saveAppTheme(option)
        }
    }

    fun onStartTabSelected(tab: AppNavTab) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig { it.copy(startTab = tab) }
        }
    }

    fun onToggleTabInBar(tab: AppNavTab) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig { it.toggleTabInBar(tab) }
        }
    }

    fun onMoveTab(tab: AppNavTab, delta: Int) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig { it.moveTabWithinGroup(tab, delta) }
        }
    }

    fun onMoveResumenSection(section: ResumenSection, delta: Int) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(resumenSections = it.resumenSections.move(section, delta))
            }
        }
    }

    fun onToggleResumenSection(section: ResumenSection) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(resumenSections = it.resumenSections.toggleVisibility(section))
            }
        }
    }

    fun onMoveSaldosSection(section: SaldosSection, delta: Int) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(saldosSections = it.saldosSections.move(section, delta))
            }
        }
    }

    fun onToggleSaldosSection(section: SaldosSection) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(saldosSections = it.saldosSections.toggleVisibility(section))
            }
        }
    }

    fun onMovePresupuestoSection(section: PresupuestoSection, delta: Int) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(presupuestoSections = it.presupuestoSections.move(section, delta))
            }
        }
    }

    fun onTogglePresupuestoSection(section: PresupuestoSection) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(presupuestoSections = it.presupuestoSections.toggleVisibility(section))
            }
        }
    }

    fun onMoveBalancePersonalSection(section: BalancePersonalSection, delta: Int) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(
                    balancePersonalSections = it.balancePersonalSections.move(section, delta)
                )
            }
        }
    }

    fun onToggleBalancePersonalSection(section: BalancePersonalSection) {
        viewModelScope.launch {
            preferencesRepository.updateLayoutConfig {
                it.copy(
                    balancePersonalSections = it.balancePersonalSections.toggleVisibility(section)
                )
            }
        }
    }

    fun onResetLayoutConfig() {
        viewModelScope.launch {
            preferencesRepository.resetLayoutConfig()
            _snackbarMessages.trySend("Personalización restaurada al orden predeterminado.")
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

    fun onNotificationsOptInEnabled() {
        analyticsTracker.logNotificationsOptInEnabled()
    }

    fun onAnalyticsEnabledChanged(enabled: Boolean) {
        analyticsTracker.setCollectionEnabled(enabled)
        viewModelScope.launch {
            preferencesRepository.saveAnalyticsEnabled(enabled)
        }
    }

    fun loadMembers(force: Boolean = true) {
        if (!force && refreshGate.isFresh(householdConfigRepository.configVersion)) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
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
                refreshGate.markLoaded(householdConfigRepository.configVersion)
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
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "No se pudieron cargar los integrantes."
                        )
                    )
                }
            }
        }
    }

    fun addMember(email: String, nombre: String) {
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
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para guardar los cambios.")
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
                refreshGate.markLoaded(householdConfigRepository.configVersion)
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
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudieron guardar los integrantes.")
                )
            }
        }
    }

    fun updateMember(originalEmail: String, newEmail: String, newNombre: String) {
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
            successMessage = "Integrante actualizado correctamente."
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

    fun removeMember(email: String) {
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
            successMessage = "Integrante eliminado correctamente."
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
        transform: (List<Integrante>) -> List<Integrante>
    ) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para guardar los cambios.")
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
                        _snackbarMessages.trySend(pendingError)
                        return@launchWithReauthRetry
                    }
                    // Recalcular en vivo desde Movimientos para no depender de un saldo ±$1 obsoleto
                    // persistido en Liquidacion desde versiones anteriores.
                    val currentMembers = householdConfigRepository.getConfiguracion(spreadsheetId)
                    val movimientos = sheetsRepository.getMovimientos(spreadsheetId)
                    val liquidacion = withContext(defaultDispatcher) {
                        LiquidacionCalculator.calcular(
                            integrantes = currentMembers,
                            movimientos = movimientos
                        )
                    }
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
                        _snackbarMessages.trySend(balanceError)
                        return@launchWithReauthRetry
                    }
                }

                val result = householdConfigRepository.updateMembersLive(
                    spreadsheetId = spreadsheetId,
                    shareNewEmails = shareNewEmails,
                    transform = transform
                )
                refreshGate.markLoaded(householdConfigRepository.configVersion)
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
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudieron guardar los integrantes.")
                )
            }
        }
    }

    fun resetAllData(onResetCompleted: () -> Unit) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend(
                    "Sesión expirada. Reautoriza para borrar los datos de la planilla."
                )
            }
        ) {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            syncScheduler.cancelSync()
            topBarStateRepository.clear()
            crossTabNavigationRepository.clear()
            try {
                val spreadsheetId = preferencesRepository.getSpreadsheetId()
                if (!spreadsheetId.isNullOrBlank()) {
                    sheetsRepository.withWriteLock {
                        try {
                            householdConfigRepository.resetSpreadsheetData(spreadsheetId)
                        } catch (e: SheetAccessDeniedException) {
                            if (e.statusCode != 404) throw e
                        }
                    }
                }
                archiveHistoryCoordinator.reset()
                _uiState.update { it.copy(isSaving = false) }
                onResetCompleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudieron borrar los datos de la planilla.")
                )
            }
        }
    }

    fun openArchiveHistory() {
        archiveHistoryCoordinator.open(
            scope = viewModelScope,
            emitSnackbar = ::emitSnackbar
        )
    }

    fun onSelectArchiveCutoffYear(year: Int) {
        archiveHistoryCoordinator.selectCutoffYear(
            scope = viewModelScope,
            year = year
        )
    }

    fun confirmArchiveHistory(onCompleted: () -> Unit = {}) {
        archiveHistoryCoordinator.confirmArchive(
            scope = viewModelScope,
            emitSnackbar = ::emitSnackbar,
            onCompleted = onCompleted
        )
    }

    fun dismissArchiveHistory() {
        archiveHistoryCoordinator.dismiss()
    }

    private fun emitSnackbar(message: String) {
        _snackbarMessages.trySend(message)
    }

    private data class LocalSettingsSnapshot(
        val themeMode: ThemeMode,
        val appTheme: AppThemeOption,
        val email: String,
        val name: String,
        val enabledBankIds: Set<String>
    )

    private data class SettingsCombinedSnapshot(
        val local: LocalSettingsSnapshot,
        val activeSpreadsheetId: String,
        val savedHouseholds: List<HogarOrigen>,
        val layoutConfig: AppLayoutConfig,
        val analyticsEnabled: Boolean
    )

    companion object {
        internal fun validateHouseholdSwitchAllowed(pendingCount: Int): String? {
            if (pendingCount > 0) {
                val pendingLabel = if (pendingCount == 1) {
                    "1 movimiento pendiente"
                } else {
                    "$pendingCount movimientos pendientes"
                }
                return "Tienes $pendingLabel por sincronizar. " +
                    "Sincroniza antes de cambiar de casa."
            }
            return null
        }

        internal fun validateMemberMutationAllowed(
            pendingCount: Int,
            saldoNetoClp: Long?,
            memberLabel: String
        ): String? {
            if (pendingCount > 0) {
                val pendingLabel = if (pendingCount == 1) {
                    "1 movimiento pendiente"
                } else {
                    "$pendingCount movimientos pendientes"
                }
                return "Hay $pendingLabel por sincronizar. " +
                    "Sincroniza antes de quitar o cambiar el correo de $memberLabel."
            }
            if (saldoNetoClp != null && saldoNetoClp != 0L) {
                val formattedSaldo = ValidationUtils.formatClp(saldoNetoClp)
                return "No se puede quitar ni cambiar el correo de $memberLabel " +
                    "porque tiene un saldo pendiente de $formattedSaldo."
            }
            return null
        }

        internal val SPREADSHEET_ID_REGEX = Regex("^[a-zA-Z0-9_-]+$")
    }
}
