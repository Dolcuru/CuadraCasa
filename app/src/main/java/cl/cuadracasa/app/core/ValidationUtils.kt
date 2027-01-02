package cl.cuadracasa.app.core

import java.text.Normalizer
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * Utilidades de validación y formateo para correos, enlaces de Google Sheets y montos en CLP.
 */
object ValidationUtils {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    // Dash al final de la clase de caracteres para evitar ambigüedad de -_ como rango.
    private val SPREADSHEET_URL_REGEX =
        Regex("https://docs\\.google\\.com/spreadsheets/d/([a-zA-Z0-9_-]+)")
    private val SPREADSHEET_ID_REGEX = Regex("^[a-zA-Z0-9_-]+$")

    private val CHILE_LOCALE: Locale = Locale.forLanguageTag("es-CL")
    private val CLP_FORMATTER: ThreadLocal<NumberFormat> = ThreadLocal.withInitial {
        NumberFormat.getIntegerInstance(CHILE_LOCALE)
    }
    private val THOUSANDS_COMMA_REGEX = Regex("""^[+-]?[1-9]\d{0,2}(,\d{3})+$""")
    private val THOUSANDS_DOT_REGEX = Regex("""^[+-]?[1-9]\d{0,2}(\.\d{3})+$""")
    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

    /** Verifica si [email] tiene un formato de correo electrónico válido. */
    fun isValidEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

    /**
     * Extrae el identificador de una planilla desde su [url] de Google Sheets.
     * @return el ID encontrado o `null` si el enlace no es válido.
     */
    fun extractSpreadsheetId(url: String): String? =
        SPREADSHEET_URL_REGEX.find(url.trim())?.groupValues?.getOrNull(1)

    /** Verifica si [spreadsheetId] tiene formato válido de identificador de Google Sheets. */
    fun isValidSpreadsheetId(spreadsheetId: String): Boolean =
        SPREADSHEET_ID_REGEX.matches(spreadsheetId.trim())

    /** Construye la URL canónica de Google Sheets a partir de [spreadsheetId]. */
    fun canonicalSpreadsheetUrl(spreadsheetId: String): String =
        "https://docs.google.com/spreadsheets/d/${spreadsheetId.trim()}"

    /** Devuelve la parte anterior a `@` de [email], útil como nombre por defecto. */
    fun localPartOfEmail(email: String): String =
        email.trim().substringBefore("@").ifBlank { email.trim() }

    /**
     * Parsea montos o números con separadores de miles o decimales (ej. `"15.000"`, `"950,25"`,
     * `"$1.250.000"`, `"1,250.50"`).
     * @return el valor numérico o `null` si [raw] está vacío o no es válido.
     */
    fun parseNumber(raw: String): Double? {
        val clean = raw.trim().replace("$", "").replace(" ", "")
        if (clean.isEmpty()) return null
        val hasComma = ',' in clean
        val hasDot = '.' in clean
        val normalized = when {
            hasComma && hasDot -> {
                if (clean.lastIndexOf(',') > clean.lastIndexOf('.')) {
                    clean.replace(".", "").replace(",", ".")
                } else {
                    clean.replace(",", "")
                }
            }

            hasComma -> {
                if (THOUSANDS_COMMA_REGEX.matches(clean)) {
                    clean.replace(",", "")
                } else {
                    clean.replace(",", ".")
                }
            }

            hasDot -> {
                if (THOUSANDS_DOT_REGEX.matches(clean)) {
                    clean.replace(".", "")
                } else {
                    clean
                }
            }

            else -> clean
        }
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Formatea [amount] en pesos chilenos con separador de miles (ej. `\$12.500`). */
    fun formatClp(amount: Long): String {
        val formatter = CLP_FORMATTER.get() ?: NumberFormat.getIntegerInstance(CHILE_LOCALE)
        val formatted = formatter.format(abs(amount))
        return if (amount < 0) "-\$$formatted" else "\$$formatted"
    }

    /** Normaliza [text] eliminando diacríticos y pasando a mayúsculas independiente de locale. */
    fun normalizeUpper(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS_REGEX, "")
        .uppercase(Locale.ROOT)

    /** Formatea [value] como porcentaje con un decimal usando la configuración regional `es-CL`. */
    fun formatPercent(value: Double): String = String.format(CHILE_LOCALE, "%.1f", value)
}
