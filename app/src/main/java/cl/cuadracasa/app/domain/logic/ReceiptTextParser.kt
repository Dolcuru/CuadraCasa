package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.statements.StatementCategorizer
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

enum class ReceiptEngine(val label: String) {
    GEMINI_NANO("Gemini Nano"),
    LOCAL_OCR("OCR local")
}

data class ParsedReceipt(
    val montoOriginal: Double,
    val moneda: Moneda,
    val descripcion: String,
    val fechaIso: String?,
    val suggestedCategory: String?,
    val engine: ReceiptEngine
)

/**
 * Parser puro (100% local, sin dependencias de Android) para extraer monto, moneda, comercio,
 * fecha y categoría sugerida desde JSON generado por Gemini Nano o desde texto OCR de boletas
 * chilenas (SII, supermercados, restaurantes y comprobantes POS).
 */
object ReceiptTextParser {

    private val lenientJson = Json { isLenient = true }
    private const val FALLBACK_DESCRIPTION = "Compra en boleta"
    private const val MAX_DESCRIPTION_LENGTH = 60
    private const val MAX_CLP_AMOUNT = 50_000_000.0
    private const val MAX_USD_AMOUNT = 50_000.0
    private const val MIN_YEAR = 2020
    private const val MAX_YEAR = 2035

