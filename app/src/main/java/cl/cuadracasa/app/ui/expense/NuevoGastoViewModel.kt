package cl.cuadracasa.app.ui.expense

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.CategoryHistoryMatcher
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class NuevoGastoViewModel @Inject constructor(
    private val householdCoordinator: ExpenseHouseholdCoordinator,
    private val saveCoordinator: SaveMovimientoCoordinator,
    private val intakeCoordinator: ExpenseIntakeCoordinator,
    private val bankSuggestionsCoordinator: BankSuggestionsCoordinator,
    private val recurringCoordinator: RecurringExpenseCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(NuevoGastoUiState())
    val uiState: StateFlow<NuevoGastoUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val _saveCompletedEvents = Channel<Unit>(capacity = Channel.BUFFERED)
    val saveCompletedEvents: Flow<Unit> = _saveCompletedEvents.receiveAsFlow()

    private val _recurringUndoEvents =
        Channel<RecurringUndoAction>(capacity = Channel.BUFFERED)
    val recurringUndoEvents: Flow<RecurringUndoAction> = _recurringUndoEvents.receiveAsFlow()

    private val _bankSuggestionsUndoEvents =
        Channel<BankSuggestionsBatchUndo>(capacity = Channel.BUFFERED)
    val bankSuggestionsUndoEvents: Flow<BankSuggestionsBatchUndo> =
        _bankSuggestionsUndoEvents.receiveAsFlow()

    val autoPasteRequest: StateFlow<Boolean> = intakeCoordinator.autoPasteRequest
    val openReceiptScannerRequest: StateFlow<Boolean> = intakeCoordinator.openReceiptScannerRequest

    private var userPickedDate: Boolean = false
    private var userSelectedCategoryManually: Boolean = false
    private var categoryHistory: Map<String, String> = emptyMap()

    init {
        householdCoordinator.observeHouseholdFlows(
            scope = viewModelScope,
            updateState = _uiState::update,
            onCategoryHistoryChanged = { categoryHistory = it },
            onHouseholdSwitched = saveCoordinator::clearRecentFingerprints
        )
        observeIntakeEvents()
        observeLocalAssistants()
    }

    fun consumeAutoPasteRequest(): Boolean = intakeCoordinator.consumeAutoPasteRequest()

    fun consumeOpenReceiptScannerRequest(): Boolean =
        intakeCoordinator.consumeOpenReceiptScannerRequest()

    fun importPurchaseText(rawText: String) {
        applyIntakeResult(
            intakeCoordinator.parsePurchaseText(rawText, _uiState.value, categoryHistory)
        )
    }

    fun scanReceiptImage(uri: Uri) {
        if (_uiState.value.isScanningReceipt) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isScanningReceipt = true, receiptScanBadge = null, validationError = null)
            }
            val parsed = try {
                intakeCoordinator.analyzeReceiptImage(uri, _uiState.value.expenseCategories)
            } finally {
                _uiState.update { it.copy(isScanningReceipt = false) }
            }
            if (parsed == null) {
                emitSnackbar(
                    "No se reconoció un total claro en la boleta. " +
                        "Prueba con mejor luz o ingrésalo manualmente."
                )
                return@launch
            }
            var appliedResult: IntakeApplyResult.Applied? = null
            _uiState.update { latestState ->
                val applied = intakeCoordinator.applyParsedReceipt(
                    parsed = parsed,
                    state = latestState,
                    categoryHistory = categoryHistory
                )
                appliedResult = applied
                applied.updatedState
            }
            appliedResult?.let { applied ->
                if (applied.userPickedDate) userPickedDate = true
                userSelectedCategoryManually = applied.userSelectedCategoryManually
                onMonedaSelected(applied.targetMoneda)
                emitSnackbar(applied.snackbarMessage)
            }
        }
    }

    fun dismissReceiptScanBadge() {
        _uiState.update { it.copy(receiptScanBadge = null) }
    }

    fun saveCurrentAsTemplate() {
        val state = _uiState.value
        val desc = state.descripcion.trim()
        val monto = state.montoOriginalParsed
        if (desc.isBlank() || monto <= 0.0) {
            emitSnackbar("Ingresa una descripción y un monto mayor a 0 para guardar la plantilla.")
            return
        }
        val plantilla = GastoPlantilla(
            id = UUID.randomUUID().toString(),
            descripcion = desc,
            categoria = state.categoria,
            moneda = state.moneda.code,
            montoOriginal = monto,
            modoReparto = state.modoReparto.sheetValue
        )
        viewModelScope.launch {
            householdCoordinator.saveExpenseTemplate(plantilla)
            emitSnackbar("Plantilla \"$desc\" guardada.")
        }
    }

    fun applyTemplate(plantilla: GastoPlantilla) {
        userSelectedCategoryManually = true
        val (updated, targetMoneda) = applyTemplateToUiState(
            state = _uiState.value,
            plantilla = plantilla
        )
        _uiState.value = updated
        onMonedaSelected(targetMoneda)
    }

    fun deleteTemplate(templateId: String) {
        viewModelScope.launch {
            householdCoordinator.deleteExpenseTemplate(templateId)
            emitSnackbar("Plantilla eliminada.")
        }
    }

    fun applyBankSuggestion(suggestion: BankSuggestionEntity) {
        userPickedDate = true
        userSelectedCategoryManually = false
        val (updatedState, targetMoneda) = bankSuggestionsCoordinator.buildAppliedState(
            state = _uiState.value,
            suggestion = suggestion,
            categoryHistory = categoryHistory
        )
        _uiState.value = updatedState
        onMonedaSelected(targetMoneda)
    }

    fun dismissBankSuggestion(suggestionId: Long) {
        viewModelScope.launch {
            bankSuggestionsCoordinator.dismiss(suggestionId)
            _uiState.update { state ->
                if (state.appliedSuggestionId == suggestionId) {
                    state.copy(appliedSuggestionId = null)
                } else {
                    state
                }
            }
        }
    }

    fun restoreBankSuggestion(suggestion: BankSuggestionEntity) {
        viewModelScope.launch { bankSuggestionsCoordinator.restore(suggestion) }
    }

    fun registerAllBankSuggestions() {
        val state = _uiState.value
        if (state.isSaving || state.bankSuggestions.size < 2) return
        _uiState.update { it.copy(isSaving = true, validationError = null) }
        viewModelScope.launch {
            when (val result = bankSuggestionsCoordinator.registerAll(state, categoryHistory)) {
                BankSuggestionsRegisterResult.Ignored,
                BankSuggestionsRegisterResult.Empty ->
                    _uiState.update { it.copy(isSaving = false) }

                is BankSuggestionsRegisterResult.MissingEmail -> _uiState.update {
                    it.copy(
                        isSaving = false,
                        validationError = result.message,
                        showManualEmailDialog = true
                    )
                }

                is BankSuggestionsRegisterResult.ValidationError -> _uiState.update {
                    it.copy(isSaving = false, validationError = result.message)
                }

                is BankSuggestionsRegisterResult.Registered -> {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            appliedSuggestionId = null,
                            validationError = null
                        )
                    }
                    _saveCompletedEvents.trySend(Unit)
                    _bankSuggestionsUndoEvents.trySend(result.undo)
                }
            }
        }
    }

    fun undoRegisterAllBankSuggestions(action: BankSuggestionsBatchUndo) {
        viewModelScope.launch { emitSnackbar(bankSuggestionsCoordinator.undoRegisterAll(action)) }
    }

    fun loadMembers(force: Boolean = true) {
        if (!userPickedDate) {
            val today = DateTimeUtils.todayIsoSantiago()
            if (_uiState.value.fechaIso != today) {
                _uiState.update { it.copy(fechaIso = today) }
            }
        }
        householdCoordinator.launchLoadMembers(
            scope = viewModelScope,
            force = force,
            updateState = _uiState::update
        )
    }

    fun onTipoMovimientoSelected(tipo: TipoMovimiento) {
        userSelectedCategoryManually = false
        _uiState.update { state -> applyTipoMovimientoToState(state, tipo) }
    }

    fun onDateSelected(fechaIso: String) {
        userPickedDate = true
        _uiState.update { it.copy(fechaIso = fechaIso, validationError = null) }
    }

    fun onPayerSelected(email: String) {
        _uiState.update { state -> applyPayerSelectionToState(state, email) }
    }

    fun onTransferRecipientToggled(email: String) {
        _uiState.update { state -> toggleTransferRecipientInState(state, email) }
    }

    fun onTransferRecipientAmountChanged(email: String, value: String) {
        _uiState.update { state ->
            val sanitized = NuevoGastoFormHelpers.sanitizeAmountInput(value, state.moneda)
            state.copy(
                transferRecipientAmounts = state.transferRecipientAmounts + (email to sanitized),
                validationError = null
            )
        }
    }

    fun onCategorySelected(category: String) {
        userSelectedCategoryManually = true
        _uiState.update { it.copy(categoria = category, validationError = null) }
    }

    fun addCategory(name: String) {
        val state = _uiState.value
        if (state.isSavingCategory) return
        householdCoordinator.launchAddCategory(
            scope = viewModelScope,
            state = state,
            name = name,
            updateState = _uiState::update,
            emitSnackbar = ::emitSnackbar
        )
    }

    fun addMember(email: String, nombre: String) {
        val state = _uiState.value
        if (state.isSavingMember) return
        householdCoordinator.launchAddMember(
            scope = viewModelScope,
            state = state,
            newMember = Integrante(email = email, nombre = nombre),
            updateState = _uiState::update,
            emitSnackbar = ::emitSnackbar
        )
    }

    fun onDescriptionChanged(value: String) {
        _uiState.update { state ->
            val autoCategory = if (!userSelectedCategoryManually &&
                state.tipoMovimiento != TipoMovimiento.TRANSFERENCIA
            ) {
                CategoryHistoryMatcher.suggestCategory(
                    description = value,
                    history = categoryHistory,
                    availableCategories = state.availableCategories
                )
            } else {
                null
            }
            state.copy(
                descripcion = value,
                categoria = autoCategory ?: state.categoria,
                validationError = null
            )
        }
    }

    fun onAmountChanged(value: String) {
        _uiState.update { state ->
            val sanitized = NuevoGastoFormHelpers.sanitizeAmountInput(value, state.moneda)
            state.copy(montoInput = sanitized, validationError = null)
        }
    }

    fun appendPlusToAmount() {
        _uiState.update { state ->
            if (state.moneda != Moneda.CLP) return@update state
            state.copy(
                montoInput = AmountExpressionEvaluator.appendPlus(state.montoInput),
                validationError = null
            )
        }
    }

    fun onMonedaSelected(moneda: Moneda) {
        householdCoordinator.selectMoneda(
            scope = viewModelScope,
            moneda = moneda,
            updateState = _uiState::update
        )
    }

    fun onTipoCambioChanged(value: String) {
        _uiState.update { it.copy(tipoCambioInput = value, validationError = null) }
    }

    fun onModoRepartoSelected(modo: ModoReparto) {
        _uiState.update { state ->
            val pctMap = if (modo == ModoReparto.PORCENTAJE &&
                state.porcentajesInput.isEmpty() &&
                state.integrantes.isNotEmpty()
            ) {
                equalPorcentajesInput(state.integrantes, state.pagadoPorEmail)
            } else {
                state.porcentajesInput
            }
            state.copy(modoReparto = modo, porcentajesInput = pctMap, validationError = null)
        }
        viewModelScope.launch { householdCoordinator.saveLastModoReparto(modo) }
    }

    fun onPorcentajeChanged(email: String, value: String) {
        _uiState.update { state ->
            state.copy(
                porcentajesInput = state.porcentajesInput + (email to value),
                validationError = null
            )
        }
    }

    fun openManualEmailDialog() {
        _uiState.update { it.copy(showManualEmailDialog = true) }
    }

    fun dismissManualEmailDialog() {
        _uiState.update { it.copy(showManualEmailDialog = false) }
    }

    fun saveManualEmailAndName(email: String, name: String) {
        if (!ValidationUtils.isValidEmail(email)) return
        viewModelScope.launch {
            val cleanName = name.trim().ifBlank { ValidationUtils.localPartOfEmail(email) }
            householdCoordinator.saveUserProfile(email = email.trim(), name = cleanName)
            _uiState.update { it.copy(showManualEmailDialog = false, validationError = null) }
        }
    }

    fun dismissDuplicateWarning() {
        _uiState.update { it.copy(pendingDuplicateWarning = null) }
    }

    fun confirmDuplicateSave() {
        _uiState.update { it.copy(pendingDuplicateWarning = null) }
        guardarGastoInternal(bypassDuplicateCheck = true)
    }

    /**
     * Guarda el gasto, ingreso o transferencia localmente en Room y encola SyncMovimientosWorker.
     * Nunca llama directamente a Google Sheets ni recalcula Liquidación desde la UI.
     */
    fun guardarGasto() {
        guardarGastoInternal(bypassDuplicateCheck = false)
    }

    fun saveRecurringExpense(input: RecurringExpenseInput) {
        val fallbackCategory = _uiState.value.expenseCategories.firstOrNull() ?: "Hogar/Mantención"
        viewModelScope.launch { emitSnackbar(recurringCoordinator.save(input, fallbackCategory)) }
    }

    fun toggleRecurringExpenseActive(id: String, active: Boolean) {
        viewModelScope.launch { recurringCoordinator.toggleActive(id, active) }
    }

    fun deleteRecurringExpense(id: String) {
        viewModelScope.launch { emitSnackbar(recurringCoordinator.delete(id)) }
    }

    fun registerRecurringExpenseNow(item: EvaluatedRecurringExpense) {
        val state = _uiState.value
        viewModelScope.launch {
            when (val result = recurringCoordinator.registerNow(item, state)) {
                RecurringRegisterSingleResult.Ignored -> Unit

                is RecurringRegisterSingleResult.MissingEmail -> _uiState.update {
                    it.copy(validationError = result.message, showManualEmailDialog = true)
                }

                is RecurringRegisterSingleResult.RequiresUsdConfirmation -> {
                    prefillFromRecurringExpense(result.item)
                    emitSnackbar(result.message)
                }

                is RecurringRegisterSingleResult.ValidationError -> emitSnackbar(result.message)

                is RecurringRegisterSingleResult.Registered -> {
                    _saveCompletedEvents.trySend(Unit)
                    _recurringUndoEvents.trySend(result.undoAction)
                }
            }
        }
    }

    fun undoRegisterRecurringExpense(action: RecurringUndoAction.UndoRegister) {
        viewModelScope.launch { emitSnackbar(recurringCoordinator.undoRegister(action)) }
    }

    fun registerAllDueRecurringExpenses() {
        val state = _uiState.value
        viewModelScope.launch {
            when (val result = recurringCoordinator.registerAllDue(state)) {
                RecurringRegisterAllResult.Ignored -> Unit

                is RecurringRegisterAllResult.MissingEmail -> _uiState.update {
                    it.copy(validationError = result.message, showManualEmailDialog = true)
                }

                is RecurringRegisterAllResult.RequiresUsdConfirmation -> {
                    prefillFromRecurringExpense(result.firstItem)
                    emitSnackbar(result.message)
                }

                is RecurringRegisterAllResult.Registered -> {
                    _saveCompletedEvents.trySend(Unit)
                    emitSnackbar(result.message)
                }
            }
        }
    }

    fun prefillFromRecurringExpense(item: EvaluatedRecurringExpense) {
        userSelectedCategoryManually = true
        userPickedDate = true
        _uiState.update { state -> recurringCoordinator.buildPrefillState(state, item) }
        onMonedaSelected(Moneda.fromCode(item.entity.moneda))
    }

    fun skipRecurringExpenseForMonth(item: EvaluatedRecurringExpense) {
        viewModelScope.launch {
            _recurringUndoEvents.trySend(recurringCoordinator.skipForMonth(item))
        }
    }

    fun undoSkipRecurringExpense(action: RecurringUndoAction.UndoSkip) {
        viewModelScope.launch { recurringCoordinator.undoSkip(action) }
    }

    private fun guardarGastoInternal(bypassDuplicateCheck: Boolean) {
        val state = _uiState.value
        if (state.isSaving) return
        _uiState.update {
            it.copy(isSaving = true, validationError = null, pendingDuplicateWarning = null)
        }
        viewModelScope.launch {
            val result = if (state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
                saveCoordinator.saveTransfer(state)
            } else {
                saveCoordinator.saveExpenseOrIncome(state, bypassDuplicateCheck)
            }
            handleSaveResult(result)
        }
    }

    private fun handleSaveResult(result: SaveMovimientoResult) {
        when (result) {
            is SaveMovimientoResult.MissingEmail -> _uiState.update {
                it.copy(
                    isSaving = false,
                    validationError = result.message,
                    showManualEmailDialog = true
                )
            }

            is SaveMovimientoResult.ValidationError -> _uiState.update {
                it.copy(isSaving = false, validationError = result.message)
            }

            is SaveMovimientoResult.DuplicateDetected -> _uiState.update {
                it.copy(isSaving = false, pendingDuplicateWarning = result.warning)
            }

            is SaveMovimientoResult.SavedExpenseOrIncome -> {
                userSelectedCategoryManually = false
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        descripcion = "",
                        montoInput = "",
                        appliedSuggestionId = null,
                        appliedRecurringExpenseId = null,
                        pendingDuplicateWarning = null,
                        receiptScanBadge = null,
                        validationError = null
                    )
                }
                _saveCompletedEvents.trySend(Unit)
                emitSnackbar(result.message)
            }

            is SaveMovimientoResult.SavedTransfer -> {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        descripcion = "",
                        montoInput = "",
                        transferRecipientAmounts = emptyMap(),
                        validationError = null
                    )
                }
                _saveCompletedEvents.trySend(Unit)
                emitSnackbar(result.message)
            }
        }
    }

    private fun applyIntakeResult(result: IntakeApplyResult) {
        when (result) {
            is IntakeApplyResult.Error -> emitSnackbar(result.message)

            is IntakeApplyResult.Applied -> {
                if (result.userPickedDate) userPickedDate = true
                userSelectedCategoryManually = result.userSelectedCategoryManually
                _uiState.value = result.updatedState
                onMonedaSelected(result.targetMoneda)
                emitSnackbar(result.snackbarMessage)
            }
        }
    }

    private fun observeIntakeEvents() {
        viewModelScope.launch {
            intakeCoordinator.pendingSharedText.collect { pending ->
                if (!pending.isNullOrBlank()) {
                    intakeCoordinator.consumeSharedText()
                        ?.takeIf { it.isNotBlank() }
                        ?.let(::importPurchaseText)
                }
            }
        }
        viewModelScope.launch {
            intakeCoordinator.pendingSharedImage.collect { pendingUri ->
                if (pendingUri != null) {
                    intakeCoordinator.consumeSharedImage()?.let(::scanReceiptImage)
                }
            }
        }
        viewModelScope.launch {
            intakeCoordinator.duplicateMovimientoRequest.collect { pending ->
                if (pending != null) {
                    intakeCoordinator.consumeDuplicateMovimiento()?.let { mov ->
                        userPickedDate = false
                        applyIntakeResult(
                            intakeCoordinator.applyDuplicateMovimiento(mov, _uiState.value)
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            intakeCoordinator.billSplitPrefillRequest.collect { pending ->
                if (pending != null) {
                    intakeCoordinator.consumeBillSplitPrefill()?.let { prefill ->
                        applyIntakeResult(
                            intakeCoordinator.applyBillSplitPrefill(
                                prefill = prefill,
                                state = _uiState.value,
                                categoryHistory = categoryHistory
                            )
                        )
                    }
                }
            }
        }
    }

    private fun observeLocalAssistants() {
        viewModelScope.launch {
            recurringCoordinator.observeSummary().collect { summary ->
                _uiState.update { it.copy(recurringSummary = summary) }
            }
        }
        viewModelScope.launch {
            bankSuggestionsCoordinator.observeAll().collect { suggestions ->
                _uiState.update { state ->
                    val keptAppliedId = state.appliedSuggestionId?.takeIf { id ->
                        suggestions.any { it.id == id }
                    }
                    state.copy(bankSuggestions = suggestions, appliedSuggestionId = keptAppliedId)
                }
            }
        }
    }

    private fun emitSnackbar(message: String) {
        _snackbarMessages.trySend(message)
    }

    companion object {
        internal fun resolveUsdTipoCambioInput(fetchedRate: Double?, currentInput: String): String =
            NuevoGastoFormHelpers.resolveUsdTipoCambioInput(fetchedRate, currentInput)
    }
}
