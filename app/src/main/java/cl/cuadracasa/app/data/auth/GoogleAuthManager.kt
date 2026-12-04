package cl.cuadracasa.app.data.auth

import android.content.Context
import android.content.Intent
import cl.cuadracasa.app.core.Constants
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.api.client.http.GenericUrl
import com.google.api.client.http.HttpResponseException
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.gson.JsonParser
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface UserInfoResult {
    data class Success(val email: String?, val name: String?) : UserInfoResult
    data class HttpError(val statusCode: Int, val message: String) : UserInfoResult
    data class NetworkError(val message: String) : UserInfoResult
}

@Singleton
class GoogleAuthManager @Inject constructor(private val httpTransport: NetHttpTransport) {
    fun buildAuthorizationRequest(): AuthorizationRequest {
        val scopes = Constants.REQUIRED_SCOPES.map { Scope(it) }
        return AuthorizationRequest.builder()
            .setRequestedScopes(scopes)
            .build()
    }

    suspend fun requestAuthorization(context: Context): AuthorizationResult {
        val request = buildAuthorizationRequest()
        return Identity.getAuthorizationClient(context)
            .authorize(request)
            .await()
    }

    fun getAuthorizationResultFromIntent(context: Context, intent: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(context)
            .getAuthorizationResultFromIntent(intent)

    /**
     * Verifica que todos los scopes requeridos hayan sido concedidos.
     * Google Play Services puede devolver "email" o "profile" en forma abreviada.
     */
    fun findMissingScopes(grantedScopes: List<String>): List<String> {
        val grantedSet = grantedScopes.toSet()
        return Constants.REQUIRED_SCOPES.filter { required ->
            when (required) {
                Constants.SCOPE_USERINFO_EMAIL ->
                    required !in grantedSet && "email" !in grantedSet

                Constants.SCOPE_USERINFO_PROFILE ->
                    required !in grantedSet && "profile" !in grantedSet

                else -> required !in grantedSet
            }
        }
    }

    suspend fun fetchUserInfo(accessToken: String): UserInfoResult = withContext(Dispatchers.IO) {
        try {
            val requestFactory = httpTransport.createRequestFactory { request ->
                request.connectTimeout = Constants.HTTP_CONNECT_TIMEOUT_MS
                request.readTimeout = Constants.HTTP_READ_TIMEOUT_MS
                request.headers.authorization = "Bearer $accessToken"
            }
            val request = requestFactory.buildGetRequest(GenericUrl(Constants.USERINFO_URL))
            val response = request.execute()
            try {
                val body = response.parseAsString()
                val json = JsonParser.parseString(body).asJsonObject
                val email = json.get("email")?.takeIf { !it.isJsonNull }?.asString?.trim()
                val name = json.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim()
                UserInfoResult.Success(email = email, name = name)
            } finally {
                response.disconnect()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpResponseException) {
            UserInfoResult.HttpError(
                statusCode = e.statusCode,
                message = e.statusMessage ?: "Error HTTP ${e.statusCode}"
            )
        } catch (e: Exception) {
            UserInfoResult.NetworkError(e.message ?: "Error de red al consultar perfil")
        }
    }
}
