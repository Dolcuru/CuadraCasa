package cl.cuadracasa.app.data.auth

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Solicitud de reautorización de Google Drive iniciada desde un ViewModel y resuelta por
 * la Activity activa, sin retener callbacks de UI dentro del ViewModel.
 */
class ReauthRequest internal constructor(private val resultDeferred: CompletableDeferred<Boolean>) {
    fun complete(authorized: Boolean) {
        resultDeferred.complete(authorized)
    }
}

/**
 * Coordina solicitudes de reautorización incremental (`drive.file`) entre los ViewModels
 * y la Activity actual, evitando fugas de lambdas de UI ante cambios de configuración.
 */
@Singleton
class ReauthCoordinator @Inject constructor() {

    private val _requests = Channel<ReauthRequest>(capacity = Channel.BUFFERED)
    val requests: Flow<ReauthRequest> = _requests.receiveAsFlow()

    suspend fun requestDriveReauth(): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        _requests.send(ReauthRequest(deferred))
        return try {
            deferred.await()
        } finally {
            deferred.cancel()
        }
    }
}
