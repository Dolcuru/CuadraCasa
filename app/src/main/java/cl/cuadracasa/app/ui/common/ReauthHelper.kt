package cl.cuadracasa.app.ui.common

import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Ejecuta una operación que requiere token de Google y, ante 401 ([UnauthorizedException]),
 * solicita reautorización incremental mediante [reauthCoordinator] una sola vez antes de
 * invocar [onAuthExpired].
 */
internal fun CoroutineScope.launchWithReauthRetry(
    reauthCoordinator: ReauthCoordinator?,
    onBeforeRetryOrExpire: () -> Unit = {},
    onAuthExpired: suspend () -> Unit = {},
    block: suspend () -> Unit
) {
    launch {
        try {
            block()
        } catch (_: UnauthorizedException) {
            onBeforeRetryOrExpire()
            val reauthorized = reauthCoordinator?.requestDriveReauth() == true
            if (reauthorized) {
                try {
                    block()
                } catch (_: UnauthorizedException) {
                    onBeforeRetryOrExpire()
                    onAuthExpired()
                }
            } else {
                onAuthExpired()
            }
        }
    }
}

/**
 * Ejecuta [onSyncCompleted] cada vez que una sincronización en segundo plano finaliza con éxito
 * (transición [SyncStatus.SINCRONIZANDO] -> [SyncStatus.INACTIVO]).
 */
internal fun CoroutineScope.observeSyncCompletion(
    syncStatusRepository: SyncStatusRepository,
    onSyncCompleted: () -> Unit
) {
    launch {
        var previousStatus: SyncStatus? = null
        syncStatusRepository.syncStatus.collect { currentStatus ->
            if (previousStatus == SyncStatus.SINCRONIZANDO &&
                currentStatus == SyncStatus.INACTIVO
            ) {
                onSyncCompleted()
            }
            previousStatus = currentStatus
        }
    }
}
