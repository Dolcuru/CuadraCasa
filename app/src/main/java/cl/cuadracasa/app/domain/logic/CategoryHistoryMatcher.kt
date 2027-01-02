package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.ValidationUtils
import java.util.Locale

/**
 * Sugiere la categoría más probable a partir del historial local de descripciones guardadas
 * por el usuario (ej. "COPEC *P MARINA MALL" -> "Transporte").
 */
object CategoryHistoryMatcher {

    private val nonAlnumRegex = Regex("""[^a-z0-9\s]+""")
    private val digitsOnlyRegex = Regex("""^\d+$""")
    private val multiSpaceRegex = Regex("""\s+""")

    private val noiseTokens = setOf(
        "compra",
        "pago",
        "tarjeta",
        "debito",
        "credito",
        "chile",
        "chl",
        "santiago",
        "valparaiso",
        "vina",
        "del",
        "mar",
        "mall",
        "sucursal",
        "local",
        "las",
        "los",
        "con",
        "por",
        "para"
    )

    fun normalizeKey(description: String): String {
        val raw = description.trim()
        if (raw.isBlank()) return ""
        val withoutAccents = ValidationUtils.normalizeUpper(raw).lowercase(Locale.ROOT)
        val cleaned = withoutAccents
            .replace(nonAlnumRegex, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
        if (cleaned.isBlank()) return ""

        val meaningful = cleaned.split(" ")
            .filter { token ->
                token.length >= 3 &&
                    !digitsOnlyRegex.matches(token) &&
                    token !in noiseTokens
            }
            .take(3)

        return if (meaningful.isNotEmpty()) {
            meaningful.joinToString(" ")
        } else {
            cleaned.take(40)
        }
    }

    fun suggestCategory(
        description: String,
        history: Map<String, String>,
        availableCategories: List<String>
    ): String? {
        if (history.isEmpty() || availableCategories.isEmpty()) return null
        val key = normalizeKey(description)
        if (key.length < 3) return null

        val matchedCategory = findBestHistoryMatch(key, history) ?: return null
        return availableCategories.firstOrNull {
            it.equals(matchedCategory, ignoreCase = true)
        }
    }

    private fun findBestHistoryMatch(key: String, history: Map<String, String>): String? {
        history[key]?.let { return it }

        val keyTokens = key.split(" ").filter { it.length >= 3 }
        if (keyTokens.isEmpty()) return null
        val primaryToken = keyTokens.first()

        var bestCategory: String? = null
        var bestScore = 0

        for ((storedKey, category) in history) {
            val storedTokens = storedKey.takeIf { it.isNotBlank() }
                ?.split(" ")
                ?.filter { it.length >= 3 }
                .orEmpty()
            if (storedTokens.isNotEmpty()) {
                val score = when {
                    key.startsWith("$storedKey ") || storedKey.startsWith("$key ") ->
                        100 + minOf(key.length, storedKey.length)

                    storedTokens.first() == primaryToken -> {
                        val sharedCount = keyTokens.count { it in storedTokens }
                        50 + (sharedCount * 10)
                    }

                    else -> {
                        val sharedCount = keyTokens.count { it in storedTokens }
                        if (sharedCount >= 2) sharedCount * 10 else 0
                    }
                }

                if (score > bestScore) {
                    bestScore = score
                    bestCategory = category
                }
            }
        }
        return bestCategory
    }
}
