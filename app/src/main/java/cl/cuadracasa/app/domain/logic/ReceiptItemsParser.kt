package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.ParsedReceiptDetailed
import cl.cuadracasa.app.domain.model.ParsedReceiptItem
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Parser puro (100% local, sin dependencias Android) para extraer ítems individuales,
 * pesos por kilo, multiplicadores de cantidad, descuentos por ítem, propina, descuentos globales
 * y total de boletas chilenas (Cencosud/Jumbo/Santa Isabel, Walmart/Lider/Acuenta, restaurantes)
 * desde Gemini Nano o ML Kit OCR.
 */
object ReceiptItemsParser {

    private const val FALLBACK_TITLE = "Boleta escaneada"
    private const val MAX_ITEM_NAME_LENGTH = 56
    private const val MAX_CLP_ITEM = 20_000_000L
    private const val MIN_CLP_ITEM = 50L
    private const val MAX_QUANTITY = 30
    private const val RECONCILE_TOLERANCE_CLP = 10L

    private val CHILE_LOCALE: Locale = Locale.forLanguageTag("es-CL")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val LETTERS_REGEX = Regex("[A-Za-zÁÉÍÓÚÑáéíóúñ]")
    private val RUT_REGEX = Regex("\\b\\d{1,2}[.,]\\d{3}[.,]\\d{3}-[\\dkK]\\b")
    private val TIME_REGEX = Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b")
    private val LEADING_QTY_REGEX = Regex(
        "^(\\d{1,2})\\s*(?:[xX×*]|UN|U\\.?|UND)?\\s+(.+)$"
    )
    private val TRAILING_PRICE_REGEX = Regex(
        """^(.*?)\s+(?:(-{1,2})\s*(?:\$|CLP|[A-Z]-)?\s*|([A-Z]-)\s*|(?:\$|CLP)\s*(-{1,2})?\s*)?(\d{1,3}(?:[.,]\d{3})+|\d{2,7})(-)?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_QTY_MULTIPLIER_REGEX = Regex(
        """\b(\d{1,2})\s*[xX×]\s*\$?\s*(\d{1,3}(?:[.,]\d{3})+|\d{2,7})\b"""
    )

    // Líneas auxiliares previas en boletas Cencosud/Jumbo/Santa Isabel:
    // "1,188 KG X $2.090" o "0,190 KG X $5. 990" (OCR a veces inserta espacio tras el punto)
    private val PRECEDING_WEIGHT_RATE_REGEX = Regex(
        """^(\d{1,3}[.,]\s*\d{1,3})\s*(KG|KGS|GR|G|LT|L)\s*[xX×*]\s*\$?\s*(\d{1,3}(?:[.,]\s*\d{3})+|\d{2,7})\s*$""",
        RegexOption.IGNORE_CASE
    )

    // Líneas auxiliares posteriores en boletas Walmart/Lider/Acuenta: "x 1.373 KG"
    private val TRAILING_WEIGHT_ONLY_REGEX = Regex(
        """^[xX×*]?\s*(\d{1,3}[.,]\s*\d{1,3})\s*(KG|KGS|GR|G)\s*$""",
        RegexOption.IGNORE_CASE
    )

    // Líneas auxiliares previas de cantidad por precio unitario: "2 X $3.290", "2 X $3. 290"
    private val PRECEDING_QTY_RATE_REGEX = Regex(
        """^(\d{1,2})\s*(?:UN|U\.?|UND)?\s*[xX×*]\s*\$?\s*(\d{1,3}(?:[.,]\s*\d{3})+|\d{2,7})\s*$""",
        RegexOption.IGNORE_CASE
    )

    // Línea puente de código en boletas Walmart ("CODIGO: 7803468002905")
    private val BARCODE_HEADER_LINE_REGEX =
        Regex("""^CODIGO\s*:?\s*\d{6,16}$""", RegexOption.IGNORE_CASE)

    // Códigos de barra EAN/PLU (continuos o partidos por espacio, con posible basura OCR corta delante)
    private val LEADING_BARCODE_WITH_JUNK_REGEX = Regex(
        """^(?:[^\s\d]{1,3}\s+)?\d{6,14}(?:\s+\d{4,8})?\s+(?:([A-Za-z])\s+)?"""
    )
    private val EMBEDDED_BARCODE_REGEX = Regex("""\b\d{8,14}\b""")
    private val TRAILING_CURRENCY_NOISE_REGEX =
        Regex("""[\s$]+(?:CLP)?$""", RegexOption.IGNORE_CASE)
    private val MIXED_CASE_ARTIFACT_REGEX = Regex("""^[A-Z][a-z]+[A-Z][a-zA-Z]*$""")
    private val WEIGHT_ALREADY_PRESENT_REGEX =
        Regex("""\(\d+[.,]\d+\s*(?:kg|g|l)\)""", RegexOption.IGNORE_CASE)

    private val NON_ITEM_KEYWORDS = listOf(
        "TOTAL",
        "SUBTOTAL",
        "SUB-TOTAL",
        "SUB TOTAL",
        "NETO",
        "AFECTO",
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
        "T. CREDITO",
        "TAR DEBITO",
        "T. DEBITO",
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
        "LOC ",
        "LOC.",
        "LOCAL ",
        "AV.",
        "AVDA",
        "CALLE ",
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
        "NUMERO UNICO",
        "EXTRA JUMBO"
    )

    private val TIP_KEYWORDS = listOf("PROPINA", "TIP", "SERVICIO SUGERIDO")
    private val ITEM_DISCOUNT_KEYWORDS = listOf(
        "TMP OFERTA",
        "TMP ",
        "RF LLEVE",
        "RF PRECIO",
        "PRECIO ANTES",
        "DESCUENTO",
        "DESCUENTOS",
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

    private val KNOWN_RETAIL_BANNER_REGEXES: List<Pair<Regex, String>> =
        KNOWN_RETAIL_BANNERS.map { (pattern, friendlyName) ->
            Regex("""(?<![A-Z0-9])${Regex.escape(pattern)}(?![A-Z0-9])""") to friendlyName
        }

    private val lenientJson = Json { isLenient = true }

    private fun JsonObject.stringOrNull(key: String): String? = (get(key) as? JsonPrimitive)
        ?.takeIf { it !is JsonNull }
        ?.content
        ?.trim()
        ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }

    fun parseGeminiItemsJson(rawResponse: String): ParsedReceiptDetailed? {
        val start = rawResponse.indexOf('{')
        val end = rawResponse.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonStr = rawResponse.substring(start, end + 1)

        val root = runCatching { lenientJson.parseToJsonElement(jsonStr) }
            .getOrNull() as? JsonObject
            ?: return null

        val comercio = root.stringOrNull("comercio")
            ?.take(MAX_ITEM_NAME_LENGTH)
            .orEmpty()
            .ifBlank { FALLBACK_TITLE }

        val fechaIso = root.stringOrNull("fecha")
            ?.let { rawDate -> runCatching { LocalDate.parse(rawDate).toString() }.getOrNull() }

        val rawItems = root["items"] as? JsonArray
        val items = mutableListOf<ParsedReceiptItem>()
        if (rawItems != null) {
            for (element in rawItems) {
                val obj = element as? JsonObject ?: continue
                val nombre = obj.stringOrNull("nombre")
                    ?: obj.stringOrNull("descripcion")
                    ?: continue
                val cleanName = cleanItemName(nombre)
                if (cleanName.isBlank()) continue
                val cantidad = (obj["cantidad"] as? JsonPrimitive)
                    ?.takeIf { it !is JsonNull }
                    ?.intOrNull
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
        val rawRootDiscount = readClpField(root, "descuento")?.let(::abs)?.takeIf { it > 0L }
        val totalClp = readClpField(root, "total")
            ?: readClpField(root, "monto")
            ?: items.sumOf { it.precioTotalClp }.takeIf { it > 0L }

        if (items.isEmpty() && (totalClp == null || totalClp <= 0L)) return null

        val resolvedGlobalDiscount = reconcileGlobalDiscount(
            items = items,
            footerDiscountClp = rawRootDiscount,
            tipClp = propinaClp ?: 0L,
            summaryTotalClp = totalClp
        )

        return ParsedReceiptDetailed(
            comercio = comercio,
            fechaIso = fechaIso,
            items = items,
            subtotalClp = subtotalClp,
            propinaClp = propinaClp,
            descuentoClp = resolvedGlobalDiscount,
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
        var footerDiscountClp: Long? = null
        var subtotalClp: Long? = null
        var reachedTotalsSection = false
        var pendingWeightLabel: String? = null
        var pendingQty: Int? = null
        val items = mutableListOf<ParsedReceiptItem>()

        for (line in lines) {
            val normalized = normalizeUpper(line)

            if (TIP_KEYWORDS.any { normalized.contains(it) }) {
                val amount = extractTrailingClp(line)?.first
                if (amount != null && amount in MIN_CLP_ITEM..MAX_CLP_ITEM) {
                    propinaClp = amount
                }
                pendingWeightLabel = null
                pendingQty = null
                continue
            }

            if (items.isNotEmpty() && TOTALS_BOUNDARY_KEYWORDS.any { normalized.contains(it) }) {
                reachedTotalsSection = true
                pendingWeightLabel = null
                pendingQty = null
            }

            // 1. Líneas de peso o multiplicador previas (Jumbo/Cencosud) o posteriores (Walmart/Acuenta)
            if (!reachedTotalsSection) {
                val precedingWeight = PRECEDING_WEIGHT_RATE_REGEX.matchEntire(line)
                if (precedingWeight != null) {
                    pendingWeightLabel = formatWeightLabel(
                        rawQuantity = precedingWeight.groupValues[1],
                        rawUnit = precedingWeight.groupValues[2]
                    )
                    pendingQty = null
                    continue
                }

                val precedingQty = PRECEDING_QTY_RATE_REGEX.matchEntire(line)
                if (precedingQty != null) {
                    val qty = precedingQty.groupValues[1].toIntOrNull()
                    if (qty != null && qty in 1..MAX_QUANTITY) {
                        pendingQty = qty
                    }
                    pendingWeightLabel = null
                    continue
                }

                val trailingWeight = TRAILING_WEIGHT_ONLY_REGEX.matchEntire(line)
                if (trailingWeight != null) {
                    if (items.isNotEmpty()) {
                        val weightLabel = formatWeightLabel(
                            rawQuantity = trailingWeight.groupValues[1],
                            rawUnit = trailingWeight.groupValues[2]
                        )
                        if (weightLabel != null) {
                            val lastIdx = items.lastIndex
                            val prev = items[lastIdx]
                            items[lastIdx] = prev.copy(
                                nombre = appendWeightToName(prev.nombre, weightLabel)
                            )
                        }
                    }
                    continue
                }

                if (BARCODE_HEADER_LINE_REGEX.matches(normalized)) {
                    continue
                }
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
                        footerDiscountClp = (footerDiscountClp ?: 0L) + discountAmount
                    }
                }
                pendingWeightLabel = null
                pendingQty = null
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

            if (reachedTotalsSection || isNonItemLine(normalized, line)) {
                pendingWeightLabel = null
                pendingQty = null
                continue
            }

            val parsedItem = parseItemLine(line)
            if (parsedItem != null &&
                (summaryTotalClp == null || parsedItem.precioTotalClp <= summaryTotalClp)
            ) {
                val enrichedName = pendingWeightLabel?.let { label ->
                    appendWeightToName(parsedItem.nombre, label)
                } ?: parsedItem.nombre
                val enrichedQty = if (parsedItem.cantidad == 1 && pendingQty != null) {
                    pendingQty
                } else {
                    parsedItem.cantidad
                }
                items += parsedItem.copy(
                    nombre = enrichedName,
                    cantidad = enrichedQty
                )
            }
            pendingWeightLabel = null
            pendingQty = null
        }

        val itemsSum = items.sumOf { it.precioTotalClp }
        val resolvedTotal = summaryTotalClp ?: itemsSum.takeIf { it > 0L }
        if (items.isEmpty() && (resolvedTotal == null || resolvedTotal <= 0L)) return null

        val resolvedGlobalDiscount = reconcileGlobalDiscount(
            items = items,
            footerDiscountClp = footerDiscountClp,
            tipClp = propinaClp ?: 0L,
            summaryTotalClp = resolvedTotal
        )

        val comercio = resolveMerchantName(lines, summary?.descripcion)

        return ParsedReceiptDetailed(
            comercio = comercio,
            fechaIso = summary?.fechaIso,
            items = items,
            subtotalClp = subtotalClp ?: itemsSum.takeIf { it > 0L },
            propinaClp = propinaClp,
            descuentoClp = resolvedGlobalDiscount,
            totalClp = resolvedTotal,
            engine = ReceiptEngine.LOCAL_OCR
        )
    }

    /**
     * Evalúa si los ítems extraídos + propina - descuento global cuadran con el total impreso.
     */
    internal fun isReconciledWithTotal(parsed: ParsedReceiptDetailed): Boolean {
        val total = parsed.totalClp ?: return false
        if (total <= 0L || parsed.items.isEmpty()) return false
        val computed = parsed.items.sumOf { it.precioTotalClp } +
            (parsed.propinaClp ?: 0L) -
            (parsed.descuentoClp ?: 0L)
        return abs(computed - total) <= RECONCILE_TOLERANCE_CLP
    }

    /**
     * Elige automáticamente el mejor resultado entre OCR local y Gemini Nano priorizando
     * el motor cuyos ítems cuadren exactamente con el TOTAL impreso de la boleta.
     */
    internal fun chooseBestResult(
        primary: ParsedReceiptDetailed?,
        secondary: ParsedReceiptDetailed?
    ): ParsedReceiptDetailed? {
        if (primary == null) return secondary
        if (secondary == null) return primary
        if (primary.items.isEmpty() && secondary.items.isNotEmpty()) return secondary
        if (secondary.items.isEmpty() && primary.items.isNotEmpty()) return primary

        val primaryReconciled = isReconciledWithTotal(primary)
        val secondaryReconciled = isReconciledWithTotal(secondary)
        return when {
            primaryReconciled && !secondaryReconciled -> primary

            secondaryReconciled && !primaryReconciled -> secondary

            else -> {
                val primaryDiff = reconciliationDiff(primary)
                val secondaryDiff = reconciliationDiff(secondary)
                if (secondaryDiff < primaryDiff) secondary else primary
            }
        }
    }

    private fun reconciliationDiff(parsed: ParsedReceiptDetailed): Long {
        val total = parsed.totalClp ?: return Long.MAX_VALUE
        if (parsed.items.isEmpty()) return Long.MAX_VALUE
        val computed = parsed.items.sumOf { it.precioTotalClp } +
            (parsed.propinaClp ?: 0L) -
            (parsed.descuentoClp ?: 0L)
        return abs(computed - total)
    }

    private fun reconcileGlobalDiscount(
        items: List<ParsedReceiptItem>,
        footerDiscountClp: Long?,
        tipClp: Long,
        summaryTotalClp: Long?
    ): Long? {
        if (footerDiscountClp == null || footerDiscountClp <= 0L) return null
        val itemsNetSum = items.sumOf { it.precioTotalClp }
        val appliedItemDiscounts = items.sumOf { it.descuentoAplicadoClp }

        // Si ítems netos + propina ya igualan al total impreso (ej. Jumbo: $70.649 == $70.649),
        // el descuento del pie es solo el resumen de las ofertas ya restadas por ítem.
        if (summaryTotalClp != null &&
            abs((itemsNetSum + tipClp) - summaryTotalClp) <= RECONCILE_TOLERANCE_CLP
        ) {
            return null
        }

        // Si además del descuento por ítem hubo un descuento global extra, conservar solo la diferencia.
        return if (appliedItemDiscounts > 0L) {
            (footerDiscountClp - appliedItemDiscounts).takeIf { it > 0L }
        } else {
            footerDiscountClp
        }
    }

    private fun formatWeightLabel(rawQuantity: String, rawUnit: String): String? {
        val value = rawQuantity.replace(" ", "").replace(",", ".").toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0.0) return null
        val unitUpper = rawUnit.uppercase(Locale.ROOT)
        return when (unitUpper) {
            "KG", "KGS" -> {
                val formatted = String.format(Locale.forLanguageTag("es-CL"), "%.2f", value)
                "$formatted kg"
            }

            "GR", "G" -> "${value.roundToLong()} g"

            "LT", "L" -> {
                val formatted = String.format(CHILE_LOCALE, "%.2f", value)
                "$formatted l"
            }

            else -> null
        }
    }

    private fun appendWeightToName(name: String, weightLabel: String): String {
        if (WEIGHT_ALREADY_PRESENT_REGEX.containsMatchIn(name)) return name
        val suffix = " ($weightLabel)"
        val maxBase = (MAX_ITEM_NAME_LENGTH - suffix.length).coerceAtLeast(8)
        return name.take(maxBase).trimEnd() + suffix
    }

    private fun resolveMerchantName(lines: List<String>, summaryMerchant: String?): String {
        val normalizedFull = lines.joinToString("\n") { normalizeUpper(it) }
        for ((regex, friendlyName) in KNOWN_RETAIL_BANNER_REGEXES) {
            if (regex.containsMatchIn(normalizedFull)) {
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
        val isNegative = match.groupValues[2].isNotEmpty() ||
            match.groupValues[3].isNotEmpty() ||
            match.groupValues[4].isNotEmpty() ||
            match.groupValues[6].isNotEmpty()
        val priceClp = parseClpToken(match.groupValues[5]) ?: return null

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
            val unitVal = parseClpToken(trailingUnit.groupValues[5])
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
        val isNegative = match.groupValues[2].isNotEmpty() ||
            match.groupValues[3].isNotEmpty() ||
            match.groupValues[4].isNotEmpty() ||
            match.groupValues[6].isNotEmpty()
        val amount = parseClpToken(match.groupValues[5]) ?: return null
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

    private fun readClpField(obj: JsonObject, key: String): Long? {
        val prim = obj[key] as? JsonPrimitive ?: return null
        if (prim is JsonNull) return null
        if (!prim.isString) {
            return prim.doubleOrNull?.takeIf { it.isFinite() }?.roundToLong()
        }
        val str = prim.content.trim()
        if (str.isBlank()) return null
        val negative = str.startsWith("-")
        val parsed = ReceiptTextParser.parseAmountValue(str, Moneda.CLP)?.roundToLong()
            ?: return null
        return if (negative) -parsed else parsed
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
            capped.lowercase(CHILE_LOCALE)
                .replaceFirstChar { it.titlecase(CHILE_LOCALE) }
        } else {
            capped
        }
    }

    private fun normalizeUpper(text: String): String = ValidationUtils.normalizeUpper(text)
}
