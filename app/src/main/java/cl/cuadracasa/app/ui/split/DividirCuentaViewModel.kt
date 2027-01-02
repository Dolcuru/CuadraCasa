package cl.cuadracasa.app.ui.split

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.domain.logic.BillSplitCalculator
import cl.cuadracasa.app.domain.model.BillSplitCalculation
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitPrefillScope
import cl.cuadracasa.app.domain.model.BillSplitRecord
import cl.cuadracasa.app.domain.model.ExtraDistributionMode
import cl.cuadracasa.app.domain.model.Integrante
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

enum class DividirCuentaStep {
    BOLETA,
    REPARTO,
    COBRO
}

enum class BillSplitAdjustmentType {
    DESCUENTO,
    CARGO
}

data class ReceiptScanBadgeInfo(val engineLabel: String, val itemsCount: Int)

data class DividirCuentaUiState(
    val currentStep: DividirCuentaStep = DividirCuentaStep.BOLETA,
    val draft: BillSplitDraft = BillSplitDraft(),
    val calculation: BillSplitCalculation = BillSplitCalculator.calculate(BillSplitDraft()),
    val manualTotalInput: String = "",
    val customTipInput: String = "",
    val adjustmentType: BillSplitAdjustmentType = BillSplitAdjustmentType.DESCUENTO,
    val adjustmentInput: String = "",
    val isScanningReceipt: Boolean = false,
    val scanBadge: ReceiptScanBadgeInfo? = null,
    val householdMembers: List<Integrante> = emptyList(),
    val currentUserEmail: String = "",
    val currentUserName: String = "",
    val history: List<BillSplitRecord> = emptyList(),
    val transferInfo: String = "",
    val includeItemBreakdown: Boolean = true,
    val includeTransferInfo: Boolean = false,
    val receiptShareUri: String? = null,
    val attachReceiptImage: Boolean = true,
    val showPrefillScopeSheet: Boolean = false
) {
    val canAdvanceFromBoleta: Boolean
        get() = when (draft.mode) {
            BillSplitMode.IGUALES -> draft.manualTotalClp > 0L
            BillSplitMode.POR_ITEM -> draft.items.isNotEmpty() && calculation.itemsSubtotalClp > 0L
        }

    val canAdvanceFromReparto: Boolean
        get() = draft.participants.size >= 2 &&
            calculation.finalTotalClp > 0L &&
            (draft.mode != BillSplitMode.POR_ITEM || calculation.unassignedItemsCount == 0)

    val myShareAmountClp: Long
        get() = calculation.shares.firstOrNull {
            it.participant.householdEmail.equals(currentUserEmail, ignoreCase = true)
        }?.totalClp
            ?: calculation.shares.firstOrNull { it.participant.id == draft.payerId }?.totalClp
            ?: 0L

    val householdParticipantsCount: Int
        get() = calculation.shares.count { share ->
            share.totalClp > 0L &&
                !share.participant.householdEmail.isNullOrBlank() &&
                householdMembers.any {
                    it.email.equals(share.participant.householdEmail, ignoreCase = true)
                }
        }

    val householdShareAmountClp: Long
        get() = calculation.shares.filter { share ->
            !share.participant.householdEmail.isNullOrBlank() &&
                householdMembers.any {
                    it.email.equals(share.participant.householdEmail, ignoreCase = true)
                }
        }.sumOf { it.totalClp }
}

sealed interface DividirCuentaEvent {
    data class ShowSnackbar(val message: String) : DividirCuentaEvent
    data object NavigateToRegistrar : DividirCuentaEvent
}

