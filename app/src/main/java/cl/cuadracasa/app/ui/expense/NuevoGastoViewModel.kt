package cl.cuadracasa.app.ui.expense

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.BankNotificationParser
import cl.cuadracasa.app.domain.logic.CategoryHistoryMatcher
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.runCatchingNonFatal
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val pendingDuplicateWarning: DuplicateMovementWarning? = null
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

    val montoOriginalParsed: Double by lazy {
        if (moneda == Moneda.CLP) {
            AmountExpressionEvaluator.evaluateClpExpression(montoInput)?.toDouble() ?: 0.0
        } else {
            ValidationUtils.parseNumber(montoInput) ?: 0.0
        }
    }

    val tipoCambioEffective: Double by lazy {
        if (moneda == Moneda.CLP) {
            1.0
        } else {
            ValidationUtils.parseNumber(tipoCambioInput) ?: 0.0
        }
    }

    val montoClpPreview: Long by lazy {
        if (isMultiRecipientTransfer) {
            var total = 0L
            for (member in selectedTransferRecipients) {
                val rawInput = transferRecipientAmounts[member.email].orEmpty()
                val parsed = if (moneda == Moneda.CLP) {
                    AmountExpressionEvaluator.evaluateClpExpression(rawInput)?.toDouble() ?: 0.0
                } else {
                    ValidationUtils.parseNumber(rawInput) ?: 0.0
                }
                if (parsed <= 0.0) continue
                val raw = parsed * tipoCambioEffective
                if (raw.isFinite() && raw <= Long.MAX_VALUE.toDouble()) {
                    val clp = raw.roundToLong().coerceAtLeast(0L)
                    total = if (Long.MAX_VALUE - total >= clp) total + clp else Long.MAX_VALUE
                }
            }
            total
        } else {
            val raw = montoOriginalParsed * tipoCambioEffective
            if (raw.isFinite() && raw <= Long.MAX_VALUE.toDouble()) {
                raw.roundToLong().coerceAtLeast(0L)
            } else {
                0L
            }
        }
    }

    val porcentajeSum: Double by lazy {
        integrantes.sumOf { member ->
            ValidationUtils.parseNumber(porcentajesInput[member.email].orEmpty()) ?: 0.0
        }
    }

    val hasNegativePorcentaje: Boolean by lazy {
        integrantes.any { member ->
            (ValidationUtils.parseNumber(porcentajesInput[member.email].orEmpty()) ?: 0.0) < 0.0
        }
    }

    val isPorcentajeSumValid: Boolean
        get() = !hasNegativePorcentaje && abs(porcentajeSum - 100.0) <= 0.01
}

