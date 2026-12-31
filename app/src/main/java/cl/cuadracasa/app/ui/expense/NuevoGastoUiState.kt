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

internal fun applyTipoMovimientoToState(
    state: NuevoGastoUiState,
    tipo: TipoMovimiento
): NuevoGastoUiState {
    if (state.tipoMovimiento == tipo) return state
    val defaultCategory = when (tipo) {
        TipoMovimiento.INGRESO ->
            state.incomeCategories.firstOrNull() ?: Constants.INCOME_CATEGORIES.first()

        TipoMovimiento.TRANSFERENCIA -> Constants.CATEGORY_TRANSFERENCIA

        TipoMovimiento.GASTO ->
            state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
    }
    val nextRecipients = if (tipo == TipoMovimiento.TRANSFERENCIA) {
        NuevoGastoFormHelpers.resolveTransferRecipients(
            members = state.integrantes,
            payerEmail = state.pagadoPorEmail,
            currentRecipients = state.transferRecipientEmails,
            autoSelectSingle = true
        )
    } else {
        state.transferRecipientEmails
    }
    return state.copy(
        tipoMovimiento = tipo,
        categoria = defaultCategory,
        transferRecipientEmails = nextRecipients,
        validationError = null
    )
}

internal fun applyPayerSelectionToState(
    state: NuevoGastoUiState,
    email: String
): NuevoGastoUiState {
    val filteredRecipients = state.transferRecipientEmails
        .filterNot { it.equals(email, ignoreCase = true) }
        .toSet()
    val nextRecipients = NuevoGastoFormHelpers.resolveTransferRecipients(
        members = state.integrantes,
        payerEmail = email,
        currentRecipients = filteredRecipients,
        autoSelectSingle = state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
    )
    val filteredAmounts = state.transferRecipientAmounts
        .filterKeys { !it.equals(email, ignoreCase = true) }
    return state.copy(
        pagadoPorEmail = email,
        transferRecipientEmails = nextRecipients,
        transferRecipientAmounts = filteredAmounts,
        validationError = null
    )
}

internal fun toggleTransferRecipientInState(
    state: NuevoGastoUiState,
    email: String
): NuevoGastoUiState {
    if (email.equals(state.pagadoPorEmail, ignoreCase = true)) return state
    val prevSelected = state.selectedTransferRecipients.map { it.email }
    val alreadySelected = state.transferRecipientEmails.any {
        it.equals(email, ignoreCase = true)
    }
    val nextSet = if (alreadySelected) {
        state.transferRecipientEmails.filterNot { it.equals(email, ignoreCase = true) }.toSet()
    } else {
        state.transferRecipientEmails + email
    }
    val nextSelected = state.availableTransferRecipients
        .filter { member -> nextSet.any { it.equals(member.email, ignoreCase = true) } }
        .map { it.email }
    var nextAmounts = state.transferRecipientAmounts
    var nextMontoInput = state.montoInput
    if (prevSelected.size == 1 && nextSelected.size == 2 && state.montoInput.isNotBlank()) {
        val firstEmail = prevSelected.first()
        if (nextAmounts[firstEmail].isNullOrBlank()) {
            nextAmounts = nextAmounts + (firstEmail to state.montoInput)
        }
    } else if (prevSelected.size == 2 && nextSelected.size == 1) {
        val carried = nextAmounts[nextSelected.first()]
        if (!carried.isNullOrBlank()) nextMontoInput = carried
    }
    return state.copy(
        transferRecipientEmails = nextSet,
        transferRecipientAmounts = nextAmounts,
        montoInput = nextMontoInput,
        validationError = null
    )
}

internal fun applyTemplateToUiState(
    state: NuevoGastoUiState,
    plantilla: GastoPlantilla
): Pair<NuevoGastoUiState, Moneda> {
    val targetMoneda = Moneda.fromCode(plantilla.moneda)
    val formattedAmount = NuevoGastoFormHelpers.formatAmountForInput(
        moneda = targetMoneda,
        amount = plantilla.montoOriginal
    )
    val parsedModo = ModoReparto.fromSheetValue(plantilla.modoReparto)
        .takeIf { it in ModoReparto.selectableModes }
        ?: state.modoReparto
    val matchedCategory = state.expenseCategories.firstOrNull {
        it.equals(plantilla.categoria, ignoreCase = true)
    } ?: state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
    val pctMap = if (parsedModo == ModoReparto.PORCENTAJE &&
        state.porcentajesInput.isEmpty() &&
        state.integrantes.isNotEmpty()
    ) {
        equalPorcentajesInput(state.integrantes, state.pagadoPorEmail)
    } else {
        state.porcentajesInput
    }
    val updated = state.copy(
        tipoMovimiento = TipoMovimiento.GASTO,
        categoria = matchedCategory,
        descripcion = plantilla.descripcion,
        montoInput = formattedAmount,
        modoReparto = parsedModo,
        porcentajesInput = pctMap,
        appliedSuggestionId = null,
        validationError = null
    )
    return updated to targetMoneda
}
