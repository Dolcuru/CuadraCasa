package cl.cuadracasa.app.ui.common

import cl.cuadracasa.app.core.Constants

/**
 * Guardia liviana de frescura por TTL + versiones de configuración/datos para evitar
 * recargas redundantes al alternar pestañas.
 */
internal class RefreshGate(
    private val ttlMs: Long = Constants.TAB_AUTO_REFRESH_TTL_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
    private var lastDataVersion: Long = -1L

    fun isFresh(configVersion: Long, dataVersion: Long = 0L): Boolean = lastLoadedAtMillis > 0L &&
        lastConfigVersion == configVersion &&
        lastDataVersion == dataVersion &&
        (clock() - lastLoadedAtMillis) < ttlMs

    fun markLoaded(configVersion: Long, dataVersion: Long = 0L) {
        lastLoadedAtMillis = clock()
        lastConfigVersion = configVersion
        lastDataVersion = dataVersion
    }

    fun invalidate() {
        lastLoadedAtMillis = 0L
        lastConfigVersion = -1L
        lastDataVersion = -1L
    }
}