@HiltViewModel
class NuevoGastoViewModel @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val mindicadorClient: MindicadorClient,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val bankSuggestionDao: BankSuggestionDao,
    private val sharedPurchaseTextRepository: SharedPurchaseTextRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val syncScheduler: SyncScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(NuevoGastoUiState())
    val uiState: StateFlow<NuevoGastoUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>()
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    val autoPasteRequest: StateFlow<Boolean> = crossTabNavigationRepository.autoPasteRequest

    fun consumeAutoPasteRequest(): Boolean =
        crossTabNavigationRepository.consumeAutoPasteFromClipboard()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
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
                        RepartoCalculator.calcularDetalleReparto(
                            modo = ModoReparto.IGUALES,
                            integrantes = cachedMembers,
                            pagadoPorEmail = defaultPayer
                        ).mapValues { (_, v) -> "%.2f".format(v).replace(",", ".") }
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
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    lastLoadedAtMillis = 0L
                    lastConfigVersion = -1L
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
            "%.2f".format(parsed.montoOriginal).replace(",", ".")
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
            "US$${"%.2f".format(parsed.montoOriginal)}"
        } else {
            ValidationUtils.formatClp(parsed.montoOriginal.roundToLong())
        }
        emitSnackbar("Compra cargada: ${parsed.descripcion} · $displayAmount")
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
            _snackbarMessages.emit("Plantilla \"$desc\" guardada.")
        }
    }

    fun applyTemplate(plantilla: GastoPlantilla) {
        userSelectedCategoryManually = true
        val targetMoneda = Moneda.fromCode(plantilla.moneda)
        val formattedAmount = if (targetMoneda == Moneda.CLP) {
            plantilla.montoOriginal.roundToLong().toString()
        } else {
            "%.2f".format(plantilla.montoOriginal).replace(",", ".")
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
                RepartoCalculator.calcularDetalleReparto(
                    modo = ModoReparto.IGUALES,
                    integrantes = state.integrantes,
                    pagadoPorEmail = state.pagadoPorEmail
                ).mapValues { (_, v) -> "%.2f".format(v).replace(",", ".") }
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
            _snackbarMessages.emit("Plantilla eliminada.")
        }
    }

    private fun applyDuplicateMovimiento(mov: Movimiento) {
        userPickedDate = false
        userSelectedCategoryManually = true
        val today = DateTimeUtils.todayIsoSantiago()
        val formattedAmount = if (mov.moneda == Moneda.CLP) {
            mov.montoOriginal.roundToLong().toString().take(MAX_CLP_DIGITS)
        } else {
            "%.2f".format(mov.montoOriginal).replace(",", ".")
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
                    member.email to (pct?.let { "%.2f".format(it).replace(",", ".") } ?: "")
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

    fun applyBankSuggestion(suggestion: BankSuggestionEntity) {
        userPickedDate = true
        userSelectedCategoryManually = false
        val targetMoneda = Moneda.fromCode(suggestion.moneda)
        val formattedAmount = if (targetMoneda == Moneda.CLP) {
            suggestion.montoOriginal.roundToLong().toString()
        } else {
            "%.2f".format(suggestion.montoOriginal).replace(",", ".")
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

    fun loadMembers(onRequireReauth: (onAuthorized: () -> Unit) -> Unit, force: Boolean = true) {
        if (!userPickedDate) {
            val today = DateTimeUtils.todayIsoSantiago()
            if (_uiState.value.fechaIso != today) {
                _uiState.update { it.copy(fechaIso = today) }
            }
        }
        val now = System.currentTimeMillis()
        if (!force &&
            lastLoadedAtMillis > 0L &&
            lastConfigVersion == householdConfigRepository.configVersion &&
            now - lastLoadedAtMillis < Constants.TAB_AUTO_REFRESH_TTL_MS
        ) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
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
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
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
                        val equal = RepartoCalculator.calcularDetalleReparto(
                            modo = ModoReparto.IGUALES,
                            integrantes = members,
                            pagadoPorEmail = defaultPayer
                        )
                        equal.mapValues { (_, v) -> "%.2f".format(v).replace(",", ".") }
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
                        membersError = "No se pudo actualizar la lista de integrantes desde " +
                            "Sheets (${e.message ?: "sin conexión"})."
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

    fun addCategory(name: String, onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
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
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingCategory = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para guardar la categoría.")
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
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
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
                _snackbarMessages.emit(
                    result.presupuestoSyncWarning ?: "Categoría \"$clean\" agregada."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingCategory = false) }
                _snackbarMessages.emit("No se pudo guardar la categoría: ${e.message}")
            }
        }
    }

    fun addMember(
        email: String,
        nombre: String,
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit
    ) {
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
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingMember = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para agregar la persona.")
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
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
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
                        RepartoCalculator.calcularDetalleReparto(
                            modo = ModoReparto.IGUALES,
                            integrantes = reloaded,
                            pagadoPorEmail = nextPayer
                        ).mapValues { (_, v) -> "%.2f".format(v).replace(",", ".") }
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
                _snackbarMessages.emit(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingMember = false) }
                _snackbarMessages.emit("No se pudo agregar la persona: ${e.message}")
            }
        }
    }

    private fun emitSnackbar(message: String) {
        viewModelScope.launch {
            _snackbarMessages.emit(message)
        }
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
            state.copy(
                moneda = Moneda.USD,
                montoInput = resolvedMonto,
                transferRecipientAmounts = resolvedTransferAmounts,
                isLoadingUsdRate = true,
                usdRateStatusText = "Consultando dólar en mindicador.cl…",
                validationError = null
            )
        }
        viewModelScope.launch {
            val result = mindicadorClient.getUsdToClpRate()
            _uiState.update { state ->
                if (state.moneda != Moneda.USD) return@update state
                val rateStr = result.rate?.let { "%.2f".format(it).replace(",", ".") }.orEmpty()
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
                    tipoCambioInput = rateStr.ifBlank { state.tipoCambioInput },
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
                RepartoCalculator.calcularDetalleReparto(
                    modo = ModoReparto.IGUALES,
                    integrantes = state.integrantes,
                    pagadoPorEmail = state.pagadoPorEmail
                ).mapValues { (_, v) -> "%.2f".format(v).replace(",", ".") }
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
                syncScheduler.enqueueSync()
                userSelectedCategoryManually = false
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        descripcion = "",
                        montoInput = "",
                        appliedSuggestionId = null,
                        pendingDuplicateWarning = null,
                        validationError = null
                    )
                }
                val message = if (isIngreso) {
                    "Ingreso guardado. Sincronización encolada."
                } else {
                    "Gasto guardado. Sincronización encolada."
                }
                _snackbarMessages.emit(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        validationError = "No se pudo guardar localmente: ${e.message}"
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
                _snackbarMessages.emit(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        validationError = "No se pudo guardar localmente: ${e.message}"
                    )
                }
            }
        }
    }

    companion object {
        private const val MAX_CLP_DIGITS = 12
        private const val MAX_RECENT_FINGERPRINTS = 20
    }
}
