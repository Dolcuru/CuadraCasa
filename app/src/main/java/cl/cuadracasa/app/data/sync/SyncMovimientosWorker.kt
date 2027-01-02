package cl.cuadracasa.app.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.auth.SilentAuthResult
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.ApiHttpException
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.MovimientoNotFoundException
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.remote.safeLogSummary
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.widget.CuadraCasaWidgetSnapshot
import cl.cuadracasa.app.widget.CuadraCasaWidgetUpdater
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal data class PendingBatchPlan(
    val alreadyInSheetUuids: List<String>,
    val toSendEntities: List<PendingMovimientoEntity>,
    val unchangedInSheetEntities: List<PendingMovimientoEntity> = emptyList(),
    val modifiedInSheetEntities: List<PendingMovimientoEntity> = emptyList(),
    val deletedPendingEntities: List<PendingMovimientoEntity> = emptyList()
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
    private val googleAuthManager: GoogleAuthManager,
    private val tokenRepository: TokenRepository,
    private val preferencesRepository: PreferencesRepository,
    private val syncStatusRepository: SyncStatusRepository,
    private val syncScheduler: SyncScheduler,
    private val widgetUpdater: CuadraCasaWidgetUpdater
) : CoroutineWorker(appContext, params) {

    private var hasRetriedAfter401ClearInRun: Boolean = false

    override suspend fun doWork(): Result {
        val spreadsheetId = preferencesRepository.getSpreadsheetId()
        if (spreadsheetId.isNullOrBlank()) {
            syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
            return Result.success()
        }

        // Si el proceso se reinició (p. ej. tras actualizar la app), intenta recuperar un token
        // silenciosamente vía Google Play Services antes de pedir reautorización interactiva.
        // No se marca hasRetriedAfter401ClearInRun aquí para permitir un reintento tras
        // clearCachedToken si Play Services devolvió un token expirado desde su caché local.
        if (tokenRepository.accessToken == null || !tokenRepository.hasDriveAccess.value) {
            val silentOutcome = googleAuthManager.requestSilentAuthorization(
                context = applicationContext,
                mode = AuthScopeMode.DRIVE_FILE,
                accountEmail = preferencesRepository.getUserEmail()
            )
            when (val resolution = resolveMissingTokenOutcome(silentOutcome, runAttemptCount)) {
                is MissingTokenResolution.TokenRestored -> {
                    tokenRepository.setAccessToken(
                        token = resolution.accessToken,
                        hasDriveAccess = true
                    )
                }

                is MissingTokenResolution.Terminal -> {
                    Log.w(TAG, resolution.logMessage)
                    syncStatusRepository.setSyncStatus(resolution.syncStatus)
                    return resolution.workerResult
                }
            }
        }

        syncStatusRepository.setSyncStatus(SyncStatus.SINCRONIZANDO)

        try {
            val terminalResult = sheetsRepository.withWriteLock {
                // 1. Leer Movimientos!A2:N una sola vez al inicio para deduplicación y recálculo final.
                val allMovimientos = when (
                    val step = executeStep("lectura de Movimientos") {
                        sheetsRepository.getMovimientos(spreadsheetId).toMutableList()
                    }
                ) {
                    is SyncStepOutcome.Success -> step.value
                    is SyncStepOutcome.Terminal -> return@withWriteLock step.result
                }

                val existingByUuid = LinkedHashMap<String, Movimiento>(allMovimientos.size)
                for (mov in allMovimientos) {
                    val key = mov.idUuid.trim().lowercase(Locale.ROOT)
                    if (key.isNotBlank()) {
                        existingByUuid[key] = mov
                    }
                }

                val batchSize = if (runAttemptCount > 0) RETRY_BATCH_SIZE else INITIAL_BATCH_SIZE

                // 2. Bucle de sincronización por lotes
                while (true) {
                    val batch = pendingMovimientoDao.getSyncBatch(batchSize)
                    if (batch.isEmpty()) break

                    val plan = planPendingBatchWithRemote(batch, existingByUuid)
                    for (tombstone in plan.deletedPendingEntities) {
                        val outcome = processTombstone(
                            spreadsheetId = spreadsheetId,
                            idUuid = tombstone.idUuid,
                            deleteTombstoneLocally = true,
                            existingByUuid = existingByUuid,
                            allMovimientos = allMovimientos
                        )
                        if (outcome != null) return@withWriteLock outcome
                    }

                    for (unchanged in plan.unchangedInSheetEntities) {
                        deletePendingIfUnchanged(unchanged)
                    }

                    for (modified in plan.modifiedInSheetEntities) {
                        val outcome = propagateInFlightUpdate(
                            spreadsheetId = spreadsheetId,
                            latest = modified,
                            existingByUuid = existingByUuid,
                            allMovimientos = allMovimientos
                        )
                        if (outcome != null) return@withWriteLock outcome
                    }

                    if (plan.toSendEntities.isNotEmpty()) {
                        val toSendDomain = plan.toSendEntities.map { it.toDomain() }
                        when (
                            val step = executeStep("append en Movimientos") {
                                sheetsRepository.appendMovimientos(spreadsheetId, toSendDomain)
                            }
                        ) {
                            is SyncStepOutcome.Success -> Unit
                            is SyncStepOutcome.Terminal -> return@withWriteLock step.result
                        }

                        toSendDomain.forEach { mov ->
                            val key = mov.idUuid.trim().lowercase(Locale.ROOT)
                            if (key.isNotBlank()) {
                                existingByUuid[key] = mov
                            }
                            allMovimientos.add(mov)
                        }

                        // Primero limpia todos los hermanos no modificados para no re-procesarlos
                        // si falla una propagación de edición en vuelo.
                        val editedInFlightUuids = mutableListOf<String>()
                        for (entity in plan.toSendEntities) {
                            if (deletePendingIfUnchanged(entity) == 0) {
                                editedInFlightUuids.add(entity.idUuid)
                            }
                        }

                        for (editedUuid in editedInFlightUuids) {
                            val latest = pendingMovimientoDao.getByUuid(editedUuid)
                            if (latest == null || latest.isDeletedPending) {
                                // El usuario eliminó el pendiente mientras se subía: borra la fila remota
                                // y limpia el tombstone local solo tras confirmación remota.
                                val outcome = processTombstone(
                                    spreadsheetId = spreadsheetId,
                                    idUuid = editedUuid,
                                    deleteTombstoneLocally = latest != null,
                                    existingByUuid = existingByUuid,
                                    allMovimientos = allMovimientos
                                )
                                if (outcome != null) return@withWriteLock outcome
                                continue
                            }
                            val outcome = propagateInFlightUpdate(
                                spreadsheetId = spreadsheetId,
                                latest = latest,
                                existingByUuid = existingByUuid,
                                allMovimientos = allMovimientos
                            )
                            if (outcome != null) return@withWriteLock outcome
                        }

                        if (batch.size == batchSize) {
                            delay(BATCH_DELAY_MS)
                        }
                    }
                }

                // 3. Recalcular y sobrescribir Liquidacion!A2:D30 (solo dentro del Worker)
                recalculateAndWriteLiquidacion(spreadsheetId, allMovimientos)
            }
            if (terminalResult != null) {
                return terminalResult
            }

            // 4. Siempre volver a INACTIVO antes de re-encolar para no dejar bloqueada la UI si se corta la red
            syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
            if (pendingMovimientoDao.countPendingForSync() > 0) {
                syncScheduler.enqueueFollowUpSync()
            }
            return Result.success()
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
            }
            throw e
        }
    }

    private suspend fun processTombstone(
        spreadsheetId: String,
        idUuid: String,
        deleteTombstoneLocally: Boolean,
        existingByUuid: MutableMap<String, Movimiento>,
        allMovimientos: MutableList<Movimiento>
    ): Result? = processTombstoneStep(
        idUuid = idUuid,
        executeRemoteDelete = {
            executeStep("eliminación de movimiento cancelado en vuelo") {
                try {
                    sheetsRepository.deleteMovimiento(spreadsheetId, idUuid)
                } catch (_: MovimientoNotFoundException) {
                    // Ya fue eliminada remotamente; objetivo cumplido.
                }
            }
        },
        onConfirmed = { confirmedUuid ->
            val normKey = confirmedUuid.trim().lowercase(Locale.ROOT)
            existingByUuid.remove(normKey)
            allMovimientos.removeAll { mov ->
                mov.idUuid.trim().lowercase(Locale.ROOT) == normKey
            }
            if (deleteTombstoneLocally) {
                pendingMovimientoDao.deleteTombstoneByUuid(confirmedUuid)
            }
        }
    )

    private suspend fun deletePendingIfUnchanged(entity: PendingMovimientoEntity): Int =
        pendingMovimientoDao.deleteIfUnchanged(
            idUuid = entity.idUuid,
            fecha = entity.fecha,
            mesAnio = entity.mesAnio,
            pagadoPor = entity.pagadoPor,
            categoria = entity.categoria,
            descripcion = entity.descripcion,
            moneda = entity.moneda,
            montoOriginal = entity.montoOriginal,
            tipoCambio = entity.tipoCambio,
            montoClp = entity.montoClp,
            modoReparto = entity.modoReparto,
            detalleRepartoJson = entity.detalleRepartoJson,
            tipoMovimiento = entity.tipoMovimiento
        )

    private suspend fun propagateInFlightUpdate(
        spreadsheetId: String,
        latest: PendingMovimientoEntity,
        existingByUuid: MutableMap<String, Movimiento>,
        allMovimientos: MutableList<Movimiento>
    ): Result? {
        val latestDomain = latest.toDomain()
        return when (
            val updateStep = executeStep("propagación de edición en vuelo") {
                try {
                    sheetsRepository.updateMovimiento(spreadsheetId, latestDomain)
                } catch (_: MovimientoNotFoundException) {
                    // Si otro dispositivo borró la fila mientras se editaba localmente,
                    // se reinserta la versión editada en lugar de bloquear la cola para siempre.
                    sheetsRepository.appendMovimientos(spreadsheetId, listOf(latestDomain))
                }
            }
        ) {
            is SyncStepOutcome.Success -> {
                val key = latestDomain.idUuid.trim().lowercase(Locale.ROOT)
                if (key.isNotBlank()) {
                    existingByUuid[key] = latestDomain
                }
                val idx = allMovimientos.indexOfLast {
                    it.idUuid.equals(latestDomain.idUuid, ignoreCase = true)
                }
                if (idx >= 0) {
                    allMovimientos[idx] = latestDomain
                } else {
                    allMovimientos.add(latestDomain)
                }
                deletePendingIfUnchanged(latest)
                null
            }

            is SyncStepOutcome.Terminal -> updateStep.result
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
            is SyncStepOutcome.Success -> {
                refreshWidgetSnapshotBestEffort(
                    spreadsheetId = spreadsheetId,
                    allMovimientos = allMovimientos,
                    liquidacionData = liquidacionData
                )
                null
            }

            is SyncStepOutcome.Terminal -> step.result
        }
    }

    private suspend fun refreshWidgetSnapshotBestEffort(
        spreadsheetId: String,
        allMovimientos: List<Movimiento>,
        liquidacionData: cl.cuadracasa.app.domain.model.LiquidacionData
    ) {
        if (preferencesRepository.getSpreadsheetId() != spreadsheetId) return
        val currentMonth = DateTimeUtils.deriveMesAnio(DateTimeUtils.todayIsoSantiago())
        val monthLabel = ResumenCalculator.formatMonthLabel(currentMonth)
        val monthlyExpenseClp = allMovimientos
            .asSequence()
            .filter {
                it.mesAnio == currentMonth && it.tipoMovimiento == TipoMovimiento.GASTO
            }
            .sumOf { it.montoClp }
        val userEmail = preferencesRepository.getUserEmail().orEmpty().trim()
        val userBalanceClp = if (userEmail.isNotBlank()) {
            liquidacionData.saldos.firstOrNull {
                it.integrante.equals(userEmail, ignoreCase = true)
            }?.saldoNetoClp
        } else {
            null
        }
        val activeHouseName = preferencesRepository.savedHouseholdsFlow.first()
            .firstOrNull { it.spreadsheetId == spreadsheetId }
            ?.nombre
            .orEmpty()
        if (preferencesRepository.getSpreadsheetId() != spreadsheetId) return
        widgetUpdater.updateSnapshot(
            CuadraCasaWidgetSnapshot(
                userBalanceClp = userBalanceClp,
                monthlyExpenseClp = monthlyExpenseClp,
                monthLabel = monthLabel,
                householdName = activeHouseName
            )
        )
    }

    private suspend fun <T> executeStep(
        stepName: String,
        block: suspend () -> T
    ): SyncStepOutcome<T> = runSyncStep(
        stepName = stepName,
        runAttemptCount = runAttemptCount,
        setStatus = { syncStatusRepository.setSyncStatus(it) },
        onUnauthorized = {
            val rejectedToken = tokenRepository.accessToken
            tokenRepository.clearToken()
            googleAuthManager.clearCachedToken(applicationContext, rejectedToken)
            if (hasRetriedAfter401ClearInRun) {
                false
            } else {
                hasRetriedAfter401ClearInRun = true
                val silentOutcome = googleAuthManager.requestSilentAuthorization(
                    context = applicationContext,
                    mode = AuthScopeMode.DRIVE_FILE,
                    accountEmail = preferencesRepository.getUserEmail()
                )
                val resolution = resolveMissingTokenOutcome(silentOutcome, runAttemptCount)
                if (resolution is MissingTokenResolution.TokenRestored) {
                    tokenRepository.setAccessToken(
                        token = resolution.accessToken,
                        hasDriveAccess = true
                    )
                    true
                } else {
                    false
                }
            }
        },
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

        internal fun planPendingBatchWithRemote(
            batch: List<PendingMovimientoEntity>,
            existingByUuid: Map<String, Movimiento>
        ): PendingBatchPlan {
            val deletedPending = mutableListOf<PendingMovimientoEntity>()
            val unchangedInSheet = mutableListOf<PendingMovimientoEntity>()
            val modifiedInSheet = mutableListOf<PendingMovimientoEntity>()
            val toSend = mutableListOf<PendingMovimientoEntity>()
            for (entity in batch) {
                if (entity.isDeletedPending) {
                    deletedPending.add(entity)
                    continue
                }
                val remote = existingByUuid[entity.idUuid.trim().lowercase(Locale.ROOT)]
                when {
                    remote == null -> toSend.add(entity)
                    matchesRemotePayload(entity, remote) -> unchangedInSheet.add(entity)
                    else -> modifiedInSheet.add(entity)
                }
            }
            return PendingBatchPlan(
                alreadyInSheetUuids = unchangedInSheet.map { it.idUuid },
                toSendEntities = toSend,
                unchangedInSheetEntities = unchangedInSheet,
                modifiedInSheetEntities = modifiedInSheet,
                deletedPendingEntities = deletedPending
            )
        }

        internal suspend fun processTombstoneStep(
            idUuid: String,
            executeRemoteDelete: suspend () -> SyncStepOutcome<Unit>,
            onConfirmed: suspend (String) -> Unit
        ): Result? = when (val step = executeRemoteDelete()) {
            is SyncStepOutcome.Success -> {
                onConfirmed(idUuid)
                null
            }

            is SyncStepOutcome.Terminal -> step.result
        }

        private fun matchesRemotePayload(
            entity: PendingMovimientoEntity,
            remote: Movimiento
        ): Boolean {
            val local = entity.toDomain()
            return local.fecha.trim() == remote.fecha.trim() &&
                local.mesAnio.trim() == remote.mesAnio.trim() &&
                local.pagadoPor.trim().equals(remote.pagadoPor.trim(), ignoreCase = true) &&
                local.categoria.trim() == remote.categoria.trim() &&
                local.descripcion.trim() == remote.descripcion.trim() &&
                local.moneda == remote.moneda &&
                local.montoClp == remote.montoClp &&
                local.modoReparto == remote.modoReparto &&
                local.detalleRepartoJson.trim() == remote.detalleRepartoJson.trim() &&
                local.tipoMovimiento == remote.tipoMovimiento
        }

        internal suspend fun <T> runSyncStep(
            stepName: String,
            runAttemptCount: Int,
            setStatus: suspend (SyncStatus) -> Unit,
            onUnauthorized: (suspend () -> Boolean)? = null,
            logWarn: (String, Throwable) -> Unit = { msg, t ->
                Log.w(TAG, "$msg (${t.safeLogSummary()})")
            },
            logError: (String, Throwable) -> Unit = { msg, t ->
                Log.e(TAG, "$msg (${t.safeLogSummary()})")
            },
            block: suspend () -> T
        ): SyncStepOutcome<T> {
            var retriedAfter401 = false
            while (true) {
                val outcome: SyncStepOutcome<T>? = try {
                    SyncStepOutcome.Success(block())
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        setStatus(SyncStatus.INACTIVO)
                    }
                    throw e
                } catch (e: UnauthorizedException) {
                    if (!retriedAfter401 && onUnauthorized != null) {
                        retriedAfter401 = true
                        if (onUnauthorized()) {
                            null
                        } else {
                            logWarn("401 en $stepName", e)
                            setStatus(SyncStatus.REQUIERE_REAUTORIZACION)
                            SyncStepOutcome.Terminal(Result.failure())
                        }
                    } else {
                        logWarn("401 en $stepName", e)
                        setStatus(SyncStatus.REQUIERE_REAUTORIZACION)
                        SyncStepOutcome.Terminal(Result.failure())
                    }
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
                if (outcome != null) return outcome
            }
        }

        internal fun resolveMissingTokenOutcome(
            outcome: SilentAuthResult,
            runAttemptCount: Int
        ): MissingTokenResolution = when (outcome) {
            is SilentAuthResult.Authorized -> {
                val token = outcome.result.accessToken?.takeIf { it.isNotBlank() }
                if (token != null) {
                    MissingTokenResolution.TokenRestored(token)
                } else {
                    MissingTokenResolution.Terminal(
                        syncStatus = SyncStatus.REQUIERE_REAUTORIZACION,
                        workerResult = Result.failure(),
                        logMessage = "Token silencioso vacío; marcando REQUIERE_REAUTORIZACION."
                    )
                }
            }

            is SilentAuthResult.TransientError -> if (
                !GoogleAuthManager.isTransientNetworkOrServiceError(outcome.error)
            ) {
                MissingTokenResolution.Terminal(
                    syncStatus = SyncStatus.REQUIERE_REAUTORIZACION,
                    workerResult = Result.failure(),
                    logMessage = "Error no transitorio al restaurar token " +
                        "(${outcome.error.safeLogSummary()}); marcando REQUIERE_REAUTORIZACION."
                )
            } else if (shouldRetry(runAttemptCount)) {
                MissingTokenResolution.Terminal(
                    syncStatus = SyncStatus.INACTIVO,
                    workerResult = Result.retry(),
                    logMessage = "Error temporal al restaurar token silenciosamente " +
                        "(${outcome.error.safeLogSummary()}); reintentando."
                )
            } else {
                MissingTokenResolution.Terminal(
                    syncStatus = SyncStatus.ERROR_REINTENTAR_MANUAL,
                    workerResult = Result.failure(),
                    logMessage = "Error al restaurar token agotó reintentos " +
                        "(${outcome.error.safeLogSummary()})."
                )
            }

            SilentAuthResult.ResolutionRequired -> MissingTokenResolution.Terminal(
                syncStatus = SyncStatus.REQUIERE_REAUTORIZACION,
                workerResult = Result.failure(),
                logMessage = "Token o permiso drive.file ausente; marcando REQUIERE_REAUTORIZACION."
            )
        }
    }
}

internal sealed interface MissingTokenResolution {
    data class TokenRestored(val accessToken: String) : MissingTokenResolution
    data class Terminal(
        val syncStatus: SyncStatus,
        val workerResult: ListenableWorker.Result,
        val logMessage: String
    ) : MissingTokenResolution
}
