package cl.cuadracasa.app.ui.settings

import cl.cuadracasa.app.core.NetworkChecker
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.remote.ApiHttpException
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.ArchiveHistoryPlanner
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordina el análisis, selección de año de corte y archivado histórico de `Movimientos`
 * en pestañas `Historico_<Año>`, aislando estado, caché en memoria y preflight anti-TOCTOU
 * fuera de [ConfiguracionViewModel].
 */
class ArchiveHistoryCoordinator @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val sheetsRepository: SheetsRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val syncScheduler: SyncScheduler,
    private val syncStatusRepository: SyncStatusRepository,
    private val networkChecker: NetworkChecker,
    private val reauthCoordinator: ReauthCoordinator,
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) {
    private val _state = MutableStateFlow(ArchiveHistoryUiState())
    val state: StateFlow<ArchiveHistoryUiState> = _state.asStateFlow()

    private var cachedMovimientos: List<Movimiento> = emptyList()
    private var cachedIntegrantes: List<Integrante> = emptyList()
    private var cachedPendingCount: Int = 0
    private var cachedSyncActive: Boolean = false
    private var analyzeGeneration: Long = 0L
    private var selectJob: Job? = null

    fun open(scope: CoroutineScope, emitSnackbar: (String) -> Unit) {
        val current = _state.value
        if (current.isArchiving || current.isAnalyzing) return
        if (!networkChecker.isOnline()) {
            emitSnackbar("Necesitas conexión a internet para revisar y archivar el historial.")
            return
        }
        selectJob?.cancel()
        val generation = ++analyzeGeneration
        _state.value = ArchiveHistoryUiState(isOpen = true, isAnalyzing = true)
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = {
                if (generation == analyzeGeneration) {
                    _state.update { it.copy(isAnalyzing = false) }
                }
            },
            onAuthExpired = {
                if (generation == analyzeGeneration && _state.value.isOpen) {
                    _state.value = ArchiveHistoryUiState(
                        isOpen = true,
                        isAnalyzing = false,
                        errorMessage = "Sesión expirada. Reautoriza para analizar la planilla."
                    )
                }
            }
        ) {
            if (generation != analyzeGeneration || !_state.value.isOpen) {
                return@launchWithReauthRetry
            }
            _state.value = ArchiveHistoryUiState(isOpen = true, isAnalyzing = true)
            try {
                val spreadsheetId = preferencesRepository.getSpreadsheetId()
                if (generation != analyzeGeneration || !_state.value.isOpen) {
                    return@launchWithReauthRetry
                }
                if (spreadsheetId.isNullOrBlank()) {
                    reset()
                    emitSnackbar("Vincula una planilla antes de revisar el historial.")
                    return@launchWithReauthRetry
                }
                val pendingCount = pendingMovimientoDao.countPending()
                val syncActive =
                    syncStatusRepository.syncStatus.first() == SyncStatus.SINCRONIZANDO
                val integrantes = householdConfigRepository.getConfiguracion(spreadsheetId)
                val movimientos = sheetsRepository.getMovimientos(spreadsheetId)
                if (generation != analyzeGeneration || !_state.value.isOpen) {
                    return@launchWithReauthRetry
                }

                val plan = withContext(defaultDispatcher) {
                    ArchiveHistoryPlanner.plan(
                        allMovimientos = movimientos,
                        integrantes = integrantes,
                        pendingCount = pendingCount,
                        isSyncInProgress = syncActive
                    )
                }
                if (generation != analyzeGeneration || !_state.value.isOpen) {
                    return@launchWithReauthRetry
                }

                cachedPendingCount = pendingCount
                cachedSyncActive = syncActive
                cachedIntegrantes = integrantes
                cachedMovimientos = movimientos

                _state.value = ArchiveHistoryUiState(
                    isOpen = true,
                    isAnalyzing = false,
                    plan = plan
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                if (generation != analyzeGeneration || !_state.value.isOpen) {
                    return@launchWithReauthRetry
                }
                _state.value = ArchiveHistoryUiState(
                    isOpen = true,
                    isAnalyzing = false,
                    errorMessage = formatArchiveError(
                        error = e,
                        fallback = "No se pudo analizar la planilla. Intenta nuevamente."
                    )
                )
            }
        }
    }

    fun selectCutoffYear(scope: CoroutineScope, year: Int) {
        val current = _state.value
        if (current.isArchiving || current.isAnalyzing) return
        val movimientos = cachedMovimientos
        if (movimientos.isEmpty()) return
        val integrantes = cachedIntegrantes
        val pendingCount = cachedPendingCount
        val syncActive = cachedSyncActive
        selectJob?.cancel()
        selectJob = scope.launch {
            val updatedPlan = withContext(defaultDispatcher) {
                ArchiveHistoryPlanner.plan(
                    allMovimientos = movimientos,
                    integrantes = integrantes,
                    pendingCount = pendingCount,
                    isSyncInProgress = syncActive,
                    selectedCutoffYear = year
                )
            }
            val latest = _state.value
            if (!latest.isOpen || latest.isArchiving || latest.isAnalyzing) return@launch
            _state.update { it.copy(plan = updatedPlan, errorMessage = null) }
        }
    }

    fun confirmArchive(
        scope: CoroutineScope,
        emitSnackbar: (String) -> Unit,
        onCompleted: () -> Unit = {}
    ) {
        val current = _state.value
        if (!current.isOpen || current.isAnalyzing || current.isArchiving) return
        val selectedYear = current.plan?.selectedCutoffYear ?: return
        if (!networkChecker.isOnline()) {
            emitSnackbar("Necesitas conexión a internet para archivar el historial.")
            return
        }
        _state.update { it.copy(isArchiving = true, progressStep = null, errorMessage = null) }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = {
                _state.update { it.copy(isArchiving = false, progressStep = null) }
            },
            onAuthExpired = {
                _state.update {
                    it.copy(
                        isArchiving = false,
                        progressStep = null,
                        errorMessage = "Sesión expirada. Reautoriza para archivar el historial."
                    )
                }
            }
        ) {
            _state.update {
                it.copy(isArchiving = true, progressStep = null, errorMessage = null)
            }
            try {
                val spreadsheetId = preferencesRepository.getSpreadsheetId()
                if (spreadsheetId.isNullOrBlank()) {
                    _state.update { it.copy(isArchiving = false, progressStep = null) }
                    emitSnackbar("Vincula una planilla antes de archivar el historial.")
                    return@launchWithReauthRetry
                }

                syncScheduler.cancelSync()

                // Relectura en vivo (anti-TOCTOU) antes de tocar la planilla
                val pendingCount = pendingMovimientoDao.countPending()
                val syncActive =
                    syncStatusRepository.syncStatus.first() == SyncStatus.SINCRONIZANDO
                val integrantes = householdConfigRepository.getConfiguracion(spreadsheetId)
                val allMovimientos = sheetsRepository.getMovimientos(spreadsheetId)

                cachedPendingCount = pendingCount
                cachedSyncActive = syncActive
                cachedIntegrantes = integrantes
                cachedMovimientos = allMovimientos

                selectJob?.cancel()
                val livePlan = withContext(defaultDispatcher) {
                    ArchiveHistoryPlanner.plan(
                        allMovimientos = allMovimientos,
                        integrantes = integrantes,
                        pendingCount = pendingCount,
                        isSyncInProgress = syncActive,
                        selectedCutoffYear = selectedYear
                    )
                }
                if (!livePlan.canArchive) {
                    _state.update {
                        it.copy(
                            isArchiving = false,
                            progressStep = null,
                            plan = livePlan,
                            errorMessage = "La planilla cambió antes de archivar. " +
                                "Revisa los requisitos actualizados."
                        )
                    }
                    return@launchWithReauthRetry
                }

                val result = sheetsRepository.archiveMovimientosToHistorySheet(
                    spreadsheetId = spreadsheetId,
                    targetSheetTitle = requireNotNull(livePlan.targetSheetTitle),
                    movimientosToArchive = livePlan.movimientosToArchive,
                    fetchIntegrantes = {
                        householdConfigRepository.getConfiguracion(spreadsheetId)
                    },
                    onProgress = { step ->
                        _state.update { it.copy(progressStep = step) }
                    }
                )
                reset()
                onCompleted()

                val message = when (result.deletedFromSourceCount) {
                    0 -> "Las filas ya estaban respaldadas en ${result.targetSheetTitle}."

                    1 -> "Se archivó 1 movimiento en ${result.targetSheetTitle}."

                    else -> "Se archivaron ${formatArchiveCount(result.deletedFromSourceCount)} " +
                        "movimientos en ${result.targetSheetTitle}."
                }
                emitSnackbar(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isArchiving = false,
                        progressStep = null,
                        errorMessage = formatArchiveError(
                            error = e,
                            fallback = "No se pudo completar el archivado. No se borraron " +
                                "filas sin respaldo verificado."
                        )
                    )
                }
            }
        }
    }

    fun dismiss() {
        if (_state.value.isArchiving) return
        analyzeGeneration++
        selectJob?.cancel()
        reset()
    }

    fun reset() {
        cachedMovimientos = emptyList()
        cachedIntegrantes = emptyList()
        cachedPendingCount = 0
        cachedSyncActive = false
        _state.value = ArchiveHistoryUiState()
    }

    companion object {
        internal fun formatArchiveError(error: Exception, fallback: String): String = when (error) {
            is SheetAccessDeniedException ->
                "No tienes permisos de edición o no se encontró la planilla en Google Drive."

            is RetryableApiException, is IOException ->
                "No se pudo conectar con Google Sheets. Revisa tu internet e intenta nuevamente."

            is ApiHttpException -> fallback

            is IllegalStateException -> error.message?.takeIf { it.isNotBlank() } ?: fallback

            else -> fallback
        }
    }
}