    private val CHILE_LOCALE: Locale = Locale.forLanguageTag("es-CL")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val RUT_REGEX = Regex("""\b\d{1,2}[.,]\d{3}[.,]\d{3}-[\dkK]\b""")
    private val CARD_MASK_REGEX = Regex("""\*{2,}\d{2,4}""")
    private val TIME_REGEX = Regex("""\b\d{1,2}:\d{2}(?::\d{2})?\b""")
    private val DATE_SLASH_DMY_REGEX =
        Regex("""\b(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{2,4})\b""")
    private val DATE_ISO_REGEX =
        Regex("""\b(20\d{2})[/\-.](\d{1,2})[/\-.](\d{1,2})\b""")
    private val DATE_SPANISH_TEXT_REGEX = Regex(
        """\b(\d{1,2})\s+(?:de\s+)?([a-záéíóúñ]{3,10})\s+(?:de\s+)?(20\d{2})\b""",
        RegexOption.IGNORE_CASE
    )
    private const val ESCAPED_DOLLAR = """\$"""
    private val AMOUNT_TOKEN_REGEX = Regex(
        """(?:(US$ESCAPED_DOLLAR|USD|U${ESCAPED_DOLLAR}S|CLP|$ESCAPED_DOLLAR)\s*)?(\d{1,3}(?:[.,]\d{3})+(?:[.,]\d{1,2})?|\d{2,8}(?:[.,]\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val TOTAL_WORD_REGEX = Regex("""\bTOTAL\b""")
    private val AMOUNT_WORD_REGEX = Regex("""\b(MONTO|IMPORTE)\b""")
    private val NON_AMOUNT_CHAR_REGEX = Regex("[^0-9.,]")
    private val THOUSANDS_DOT_REGEX = Regex("""^\d{1,3}(\.\d{3})+$""")
    private val THOUSANDS_COMMA_REGEX = Regex("""^\d{1,3}(,\d{3})+$""")
    private val TRAILING_DECIMAL_REGEX = Regex("""^(.*?)([.,])(\d{1,2})$""")
    private val MERCHANT_DISALLOWED_CHARS_REGEX = Regex("""[^\p{L}\p{N}\s&'/.\-]""")
    private val LEGAL_SUFFIX_REGEX = Regex(
        """(?<!\w)(?:S\.A\.|S\s+A|SPA|LTDA\.?|LIMITADA|E\.I\.R\.L\.?|SOCIEDAD\s+ANONIMA)(?!\w)""",
        RegexOption.IGNORE_CASE
    )
    private val LETTERS_REGEX = Regex("[A-Za-zÁÉÍÓÚÑáéíóúñ]")
    private val DIGITS_REGEX = Regex("\\d")

    private val SPANISH_MONTHS = mapOf(
        "ene" to 1,
        "enero" to 1,
        "feb" to 2,
        "febrero" to 2,
        "mar" to 3,
        "marzo" to 3,
        "abr" to 4,
        "abril" to 4,
        "may" to 5,
        "mayo" to 5,
        "jun" to 6,
        "junio" to 6,
        "jul" to 7,
        "julio" to 7,
        "ago" to 8,
        "agosto" to 8,
        "sep" to 9,
        "sept" to 9,
        "septiembre" to 9,
        "oct" to 10,
        "octubre" to 10,
        "nov" to 11,
        "noviembre" to 11,
        "dic" to 12,
        "diciembre" to 12
    )

    private val EXCLUDED_AMOUNT_LINE_KEYWORDS = listOf(
        "SUBTOTAL",
        "SUB-TOTAL",
        "SUB TOTAL",
        "NETO",
        "AFECTO",
        "EXENTO",
        "IVA",
        "I.V.A",
        "VUELTO",
        "CAMBIO",
        "EFECTIVO",
        "DESCUENTO",
        "DESCUENTOS",
        "AHORRO",
        "PUNTOS",
        "SALDO",
        "FOLIO",
        "CAJA",
        "CAJERO",
        "AUTORIZACION",
        "CODIGO",
        "OPERACION",
        "TERMINAL",
        "CANTIDAD",
        "UNIDADES",
        "ARTICULOS",
        "ARTIC VEND",
        "ITEMS",
        "PROPINA SUGERIDA",
        "SUGERIDO"
    )

    private val STRONG_TOTAL_KEYWORDS = listOf(
        "TOTAL A PAGAR",
        "TOTAL PAGAR",
        "TOTAL CON PROPINA",
        "TOTAL BOLETA",
        "TOTAL COMPRA",
        "TOTAL GENERAL",
        "MONTO TOTAL",
        "VALOR TOTAL",
        "TOTAL VENTA"
    )

    private val HEADER_NOISE_KEYWORDS = listOf(
        "BOLETA ELECTRONICA",
        "BOLETA DE VENTAS",
        "BOLETA AFECTA",
        "BOLETA EXENTA",
        "FACTURA ELECTRONICA",
        "COMPROBANTE DE PAGO",
        "COMPROBANTE DE VENTA",
        "COMPROBANTE",
        "COPIA CLIENTE",
        "COPIA COMERCIO",
        "COPIA EMISOR",
        "TRANSBANK",
        "REDCOMPRA",
        "WEBPAY",
        "GETNET",
        "SUMUP",
        "MERCADO PAGO",
        "R.U.T",
        "RUT:",
        "RUT ",
        "NUMERO OP",
        "N° OP",
        "S.I.I",
        "SII -",
        "SII ",
        "TIMBRE ELECTRONICO",
        "RES. EX",
        "GIRO:",
        "GIRO ",
        "DIRECCION",
        "CASA MATRIZ",
        "SUCURSAL",
        "FONO",
        "TEL:",
        "TELEFONO",
        "FECHA",
        "HORA",
        "FOLIO",
        "CAJA",
        "CAJERO",
        "VENDEDOR",
        "WWW.",
        "HTTP",
        "GRACIAS POR SU COMPRA",
        "VENTA DEBITO",
        "VENTA CREDITO"
    )

    fun parseGeminiJson(
        rawResponse: String,
        availableCategories: List<String> = Constants.DEFAULT_CATEGORIES
    ): ParsedReceipt? {
        val root = extractJsonObject(rawResponse) ?: return null
        val fieldsByLowerKey = root.entries.associate { (k, v) -> k.lowercase(Locale.ROOT) to v }
        val monedaRaw = jsonStringField(fieldsByLowerKey, "moneda").orEmpty().uppercase(Locale.ROOT)
        val moneda = if (monedaRaw.contains("USD") || monedaRaw.contains("US$")) {
            Moneda.USD
        } else {
            Moneda.CLP
        }
        val monto = parseJsonMonto(fieldsByLowerKey, moneda)
            ?.takeIf { isPlausibleAmount(it, moneda) }
            ?: return null

        val rawMerchant = jsonStringField(fieldsByLowerKey, "comercio", "descripcion", "tienda")
            .orEmpty()
        val descripcion = formatMerchantName(rawMerchant).ifBlank { FALLBACK_DESCRIPTION }
        val fechaIso = jsonStringField(fieldsByLowerKey, "fecha")?.let(::extractDateIso)
        val rawCategory = jsonStringField(fieldsByLowerKey, "categoria").orEmpty()
        val matchedCategory = availableCategories.firstOrNull {
            it.equals(rawCategory, ignoreCase = true)
        } ?: if (descripcion != FALLBACK_DESCRIPTION) {
            StatementCategorizer.categorize(
                description = descripcion,
                tipo = TipoMovimiento.GASTO,
                availableExpenseCategories = availableCategories
            )
        } else {
            null
        }

        return ParsedReceipt(
            montoOriginal = monto,
            moneda = moneda,
            descripcion = descripcion,
            fechaIso = fechaIso,
            suggestedCategory = matchedCategory,
            engine = ReceiptEngine.GEMINI_NANO
        )
    }

    private fun extractJsonObject(rawResponse: String): JsonObject? {
        val start = rawResponse.indexOf('{')
        val end = rawResponse.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonText = rawResponse.substring(start, end + 1)
        return runCatching { lenientJson.parseToJsonElement(jsonText) }.getOrNull() as? JsonObject
    }

    private fun jsonStringField(
        fields: Map<String, kotlinx.serialization.json.JsonElement>,
        vararg keys: String
    ): String? = keys.firstNotNullOfOrNull { key ->
        (fields[key] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.content
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }

    private fun parseJsonMonto(
        fields: Map<String, kotlinx.serialization.json.JsonElement>,
        moneda: Moneda
    ): Double? {
        val montoPrim = (fields["monto"] ?: fields["total"]) as? JsonPrimitive ?: return null
        if (montoPrim is JsonNull) return null
        if (!montoPrim.isString) {
            val rawDouble = montoPrim.doubleOrNull?.takeIf { it.isFinite() } ?: return null
            return if (moneda == Moneda.CLP) rawDouble.roundToLong().toDouble() else rawDouble
        }
        return parseAmountValue(montoPrim.content, moneda)
    }

    fun parseOcrText(
        rawText: String,
        availableCategories: List<String> = Constants.DEFAULT_CATEGORIES
    ): ParsedReceipt? {
        val lines = rawText
            .lineSequence()
            .map { it.replace(MULTI_SPACE_REGEX, " ").trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return null

        val amountResult = extractTotalAmount(lines) ?: return null
        val merchant = extractMerchantName(lines).ifBlank { FALLBACK_DESCRIPTION }
        val fechaIso = extractDateIso(rawText)
        val suggestedCategory = if (merchant != FALLBACK_DESCRIPTION) {
            StatementCategorizer.categorize(
                description = merchant,
                tipo = TipoMovimiento.GASTO,
                availableExpenseCategories = availableCategories
            )
        } else {
            null
        }

        return ParsedReceipt(
            montoOriginal = amountResult.amount,
            moneda = amountResult.moneda,
            descripcion = merchant,
            fechaIso = fechaIso,
            suggestedCategory = suggestedCategory,
            engine = ReceiptEngine.LOCAL_OCR
        )
    }

    private val LOW_PRIORITY_DATE_KEYWORDS = listOf(
        "PUNTOS",
        "SALDO",
        "VENCIMIENTO",
        "VENCE",
        "CADUCA",
        "VALIDO HASTA",
        "RESOLUCION",
        "RES."
    )

    private data class DateCandidate(val iso: String, val priority: Int, val order: Int)

    internal fun extractDateIso(text: String): String? {
        val lines = text.lineSequence().toList()
        val candidates = mutableListOf<DateCandidate>()
        var order = 0

        for (i in lines.indices) {
            val line = lines[i]
            val lineDates = extractDatesFromLine(line)
            if (lineDates.isEmpty()) continue

            val normalized = normalizeUpper(line)
            val prevNormalized = lines.getOrNull(i - 1)?.let(::normalizeUpper).orEmpty()
            val priority = when {
                LOW_PRIORITY_DATE_KEYWORDS.any { it in normalized } -> 10
                "FECHA" in normalized || "EMISION" in normalized || "EMITIDA" in normalized -> 100
                "FECHA" in prevNormalized || "EMISION" in prevNormalized -> 95
                TIME_REGEX.containsMatchIn(line) -> 80
                else -> 50
            }

            for (iso in lineDates) {
                candidates += DateCandidate(iso = iso, priority = priority, order = order++)
            }
        }

        return candidates
            .maxWithOrNull(compareBy<DateCandidate> { it.priority }.thenByDescending { it.order })
            ?.iso
    }

    private fun extractDatesFromLine(line: String): List<String> {
        val found = mutableListOf<String>()
        for (match in DATE_ISO_REGEX.findAll(line)) {
            val year = match.groupValues[1].toIntOrNull()
            val month = match.groupValues[2].toIntOrNull()
            val day = match.groupValues[3].toIntOrNull()
            buildValidIsoDate(year, month, day)?.let { found += it }
        }
        for (match in DATE_SLASH_DMY_REGEX.findAll(line)) {
            val day = match.groupValues[1].toIntOrNull()
            val month = match.groupValues[2].toIntOrNull()
            val rawYear = match.groupValues[3].toIntOrNull()
            val year = if (rawYear != null && rawYear < 100) 2000 + rawYear else rawYear
            buildValidIsoDate(year, month, day)?.let { found += it }
        }
        for (match in DATE_SPANISH_TEXT_REGEX.findAll(line)) {
            val day = match.groupValues[1].toIntOrNull()
            val monthName = normalizeUpper(match.groupValues[2]).lowercase(Locale.ROOT)
            val month = SPANISH_MONTHS[monthName]
            val year = match.groupValues[3].toIntOrNull()
            buildValidIsoDate(year, month, day)?.let { found += it }
        }
        return found
    }

    private fun buildValidIsoDate(year: Int?, month: Int?, day: Int?): String? {
        if (year == null || month == null || day == null) return null
        if (year !in MIN_YEAR..MAX_YEAR || month !in 1..12 || day !in 1..31) return null
        return runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
    }

    private data class AmountCandidate(
        val amount: Double,
        val moneda: Moneda,
        val priority: Int,
        val lineIndex: Int
    )

    private fun extractTotalAmount(lines: List<String>): AmountCandidate? {
        val candidates = lines.indices.mapNotNull { i ->
            extractTotalCandidateAt(lines, i)
        }
        if (candidates.isNotEmpty()) {
            val maxPriority = candidates.maxOf { it.priority }
            return candidates
                .filter { it.priority >= maxPriority - 5 }
                .maxWithOrNull(
                    compareBy<AmountCandidate> { it.priority }
                        .thenBy { it.lineIndex }
                        .thenBy { it.amount }
                )
        }
        return extractFallbackAmount(lines)
    }

    private fun extractTotalCandidateAt(lines: List<String>, index: Int): AmountCandidate? {
        val normalized = normalizeUpper(lines[index])
        val totalPriority = totalKeywordPriority(normalized)
        if (totalPriority <= 0 || isExcludedAmountLine(normalized)) return null

        val sameLine = extractAmountsFromLine(lines[index], allowBareSmall = false)
        if (sameLine.isNotEmpty()) {
            val chosen = sameLine.last()
            return AmountCandidate(
                amount = chosen.first,
                moneda = chosen.second,
                priority = totalPriority,
                lineIndex = index
            )
        }
        // En boletas térmicas el monto suele quedar en la línea siguiente al texto TOTAL.
        for (offset in 1..2) {
            val nextIdx = index + offset
            if (nextIdx >= lines.size) break
            if (isExcludedAmountLine(normalizeUpper(lines[nextIdx]))) break
            val nextAmounts = extractAmountsFromLine(lines[nextIdx], allowBareSmall = false)
            if (nextAmounts.isNotEmpty()) {
                val chosen = nextAmounts.last()
                return AmountCandidate(
                    amount = chosen.first,
                    moneda = chosen.second,
                    priority = totalPriority - 5,
                    lineIndex = nextIdx
                )
            }
        }
        return null
    }

    private fun extractFallbackAmount(lines: List<String>): AmountCandidate? {
        var fallback: AmountCandidate? = null
        for (i in lines.indices) {
            if (isExcludedAmountLine(normalizeUpper(lines[i]))) continue
            val marked = extractAmountsFromLine(lines[i], requireCurrencySymbol = true)
            for ((amount, moneda) in marked) {
                if (fallback == null || amount > fallback.amount) {
                    fallback = AmountCandidate(
                        amount = amount,
                        moneda = moneda,
                        priority = 10,
                        lineIndex = i
                    )
                }
            }
        }
        return fallback
    }

    private fun totalKeywordPriority(normalizedLine: String): Int {
        if ("SUBTOTAL" in normalizedLine ||
            "SUB-TOTAL" in normalizedLine ||
            "SUB TOTAL" in normalizedLine
        ) {
            return 0
        }
        if (STRONG_TOTAL_KEYWORDS.any { it in normalizedLine }) return 100
        if (TOTAL_WORD_REGEX.containsMatchIn(normalizedLine)) return 85
        if (AMOUNT_WORD_REGEX.containsMatchIn(normalizedLine)) return 70
        return 0
    }

    private fun isExcludedAmountLine(normalizedLine: String): Boolean {
        if (STRONG_TOTAL_KEYWORDS.any { it in normalizedLine }) return false
        return EXCLUDED_AMOUNT_LINE_KEYWORDS.any { it in normalizedLine }
    }

    private fun extractAmountsFromLine(
        line: String,
        requireCurrencySymbol: Boolean = false,
        allowBareSmall: Boolean = false
    ): List<Pair<Double, Moneda>> {
        val scrubbed = line
            .replace(RUT_REGEX, " ")
            .replace(DATE_ISO_REGEX, " ")
            .replace(DATE_SLASH_DMY_REGEX, " ")
            .replace(TIME_REGEX, " ")
            .replace(CARD_MASK_REGEX, " ")

        val lineNormalized = normalizeUpper(scrubbed)
        val lineSuggestsUsd = "USD" in lineNormalized ||
            "US$" in lineNormalized ||
            "U\$S" in lineNormalized ||
            "DOLAR" in lineNormalized

        return AMOUNT_TOKEN_REGEX.findAll(scrubbed).mapNotNull { match ->
            parseMatchedAmountToken(
                currencyToken = match.groupValues[1].uppercase(Locale.ROOT),
                rawNumber = match.groupValues[2],
                lineSuggestsUsd = lineSuggestsUsd,
                requireCurrencySymbol = requireCurrencySymbol,
                allowBareSmall = allowBareSmall
            )
        }.toList()
    }

    private fun parseMatchedAmountToken(
        currencyToken: String,
        rawNumber: String,
        lineSuggestsUsd: Boolean,
        requireCurrencySymbol: Boolean,
        allowBareSmall: Boolean
    ): Pair<Double, Moneda>? {
        if (requireCurrencySymbol && currencyToken.isEmpty()) return null
        val moneda = if (currencyToken in setOf("US$", "USD", "U\$S") || lineSuggestsUsd) {
            Moneda.USD
        } else {
            Moneda.CLP
        }
        val parsed = parseAmountValue(rawNumber, moneda) ?: return null
        val isBareSmallClp = moneda == Moneda.CLP && !allowBareSmall && currencyToken.isEmpty()
        if (!isPlausibleAmount(parsed, moneda) || (isBareSmallClp && parsed < 50.0)) return null
        return parsed to moneda
    }

    internal fun parseAmountValue(raw: String, moneda: Moneda): Double? {
        val clean = raw
            .replace(NON_AMOUNT_CHAR_REGEX, "")
            .trim('.', ',')
        if (clean.isBlank()) return null

        val parsed = if (moneda == Moneda.USD) {
            parseUsdAmountValue(clean)
        } else {
            parseClpAmountValue(clean)
        }
        return parsed?.takeIf { it.isFinite() }
    }

    private fun parseUsdAmountValue(clean: String): Double? {
        val hasDot = '.' in clean
        val hasComma = ',' in clean
        val normalizedNumber = when {
            hasDot && hasComma -> if (clean.lastIndexOf('.') > clean.lastIndexOf(',')) {
                clean.replace(",", "")
            } else {
                clean.replace(".", "").replace(",", ".")
            }

            hasComma -> {
                val afterComma = clean.substringAfterLast(',')
                if (!THOUSANDS_COMMA_REGEX.matches(clean) && afterComma.length in 1..2) {
                    clean.replace(",", ".")
                } else {
                    clean.replace(",", "")
                }
            }

            hasDot -> if (THOUSANDS_DOT_REGEX.matches(clean)) clean.replace(".", "") else clean

            else -> clean
        }
        return normalizedNumber.toDoubleOrNull()
    }

    private fun parseClpAmountValue(clean: String): Double? {
        val hasDot = '.' in clean
        val hasComma = ',' in clean
        return when {
            hasDot && hasComma -> {
                val normalized = if (clean.lastIndexOf(',') > clean.lastIndexOf('.')) {
                    clean.replace(".", "").replace(",", ".")
                } else {
                    clean.replace(",", "")
                }
                normalized.toDoubleOrNull()?.roundToLong()?.toDouble()
            }

            hasDot -> parseSingleSeparatorClp(clean, '.', THOUSANDS_DOT_REGEX)

            hasComma -> parseSingleSeparatorClp(clean, ',', THOUSANDS_COMMA_REGEX)

            else -> clean.toDoubleOrNull()
        }
    }

    private fun parseSingleSeparatorClp(
        clean: String,
        separator: Char,
        thousandsRegex: Regex
    ): Double? {
        val trailingMatch = TRAILING_DECIMAL_REGEX.matchEntire(clean)
        return when {
            thousandsRegex.matches(
                clean
            ) -> clean.replace(separator.toString(), "").toDoubleOrNull()

            trailingMatch != null -> {
                val intDigits = trailingMatch.groupValues[1].replace(".", "").replace(",", "")
                val fracDigits = trailingMatch.groupValues[3]
                "$intDigits.$fracDigits".toDoubleOrNull()?.roundToLong()?.toDouble()
            }

            else -> clean.replace(separator.toString(), "").toDoubleOrNull()
        }
    }

    private fun isPlausibleAmount(amount: Double, moneda: Moneda): Boolean {
        if (!amount.isFinite() || amount <= 0.0) return false
        return if (moneda == Moneda.USD) {
            amount <= MAX_USD_AMOUNT
        } else {
            amount <= MAX_CLP_AMOUNT
        }
    }

    private fun extractMerchantName(lines: List<String>): String = lines
        .take(10)
        .asSequence()
        .filter(::isCandidateMerchantLine)
        .map(::formatMerchantName)
        .firstOrNull { it.length >= 3 }
        .orEmpty()

    private fun isCandidateMerchantLine(line: String): Boolean {
        val normalized = normalizeUpper(line)
        val hasNoise = HEADER_NOISE_KEYWORDS.any { it in normalized } ||
            RUT_REGEX.containsMatchIn(line) ||
            DATE_SLASH_DMY_REGEX.containsMatchIn(line) ||
            DATE_ISO_REGEX.containsMatchIn(line) ||
            totalKeywordPriority(normalized) > 0
        if (hasNoise) return false
        val letterCount = LETTERS_REGEX.findAll(line).count()
        val digitCount = DIGITS_REGEX.findAll(line).count()
        return letterCount >= 3 && digitCount <= letterCount
    }

    private fun formatMerchantName(raw: String): String {
        val cleaned = StatementCategorizer.cleanDescription(raw)
            .replace(LEGAL_SUFFIX_REGEX, "")
            .replace(MERCHANT_DISALLOWED_CHARS_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', '.', '/', ',')
            .take(MAX_DESCRIPTION_LENGTH)
        if (cleaned.isBlank()) return ""

        val letters = cleaned.filter { it.isLetter() }
        val isMostlyUpper = letters.isNotEmpty() &&
            letters.count { it.isUpperCase() } >= (letters.length * 0.8)
        if (!isMostlyUpper) return cleaned

        return cleaned
            .lowercase(CHILE_LOCALE)
            .split(" ")
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) {
                        ch.titlecase(CHILE_LOCALE)
                    } else {
                        ch.toString()
                    }
                }
            }
    }

    private fun normalizeUpper(text: String): String = ValidationUtils.normalizeUpper(text)
}
