package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import kotlinx.serialization.json.Json

/**
 * Cliente REST minimalista para los 2 endpoints de Google Drive v3 usados por CuadraCasa
 * (`files.delete` en rollback de creación y `permissions.create` al compartir con integrantes).
 */
class GoogleDriveRestClient(
    private val transport: HttpClientTransport,
    private val json: Json,
    private val accessToken: String,
    private val readTimeoutMs: Int = Constants.HTTP_SHEETS_READ_TIMEOUT_MS
) {
    suspend fun deleteFile(fileId: String) {
        val encodedId = GoogleRestCodec.encodePathSegment(fileId)
        executeChecked(
            method = "DELETE",
            url = "$BASE_URL/$encodedId",
            body = null
        )
    }

    suspend fun createPermission(
        fileId: String,
        emailAddress: String,
        role: String = "writer",
        type: String = "user"
    ) {
        val encodedId = GoogleRestCodec.encodePathSegment(fileId)
        val payload = DrivePermissionRequestDto(
            type = type,
            role = role,
            emailAddress = emailAddress
        )
        executeChecked(
            method = "POST",
            url = "$BASE_URL/$encodedId/permissions",
            body = json.encodeToString(payload)
        )
    }

    private suspend fun executeChecked(method: String, url: String, body: String?): HttpResponse {
        val response = transport.execute(
            HttpRequest(
                method = method,
                url = url,
                headers = mapOf("Authorization" to "Bearer $accessToken"),
                body = body,
                connectTimeoutMs = Constants.HTTP_CONNECT_TIMEOUT_MS,
                readTimeoutMs = readTimeoutMs
            )
        )
        if (response.statusCode !in 200..299) {
            throw HttpStatusException(
                statusCode = response.statusCode,
                responseBody = response.body,
                message = GoogleRestCodec.parseErrorMessage(json, response)
            )
        }
        return response
    }

    companion object {
        internal const val BASE_URL = "https://www.googleapis.com/drive/v3/files"
    }
}
