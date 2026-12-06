package cl.cuadracasa.app.domain.logic

/**
 * Evalúa sumas rápidas inline en montos CLP (ej. "12500+8900+3200" -> 24600)
 * para sumar ítems o boletas sin salir a la calculadora del sistema.
 */
object AmountExpressionEvaluator {
    private const val MAX_TERM_DIGITS = 12
    private const val MAX_EXPRESSION_LENGTH = 48

    fun sanitizeClpExpression(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(minOf(raw.length, MAX_EXPRESSION_LENGTH))
        var currentTermDigits = 0
        for (ch in raw) {
            if (sb.length >= MAX_EXPRESSION_LENGTH) break
            when {
                ch.isDigit() -> {
                    if (currentTermDigits < MAX_TERM_DIGITS) {
                        sb.append(ch)
                        currentTermDigits++
                    }
                }

                ch == '+' -> {
                    if (sb.isNotEmpty() && sb[sb.length - 1] != '+') {
                        sb.append('+')
                        currentTermDigits = 0
                    }
                }
            }
        }
        return sb.toString()
    }

    fun appendPlus(current: String): String {
        val sanitized = sanitizeClpExpression(current)
        if (sanitized.isEmpty() || sanitized.endsWith("+")) return sanitized
        if (sanitized.length >= MAX_EXPRESSION_LENGTH) return sanitized
        return "$sanitized+"
    }

    fun hasAddition(raw: String): Boolean = raw.contains('+')

    fun evaluateClpExpression(raw: String): Long? {
        val sanitized = sanitizeClpExpression(raw)
        if (sanitized.isEmpty()) return null

        var total = 0L
        var foundTerm = false
        for (part in sanitized.split('+')) {
            if (part.isEmpty()) continue
            val value = part.toLongOrNull() ?: return null
            if (Long.MAX_VALUE - total < value) return null
            total += value
            foundTerm = true
        }
        return if (foundTerm) total else null
    }
}
