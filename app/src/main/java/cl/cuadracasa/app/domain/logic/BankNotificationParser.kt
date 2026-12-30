package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.SupportedBank
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToLong

data class ParsedBankNotification(
    val bankId: String,
    val bankName: String,
    val descripcion: String,
    val moneda: Moneda,
    val montoOriginal: Double,
    val fechaIso: String,
    val dedupKey: String
)

/**
 * Parser 100% local para notificaciones de compras y giros de bancos chilenos y
 * Billetera de Google. Descarta claves dinámicas (OTP), rechazos, promociones, reembolsos y abonos.
 */
object BankNotificationParser {

    private val excludedKeywords = listOf(
        "clave",
        "código",
        "codigo",
        "token",
        "otp",
        "autorizar",
        "aprueba",
        "aprobar",
        "verificación",
        "verificacion",
        "rechazad",
        "fallid",
        "denegad",
        "bloquead",
        "anulad",
        "reversad",
        "sin saldo",
        "fondos insuficientes",
        "promoción",
        "promocion",
        "descuento",
        "oferta",
        "beneficio",
        "cashback",
        "participa",
        "te regalamos",
        "recibiste",
        "te transfirieron",
        "abono",
        "depósito",
        "deposito",
        "devolución",
        "devolucion",
        "reembols",
        "declined",
        "refund",
        "failed",
        "canceled",
        "cancelled",
        "reversed"
    )

    private val purchaseTriggerRegex = Regex(
        """\b(compra|compraste|giro|giraste|retiro|cargo|pagaste|pago|consumo)\b""",
        RegexOption.IGNORE_CASE
    )

    // Formato Billetera de Google: "<monto> con/with <tarjeta>" (sin palabra "compra" en el cuerpo)
    private val walletPaymentRegex = Regex(
        """^\s*(?:(?:pagaste|paid)\s+)?""" +
            """(?:(?:CLP\s*\$?|CL\$|US\$|USD\$?|\$)\s*[0-9][0-9.,]*""" +
            """|[0-9][0-9.,]*\s*(?:CLP|USD))""" +
            """\s+(?:con|with)\s+\S+""",
        RegexOption.IGNORE_CASE
    )

    private val genericWalletTitles = setOf(
        "billetera de google",
        "google wallet",
        "google pay",
        "notificaciones",
        "pago realizado",
        "compra aprobada",
        "payment",
        "tap to pay"
    )

    private val withdrawalTriggerRegex = Regex(
        """\b(giro|giraste|retiro)\b""",
        RegexOption.IGNORE_CASE
    )

    private val usdPrefixRegex = Regex(
        """(?:US\$|USD\$?)\s*([0-9][0-9.,]*)""",
        RegexOption.IGNORE_CASE
    )
    private val usdSuffixRegex = Regex(
        """([0-9][0-9.,]*)\s*USD\b""",
        RegexOption.IGNORE_CASE
    )
    private val clpPrefixRegex = Regex(
        """(?:CLP\s*\$?|CL\$|\$)\s*([0-9][0-9.,]*)""",
        RegexOption.IGNORE_CASE
    )
    private val clpSuffixRegex = Regex(
        """([0-9][0-9.,]*)\s*CLP\b""",
        RegexOption.IGNORE_CASE
    )

    private val dmyDateRegex = Regex("""\b(\d{2})[-/](\d{2})[-/](\d{4})\b""")
    private val isoDateRegex = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")
    private val timeRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")

    private val merchantRegex = Regex(
        """(?i)(?<!terminada\s)(?<!terminado\s)(?<!finalizada\s)(?<!finalizado\s)\ben\s+(.+?)""" +
            """(?=\s+con\s+(?:tu\s+)?tarjeta|\s+con\s+tu\b|\s+el\s+d[ií]a\b|\s+el\s+\d""" +
            """|\s+a\s+las\b|\s+por\s+(?:US\$|USD|CLP|\$)|\.\s|\.$|\n|$)"""
    )

