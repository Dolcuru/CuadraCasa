package cl.cuadracasa.app.ui.settings

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Valida que no existan movimientos pendientes ni saldo abierto antes de eliminar
 * o cambiar el correo de un integrante de la planilla.
 */
class MemberSettlementValidator @Inject constructor(
    private val pendingMovimientosRepository: PendingMovimientosRepository,
    private val sheetsRepository: SheetsRepository,
    @param:DefaultDispatcher
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    suspend fun checkCanMutateMember(
        spreadsheetId: String,
        targetEmail: String,
        currentMembers: List<Integrante>
    ): String? {
        val cleanTarget = targetEmail.trim()
        val pendingError = validateMemberMutationAllowed(
            pendingCount = pendingMovimientosRepository.countPending(includeTombstones = true),
            saldoNetoClp = null,
            memberLabel = cleanTarget
        )
        if (pendingError != null) return pendingError

        // Recalcular en vivo desde Movimientos para no depender de un saldo ±$1 obsoleto
        // persistido en Liquidacion desde versiones anteriores.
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
        return validateMemberMutationAllowed(
            pendingCount = 0,
            saldoNetoClp = saldo?.saldoNetoClp,
            memberLabel = saldo?.integrante ?: cleanTarget
        )
    }

    companion object {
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
    }
}

data class MembersActionCallbacks(
    val updateState: ((ConfiguracionUiState) -> ConfiguracionUiState) -> Unit,
    val emitSnackbar: (String) -> Unit
)

data class MemberUpdateRequest(
    val originalEmail: String,
    val newEmail: String,
    val newNombre: String
)

/**
 * Coordina la carga, incorporación, edición y eliminación de integrantes del hogar
 * manteniendo frescura mediante [RefreshGate] y seguridad ante descuadres de liquidación.
 */
