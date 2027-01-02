package cl.cuadracasa.app.ui.split

import cl.cuadracasa.app.domain.logic.BillSplitCalculator
import cl.cuadracasa.app.domain.logic.BillSplitShareFormatter
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitExpensePrefill
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitParticipant
import cl.cuadracasa.app.domain.model.BillSplitPrefillScope
import cl.cuadracasa.app.domain.model.BillSplitRecord
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToLong

data class StepTransitionResult(
    val updatedState: DividirCuentaUiState,
    val shouldPersistDraft: Boolean = false,
    val snackbarMessage: String? = null
)

data class ParticipantAddResult(
    val updatedState: DividirCuentaUiState,
    val snackbarMessage: String? = null
)

sealed interface RegistrarPrefillDecision {
    data object ShowScopeSheet : RegistrarPrefillDecision
    data class Ready(val prefill: BillSplitExpensePrefill) : RegistrarPrefillDecision
    data class Invalid(val snackbarMessage: String) : RegistrarPrefillDecision
}

/**
 * Concentra las reglas puras del borrador de «Dividir cuenta»: transiciones de pasos,
 * edición de ítems/participantes, cuadratura de diferencia escaneada, formato para compartir
 * y construcción de precarga hacia Registrar.
 */
class BillSplitDraftCoordinator @Inject constructor() {

    fun resolveStepTransition(
        state: DividirCuentaUiState,
        targetStep: DividirCuentaStep
    ): StepTransitionResult {
        val withParticipant = if (targetStep == DividirCuentaStep.BOLETA) {
            state
        } else {
            ensureInitialParticipant(state)
        }
        if (targetStep != DividirCuentaStep.COBRO) {
            return StepTransitionResult(
                updatedState = withParticipant.copy(currentStep = targetStep)
            )
        }
        if (withParticipant.draft.participants.size < 2 ||
            withParticipant.calculation.finalTotalClp <= 0L
        ) {
            return StepTransitionResult(
                updatedState = withParticipant,
                snackbarMessage = "Completa el monto y al menos 2 participantes para ver el cobro."
            )
        }
        if (withParticipant.draft.mode == BillSplitMode.POR_ITEM &&
            withParticipant.calculation.unassignedItemsCount > 0
        ) {
            val missing = withParticipant.calculation.unassignedItemsCount
            val label = if (missing == 1) "1 ítem" else "$missing ítems"
            return StepTransitionResult(
                updatedState = withParticipant.copy(currentStep = DividirCuentaStep.REPARTO),
                snackbarMessage = "Falta repartir toda la boleta: quedan $label sin asignar."
            )
        }
        return StepTransitionResult(
            updatedState = withParticipant.copy(currentStep = DividirCuentaStep.COBRO),
            shouldPersistDraft = true
        )
    }

    fun createFreshState(state: DividirCuentaUiState): DividirCuentaUiState {
        val freshDraft = BillSplitDraft()
        return state.copy(
            currentStep = DividirCuentaStep.BOLETA,
            draft = freshDraft,
            calculation = BillSplitCalculator.calculate(freshDraft),
            manualTotalInput = "",
            customTipInput = "",
            adjustmentType = BillSplitAdjustmentType.DESCUENTO,
            adjustmentInput = "",
            scanBadge = null,
            receiptShareUri = null,
            attachReceiptImage = true,
            showPrefillScopeSheet = false
        )
    }

    fun applyHistoryRecord(
        state: DividirCuentaUiState,
        record: BillSplitRecord
    ): DividirCuentaUiState {
        val draft = record.draft
        val calc = BillSplitCalculator.calculate(draft)
        val adjType = if (draft.adjustmentClp < 0L) {
            BillSplitAdjustmentType.DESCUENTO
        } else {
            BillSplitAdjustmentType.CARGO
        }
        val adjDigits = abs(draft.adjustmentClp).takeIf { it > 0L }?.toString().orEmpty()
        return state.copy(
            currentStep = DividirCuentaStep.COBRO,
            draft = draft,
            calculation = calc,
            manualTotalInput = draft.manualTotalClp.takeIf { it > 0L }?.toString().orEmpty(),
            customTipInput = if (draft.tipPercent == null && draft.customTipClp > 0L) {
                draft.customTipClp.toString()
            } else {
                ""
            },
            adjustmentType = adjType,
            adjustmentInput = adjDigits,
            scanBadge = null,
            receiptShareUri = null,
            attachReceiptImage = false
        )
    }

