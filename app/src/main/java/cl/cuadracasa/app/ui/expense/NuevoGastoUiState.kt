package cl.cuadracasa.app.ui.expense

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.RecurringMonthSummary
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

data class DuplicateMovementWarning(
    val descripcion: String,
    val montoClp: Long,
    val fechaIso: String
)

data class NuevoGastoUiState(
    val tipoMovimiento: TipoMovimiento = TipoMovimiento.GASTO,
    val fechaIso: String = DateTimeUtils.todayIsoSantiago(),
    val integrantes: List<Integrante> = emptyList(),
    val isLoadingMembers: Boolean = false,
    val membersError: String? = null,
    val pagadoPorEmail: String = "",
    val transferRecipientEmails: Set<String> = emptySet(),
    val transferRecipientAmounts: Map<String, String> = emptyMap(),
    val expenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
    val incomeCategories: List<String> = Constants.INCOME_CATEGORIES,
    val categoria: String = Constants.DEFAULT_CATEGORIES.first(),
    val descripcion: String = "",
    val montoInput: String = "",
    val moneda: Moneda = Moneda.CLP,
    val tipoCambioInput: String = "1.0",
    val isLoadingUsdRate: Boolean = false,
    val usdRateStatusText: String? = null,
    val modoReparto: ModoReparto = ModoReparto.PERSONAL,
    val porcentajesInput: Map<String, String> = emptyMap(),
    val userEmail: String = "",
    val userName: String = "",
    val isSaving: Boolean = false,
    val isSavingCategory: Boolean = false,
    val isSavingMember: Boolean = false,
    val showManualEmailDialog: Boolean = false,
    val validationError: String? = null,
    val bankSuggestions: List<BankSuggestionEntity> = emptyList(),
    val appliedSuggestionId: Long? = null,
    val expenseTemplates: List<GastoPlantilla> = emptyList(),
    val pendingDuplicateWarning: DuplicateMovementWarning? = null,
    val isScanningReceipt: Boolean = false,
    val receiptScanBadge: String? = null,
    val recurringSummary: RecurringMonthSummary? = null,
    val appliedRecurringExpenseId: String? = null
) {
    val availableCategories: List<String>
        get() = if (tipoMovimiento == TipoMovimiento.INGRESO) {
            incomeCategories
        } else {
            expenseCategories
        }

    val availableTransferRecipients: List<Integrante>
        get() = integrantes.filterNot { it.email.equals(pagadoPorEmail, ignoreCase = true) }

    val selectedTransferRecipients: List<Integrante>
        get() = availableTransferRecipients.filter { member ->
            transferRecipientEmails.any { it.equals(member.email, ignoreCase = true) }
        }

    val isMultiRecipientTransfer: Boolean
        get() = tipoMovimiento == TipoMovimiento.TRANSFERENCIA &&
            selectedTransferRecipients.size >= 2

    val canAddCategory: Boolean
        get() = availableCategories.size < Constants.MAX_CATEGORIES_PER_TYPE

    val canAddMoreMembers: Boolean
        get() = integrantes.size < Constants.MAX_HOUSEHOLD_MEMBERS

    val montoOriginalParsed: Double
        get() = if (moneda == Moneda.CLP) {
            AmountExpressionEvaluator.evaluateClpExpression(montoInput)?.toDouble() ?: 0.0
        } else {
            ValidationUtils.parseNumber(montoInput) ?: 0.0
        }

    val tipoCambioEffective: Double
        get() = if (moneda == Moneda.CLP) {
            1.0
        } else {
            ValidationUtils.parseNumber(tipoCambioInput) ?: 0.0
        }

    val montoClpPreview: Long
        get() {
            val effectiveRate = tipoCambioEffective
            return if (isMultiRecipientTransfer) {
                var total = 0L
                for (member in selectedTransferRecipients) {
                    val rawInput = transferRecipientAmounts[member.email].orEmpty()
                    val parsed = if (moneda == Moneda.CLP) {
                        AmountExpressionEvaluator.evaluateClpExpression(rawInput)?.toDouble() ?: 0.0
                    } else {
                        ValidationUtils.parseNumber(rawInput) ?: 0.0
                    }
                    if (parsed <= 0.0) continue
                    val raw = parsed * effectiveRate
                    if (raw.isFinite() && raw <= Long.MAX_VALUE.toDouble()) {
                        val clp = raw.roundToLong().coerceAtLeast(0L)
                        total = if (Long.MAX_VALUE - total >= clp) total + clp else Long.MAX_VALUE
                    }
                }
                total
            } else {
                val raw = montoOriginalParsed * effectiveRate
                if (raw.isFinite() && raw <= Long.MAX_VALUE.toDouble()) {
                    raw.roundToLong().coerceAtLeast(0L)
                } else {
                    0L
                }
            }
        }

    val porcentajeSum: Double
        get() = integrantes.sumOf { member ->
            ValidationUtils.parseNumber(porcentajesInput[member.email].orEmpty()) ?: 0.0
        }

    val hasNegativePorcentaje: Boolean
        get() = integrantes.any { member ->
            (ValidationUtils.parseNumber(porcentajesInput[member.email].orEmpty()) ?: 0.0) < 0.0
        }

    val isPorcentajeSumValid: Boolean
        get() = !hasNegativePorcentaje && abs(porcentajeSum - 100.0) <= 0.01
}

internal fun formatDecimalUs(value: Double): String = String.format(Locale.US, "%.2f", value)

internal fun equalPorcentajesInput(
    integrantes: List<Integrante>,
    pagadoPorEmail: String
): Map<String, String> = RepartoCalculator.calcularDetalleReparto(
    modo = ModoReparto.IGUALES,
    integrantes = integrantes,
    pagadoPorEmail = pagadoPorEmail
).mapValues { (_, v) -> formatDecimalUs(v) }
