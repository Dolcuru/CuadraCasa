package cl.cuadracasa.app.ui.split

import android.net.Uri
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.BillSplitRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.logic.BillSplitCalculator
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.ParsedReceiptDetailed
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class BillSplitReceiptCallbacks(
    val getState: () -> DividirCuentaUiState,
    val updateState: ((DividirCuentaUiState) -> DividirCuentaUiState) -> Unit,
    val emitSnackbar: (String) -> Unit
)

data class ParsedReceiptApplyResult(
    val updatedState: DividirCuentaUiState,
    val snackbarMessage: String
)

/**
 * Coordina el escaneo de boletas (imagen/PDF), la persistencia del historial local,
 * la observación de preferencias de transferencia y la limpieza de archivos temporales
 * compartibles fuera de [DividirCuentaViewModel].
 */
class BillSplitReceiptCoordinator @Inject constructor(
    private val receiptImageAnalyzer: ReceiptImageAnalyzer,
    private val billSplitRepository: BillSplitRepository,
    private val preferencesRepository: PreferencesRepository
) {
    private var transferInfoLoadedOnce = false
    private var transferInfoSaveJob: Job? = null

    fun observeLocalState(
        scope: CoroutineScope,
        updateState: ((DividirCuentaUiState) -> DividirCuentaUiState) -> Unit
    ) {
        scope.launch {
            preferencesRepository.cachedMembersFlow.collect { cached ->
                updateState { it.copy(householdMembers = cached) }
            }
        }
        scope.launch {
            combine(
                preferencesRepository.userEmailFlow,
                preferencesRepository.userNameFlow
            ) { email, name -> email.orEmpty() to name.orEmpty() }
                .collect { (email, name) ->
                    updateState { state ->
                        state.copy(
                            currentUserEmail = email,
                            currentUserName = name
                        )
                    }
                }
        }
        scope.launch {
            billSplitRepository.observeHistory().collect { records ->
                updateState { it.copy(history = records) }
            }
        }
        scope.launch {
            preferencesRepository.billSplitTransferInfoFlow.collect { info ->
                if (!transferInfoLoadedOnce) {
                    transferInfoLoadedOnce = true
                    updateState { state ->
                        state.copy(
                            transferInfo = info,
                            includeTransferInfo = info.isNotBlank()
                        )
                    }
                }
            }
        }
    }

    fun scanReceiptImage(scope: CoroutineScope, uri: Uri, callbacks: BillSplitReceiptCallbacks) {
        if (callbacks.getState().isScanningReceipt) return
        scope.launch {
            val previousShareUri = callbacks.getState().receiptShareUri
            callbacks.updateState { it.copy(isScanningReceipt = true, scanBadge = null) }
            val result = try {
                receiptImageAnalyzer.analyzeItems(uri)
            } finally {
                callbacks.updateState { it.copy(isScanningReceipt = false) }
            }
            if (result == null) {
                callbacks.emitSnackbar(
                    "No se detectaron productos ni total claros. " +
                        "Prueba con mejor luz o ingrésalos manualmente."
                )
                return@launch
            }
            receiptImageAnalyzer.deleteShareableImage(previousShareUri)
            val shareUriString = result.shareableImageUri?.toString()
            var summaryMessage: String? = null
            callbacks.updateState { state ->
                val applied = applyParsedReceipt(state, result.parsed, shareUriString)
                summaryMessage = applied.snackbarMessage
                applied.updatedState
            }
            summaryMessage?.let(callbacks.emitSnackbar)
        }
    }

    fun deleteShareableImage(scope: CoroutineScope, shareUri: String?) {
        if (shareUri.isNullOrBlank()) return
        scope.launch {
            receiptImageAnalyzer.deleteShareableImage(shareUri)
        }
    }

    fun deleteShareableImageAsync(shareUri: String?) {
        receiptImageAnalyzer.deleteShareableImageAsync(shareUri)
    }

    fun persistDraft(scope: CoroutineScope, draft: BillSplitDraft) {
        if (draft.participants.isEmpty()) return
        scope.launch {
            billSplitRepository.saveDraft(draft)
        }
    }

    fun deleteHistoryRecord(
        scope: CoroutineScope,
        recordId: String,
        emitSnackbar: (String) -> Unit
    ) {
        scope.launch {
            billSplitRepository.deleteById(recordId)
            emitSnackbar("Cuenta eliminada del historial.")
        }
    }

    fun saveTransferInfoDebounced(scope: CoroutineScope, cappedInfo: String) {
        transferInfoLoadedOnce = true
        transferInfoSaveJob?.cancel()
        transferInfoSaveJob = scope.launch {
            delay(TRANSFER_INFO_SAVE_DEBOUNCE)
            preferencesRepository.saveBillSplitTransferInfo(cappedInfo)
        }
    }

    internal fun applyParsedReceipt(
        state: DividirCuentaUiState,
        parsed: ParsedReceiptDetailed,
        shareUriString: String?
    ): ParsedReceiptApplyResult {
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
        val (tipPercent, customTip) = resolveDetectedTip(baseForTip, parsed.propinaClp)
        val discount = parsed.descuentoClp?.takeIf { it > 0L } ?: 0L
        val manualTotal = parsed.totalClp ?: baseForTip

        val updatedDraft = state.draft.copy(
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
        val updatedState = state.copy(
            isScanningReceipt = false,
            scanBadge = ReceiptScanBadgeInfo(
                engineLabel = parsed.engine.label,
                itemsCount = items.size
            ),
            draft = updatedDraft,
            calculation = BillSplitCalculator.calculate(updatedDraft),
            manualTotalInput = manualTotal.takeIf { it > 0L }?.toString().orEmpty(),
            customTipInput = customTip.takeIf { it > 0L }?.toString().orEmpty(),
            adjustmentType = BillSplitAdjustmentType.DESCUENTO,
            adjustmentInput = discount.takeIf { it > 0L }?.toString().orEmpty(),
            receiptShareUri = shareUriString,
            attachReceiptImage = shareUriString != null
        )
        val message = if (items.isNotEmpty()) {
            "Boleta leída: ${items.size} ítems en ${parsed.comercio}"
        } else {
            "Total leído: ${parsed.comercio} · ${ValidationUtils.formatClp(manualTotal)}"
        }
        return ParsedReceiptApplyResult(
            updatedState = updatedState,
            snackbarMessage = message
        )
    }

    private fun resolveDetectedTip(baseForTip: Long, rawTip: Long?): Pair<Int?, Long> {
        val detectedTip = rawTip?.takeIf { it > 0L } ?: return 0 to 0L
        val isTenPercent = baseForTip > 0L &&
            abs(detectedTip - (baseForTip * 0.10).roundToLong()) <= 15L
        return if (isTenPercent) 10 to 0L else null to detectedTip
    }

    companion object {
        private val TRANSFER_INFO_SAVE_DEBOUNCE = 300.milliseconds
    }
}
