package cl.cuadracasa.app.data.local

import android.net.Uri
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Canal en memoria para recibir imágenes de boletas compartidas desde otras apps
 * (ACTION_SEND de imágenes) y enviarlas a la pestaña Registrar para prellenar un gasto.
 */
@Singleton
class SharedPurchaseImageRepository @Inject constructor() {
    private val _pendingImageUri = MutableStateFlow<Uri?>(null)
    val pendingImageUri: StateFlow<Uri?> = _pendingImageUri.asStateFlow()

    /**
     * Registra una nueva imagen compartida y devuelve el URI previo reemplazado (si existía)
     * para que el invocador pueda limpiar el archivo temporal huérfano.
     */
    fun submitSharedImage(uri: Uri?): Uri? {
        if (uri == null) return null
        val previous = _pendingImageUri.value
        _pendingImageUri.value = uri
        return previous?.takeIf { it != uri }
    }

    fun consumeSharedImage(): Uri? {
        val current = _pendingImageUri.value
        _pendingImageUri.value = null
        return current
    }

    fun clear(): Uri? {
        val previous = _pendingImageUri.value
        _pendingImageUri.value = null
        return previous
    }
}
