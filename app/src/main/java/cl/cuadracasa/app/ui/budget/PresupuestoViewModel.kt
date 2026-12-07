package cl.cuadracasa.app.ui.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.domain.logic.BudgetMonthPace
import cl.cuadracasa.app.domain.logic.BudgetPaceCalculator
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.common.runCatchingNonFatal
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BudgetConflictState(val item: PresupuestoItem, val pendingLocalAmountClp: Long)

data class PresupuestoUiState(
    val currentMonth: String = DateTimeUtils.currentMonthSantiago(),
    val selectedMonth: String = DateTimeUtils.currentMonthSantiago(),
    val itemsByMonth: Map<String, List<PresupuestoItem>> = emptyMap(),
    val items: List<PresupuestoItem> = emptyList(),
    val previousMonthItems: List<PresupuestoItem> = emptyList(),
    val isLoading: Boolean = false,
    val isSavingRow: Int? = null,
    val errorMessage: String? = null,
    val showCopyPreviousMonthDialog: Boolean = false,
    val conflictState: BudgetConflictState? = null
) {
    val availableMonths: List<String> by lazy {
        (itemsByMonth.keys + currentMonth + selectedMonth)
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }

    val isViewingCurrentMonth: Boolean
        get() = selectedMonth == currentMonth

    val canGoPreviousMonth: Boolean
        get() {
            val idx = availableMonths.indexOf(selectedMonth)
            return idx > 0
        }

    val canGoNextMonth: Boolean
        get() {
            val idx = availableMonths.indexOf(selectedMonth)
            return idx >= 0 && idx < availableMonths.lastIndex
        }

    val monthPace: BudgetMonthPace? by lazy {
        BudgetPaceCalculator.paceForMonth(selectedMonth)
    }

    val totalPresupuestado: Long by lazy { items.sumOf { it.presupuestoMensualClp } }
    val totalGastado: Long by lazy { items.sumOf { it.gastadoMesClp } }
    val totalDisponible: Long by lazy { totalPresupuestado - totalGastado }
}

