package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.di.IoDispatcher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

data class UsdRateResult(val rate: Double?, val fromCache: Boolean, val isStaleFallback: Boolean)

/**
 * Cliente para consultar el valor del dólar en https://mindicador.cl/api/dolar
 * usando [HttpClientTransport] en [ioDispatcher] con caché de 24h en DataStore.
 */
@Singleton
class MindicadorClient @Inject constructor(
    private val httpTransport: HttpClientTransport,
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
                val response = httpTransport.execute(
                    HttpRequest(
                        method = "GET",
                        url = Constants.MINDICADOR_DOLAR_URL,
                        connectTimeoutMs = Constants.HTTP_CONNECT_TIMEOUT_MS,
                        readTimeoutMs = Constants.HTTP_READ_TIMEOUT_MS
                    )
                )
                if (response.statusCode !in 200..299) {
                    return@withContext UsdRateResult(
                        rate = cached?.rate,
                        fromCache = cached != null,
                        isStaleFallback = true
                    )
                }
                val latestValue = parseLatestRate(response.body)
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

    companion object {
        private val jsonParser = Json { isLenient = true }

        internal fun parseLatestRate(body: String): Double? {
            val root = runCatching { jsonParser.parseToJsonElement(body) }
                .getOrNull() as? JsonObject ?: return null
            val firstEntry = (root["serie"] as? JsonArray)?.firstOrNull() as? JsonObject
                ?: return null
            val prim = firstEntry["valor"] as? JsonPrimitive ?: return null
            if (prim is JsonNull) return null
            return prim.doubleOrNull
        }
    }
}
