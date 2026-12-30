package cl.cuadracasa.app.domain.model

/**
 * Catálogo cerrado de aplicaciones bancarias chilenas y billeteras digitales soportadas para
 * lectura local de notificaciones de compras y giros. Ninguna app fuera de las habilitadas por
 * el usuario se procesa.
 */
enum class SupportedBank(val id: String, val displayName: String, val packageNames: Set<String>) {
    ITAU(
        id = "itau",
        displayName = "Itaú",
        packageNames = setOf("com.konylabs.ItauMobileBank", "cl.itau.itu")
    ),
    BCI(
        id = "bci",
        displayName = "BCI",
        packageNames = setOf("cl.bci.app.personas")
    ),
    BANCO_DE_CHILE(
        id = "banco_chile",
        displayName = "Banco de Chile",
        packageNames = setOf("cl.bancochile.mi_banco")
    ),
    SANTANDER(
        id = "santander",
        displayName = "Santander",
        packageNames = setOf("cl.santander.smartphone")
    ),
    BANCO_ESTADO(
        id = "banco_estado",
        displayName = "BancoEstado",
        packageNames = setOf("net.veritran.becl.prod")
    ),
    BANCO_FALABELLA(
        id = "falabella",
        displayName = "Falabella",
        packageNames = setOf("cl.android")
    ),
    SCOTIABANK(
        id = "scotiabank",
        displayName = "Scotiabank",
        packageNames = setOf("cl.scotiabank.go")
    ),
    MACH(
        id = "mach",
        displayName = "MACH",
        packageNames = setOf("cl.bci.sismo.mach")
    ),
    TENPO(
        id = "tenpo",
        displayName = "Tenpo",
        packageNames = setOf("com.krealo.tenpo")
    ),
    GOOGLE_WALLET(
        id = "google_wallet",
        displayName = "Billetera de Google",
        packageNames = setOf("com.google.android.apps.walletnfcrel")
    );

    companion object {
        private val allKnownPackages: Set<String> = entries.flatMap { it.packageNames }.toSet()

        fun isKnownBankPackage(packageName: String): Boolean = packageName in allKnownPackages

        fun findEnabledForPackage(
            packageName: String,
            enabledBankIds: Set<String>
        ): SupportedBank? {
            if (enabledBankIds.isEmpty() || packageName.isBlank()) return null
            return entries.firstOrNull { bank ->
                bank.id in enabledBankIds && packageName in bank.packageNames
            }
        }
    }
}
