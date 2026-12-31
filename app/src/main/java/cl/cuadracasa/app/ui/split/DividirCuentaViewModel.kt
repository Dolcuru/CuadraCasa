package cl.cuadracasa.app.ui.split

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.BillSplitRepository
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.logic.BillSplitCalculator
import cl.cuadracasa.app.domain.logic.BillSplitShareFormatter
import cl.cuadracasa.app.domain.model.BillSplitCalculation
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitParticipant
import cl.cuadracasa.app.domain.model.BillSplitPrefillScope
import cl.cuadracasa.app.domain.model.BillSplitRecord
import cl.cuadracasa.app.domain.model.ExtraDistributionMode
import cl.cuadracasa.app.domain.model.Integrante
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    private val receiptImageAnalyzer: ReceiptImageAnalyzer,
    private val billSplitRepository: BillSplitRepository,
    private val preferencesRepository: PreferencesRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DividirCuentaUiState())
    val uiState: StateFlow<DividirCuentaUiState> = _uiState.asStateFlow()

    private val _events = Channel<DividirCuentaEvent>(capacity = Channel.BUFFERED)
    val events: Flow<DividirCuentaEvent> = _events.receiveAsFlow()

    private var transferInfoLoadedOnce = false
    private var transferInfoSaveJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesRepository.cachedMembersFlow.collect { cached ->
                _uiState.update { it.copy(householdMembers = cached) }
            }
        }
        viewModelScope.launch {
            combine(
                preferencesRepository.userEmailFlow,
                preferencesRepository.userNameFlow
            ) { email, name -> email.orEmpty() to name.orEmpty() }
                .collect { (email, name) ->
                    _uiState.update { state ->
                        state.copy(
                            currentUserEmail = email,
                            currentUserName = name
                        )
                    }
                }
        }
        viewModelScope.launch {
            billSplitRepository.observeHistory().collect { records ->
                _uiState.update { it.copy(history = records) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.billSplitTransferInfoFlow.collect { info ->
                if (!transferInfoLoadedOnce) {
                    transferInfoLoadedOnce = true
                    _uiState.update { state ->
                        state.copy(
                            transferInfo = info,
                            includeTransferInfo = info.isNotBlank()
                        )
                    }
                }
            }
        }
    }

    fun selectStep(step: DividirCuentaStep) {
        if (step == DividirCuentaStep.REPARTO) {
            ensureInitialParticipant()
        }
        if (step == DividirCuentaStep.COBRO) {
            ensureInitialParticipant()
            val updated = _uiState.value
            if (updated.draft.participants.size < 2 || updated.calculation.finalTotalClp <= 0L) {
                emitSnackbar(
                    "Completa el monto y al menos 2 participantes para ver el cobro."
                )
                return
            }
            if (updated.draft.mode == BillSplitMode.POR_ITEM &&
                updated.calculation.unassignedItemsCount > 0
            ) {
                val missing = updated.calculation.unassignedItemsCount
                val label = if (missing == 1) "1 ítem" else "$missing ítems"
                emitSnackbar("Falta repartir toda la boleta: quedan $label sin asignar.")
                _uiState.update { it.copy(currentStep = DividirCuentaStep.REPARTO) }
                return
            }
            persistCurrentDraft()
        }
        _uiState.update { it.copy(currentStep = step) }
    }

    fun startNewSplit() {
        val previousShareUri = _uiState.value.receiptShareUri
        if (!previousShareUri.isNullOrBlank()) {
            viewModelScope.launch {
                receiptImageAnalyzer.deleteShareableImage(previousShareUri)
            }
        }
        val freshDraft = BillSplitDraft()
        _uiState.update { state ->
            state.copy(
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
    }

    fun loadFromHistory(record: BillSplitRecord) {
        val previousShareUri = _uiState.value.receiptShareUri
        if (!previousShareUri.isNullOrBlank()) {
            viewModelScope.launch {
                receiptImageAnalyzer.deleteShareableImage(previousShareUri)
            }
        }
        val draft = record.draft
        val calc = BillSplitCalculator.calculate(draft)
        val adjType = if (draft.adjustmentClp < 0L) {
            BillSplitAdjustmentType.DESCUENTO
        } else {
            BillSplitAdjustmentType.CARGO
        }
        val adjDigits = abs(draft.adjustmentClp).takeIf { it > 0L }?.toString().orEmpty()
        _uiState.update { state ->
            state.copy(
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
    }

    fun deleteHistoryRecord(recordId: String) {
        viewModelScope.launch {
            billSplitRepository.deleteById(recordId)
            emitSnackbar("Cuenta eliminada del historial.")
        }
    }

    fun onTitleChanged(title: String) {
        updateDraft { it.copy(titulo = title.take(MAX_TITLE_LENGTH)) }
    }

    fun onDateSelected(fechaIso: String) {
        updateDraft { it.copy(fechaIso = fechaIso) }
    }

    fun onModeSelected(mode: BillSplitMode) {
        _uiState.update { state ->
            val currentDraft = state.draft
            if (currentDraft.mode == mode) return@update state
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
            state.copy(
                draft = updated,
                calculation = BillSplitCalculator.calculate(updated),
                manualTotalInput = syncedManual.takeIf { it > 0L }?.toString().orEmpty()
            )
        }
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
        if (_uiState.value.isScanningReceipt) return
        viewModelScope.launch {
            val previousShareUri = _uiState.value.receiptShareUri
            _uiState.update { it.copy(isScanningReceipt = true, scanBadge = null) }
            val result = try {
                receiptImageAnalyzer.analyzeItems(uri)
            } finally {
                _uiState.update { it.copy(isScanningReceipt = false) }
            }
            if (result == null) {
                emitSnackbar(
                    "No se detectaron productos ni total claros. " +
                        "Prueba con mejor luz o ingrésalos manualmente."
                )
                return@launch
            }
            receiptImageAnalyzer.deleteShareableImage(previousShareUri)
            val parsed = result.parsed
            val shareUriString = result.shareableImageUri?.toString()

            val items = parsed.items.map { item ->
                BillSplitItem(
                    nombre = item.nombre,
                    cantidad = item.cantidad,
                    precioTotalClp = item.precioTotalClp,
                    descuentoAplicadoClp = item.descuentoAplicadoClp
                )
            }
            val detectedMode = if (items.isNotEmpty()) {
                BillSplitMode.POR_ITEM
            } else {
                BillSplitMode.IGUALES
            }
            val baseForTip = if (items.isNotEmpty()) {
                items.sumOf { it.precioTotalClp }
            } else {
                parsed.subtotalClp ?: parsed.totalClp ?: 0L
            }
            val detectedTip = parsed.propinaClp?.takeIf { it > 0L }
            val isTenPercentTip = detectedTip != null &&
                baseForTip > 0L &&
                abs(detectedTip - (baseForTip * 0.10).roundToLong()) <= 15L
            val tipPercent = when {
                detectedTip == null -> 0
                isTenPercentTip -> 10
                else -> null
            }
            val customTip = if (tipPercent == null) detectedTip ?: 0L else 0L
            val discount = parsed.descuentoClp?.takeIf { it > 0L } ?: 0L
            val manualTotal = parsed.totalClp ?: baseForTip

            _uiState.update { state ->
                val updated = state.draft.copy(
                    titulo = parsed.comercio.ifBlank { state.draft.titulo },
                    fechaIso = parsed.fechaIso ?: state.draft.fechaIso,
                    mode = detectedMode,
                    manualTotalClp = manualTotal,
                    scannedTotalClp = parsed.totalClp,
                    items = items,
                    tipPercent = tipPercent,
                    customTipClp = customTip,
                    adjustmentClp = if (discount > 0L) -discount else 0L
                )
                state.copy(
                    isScanningReceipt = false,
                    scanBadge = ReceiptScanBadgeInfo(
                        engineLabel = parsed.engine.label,
                        itemsCount = items.size
                    ),
                    draft = updated,
                    calculation = BillSplitCalculator.calculate(updated),
                    manualTotalInput = manualTotal.takeIf { it > 0L }?.toString().orEmpty(),
                    customTipInput = customTip.takeIf { it > 0L }?.toString().orEmpty(),
                    adjustmentType = BillSplitAdjustmentType.DESCUENTO,
                    adjustmentInput = discount.takeIf { it > 0L }?.toString().orEmpty(),
                    receiptShareUri = shareUriString,
                    attachReceiptImage = shareUriString != null
                )
            }

            val msg = if (items.isNotEmpty()) {
                "Boleta leída: ${items.size} ítems en ${parsed.comercio}"
            } else {
                val totalLabel = ValidationUtils.formatClp(manualTotal)
                "Total leído: ${parsed.comercio} · $totalLabel"
            }
            emitSnackbar(msg)
        }
    }

    fun dismissScanBadge() {
        _uiState.update { it.copy(scanBadge = null) }
    }

    fun upsertItem(editingId: String?, nombre: String, cantidad: Int, precioTotalClp: Long) {
        val cleanName = nombre.trim().take(MAX_ITEM_NAME_LENGTH)
        if (cleanName.isBlank() || precioTotalClp <= 0L) return
        val safeQty = cantidad.coerceIn(1, MAX_ITEM_QTY)
        updateDraft { draft ->
            val updatedItems = if (editingId == null) {
                draft.items + BillSplitItem(
                    nombre = cleanName,
                    cantidad = safeQty,
                    precioTotalClp = precioTotalClp
                )
            } else {
                draft.items.map { item ->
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
            draft.copy(mode = BillSplitMode.POR_ITEM, items = updatedItems)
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
        val currentState = _uiState.value
        val diff = currentState.calculation.scannedTotalDiffClp ?: return
        if (diff <= 0L) return
        updateDraft { draft ->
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
        val cleanName = nombre.trim().take(MAX_PARTICIPANT_NAME)
        if (cleanName.isBlank()) return
        val current = _uiState.value.draft.participants
        val duplicate = current.any {
            it.nombre.equals(cleanName, ignoreCase = true) ||
                (
                    !householdEmail.isNullOrBlank() &&
                        it.householdEmail.equals(householdEmail, ignoreCase = true)
                    )
        }
        if (duplicate) {
            emitSnackbar("«$cleanName» ya está en la lista.")
            return
        }
        val participant = BillSplitParticipant(
            id = UUID.randomUUID().toString(),
            nombre = cleanName,
            householdEmail = householdEmail?.trim()?.takeIf { it.isNotBlank() }
        )
        updateDraft { draft ->
            val nextParticipants = draft.participants + participant
            draft.copy(
                participants = nextParticipants,
                payerId = draft.payerId ?: participant.id
            )
        }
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
        updateDraft { draft ->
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
        persistCurrentDraft()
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
        transferInfoLoadedOnce = true
        _uiState.update { it.copy(transferInfo = capped) }
        transferInfoSaveJob?.cancel()
        transferInfoSaveJob = viewModelScope.launch {
            delay(TRANSFER_INFO_SAVE_DEBOUNCE)
            preferencesRepository.saveBillSplitTransferInfo(capped)
        }
    }

    fun buildShareText(): String {
        val state = _uiState.value
        val transferSnippet = if (state.includeTransferInfo) state.transferInfo else null
        return BillSplitShareFormatter.formatForSharing(
            draft = state.draft,
            calculation = state.calculation,
            includeItemBreakdown = state.includeItemBreakdown,
            transferInfo = transferSnippet
        )
    }

    fun onRequestLoadInRegistrar() {
        val state = _uiState.value
        val hasExternals = state.draft.participants.any { !it.isHouseholdMember }
        val householdCount = state.householdParticipantsCount
        val canOfferBoth = hasExternals &&
            householdCount >= 2 &&
            state.myShareAmountClp > 0L &&
            state.householdShareAmountClp > state.myShareAmountClp

        if (canOfferBoth) {
            _uiState.update { it.copy(showPrefillScopeSheet = true) }
        } else if (!hasExternals && householdCount >= 1) {
            loadInRegistrar(BillSplitPrefillScope.HOUSEHOLD_SHARE)
        } else {
            loadInRegistrar(BillSplitPrefillScope.MY_SHARE)
        }
    }

    fun dismissPrefillScopeSheet() {
        _uiState.update { it.copy(showPrefillScopeSheet = false) }
    }

    fun loadInRegistrar(scope: BillSplitPrefillScope) {
        _uiState.update { it.copy(showPrefillScopeSheet = false) }
        val state = _uiState.value
        val prefill = BillSplitCalculator.buildRegistrarPrefill(
            draft = state.draft,
            calculation = state.calculation,
            householdMembers = state.householdMembers,
            currentUserEmail = state.currentUserEmail,
            scope = scope
        )
        if (prefill == null) {
            emitSnackbar("No hay un monto válido para cargar en Registrar.")
            return
        }
        persistCurrentDraft()
        crossTabNavigationRepository.requestBillSplitPrefill(prefill)
        _events.trySend(DividirCuentaEvent.NavigateToRegistrar)
    }

    private fun ensureInitialParticipant() {
        val state = _uiState.value
        if (state.draft.participants.isNotEmpty()) return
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
        updateDraft { draft ->
            draft.copy(
                participants = listOf(participant),
                payerId = participant.id
            )
        }
    }

    private fun persistCurrentDraft() {
        val draft = _uiState.value.draft
        if (draft.participants.isEmpty()) return
        viewModelScope.launch {
            billSplitRepository.saveDraft(draft)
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
        receiptImageAnalyzer.deleteShareableImageAsync(_uiState.value.receiptShareUri)
    }

    companion object {
        private val TRANSFER_INFO_SAVE_DEBOUNCE = 300.milliseconds
        private const val MAX_CLP_DIGITS = 9
        private const val MAX_TITLE_LENGTH = 60
        private const val MAX_ITEM_NAME_LENGTH = 56
        private const val MAX_ITEM_QTY = 30
        private const val MAX_PARTICIPANT_NAME = 32
        private const val MAX_TRANSFER_INFO = 240

        internal fun sanitizeDigits(raw: String): String =
            raw.filter { it.isDigit() }.take(MAX_CLP_DIGITS)
    }
}
