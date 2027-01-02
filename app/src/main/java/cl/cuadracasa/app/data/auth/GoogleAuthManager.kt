package cl.cuadracasa.app.data.auth

import android.accounts.Account
import android.app.Activity
import android.content.Context
import android.content.Intent
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.remote.HttpClientTransport
import cl.cuadracasa.app.data.remote.HttpRequest
import cl.cuadracasa.app.di.IoDispatcher
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

sealed interface UserInfoResult {
    data class Success(val email: String?, val name: String?) : UserInfoResult
    data class HttpError(val statusCode: Int, val message: String) : UserInfoResult
    data class NetworkError(val message: String) : UserInfoResult
}

sealed interface SilentAuthResult {
    data class Authorized(val result: AuthorizationResult) : SilentAuthResult
    data object ResolutionRequired : SilentAuthResult
    data class TransientError(val error: Throwable) : SilentAuthResult
}

enum class AuthScopeMode {
    /** Solo identidad básica (openid, email, profile) al iniciar sesión. */
    BASIC_SIGN_IN,

    /** Autorización incremental de Google Drive (`drive.file`) al crear, vincular o sincronizar. */
    DRIVE_FILE
}

@Singleton
class GoogleAuthManager private constructor(
    private val httpTransport: HttpClientTransport,
    private val ioDispatcher: CoroutineDispatcher,
    private val appContext: Context?
) {
    @Inject
    constructor(
        @ApplicationContext appContext: Context,
        httpTransport: HttpClientTransport,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ) : this(httpTransport, ioDispatcher, appContext)

    internal constructor(
        httpTransport: HttpClientTransport,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : this(httpTransport, ioDispatcher, null)

    private fun resolveContext(context: Context?): Context = context ?: checkNotNull(appContext) {
        "GoogleAuthManager requiere ApplicationContext para invocar Google Play Services."
    }

    fun buildAuthorizationRequest(
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE,
        accountEmail: String? = null
    ): AuthorizationRequest {
        val scopes = requiredScopesFor(mode).map { Scope(it) }
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(scopes)
        normalizeAccountEmail(accountEmail)?.let { email ->
            builder.setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
        }
        return builder.build()
    }

    suspend fun requestAuthorization(
        context: Context? = null,
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE,
        accountEmail: String? = null,
        allowFallbackWithoutAccountHint: Boolean = true
    ): AuthorizationResult {
        val normalizedEmail = normalizeAccountEmail(accountEmail)
        val client = Identity.getAuthorizationClient(resolveContext(context))
        return try {
            client.authorize(buildAuthorizationRequest(mode, normalizedEmail)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (
                allowFallbackWithoutAccountHint &&
                shouldRetryWithoutAccountHint(e, hadAccountHint = normalizedEmail != null)
            ) {
                client.authorize(buildAuthorizationRequest(mode, accountEmail = null)).await()
            } else {
                throw e
            }
        }
    }

    /**
     * Intenta recuperar un `accessToken` vigente desde Google Play Services sin mostrar UI.
     * Si el usuario ya concedió los permisos en una sesión previa (p. ej. antes de actualizar la
     * app desde Google Play o reiniciar el proceso), Play Services devuelve el token en silencio.
     * Nunca cambia silenciosamente a otra cuenta si el correo guardado ya no es válido.
     */
    suspend fun requestSilentAuthorization(
        context: Context? = null,
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE,
        accountEmail: String? = null
    ): SilentAuthResult {
        val normalizedEmail = normalizeAccountEmail(accountEmail)
        return try {
            val result = requestAuthorization(
                context = resolveContext(context),
                mode = mode,
                accountEmail = normalizedEmail,
                allowFallbackWithoutAccountHint = false
            )
            if (isSilentResultUsable(
                    hasResolution = result.hasResolution(),
                    accessToken = result.accessToken,
                    grantedScopes = result.grantedScopes,
                    mode = mode
                )
            ) {
                SilentAuthResult.Authorized(result)
            } else {
                SilentAuthResult.ResolutionRequired
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (shouldRetryWithoutAccountHint(e, hadAccountHint = normalizedEmail != null)) {
                SilentAuthResult.ResolutionRequired
            } else {
                SilentAuthResult.TransientError(e)
            }
        }
    }

    /**
     * Limpia un `accessToken` rechazado (p. ej. tras 401) del caché local de Google Play Services
     * para asegurar que el siguiente `authorize()` solicite un token fresco.
     */
    suspend fun clearCachedToken(context: Context? = null, token: String?) {
        val clean = token?.trim()?.takeIf { it.isNotEmpty() } ?: return
        try {
            Identity.getAuthorizationClient(resolveContext(context))
                .clearToken(ClearTokenRequest.builder().setToken(clean).build())
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort: el siguiente authorize() intentará renovar igualmente.
        }
    }

    /**
     * Construye una solicitud OAuth con Google Drive Picker bajo el alcance no sensible
     * `drive.file`, permitiendo al usuario elegir (o confirmar por ID) una planilla compartida.
     */
    fun buildDrivePickerRequest(
        preselectedFileId: String? = null,
        accountEmail: String? = null
    ): AuthorizationRequest {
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
        normalizeAccountEmail(accountEmail)?.let { email ->
            builder.setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
        }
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
        context: Context? = null,
        preselectedFileId: String? = null,
        accountEmail: String? = null
    ): AuthorizationResult {
        val normalizedEmail = normalizeAccountEmail(accountEmail)
        val client = Identity.getAuthorizationClient(resolveContext(context))
        return try {
            client.authorize(buildDrivePickerRequest(preselectedFileId, normalizedEmail)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (shouldRetryWithoutAccountHint(e, hadAccountHint = normalizedEmail != null)) {
                client.authorize(
                    buildDrivePickerRequest(preselectedFileId, accountEmail = null)
                ).await()
            } else {
                throw e
            }
        }
    }

    fun extractPickedFileId(result: AuthorizationResult): String? = parseFirstPickedFileId(
        result.tokenResponseParams?.getString(PARAM_PICKED_FILE_IDS)
    )

    fun getAuthorizationResultFromIntent(
        context: Context? = null,
        intent: Intent?
    ): AuthorizationResult = Identity.getAuthorizationClient(resolveContext(context))
        .getAuthorizationResultFromIntent(intent)

    /**
     * Inspecciona el resultado cuando `resultCode != Activity.RESULT_OK` para diferenciar
     * cancelación explícita del usuario frente a errores reales de Google Play Services
     * (p. ej. `DEVELOPER_ERROR` / SHA-1, `NETWORK_ERROR`, `INTERNAL_ERROR`, etc.).
     */
    fun diagnoseNonOkResolution(
        context: Context? = null,
        resultCode: Int,
        data: Intent?,
        isDrivePicker: Boolean = false
    ): AuthResolutionDiagnostic {
        val extractedFailure = if (data?.extras?.isEmpty == false) {
            try {
                getAuthorizationResultFromIntent(resolveContext(context), data)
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

    internal fun isSilentResultUsable(
        hasResolution: Boolean,
        accessToken: String?,
        grantedScopes: List<String>,
        mode: AuthScopeMode
    ): Boolean = !hasResolution &&
        !accessToken.isNullOrBlank() &&
        findMissingScopes(grantedScopes, mode).isEmpty()

    internal fun requiredScopesFor(mode: AuthScopeMode): List<String> = when (mode) {
        AuthScopeMode.BASIC_SIGN_IN -> Constants.BASIC_SIGN_IN_SCOPES
        AuthScopeMode.DRIVE_FILE -> Constants.DRIVE_FILE_SCOPES
    }

    suspend fun fetchUserInfo(
        accessToken: String,
        transport: HttpClientTransport = httpTransport
    ): UserInfoResult = withContext(ioDispatcher) {
        try {
            val response = transport.execute(
                HttpRequest(
                    method = "GET",
                    url = Constants.USERINFO_URL,
                    headers = mapOf("Authorization" to "Bearer $accessToken"),
                    connectTimeoutMs = Constants.HTTP_CONNECT_TIMEOUT_MS,
                    readTimeoutMs = Constants.HTTP_READ_TIMEOUT_MS
                )
            )
            if (response.statusCode !in 200..299) {
                return@withContext UserInfoResult.HttpError(
                    statusCode = response.statusCode,
                    message = "Error HTTP ${response.statusCode}"
                )
            }
            val json = userInfoJson.parseToJsonElement(response.body) as? JsonObject
            val email = (json?.get("email") as? JsonPrimitive)
                ?.takeIf { it !is JsonNull }
                ?.content
                ?.trim()
            val name = (json?.get("name") as? JsonPrimitive)
                ?.takeIf { it !is JsonNull }
                ?.content
                ?.trim()
            UserInfoResult.Success(email = email, name = name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UserInfoResult.NetworkError(e.message ?: "Error de red al consultar perfil")
        }
    }

    companion object {
        private val userInfoJson = Json { isLenient = true }
        internal const val GOOGLE_ACCOUNT_TYPE = "com.google"
        internal const val MIME_TYPE_GOOGLE_SHEETS =
            "application/vnd.google-apps.spreadsheet"
        internal const val PARAM_PICKED_FILE_IDS = "picked_file_ids"
        internal const val GMS_SIGN_IN_CANCELLED = 12501
        internal const val GMS_DEVELOPER_CONSOLE_ERROR = 28444

        internal fun normalizeAccountEmail(accountEmail: String?): String? = accountEmail
            ?.trim()
            ?.takeIf { ValidationUtils.isValidEmail(it) }

        internal fun shouldRetryWithoutAccountHint(
            error: Throwable,
            hadAccountHint: Boolean
        ): Boolean {
            if (!hadAccountHint || error !is ApiException) return false
            return error.statusCode == CommonStatusCodes.INVALID_ACCOUNT ||
                error.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED
        }

        internal fun isTransientNetworkOrServiceError(error: Throwable): Boolean {
            if (error is IOException) return true
            if (error !is ApiException) return false
            return when (error.statusCode) {
                CommonStatusCodes.NETWORK_ERROR,
                CommonStatusCodes.TIMEOUT,
                CommonStatusCodes.INTERRUPTED,
                CommonStatusCodes.API_NOT_CONNECTED,
                CommonStatusCodes.REMOTE_EXCEPTION,
                CommonStatusCodes.CONNECTION_SUSPENDED_DURING_CALL,
                CommonStatusCodes.RECONNECTION_TIMED_OUT_DURING_UPDATE,
                CommonStatusCodes.RECONNECTION_TIMED_OUT -> true

                else -> false
            }
        }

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
            val detail = sanitizeDiagnosticDetail(error.message)
            return if (isDrivePicker) {
                if (detail != null) {
                    "Error al usar Google Drive: $detail"
                } else {
                    "Error inesperado al usar Google Drive."
                }
            } else {
                if (detail != null) {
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
            val cleanMessage = sanitizeDiagnosticDetail(statusMessage)?.takeUnless {
                it.equals(knownCodeName, ignoreCase = true)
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

        private fun sanitizeDiagnosticDetail(raw: String?): String? {
            val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val hasSensitiveContent = clean.contains("http://", ignoreCase = true) ||
                clean.contains("https://", ignoreCase = true) ||
                clean.contains("bearer ", ignoreCase = true)
            if (hasSensitiveContent || clean.contains('@') || clean.length > 140) {
                return null
            }
            return clean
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
