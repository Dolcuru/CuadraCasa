package cl.cuadracasa.app.ui.expense

import android.net.Uri
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.SharedPurchaseImageRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.logic.BankNotificationParser
import cl.cuadracasa.app.domain.logic.ParsedReceipt
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.BillSplitExpensePrefill
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

sealed interface IntakeApplyResult {
    data class Error(val message: String) : IntakeApplyResult
    data class Applied(
        val updatedState: NuevoGastoUiState,
        val targetMoneda: Moneda,
        val userPickedDate: Boolean,
        val userSelectedCategoryManually: Boolean,
        val snackbarMessage: String
    ) : IntakeApplyResult
}

class ExpenseIntakeCoordinator internal constructor(
    private val sharedPurchaseTextRepository: SharedPurchaseTextRepository,
    private val sharedPurchaseImageRepository: SharedPurchaseImageRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val analyzeReceipt: suspend (Uri, List<String>) -> ParsedReceipt?
) {
    @Inject
    constructor(
        sharedPurchaseTextRepository: SharedPurchaseTextRepository,
        sharedPurchaseImageRepository: SharedPurchaseImageRepository,
        receiptImageAnalyzer: ReceiptImageAnalyzer,
        crossTabNavigationRepository: CrossTabNavigationRepository
    ) : this(
        sharedPurchaseTextRepository = sharedPurchaseTextRepository,
        sharedPurchaseImageRepository = sharedPurchaseImageRepository,
        crossTabNavigationRepository = crossTabNavigationRepository,
        analyzeReceipt = { uri, categories ->
            receiptImageAnalyzer.analyze(imageUri = uri, availableCategories = categories)
        }
    )
    val autoPasteRequest: StateFlow<Boolean> = crossTabNavigationRepository.autoPasteRequest
    val openReceiptScannerRequest: StateFlow<Boolean> =
        crossTabNavigationRepository.openReceiptScannerRequest
    val pendingSharedText: StateFlow<String?> = sharedPurchaseTextRepository.pendingText
    val pendingSharedImage: StateFlow<Uri?> = sharedPurchaseImageRepository.pendingImageUri
    val duplicateMovimientoRequest: StateFlow<Movimiento?> =
        crossTabNavigationRepository.duplicateMovimientoRequest
    val billSplitPrefillRequest: StateFlow<BillSplitExpensePrefill?> =
        crossTabNavigationRepository.billSplitPrefillRequest

    fun consumeAutoPasteRequest(): Boolean =
        crossTabNavigationRepository.consumeAutoPasteFromClipboard()

    fun consumeOpenReceiptScannerRequest(): Boolean =
        crossTabNavigationRepository.consumeOpenReceiptScanner()

    fun consumeSharedText(): String? = sharedPurchaseTextRepository.consumeSharedText()

    fun consumeSharedImage(): Uri? = sharedPurchaseImageRepository.consumeSharedImage()

    fun consumeDuplicateMovimiento(): Movimiento? =
        crossTabNavigationRepository.consumeDuplicateMovimiento()

    fun consumeBillSplitPrefill(): BillSplitExpensePrefill? =
        crossTabNavigationRepository.consumeBillSplitPrefill()

    fun parsePurchaseText(
        rawText: String,
        state: NuevoGastoUiState,
        categoryHistory: Map<String, String>
    ): IntakeApplyResult {
        val clean = rawText.trim()
        if (clean.isBlank()) {
            return IntakeApplyResult.Error("El portapapeles está vacío.")
        }
        val parsed = BankNotificationParser.parseFreeText(clean)
            ?: return IntakeApplyResult.Error("No se reconoció un monto de compra en el texto.")

        val formattedAmountInput = NuevoGastoFormHelpers.formatAmountForInput(
            moneda = parsed.moneda,
            amount = parsed.montoOriginal
        )
        val expenseCategory = NuevoGastoFormHelpers.resolveExpenseCategory(
            description = parsed.descripcion,
            history = categoryHistory,
            state = state
        )
        val updated = state.copy(
            tipoMovimiento = TipoMovimiento.GASTO,
            categoria = expenseCategory,
            fechaIso = parsed.fechaIso,
            descripcion = parsed.descripcion,
            montoInput = formattedAmountInput,
            appliedSuggestionId = null,
            validationError = null
        )
        val displayAmount = NuevoGastoFormHelpers.formatDisplayAmount(
            moneda = parsed.moneda,
            amount = parsed.montoOriginal
        )
        return IntakeApplyResult.Applied(
            updatedState = updated,
            targetMoneda = parsed.moneda,
            userPickedDate = true,
            userSelectedCategoryManually = false,
            snackbarMessage = "Compra cargada: ${parsed.descripcion} · $displayAmount"
        )
    }

    suspend fun analyzeReceiptImage(uri: Uri, expenseCategories: List<String>): ParsedReceipt? =
        analyzeReceipt(uri, expenseCategories)

    fun applyParsedReceipt(
        parsed: ParsedReceipt,
        state: NuevoGastoUiState,
        categoryHistory: Map<String, String>
    ): IntakeApplyResult.Applied {
        val formattedAmountInput = NuevoGastoFormHelpers.formatAmountForInput(
            moneda = parsed.moneda,
            amount = parsed.montoOriginal
        )
        val resolvedCategory = NuevoGastoFormHelpers.resolveExpenseCategory(
            description = parsed.descripcion,
            history = categoryHistory,
            state = state,
            suggestedCategory = parsed.suggestedCategory
        )
        val updated = state.copy(
            tipoMovimiento = TipoMovimiento.GASTO,
            categoria = resolvedCategory,
            fechaIso = parsed.fechaIso ?: state.fechaIso,
            descripcion = parsed.descripcion,
            montoInput = formattedAmountInput,
            appliedSuggestionId = null,
            isScanningReceipt = false,
            receiptScanBadge = "Boleta leída con ${parsed.engine.label} · Revisa antes de guardar",
            validationError = null
        )
        val displayAmount = NuevoGastoFormHelpers.formatDisplayAmount(
            moneda = parsed.moneda,
            amount = parsed.montoOriginal
        )
        return IntakeApplyResult.Applied(
            updatedState = updated,
            targetMoneda = parsed.moneda,
            userPickedDate = parsed.fechaIso != null,
            userSelectedCategoryManually = false,
            snackbarMessage = "Boleta detectada: ${parsed.descripcion} · $displayAmount"
        )
    }

    fun applyDuplicateMovimiento(mov: Movimiento, state: NuevoGastoUiState): IntakeApplyResult {
        val today = DateTimeUtils.todayIsoSantiago()
        val formattedAmount = NuevoGastoFormHelpers.formatAmountForInput(
            moneda = mov.moneda,
            amount = mov.montoOriginal
        )
        val parsedDetalle = RepartoCalculator.fromJson(mov.detalleRepartoJson)
        val normalizedModo = normalizeDuplicatedModo(mov.modoReparto)
        val matchedCategory = resolveDuplicatedCategory(mov, state)
        val payer = state.integrantes.firstOrNull {
            it.email.equals(mov.pagadoPor, ignoreCase = true)
        }?.email ?: mov.pagadoPor.ifBlank { state.pagadoPorEmail }

        val recipients = if (mov.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
            val fromDetalle = parsedDetalle.keys
                .filterNot { it.equals(payer, ignoreCase = true) }
                .toSet()
            NuevoGastoFormHelpers.resolveTransferRecipients(
                members = state.integrantes,
                payerEmail = payer,
                currentRecipients = fromDetalle,
                autoSelectSingle = true
            )
        } else {
            state.transferRecipientEmails
        }

        val pctMap = resolveDuplicatedPercentages(
            normalizedModo = normalizedModo,
            parsedDetalle = parsedDetalle,
            state = state
        )

        val updated = state.copy(
            tipoMovimiento = mov.tipoMovimiento,
            fechaIso = today,
            pagadoPorEmail = payer,
            transferRecipientEmails = recipients,
            transferRecipientAmounts = emptyMap(),
            categoria = matchedCategory,
            descripcion = mov.descripcion,
            montoInput = formattedAmount,
            modoReparto = if (mov.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
                state.modoReparto
            } else {
                normalizedModo
            },
            porcentajesInput = pctMap,
            appliedSuggestionId = null,
            validationError = null
        )
        return IntakeApplyResult.Applied(
            updatedState = updated,
            targetMoneda = mov.moneda,
            userPickedDate = false,
            userSelectedCategoryManually = true,
            snackbarMessage = "Movimiento copiado con fecha de hoy. Revisa y guarda."
        )
    }

    fun applyBillSplitPrefill(
        prefill: BillSplitExpensePrefill,
        state: NuevoGastoUiState,
        categoryHistory: Map<String, String>
    ): IntakeApplyResult {
        val formattedAmount = prefill.montoClp
            .coerceAtLeast(0L)
            .toString()
            .take(NuevoGastoFormHelpers.MAX_CLP_DIGITS)
        val safeDate = prefill.fechaIso.ifBlank { DateTimeUtils.todayIsoSantiago() }
        val resolvedCategory = NuevoGastoFormHelpers.resolveExpenseCategory(
            description = prefill.descripcion,
            history = categoryHistory,
            state = state
        )
        val payer = state.integrantes.firstOrNull {
            it.email.equals(prefill.pagadoPorEmail, ignoreCase = true)
        }?.email ?: prefill.pagadoPorEmail.ifBlank { state.pagadoPorEmail }

        val pctMap = resolvePrefillPercentages(prefill, state)
        val updated = state.copy(
            tipoMovimiento = TipoMovimiento.GASTO,
            fechaIso = safeDate,
            pagadoPorEmail = payer,
            categoria = resolvedCategory,
            descripcion = prefill.descripcion,
            montoInput = formattedAmount,
            modoReparto = prefill.modoReparto,
            porcentajesInput = pctMap,
            appliedSuggestionId = null,
            receiptScanBadge = null,
            validationError = null
        )
        val formattedClp = ValidationUtils.formatClp(prefill.montoClp)
        return IntakeApplyResult.Applied(
            updatedState = updated,
            targetMoneda = Moneda.CLP,
            userPickedDate = prefill.fechaIso.isNotBlank(),
            userSelectedCategoryManually = false,
            snackbarMessage = "Cuenta cargada: ${prefill.descripcion} · $formattedClp"
        )
    }

    private fun normalizeDuplicatedModo(modo: ModoReparto): ModoReparto = when (modo) {
        ModoReparto.INGRESO -> ModoReparto.PERSONAL
        ModoReparto.CIEN_COMUN -> ModoReparto.IGUALES
        ModoReparto.TRANSFERENCIA -> ModoReparto.IGUALES
        else -> modo
    }

    private fun resolveDuplicatedCategory(mov: Movimiento, state: NuevoGastoUiState): String {
        if (mov.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
            return Constants.CATEGORY_TRANSFERENCIA
        }
        val targetCategories = if (mov.tipoMovimiento == TipoMovimiento.INGRESO) {
            state.incomeCategories
        } else {
            state.expenseCategories
        }
        return targetCategories.firstOrNull { it.equals(mov.categoria, ignoreCase = true) }
            ?: mov.categoria.ifBlank { targetCategories.firstOrNull().orEmpty() }
    }

    private fun resolveDuplicatedPercentages(
        normalizedModo: ModoReparto,
        parsedDetalle: Map<String, Double>,
        state: NuevoGastoUiState
    ): Map<String, String> {
        if (normalizedModo != ModoReparto.PORCENTAJE || parsedDetalle.isEmpty()) {
            return state.porcentajesInput
        }
        return state.integrantes.associate { member ->
            val pct = parsedDetalle.entries
                .firstOrNull { it.key.equals(member.email, ignoreCase = true) }
                ?.value
            member.email to pct?.let(::formatDecimalUs).orEmpty()
        }
    }

    private fun resolvePrefillPercentages(
        prefill: BillSplitExpensePrefill,
        state: NuevoGastoUiState
    ): Map<String, String> {
        if (prefill.modoReparto != ModoReparto.PORCENTAJE ||
            prefill.porcentajesPorEmail.isEmpty()
        ) {
            return state.porcentajesInput
        }
        return if (state.integrantes.isNotEmpty()) {
            state.integrantes.associate { member ->
                val pct = prefill.porcentajesPorEmail.entries
                    .firstOrNull { it.key.equals(member.email, ignoreCase = true) }
                    ?.value ?: 0.0
                member.email to formatDecimalUs(pct)
            }
        } else {
            prefill.porcentajesPorEmail.mapValues { (_, v) -> formatDecimalUs(v) }
        }
    }
}
