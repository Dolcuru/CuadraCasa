package cl.cuadracasa.app.data.auth

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Repositorio singleton que mantiene el accessToken exclusivamente en memoria.
 * No se persiste en DataStore ni en EncryptedSharedPreferences.
 */
@Singleton
class TokenRepository @Inject constructor() {
    @Volatile
    private var _accessToken: String? = null

    private val _isAuthorized = MutableStateFlow(false)
    val isAuthorized: StateFlow<Boolean> = _isAuthorized.asStateFlow()

    val accessToken: String?
        get() = _accessToken

    fun setAccessToken(token: String?) {
        val clean = token?.takeIf { it.isNotBlank() }
        _accessToken = clean
        _isAuthorized.value = clean != null
    }

    fun clearToken() {
        _accessToken = null
        _isAuthorized.value = false
    }
}
