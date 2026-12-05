package cl.cuadracasa.app.ui.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.common.runCatchingNonFatal
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DatosUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val pendingMovimientos: List<Movimiento> = emptyList(),
    val syncedMovimientos: List<Movimiento> = emptyList(),
    val integrantes: List<Integrante> = emptyList(),
    val expenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
    val incomeCategories: List<String> = Constants.INCOME_CATEGORIES,
    val selectedFilter: MovimientoFilter = MovimientoFilter.TODOS,
    val searchQuery: String = "",
    val errorMessage: String? = null
) {
    private val memberNamesByEmail: Map<String, String> by lazy {
        integrantes.associate { it.email.trim().lowercase() to it.displayName }
    }

    fun displayNameFor(emailOrLabel: String): String {
        val key = emailOrLabel.trim().lowercase()
        return memberNamesByEmail[key]?.takeIf { it.isNotBlank() } ?: emailOrLabel
    }

    fun recipientDisplayNameFor(movimiento: Movimiento): String? {
        if (movimiento.tipoMovimiento != TipoMovimiento.TRANSFERENCIA) return null
        val emails = RepartoCalculator.fromJson(movimiento.detalleRepartoJson).keys
        if (emails.isEmpty()) return null
        return emails.joinToString(", ") { displayNameFor(it) }
    }

    val filteredPending: List<Movimiento> by lazy { applyFilters(pendingMovimientos) }

    val filteredSynced: List<Movimiento> by lazy { applyFilters(syncedMovimientos) }

    private fun applyFilters(source: List<Movimiento>): List<Movimiento> {
        val byType = when (selectedFilter) {
            MovimientoFilter.TODOS -> source

            MovimientoFilter.GASTOS -> source.filter { it.tipoMovimiento == TipoMovimiento.GASTO }

            MovimientoFilter.INGRESOS -> source.filter {
                it.tipoMovimiento == TipoMovimiento.INGRESO
            }

            MovimientoFilter.TRANSFERENCIAS -> source.filter {
                it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
            }
        }
        val query = searchQuery.trim().lowercase()
        if (query.isBlank()) return byType
        return byType.filter { m ->
            val recipientName = recipientDisplayNameFor(m).orEmpty()
            m.descripcion.lowercase().contains(query) ||
                m.categoria.lowercase().contains(query) ||
                m.fecha.lowercase().contains(query) ||
                m.pagadoPor.lowercase().contains(query) ||
                displayNameFor(m.pagadoPor).lowercase().contains(query) ||
                recipientName.lowercase().contains(query)
        }
    }
}

@HiltViewModel
class DatosViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientoDao: PendingMovimientoDao,
    syncStatusRepository: SyncStatusRepository,
    private val syncScheduler: SyncScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(DatosUiState())
    val uiState: StateFlow<DatosUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>()
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
    private var lastDataVersion: Long = -1L

    init {
        viewModelScope.launch {
            val cachedMembers = preferencesRepository.getCachedMembers()
            if (cachedMembers.isNotEmpty()) {
                _uiState.update { state ->
                    if (state.integrantes.isEmpty()) {
                        state.copy(integrantes = cachedMembers)
                    } else {
                        state
                    }
                }
            }
        }
        viewModelScope.launch {
            pendingMovimientoDao.observePending().collect { entities ->
                _uiState.update { it.copy(pendingMovimientos = entities.map { e -> e.toDomain() }) }
            }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(onRequireReauth = null, force = true)
        }
    }

    fun onFilterSelected(filter: MovimientoFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun refresh(onRequireReauth: (onAuthorized: () -> Unit) -> Unit, force: Boolean = true) {
        refreshInternal(onRequireReauth = onRequireReauth, force = force)
    }

    private fun refreshInternal(
        onRequireReauth: ((onAuthorized: () -> Unit) -> Unit)?,
        force: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (!force &&
            lastLoadedAtMillis > 0L &&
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
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para ver los registros.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val (movimientos, integrantes, categories) = coroutineScope {
                    val movsDeferred = async {
                        sheetsRepository.getMovimientos(spreadsheetId).sortedByDescending {
                            it.fecha
                        }
                    }
                    val membersDeferred = async {
                        runCatchingNonFatal {
                            householdConfigRepository.getConfiguracion(spreadsheetId)
                        }
                    }
                    val catsDeferred = async {
                        runCatchingNonFatal {
                            householdConfigRepository.getCategories(spreadsheetId)
                        }
                    }
                    Triple(movsDeferred.await(), membersDeferred.await(), catsDeferred.await())
                }

                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                lastDataVersion = sheetsRepository.dataVersion

                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        syncedMovimientos = movimientos,
                        integrantes = integrantes?.takeIf { it.isNotEmpty() } ?: state.integrantes,
                        expenseCategories = categories?.gastos ?: state.expenseCategories,
                        incomeCategories = categories?.ingresos ?: state.incomeCategories,
                        errorMessage = null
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
                        errorMessage = e.message ?: "No se pudieron cargar los registros."
                    )
                }
            }
        }
    }

    fun updatePending(updated: Movimiento) {
        viewModelScope.launch {
            val updatedRows = pendingMovimientoDao.updatePendingIfUnsynced(
                idUuid = updated.idUuid,
                fecha = updated.fecha,
                mesAnio = updated.mesAnio,
                pagadoPor = updated.pagadoPor,
                categoria = updated.categoria,
                descripcion = updated.descripcion,
                moneda = updated.moneda.code,
                montoOriginal = updated.montoOriginal,
                tipoCambio = updated.tipoCambio,
                montoClp = updated.montoClp,
                modoReparto = updated.modoReparto.sheetValue,
                detalleRepartoJson = updated.detalleRepartoJson,
                tipoMovimiento = updated.tipoMovimiento.sheetValue
            )
            if (updatedRows > 0) {
                _snackbarMessages.emit("Registro pendiente actualizado.")
            } else {
                _snackbarMessages.emit(
                    "Este registro ya fue sincronizado con Google Sheets. Actualiza la lista para editarlo."
                )
            }
        }
    }

    fun deletePending(idUuid: String) {
        viewModelScope.launch {
            pendingMovimientoDao.deleteByUuid(idUuid)
            _snackbarMessages.emit("Registro pendiente eliminado.")
        }
    }

    fun updateSynced(updated: Movimiento, onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para guardar el registro.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                sheetsRepository.updateMovimiento(spreadsheetId, updated)
                syncScheduler.enqueueSync()
                val reloaded = sheetsRepository.getMovimientos(spreadsheetId)
                    .sortedByDescending { it.fecha }
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                lastDataVersion = sheetsRepository.dataVersion
                _uiState.update {
                    it.copy(
                        syncedMovimientos = reloaded,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.emit("Registro actualizado en Google Sheets.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.emit("No se pudo actualizar el registro: ${e.message}")
            }
        }
    }

    fun deleteSynced(movimiento: Movimiento, onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para eliminar el registro.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                sheetsRepository.deleteMovimiento(spreadsheetId, movimiento.idUuid)
                syncScheduler.enqueueSync()
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                lastDataVersion = sheetsRepository.dataVersion
                _uiState.update { state ->
                    state.copy(
                        syncedMovimientos = state.syncedMovimientos.filterNot {
                            it.idUuid.equals(movimiento.idUuid, ignoreCase = true)
                        },
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.emit("Registro eliminado de Google Sheets.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.emit("No se pudo eliminar el registro: ${e.message}")
            }
        }
    }
}
