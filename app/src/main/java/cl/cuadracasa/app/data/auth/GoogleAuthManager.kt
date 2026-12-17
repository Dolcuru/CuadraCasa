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

enum class AuthScopeMode {
    /** Solo identidad básica (openid, email, profile) al iniciar sesión. */
    BASIC_SIGN_IN,

    /** Autorización incremental de Google Drive (`drive.file`) al crear, vincular o sincronizar. */
    DRIVE_FILE
}

@Singleton
class GoogleAuthManager @Inject constructor(private val httpTransport: NetHttpTransport) {
    fun buildAuthorizationRequest(
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE
    ): AuthorizationRequest {
        val scopes = requiredScopesFor(mode).map { Scope(it) }
        return AuthorizationRequest.builder()
            .setRequestedScopes(scopes)
            .build()
    }

    suspend fun requestAuthorization(
        context: Context,
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE
    ): AuthorizationResult {
        val request = buildAuthorizationRequest(mode)
        return Identity.getAuthorizationClient(context)
            .authorize(request)
            .await()
    }

    /**
     * Construye una solicitud OAuth con Google Drive Picker bajo el alcance no sensible
     * `drive.file`, permitiendo al usuario elegir (o confirmar por ID) una planilla compartida.
     */
    fun buildDrivePickerRequest(preselectedFileId: String? = null): AuthorizationRequest {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(Constants.SCOPE_DRIVE_FILE)))
            .setOptOutIncludingGrantedScopes(true)
            .setPrompt(AuthorizationRequest.Prompt.CONSENT)
            .addResourceParameter(
                AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,
                "true"
            )
            .addResourceParameter(
                AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,
                MIME_TYPE_GOOGLE_SHEETS
            )
        val cleanFileId = preselectedFileId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanFileId != null) {
            builder.addResourceParameter(
                AuthorizationRequest.ResourceParameter.PICKER_FILE_IDS,
                cleanFileId
            )
        }
        return builder.build()
    }

    suspend fun requestDriveFilePicker(
        context: Context,
        preselectedFileId: String? = null
    ): AuthorizationResult {
        val request = buildDrivePickerRequest(preselectedFileId)
        return Identity.getAuthorizationClient(context)
            .authorize(request)
            .await()
    }

    fun extractPickedFileId(result: AuthorizationResult): String? = parseFirstPickedFileId(
        result.tokenResponseParams?.getString(PARAM_PICKED_FILE_IDS)
    )

    fun getAuthorizationResultFromIntent(context: Context, intent: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(context)
            .getAuthorizationResultFromIntent(intent)

    /**
     * Verifica que los scopes solicitados para [mode] hayan sido concedidos.
     * Google Play Services puede devolver "email" o "profile" en forma abreviada.
     */
    fun findMissingScopes(
        grantedScopes: List<String>,
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE
    ): List<String> {
        val grantedSet = grantedScopes.toSet()
        return requiredScopesFor(mode).filter { required ->
            when (required) {
                Constants.SCOPE_USERINFO_EMAIL ->
                    required !in grantedSet && "email" !in grantedSet

                Constants.SCOPE_USERINFO_PROFILE ->
                    required !in grantedSet && "profile" !in grantedSet

                else -> required !in grantedSet
            }
        }
    }

    fun hasDriveFileScope(grantedScopes: List<String>): Boolean =
        Constants.SCOPE_DRIVE_FILE in grantedScopes

    internal fun requiredScopesFor(mode: AuthScopeMode): List<String> = when (mode) {
        AuthScopeMode.BASIC_SIGN_IN -> Constants.BASIC_SIGN_IN_SCOPES
        AuthScopeMode.DRIVE_FILE -> Constants.DRIVE_FILE_SCOPES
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

    companion object {
        internal const val MIME_TYPE_GOOGLE_SHEETS =
            "application/vnd.google-apps.spreadsheet"
        internal const val PARAM_PICKED_FILE_IDS = "picked_file_ids"

        internal fun parseFirstPickedFileId(raw: String?): String? = raw
            ?.split(",")
            ?.firstNotNullOfOrNull { it.trim().ifEmpty { null } }
    }
}
