package cl.cuadracasa.app.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.ApiHttpException
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.remote.safeLogSummary
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.model.Movimiento
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class PendingBatchPlan(
    val alreadyInSheetUuids: List<String>,
    val toSendEntities: List<PendingMovimientoEntity>
)

internal sealed interface SyncStepOutcome<out T> {
    data class Success<T>(val value: T) : SyncStepOutcome<T>
    data class Terminal(val result: ListenableWorker.Result) : SyncStepOutcome<Nothing>
}

@HiltWorker
class SyncMovimientosWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val tokenRepository: TokenRepository,
    private val preferencesRepository: PreferencesRepository,
    private val syncStatusRepository: SyncStatusRepository,
    private val syncScheduler: SyncScheduler
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val spreadsheetId = preferencesRepository.getSpreadsheetId()
        if (spreadsheetId.isNullOrBlank()) {
            syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
            return Result.success()
        }

        // Si accessToken == null o falta permiso drive.file, no reintenta con backoff:
        // requiere reautorización incremental desde una Activity.
        if (tokenRepository.accessToken == null || !tokenRepository.hasDriveAccess.value) {
            Log.w(TAG, "Token o permiso drive.file ausente; marcando REQUIERE_REAUTORIZACION.")
            syncStatusRepository.setSyncStatus(SyncStatus.REQUIERE_REAUTORIZACION)
            return Result.failure()
        }

        syncStatusRepository.setSyncStatus(SyncStatus.SINCRONIZANDO)

        try {
            // 1. Leer Movimientos!A2:N una sola vez al inicio para deduplicación y recálculo final.
            val allMovimientos = when (
                val step = executeStep("lectura de Movimientos") {
                    sheetsRepository.getMovimientos(spreadsheetId).toMutableList()
                }
            ) {
                is SyncStepOutcome.Success -> step.value
                is SyncStepOutcome.Terminal -> return step.result
            }

            val existingUuids = allMovimientos
                .map { it.idUuid.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toMutableSet()

            val batchSize = if (runAttemptCount > 0) RETRY_BATCH_SIZE else INITIAL_BATCH_SIZE

            // 2. Bucle de sincronización por lotes
            while (true) {
                val batch = pendingMovimientoDao.getPendingBatch(batchSize)
                if (batch.isEmpty()) break

                val plan = planPendingBatch(batch, existingUuids)
                if (plan.alreadyInSheetUuids.isNotEmpty()) {
                    pendingMovimientoDao.deleteByUuids(plan.alreadyInSheetUuids)
                }

                if (plan.toSendEntities.isNotEmpty()) {
                    val toSendDomain = plan.toSendEntities.map { it.toDomain() }
                    when (
                        val step = executeStep("append en Movimientos") {
                            sheetsRepository.appendMovimientos(spreadsheetId, toSendDomain)
                        }
                    ) {
                        is SyncStepOutcome.Success -> Unit
                        is SyncStepOutcome.Terminal -> return step.result
                    }

                    toSendDomain.forEach { mov ->
                        existingUuids.add(mov.idUuid.trim().lowercase())
                        allMovimientos.add(mov)
                    }
                    pendingMovimientoDao.deleteByUuids(plan.toSendEntities.map { it.idUuid })
                    if (batch.size == batchSize) {
                        delay(BATCH_DELAY_MS)
                    }
                }
            }

            // 3. Recalcular y sobrescribir Liquidacion!A2:D30 (solo dentro del Worker)
            val liquidacionResult = recalculateAndWriteLiquidacion(spreadsheetId, allMovimientos)
            if (liquidacionResult != null) {
                return liquidacionResult
            }

            // 4. Siempre volver a INACTIVO antes de re-encolar para no dejar bloqueada la UI si se corta la red
            syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
            if (pendingMovimientoDao.countPending() > 0) {
                syncScheduler.enqueueSync()
            }
            return Result.success()
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
            }
            throw e
        }
    }

    private suspend fun recalculateAndWriteLiquidacion(
        spreadsheetId: String,
        allMovimientos: List<Movimiento>
    ): Result? {
        val integrantes = when (
            val step = executeStep("lectura de Configuracion") {
                householdConfigRepository.getConfiguracion(spreadsheetId)
            }
        ) {
            is SyncStepOutcome.Success -> step.value
            is SyncStepOutcome.Terminal -> return step.result
        }

        val liquidacionData = LiquidacionCalculator.calcular(
            integrantes = integrantes,
            movimientos = allMovimientos,
            onWarning = { msg -> Log.w(TAG, msg) }
        )
        val rowsA2ToD30 = LiquidacionCalculator.buildSheetRowsA2ToD30(
            data = liquidacionData,
            onWarning = { msg -> Log.w(TAG, msg) }
        )

        return when (
            val step = executeStep("actualización de Liquidacion") {
                sheetsRepository.overwriteLiquidacion(spreadsheetId, rowsA2ToD30)
            }
        ) {
            is SyncStepOutcome.Success -> null
            is SyncStepOutcome.Terminal -> step.result
        }
    }

    private suspend fun <T> executeStep(
        stepName: String,
        block: suspend () -> T
    ): SyncStepOutcome<T> = runSyncStep(
        stepName = stepName,
        runAttemptCount = runAttemptCount,
        setStatus = { syncStatusRepository.setSyncStatus(it) },
        block = block
    )

    companion object {
        private const val TAG = "SyncMovimientosWorker"
        private const val BATCH_DELAY_MS = 1_200L
        private const val INITIAL_BATCH_SIZE = 100
        private const val RETRY_BATCH_SIZE = 25
        internal const val MAX_RETRY_ATTEMPTS = 3

        internal fun shouldRetry(runAttemptCount: Int): Boolean =
            runAttemptCount < MAX_RETRY_ATTEMPTS

        internal fun planPendingBatch(
            batch: List<PendingMovimientoEntity>,
            existingUuids: Set<String>
        ): PendingBatchPlan {
            val normalizedExisting = existingUuids
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toHashSet()
            val alreadyInSheet = mutableListOf<String>()
            val toSend = mutableListOf<PendingMovimientoEntity>()
            for (entity in batch) {
                if (entity.idUuid.trim().lowercase() in normalizedExisting) {
                    alreadyInSheet.add(entity.idUuid)
                } else {
                    toSend.add(entity)
                }
            }
            return PendingBatchPlan(
                alreadyInSheetUuids = alreadyInSheet,
                toSendEntities = toSend
            )
        }

        internal suspend fun <T> runSyncStep(
            stepName: String,
            runAttemptCount: Int,
            setStatus: suspend (SyncStatus) -> Unit,
            logWarn: (String, Throwable) -> Unit = { msg, t ->
                Log.w(TAG, "$msg (${t.safeLogSummary()})")
            },
            logError: (String, Throwable) -> Unit = { msg, t ->
                Log.e(TAG, "$msg (${t.safeLogSummary()})")
            },
            block: suspend () -> T
        ): SyncStepOutcome<T> = try {
            SyncStepOutcome.Success(block())
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                setStatus(SyncStatus.INACTIVO)
            }
            throw e
        } catch (e: UnauthorizedException) {
            logWarn("401 en $stepName", e)
            setStatus(SyncStatus.REQUIERE_REAUTORIZACION)
            SyncStepOutcome.Terminal(Result.failure())
        } catch (e: RetryableApiException) {
            if (shouldRetry(runAttemptCount)) {
                logWarn(
                    "Error retryable ${e.statusCode} en $stepName (intento $runAttemptCount); reintentando.",
                    e
                )
                setStatus(SyncStatus.INACTIVO)
                SyncStepOutcome.Terminal(Result.retry())
            } else {
                logError(
                    "Error ${e.statusCode} en $stepName agotó reintentos ($runAttemptCount).",
                    e
                )
                setStatus(SyncStatus.ERROR_REINTENTAR_MANUAL)
                SyncStepOutcome.Terminal(Result.failure())
            }
        } catch (e: ApiHttpException) {
            logError("Error HTTP ${e.statusCode} en $stepName", e)
            setStatus(SyncStatus.ERROR_REINTENTAR_MANUAL)
            SyncStepOutcome.Terminal(Result.failure())
        } catch (e: Exception) {
            logError("Error inesperado en $stepName", e)
            setStatus(SyncStatus.ERROR_REINTENTAR_MANUAL)
            SyncStepOutcome.Terminal(Result.failure())
        }
    }
}
