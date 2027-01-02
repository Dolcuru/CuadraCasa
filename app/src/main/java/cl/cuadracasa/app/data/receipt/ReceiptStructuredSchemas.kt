package cl.cuadracasa.app.data.receipt

import cl.cuadracasa.app.domain.logic.ParsedReceipt
import cl.cuadracasa.app.domain.logic.ReceiptEngine
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.ParsedReceiptDetailed
import cl.cuadracasa.app.domain.model.ParsedReceiptItem
import com.google.mlkit.genai.schema.annotations.Generable
import com.google.mlkit.genai.schema.annotations.Guide
import java.util.Locale
import kotlin.math.roundToLong

private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")

internal const val MAX_STRUCTURED_INPUT_TOKENS = 3_500

@Generable("Resumen estructurado de una boleta o comprobante de compra en Chile")
data class StructuredSimpleReceipt(
    @Guide(description = "Nombre corto del comercio, supermercado o empresa emisora")
    val comercio: String? = null,
    @Guide(description = "Monto total final pagado (no neto ni IVA)", minimum = 1.0)
    val monto: Double? = null,
    @Guide(description = "Código ISO de moneda de la boleta", enumValues = ["CLP", "USD"])
    val moneda: String? = null,
    @Guide(description = "Fecha de emisión en formato YYYY-MM-DD si aparece")
    val fecha: String? = null,
    @Guide(description = "Categoría elegida exactamente de la lista de categorías disponibles")
    val categoria: String? = null
)

@Generable("Producto o ítem individual de una boleta de compra")
data class StructuredReceiptItem(
    @Guide(description = "Nombre corto del producto o plato sin código de barra ni símbolo $")
    val nombre: String = "",
    @Guide(description = "Cantidad entera de unidades", minimum = 1.0, maximum = 99.0)
    val cantidad: Int? = 1,
    @Guide(description = "Subtotal de la línea en pesos chilenos CLP", minimum = 1.0)
    val precioTotal: Long = 0L,
    @Guide(description = "Descuento aplicado a este producto en CLP", minimum = 0.0)
    val descuento: Long? = 0L
)

@Generable("Detalle estructurado de ítems y totales de una boleta chilena")
data class StructuredDetailedReceipt(
    @Guide(description = "Nombre corto del comercio, restaurante o supermercado")
    val comercio: String? = null,
    @Guide(description = "Fecha de la boleta en formato YYYY-MM-DD si aparece")
    val fecha: String? = null,
    @Guide(
        description = "Lista de productos de consumo sin subtotal, IVA, vuelto ni propina",
        minItems = 1,
        maxItems = 40
    )
    val items: List<StructuredReceiptItem> = emptyList(),
    @Guide(description = "Subtotal de productos en CLP si aparece", minimum = 0.0)
    val subtotal: Long? = null,
    @Guide(description = "Propina sugerida o pagada en CLP si figura", minimum = 0.0)
    val propina: Long? = null,
    @Guide(description = "Descuento global en CLP no restado aún a cada ítem", minimum = 0.0)
    val descuento: Long? = null,
    @Guide(description = "Total final a pagar en CLP al pie de la boleta", minimum = 1.0)
    val total: Long? = null
)

internal fun isStructuredTokenCountWithinLimit(
    totalTokens: Int?,
    maxTokens: Int = MAX_STRUCTURED_INPUT_TOKENS
): Boolean = totalTokens == null || (totalTokens in 1..maxTokens)

internal fun StructuredSimpleReceipt.toParsedReceipt(
    availableCategories: List<String>
): ParsedReceipt? {
    val rawAmount = monto?.takeIf { it.isFinite() && it > 0.0 } ?: return null
    val resolvedCurrency = when (moneda?.trim()?.uppercase(Locale.ROOT)) {
        "USD" -> Moneda.USD
        else -> Moneda.CLP
    }
    val normalizedAmount = if (resolvedCurrency == Moneda.CLP) {
        rawAmount.roundToLong().toDouble()
    } else {
        rawAmount
    }
    if (normalizedAmount <= 0.0) return null

    val normalizedDate = fecha?.trim()?.takeIf { ISO_DATE_REGEX.matches(it) }
    val cleanMerchant = comercio
        ?.replace('\n', ' ')
        ?.replace('\r', ' ')
        ?.trim()
        ?.take(60)
        .orEmpty()
    val rawCategory = categoria?.trim().orEmpty()
    val matchedCategory = if (rawCategory.isNotBlank()) {
        availableCategories.firstOrNull { it.equals(rawCategory, ignoreCase = true) }
    } else {
        null
    }

    return ParsedReceipt(
        montoOriginal = normalizedAmount,
        moneda = resolvedCurrency,
        descripcion = cleanMerchant,
        fechaIso = normalizedDate,
        suggestedCategory = matchedCategory,
        engine = ReceiptEngine.GEMINI_NANO
    )
}

internal fun StructuredDetailedReceipt.toParsedReceiptDetailed(): ParsedReceiptDetailed? {
    val parsedItems = items.mapNotNull { item ->
        val cleanName = item.nombre
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
            .take(80)
        if (cleanName.isBlank() || item.precioTotal <= 0L) return@mapNotNull null
        val qty = (item.cantidad ?: 1).coerceIn(1, 99)
        val discount = (item.descuento ?: 0L).coerceAtLeast(0L)
        ParsedReceiptItem(
            nombre = cleanName,
            cantidad = qty,
            precioTotalClp = item.precioTotal,
            descuentoAplicadoClp = discount
        )
    }

    val cleanTotal = total?.takeIf { it > 0L }
    if (parsedItems.isEmpty() && cleanTotal == null) return null

    val cleanSubtotal = subtotal?.takeIf { it > 0L }
    val cleanTip = propina?.takeIf { it > 0L }
    val cleanDiscount = descuento?.takeIf { it > 0L }
    val normalizedDate = fecha?.trim()?.takeIf { ISO_DATE_REGEX.matches(it) }
    val cleanMerchant = comercio
        ?.replace('\n', ' ')
        ?.replace('\r', ' ')
        ?.trim()
        ?.take(60)
        .orEmpty()

    return ParsedReceiptDetailed(
        comercio = cleanMerchant,
        fechaIso = normalizedDate,
        items = parsedItems,
        subtotalClp = cleanSubtotal,
        propinaClp = cleanTip,
        descuentoClp = cleanDiscount,
        totalClp = cleanTotal,
        engine = ReceiptEngine.GEMINI_NANO
    )
}
