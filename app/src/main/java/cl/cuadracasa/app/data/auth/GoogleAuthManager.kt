package cl.cuadracasa.app.data.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.di.IoDispatcher
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.api.client.http.GenericUrl
import com.google.api.client.http.HttpResponseException
import com.google.api.client.http.HttpTransport
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.gson.JsonParser
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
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
class GoogleAuthManager @Inject constructor(
    private val httpTransport: NetHttpTransport,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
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
     * Inspecciona el resultado cuando `resultCode != Activity.RESULT_OK` para diferenciar
     * cancelación explícita del usuario frente a errores reales de Google Play Services
     * (p. ej. `DEVELOPER_ERROR` / SHA-1, `NETWORK_ERROR`, `INTERNAL_ERROR`, etc.).
     */
    fun diagnoseNonOkResolution(
        context: Context,
        resultCode: Int,
        data: Intent?,
        isDrivePicker: Boolean = false
    ): AuthResolutionDiagnostic {
        val extractedFailure = if (data?.extras?.isEmpty == false) {
            try {
                getAuthorizationResultFromIntent(context, data)
                null
            } catch (e: Exception) {
                e
            }
        } else {
            null
        }
        return describeNonOkResolution(
            resultCode = resultCode,
            extractedFailure = extractedFailure,
            isDrivePicker = isDrivePicker
        )
    }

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

    suspend fun fetchUserInfo(
        accessToken: String,
        transport: HttpTransport = httpTransport
    ): UserInfoResult = withContext(ioDispatcher) {
        try {
            val requestFactory = transport.createRequestFactory { request ->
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
        internal const val GMS_SIGN_IN_CANCELLED = 12501
        internal const val GMS_DEVELOPER_CONSOLE_ERROR = 28444

        internal fun parseFirstPickedFileId(raw: String?): String? = raw
            ?.split(",")
            ?.firstNotNullOfOrNull { it.trim().ifEmpty { null } }

        internal fun describeNonOkResolution(
            resultCode: Int,
            extractedFailure: Throwable?,
            isDrivePicker: Boolean = false
        ): AuthResolutionDiagnostic {
            if (extractedFailure != null) {
                val isCancel = extractedFailure is ApiException &&
                    isCancellationStatusCode(extractedFailure.statusCode)
                return AuthResolutionDiagnostic(
                    message = formatAuthorizationError(
                        error = extractedFailure,
                        isDrivePicker = isDrivePicker
                    ),
                    isUserCancellation = isCancel
                )
            }
            if (resultCode == Activity.RESULT_CANCELED) {
                return AuthResolutionDiagnostic(
                    message = canceledMessage(isDrivePicker),
                    isUserCancellation = true
                )
            }
            val message = if (isDrivePicker) {
                "La selección de planilla no se completó (resultado $resultCode)."
            } else {
                "La autorización con Google no se completó (resultado $resultCode)."
            }
            return AuthResolutionDiagnostic(
                message = message,
                isUserCancellation = false
            )
        }

        fun formatAuthorizationError(error: Throwable, isDrivePicker: Boolean = false): String {
            if (error is ApiException) {
                return formatAuthorizationStatus(
                    statusCode = error.statusCode,
                    statusMessage = error.status.statusMessage,
                    isDrivePicker = isDrivePicker
                )
            }
            val detail = error.message?.trim().orEmpty()
            return if (isDrivePicker) {
                if (detail.isNotEmpty()) {
                    "Error al usar Google Drive: $detail"
                } else {
                    "Error inesperado al usar Google Drive."
                }
            } else {
                if (detail.isNotEmpty()) {
                    "Error al autorizar con Google: $detail"
                } else {
                    "Error inesperado al autorizar con Google."
                }
            }
        }

        internal fun formatAuthorizationStatus(
            statusCode: Int,
            statusMessage: String?,
            isDrivePicker: Boolean = false
        ): String {
            if (isCancellationStatusCode(statusCode)) {
                return canceledMessage(isDrivePicker)
            }

            val rawCodeName = CommonStatusCodes.getStatusCodeString(statusCode)
            val knownCodeName = rawCodeName.takeUnless {
                it.startsWith("unknown status code:", ignoreCase = true)
            }
            val cleanMessage = statusMessage?.trim()?.takeIf {
                it.isNotEmpty() && !it.equals(knownCodeName, ignoreCase = true)
            }
            val detail = listOfNotNull(knownCodeName, cleanMessage).joinToString(" — ")
            val codeSuffix = if (detail.isNotEmpty()) {
                "código $statusCode: $detail"
            } else {
                "código $statusCode"
            }

            return when (statusCode) {
                CommonStatusCodes.DEVELOPER_ERROR,
                GMS_DEVELOPER_CONSOLE_ERROR ->
                    "Error de configuración OAuth de Google ($codeSuffix). " +
                        "Verifica el SHA-1 y el cliente Android en Google Cloud Console."

                CommonStatusCodes.NETWORK_ERROR ->
                    "Error de red al conectar con Google Play Services (código $statusCode). " +
                        "Revisa tu conexión e intenta nuevamente."

                CommonStatusCodes.SIGN_IN_REQUIRED,
                CommonStatusCodes.INVALID_ACCOUNT ->
                    "No se pudo validar la cuenta de Google seleccionada ($codeSuffix). " +
                        "Vuelve a iniciar sesión."

                CommonStatusCodes.TIMEOUT,
                CommonStatusCodes.INTERRUPTED ->
                    "La autorización con Google tardó demasiado o fue interrumpida " +
                        "(código $statusCode). Intenta nuevamente."

                CommonStatusCodes.API_NOT_CONNECTED,
                CommonStatusCodes.REMOTE_EXCEPTION,
                CommonStatusCodes.CONNECTION_SUSPENDED_DURING_CALL,
                CommonStatusCodes.RECONNECTION_TIMED_OUT_DURING_UPDATE,
                CommonStatusCodes.RECONNECTION_TIMED_OUT ->
                    "Google Play Services no respondió correctamente ($codeSuffix). " +
                        "Intenta nuevamente."

                else -> {
                    val action = if (isDrivePicker) {
                        "abrir Google Drive"
                    } else {
                        "autorizar con Google"
                    }
                    "Error de Google Play Services al $action ($codeSuffix)."
                }
            }
        }

        private fun isCancellationStatusCode(statusCode: Int): Boolean =
            statusCode == CommonStatusCodes.CANCELED || statusCode == GMS_SIGN_IN_CANCELLED

        private fun canceledMessage(isDrivePicker: Boolean): String = if (isDrivePicker) {
            "Selección de planilla cancelada."
        } else {
            "Autorización cancelada. Operación detenida."
        }
    }
}

data class AuthResolutionDiagnostic(val message: String, val isUserCancellation: Boolean)
