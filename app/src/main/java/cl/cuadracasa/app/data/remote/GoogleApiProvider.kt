package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import com.google.api.client.http.HttpRequestInitializer
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.sheets.v4.Sheets
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Proveedor unificado de clientes Google Sheets y Drive usando exclusivamente
 * NetHttpTransport, GsonFactory y un HttpRequestInitializer custom con Bearer token.
 * No utiliza AndroidHttp, GoogleAccountCredential ni AccountManager.
 */
@Singleton
class GoogleApiProvider @Inject constructor(
    private val httpTransport: NetHttpTransport,
    private val gsonFactory: GsonFactory
) {
    private fun bearerInitializer(accessToken: String): HttpRequestInitializer =
        HttpRequestInitializer { request ->
            request.connectTimeout = Constants.HTTP_CONNECT_TIMEOUT_MS
            request.readTimeout = Constants.HTTP_READ_TIMEOUT_MS
            request.headers.authorization = "Bearer $accessToken"
        }

    fun sheets(accessToken: String): Sheets =
        Sheets.Builder(httpTransport, gsonFactory, bearerInitializer(accessToken))
            .setApplicationName(Constants.APP_NAME)
            .build()

    fun drive(accessToken: String): Drive =
        Drive.Builder(httpTransport, gsonFactory, bearerInitializer(accessToken))
            .setApplicationName(Constants.APP_NAME)
            .build()
}
