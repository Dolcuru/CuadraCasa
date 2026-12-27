package cl.cuadracasa.app.ui.expense

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.RecurringExpenseRepository
import cl.cuadracasa.app.data.local.RegisterAllDueOutcome
import cl.cuadracasa.app.data.local.RegisterRecurringOutcome
import cl.cuadracasa.app.data.local.SaveRecurringOutcome
import cl.cuadracasa.app.data.local.SharedPurchaseImageRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.BankNotificationParser
import cl.cuadracasa.app.domain.logic.CategoryHistoryMatcher
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.logic.statements.StatementCategorizer
import cl.cuadracasa.app.domain.model.BillSplitExpensePrefill
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface RecurringUndoAction {
    val message: String

    data class UndoRegister(
        override val message: String,
        val entityId: String,
        val previousAppliedMesAnio: String?,
        val pendingUuid: String
    ) : RecurringUndoAction

    data class UndoSkip(
        override val message: String,
        val entityId: String,
        val previousSkippedMesAnio: String?
    ) : RecurringUndoAction
}

data class BankSuggestionsBatchUndo(
    val message: String,
    val insertedUuids: List<String>,
    val suggestions: List<BankSuggestionEntity>
)

@HiltViewModel
class NuevoGastoViewModel @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val mindicadorClient: MindicadorClient,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val bankSuggestionDao: BankSuggestionDao,
    private val recurringExpenseRepository: RecurringExpenseRepository,
    private val sharedPurchaseTextRepository: SharedPurchaseTextRepository,
    private val sharedPurchaseImageRepository: SharedPurchaseImageRepository,
    private val receiptImageAnalyzer: ReceiptImageAnalyzer,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val syncScheduler: SyncScheduler,
    private val reauthCoordinator: ReauthCoordinator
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

    val autoPasteRequest: StateFlow<Boolean> = crossTabNavigationRepository.autoPasteRequest

    private val registeringRecurringIds = mutableSetOf<String>()
    private var isRegisteringAllRecurring = false

    fun consumeAutoPasteRequest(): Boolean =
        crossTabNavigationRepository.consumeAutoPasteFromClipboard()

    val openReceiptScannerRequest: StateFlow<Boolean> =
        crossTabNavigationRepository.openReceiptScannerRequest

    fun consumeOpenReceiptScannerRequest(): Boolean =
        crossTabNavigationRepository.consumeOpenReceiptScanner()

    private val refreshGate = RefreshGate()
    private var userPickedDate: Boolean = false
    private var userSelectedCategoryManually: Boolean = false
    private var categoryHistory: Map<String, String> = emptyMap()
    private val recentSavedFingerprints = LinkedHashSet<String>()

    init {
        viewModelScope.launch {
            val cachedMembers = preferencesRepository.getCachedMembers()
            if (cachedMembers.isNotEmpty()) {
                _uiState.update { state ->
                    if (state.integrantes.isNotEmpty()) return@update state
                    val defaultPayer = when {
                        cachedMembers.any {
                            it.email.equals(state.pagadoPorEmail, ignoreCase = true)
                        } -> state.pagadoPorEmail

                        cachedMembers.any {
                            it.email.equals(state.userEmail, ignoreCase = true)
                        } -> cachedMembers.first {
                            it.email.equals(state.userEmail, ignoreCase = true)
                        }.email

                        else -> cachedMembers.first().email
                    }
                    val defaultPercentages = if (state.porcentajesInput.isEmpty()) {
                        equalPorcentajesInput(cachedMembers, defaultPayer)
                    } else {
                        state.porcentajesInput
                    }
                    state.copy(
                        integrantes = cachedMembers,
                        pagadoPorEmail = defaultPayer,
                        porcentajesInput = defaultPercentages
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                preferencesRepository.userEmailFlow,
                preferencesRepository.userNameFlow
            ) { email, name -> email.orEmpty() to name.orEmpty() }
                .collect { (email, name) ->
                    _uiState.update { state ->
                        val updatedPayer = state.pagadoPorEmail.ifBlank { email }
                        state.copy(
                            userEmail = email,
                            userName = name,
                            pagadoPorEmail = updatedPayer
                        )
                    }
                }
        }
        viewModelScope.launch {
            val savedModo = preferencesRepository.getLastModoReparto()
            _uiState.update { state ->
                if (state.modoReparto == savedModo) state else state.copy(modoReparto = savedModo)
            }
        }
        viewModelScope.launch {
            preferencesRepository.expenseTemplatesFlow.collect { templates ->
                _uiState.update { it.copy(expenseTemplates = templates) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.categoryHistoryFlow.collect { history ->
                categoryHistory = history
            }
        }
        viewModelScope.launch {
            sharedPurchaseTextRepository.pendingText.collect { pending ->
                if (!pending.isNullOrBlank()) {
                    val text = sharedPurchaseTextRepository.consumeSharedText()
                    if (!text.isNullOrBlank()) {
                        importPurchaseText(text)
                    }
                }
            }
        }
        viewModelScope.launch {
            sharedPurchaseImageRepository.pendingImageUri.collect { pendingUri ->
                if (pendingUri != null) {
                    val uri = sharedPurchaseImageRepository.consumeSharedImage()
                    if (uri != null) {
                        scanReceiptImage(uri)
                    }
                }
            }
        }
        viewModelScope.launch {
            crossTabNavigationRepository.duplicateMovimientoRequest.collect { pending ->
                if (pending != null) {
                    val mov = crossTabNavigationRepository.consumeDuplicateMovimiento()
                    if (mov != null) {
                        applyDuplicateMovimiento(mov)
                    }
                }
            }
        }
        viewModelScope.launch {
            crossTabNavigationRepository.billSplitPrefillRequest.collect { pending ->
                if (pending != null) {
                    val prefill = crossTabNavigationRepository.consumeBillSplitPrefill()
                    if (prefill != null) {
                        applyBillSplitPrefill(prefill)
                    }
                }
            }
        }
        viewModelScope.launch {
            recurringExpenseRepository.observeSummaryForActiveHousehold().collect { summary ->
                _uiState.update { it.copy(recurringSummary = summary) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    refreshGate.invalidate()
                    recentSavedFingerprints.clear()
                    val cached = preferencesRepository.getCachedMembers()
                    _uiState.update { state ->
                        val defaultPayer = cached.firstOrNull {
                            it.email.equals(state.userEmail, ignoreCase = true)
                        }?.email
                            ?: state.userEmail.ifBlank { cached.firstOrNull()?.email.orEmpty() }
                        state.copy(
                            integrantes = cached,
                            pagadoPorEmail = defaultPayer,
                            transferRecipientEmails = emptySet(),
                            transferRecipientAmounts = emptyMap(),
                            porcentajesInput = emptyMap(),
                            expenseCategories = Constants.DEFAULT_CATEGORIES,
                            incomeCategories = Constants.INCOME_CATEGORIES,
                            membersError = null
                        )
                    }
                }
        }
        viewModelScope.launch {
            bankSuggestionDao.observeAll().collect { suggestions ->
                _uiState.update { state ->
                    val keptAppliedId = state.appliedSuggestionId?.takeIf { id ->
                        suggestions.any { it.id == id }
                    }
                    state.copy(
                        bankSuggestions = suggestions,
                        appliedSuggestionId = keptAppliedId
                    )
                }
            }
        }
    }

    fun importPurchaseText(rawText: String) {
        val clean = rawText.trim()
        if (clean.isBlank()) {
            emitSnackbar("El portapapeles está vacío.")
            return
        }
        val parsed = BankNotificationParser.parseFreeText(clean)
        if (parsed == null) {
            emitSnackbar("No se reconoció un monto de compra en el texto.")
            return
        }
        userPickedDate = true
        userSelectedCategoryManually = false
        val formattedAmountInput = if (parsed.moneda == Moneda.CLP) {
            parsed.montoOriginal.roundToLong().toString()
        } else {
            formatDecimalUs(parsed.montoOriginal)
        }
        _uiState.update { state ->
            val suggested = CategoryHistoryMatcher.suggestCategory(
                description = parsed.descripcion,
                history = categoryHistory,
                availableCategories = state.expenseCategories
            )
            val expenseCategory = suggested ?: if (state.tipoMovimiento == TipoMovimiento.GASTO &&
                state.expenseCategories.any { it.equals(state.categoria, ignoreCase = true) }
            ) {
                state.categoria
            } else {
                state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
            }
            state.copy(
                tipoMovimiento = TipoMovimiento.GASTO,
                categoria = expenseCategory,
                fechaIso = parsed.fechaIso,
                descripcion = parsed.descripcion,
                montoInput = formattedAmountInput,
                appliedSuggestionId = null,
                validationError = null
            )
        }
        onMonedaSelected(parsed.moneda)
        val displayAmount = if (parsed.moneda == Moneda.USD) {
            "US$${formatDecimalUs(parsed.montoOriginal)}"
        } else {
            ValidationUtils.formatClp(parsed.montoOriginal.roundToLong())
        }
        emitSnackbar("Compra cargada: ${parsed.descripcion} · $displayAmount")
    }

    fun scanReceiptImage(uri: Uri) {
        if (_uiState.value.isScanningReceipt) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningReceipt = true,
                    receiptScanBadge = null,
                    validationError = null
                )
            }
            val categories = _uiState.value.expenseCategories
            val parsed = receiptImageAnalyzer.analyze(
                imageUri = uri,
                availableCategories = categories
            )
            if (parsed == null) {
                _uiState.update { it.copy(isScanningReceipt = false) }
                _snackbarMessages.trySend(
                    "No se reconoció un total claro en la boleta. " +
                        "Prueba con mejor luz o ingrésalo manualmente."
                )
                return@launch
            }

            if (parsed.fechaIso != null) {
                userPickedDate = true
            }
            userSelectedCategoryManually = false

            val formattedAmountInput = if (parsed.moneda == Moneda.CLP) {
                parsed.montoOriginal.roundToLong().toString().take(MAX_CLP_DIGITS)
            } else {
                formatDecimalUs(parsed.montoOriginal)
            }

            _uiState.update { state ->
                val historyCategory = CategoryHistoryMatcher.suggestCategory(
                    description = parsed.descripcion,
                    history = categoryHistory,
                    availableCategories = state.expenseCategories
                )
                val resolvedCategory = historyCategory
                    ?: parsed.suggestedCategory?.takeIf { suggested ->
                        state.expenseCategories.any { it.equals(suggested, ignoreCase = true) }
                    }
                    ?: if (state.tipoMovimiento == TipoMovimiento.GASTO &&
                        state.expenseCategories.any {
                            it.equals(state.categoria, ignoreCase = true)
                        }
                    ) {
                        state.categoria
                    } else {
                        state.expenseCategories.firstOrNull()
                            ?: Constants.DEFAULT_CATEGORIES.first()
                    }
                state.copy(
                    tipoMovimiento = TipoMovimiento.GASTO,
                    categoria = resolvedCategory,
                    fechaIso = parsed.fechaIso ?: state.fechaIso,
                    descripcion = parsed.descripcion,
                    montoInput = formattedAmountInput,
                    appliedSuggestionId = null,
                    isScanningReceipt = false,
                    receiptScanBadge = "Boleta leída con ${parsed.engine.label} · " +
                        "Revisa antes de guardar",
                    validationError = null
                )
            }
            onMonedaSelected(parsed.moneda)
            val displayAmount = if (parsed.moneda == Moneda.USD) {
                "US$${formatDecimalUs(parsed.montoOriginal)}"
            } else {
                ValidationUtils.formatClp(parsed.montoOriginal.roundToLong())
            }
            _snackbarMessages.trySend(
                "Boleta detectada: ${parsed.descripcion} · $displayAmount"
            )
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
            preferencesRepository.saveExpenseTemplate(plantilla)
            _snackbarMessages.trySend("Plantilla \"$desc\" guardada.")
        }
    }

    fun applyTemplate(plantilla: GastoPlantilla) {
        userSelectedCategoryManually = true
        val targetMoneda = Moneda.fromCode(plantilla.moneda)
        val formattedAmount = if (targetMoneda == Moneda.CLP) {
            plantilla.montoOriginal.roundToLong().toString()
        } else {
            formatDecimalUs(plantilla.montoOriginal)
        }
        val parsedModo = ModoReparto.fromSheetValue(plantilla.modoReparto)
            .takeIf { it in ModoReparto.selectableModes } ?: _uiState.value.modoReparto

        _uiState.update { state ->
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
            state.copy(
                tipoMovimiento = TipoMovimiento.GASTO,
                categoria = matchedCategory,
                descripcion = plantilla.descripcion,
                montoInput = formattedAmount,
                modoReparto = parsedModo,
                porcentajesInput = pctMap,
                appliedSuggestionId = null,
                validationError = null
            )
        }
        onMonedaSelected(targetMoneda)
    }

    fun deleteTemplate(templateId: String) {
        viewModelScope.launch {
            preferencesRepository.deleteExpenseTemplate(templateId)
            _snackbarMessages.trySend("Plantilla eliminada.")
        }
    }

    private fun applyDuplicateMovimiento(mov: Movimiento) {
        userPickedDate = false
        userSelectedCategoryManually = true
        val today = DateTimeUtils.todayIsoSantiago()
        val formattedAmount = if (mov.moneda == Moneda.CLP) {
            mov.montoOriginal.roundToLong().toString().take(MAX_CLP_DIGITS)
        } else {
            formatDecimalUs(mov.montoOriginal)
        }
        val parsedDetalle = RepartoCalculator.fromJson(mov.detalleRepartoJson)
        val normalizedModo = when (mov.modoReparto) {
            ModoReparto.INGRESO -> ModoReparto.PERSONAL
            ModoReparto.CIEN_COMUN -> ModoReparto.IGUALES
            ModoReparto.TRANSFERENCIA -> ModoReparto.IGUALES
            else -> mov.modoReparto
        }

        _uiState.update { state ->
            val targetCategories = when (mov.tipoMovimiento) {
                TipoMovimiento.INGRESO -> state.incomeCategories
                TipoMovimiento.TRANSFERENCIA -> listOf(Constants.CATEGORY_TRANSFERENCIA)
                TipoMovimiento.GASTO -> state.expenseCategories
            }
            val matchedCategory = if (mov.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
                Constants.CATEGORY_TRANSFERENCIA
            } else {
                targetCategories.firstOrNull { it.equals(mov.categoria, ignoreCase = true) }
                    ?: mov.categoria.ifBlank { targetCategories.firstOrNull().orEmpty() }
            }
            val payer = state.integrantes.firstOrNull {
                it.email.equals(mov.pagadoPor, ignoreCase = true)
            }?.email ?: mov.pagadoPor.ifBlank { state.pagadoPorEmail }

            val recipients = if (mov.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
                val fromDetalle = parsedDetalle.keys
                    .filterNot { it.equals(payer, ignoreCase = true) }
                    .toSet()
                resolveTransferRecipients(
                    members = state.integrantes,
                    payerEmail = payer,
                    currentRecipients = fromDetalle,
                    autoSelectSingle = true
                )
            } else {
                state.transferRecipientEmails
            }

            val pctMap = if (normalizedModo == ModoReparto.PORCENTAJE &&
                parsedDetalle.isNotEmpty()
            ) {
                state.integrantes.associate { member ->
                    val pct = parsedDetalle.entries
                        .firstOrNull { it.key.equals(member.email, ignoreCase = true) }
                        ?.value
                    member.email to (pct?.let(::formatDecimalUs) ?: "")
                }
            } else {
                state.porcentajesInput
            }

            state.copy(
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
        }
        onMonedaSelected(mov.moneda)
        emitSnackbar("Movimiento copiado con fecha de hoy. Revisa y guarda.")
    }

    private fun applyBillSplitPrefill(prefill: BillSplitExpensePrefill) {
        userPickedDate = prefill.fechaIso.isNotBlank()
        userSelectedCategoryManually = false
        val formattedAmount = prefill.montoClp.coerceAtLeast(0L).toString().take(MAX_CLP_DIGITS)
        val safeDate = prefill.fechaIso.ifBlank { DateTimeUtils.todayIsoSantiago() }

        _uiState.update { state ->
            val suggested = CategoryHistoryMatcher.suggestCategory(
                description = prefill.descripcion,
                history = categoryHistory,
                availableCategories = state.expenseCategories
            )
            val resolvedCategory = suggested
                ?: if (state.tipoMovimiento == TipoMovimiento.GASTO &&
                    state.expenseCategories.any { it.equals(state.categoria, ignoreCase = true) }
                ) {
                    state.categoria
                } else {
                    state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
                }
            val payer = state.integrantes.firstOrNull {
                it.email.equals(prefill.pagadoPorEmail, ignoreCase = true)
            }?.email ?: prefill.pagadoPorEmail.ifBlank { state.pagadoPorEmail }

            val pctMap = if (prefill.modoReparto == ModoReparto.PORCENTAJE &&
                prefill.porcentajesPorEmail.isNotEmpty()
            ) {
                if (state.integrantes.isNotEmpty()) {
                    state.integrantes.associate { member ->
                        val pct = prefill.porcentajesPorEmail.entries
                            .firstOrNull { it.key.equals(member.email, ignoreCase = true) }
                            ?.value ?: 0.0
                        member.email to formatDecimalUs(pct)
                    }
                } else {
                    prefill.porcentajesPorEmail.mapValues { (_, v) -> formatDecimalUs(v) }
                }
            } else {
                state.porcentajesInput
            }

            state.copy(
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
        }
        onMonedaSelected(Moneda.CLP)
        emitSnackbar(
            "Cuenta cargada: ${prefill.descripcion} · ${ValidationUtils.formatClp(
                prefill.montoClp
            )}"
        )
    }

    fun applyBankSuggestion(suggestion: BankSuggestionEntity) {
        userPickedDate = true
        userSelectedCategoryManually = false
        val targetMoneda = Moneda.fromCode(suggestion.moneda)
        val formattedAmount = if (targetMoneda == Moneda.CLP) {
            suggestion.montoOriginal.roundToLong().toString()
        } else {
            formatDecimalUs(suggestion.montoOriginal)
        }
        _uiState.update { state ->
            val suggested = CategoryHistoryMatcher.suggestCategory(
                description = suggestion.descripcion,
                history = categoryHistory,
                availableCategories = state.expenseCategories
            )
            val expenseCategory = suggested ?: if (state.tipoMovimiento == TipoMovimiento.GASTO &&
                state.expenseCategories.any { it.equals(state.categoria, ignoreCase = true) }
            ) {
                state.categoria
            } else {
                state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
            }
            state.copy(
                tipoMovimiento = TipoMovimiento.GASTO,
                categoria = expenseCategory,
                fechaIso = suggestion.fechaIso,
                descripcion = suggestion.descripcion,
                montoInput = formattedAmount,
                appliedSuggestionId = suggestion.id,
                validationError = null
            )
        }
        onMonedaSelected(targetMoneda)
    }

    fun dismissBankSuggestion(suggestionId: Long) {
        viewModelScope.launch {
            bankSuggestionDao.deleteById(suggestionId)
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
        viewModelScope.launch {
            bankSuggestionDao.insertIgnore(suggestion.copy(id = 0L))
        }
    }

    fun registerAllBankSuggestions() {
        val state = _uiState.value
        if (state.isSaving || state.bankSuggestions.size < 2) return
        if (state.userEmail.isBlank()) {
            _uiState.update {
                it.copy(
                    validationError = "Necesitas un correo configurado para registrar movimientos.",
                    showManualEmailDialog = true
                )
            }
            return
        }

        val pagadoPor = state.pagadoPorEmail.ifBlank { state.userEmail }.trim()
        val modoReparto = if (state.integrantes.isEmpty()) {
            ModoReparto.PERSONAL
        } else {
            state.modoReparto.takeIf { it in ModoReparto.selectableModes } ?: ModoReparto.IGUALES
        }

        val porcentajesManuales = if (modoReparto == ModoReparto.PORCENTAJE) {
            state.integrantes.associate { member ->
                val raw = state.porcentajesInput[member.email].orEmpty().replace(",", ".").trim()
                member.email to (raw.toDoubleOrNull() ?: 0.0)
            }
        } else {
            emptyMap()
        }

        val detalleReparto = try {
            RepartoCalculator.calcularDetalleReparto(
                modo = modoReparto,
                integrantes = state.integrantes,
                pagadoPorEmail = pagadoPor,
                porcentajesManuales = porcentajesManuales
            )
        } catch (e: IllegalArgumentException) {
            _uiState.update {
                it.copy(validationError = e.message ?: "Revisa el reparto antes de registrar.")
            }
            return
        }

        val suggestionsSnapshot = state.bankSuggestions
        val hasUsd = suggestionsSnapshot.any { Moneda.fromCode(it.moneda) == Moneda.USD }
        val detalleJson = RepartoCalculator.toJson(detalleReparto)

        _uiState.update { it.copy(isSaving = true, validationError = null) }
        viewModelScope.launch {
            try {
                val usdRate = if (hasUsd) {
                    val currentRate = state.tipoCambioInput
                        .replace(",", ".")
                        .trim()
                        .toDoubleOrNull()
                    if (currentRate != null && currentRate > 0.0) {
                        currentRate
                    } else {
                        mindicadorClient.getUsdToClpRate().rate
                    }
                } else {
                    1.0
                }
                if (hasUsd && (usdRate == null || usdRate <= 0.0)) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            validationError = "No se pudo obtener el tipo de cambio USD para " +
                                "registrar compras en dólares."
                        )
                    }
                    return@launch
                }

                val entities = buildBatchSuggestionEntities(
                    suggestions = suggestionsSnapshot,
                    pagadoPor = pagadoPor,
                    registradoPor = state.userEmail.trim(),
                    modoReparto = modoReparto,
                    detalleRepartoJson = detalleJson,
                    usdRate = usdRate ?: 1.0,
                    categoryHistory = categoryHistory,
                    expenseCategories = state.expenseCategories
                )
                if (entities.isEmpty()) {
                    _uiState.update { it.copy(isSaving = false) }
                    return@launch
                }

                pendingMovimientoDao.insertAll(entities)
                for (suggestion in suggestionsSnapshot) {
                    bankSuggestionDao.deleteById(suggestion.id)
                }
                syncScheduler.enqueueSync()

                _uiState.update { current ->
                    current.copy(
                        isSaving = false,
                        appliedSuggestionId = null,
                        validationError = null
                    )
                }
                _saveCompletedEvents.trySend(Unit)
                _bankSuggestionsUndoEvents.trySend(
                    BankSuggestionsBatchUndo(
                        message = "${entities.size} compras registradas. Sincronización encolada.",
                        insertedUuids = entities.map { it.idUuid },
                        suggestions = suggestionsSnapshot
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        validationError = e.message ?: "Error al registrar las notificaciones."
                    )
                }
            }
        }
    }

    fun undoRegisterAllBankSuggestions(action: BankSuggestionsBatchUndo) {
        viewModelScope.launch {
            pendingMovimientoDao.deleteByUuids(action.insertedUuids)
            for (suggestion in action.suggestions) {
                bankSuggestionDao.insertIgnore(suggestion.copy(id = 0L))
            }
            emitSnackbar("Registro masivo deshecho.")
        }
    }

    fun loadMembers(force: Boolean = true) {
        if (!userPickedDate) {
            val today = DateTimeUtils.todayIsoSantiago()
            if (_uiState.value.fechaIso != today) {
                _uiState.update { it.copy(fechaIso = today) }
            }
        }
        if (!force && refreshGate.isFresh(householdConfigRepository.configVersion)) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoadingMembers = false) } },
            onAuthExpired = {
                _uiState.update { it.copy(membersError = "Sesión expirada al cargar integrantes.") }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isLoadingMembers = true, membersError = null) }
            try {
                val (members, categories) = coroutineScope {
                    val membersDeferred = async {
                        householdConfigRepository.getConfiguracion(spreadsheetId)
                    }
                    val categoriesDeferred = async {
                        runCatchingNonFatal {
                            householdConfigRepository.getCategories(spreadsheetId)
                        }
                    }
                    membersDeferred.await() to categoriesDeferred.await()
                }
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                _uiState.update { state ->
                    val defaultPayer = when {
                        members.any { it.email.equals(state.pagadoPorEmail, ignoreCase = true) } ->
                            state.pagadoPorEmail

                        members.any { it.email.equals(state.userEmail, ignoreCase = true) } ->
                            members.first {
                                it.email.equals(state.userEmail, ignoreCase = true)
                            }.email

                        else -> members.firstOrNull()?.email.orEmpty()
                    }
                    val memberEmails = members.map { it.email }.toSet()
                    val defaultPercentages = if (
                        members.isNotEmpty() &&
                        (
                            state.porcentajesInput.isEmpty() ||
                                state.porcentajesInput.keys != memberEmails
                            )
                    ) {
                        equalPorcentajesInput(members, defaultPayer)
                    } else {
                        state.porcentajesInput
                    }
                    val nextExpenseCats = categories?.gastos ?: state.expenseCategories
                    val nextIncomeCats = categories?.ingresos ?: state.incomeCategories
                    val nextCategoria = if (state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
                        Constants.CATEGORY_TRANSFERENCIA
                    } else {
                        val activeCats = if (state.tipoMovimiento == TipoMovimiento.INGRESO) {
                            nextIncomeCats
                        } else {
                            nextExpenseCats
                        }
                        if (activeCats.any { it.equals(state.categoria, ignoreCase = true) }) {
                            activeCats.first { it.equals(state.categoria, ignoreCase = true) }
                        } else {
                            activeCats.firstOrNull().orEmpty()
                        }
                    }
                    val validRecipients = resolveTransferRecipients(
                        members = members,
                        payerEmail = defaultPayer,
                        currentRecipients = state.transferRecipientEmails,
                        autoSelectSingle = state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
                    )
                    state.copy(
                        integrantes = members,
                        expenseCategories = nextExpenseCats,
                        incomeCategories = nextIncomeCats,
                        categoria = nextCategoria,
                        isLoadingMembers = false,
                        membersError = null,
                        pagadoPorEmail = defaultPayer,
                        transferRecipientEmails = validRecipients,
                        porcentajesInput = defaultPercentages
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    val fallbackMembers = if (state.integrantes.isEmpty() &&
                        state.userEmail.isNotBlank()
                    ) {
                        listOf(Integrante(state.userEmail, state.userName))
                    } else {
                        state.integrantes
                    }
                    state.copy(
                        integrantes = fallbackMembers,
                        isLoadingMembers = false,
                        membersError = formatUserFacingError(
                            error = e,
                            fallback = "No se pudo actualizar la lista de integrantes desde Sheets."
                        )
                    )
                }
            }
        }
    }

    fun onTipoMovimientoSelected(tipo: TipoMovimiento) {
        userSelectedCategoryManually = false
        _uiState.update { state ->
            if (state.tipoMovimiento == tipo) return@update state
            val defaultCategory = when (tipo) {
                TipoMovimiento.INGRESO ->
                    state.incomeCategories.firstOrNull() ?: Constants.INCOME_CATEGORIES.first()

                TipoMovimiento.TRANSFERENCIA -> Constants.CATEGORY_TRANSFERENCIA

                TipoMovimiento.GASTO ->
                    state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
            }
            val nextRecipients = if (tipo == TipoMovimiento.TRANSFERENCIA) {
                resolveTransferRecipients(
                    members = state.integrantes,
                    payerEmail = state.pagadoPorEmail,
                    currentRecipients = state.transferRecipientEmails,
                    autoSelectSingle = true
                )
            } else {
                state.transferRecipientEmails
            }
            state.copy(
                tipoMovimiento = tipo,
                categoria = defaultCategory,
                transferRecipientEmails = nextRecipients,
                validationError = null
            )
        }
    }

    fun onDateSelected(fechaIso: String) {
        userPickedDate = true
        _uiState.update { it.copy(fechaIso = fechaIso, validationError = null) }
    }

    fun onPayerSelected(email: String) {
        _uiState.update { state ->
            val filteredRecipients = state.transferRecipientEmails
                .filterNot { it.equals(email, ignoreCase = true) }
                .toSet()
            val nextRecipients = resolveTransferRecipients(
                members = state.integrantes,
                payerEmail = email,
                currentRecipients = filteredRecipients,
                autoSelectSingle = state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
            )
            val filteredAmounts = state.transferRecipientAmounts
                .filterKeys { !it.equals(email, ignoreCase = true) }
            state.copy(
                pagadoPorEmail = email,
                transferRecipientEmails = nextRecipients,
                transferRecipientAmounts = filteredAmounts,
                validationError = null
            )
        }
    }

    fun onTransferRecipientToggled(email: String) {
        _uiState.update { state ->
            if (email.equals(state.pagadoPorEmail, ignoreCase = true)) return@update state
            val prevSelected = state.selectedTransferRecipients.map { it.email }
            val alreadySelected = state.transferRecipientEmails.any {
                it.equals(email, ignoreCase = true)
            }
            val nextSet = if (alreadySelected) {
                state.transferRecipientEmails.filterNot {
                    it.equals(email, ignoreCase = true)
                }.toSet()
            } else {
                state.transferRecipientEmails + email
            }
            var nextAmounts = state.transferRecipientAmounts
            var nextMontoInput = state.montoInput
            val nextSelected = state.availableTransferRecipients
                .filter { member -> nextSet.any { it.equals(member.email, ignoreCase = true) } }
                .map { it.email }

            if (prevSelected.size == 1 && nextSelected.size == 2 && state.montoInput.isNotBlank()) {
                val firstEmail = prevSelected.first()
                if (nextAmounts[firstEmail].isNullOrBlank()) {
                    nextAmounts = nextAmounts + (firstEmail to state.montoInput)
                }
            } else if (prevSelected.size == 2 && nextSelected.size == 1) {
                val remaining = nextSelected.first()
                val carried = nextAmounts[remaining]
                if (!carried.isNullOrBlank()) {
                    nextMontoInput = carried
                }
            }
            state.copy(
                transferRecipientEmails = nextSet,
                transferRecipientAmounts = nextAmounts,
                montoInput = nextMontoInput,
                validationError = null
            )
        }
    }

    fun onTransferRecipientAmountChanged(email: String, value: String) {
        _uiState.update { state ->
            val sanitized = sanitizeAmountInput(value, state.moneda)
            state.copy(
                transferRecipientAmounts = state.transferRecipientAmounts + (email to sanitized),
                validationError = null
            )
        }
    }

    private fun resolveTransferRecipients(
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

    fun onCategorySelected(category: String) {
        userSelectedCategoryManually = true
        _uiState.update { it.copy(categoria = category, validationError = null) }
    }

    fun addCategory(name: String) {
        val state = _uiState.value
        if (state.isSavingCategory) return
        val clean = name.trim()
        val currentList = state.availableCategories

        if (clean.isBlank()) {
            emitSnackbar("Ingresa un nombre de categoría válido.")
            return
        }
        if (currentList.size >= Constants.MAX_CATEGORIES_PER_TYPE) {
            emitSnackbar("Se alcanzó el límite de ${Constants.MAX_CATEGORIES_PER_TYPE} categorías.")
            return
        }
        if (currentList.any { it.equals(clean, ignoreCase = true) }) {
            emitSnackbar("Ya existe una categoría con ese nombre.")
            return
        }

        val isIngreso = state.tipoMovimiento == TipoMovimiento.INGRESO
        _uiState.update { it.copy(isSavingCategory = true, validationError = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingCategory = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para guardar la categoría.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSavingCategory = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSavingCategory = true, validationError = null) }
            try {
                val result = householdConfigRepository.addCategoryAndSync(
                    spreadsheetId = spreadsheetId,
                    name = clean,
                    isIngreso = isIngreso
                )
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                val reloaded = result.config
                _uiState.update { current ->
                    val targetList = if (isIngreso) reloaded.ingresos else reloaded.gastos
                    val selected =
                        targetList.firstOrNull { it.equals(clean, ignoreCase = true) } ?: clean
                    val shouldSelect =
                        (current.tipoMovimiento == TipoMovimiento.INGRESO) == isIngreso
                    current.copy(
                        expenseCategories = reloaded.gastos,
                        incomeCategories = reloaded.ingresos,
                        categoria = if (shouldSelect) selected else current.categoria,
                        isSavingCategory = false
                    )
                }
                _snackbarMessages.trySend(
                    result.presupuestoSyncWarning ?: "Categoría \"$clean\" agregada."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingCategory = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo guardar la categoría.")
                )
            }
        }
    }

    fun addMember(email: String, nombre: String) {
        if (_uiState.value.isSavingMember) return
        val cleanEmail = email.trim()
        val currentMembers = _uiState.value.integrantes

        if (!ValidationUtils.isValidEmail(cleanEmail)) {
            emitSnackbar("Ingresa un correo electrónico válido.")
            return
        }
        if (currentMembers.size >= Constants.MAX_HOUSEHOLD_MEMBERS) {
            emitSnackbar(
                "El hogar ya tiene el máximo de ${Constants.MAX_HOUSEHOLD_MEMBERS} integrantes."
            )
            return
        }
        if (currentMembers.any { it.email.equals(cleanEmail, ignoreCase = true) }) {
            emitSnackbar("Ese correo ya está registrado como integrante.")
            return
        }

        _uiState.update { it.copy(isSavingMember = true, validationError = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingMember = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para agregar la persona.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSavingMember = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSavingMember = true, validationError = null) }
            try {
                val result = householdConfigRepository.addMemberAndShare(
                    spreadsheetId = spreadsheetId,
                    email = cleanEmail,
                    nombre = nombre
                )
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                syncScheduler.enqueueSync()
                val reloaded = result.integrantes
                _uiState.update { state ->
                    val addedEmail = reloaded.firstOrNull {
                        it.email.equals(cleanEmail, ignoreCase = true)
                    }?.email ?: cleanEmail
                    val keepExistingPayer = state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA &&
                        state.pagadoPorEmail.isNotBlank()
                    val nextPayer = if (keepExistingPayer) state.pagadoPorEmail else addedEmail
                    val nextRecipients = if (keepExistingPayer) {
                        state.transferRecipientEmails + addedEmail
                    } else {
                        state.transferRecipientEmails
                    }
                    val equalPercentages = if (reloaded.isNotEmpty()) {
                        equalPorcentajesInput(reloaded, nextPayer)
                    } else {
                        state.porcentajesInput
                    }
                    state.copy(
                        integrantes = reloaded,
                        pagadoPorEmail = nextPayer,
                        transferRecipientEmails = nextRecipients,
                        porcentajesInput = equalPercentages,
                        isSavingMember = false,
                        membersError = null
                    )
                }
                val message = if (result.unsharedEmails.isNotEmpty()) {
                    "Persona agregada. Comparte el enlace de la planilla con " +
                        "${result.unsharedEmails.joinToString()}."
                } else {
                    "Persona agregada correctamente."
                }
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingMember = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo agregar la persona.")
                )
            }
        }
    }

    private fun emitSnackbar(message: String) {
        _snackbarMessages.trySend(message)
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
            val sanitized = sanitizeAmountInput(value, state.moneda)
            state.copy(montoInput = sanitized, validationError = null)
        }
    }

    fun appendPlusToAmount() {
        _uiState.update { state ->
            if (state.moneda != Moneda.CLP) return@update state
            val updated = AmountExpressionEvaluator.appendPlus(state.montoInput)
            state.copy(montoInput = updated, validationError = null)
        }
    }

    private fun sanitizeAmountInput(raw: String, moneda: Moneda): String {
        if (moneda != Moneda.CLP) return raw
        return AmountExpressionEvaluator.sanitizeClpExpression(raw)
    }

    fun onMonedaSelected(moneda: Moneda) {
        if (moneda == Moneda.CLP) {
            _uiState.update { state ->
                val cleanMonto = if (state.montoInput.isBlank()) {
                    ""
                } else if (AmountExpressionEvaluator.hasAddition(state.montoInput)) {
                    AmountExpressionEvaluator.sanitizeClpExpression(state.montoInput)
                } else {
                    val parsed = ValidationUtils.parseNumber(state.montoInput)
                    if (parsed != null && parsed > 0.0) {
                        parsed.roundToLong().toString().take(MAX_CLP_DIGITS)
                    } else {
                        state.montoInput.filter { it.isDigit() }.take(MAX_CLP_DIGITS)
                    }
                }
                val cleanTransferAmounts = state.transferRecipientAmounts.mapValues { (_, raw) ->
                    if (AmountExpressionEvaluator.hasAddition(raw)) {
                        AmountExpressionEvaluator.sanitizeClpExpression(raw)
                    } else {
                        val parsed = ValidationUtils.parseNumber(raw)
                        if (parsed != null && parsed > 0.0) {
                            parsed.roundToLong().toString().take(MAX_CLP_DIGITS)
                        } else {
                            raw.filter { it.isDigit() }.take(MAX_CLP_DIGITS)
                        }
                    }
                }
                state.copy(
                    moneda = Moneda.CLP,
                    montoInput = cleanMonto,
                    transferRecipientAmounts = cleanTransferAmounts,
                    tipoCambioInput = "1.0",
                    isLoadingUsdRate = false,
                    usdRateStatusText = null,
                    validationError = null
                )
            }
            return
        }

        _uiState.update { state ->
            val resolvedMonto = if (AmountExpressionEvaluator.hasAddition(state.montoInput)) {
                AmountExpressionEvaluator.evaluateClpExpression(state.montoInput)?.toString()
                    .orEmpty()
            } else {
                state.montoInput
            }
            val resolvedTransferAmounts = state.transferRecipientAmounts.mapValues { (_, raw) ->
                if (AmountExpressionEvaluator.hasAddition(raw)) {
                    AmountExpressionEvaluator.evaluateClpExpression(raw)?.toString().orEmpty()
                } else {
                    raw
                }
            }
            val cleanedTipoCambio = state.tipoCambioInput.takeIf {
                (ValidationUtils.parseNumber(it) ?: 0.0) > 1.0
            }.orEmpty()
            state.copy(
                moneda = Moneda.USD,
                montoInput = resolvedMonto,
                transferRecipientAmounts = resolvedTransferAmounts,
                tipoCambioInput = cleanedTipoCambio,
                isLoadingUsdRate = true,
                usdRateStatusText = "Consultando dólar en mindicador.cl…",
                validationError = null
            )
        }
        viewModelScope.launch {
            val result = mindicadorClient.getUsdToClpRate()
            _uiState.update { state ->
                if (state.moneda != Moneda.USD) return@update state
                val resolvedRate = resolveUsdTipoCambioInput(
                    fetchedRate = result.rate,
                    currentInput = state.tipoCambioInput
                )
                val statusMsg = when {
                    result.rate == null ->
                        "No se pudo obtener el tipo de cambio. Ingrésalo manualmente."

                    result.isStaleFallback ->
                        "Sin conexión: usando último tipo de cambio guardado (editable)."

                    result.fromCache ->
                        "Tipo de cambio desde caché (24h, editable)."

                    else ->
                        "Tipo de cambio actualizado desde mindicador.cl (editable)."
                }
                state.copy(
                    tipoCambioInput = resolvedRate,
                    isLoadingUsdRate = false,
                    usdRateStatusText = statusMsg
                )
            }
        }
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
        viewModelScope.launch {
            preferencesRepository.saveLastModoReparto(modo)
        }
    }

    fun onPorcentajeChanged(email: String, value: String) {
        _uiState.update { state ->
            val updated = state.porcentajesInput.toMutableMap()
            updated[email] = value
            state.copy(porcentajesInput = updated, validationError = null)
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
            preferencesRepository.saveUserProfile(email = email.trim(), name = cleanName)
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

    private fun guardarGastoInternal(bypassDuplicateCheck: Boolean) {
        val state = _uiState.value
        if (state.isSaving) return
        if (state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
            guardarTransferencia(state)
            return
        }
        val isIngreso = state.tipoMovimiento == TipoMovimiento.INGRESO

        if (state.userEmail.isBlank()) {
            _uiState.update {
                it.copy(
                    validationError = "Necesitas un correo configurado para registrar movimientos.",
                    showManualEmailDialog = true
                )
            }
            return
        }

        val montoOriginal = state.montoOriginalParsed
        if (montoOriginal <= 0.0) {
            _uiState.update { it.copy(validationError = "Ingresa un monto válido mayor a 0.") }
            return
        }

        val tipoCambio = state.tipoCambioEffective
        if (tipoCambio <= 0.0) {
            _uiState.update {
                it.copy(validationError = "Ingresa un tipo de cambio válido mayor a 0.")
            }
            return
        }

        val pagadoPor = state.pagadoPorEmail.trim()
        if (pagadoPor.isBlank()) {
            val msg = if (isIngreso) {
                "Selecciona quién recibió o aportó el ingreso."
            } else {
                "Selecciona quién pagó el gasto."
            }
            _uiState.update { it.copy(validationError = msg) }
            return
        }

        if (state.descripcion.isBlank()) {
            val msg = if (isIngreso) {
                "Ingresa una descripción del ingreso."
            } else {
                "Ingresa una descripción del gasto."
            }
            _uiState.update { it.copy(validationError = msg) }
            return
        }

        val integrantesParaReparto = state.integrantes.ifEmpty {
            listOf(Integrante(state.userEmail, state.userName))
        }
        val effectiveModoReparto = if (isIngreso) {
            ModoReparto.INGRESO
        } else {
            state.modoReparto
        }
        val modoRepartoToSave = effectiveModoReparto.sheetValue
        val detalleReparto = try {
            val manualPercentages = state.porcentajesInput.mapValues { (_, str) ->
                ValidationUtils.parseNumber(str) ?: 0.0
            }
            RepartoCalculator.calcularDetalleReparto(
                modo = effectiveModoReparto,
                integrantes = integrantesParaReparto,
                pagadoPorEmail = pagadoPor,
                porcentajesManuales = manualPercentages
            )
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(validationError = e.message) }
            return
        }

        val montoClpRaw = montoOriginal * tipoCambio
        if (!montoClpRaw.isFinite() || montoClpRaw > Long.MAX_VALUE.toDouble()) {
            _uiState.update {
                it.copy(validationError = "El monto equivalente en CLP es demasiado grande.")
            }
            return
        }
        val montoClp = montoClpRaw.roundToLong()
        if (montoClp <= 0L) {
            _uiState.update {
                it.copy(validationError = "El monto equivalente en CLP debe ser mayor a \$0.")
            }
            return
        }
        val mesAnio = DateTimeUtils.deriveMesAnio(state.fechaIso)
        val detalleJson = RepartoCalculator.toJson(detalleReparto)
        val cleanDescripcion = state.descripcion.trim()

        val entity = PendingMovimientoEntity(
            idUuid = UUID.randomUUID().toString(),
            fecha = state.fechaIso,
            mesAnio = mesAnio,
            pagadoPor = pagadoPor,
            categoria = state.categoria,
            descripcion = cleanDescripcion,
            moneda = state.moneda.code,
            montoOriginal = montoOriginal,
            tipoCambio = tipoCambio,
            montoClp = montoClp,
            modoReparto = modoRepartoToSave,
            detalleRepartoJson = detalleJson,
            registradoPor = state.userEmail.trim(),
            tipoMovimiento = state.tipoMovimiento.sheetValue
        )

        val appliedSuggestionId = state.appliedSuggestionId
        val appliedRecurringExpenseId = state.appliedRecurringExpenseId
        val fingerprint = buildMovementFingerprint(
            fecha = entity.fecha,
            montoClp = entity.montoClp,
            descripcion = entity.descripcion,
            tipoMovimiento = entity.tipoMovimiento
        )
        _uiState.update {
            it.copy(isSaving = true, validationError = null, pendingDuplicateWarning = null)
        }
        viewModelScope.launch {
            try {
                if (!bypassDuplicateCheck) {
                    val existsInSession = fingerprint in recentSavedFingerprints
                    val existsInPending = pendingMovimientoDao.countMatchingRecent(
                        fecha = entity.fecha,
                        montoClp = entity.montoClp,
                        descripcion = entity.descripcion,
                        tipoMovimiento = entity.tipoMovimiento
                    ) > 0
                    if (existsInSession || existsInPending) {
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                pendingDuplicateWarning = DuplicateMovementWarning(
                                    descripcion = entity.descripcion,
                                    montoClp = entity.montoClp,
                                    fechaIso = entity.fecha
                                )
                            )
                        }
                        return@launch
                    }
                }

                pendingMovimientoDao.insert(entity)
                recentSavedFingerprints.add(fingerprint)
                if (recentSavedFingerprints.size > MAX_RECENT_FINGERPRINTS) {
                    recentSavedFingerprints.iterator().let { iter ->
                        if (iter.hasNext()) {
                            iter.next()
                            iter.remove()
                        }
                    }
                }
                preferencesRepository.recordCategoryForDescription(
                    description = entity.descripcion,
                    category = entity.categoria
                )
                if (appliedSuggestionId != null) {
                    bankSuggestionDao.deleteById(appliedSuggestionId)
                }
                if (appliedRecurringExpenseId != null) {
                    recurringExpenseRepository.markApplied(
                        id = appliedRecurringExpenseId,
                        mesAnio = YearMonth.from(DateTimeUtils.todaySantiago()).toString()
                    )
                }
                syncScheduler.enqueueSync()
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
                val message = if (isIngreso) {
                    "Ingreso guardado. Sincronización encolada."
                } else {
                    "Gasto guardado. Sincronización encolada."
                }
                _saveCompletedEvents.trySend(Unit)
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        validationError = formatUserFacingError(
                            error = e,
                            fallback = "No se pudo guardar el movimiento localmente."
                        )
                    )
                }
            }
        }
    }

    private fun buildMovementFingerprint(
        fecha: String,
        montoClp: Long,
        descripcion: String,
        tipoMovimiento: String
    ): String =
        "${fecha.trim()}|$montoClp|${descripcion.trim().lowercase()}|${tipoMovimiento.uppercase()}"

    private fun guardarTransferencia(state: NuevoGastoUiState) {
        if (state.userEmail.isBlank()) {
            _uiState.update {
                it.copy(
                    validationError = "Necesitas un correo configurado para registrar movimientos.",
                    showManualEmailDialog = true
                )
            }
            return
        }

        val remitente = state.pagadoPorEmail.trim()
        if (remitente.isBlank()) {
            _uiState.update {
                it.copy(validationError = "Selecciona el remitente (quien paga).")
            }
            return
        }

        val recipients = state.selectedTransferRecipients
        if (recipients.isEmpty()) {
            _uiState.update {
                it.copy(validationError = "Selecciona al menos un receptor (quien recibe).")
            }
            return
        }

        val tipoCambio = state.tipoCambioEffective
        if (tipoCambio <= 0.0) {
            _uiState.update {
                it.copy(validationError = "Ingresa un tipo de cambio válido mayor a 0.")
            }
            return
        }

        val mesAnio = DateTimeUtils.deriveMesAnio(state.fechaIso)
        val entities = mutableListOf<PendingMovimientoEntity>()
        val isMulti = recipients.size >= 2

        for (recipient in recipients) {
            val rawInput = if (isMulti) {
                state.transferRecipientAmounts[recipient.email].orEmpty()
            } else {
                state.montoInput
            }
            val montoOriginal = if (state.moneda == Moneda.CLP) {
                AmountExpressionEvaluator.evaluateClpExpression(rawInput)?.toDouble() ?: 0.0
            } else {
                ValidationUtils.parseNumber(rawInput) ?: 0.0
            }
            if (montoOriginal <= 0.0) {
                val msg = if (isMulti) {
                    "Ingresa un monto válido mayor a 0 para ${recipient.displayName}."
                } else {
                    "Ingresa un monto válido mayor a 0."
                }
                _uiState.update { it.copy(validationError = msg) }
                return
            }
            val montoClpRaw = montoOriginal * tipoCambio
            if (!montoClpRaw.isFinite() || montoClpRaw > Long.MAX_VALUE.toDouble()) {
                _uiState.update {
                    it.copy(validationError = "El monto equivalente en CLP es demasiado grande.")
                }
                return
            }
            val montoClp = montoClpRaw.roundToLong()
            if (montoClp <= 0L) {
                _uiState.update {
                    it.copy(validationError = "El monto equivalente en CLP debe ser mayor a \$0.")
                }
                return
            }

            val descripcion = state.descripcion.trim()
                .ifBlank { "Transferencia a ${recipient.displayName}" }
            entities.add(
                PendingMovimientoEntity(
                    idUuid = UUID.randomUUID().toString(),
                    fecha = state.fechaIso,
                    mesAnio = mesAnio,
                    pagadoPor = remitente,
                    categoria = Constants.CATEGORY_TRANSFERENCIA,
                    descripcion = descripcion,
                    moneda = state.moneda.code,
                    montoOriginal = montoOriginal,
                    tipoCambio = tipoCambio,
                    montoClp = montoClp,
                    modoReparto = ModoReparto.TRANSFERENCIA.sheetValue,
                    detalleRepartoJson = RepartoCalculator.toJson(
                        linkedMapOf(recipient.email.trim() to 100.0)
                    ),
                    registradoPor = state.userEmail.trim(),
                    tipoMovimiento = TipoMovimiento.TRANSFERENCIA.sheetValue
                )
            )
        }

        _uiState.update { it.copy(isSaving = true, validationError = null) }
        viewModelScope.launch {
            try {
                pendingMovimientoDao.insertAll(entities)
                syncScheduler.enqueueSync()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        descripcion = "",
                        montoInput = "",
                        transferRecipientAmounts = emptyMap(),
                        validationError = null
                    )
                }
                val message = if (entities.size == 1) {
                    "Transferencia guardada. Sincronización encolada."
                } else {
                    "${entities.size} transferencias guardadas. Sincronización encolada."
                }
                _saveCompletedEvents.trySend(Unit)
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        validationError = formatUserFacingError(
                            error = e,
                            fallback = "No se pudo guardar el movimiento localmente."
                        )
                    )
                }
            }
        }
    }

    fun saveRecurringExpense(
        existingId: String?,
        descripcion: String,
        categoria: String,
        montoClp: Long,
        dayOfMonth: Int,
        modoReparto: ModoReparto,
        pagadoPor: String
    ) {
        val fallbackCategory = _uiState.value.expenseCategories.firstOrNull() ?: "Hogar/Mantención"
        viewModelScope.launch {
            when (
                val outcome = recurringExpenseRepository.save(
                    existingId = existingId,
                    descripcion = descripcion,
                    categoria = categoria,
                    fallbackCategory = fallbackCategory,
                    montoClp = montoClp,
                    dayOfMonth = dayOfMonth,
                    modoReparto = modoReparto,
                    pagadoPor = pagadoPor
                )
            ) {
                is SaveRecurringOutcome.ValidationError -> emitSnackbar(outcome.message)

                is SaveRecurringOutcome.Saved -> {
                    val verb = if (outcome.isUpdate) "actualizada" else "guardada"
                    emitSnackbar("Cuenta fija \"${outcome.descripcion}\" $verb.")
                }
            }
        }
    }

    fun toggleRecurringExpenseActive(id: String, active: Boolean) {
        viewModelScope.launch {
            recurringExpenseRepository.setActive(id, active)
        }
    }

    fun deleteRecurringExpense(id: String) {
        viewModelScope.launch {
            recurringExpenseRepository.delete(id)
            emitSnackbar("Cuenta fija eliminada.")
        }
    }

    fun registerRecurringExpenseNow(item: EvaluatedRecurringExpense) {
        val state = _uiState.value
        if (state.userEmail.isBlank()) {
            _uiState.update {
                it.copy(
                    validationError = "Necesitas un correo configurado para registrar " +
                        "cuentas fijas.",
                    showManualEmailDialog = true
                )
            }
            return
        }
        val entityId = item.entity.id
        if (isRegisteringAllRecurring || !registeringRecurringIds.add(entityId)) return
        viewModelScope.launch {
            try {
                when (
                    val outcome = recurringExpenseRepository.registerNow(
                        item = item,
                        integrantes = state.integrantes,
                        userEmail = state.userEmail
                    )
                ) {
                    RegisterRecurringOutcome.AlreadyApplied -> Unit

                    RegisterRecurringOutcome.RequiresUsdConfirmation -> {
                        prefillFromRecurringExpense(item)
                        emitSnackbar(
                            "Confirma el tipo de cambio antes de guardar esta cuenta fija en USD."
                        )
                    }

                    is RegisterRecurringOutcome.ValidationError -> emitSnackbar(outcome.message)

                    is RegisterRecurringOutcome.Registered -> {
                        _saveCompletedEvents.trySend(Unit)
                        _recurringUndoEvents.trySend(
                            RecurringUndoAction.UndoRegister(
                                message = "\"${outcome.descripcion}\" registrada. " +
                                    "Sincronización encolada.",
                                entityId = outcome.entityId,
                                previousAppliedMesAnio = outcome.previousAppliedMesAnio,
                                pendingUuid = outcome.pendingUuid
                            )
                        )
                    }
                }
            } finally {
                registeringRecurringIds.remove(entityId)
            }
        }
    }

    fun undoRegisterRecurringExpense(action: RecurringUndoAction.UndoRegister) {
        viewModelScope.launch {
            val undone = recurringExpenseRepository.undoRegister(
                entityId = action.entityId,
                previousAppliedMesAnio = action.previousAppliedMesAnio,
                pendingUuid = action.pendingUuid
            )
            if (undone) {
                emitSnackbar("Registro de cuenta fija deshecho.")
            } else {
                emitSnackbar(
                    "Esta cuenta fija ya se sincronizó con Google Sheets. " +
                        "Puedes eliminarla desde Datos."
                )
            }
        }
    }

    fun registerAllDueRecurringExpenses() {
        if (isRegisteringAllRecurring || registeringRecurringIds.isNotEmpty()) return
        val state = _uiState.value
        val dueItems = state.recurringSummary?.dueNow.orEmpty()
        if (dueItems.isEmpty()) return
        if (state.userEmail.isBlank()) {
            _uiState.update {
                it.copy(
                    validationError = "Necesitas un correo configurado para registrar " +
                        "cuentas fijas.",
                    showManualEmailDialog = true
                )
            }
            return
        }
        isRegisteringAllRecurring = true
        viewModelScope.launch {
            try {
                when (
                    val outcome = recurringExpenseRepository.registerAllDue(
                        dueItems = dueItems,
                        integrantes = state.integrantes,
                        userEmail = state.userEmail
                    )
                ) {
                    RegisterAllDueOutcome.NothingToRegister -> Unit

                    is RegisterAllDueOutcome.RequiresUsdConfirmation -> {
                        prefillFromRecurringExpense(outcome.firstItem)
                        emitSnackbar("Confirma el tipo de cambio antes de guardar cuentas en USD.")
                    }

                    is RegisterAllDueOutcome.Registered -> {
                        _saveCompletedEvents.trySend(Unit)
                        val label = if (outcome.count == 1) {
                            "Se registró 1 cuenta fija pendiente."
                        } else {
                            "Se registraron ${outcome.count} cuentas fijas pendientes."
                        }
                        emitSnackbar(label)
                    }
                }
            } finally {
                isRegisteringAllRecurring = false
            }
        }
    }

    fun prefillFromRecurringExpense(item: EvaluatedRecurringExpense) {
        userSelectedCategoryManually = true
        userPickedDate = true
        val entity = item.entity
        val moneda = Moneda.fromCode(entity.moneda)
        val rawModo = ModoReparto.fromSheetValue(entity.modoReparto)
        val safeModo = when (rawModo) {
            ModoReparto.IGUALES, ModoReparto.CIEN_COMUN, ModoReparto.PERSONAL -> rawModo
            else -> ModoReparto.IGUALES
        }
        val amountText = if (moneda == Moneda.CLP) {
            entity.montoOriginal.roundToLong().toString()
        } else {
            formatDecimalUs(entity.montoOriginal)
        }
        _uiState.update { state ->
            val resolvedCategory = state.expenseCategories
                .firstOrNull { it.equals(entity.categoria, ignoreCase = true) }
                ?: entity.categoria
            val resolvedPayer = entity.pagadoPor.trim()
                .takeIf { candidate ->
                    candidate.isNotBlank() &&
                        (
                            state.integrantes.isEmpty() ||
                                state.integrantes.any {
                                    it.email.equals(candidate, ignoreCase = true)
                                }
                            )
                }
                ?: state.pagadoPorEmail
            state.copy(
                tipoMovimiento = TipoMovimiento.GASTO,
                fechaIso = DateTimeUtils.formatLocalDate(item.dueDate),
                descripcion = entity.descripcion,
                categoria = resolvedCategory,
                moneda = moneda,
                montoInput = amountText,
                modoReparto = safeModo,
                pagadoPorEmail = resolvedPayer,
                appliedRecurringExpenseId = entity.id,
                validationError = null
            )
        }
    }

    fun skipRecurringExpenseForMonth(item: EvaluatedRecurringExpense) {
        viewModelScope.launch {
            val outcome = recurringExpenseRepository.skipForMonth(item)
            _recurringUndoEvents.trySend(
                RecurringUndoAction.UndoSkip(
                    message = "\"${outcome.descripcion}\" omitida este mes.",
                    entityId = outcome.entityId,
                    previousSkippedMesAnio = outcome.previousSkippedMesAnio
                )
            )
        }
    }

    fun undoSkipRecurringExpense(action: RecurringUndoAction.UndoSkip) {
        viewModelScope.launch {
            recurringExpenseRepository.undoSkip(
                entityId = action.entityId,
                previousSkippedMesAnio = action.previousSkippedMesAnio
            )
        }
    }

    companion object {
        private const val MAX_CLP_DIGITS = 12

        internal fun buildBatchSuggestionEntities(
            suggestions: List<BankSuggestionEntity>,
            pagadoPor: String,
            registradoPor: String,
            modoReparto: ModoReparto,
            detalleRepartoJson: String,
            usdRate: Double,
            categoryHistory: Map<String, String>,
            expenseCategories: List<String>
        ): List<PendingMovimientoEntity> {
            return suggestions.mapNotNull { suggestion ->
                val moneda = Moneda.fromCode(suggestion.moneda)
                val montoOriginal = suggestion.montoOriginal
                if (!montoOriginal.isFinite() || montoOriginal <= 0.0) return@mapNotNull null
                val tipoCambio = if (moneda == Moneda.USD) usdRate else 1.0
                val montoClp = if (moneda == Moneda.USD) {
                    (montoOriginal * tipoCambio).roundToLong()
                } else {
                    montoOriginal.roundToLong()
                }
                if (montoClp <= 0L) return@mapNotNull null
                val cleanDesc = suggestion.descripcion.trim().ifBlank { suggestion.bankName }
                val categoria = CategoryHistoryMatcher.suggestCategory(
                    description = cleanDesc,
                    history = categoryHistory,
                    availableCategories = expenseCategories
                ) ?: StatementCategorizer.categorize(
                    description = cleanDesc,
                    tipo = TipoMovimiento.GASTO,
                    availableExpenseCategories = expenseCategories
                )
                val fechaIso = suggestion.fechaIso.ifBlank { DateTimeUtils.todayIsoSantiago() }
                PendingMovimientoEntity(
                    idUuid = UUID.randomUUID().toString(),
                    fecha = fechaIso,
                    mesAnio = DateTimeUtils.deriveMesAnio(fechaIso),
                    pagadoPor = pagadoPor,
                    categoria = categoria,
                    descripcion = cleanDesc,
                    moneda = moneda.code,
                    montoOriginal = montoOriginal,
                    tipoCambio = tipoCambio,
                    montoClp = montoClp,
                    modoReparto = modoReparto.sheetValue,
                    detalleRepartoJson = detalleRepartoJson,
                    registradoPor = registradoPor,
                    tipoMovimiento = TipoMovimiento.GASTO.sheetValue
                )
            }
        }
        private const val MAX_RECENT_FINGERPRINTS = 20

        internal fun resolveUsdTipoCambioInput(fetchedRate: Double?, currentInput: String): String {
            if (fetchedRate != null && fetchedRate.isFinite() && fetchedRate > 0.0) {
                return formatDecimalUs(fetchedRate)
            }
            val parsedCurrent = ValidationUtils.parseNumber(currentInput)
            return if (parsedCurrent != null && parsedCurrent > 1.0) currentInput else ""
        }
    }
}
