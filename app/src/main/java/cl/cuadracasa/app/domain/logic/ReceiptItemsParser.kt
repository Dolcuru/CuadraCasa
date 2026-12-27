package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.ParsedReceiptDetailed
import cl.cuadracasa.app.domain.model.ParsedReceiptItem
import com.google.gson.JsonParser
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Parser puro (100% local, sin dependencias Android) para extraer ítems individuales,
 * descuentos por ítem, propina, descuentos globales y total de boletas chilenas
 * desde Gemini Nano o ML Kit OCR.
 */
object ReceiptItemsParser {

    private const val FALLBACK_TITLE = "Boleta escaneada"
    private const val MAX_ITEM_NAME_LENGTH = 56
    private const val MAX_CLP_ITEM = 20_000_000L
    private const val MIN_CLP_ITEM = 50L
    private const val MAX_QUANTITY = 30

    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val LETTERS_REGEX = Regex("[A-Za-zÁÉÍÓÚÑáéíóúñ]")
    private val RUT_REGEX = Regex("\\b\\d{1,2}[.,]\\d{3}[.,]\\d{3}-[\\dkK]\\b")
    private val TIME_REGEX = Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b")
    private val LEADING_QTY_REGEX = Regex(
        "^(\\d{1,2})\\s*(?:[xX×*]|UN|U\\.?|UND)?\\s+(.+)$"
    )
    private val TRAILING_PRICE_REGEX = Regex(
        """^(.*?)\s+(?:(-)\s*(?:\$|CLP)?\s*|(?:\$|CLP)\s*(-)?\s*)?(\d{1,3}(?:[.,]\d{3})+|\d{2,7})\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_QTY_MULTIPLIER_REGEX = Regex(
        """\b(\d{1,2})\s*[xX×]\s*\$?\s*(\d{1,3}(?:[.,]\d{3})+|\d{2,7})\b"""
    )

    // Códigos de barra EAN/PLU (continuos o partidos por espacio, con posible basura OCR corta delante)
    private val LEADING_BARCODE_WITH_JUNK_REGEX = Regex(
        """^(?:[^\s\d]{1,3}\s+)?\d{6,14}(?:\s+\d{4,8})?\s+(?:([A-Za-z])\s+)?"""
    )
    private val EMBEDDED_BARCODE_REGEX = Regex("""\b\d{8,14}\b""")
    private val TRAILING_CURRENCY_NOISE_REGEX =
        Regex("""[\s$]+(?:CLP)?$""", RegexOption.IGNORE_CASE)
    private val MIXED_CASE_ARTIFACT_REGEX = Regex("""^[A-Z][a-z]+[A-Z][a-zA-Z]*$""")

    private val NON_ITEM_KEYWORDS = listOf(
        "TOTAL",
        "SUBTOTAL",
        "SUB-TOTAL",
        "SUB TOTAL",
        "NETO",
        "EXENTO",
        "IVA",
        "I.V.A",
        "PROPINA",
        "SUGERIDA",
        "VUELTO",
        "CAMBIO",
        "EFECTIVO",
        "TARJETA",
        "TAR CREDITO",
        "TAR DEBITO",
        "DEBITO",
        "CREDITO",
        "TRANSBANK",
        "REDCOMPRA",
        "WEBPAY",
        "GETNET",
        "SUMUP",
        "R.U.T",
        "RUT:",
        "RUT ",
        "FOLIO",
        "BOLETA",
        "FACTURA",
        "COMPROBANTE",
        "CAJA",
        "CAJERO",
        "MESA",
        "GARZON",
        "MESERO",
        "VENDEDOR",
        "FECHA",
        "HORA",
        "AUTORIZACION",
        "OPERACION",
        "CODIGO",
        "TIMBRE",
        "S.I.I",
        "SII ",
        "PUNTOS",
        "SALDO",
        "GRACIAS",
        "DIRECCION",
        "SUCURSAL",
        "FONO",
        "TELEFONO",
        "CANTIDAD",
        "DESCRIPCION",
        "PRECIO",
        "ARTICULOS",
        "ARTIC VEND",
        "ATENDIDO POR",
        "NUM OPER",
        "COD AUTO",
        "NUMERO UNICO"
    )

    private val TIP_KEYWORDS = listOf("PROPINA", "TIP", "SERVICIO SUGERIDO")
    private val ITEM_DISCOUNT_KEYWORDS = listOf(
        "RF LLEVE",
        "RF PRECIO",
        "PRECIO ANTES",
        "DESCUENTO",
        "DESC.",
        "DESC ",
        "DTO",
        "AHORRO",
        "CUPON",
        "OFERTA",
        "PROMO",
        "REB."
    )
    private val SUBTOTAL_KEYWORDS = listOf("SUBTOTAL", "SUB-TOTAL", "SUB TOTAL", "CONSUMO")
    private val TOTALS_BOUNDARY_KEYWORDS = listOf(
        "SUBTOTAL",
        "SUB-TOTAL",
        "SUB TOTAL",
        "TOTAL AFECTO",
        "TOTAL EXENTO",
        "TOTAL IVA",
        "TOTAL A PAGAR",
        "TOTAL $"
    )

    private val KNOWN_RETAIL_BANNERS = listOf(
        "SUPER BODEGA ACUENTA" to "Super Bodega Acuenta",
        "BODEGA ACUENTA" to "Super Bodega Acuenta",
        "ACUENTA" to "Super Bodega Acuenta",
        "LIDER EXPRESS" to "Lider Express",
        "HIPER LIDER" to "Lider",
        "LIDER" to "Lider",
        "SANTA ISABEL" to "Santa Isabel",
        "JUMBO" to "Jumbo",
        "UNIMARC" to "Unimarc",
        "TOTTUS" to "Tottus",
        "MAYORISTA 10" to "Mayorista 10",
        "ALVI" to "Alvi",
        "OXXO" to "Oxxo",
        "OK MARKET" to "OK Market",
        "CRUZ VERDE" to "Cruz Verde",
        "SALCOBRAND" to "Salcobrand",
        "FARMACIAS AHUMADA" to "Farmacias Ahumada",
        "SODIMAC" to "Sodimac",
        "EASY" to "Easy"
    )

    fun parseGeminiItemsJson(rawResponse: String): ParsedReceiptDetailed? {
        val start = rawResponse.indexOf('{')
        val end = rawResponse.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonStr = rawResponse.substring(start, end + 1)

        val root = runCatching { JsonParser.parseString(jsonStr).asJsonObject }.getOrNull()
            ?: return null

        val comercio = root.get("comercio")
            ?.takeIf { !it.isJsonNull }
            ?.asString
            ?.trim()
            ?.take(MAX_ITEM_NAME_LENGTH)
            .orEmpty()
            .ifBlank { FALLBACK_TITLE }

        val fechaIso = root.get("fecha")
            ?.takeIf { !it.isJsonNull }
            ?.asString
            ?.trim()
            ?.takeIf { Regex("""^\d{4}-\d{2}-\d{2}$""").matches(it) }

        val rawItems = root.getAsJsonArray("items")
        val items = mutableListOf<ParsedReceiptItem>()
        if (rawItems != null) {
            for (element in rawItems) {
                if (!element.isJsonObject) continue
                val obj = element.asJsonObject
                val nombre = obj.get("nombre")?.takeIf { !it.isJsonNull }?.asString
                    ?: obj.get("descripcion")?.takeIf { !it.isJsonNull }?.asString
                    ?: continue
                val cleanName = cleanItemName(nombre)
                if (cleanName.isBlank()) continue
                val cantidad = obj.get("cantidad")
                    ?.takeIf { !it.isJsonNull }
                    ?.let { runCatching { it.asInt }.getOrNull() }
                    ?.coerceIn(1, MAX_QUANTITY)
                    ?: 1
                val priceClp = readClpField(obj, "precio")
                    ?: readClpField(obj, "precio_total")
                    ?: readClpField(obj, "monto")
                    ?: continue
                val itemDiscount = readClpField(obj, "descuento")?.let(::abs)?.coerceAtLeast(0L)
                    ?: 0L
                if (priceClp in MIN_CLP_ITEM..MAX_CLP_ITEM) {
                    items += ParsedReceiptItem(
                        nombre = cleanName,
                        cantidad = cantidad,
                        precioTotalClp = priceClp,
                        descuentoAplicadoClp = itemDiscount
                    )
                }
            }
        }

        val subtotalClp = readClpField(root, "subtotal")
        val propinaClp = readClpField(root, "propina")?.coerceAtLeast(0L)
        val descuentoClp = readClpField(root, "descuento")?.let(::abs)
        val totalClp = readClpField(root, "total")
            ?: readClpField(root, "monto")
            ?: items.sumOf { it.precioTotalClp }.takeIf { it > 0L }

        if (items.isEmpty() && (totalClp == null || totalClp <= 0L)) return null

        return ParsedReceiptDetailed(
            comercio = comercio,
            fechaIso = fechaIso,
            items = items,
            subtotalClp = subtotalClp,
            propinaClp = propinaClp,
            descuentoClp = descuentoClp,
            totalClp = totalClp,
            engine = ReceiptEngine.GEMINI_NANO
        )
    }

    fun parseOcrItemsText(rawText: String): ParsedReceiptDetailed? {
        val lines = rawText
            .lineSequence()
            .map { it.replace(MULTI_SPACE_REGEX, " ").trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return null

        val summary = ReceiptTextParser.parseOcrText(rawText)
        val summaryTotalClp = summary
            ?.takeIf { it.moneda == Moneda.CLP }
            ?.montoOriginal
            ?.roundToLong()

        var propinaClp: Long? = null
        var globalDescuentoClp: Long? = null
        var subtotalClp: Long? = null
        var reachedTotalsSection = false
        val items = mutableListOf<ParsedReceiptItem>()

        for (line in lines) {
            val normalized = normalizeUpper(line)

            if (TIP_KEYWORDS.any { normalized.contains(it) }) {
                val amount = extractTrailingClp(line)?.first
                if (amount != null && amount in MIN_CLP_ITEM..MAX_CLP_ITEM) {
                    propinaClp = amount
                }
                continue
            }

            if (items.isNotEmpty() && TOTALS_BOUNDARY_KEYWORDS.any { normalized.contains(it) }) {
                reachedTotalsSection = true
            }

            val trailing = extractTrailingClp(line)
            val isDiscountLine = (trailing != null && trailing.second) ||
                ITEM_DISCOUNT_KEYWORDS.any { normalized.contains(it) }

            if (isDiscountLine && trailing != null) {
                val discountAmount = trailing.first
                if (discountAmount in MIN_CLP_ITEM..MAX_CLP_ITEM) {
                    if (!reachedTotalsSection && items.isNotEmpty()) {
                        val lastIdx = items.lastIndex
                        val prev = items[lastIdx]
                        val applied = discountAmount.coerceAtMost(prev.precioTotalClp)
                        items[lastIdx] = prev.copy(
                            precioTotalClp = (prev.precioTotalClp - applied).coerceAtLeast(0L),
                            descuentoAplicadoClp = prev.descuentoAplicadoClp + applied
                        )
                    } else {
                        globalDescuentoClp = (globalDescuentoClp ?: 0L) + discountAmount
                    }
                }
                continue
            }

            if (SUBTOTAL_KEYWORDS.any { normalized.contains(it) } &&
                !normalized.contains("TOTAL A PAGAR")
            ) {
                val amount = trailing?.first
                if (amount != null && amount in MIN_CLP_ITEM..MAX_CLP_ITEM) {
                    subtotalClp = amount
                }
                continue
            }

            if (reachedTotalsSection || isNonItemLine(normalized, line)) continue

            parseItemLine(line)?.let { parsedItem ->
                if (summaryTotalClp == null || parsedItem.precioTotalClp <= summaryTotalClp) {
                    items += parsedItem
                }
            }
        }

        val itemsSum = items.sumOf { it.precioTotalClp }
        val resolvedTotal = summaryTotalClp ?: itemsSum.takeIf { it > 0L }
        if (items.isEmpty() && (resolvedTotal == null || resolvedTotal <= 0L)) return null

        val comercio = resolveMerchantName(lines, summary?.descripcion)

        return ParsedReceiptDetailed(
            comercio = comercio,
            fechaIso = summary?.fechaIso,
            items = items,
            subtotalClp = subtotalClp ?: itemsSum.takeIf { it > 0L },
            propinaClp = propinaClp,
            descuentoClp = globalDescuentoClp,
            totalClp = resolvedTotal,
            engine = ReceiptEngine.LOCAL_OCR
        )
    }

    private fun resolveMerchantName(lines: List<String>, summaryMerchant: String?): String {
        val normalizedFull = lines.joinToString("\n") { normalizeUpper(it) }
        for ((pattern, friendlyName) in KNOWN_RETAIL_BANNERS) {
            if (Regex("""(?<![A-Z0-9])${Regex.escape(pattern)}(?![A-Z0-9])""")
                    .containsMatchIn(normalizedFull)
            ) {
                return friendlyName
            }
        }
        val cleanSummary = summaryMerchant?.trim().orEmpty()
        if (cleanSummary.isNotBlank() &&
            cleanSummary != "Compra en boleta" &&
            !isLikelyCornerArtifact(cleanSummary)
        ) {
            return cleanSummary
        }
        return FALLBACK_TITLE
    }

    private fun isLikelyCornerArtifact(name: String): Boolean {
        if (' ' in name) return false
        return name.length <= 6 && MIXED_CASE_ARTIFACT_REGEX.matches(name)
    }

    private fun parseItemLine(line: String): ParsedReceiptItem? {
        val match = TRAILING_PRICE_REGEX.matchEntire(line.trim()) ?: return null
        val leftPart = match.groupValues[1].trim()
        val isNegative = match.groupValues[2] == "-" || match.groupValues[3] == "-"
        val priceClp = parseClpToken(match.groupValues[4]) ?: return null

        if (isNegative) return null
        if (priceClp !in MIN_CLP_ITEM..MAX_CLP_ITEM) return null
        if (!LETTERS_REGEX.containsMatchIn(leftPart)) return null

        // Si trae "2 x $4.500" o "2X2.750" embebido antes del precio total
        var workingLeft = leftPart
        var quantity = 1

        val inlineQty = INLINE_QTY_MULTIPLIER_REGEX.find(workingLeft)
        if (inlineQty != null) {
            val qty = inlineQty.groupValues[1].toIntOrNull()
            if (qty != null && qty in 1..MAX_QUANTITY) {
                quantity = qty
                workingLeft = workingLeft.removeRange(inlineQty.range).trim()
            }
        } else {
            val leadMatch = LEADING_QTY_REGEX.matchEntire(workingLeft)
            if (leadMatch != null) {
                val qty = leadMatch.groupValues[1].toIntOrNull()
                val rest = leadMatch.groupValues[2].trim()
                if (qty != null && qty in 1..MAX_QUANTITY && LETTERS_REGEX.containsMatchIn(rest)) {
                    quantity = qty
                    workingLeft = rest
                }
            }
        }

        // Quitar precio unitario suelto al final del nombre (ej. "Pisco Sour 5.990" antes de "11.980")
        val trailingUnit = TRAILING_PRICE_REGEX.matchEntire(workingLeft)
        if (trailingUnit != null && LETTERS_REGEX.containsMatchIn(trailingUnit.groupValues[1])) {
            val unitVal = parseClpToken(trailingUnit.groupValues[4])
            if (unitVal != null && unitVal > 0L &&
                (unitVal == priceClp || unitVal * quantity == priceClp)
            ) {
                workingLeft = trailingUnit.groupValues[1].trim()
            }
        }

        val cleanName = cleanItemName(workingLeft)
        if (cleanName.length < 2) return null

        return ParsedReceiptItem(
            nombre = cleanName,
            cantidad = quantity,
            precioTotalClp = priceClp
        )
    }

    private fun extractTrailingClp(line: String): Pair<Long, Boolean>? {
        val match = TRAILING_PRICE_REGEX.matchEntire(line.trim()) ?: return null
        val isNegative = match.groupValues[2] == "-" || match.groupValues[3] == "-"
        val amount = parseClpToken(match.groupValues[4]) ?: return null
        return amount to isNegative
    }

    private fun isNonItemLine(normalizedUpper: String, rawLine: String): Boolean {
        if (RUT_REGEX.containsMatchIn(rawLine)) return true
        if (TIME_REGEX.containsMatchIn(rawLine)) return true
        return NON_ITEM_KEYWORDS.any { normalizedUpper.contains(it) }
    }

    private fun parseClpToken(raw: String): Long? {
        val clean = raw.replace(".", "").replace(",", "").trim()
        return clean.toLongOrNull()
    }

    private fun readClpField(obj: com.google.gson.JsonObject, key: String): Long? {
        val el = obj.get(key) ?: return null
        if (el.isJsonNull) return null
        if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) {
            return runCatching { el.asDouble.roundToLong() }.getOrNull()
        }
        val str = runCatching { el.asString }.getOrNull()?.trim().orEmpty()
        if (str.isBlank()) return null
        val digits = str.replace("$", "").replace("CLP", "", ignoreCase = true)
            .replace(".", "").replace(",", "").trim()
        return digits.toLongOrNull()
    }

    internal fun cleanItemName(raw: String): String {
        var working = raw.replace(MULTI_SPACE_REGEX, " ").trim()
        // Quitar código de barras inicial (ej. "2106330000005 V HUACHALOMO", "7802351 002572 PEPINILLO", "ág 7805000322007 QUIX 1.2LT")
        working = LEADING_BARCODE_WITH_JUNK_REGEX.replaceFirst(working, "")
        working = EMBEDDED_BARCODE_REGEX.replace(working, " ")
        working = TRAILING_CURRENCY_NOISE_REGEX.replace(working, "")
        val cleaned = working
            .replace(MULTI_SPACE_REGEX, " ")
            .trim(' ', '-', ':', '.', '*', '|', '/', '$')
        if (cleaned.isBlank()) return ""
        val capped = cleaned.take(MAX_ITEM_NAME_LENGTH)
        val upperLetters = capped.count { it.isUpperCase() }
        val totalLetters = capped.count { it.isLetter() }
        return if (totalLetters >= 4 && upperLetters == totalLetters) {
            capped.lowercase(Locale.forLanguageTag("es-CL"))
                .replaceFirstChar { it.titlecase(Locale.forLanguageTag("es-CL")) }
        } else {
            capped
        }
    }

    private fun normalizeUpper(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return COMBINING_MARKS_REGEX.replace(decomposed, "").uppercase(Locale.ROOT)
    }
}