    fun selectMode(state: DividirCuentaUiState, mode: BillSplitMode): DividirCuentaUiState {
        val currentDraft = state.draft
        if (currentDraft.mode == mode) return state
        val syncedManual = if (mode == BillSplitMode.IGUALES &&
            currentDraft.manualTotalClp == 0L &&
            state.calculation.itemsSubtotalClp > 0L
        ) {
            state.calculation.itemsSubtotalClp
        } else {
            currentDraft.manualTotalClp
        }
        val updated = currentDraft.copy(
            mode = mode,
            manualTotalClp = syncedManual
        )
        return state.copy(
            draft = updated,
            calculation = BillSplitCalculator.calculate(updated),
            manualTotalInput = syncedManual.takeIf { it > 0L }?.toString().orEmpty()
        )
    }

    fun upsertItem(
        state: DividirCuentaUiState,
        editingId: String?,
        nombre: String,
        cantidad: Int,
        precioTotalClp: Long
    ): DividirCuentaUiState {
        val cleanName = nombre.trim().take(MAX_ITEM_NAME_LENGTH)
        if (cleanName.isBlank() || precioTotalClp <= 0L) return state
        val safeQty = cantidad.coerceIn(1, MAX_ITEM_QTY)
        val updatedItems = if (editingId == null) {
            state.draft.items + BillSplitItem(
                nombre = cleanName,
                cantidad = safeQty,
                precioTotalClp = precioTotalClp
            )
        } else {
            state.draft.items.map { item ->
                if (item.id == editingId) {
                    item.copy(
                        nombre = cleanName,
                        cantidad = safeQty,
                        precioTotalClp = precioTotalClp
                    )
                } else {
                    item
                }
            }
        }
        return withDraft(state) {
            it.copy(mode = BillSplitMode.POR_ITEM, items = updatedItems)
        }
    }

    fun addScannedDifferenceAsItem(state: DividirCuentaUiState): DividirCuentaUiState {
        val diff = state.calculation.scannedTotalDiffClp ?: return state
        if (diff <= 0L) return state
        return withDraft(state) { draft ->
            val targetTotal = draft.scannedTotalClp
            val tipPct = draft.tipPercent?.takeIf { it > 0 }
            val itemPrice = if (tipPct != null && targetTotal != null) {
                val baseEstimate = (diff * 100.0 / (100 + tipPct)).roundToLong().coerceAtLeast(1L)
                listOf(baseEstimate, (baseEstimate - 1L).coerceAtLeast(1L), baseEstimate + 1L)
                    .distinct()
                    .minBy { candidatePrice ->
                        val candidateDraft = draft.copy(
                            items = draft.items + BillSplitItem(
                                nombre = "Otros consumos",
                                cantidad = 1,
                                precioTotalClp = candidatePrice
                            )
                        )
                        abs(
                            BillSplitCalculator.calculate(candidateDraft).finalTotalClp -
                                targetTotal
                        )
                    }
            } else {
                diff
            }
            draft.copy(
                items = draft.items + BillSplitItem(
                    nombre = "Otros consumos",
                    cantidad = 1,
                    precioTotalClp = itemPrice
                )
            )
        }
    }

    fun addParticipant(
        state: DividirCuentaUiState,
        nombre: String,
        householdEmail: String? = null
    ): ParticipantAddResult {
        val cleanName = nombre.trim().take(MAX_PARTICIPANT_NAME)
        if (cleanName.isBlank()) return ParticipantAddResult(state)
        val duplicate = state.draft.participants.any {
            it.nombre.equals(cleanName, ignoreCase = true) ||
                (
                    !householdEmail.isNullOrBlank() &&
                        it.householdEmail.equals(householdEmail, ignoreCase = true)
                    )
        }
        if (duplicate) {
            return ParticipantAddResult(
                updatedState = state,
                snackbarMessage = "«$cleanName» ya está en la lista."
            )
        }
        val participant = BillSplitParticipant(
            id = UUID.randomUUID().toString(),
            nombre = cleanName,
            householdEmail = householdEmail?.trim()?.takeIf { it.isNotBlank() }
        )
        return ParticipantAddResult(
            updatedState = withDraft(state) { draft ->
                draft.copy(
                    participants = draft.participants + participant,
                    payerId = draft.payerId ?: participant.id
                )
            }
        )
    }

