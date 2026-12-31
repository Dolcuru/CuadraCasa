package cl.cuadracasa.app.ui.expense

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.CategoryHistoryMatcher
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.util.Locale
import kotlin.math.roundToLong

internal object NuevoGastoFormHelpers {
    const val MAX_CLP_DIGITS = 12
    const val MAX_RECENT_FINGERPRINTS = 20

    fun resolveTransferRecipients(
        members: List<Integrante>,
        payerEmail: String,
        currentRecipients: Set<String>,
        autoSelectSingle: Boolean
    ): Set<String> {
        val others = members.filterNot { it.email.equals(payerEmail, ignoreCase = true) }
        val kept = others
            .filter { member ->
                currentRecipients.any { it.equals(member.email, ignoreCase = true) }
            }
            .map { it.email }
            .toSet()
        return if (kept.isEmpty() && autoSelectSingle && others.size == 1) {
            setOf(others.first().email)
        } else {
            kept
        }
    }

    fun sanitizeAmountInput(raw: String, moneda: Moneda): String {
        if (moneda != Moneda.CLP) return raw
        return AmountExpressionEvaluator.sanitizeClpExpression(raw)
    }

    fun buildMovementFingerprint(
        fecha: String,
        montoClp: Long,
        descripcion: String,
        tipoMovimiento: String
    ): String = "${fecha.trim()}|$montoClp|${descripcion.trim().lowercase(Locale.ROOT)}|" +
        tipoMovimiento.uppercase(Locale.ROOT)

    fun resolveUsdTipoCambioInput(fetchedRate: Double?, currentInput: String): String {
        if (fetchedRate != null && fetchedRate.isFinite() && fetchedRate > 0.0) {
            return formatDecimalUs(fetchedRate)
        }
        val parsedCurrent = ValidationUtils.parseNumber(currentInput)
        return if (parsedCurrent != null && parsedCurrent > 1.0) currentInput else ""
    }

    fun formatAmountForInput(moneda: Moneda, amount: Double): String = if (moneda == Moneda.CLP) {
        amount.roundToLong().toString().take(MAX_CLP_DIGITS)
    } else {
        formatDecimalUs(amount)
    }

    fun formatDisplayAmount(moneda: Moneda, amount: Double): String = if (moneda == Moneda.USD) {
        "US$${formatDecimalUs(amount)}"
    } else {
        ValidationUtils.formatClp(amount.roundToLong())
    }

    fun resolveDefaultPayer(
        members: List<Integrante>,
        currentPayerEmail: String,
        userEmail: String
    ): String = when {
        members.any { it.email.equals(currentPayerEmail, ignoreCase = true) } ->
            currentPayerEmail

        members.any { it.email.equals(userEmail, ignoreCase = true) } ->
            members.first { it.email.equals(userEmail, ignoreCase = true) }.email

        else -> members.firstOrNull()?.email.orEmpty()
    }

    fun resolveExpenseCategory(
        description: String,
        history: Map<String, String>,
        state: NuevoGastoUiState,
        suggestedCategory: String? = null
    ): String {
        val fromHistory = CategoryHistoryMatcher.suggestCategory(
            description = description,
            history = history,
            availableCategories = state.expenseCategories
        )
        val fromSuggestion = suggestedCategory?.takeIf { candidate ->
            state.expenseCategories.any { it.equals(candidate, ignoreCase = true) }
        }
        val keepCurrent = state.tipoMovimiento == TipoMovimiento.GASTO &&
            state.expenseCategories.any { it.equals(state.categoria, ignoreCase = true) }
        return fromHistory
            ?: fromSuggestion
            ?: if (keepCurrent) {
                state.categoria
            } else {
                state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
            }
    }

    fun convertAmountInputToClp(raw: String): String {
        if (raw.isBlank()) return ""
        if (AmountExpressionEvaluator.hasAddition(raw)) {
            return AmountExpressionEvaluator.sanitizeClpExpression(raw)
        }
        val parsed = ValidationUtils.parseNumber(raw)
        return if (parsed != null && parsed > 0.0) {
            parsed.roundToLong().toString().take(MAX_CLP_DIGITS)
        } else {
            raw.filter { it.isDigit() }.take(MAX_CLP_DIGITS)
        }
    }

    fun convertAmountInputToUsd(raw: String): String =
        if (AmountExpressionEvaluator.hasAddition(raw)) {
            AmountExpressionEvaluator.evaluateClpExpression(raw)?.toString().orEmpty()
        } else {
            raw
        }
}