@HiltViewModel
class PresupuestoViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    syncStatusRepository: SyncStatusRepository,
    private val topBarStateRepository: TopBarStateRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PresupuestoUiState())
    val uiState: StateFlow<PresupuestoUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>()
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
    private var lastDataVersion: Long = -1L

    init {
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    lastLoadedAtMillis = 0L
                    _uiState.value = PresupuestoUiState()
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            val state = _uiState.value
            if (state.isSavingRow == null && !state.isLoading && state.conflictState == null) {
                loadInternal(onRequireReauth = null, force = true)
            }
        }
    }

    fun loadOrInitializeCurrentMonth(
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
        force: Boolean = true
    ) {
        loadInternal(onRequireReauth = onRequireReauth, force = force)
    }

    private fun loadInternal(
        onRequireReauth: ((onAuthorized: () -> Unit) -> Unit)?,
        force: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (!force &&
            lastLoadedAtMillis > 0L &&
            _uiState.value.currentMonth == DateTimeUtils.currentMonthSantiago() &&
            lastConfigVersion == householdConfigRepository.configVersion &&
            lastDataVersion == sheetsRepository.dataVersion &&
            now - lastLoadedAtMillis < Constants.TAB_AUTO_REFRESH_TTL_MS
        ) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                _uiState.update {
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para ver el presupuesto.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                var result = sheetsRepository.loadPresupuesto(spreadsheetId)
                var offerCopyPrevious = false

                if (result.currentMonthItems.isEmpty()) {
                    val activeExpenseCategories = runCatchingNonFatal {
                        householdConfigRepository.getCategories(spreadsheetId).gastos
                    }.orEmpty()
                    sheetsRepository.createCurrentMonthPresupuestoRows(
                        spreadsheetId = spreadsheetId,
                        currentMonth = result.currentMonth,
                        categories = activeExpenseCategories
                    )
                    result = sheetsRepository.loadPresupuesto(spreadsheetId)
                    offerCopyPrevious =
                        result.previousMonthItems.any { it.presupuestoMensualClp > 0L }
                }

                val hasPreviousBudgets = result.previousMonthItems.any {
                    it.presupuestoMensualClp > 0L
                }
                val resolvedByMonth = if (result.itemsByMonth.isNotEmpty()) {
                    result.itemsByMonth
                } else {
                    mapOf(result.currentMonth to result.currentMonthItems)
                }
                val previousSelected = _uiState.value.selectedMonth
                val nextSelectedMonth = if (previousSelected in resolvedByMonth.keys) {
                    previousSelected
                } else {
                    result.currentMonth
                }
                val visibleItems = resolvedByMonth[nextSelectedMonth].orEmpty()
                topBarStateRepository.updateBudgetCopyAvailability(
                    hasPreviousBudgets && nextSelectedMonth == result.currentMonth
                )
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                lastDataVersion = sheetsRepository.dataVersion

                _uiState.update {
                    it.copy(
                        currentMonth = result.currentMonth,
                        selectedMonth = nextSelectedMonth,
                        itemsByMonth = resolvedByMonth,
                        items = visibleItems,
                        previousMonthItems = result.previousMonthItems,
                        isLoading = false,
                        errorMessage = null,
                        showCopyPreviousMonthDialog = offerCopyPrevious
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "No se pudo cargar el presupuesto."
                    )
                }
            }
        }
    }

    fun selectPreviousMonth() {
        val state = _uiState.value
        val months = state.availableMonths
        val idx = months.indexOf(state.selectedMonth)
        if (idx <= 0) return
        switchSelectedMonth(months[idx - 1])
    }

    fun selectNextMonth() {
        val state = _uiState.value
        val months = state.availableMonths
        val idx = months.indexOf(state.selectedMonth)
        if (idx < 0 || idx >= months.lastIndex) return
        switchSelectedMonth(months[idx + 1])
    }

    private fun switchSelectedMonth(targetMonth: String) {
        val state = _uiState.value
        val hasPreviousBudgets = state.previousMonthItems.any { it.presupuestoMensualClp > 0L }
        topBarStateRepository.updateBudgetCopyAvailability(
            hasPreviousBudgets && targetMonth == state.currentMonth
        )
        _uiState.update {
            it.copy(
                selectedMonth = targetMonth,
                items = it.itemsByMonth[targetMonth].orEmpty()
            )
        }
    }

    fun requestCopyPreviousMonth() {
        val state = _uiState.value
        if (!state.isViewingCurrentMonth) {
            viewModelScope.launch {
                _snackbarMessages.emit("Solo puedes copiar montos en el mes actual.")
            }
            return
        }
        if (state.previousMonthItems.any { it.presupuestoMensualClp > 0L }) {
            _uiState.update { it.copy(showCopyPreviousMonthDialog = true) }
        } else {
            viewModelScope.launch {
                _snackbarMessages.emit("No hay montos del mes anterior para copiar.")
            }
        }
    }

    fun dismissCopyPreviousMonthDialog() {
        _uiState.update { it.copy(showCopyPreviousMonthDialog = false) }
    }

    fun confirmCopyPreviousMonth(onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        val state = _uiState.value
        if (state.isLoading || state.isSavingRow != null) return
        _uiState.update { it.copy(showCopyPreviousMonthDialog = false, isLoading = true) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoading = false) } }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isLoading = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isLoading = true) }
            try {
                sheetsRepository.copyPreviousMonthBudgets(
                    spreadsheetId = spreadsheetId,
                    currentItems = state.items,
                    previousItems = state.previousMonthItems
                )
                val reloaded = sheetsRepository.loadPresupuesto(spreadsheetId)
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                lastDataVersion = sheetsRepository.dataVersion
                val reloadedByMonth = if (reloaded.itemsByMonth.isNotEmpty()) {
                    reloaded.itemsByMonth
                } else {
                    mapOf(reloaded.currentMonth to reloaded.currentMonthItems)
                }
                _uiState.update {
                    it.copy(
                        selectedMonth = reloaded.currentMonth,
                        itemsByMonth = reloadedByMonth,
                        items = reloaded.currentMonthItems,
                        isLoading = false
                    )
                }
                _snackbarMessages.emit("Montos del mes anterior copiados correctamente.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                _snackbarMessages.emit("No se pudieron copiar los montos: ${e.message}")
            }
        }
    }

    /**
     * Antes de guardar Presupuesto_Mensual_CLP verifica Updated_At remoto:
     * - Si falla la lectura remota por red: no guarda y muestra Snackbar específico.
     * - Si el Updated_At remoto es más reciente: muestra diálogo con 2 acciones.
     * - Si no es más reciente: guarda directamente escribiendo Updated_At = ahora.
     */
    fun saveBudgetAmount(
        item: PresupuestoItem,
        newAmountClp: Long,
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit
    ) {
        if (_uiState.value.isSavingRow != null || _uiState.value.isLoading) return
        _uiState.update { it.copy(isSavingRow = item.rowNumber) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingRow = null) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. No se pudo guardar el presupuesto.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSavingRow = null) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSavingRow = item.rowNumber) }

            val remoteRow = try {
                sheetsRepository.getPresupuestoRow(spreadsheetId, item.rowNumber)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.emit(
                    "No pudimos verificar si hay cambios remotos. Inténtalo de nuevo."
                )
                return@launchWithReauthRetry
            }

            if (!matchesTargetRow(remoteRow, item)) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.emit(
                    "La fila del presupuesto cambió en Google Sheets. Recargando…"
                )
                loadOrInitializeCurrentMonth(onRequireReauth, force = true)
                return@launchWithReauthRetry
            }

            if (DateTimeUtils.isRemoteNewer(remoteRow?.updatedAt, item.updatedAt)) {
                _uiState.update {
                    it.copy(
                        isSavingRow = null,
                        conflictState = BudgetConflictState(
                            item = item,
                            pendingLocalAmountClp = newAmountClp
                        )
                    )
                }
                return@launchWithReauthRetry
            }

            writeBudgetRow(spreadsheetId, item, newAmountClp, onRequireReauth)
        }
    }

    fun dismissConflictDialog() {
        _uiState.update { it.copy(conflictState = null) }
    }

    /**
     * Acción "Recargar del servidor": descarta edición local y refresca la fila afectada
     * (o recarga el mes completo si la fila se desplazó).
     */
    fun reloadConflictedRowFromServer(onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        if (_uiState.value.isSavingRow != null) return
        val conflict = _uiState.value.conflictState ?: return
        val rowNumber = conflict.item.rowNumber
        _uiState.update { it.copy(conflictState = null, isSavingRow = rowNumber) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingRow = null) } }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSavingRow = null) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSavingRow = rowNumber) }
            try {
                val refreshed = sheetsRepository.getPresupuestoRow(spreadsheetId, rowNumber)
                if (!matchesTargetRow(refreshed, conflict.item)) {
                    _uiState.update { it.copy(isSavingRow = null) }
                    loadOrInitializeCurrentMonth(onRequireReauth, force = true)
                    _snackbarMessages.emit("Presupuesto recargado desde el servidor.")
                    return@launchWithReauthRetry
                }
                _uiState.update { state ->
                    val updatedItems = state.items.map {
                        if (it.rowNumber == rowNumber) requireNotNull(refreshed) else it
                    }
                    state.copy(
                        items = updatedItems,
                        itemsByMonth = state.itemsByMonth + (state.selectedMonth to updatedItems),
                        isSavingRow = null
                    )
                }
                _snackbarMessages.emit("Fila recargada desde el servidor.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.emit("No se pudo recargar la fila: ${e.message}")
            }
        }
    }

    /**
     * Acción "Sobrescribir servidor": envía edición local y actualiza Updated_At = ahora.
     */
    fun overwriteConflictedRowOnServer(onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        if (_uiState.value.isSavingRow != null) return
        val conflict = _uiState.value.conflictState ?: return
        _uiState.update { it.copy(conflictState = null, isSavingRow = conflict.item.rowNumber) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingRow = null) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. No se pudo guardar el presupuesto.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSavingRow = null) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSavingRow = conflict.item.rowNumber) }
            val remoteRow = try {
                sheetsRepository.getPresupuestoRow(spreadsheetId, conflict.item.rowNumber)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.emit(
                    "No pudimos verificar la fila remota. Inténtalo de nuevo."
                )
                return@launchWithReauthRetry
            }
            if (!matchesTargetRow(remoteRow, conflict.item)) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.emit(
                    "La fila del presupuesto cambió en Google Sheets. Recargando…"
                )
                loadOrInitializeCurrentMonth(onRequireReauth, force = true)
                return@launchWithReauthRetry
            }
            writeBudgetRow(
                spreadsheetId = spreadsheetId,
                target = conflict.item,
                newAmountClp = conflict.pendingLocalAmountClp,
                onRequireReauth = onRequireReauth
            )
        }
    }

    private fun matchesTargetRow(remoteRow: PresupuestoItem?, target: PresupuestoItem): Boolean =
        remoteRow != null &&
            remoteRow.categoria.equals(target.categoria, ignoreCase = true) &&
            remoteRow.mesReferencia == target.mesReferencia

    private suspend fun writeBudgetRow(
        spreadsheetId: String,
        target: PresupuestoItem,
        newAmountClp: Long,
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit
    ) {
        val rowNumber = target.rowNumber
        try {
            sheetsRepository.updatePresupuestoAmount(
                spreadsheetId = spreadsheetId,
                rowNumber = rowNumber,
                newAmountClp = newAmountClp
            )
            val refreshed = sheetsRepository.getPresupuestoRow(spreadsheetId, rowNumber)
            lastLoadedAtMillis = System.currentTimeMillis()
            lastConfigVersion = householdConfigRepository.configVersion
            lastDataVersion = sheetsRepository.dataVersion
            if (matchesTargetRow(refreshed, target)) {
                _uiState.update { state ->
                    val updatedItems = state.items.map {
                        if (it.rowNumber == rowNumber) requireNotNull(refreshed) else it
                    }
                    state.copy(
                        items = updatedItems,
                        itemsByMonth = state.itemsByMonth + (state.selectedMonth to updatedItems),
                        isSavingRow = null
                    )
                }
            } else {
                _uiState.update { it.copy(isSavingRow = null) }
                loadOrInitializeCurrentMonth(onRequireReauth, force = true)
            }
            _snackbarMessages.emit("Presupuesto actualizado.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { it.copy(isSavingRow = null) }
            _snackbarMessages.emit("Error al guardar presupuesto: ${e.message}")
        }
    }
}
