package cl.cuadracasa.app.ui.settings

import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.RecurringExpenseRepository
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.HouseholdFullException
import cl.cuadracasa.app.data.remote.MissingEmailException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Encapsula la limpieza de estado transitorio y caché local al cambiar, quitar
 * o restablecer una casa desde Configuración.
 */
class SettingsHouseholdLocalCleaner @Inject constructor(
    private val syncScheduler: SyncScheduler,
    private val topBarStateRepository: TopBarStateRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val recurringExpenseRepository: RecurringExpenseRepository
) {
    fun clearTransientState() {
        syncScheduler.cancelSync()
        topBarStateRepository.clear()
        crossTabNavigationRepository.clear()
    }

    suspend fun clearRemovedHouseholdData(spreadsheetId: String) {
        recurringExpenseRepository.deleteByHousehold(spreadsheetId)
    }
}

data class HouseholdActionCallbacks(
    val updateState: ((ConfiguracionUiState) -> ConfiguracionUiState) -> Unit,
    val emitSnackbar: (String) -> Unit,
    val onResetArchive: () -> Unit,
    val onMembersLoaded: () -> Unit
)

/**
 * Coordina el cambio, vinculación, creación, renombrado, eliminación local
 * de casas y el borrado completo de datos de la planilla activa.
 */