@HiltViewModel
class DividirCuentaViewModel @Inject constructor(
    private val receiptCoordinator: BillSplitReceiptCoordinator,
    private val draftCoordinator: BillSplitDraftCoordinator,
    private val crossTabNavigationRepository: CrossTabNavigationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DividirCuentaUiState())
    val uiState: StateFlow<DividirCuentaUiState> = _uiState.asStateFlow()

    private val _events = Channel<DividirCuentaEvent>(capacity = Channel.BUFFERED)
    val events: Flow<DividirCuentaEvent> = _events.receiveAsFlow()

    private val receiptCallbacks = BillSplitReceiptCallbacks(
        getState = _uiState::value,
        updateState = _uiState::update,
        emitSnackbar = ::emitSnackbar
    )

    init {
        receiptCoordinator.observeLocalState(
            scope = viewModelScope,
            updateState = _uiState::update
        )
    }

    fun selectStep(step: DividirCuentaStep) {
        val transition = draftCoordinator.resolveStepTransition(_uiState.value, step)
        _uiState.value = transition.updatedState
        transition.snackbarMessage?.let(::emitSnackbar)
        if (transition.shouldPersistDraft) {
            receiptCoordinator.persistDraft(viewModelScope, transition.updatedState.draft)
        }
    }

    fun startNewSplit() {
        receiptCoordinator.deleteShareableImage(viewModelScope, _uiState.value.receiptShareUri)
        _uiState.update(draftCoordinator::createFreshState)
    }

    fun loadFromHistory(record: BillSplitRecord) {
        receiptCoordinator.deleteShareableImage(viewModelScope, _uiState.value.receiptShareUri)
        _uiState.update { draftCoordinator.applyHistoryRecord(it, record) }
    }

    fun deleteHistoryRecord(recordId: String) {
        receiptCoordinator.deleteHistoryRecord(viewModelScope, recordId, ::emitSnackbar)
    }

    fun onTitleChanged(title: String) {
        updateDraft { it.copy(titulo = title.take(MAX_TITLE_LENGTH)) }
    }

    fun onDateSelected(fechaIso: String) {
        updateDraft { it.copy(fechaIso = fechaIso) }
    }

    fun onModeSelected(mode: BillSplitMode) {
        _uiState.update { draftCoordinator.selectMode(it, mode) }
    }

    fun onManualTotalChanged(raw: String) {
        val digits = sanitizeDigits(raw)
        val amount = digits.toLongOrNull() ?: 0L
        _uiState.update { state ->
            val updated = state.draft.copy(manualTotalClp = amount)
            state.copy(
                manualTotalInput = digits,
                draft = updated,
                calculation = BillSplitCalculator.calculate(updated)
            )
        }
    }

    fun scanReceiptImage(uri: Uri) {
        receiptCoordinator.scanReceiptImage(
            scope = viewModelScope,
            uri = uri,
            callbacks = receiptCallbacks
        )
    }

    fun dismissScanBadge() {
        _uiState.update { it.copy(scanBadge = null) }
    }

    fun upsertItem(editingId: String?, nombre: String, cantidad: Int, precioTotalClp: Long) {
        _uiState.update {
            draftCoordinator.upsertItem(it, editingId, nombre, cantidad, precioTotalClp)
        }
    }

    fun deleteItem(itemId: String) {
        updateDraft { draft ->
            draft.copy(items = draft.items.filterNot { it.id == itemId })
        }
    }

    fun splitItemIntoUnits(itemId: String) {
        updateDraft { draft ->
            val expanded = draft.items.flatMap { item ->
                if (item.id == itemId && item.cantidad > 1) {
                    BillSplitCalculator.splitItemIntoUnits(item)
                } else {
                    listOf(item)
                }
            }
            draft.copy(items = expanded)
        }
    }

    fun addScannedDifferenceAsItem() {
        _uiState.update(draftCoordinator::addScannedDifferenceAsItem)
    }

    fun dismissScannedDifference() {
        updateDraft { it.copy(scannedTotalClp = null) }
    }

    fun onTipPresetSelected(percent: Int?) {
        _uiState.update { state ->
            val updated = state.draft.copy(
                tipPercent = percent,
                customTipClp = if (percent != null) 0L else state.draft.customTipClp
            )
            state.copy(
                draft = updated,
                calculation = BillSplitCalculator.calculate(updated),
                customTipInput = if (percent != null) "" else state.customTipInput
            )
        }
    }

    fun onCustomTipChanged(raw: String) {
        val digits = sanitizeDigits(raw)
        val amount = digits.toLongOrNull() ?: 0L
        _uiState.update { state ->
            val updated = state.draft.copy(tipPercent = null, customTipClp = amount)
            state.copy(
                customTipInput = digits,
                draft = updated,
                calculation = BillSplitCalculator.calculate(updated)
            )
        }
    }

    fun onAdjustmentTypeSelected(type: BillSplitAdjustmentType) {
        _uiState.update { state ->
            val absAmount = state.adjustmentInput.toLongOrNull() ?: 0L
            val signed = if (type == BillSplitAdjustmentType.DESCUENTO) -absAmount else absAmount
            val updated = state.draft.copy(adjustmentClp = signed)
            state.copy(
                adjustmentType = type,
                draft = updated,
                calculation = BillSplitCalculator.calculate(updated)
            )
        }
    }

    fun onAdjustmentAmountChanged(raw: String) {
        val digits = sanitizeDigits(raw)
        val absAmount = digits.toLongOrNull() ?: 0L
        _uiState.update { state ->
            val signed = if (state.adjustmentType == BillSplitAdjustmentType.DESCUENTO) {
                -absAmount
            } else {
                absAmount
            }
            val updated = state.draft.copy(adjustmentClp = signed)
            state.copy(
                adjustmentInput = digits,
                draft = updated,
                calculation = BillSplitCalculator.calculate(updated)
            )
        }
    }

    fun onExtraDistributionSelected(mode: ExtraDistributionMode) {
        updateDraft { it.copy(extraDistributionMode = mode) }
    }

    fun addParticipant(nombre: String, householdEmail: String? = null) {
        val result = draftCoordinator.addParticipant(_uiState.value, nombre, householdEmail)
        _uiState.value = result.updatedState
        result.snackbarMessage?.let(::emitSnackbar)
    }

    fun toggleHouseholdMember(member: Integrante) {
        val existing = _uiState.value.draft.participants.firstOrNull {
            it.householdEmail.equals(member.email, ignoreCase = true)
        }
        if (existing != null) {
            removeParticipant(existing.id)
        } else {
            addParticipant(nombre = member.displayName, householdEmail = member.email)
        }
    }

    fun removeParticipant(participantId: String) {
        _uiState.update { draftCoordinator.removeParticipant(it, participantId) }
    }

    fun selectPayer(participantId: String) {
        updateDraft { draft ->
            draft.copy(
                payerId = participantId,
                participants = draft.participants.map { p ->
                    if (p.id == participantId) p.copy(isPagado = false) else p
                }
            )
        }
    }

    fun toggleItemAssignee(itemId: String, participantId: String) {
        updateDraft { draft ->
            draft.copy(
                items = draft.items.map { item ->
                    if (item.id != itemId) {
                        item
                    } else {
                        val next = if (participantId in item.asignadosIds) {
                            item.asignadosIds - participantId
                        } else {
                            item.asignadosIds + participantId
                        }
                        item.copy(asignadosIds = next)
                    }
                }
            )
        }
    }

    fun toggleItemAssignAll(itemId: String) {
        updateDraft { draft ->
            val allIds = draft.participants.map { it.id }.toSet()
            draft.copy(
                items = draft.items.map { item ->
                    if (item.id != itemId) {
                        item
                    } else {
                        val next = if (item.asignadosIds.containsAll(allIds) &&
                            allIds.isNotEmpty()
                        ) {
                            emptySet()
                        } else {
                            allIds
                        }
                        item.copy(asignadosIds = next)
                    }
                }
            )
        }
    }

    fun assignRemainingItemsToAll() {
        updateDraft { draft ->
            val allIds = draft.participants.map { it.id }.toSet()
            if (allIds.isEmpty()) return@updateDraft draft
            draft.copy(
                items = draft.items.map { item ->
                    if (item.asignadosIds.none { it in allIds }) {
                        item.copy(asignadosIds = allIds)
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun toggleParticipantPaid(participantId: String) {
        updateDraft { draft ->
            draft.copy(
                participants = draft.participants.map { p ->
                    if (p.id == participantId) p.copy(isPagado = !p.isPagado) else p
                }
            )
        }
        receiptCoordinator.persistDraft(viewModelScope, _uiState.value.draft)
    }

    fun onIncludeItemBreakdownChanged(include: Boolean) {
        _uiState.update { it.copy(includeItemBreakdown = include) }
    }

    fun onAttachReceiptImageChanged(attach: Boolean) {
        _uiState.update { it.copy(attachReceiptImage = attach) }
    }

    fun onIncludeTransferInfoChanged(include: Boolean) {
        _uiState.update { it.copy(includeTransferInfo = include) }
    }

    fun onTransferInfoChanged(info: String) {
        val capped = info.take(MAX_TRANSFER_INFO)
        _uiState.update { it.copy(transferInfo = capped) }
        receiptCoordinator.saveTransferInfoDebounced(viewModelScope, capped)
    }

    fun buildShareText(): String = draftCoordinator.buildShareText(_uiState.value)

    fun onRequestLoadInRegistrar() {
        applyRegistrarPrefillDecision(draftCoordinator.resolveRegistrarPrefill(_uiState.value))
    }

    fun dismissPrefillScopeSheet() {
        _uiState.update { it.copy(showPrefillScopeSheet = false) }
    }

    fun loadInRegistrar(scope: BillSplitPrefillScope) {
        _uiState.update { it.copy(showPrefillScopeSheet = false) }
        applyRegistrarPrefillDecision(
            draftCoordinator.resolveRegistrarPrefill(_uiState.value, scopeOverride = scope)
        )
    }

    private fun applyRegistrarPrefillDecision(decision: RegistrarPrefillDecision) {
        when (decision) {
            RegistrarPrefillDecision.ShowScopeSheet ->
                _uiState.update { it.copy(showPrefillScopeSheet = true) }

            is RegistrarPrefillDecision.Invalid -> emitSnackbar(decision.snackbarMessage)

            is RegistrarPrefillDecision.Ready -> {
                receiptCoordinator.persistDraft(viewModelScope, _uiState.value.draft)
                crossTabNavigationRepository.requestBillSplitPrefill(decision.prefill)
                _events.trySend(DividirCuentaEvent.NavigateToRegistrar)
            }
        }
    }

    private fun updateDraft(transform: (BillSplitDraft) -> BillSplitDraft) {
        _uiState.update { state ->
            val updated = transform(state.draft)
            state.copy(
                draft = updated,
                calculation = BillSplitCalculator.calculate(updated)
            )
        }
    }

    private fun emitSnackbar(message: String) {
        _events.trySend(DividirCuentaEvent.ShowSnackbar(message))
    }

    override fun onCleared() {
        receiptCoordinator.deleteShareableImageAsync(_uiState.value.receiptShareUri)
    }

    companion object {
        private const val MAX_CLP_DIGITS = 9
        private const val MAX_TITLE_LENGTH = 60
        private const val MAX_TRANSFER_INFO = 240

        internal fun sanitizeDigits(raw: String): String =
            raw.filter { it.isDigit() }.take(MAX_CLP_DIGITS)
    }
}
