package cl.cuadracasa.app.ui.common

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Formatea visualmente montos enteros en CLP con separador de miles chileno (ej. `53000` -> `53.000`)
 * y sumas rápidas inline (`12500+8900` -> `12.500+8.900`) sin alterar el texto real ni el cursor.
 */
object ClpAmountVisualTransformation : VisualTransformation {
    private val digitsOrPlusRegex = Regex("""^[\d+]+$""")

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.length <= 3 || !digitsOrPlusRegex.matches(raw)) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        val formatted = formatExpressionWithDots(raw)
        if (formatted == raw) {
            return TransformedText(text, OffsetMapping.Identity)
        }

        // Mapa exacto de posición original -> posición transformada (tamaño raw.length + 1)
        val origToTrans = IntArray(raw.length + 1)
        var tIdx = 0
        for (oIdx in raw.indices) {
            while (tIdx < formatted.length && formatted[tIdx] == '.') {
                tIdx++
            }
            origToTrans[oIdx] = tIdx
            tIdx++
        }
        origToTrans[raw.length] = formatted.length

        val transToOrig = IntArray(formatted.length + 1)
        var nonDotCount = 0
        for (i in formatted.indices) {
            transToOrig[i] = nonDotCount
            if (formatted[i] != '.') {
                nonDotCount++
            }
        }
        transToOrig[formatted.length] = raw.length

        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, raw.length)]

            override fun transformedToOriginal(offset: Int): Int =
                transToOrig[offset.coerceIn(0, formatted.length)]
        }
        return TransformedText(AnnotatedString(formatted), offsetMapping)
    }

    internal fun formatExpressionWithDots(raw: String): String {
        if (!raw.contains('+')) return formatDigitsWithDots(raw)
        return raw.split('+').joinToString("+") { formatDigitsWithDots(it) }
    }

    internal fun formatDigitsWithDots(digits: String): String {
        if (digits.length <= 3) return digits
        val sb = StringBuilder(digits.length + (digits.length - 1) / 3)
        val firstGroupLen = digits.length % 3
        for (i in digits.indices) {
            if (i > 0 && (i - firstGroupLen) % 3 == 0) {
                sb.append('.')
            }
            sb.append(digits[i])
        }
        return sb.toString()
    }
}
