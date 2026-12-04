package cl.cuadracasa.app.ui.expense

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NuevoGastoUiState(
    val tipoMovimiento: TipoMovimiento = TipoMovimiento.GASTO,
    val fechaIso: String = DateTimeUtils.todayIsoSantiago(),
    val integrantes: List<Integrante> = emptyList(),
    val isLoadingMembers: Boolean = false,
    val membersError: String? = null,
    val pagadoPorEmail: String = "",
    val expenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
    val incomeCategories: List<String> = Constants.INCOME_CATEGORIES,
    val categoria: String = Constants.DEFAULT_CATEGORIES.first(),
    val descripcion: String = "",
    val montoInput: String = "",
    val moneda: Moneda = Moneda.CLP,
    val tipoCambioInput: String = "1.0",
    val isLoadingUsdRate: Boolean = false,
    val usdRateStatusText: String? = null,
    val modoReparto: ModoReparto = ModoReparto.IGUALES,
    val porcentajesInput: Map<String, String> = emptyMap(),
    val userEmail: String = "",
    val userName: String = "",
    val isSaving: Boolean = false,
    val isSavingCategory: Boolean = false,
    val isSavingMember: Boolean = false,
    val showManualEmailDialog: Boolean = false,
    val validationError: String? = null
) {
    val availableCategories: List<String>
        get() = if (tipoMovimiento == TipoMovimiento.INGRESO) {
            incomeCategories
        } else {
            expenseCategories
        }

    val canAddCategory: Boolean
        get() = availableCategories.size < Constants.MAX_CATEGORIES_PER_TYPE

    val canAddMoreMembers: Boolean
        get() = integrantes.size < Constants.MAX_HOUSEHOLD_MEMBERS

    val montoOriginalParsed: Double by lazy {
        ValidationUtils.parseNumber(montoInput) ?: 0.0
    }

    val tipoCambioEffective: Double by lazy {
        if (moneda == Moneda.CLP) {
            1.0
        } else {
            ValidationUtils.parseNumber(tipoCambioInput) ?: 0.0
        }
    }

    val montoClpPreview: Long by lazy {
        val raw = montoOriginalParsed * tipoCambioEffective
        if (raw.isFinite() && raw <= Long.MAX_VALUE.toDouble()) {
            raw.roundToLong().coerceAtLeast(0L)
        } else {
            0L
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
    private val syncScheduler: SyncScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(NuevoGastoUiState())
    val uiState: StateFlow<NuevoGastoUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>()
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
    private var userPickedDate: Boolean = false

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
                    val activeCats = if (state.tipoMovimiento == TipoMovimiento.INGRESO) {
                        nextIncomeCats
                    } else {
                        nextExpenseCats
                    }
                    val nextCategoria = if (activeCats.any {
                            it.equals(state.categoria, ignoreCase = true)
                        }
                    ) {
                        activeCats.first { it.equals(state.categoria, ignoreCase = true) }
                    } else {
                        activeCats.firstOrNull().orEmpty()
                    }
                    state.copy(
                        integrantes = members,
                        expenseCategories = nextExpenseCats,
                        incomeCategories = nextIncomeCats,
                        categoria = nextCategoria,
                        isLoadingMembers = false,
                        membersError = null,
                        pagadoPorEmail = defaultPayer,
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
        _uiState.update { state ->
            if (state.tipoMovimiento == tipo) return@update state
            val defaultCategory = if (tipo == TipoMovimiento.INGRESO) {
                state.incomeCategories.firstOrNull() ?: Constants.INCOME_CATEGORIES.first()
            } else {
                state.expenseCategories.firstOrNull() ?: Constants.DEFAULT_CATEGORIES.first()
            }
            state.copy(
                tipoMovimiento = tipo,
                categoria = defaultCategory,
                validationError = null
            )
        }
    }

    fun onDateSelected(fechaIso: String) {
        userPickedDate = true
        _uiState.update { it.copy(fechaIso = fechaIso, validationError = null) }
    }

    fun onPayerSelected(email: String) {
        _uiState.update { it.copy(pagadoPorEmail = email, validationError = null) }
    }

    fun onCategorySelected(category: String) {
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
                    val selectedEmail = reloaded.firstOrNull {
                        it.email.equals(cleanEmail, ignoreCase = true)
                    }?.email ?: cleanEmail
                    val equalPercentages = if (reloaded.isNotEmpty()) {
                        RepartoCalculator.calcularDetalleReparto(
                            modo = ModoReparto.IGUALES,
                            integrantes = reloaded,
                            pagadoPorEmail = selectedEmail
                        ).mapValues { (_, v) -> "%.2f".format(v).replace(",", ".") }
                    } else {
                        state.porcentajesInput
                    }
                    state.copy(
                        integrantes = reloaded,
                        pagadoPorEmail = selectedEmail,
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
        _uiState.update { it.copy(descripcion = value, validationError = null) }
    }

    fun onAmountChanged(value: String) {
        _uiState.update { it.copy(montoInput = value, validationError = null) }
    }

    fun onMonedaSelected(moneda: Moneda) {
        if (moneda == Moneda.CLP) {
            _uiState.update {
                it.copy(
                    moneda = Moneda.CLP,
                    tipoCambioInput = "1.0",
                    isLoadingUsdRate = false,
                    usdRateStatusText = null,
                    validationError = null
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                moneda = Moneda.USD,
                isLoadingUsdRate = true,
                usdRateStatusText = "Consultando dólar en mindicador.cl...",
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

    /**
     * Guarda el gasto o ingreso localmente en Room y encola SyncMovimientosWorker.
     * Nunca llama directamente a Google Sheets ni recalcula Liquidación desde la UI.
     */
    fun guardarGasto() {
        val state = _uiState.value
        if (state.isSaving) return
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
        val effectiveModoReparto = if (isIngreso && !ALLOW_INCOME_SPLIT_SELECTION) {
            ModoReparto.PERSONAL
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

        val entity = PendingMovimientoEntity(
            idUuid = UUID.randomUUID().toString(),
            fecha = state.fechaIso,
            mesAnio = mesAnio,
            pagadoPor = pagadoPor,
            categoria = state.categoria,
            descripcion = state.descripcion.trim(),
            moneda = state.moneda.code,
            montoOriginal = montoOriginal,
            tipoCambio = tipoCambio,
            montoClp = montoClp,
            modoReparto = modoRepartoToSave,
            detalleRepartoJson = detalleJson,
            registradoPor = state.userEmail.trim(),
            tipoMovimiento = state.tipoMovimiento.sheetValue
        )

        _uiState.update { it.copy(isSaving = true, validationError = null) }
        viewModelScope.launch {
            try {
                pendingMovimientoDao.insert(entity)
                syncScheduler.enqueueSync()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        descripcion = "",
                        montoInput = "",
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

    companion object {
        // Cambiar a true para volver a habilitar el selector de modo de reparto en Ingresos.
        internal const val ALLOW_INCOME_SPLIT_SELECTION = false
    }
}
