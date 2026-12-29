package cl.cuadracasa.app.data.local

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Canal en memoria para recibir texto compartido desde otras apps (ACTION_SEND)
 * y enviarlo a la pestaña Registrar para prellenar un gasto.
 */
@Singleton
class SharedPurchaseTextRepository @Inject constructor() {
    private val _pendingText = MutableStateFlow<String?>(null)
    val pendingText: StateFlow<String?> = _pendingText.asStateFlow()

    fun submitSharedText(rawText: String?) {
        val clean = rawText?.trim().orEmpty()
        if (clean.isNotBlank()) {
            _pendingText.value = clean
        }
    }

    fun consumeSharedText(): String? {
        val current = _pendingText.value
        _pendingText.value = null
        return current
    }

    fun clear() {
        _pendingText.value = null
    }
}