class SettingsHouseholdCoordinator @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val sheetsRepository: SheetsRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientosRepository: PendingMovimientosRepository,
    private val localCleaner: SettingsHouseholdLocalCleaner,
    private val reauthCoordinator: ReauthCoordinator
) {
    fun switchHousehold(
        scope: CoroutineScope,
        state: ConfiguracionUiState,
        target: HogarOrigen,
        callbacks: HouseholdActionCallbacks
    ) {
        if (state.isSaving || target.spreadsheetId == state.activeSpreadsheetId) return
        val email = state.currentUserEmail.trim()
        val name = state.currentUserName.trim()
        if (email.isBlank()) {
            callbacks.emitSnackbar(
                "No se encontró tu correo configurado para validar esta planilla."
            )
            return
        }
        val spec = HouseholdTransitionSpec(
            authExpiredMessage = "Sesión expirada. Reautoriza para cambiar de casa.",
            successMessage = "Cambiaste a \"${target.nombre}\".",
            accessDeniedMessage = "Sin acceso a \"${target.nombre}\". Si la creó otra persona, " +
                "vuelve a vincularla desde Google Drive para autorizar el archivo.",
            missingEmailFallback = "Se requiere tu correo para acceder.",
            genericErrorFallback = "No se pudo cambiar a \"${target.nombre}\"."
        )
        executeHouseholdTransition(scope, spec, callbacks) {
            householdConfigRepository.linkExistingSpreadsheet(
                spreadsheetId = target.spreadsheetId,
                userEmail = email,
                userName = name,
                houseName = target.nombre
            )
            householdConfigRepository.getConfiguracion(target.spreadsheetId)
        }
    }

    fun linkNewHousehold(
        scope: CoroutineScope,
        state: ConfiguracionUiState,
        name: String,
        spreadsheetId: String,
        callbacks: HouseholdActionCallbacks
    ) {
        if (state.isSaving) return
        val cleanName = name.trim()
        val cleanId = ValidationUtils.extractSpreadsheetId(spreadsheetId) ?: spreadsheetId.trim()
        val email = state.currentUserEmail.trim()
        val validationError = validateLinkInputs(cleanName, cleanId, email)
        if (validationError != null) {
            callbacks.emitSnackbar(validationError)
            return
        }
        val userName = state.currentUserName.trim()
        val spec = HouseholdTransitionSpec(
            authExpiredMessage = "Sesión expirada. Reautoriza para vincular la casa.",
            successMessage = "Casa \"$cleanName\" vinculada y activada.",
            accessDeniedMessage = "No tienes acceso a esa planilla. Pide permiso de Editor y " +
                "selecciónala desde Google Drive.",
            missingEmailFallback = "Se requiere tu correo para vincular.",
            genericErrorFallback = "No se pudo vincular la planilla."
        )
        executeHouseholdTransition(scope, spec, callbacks) {
            householdConfigRepository.linkExistingSpreadsheet(
                spreadsheetId = cleanId,
                userEmail = email,
                userName = userName,
                houseName = cleanName
            )
            householdConfigRepository.getConfiguracion(cleanId)
        }
    }

    fun createNewHousehold(
        scope: CoroutineScope,
        state: ConfiguracionUiState,
        name: String,
        callbacks: HouseholdActionCallbacks
    ) {
        if (state.isSaving) return
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            callbacks.emitSnackbar("Ingresa un nombre para la nueva casa.")
            return
        }
        val email = state.currentUserEmail.trim()
        val userName = state.currentUserName.trim()
        if (email.isBlank()) {
            callbacks.emitSnackbar(
                "No se encontró tu correo configurado para crear la planilla."
            )
            return
        }
        val spec = HouseholdTransitionSpec(
            authExpiredMessage = "Sesión expirada. Reautoriza para crear la nueva casa.",
            successMessage = "Casa \"$cleanName\" creada y activada.",
            accessDeniedMessage = null,
            missingEmailFallback = "Se requiere tu correo para crear la planilla.",
            genericErrorFallback = "No se pudo crear la nueva casa."
        )
        executeHouseholdTransition(scope, spec, callbacks) {
            val result = householdConfigRepository.createHouseholdSpreadsheet(
                creatorEmail = email,
                creatorName = userName,
                additionalEmails = emptyList(),
                houseName = cleanName
            )
            householdConfigRepository.getConfiguracion(result.spreadsheetId)
        }
    }

    fun renameHousehold(
        scope: CoroutineScope,
        spreadsheetId: String,
        newName: String,
        emitSnackbar: (String) -> Unit
    ) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) {
            emitSnackbar("El nombre de la casa no puede estar vacío.")
            return
        }
        scope.launch {
            preferencesRepository.renameHousehold(spreadsheetId, cleanName)
            emitSnackbar("Nombre actualizado a \"$cleanName\".")
        }
    }

    fun removeSavedHousehold(
        scope: CoroutineScope,
        activeSpreadsheetId: String,
        spreadsheetId: String,
        emitSnackbar: (String) -> Unit
    ) {
        if (spreadsheetId == activeSpreadsheetId) {
            emitSnackbar("No puedes quitar la casa activa. Cambia primero a otra.")
            return
        }
        scope.launch {
            preferencesRepository.removeHousehold(spreadsheetId)
            localCleaner.clearRemovedHouseholdData(spreadsheetId)
            emitSnackbar(
                "Casa quitada de la lista. La planilla en Google Drive no fue eliminada."
            )
        }
    }

    fun resetAllData(
        scope: CoroutineScope,
        isSaving: Boolean,
        callbacks: HouseholdActionCallbacks,
        onCompleted: () -> Unit
    ) {
        if (isSaving) return
        callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { callbacks.updateState { it.copy(isSaving = false) } },
            onAuthExpired = {
                callbacks.emitSnackbar(
                    "Sesión expirada. Reautoriza para borrar los datos de la planilla."
                )
            }
        ) {
            callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
            localCleaner.clearTransientState()
            try {
                val spreadsheetId = preferencesRepository.getSpreadsheetId()
                if (!spreadsheetId.isNullOrBlank()) {
                    sheetsRepository.withWriteLock {
                        clearSpreadsheetIgnoringNotFound(spreadsheetId)
                    }
                }
                callbacks.onResetArchive()
                callbacks.updateState { it.copy(isSaving = false) }
                onCompleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                callbacks.updateState { it.copy(isSaving = false) }
                callbacks.emitSnackbar(
                    formatUserFacingError(e, "No se pudieron borrar los datos de la planilla.")
                )
            }
        }
    }

    private fun executeHouseholdTransition(
        scope: CoroutineScope,
        spec: HouseholdTransitionSpec,
        callbacks: HouseholdActionCallbacks,
        performTransition: suspend () -> List<Integrante>
    ) {
        callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { callbacks.updateState { it.copy(isSaving = false) } },
            onAuthExpired = { callbacks.emitSnackbar(spec.authExpiredMessage) }
        ) {
            callbacks.updateState { it.copy(isSaving = true, errorMessage = null) }
            try {
                val pendingError = validateHouseholdSwitchAllowed(
                    pendingMovimientosRepository.countPending(includeTombstones = true)
                )
                if (pendingError != null) {
                    callbacks.updateState { it.copy(isSaving = false) }
                    callbacks.emitSnackbar(pendingError)
                    return@launchWithReauthRetry
                }
                localCleaner.clearTransientState()
                callbacks.onResetArchive()
                val members = performTransition()
                callbacks.onMembersLoaded()
                callbacks.updateState {
                    it.copy(
                        integrantes = members,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                callbacks.emitSnackbar(spec.successMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                callbacks.updateState { it.copy(isSaving = false) }
                callbacks.emitSnackbar(mapTransitionError(e, spec))
            }
        }
    }

    private suspend fun clearSpreadsheetIgnoringNotFound(spreadsheetId: String) {
        try {
            householdConfigRepository.resetSpreadsheetData(spreadsheetId)
        } catch (e: SheetAccessDeniedException) {
            if (e.statusCode != 404) throw e
        }
    }

    private fun validateLinkInputs(cleanName: String, cleanId: String, email: String): String? =
        when {
            cleanName.isBlank() -> "Ingresa un nombre para identificar esta casa."

            cleanId.isBlank() || !SPREADSHEET_ID_REGEX.matches(cleanId) ->
                "Selecciona una planilla válida de Google Sheets."

            email.isBlank() ->
                "No se encontró tu correo configurado para vincular la planilla."

            else -> null
        }

    private fun mapTransitionError(error: Exception, spec: HouseholdTransitionSpec): String =
        when (error) {
            is SheetAccessDeniedException ->
                spec.accessDeniedMessage
                    ?: formatUserFacingError(error, spec.genericErrorFallback)

            is HouseholdFullException ->
                error.message ?: "La planilla alcanzó el máximo de integrantes."

            is MissingEmailException -> error.message ?: spec.missingEmailFallback

            else -> formatUserFacingError(error, spec.genericErrorFallback)
        }

    private data class HouseholdTransitionSpec(
        val authExpiredMessage: String,
        val successMessage: String,
        val accessDeniedMessage: String?,
        val missingEmailFallback: String,
        val genericErrorFallback: String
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

        internal val SPREADSHEET_ID_REGEX = Regex("^[a-zA-Z0-9_-]+$")
    }
}
