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

    fun submitSharedImage(uri: Uri?) {
        if (uri != null) {
            _pendingImageUri.value = uri
        }
    }

    fun consumeSharedImage(): Uri? {
        val current = _pendingImageUri.value
        _pendingImageUri.value = null
        return current
    }

    fun clear() {
        _pendingImageUri.value = null
    }
}
