package cl.cuadracasa.app.ui.common

import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Ejecuta una operación que requiere token de Google y, ante 401 (UnauthorizedException),
 * solicita reautorización una sola vez antes de invocar [onAuthExpired].
 */
internal fun CoroutineScope.launchWithReauthRetry(
    onRequireReauth: ((onAuthorized: () -> Unit) -> Unit)?,
    onBeforeRetryOrExpire: () -> Unit = {},
    onAuthExpired: suspend () -> Unit = {},
    block: suspend () -> Unit
) {
    fun runAttempt(allowRetry: Boolean) {
        launch {
            try {
                block()
            } catch (_: UnauthorizedException) {
                onBeforeRetryOrExpire()
                if (allowRetry && onRequireReauth != null) {
                    onRequireReauth { runAttempt(allowRetry = false) }
                } else {
                    onAuthExpired()
                }
            }
        }
    }
    runAttempt(allowRetry = true)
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

/**
 * Ejecuta una llamada secundaria opcional propagando siempre [CancellationException] y
 * [UnauthorizedException] (para no romper cancelación estructurada ni el flujo de reautorización).
 */
internal suspend inline fun <T> runCatchingNonFatal(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: UnauthorizedException) {
    throw e
} catch (_: Exception) {
    null
}
