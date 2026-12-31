package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

/**
 * Proveedor unificado de clientes REST minimalistas para Google Sheets v4 y Drive v3
 * sobre [HttpClientTransport] + [Json] con Bearer token OAuth.
 */
@Singleton
class GoogleApiProvider @Inject constructor(
    private val httpTransport: HttpClientTransport,
    private val json: Json
) {
    fun sheets(
        accessToken: String,
        readTimeoutMs: Int = Constants.HTTP_SHEETS_READ_TIMEOUT_MS
    ): GoogleSheetsRestClient = GoogleSheetsRestClient(
        transport = httpTransport,
        json = json,
        accessToken = accessToken,
        readTimeoutMs = readTimeoutMs
    )

    fun drive(accessToken: String): GoogleDriveRestClient = GoogleDriveRestClient(
        transport = httpTransport,
        json = json,
        accessToken = accessToken
    )
}
