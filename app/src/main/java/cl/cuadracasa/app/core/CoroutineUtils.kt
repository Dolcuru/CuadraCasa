package cl.cuadracasa.app.core

import cl.cuadracasa.app.data.remote.UnauthorizedException
import kotlinx.coroutines.CancellationException

/**
 * Ejecuta [block] propagando siempre [CancellationException] para no romper
 * la cancelación estructurada de corrutinas.
 */
internal suspend inline fun <T> runCatchingCancellable(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/**
 * Ejecuta una llamada secundaria opcional propagando siempre [CancellationException] y
 * [UnauthorizedException] (para no romper cancelación estructurada ni el flujo de reautorización).
 */
internal suspend inline fun <T> runCatchingNonFatal(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: UnauthorizedException) {
    throw e
} catch (_: Exception) {
    null
}
