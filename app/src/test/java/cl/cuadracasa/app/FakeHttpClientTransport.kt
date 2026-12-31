package cl.cuadracasa.app

import cl.cuadracasa.app.data.remote.HttpClientTransport
import cl.cuadracasa.app.data.remote.HttpRequest
import cl.cuadracasa.app.data.remote.HttpResponse

internal class FakeHttpClientTransport(
    private val handler: suspend (HttpRequest) -> HttpResponse = { HttpResponse(200, "{}") }
) : HttpClientTransport {
    val recordedRequests = mutableListOf<HttpRequest>()

    override suspend fun execute(request: HttpRequest): HttpResponse {
        recordedRequests += request
        return handler(request)
    }

    companion object {
        fun staticResponse(statusCode: Int, body: String): FakeHttpClientTransport =
            FakeHttpClientTransport { HttpResponse(statusCode, body) }

        fun failing(error: Throwable): FakeHttpClientTransport =
            FakeHttpClientTransport { throw error }
    }
}
