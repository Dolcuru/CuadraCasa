package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.di.IoDispatcher
import com.google.api.client.http.GenericUrl
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.gson.JsonParser
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UsdRateResult(val rate: Double?, val fromCache: Boolean, val isStaleFallback: Boolean)

/**
 * Cliente para consultar el valor del dólar en https://mindicador.cl/api/dolar
 * usando NetHttpTransport en [ioDispatcher] con caché de 24h en DataStore.
 */
@Singleton
class MindicadorClient @Inject constructor(
    private val httpTransport: NetHttpTransport,
    private val preferencesRepository: PreferencesRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    suspend fun getUsdToClpRate(forceRefresh: Boolean = false): UsdRateResult =
        withContext(ioDispatcher) {
            val now = System.currentTimeMillis()
            val cached = preferencesRepository.getUsdRateCache()
            if (!forceRefresh && cached != null &&
                (now - cached.fetchedAtMillis) < Constants.USD_CACHE_TTL_MS
            ) {
                return@withContext UsdRateResult(
                    rate = cached.rate,
                    fromCache = true,
                    isStaleFallback = false
                )
            }

            try {
                val requestFactory = httpTransport.createRequestFactory { request ->
                    request.connectTimeout = Constants.HTTP_CONNECT_TIMEOUT_MS
                    request.readTimeout = Constants.HTTP_READ_TIMEOUT_MS
                }
                val request = requestFactory.buildGetRequest(
                    GenericUrl(Constants.MINDICADOR_DOLAR_URL)
                )
                val response = request.execute()
                val body = try {
                    response.parseAsString()
                } finally {
                    response.disconnect()
                }
                val json = JsonParser.parseString(body).asJsonObject
                val serie = json.getAsJsonArray("serie")
                val latestValue = serie?.firstOrNull()?.asJsonObject?.get("valor")?.asDouble
                if (latestValue != null && latestValue.isFinite() && latestValue > 0.0) {
                    preferencesRepository.saveUsdRateCache(latestValue, now)
                    UsdRateResult(rate = latestValue, fromCache = false, isStaleFallback = false)
                } else {
                    UsdRateResult(
                        rate = cached?.rate,
                        fromCache = cached != null,
                        isStaleFallback = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                UsdRateResult(
                    rate = cached?.rate,
                    fromCache = cached != null,
                    isStaleFallback = true
                )
            }
        }
}