class SettingsMembersCoordinator @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val settlementValidator: MemberSettlementValidator,
    private val syncScheduler: SyncScheduler,
    private val reauthCoordinator: ReauthCoordinator
) {
    private val refreshGate = RefreshGate()

    fun markLoaded() {
        refreshGate.markLoaded(householdConfigRepository.configVersion)
    }

    fun loadMembers(
        scope: CoroutineScope,
        force: Boolean,
        updateState: ((ConfiguracionUiState) -> ConfiguracionUiState) -> Unit
    ) {
        if (!force && refreshGate.isFresh(householdConfigRepository.configVersion)) {
            return
        }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { updateState { it.copy(isLoading = false) } },
            onAuthExpired = {
                updateState {
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para ver los integrantes.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            updateState { it.copy(isLoading = true, errorMessage = null) }
            try {
                val members = householdConfigRepository.getConfiguracion(spreadsheetId)
                markLoaded()
                updateState {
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
                updateState {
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

    fun addMember(
        scope: CoroutineScope,
        state: ConfiguracionUiState,
        email: String,
        nombre: String,
        callbacks: MembersActionCallbacks
    ) {
        if (state.isSaving) return
        val cleanEmail = email.trim()
        val validationError = validateNewMember(cleanEmail, state.integrantes)
        if (validationError != null) {
            callbacks.emitSnackbar(validationError)
            return
        }
        callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { callbacks.updateState { it.copy(isSaving = false) } },
            onAuthExpired = {
                callbacks.emitSnackbar("Sesión expirada. Reautoriza para guardar los cambios.")
            }
        ) {
            executeAddMember(cleanEmail, nombre, callbacks)
        }
    }

    fun updateMember(
        scope: CoroutineScope,
        state: ConfiguracionUiState,
        request: MemberUpdateRequest,
        callbacks: MembersActionCallbacks
    ) {
        if (state.isSaving) return
        val originalEmail = request.originalEmail
        val cleanNewEmail = request.newEmail.trim()
        val cleanNewName = request.newNombre.trim().ifBlank {
            ValidationUtils.localPartOfEmail(cleanNewEmail)
        }
        val validationError = validateUpdatedMember(
            originalEmail = originalEmail,
            cleanNewEmail = cleanNewEmail,
            currentMembers = state.integrantes
        )
        if (validationError != null) {
            callbacks.emitSnackbar(validationError)
            return
        }

        val emailChanged = !originalEmail.equals(cleanNewEmail, ignoreCase = true)
        val selfProfile = if (originalEmail.equals(state.currentUserEmail, ignoreCase = true)) {
            cleanNewEmail to cleanNewName
        } else {
            null
        }
        val spec = MemberMutationSpec(
            shareNewEmails = if (emailChanged) listOf(cleanNewEmail) else emptyList(),
            emailsChanged = emailChanged,
            checkUnsettledEmail = if (emailChanged) originalEmail else null,
            updatedSelfProfile = selfProfile,
            successMessage = "Integrante actualizado correctamente."
        )
        saveMembersMutation(scope, spec, callbacks) { liveMembers ->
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

    fun removeMember(
        scope: CoroutineScope,
        state: ConfiguracionUiState,
        email: String,
        callbacks: MembersActionCallbacks
    ) {
        if (state.isSaving) return
        if (state.integrantes.size <= 1) {
            callbacks.emitSnackbar("Debe quedar al menos un integrante en el hogar.")
            return
        }
        val spec = MemberMutationSpec(
            shareNewEmails = emptyList(),
            emailsChanged = true,
            checkUnsettledEmail = email,
            updatedSelfProfile = null,
            successMessage = "Integrante eliminado correctamente."
        )
        saveMembersMutation(scope, spec, callbacks) { liveMembers ->
            require(liveMembers.size > 1) {
                "Debe quedar al menos un integrante en el hogar."
            }
            liveMembers.filterNot { it.email.equals(email, ignoreCase = true) }
        }
    }

    private suspend fun executeAddMember(
        cleanEmail: String,
        nombre: String,
        callbacks: MembersActionCallbacks
    ) {
        val spreadsheetId = preferencesRepository.getSpreadsheetId()
        if (spreadsheetId == null) {
            callbacks.updateState { it.copy(isSaving = false) }
            return
        }
        callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
        try {
            val result = householdConfigRepository.addMemberAndShare(
                spreadsheetId = spreadsheetId,
                email = cleanEmail,
                nombre = nombre
            )
            markLoaded()
            syncScheduler.enqueueSync()
            callbacks.updateState {
                it.copy(
                    integrantes = result.integrantes,
                    isSaving = false,
                    errorMessage = null
                )
            }
            callbacks.emitSnackbar(
                formatShareFeedback("Integrante agregado correctamente.", result.unsharedEmails)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            callbacks.updateState { it.copy(isSaving = false) }
            callbacks.emitSnackbar(
                formatUserFacingError(e, "No se pudieron guardar los integrantes.")
            )
        }
    }

    private fun saveMembersMutation(
        scope: CoroutineScope,
        spec: MemberMutationSpec,
        callbacks: MembersActionCallbacks,
        transform: (List<Integrante>) -> List<Integrante>
    ) {
        callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { callbacks.updateState { it.copy(isSaving = false) } },
            onAuthExpired = {
                callbacks.emitSnackbar("Sesión expirada. Reautoriza para guardar los cambios.")
            }
        ) {
            executeMembersMutation(spec, callbacks, transform)
        }
    }

    private suspend fun executeMembersMutation(
        spec: MemberMutationSpec,
        callbacks: MembersActionCallbacks,
        transform: (List<Integrante>) -> List<Integrante>
    ) {
        val spreadsheetId = preferencesRepository.getSpreadsheetId()
        if (spreadsheetId == null) {
            callbacks.updateState { it.copy(isSaving = false) }
            return
        }
        callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
        try {
            if (spec.checkUnsettledEmail != null) {
                val currentMembers = householdConfigRepository.getConfiguracion(spreadsheetId)
                val blockingError = settlementValidator.checkCanMutateMember(
                    spreadsheetId = spreadsheetId,
                    targetEmail = spec.checkUnsettledEmail,
                    currentMembers = currentMembers
                )
                if (blockingError != null) {
                    callbacks.updateState { it.copy(isSaving = false) }
                    callbacks.emitSnackbar(blockingError)
                    return
                }
            }
            val result = householdConfigRepository.updateMembersLive(
                spreadsheetId = spreadsheetId,
                shareNewEmails = spec.shareNewEmails,
                transform = transform
            )
            markLoaded()
            spec.updatedSelfProfile?.let { (email, name) ->
                preferencesRepository.saveUserProfile(email = email, name = name)
            }
            if (spec.emailsChanged) {
                syncScheduler.enqueueSync()
            }
            callbacks.updateState {
                it.copy(
                    integrantes = result.integrantes,
                    isSaving = false,
                    errorMessage = null
                )
            }
            callbacks.emitSnackbar(
                formatShareFeedback(spec.successMessage, result.unsharedEmails)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            callbacks.updateState { it.copy(isSaving = false) }
            callbacks.emitSnackbar(
                formatUserFacingError(e, "No se pudieron guardar los integrantes.")
            )
        }
    }

    private fun validateNewMember(cleanEmail: String, currentMembers: List<Integrante>): String? =
        when {
            !ValidationUtils.isValidEmail(cleanEmail) ->
                "Ingresa un correo electrónico válido."

            currentMembers.size >= Constants.MAX_HOUSEHOLD_MEMBERS ->
                "El hogar ya tiene el máximo de ${Constants.MAX_HOUSEHOLD_MEMBERS} integrantes."

            currentMembers.any { it.email.equals(cleanEmail, ignoreCase = true) } ->
                "Ese correo ya está registrado como integrante."

            else -> null
        }

    private fun validateUpdatedMember(
        originalEmail: String,
        cleanNewEmail: String,
        currentMembers: List<Integrante>
    ): String? {
        if (!ValidationUtils.isValidEmail(cleanNewEmail)) {
            return "Ingresa un correo electrónico válido."
        }
        val duplicate = currentMembers.any {
            !it.email.equals(originalEmail, ignoreCase = true) &&
                it.email.equals(cleanNewEmail, ignoreCase = true)
        }
        return if (duplicate) "Ya existe otro integrante con ese correo." else null
    }

    private fun formatShareFeedback(baseMessage: String, unsharedEmails: List<String>): String =
        if (unsharedEmails.isNotEmpty()) {
            "$baseMessage Comparte el enlace de la planilla con ${unsharedEmails.joinToString()}."
        } else {
            baseMessage
        }

    private data class MemberMutationSpec(
        val shareNewEmails: List<String>,
        val emailsChanged: Boolean,
        val checkUnsettledEmail: String?,
        val updatedSelfProfile: Pair<String, String>?,
        val successMessage: String
    )
}
