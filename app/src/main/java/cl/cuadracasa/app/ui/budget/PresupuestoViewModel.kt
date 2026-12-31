package cl.cuadracasa.app.ui.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.domain.logic.BudgetMonthPace
import cl.cuadracasa.app.domain.logic.BudgetPaceCalculator
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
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
    val availableMonths: List<String> = (itemsByMonth.keys + currentMonth + selectedMonth)
        .filter { it.isNotBlank() }
        .distinct()
        .sorted()

    val isViewingCurrentMonth: Boolean
        get() = selectedMonth == currentMonth

    val canGoPreviousMonth: Boolean = availableMonths.indexOf(selectedMonth) > 0

    val canGoNextMonth: Boolean = availableMonths.indexOf(selectedMonth).let { idx ->
        idx >= 0 && idx < availableMonths.lastIndex
    }

    val monthPace: BudgetMonthPace?
        get() = BudgetPaceCalculator.paceForMonth(selectedMonth)

    val totalPresupuestado: Long
        get() = items.sumOf { it.presupuestoMensualClp }

    val totalGastado: Long
        get() = items.sumOf { it.gastadoMesClp }

    val totalDisponible: Long
        get() = totalPresupuestado - totalGastado
}

@HiltViewModel
class PresupuestoViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    syncStatusRepository: SyncStatusRepository,
    private val topBarStateRepository: TopBarStateRepository,
    private val reauthCoordinator: ReauthCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(PresupuestoUiState())
    val uiState: StateFlow<PresupuestoUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val refreshGate = RefreshGate()

    init {
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    refreshGate.invalidate()
                    _uiState.value = PresupuestoUiState()
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            val state = _uiState.value
            if (state.isSavingRow == null && !state.isLoading && state.conflictState == null) {
                loadInternal(allowInteractiveReauth = false, force = true)
            }
        }
    }

    fun loadOrInitializeCurrentMonth(force: Boolean = true) {
        loadInternal(allowInteractiveReauth = true, force = force)
    }

    private fun loadInternal(allowInteractiveReauth: Boolean, force: Boolean) {
        if (!force &&
            _uiState.value.currentMonth == DateTimeUtils.currentMonthSantiago() &&
            refreshGate.isFresh(
                configVersion = householdConfigRepository.configVersion,
                dataVersion = sheetsRepository.dataVersion
            )
        ) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = if (allowInteractiveReauth) reauthCoordinator else null,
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
                val nextSelectedMonth = resolveSelectedMonthAfterLoad(
                    previousCurrentMonth = _uiState.value.currentMonth,
                    previousSelectedMonth = _uiState.value.selectedMonth,
                    loadedCurrentMonth = result.currentMonth,
                    availableMonths = resolvedByMonth.keys,
                    offerCopyPrevious = offerCopyPrevious
                )
                val visibleItems = resolvedByMonth[nextSelectedMonth].orEmpty()
                topBarStateRepository.updateBudgetCopyAvailability(
                    hasPreviousBudgets && nextSelectedMonth == result.currentMonth
                )
                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )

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
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "No se pudo cargar el presupuesto."
                        )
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
            _snackbarMessages.trySend("Solo puedes copiar montos en el mes actual.")
            return
        }
        if (state.previousMonthItems.any { it.presupuestoMensualClp > 0L }) {
            _uiState.update { it.copy(showCopyPreviousMonthDialog = true) }
        } else {
            _snackbarMessages.trySend("No hay montos del mes anterior para copiar.")
        }
    }

    fun dismissCopyPreviousMonthDialog() {
        _uiState.update { it.copy(showCopyPreviousMonthDialog = false) }
    }

    fun confirmCopyPreviousMonth() {
        val state = _uiState.value
        if (state.isLoading || state.isSavingRow != null) return
        _uiState.update { it.copy(showCopyPreviousMonthDialog = false, isLoading = true) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend(
                    "Sesión expirada. Reautoriza para copiar los montos del mes anterior."
                )
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isLoading = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isLoading = true) }
            try {
                val currentMonthItems =
                    state.itemsByMonth[state.currentMonth].orEmpty().ifEmpty { state.items }
                sheetsRepository.copyPreviousMonthBudgets(
                    spreadsheetId = spreadsheetId,
                    currentItems = currentMonthItems,
                    previousItems = state.previousMonthItems
                )
                val reloaded = sheetsRepository.loadPresupuesto(spreadsheetId)
                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )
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
                _snackbarMessages.trySend("Montos del mes anterior copiados correctamente.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudieron copiar los montos del mes anterior.")
                )
            }
        }
    }

    /**
     * Antes de guardar Presupuesto_Mensual_CLP verifica Updated_At remoto:
     * - Si falla la lectura remota por red: no guarda y muestra Snackbar específico.
     * - Si el Updated_At remoto es más reciente: muestra diálogo con 2 acciones.
     * - Si no es más reciente: guarda directamente escribiendo Updated_At = ahora.
     */
    fun saveBudgetAmount(item: PresupuestoItem, newAmountClp: Long) {
        if (_uiState.value.isSavingRow != null || _uiState.value.isLoading) return
        _uiState.update { it.copy(isSavingRow = item.rowNumber) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingRow = null) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. No se pudo guardar el presupuesto.")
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
                _snackbarMessages.trySend(
                    "No pudimos verificar si hay cambios remotos. Inténtalo de nuevo."
                )
                return@launchWithReauthRetry
            }

            if (!matchesTargetRow(remoteRow, item)) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.trySend(
                    "La fila del presupuesto cambió en Google Sheets. Recargando…"
                )
                loadOrInitializeCurrentMonth(force = true)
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

            writeBudgetRow(spreadsheetId, item, newAmountClp)
        }
    }

    fun dismissConflictDialog() {
        _uiState.update { it.copy(conflictState = null) }
    }

    /**
     * Acción "Recargar del servidor": descarta edición local y refresca la fila afectada
     * (o recarga el mes completo si la fila se desplazó).
     */
    fun reloadConflictedRowFromServer() {
        if (_uiState.value.isSavingRow != null) return
        val conflict = _uiState.value.conflictState ?: return
        val rowNumber = conflict.item.rowNumber
        _uiState.update { it.copy(conflictState = null, isSavingRow = rowNumber) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingRow = null) } },
            onAuthExpired = {
                _snackbarMessages.trySend(
                    "Sesión expirada. Reautoriza para recargar la fila del presupuesto."
                )
            }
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
                    loadOrInitializeCurrentMonth(force = true)
                    _snackbarMessages.trySend("Presupuesto recargado desde el servidor.")
                    return@launchWithReauthRetry
                }
                val refreshedItem = requireNotNull(refreshed)
                val targetMonth = conflict.item.mesReferencia
                _uiState.update { state ->
                    val monthList = state.itemsByMonth[targetMonth].orEmpty().ifEmpty {
                        if (state.selectedMonth == targetMonth) state.items else emptyList()
                    }
                    val updatedMonthItems = monthList.map {
                        if (it.rowNumber == rowNumber) refreshedItem else it
                    }
                    state.copy(
                        items = if (state.selectedMonth == targetMonth) {
                            updatedMonthItems
                        } else {
                            state.items
                        },
                        itemsByMonth = state.itemsByMonth + (targetMonth to updatedMonthItems),
                        isSavingRow = null
                    )
                }
                _snackbarMessages.trySend("Fila recargada desde el servidor.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo recargar la fila del presupuesto.")
                )
            }
        }
    }

    /**
     * Acción "Sobrescribir servidor": envía edición local y actualiza Updated_At = ahora.
     */
    fun overwriteConflictedRowOnServer() {
        if (_uiState.value.isSavingRow != null) return
        val conflict = _uiState.value.conflictState ?: return
        _uiState.update { it.copy(conflictState = null, isSavingRow = conflict.item.rowNumber) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSavingRow = null) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. No se pudo guardar el presupuesto.")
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
                _snackbarMessages.trySend(
                    "No pudimos verificar la fila remota. Inténtalo de nuevo."
                )
                return@launchWithReauthRetry
            }
            if (!matchesTargetRow(remoteRow, conflict.item)) {
                _uiState.update { it.copy(isSavingRow = null) }
                _snackbarMessages.trySend(
                    "La fila del presupuesto cambió en Google Sheets. Recargando…"
                )
                loadOrInitializeCurrentMonth(force = true)
                return@launchWithReauthRetry
            }
            writeBudgetRow(
                spreadsheetId = spreadsheetId,
                target = conflict.item,
                newAmountClp = conflict.pendingLocalAmountClp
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
        newAmountClp: Long
    ) {
        val rowNumber = target.rowNumber
        try {
            sheetsRepository.updatePresupuestoAmount(
                spreadsheetId = spreadsheetId,
                rowNumber = rowNumber,
                newAmountClp = newAmountClp
            )
            val refreshed = sheetsRepository.getPresupuestoRow(spreadsheetId, rowNumber)
            refreshGate.markLoaded(
                configVersion = householdConfigRepository.configVersion,
                dataVersion = sheetsRepository.dataVersion
            )
            if (matchesTargetRow(refreshed, target)) {
                val refreshedItem = requireNotNull(refreshed)
                val targetMonth = target.mesReferencia
                _uiState.update { state ->
                    val monthList = state.itemsByMonth[targetMonth].orEmpty().ifEmpty {
                        if (state.selectedMonth == targetMonth) state.items else emptyList()
                    }
                    val updatedMonthItems = monthList.map {
                        if (it.rowNumber == rowNumber) refreshedItem else it
                    }
                    state.copy(
                        items = if (state.selectedMonth == targetMonth) {
                            updatedMonthItems
                        } else {
                            state.items
                        },
                        itemsByMonth = state.itemsByMonth + (targetMonth to updatedMonthItems),
                        isSavingRow = null
                    )
                }
            } else {
                _uiState.update { it.copy(isSavingRow = null) }
                loadOrInitializeCurrentMonth(force = true)
            }
            _snackbarMessages.trySend("Presupuesto actualizado.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { it.copy(isSavingRow = null) }
            _snackbarMessages.trySend(
                formatUserFacingError(e, "No se pudo guardar el presupuesto.")
            )
        }
    }

    companion object {
        internal fun resolveSelectedMonthAfterLoad(
            previousCurrentMonth: String,
            previousSelectedMonth: String,
            loadedCurrentMonth: String,
            availableMonths: Set<String>,
            offerCopyPrevious: Boolean
        ): String = when {
            offerCopyPrevious -> loadedCurrentMonth

            previousCurrentMonth.isNotBlank() && previousCurrentMonth != loadedCurrentMonth ->
                loadedCurrentMonth

            previousSelectedMonth in availableMonths -> previousSelectedMonth

            else -> loadedCurrentMonth
        }
    }
}