    private val locationSuffixRegex = Regex("""\s*/[^/]+/\s*[A-Za-z]{2,3}\s*$""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val clpThousandsDotRegex = Regex("""^\d{1,3}(\.\d{3})+$""")
    private val thousandsCommaRegex = Regex("""^\d{1,3}(,\d{3})+$""")
    private val digitsOnlyRegex = Regex("""^\d+$""")

    private const val MAX_DESCRIPTION_LENGTH = 80

    fun parse(
        bank: SupportedBank,
        title: String?,
        text: String?,
        postTimeMillis: Long
    ): ParsedBankNotification? = parseInternal(
        bankId = bank.id,
        bankName = bank.displayName,
        title = title,
        text = text,
        postTimeMillis = postTimeMillis,
        requireTrigger = true,
        preferTitleAsMerchant = bank == SupportedBank.GOOGLE_WALLET
    )

    /**
     * Parsea texto pegado o compartido manualmente por el usuario (correo, SMS o aviso bancario).
     * Detecta el banco si aparece en el texto y permite fragmentos cortos con monto + comercio.
     */
    fun parseFreeText(
        rawText: String,
        postTimeMillis: Long = System.currentTimeMillis()
    ): ParsedBankNotification? {
        val clean = rawText.trim()
        if (clean.isBlank()) return null
        val detectedBank = detectBankFromText(clean)
        val bankId = detectedBank?.id ?: "manual"
        val bankName = detectedBank?.displayName ?: "Banco"
        return parseInternal(
            bankId = bankId,
            bankName = bankName,
            title = null,
            text = clean,
            postTimeMillis = postTimeMillis,
            requireTrigger = true
        ) ?: parseInternal(
            bankId = bankId,
            bankName = bankName,
            title = null,
            text = clean,
            postTimeMillis = postTimeMillis,
            requireTrigger = false
        )
    }

    private fun detectBankFromText(text: String): SupportedBank? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            "itaú" in lower || "itau" in lower || "226860888" in lower -> SupportedBank.ITAU
            "mach" in lower -> SupportedBank.MACH
            "bci" in lower -> SupportedBank.BCI
            "banco de chile" in lower || "mi banco" in lower -> SupportedBank.BANCO_DE_CHILE
            "santander" in lower -> SupportedBank.SANTANDER
            "bancoestado" in lower || "cuentarut" in lower -> SupportedBank.BANCO_ESTADO
            "falabella" in lower || "cmr" in lower -> SupportedBank.BANCO_FALABELLA
            "scotia" in lower -> SupportedBank.SCOTIABANK
            "tenpo" in lower -> SupportedBank.TENPO
            "billetera de google" in lower -> SupportedBank.GOOGLE_WALLET
            "google wallet" in lower || "google pay" in lower -> SupportedBank.GOOGLE_WALLET
            else -> null
        }
    }

    private fun parseInternal(
        bankId: String,
        bankName: String,
        title: String?,
        text: String?,
        postTimeMillis: Long,
        requireTrigger: Boolean,
        preferTitleAsMerchant: Boolean = false
    ): ParsedBankNotification? {
        val cleanText = text?.trim().orEmpty()
        val cleanTitle = title?.trim().orEmpty()
        val body = when {
            cleanText.isNotBlank() -> cleanText
            cleanTitle.isNotBlank() -> cleanTitle
            else -> return null
        }
        val combinedLower = "$cleanTitle $body".lowercase(Locale.ROOT)

        if (excludedKeywords.any { combinedLower.contains(it) }) return null
        val isWalletPayment = preferTitleAsMerchant &&
            cleanText.isNotBlank() &&
            walletPaymentRegex.containsMatchIn(body)
        if (requireTrigger &&
            !purchaseTriggerRegex.containsMatchIn(combinedLower) &&
            !isWalletPayment
        ) {
            return null
        }

        val bodyAmountMatch = extractAmount(body)
        val amountMatch = bodyAmountMatch ?: extractAmount("$cleanTitle $body") ?: return null
        val (moneda, amount, rawMatchEndIndex) = amountMatch
        if (!amount.isFinite() || amount <= 0.0) return null

        val fechaIso = extractDateIso(body) ?: fallbackDateIso(postTimeMillis)
        val merchantSearchOffset = if (bodyAmountMatch != null) rawMatchEndIndex else 0
        val merchant = if (isWalletPayment) {
            extractWalletTitleMerchant(cleanTitle) ?: extractMerchant(body, merchantSearchOffset)
        } else {
            extractMerchant(body, merchantSearchOffset)
                ?: if (preferTitleAsMerchant) extractWalletTitleMerchant(cleanTitle) else null
        }
        val descripcion = merchant ?: if (withdrawalTriggerRegex.containsMatchIn(combinedLower)) {
            "Giro $bankName"
        } else {
            "Compra $bankName"
        }

        val timeSlot = timeRegex.find(body)?.value ?: (postTimeMillis / 60_000L).toString()
        val amountKey = if (moneda == Moneda.CLP) {
            amount.roundToLong().toString()
        } else {
            String.format(Locale.US, "%.2f", amount)
        }
        val dedupKey = listOf(
            bankId,
            fechaIso,
            moneda.code,
            amountKey,
            descripcion.lowercase(Locale.ROOT),
            timeSlot
        ).joinToString("|")

        return ParsedBankNotification(
            bankId = bankId,
            bankName = bankName,
            descripcion = descripcion,
            moneda = moneda,
            montoOriginal = amount,
            fechaIso = fechaIso,
            dedupKey = dedupKey
        )
    }

    private data class AmountMatch(val moneda: Moneda, val amount: Double, val matchEndIndex: Int)

    private fun extractAmount(source: String): AmountMatch? {
        val usdMatch = usdPrefixRegex.find(source) ?: usdSuffixRegex.find(source)
        if (usdMatch != null) {
            val value = parseAmountNumber(usdMatch.groupValues[1], Moneda.USD) ?: return null
            return AmountMatch(Moneda.USD, value, usdMatch.range.last + 1)
        }
        val clpMatch = clpPrefixRegex.find(source) ?: clpSuffixRegex.find(source)
        if (clpMatch != null) {
            val value = parseAmountNumber(clpMatch.groupValues[1], Moneda.CLP) ?: return null
            return AmountMatch(Moneda.CLP, value, clpMatch.range.last + 1)
        }
        return null
    }

    internal fun parseAmountNumber(raw: String, moneda: Moneda): Double? {
        val trimmed = raw.trim().trimEnd('.', ',')
        if (trimmed.isBlank()) return null

        val hasDot = '.' in trimmed
        val hasComma = ',' in trimmed
        val normalized = when {
            hasDot && hasComma -> {
                if (trimmed.lastIndexOf(',') > trimmed.lastIndexOf('.')) {
                    trimmed.replace(".", "").replace(",", ".")
                } else {
                    trimmed.replace(",", "")
                }
            }

            hasDot -> {
                if (clpThousandsDotRegex.matches(trimmed)) {
                    trimmed.replace(".", "")
                } else if (moneda == Moneda.CLP) {
                    val afterDot = trimmed.substringAfterLast('.')
                    if (afterDot.length in 1..2) {
                        val intPart = trimmed.substringBeforeLast('.').replace(".", "")
                        "$intPart.$afterDot"
                    } else {
                        trimmed.replace(".", "")
                    }
                } else {
                    trimmed
                }
            }

            hasComma -> {
                if (thousandsCommaRegex.matches(trimmed)) {
                    trimmed.replace(",", "")
                } else {
                    val afterComma = trimmed.substringAfterLast(',')
                    if (afterComma.length in 1..2) {
                        val intPart = trimmed.substringBeforeLast(',').replace(",", "")
                        "$intPart.$afterComma"
                    } else {
                        trimmed.replace(",", "")
                    }
                }
            }

            else -> trimmed
        }
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun extractMerchant(body: String, amountEndIndex: Int): String? {
        val afterAmount = if (amountEndIndex in 0..body.length) {
            body.substring(amountEndIndex)
        } else {
            ""
        }
        val candidateAfter = findCleanMerchant(afterAmount)
        if (candidateAfter != null) return candidateAfter

        val beforeAmount = if (amountEndIndex in 1..body.length) {
            body.substring(0, amountEndIndex)
        } else {
            body
        }
        return findCleanMerchant(beforeAmount)
    }

    private fun findCleanMerchant(segment: String): String? {
        for (match in merchantRegex.findAll(segment)) {
            val raw = match.groupValues[1]
            val cleaned = cleanMerchant(raw)
            if (cleaned != null) return cleaned
        }
        return null
    }

    private fun extractWalletTitleMerchant(title: String): String? {
        if (title.isBlank()) return null
        val normalized = title.replace(multiSpaceRegex, " ").trim()
        if (normalized.lowercase(Locale.ROOT) in genericWalletTitles) return null
        if (extractAmount(normalized) != null) return null
        return cleanMerchant(normalized)
    }

    private fun cleanMerchant(raw: String): String? {
        val withoutLocation = raw.replace(locationSuffixRegex, "")
        val collapsed = withoutLocation
            .replace(multiSpaceRegex, " ")
            .trim()
            .trimEnd('.', ',', '-', ':', ';')
            .trim()
        if (collapsed.length < 2 || digitsOnlyRegex.matches(collapsed)) return null
        return collapsed.take(MAX_DESCRIPTION_LENGTH)
    }

    private fun extractDateIso(body: String): String? {
        isoDateRegex.find(body)?.let { match ->
            val year = match.groupValues[1].toIntOrNull()
            val month = match.groupValues[2].toIntOrNull()
            val day = match.groupValues[3].toIntOrNull()
            if (year != null && month != null && day != null) {
                runCatching { LocalDate.of(year, month, day) }
                    .getOrNull()
                    ?.let { return DateTimeUtils.formatLocalDate(it) }
            }
        }
        dmyDateRegex.find(body)?.let { match ->
            val day = match.groupValues[1].toIntOrNull()
            val month = match.groupValues[2].toIntOrNull()
            val year = match.groupValues[3].toIntOrNull()
            if (year != null && month != null && day != null) {
                runCatching { LocalDate.of(year, month, day) }
                    .getOrNull()
                    ?.let { return DateTimeUtils.formatLocalDate(it) }
            }
        }
        return null
    }

    private fun fallbackDateIso(postTimeMillis: Long): String {
        val date = Instant.ofEpochMilli(postTimeMillis)
            .atZone(Constants.TIMEZONE_SANTIAGO)
            .toLocalDate()
        return DateTimeUtils.formatLocalDate(date)
    }
}
