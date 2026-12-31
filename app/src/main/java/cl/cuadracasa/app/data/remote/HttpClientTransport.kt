package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.di.IoDispatcher
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val connectTimeoutMs: Int = Constants.HTTP_CONNECT_TIMEOUT_MS,
    val readTimeoutMs: Int = Constants.HTTP_READ_TIMEOUT_MS
)

data class HttpResponse(val statusCode: Int, val body: String)

class HttpStatusException(
    val statusCode: Int,
    val responseBody: String,
    message: String = "HTTP $statusCode"
) : IOException(message)

interface HttpClientTransport {
    suspend fun execute(request: HttpRequest): HttpResponse
}

/**
 * Implementación minimalista de [HttpClientTransport] sobre [HttpURLConnection] nativo de Android
 * (cero dependencias HTTP externas, soporte gzip transparente y timeouts por solicitud).
 */
@Singleton
class UrlConnectionHttpTransport @Inject constructor(
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : HttpClientTransport {

    override suspend fun execute(request: HttpRequest): HttpResponse = withContext(ioDispatcher) {
        val hasAuthHeader = request.headers.keys.any {
            it.equals("Authorization", ignoreCase = true)
        }
        val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
            requestMethod = request.method
            connectTimeout = request.connectTimeoutMs
            readTimeout = request.readTimeoutMs
            instanceFollowRedirects = !hasAuthHeader
            useCaches = false
            doInput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "gzip")
            request.headers.forEach { (key, value) -> setRequestProperty(key, value) }
            if (request.body != null) {
                if (request.headers.keys.none { it.equals("Content-Type", ignoreCase = true) }) {
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                doOutput = true
            }
        }
        try {
            if (request.body != null) {
                val payload = request.body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(payload.size)
                connection.outputStream.use { out -> out.write(payload) }
            }
            val statusCode = connection.responseCode
            val responseBody = if (statusCode == HttpURLConnection.HTTP_NO_CONTENT) {
                ""
            } else {
                val rawStream = if (statusCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                readResponseStream(rawStream, connection.contentEncoding)
            }
            HttpResponse(statusCode = statusCode, body = responseBody)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        internal fun readResponseStream(stream: InputStream?, contentEncoding: String?): String {
            if (stream == null) return ""
            return stream.use { raw ->
                val decodedStream = if (contentEncoding?.contains("gzip", ignoreCase = true) ==
                    true
                ) {
                    GZIPInputStream(raw)
                } else {
                    raw
                }
                decodedStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }
    }
}