    fun removeParticipant(
        state: DividirCuentaUiState,
        participantId: String
    ): DividirCuentaUiState = withDraft(state) { draft ->
        val remaining = draft.participants.filterNot { it.id == participantId }
        val nextItems = draft.items.map { item ->
            if (participantId in item.asignadosIds) {
                item.copy(asignadosIds = item.asignadosIds - participantId)
            } else {
                item
            }
        }
        val nextPayer = if (draft.payerId == participantId) {
            remaining.firstOrNull()?.id
        } else {
            draft.payerId
        }
        draft.copy(
            participants = remaining,
            items = nextItems,
            payerId = nextPayer
        )
    }

    fun buildShareText(state: DividirCuentaUiState): String {
        val transferSnippet = if (state.includeTransferInfo) state.transferInfo else null
        return BillSplitShareFormatter.formatForSharing(
            draft = state.draft,
            calculation = state.calculation,
            includeItemBreakdown = state.includeItemBreakdown,
            transferInfo = transferSnippet
        )
    }

    fun resolveRegistrarPrefill(
        state: DividirCuentaUiState,
        scopeOverride: BillSplitPrefillScope? = null
    ): RegistrarPrefillDecision {
        val resolvedScope = scopeOverride ?: run {
            val hasExternals = state.draft.participants.any { !it.isHouseholdMember }
            val householdCount = state.householdParticipantsCount
            val canOfferBoth = hasExternals &&
                householdCount >= 2 &&
                state.myShareAmountClp > 0L &&
                state.householdShareAmountClp > state.myShareAmountClp
            when {
                canOfferBoth -> return RegistrarPrefillDecision.ShowScopeSheet
                !hasExternals && householdCount >= 1 -> BillSplitPrefillScope.HOUSEHOLD_SHARE
                else -> BillSplitPrefillScope.MY_SHARE
            }
        }
        val prefill = BillSplitCalculator.buildRegistrarPrefill(
            draft = state.draft,
            calculation = state.calculation,
            householdMembers = state.householdMembers,
            currentUserEmail = state.currentUserEmail,
            scope = resolvedScope
        )
        return if (prefill != null) {
            RegistrarPrefillDecision.Ready(prefill)
        } else {
            RegistrarPrefillDecision.Invalid("No hay un monto válido para cargar en Registrar.")
        }
    }

    private fun ensureInitialParticipant(state: DividirCuentaUiState): DividirCuentaUiState {
        if (state.draft.participants.isNotEmpty()) return state
        val matchedMember = state.householdMembers.firstOrNull {
            it.email.equals(state.currentUserEmail, ignoreCase = true)
        }
        val initialName = matchedMember?.displayName
            ?: state.currentUserName.ifBlank { "Yo" }
        val initialEmail = matchedMember?.email
            ?: state.currentUserEmail.takeIf { it.isNotBlank() }
        val participant = BillSplitParticipant(
            id = UUID.randomUUID().toString(),
            nombre = initialName,
            householdEmail = initialEmail
        )
        return withDraft(state) { draft ->
            draft.copy(
                participants = listOf(participant),
                payerId = participant.id
            )
        }
    }

    private fun withDraft(
        state: DividirCuentaUiState,
        transform: (BillSplitDraft) -> BillSplitDraft
    ): DividirCuentaUiState {
        val updated = transform(state.draft)
        return state.copy(
            draft = updated,
            calculation = BillSplitCalculator.calculate(updated)
        )
    }

    companion object {
        private const val MAX_ITEM_NAME_LENGTH = 56
        private const val MAX_ITEM_QTY = 30
        private const val MAX_PARTICIPANT_NAME = 32
    }
}
