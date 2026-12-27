package cl.cuadracasa.app.ui.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.CsvExportRepository
import cl.cuadracasa.app.data.local.ExportedCsvFile
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.components.buildStableMovimientoKeys
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DatosSortOrder(val label: String) {
    RECIENTES("Más recientes"),
    MAYOR_MONTO("Mayor monto"),
    MENOR_MONTO("Menor monto")
}

data class DailyMovimientoEntry(val key: String, val movimiento: Movimiento)

data class DailyMovimientosGroup(
    val fechaIso: String,
    val label: String,
    val gastosClp: Long,
    val ingresosClp: Long,
    val transferenciasClp: Long,
    val entries: List<DailyMovimientoEntry>
)

private val SHORT_SPANISH_MONTHS = arrayOf(
    "ene", "feb", "mar", "abr", "may", "jun",
    "jul", "ago", "sep", "oct", "nov", "dic"
)

internal fun formatDayGroupLabel(
    fechaIso: String,
    today: LocalDate = DateTimeUtils.todaySantiago()
): String {
    val clean = fechaIso.trim().take(10)
    val parsed = runCatching { LocalDate.parse(clean) }.getOrNull()
        ?: return fechaIso.trim().ifBlank { "Sin fecha" }
    return when (parsed) {
        today -> "Hoy"

        today.minusDays(1) -> "Ayer"

        else -> {
            val monthName = SHORT_SPANISH_MONTHS[parsed.monthValue - 1]
            if (parsed.year == today.year) {
                "${parsed.dayOfMonth} $monthName"
            } else {
                "${parsed.dayOfMonth} $monthName ${parsed.year}"
            }
        }
    }
}

internal fun formatDailySubtotal(group: DailyMovimientosGroup): String {
    val parts = buildList {
        if (group.gastosClp > 0L) add(ValidationUtils.formatClp(group.gastosClp))
        if (group.ingresosClp > 0L) add("+${ValidationUtils.formatClp(group.ingresosClp)}")
        if (group.transferenciasClp > 0L) {
            add("Transf. ${ValidationUtils.formatClp(group.transferenciasClp)}")
        }
    }
    return parts.joinToString(" · ").ifBlank { "\$0" }
}

internal fun groupMovimientosByDay(
    movimientos: List<Movimiento>,
    keys: List<String>,
    today: LocalDate = DateTimeUtils.todaySantiago()
): List<DailyMovimientosGroup> {
    if (movimientos.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<String, MutableList<DailyMovimientoEntry>>()
    movimientos.forEachIndexed { index, mov ->
        val dateKey = mov.fecha.trim().take(10).ifBlank { "sin_fecha" }
        val itemKey = keys.getOrElse(index) { "synced_${mov.idUuid}_$index" }
        grouped.getOrPut(dateKey) { mutableListOf() }.add(DailyMovimientoEntry(itemKey, mov))
    }
    return grouped.map { (dateKey, entries) ->
        var gastos = 0L
        var ingresos = 0L
        var transferencias = 0L
        entries.forEach { entry ->
            when (entry.movimiento.tipoMovimiento) {
                TipoMovimiento.GASTO -> gastos += entry.movimiento.montoClp
                TipoMovimiento.INGRESO -> ingresos += entry.movimiento.montoClp
                TipoMovimiento.TRANSFERENCIA -> transferencias += entry.movimiento.montoClp
            }
        }
        val rawDate = if (dateKey == "sin_fecha") "" else dateKey
        DailyMovimientosGroup(
            fechaIso = dateKey,
            label = formatDayGroupLabel(rawDate, today),
            gastosClp = gastos,
            ingresosClp = ingresos,
            transferenciasClp = transferencias,
            entries = entries
        )
    }
}

data class DatosUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val pendingMovimientos: List<Movimiento> = emptyList(),
    val syncedMovimientos: List<Movimiento> = emptyList(),
    val integrantes: List<Integrante> = emptyList(),
    val expenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
    val incomeCategories: List<String> = Constants.INCOME_CATEGORIES,
    val selectedFilter: MovimientoFilter = MovimientoFilter.TODOS,
    val selectedYear: Int? = null,
    val selectedMonth: String? = null,
    val selectedPayerEmail: String? = null,
    val sortOrder: DatosSortOrder = DatosSortOrder.RECIENTES,
    val searchQuery: String = "",
    val errorMessage: String? = null
) {
    private val memberNamesByEmail: Map<String, String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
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

    private val syncedUuidSet: Set<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        syncedMovimientos
            .map { it.idUuid.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toHashSet()
    }

    private val dedupedPending: List<Movimiento> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        pendingMovimientos.filterNot { mov ->
            val key = mov.idUuid.trim().lowercase()
            key.isNotBlank() && key in syncedUuidSet
        }
    }

    val availableYears: List<Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildSet {
            dedupedPending.forEach {
                it.mesAnio.take(4).toIntOrNull()?.let { y -> add(y) }
            }
            syncedMovimientos.forEach {
                it.mesAnio.take(4).toIntOrNull()?.let { y -> add(y) }
            }
            selectedYear?.let { add(it) }
        }.sortedDescending()
    }

    val availableMonths: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val yearPrefix = selectedYear?.let { "$it-" }
        buildSet {
            dedupedPending.forEach {
                if (it.mesAnio.isNotBlank() &&
                    (yearPrefix == null || it.mesAnio.startsWith(yearPrefix))
                ) {
                    add(it.mesAnio)
                }
            }
            syncedMovimientos.forEach {
                if (it.mesAnio.isNotBlank() &&
                    (yearPrefix == null || it.mesAnio.startsWith(yearPrefix))
                ) {
                    add(it.mesAnio)
                }
            }
            selectedMonth?.takeIf {
                it.isNotBlank() && (yearPrefix == null || it.startsWith(yearPrefix))
            }?.let { add(it) }
        }.sortedDescending()
    }

    val availablePayers: List<Pair<String, String>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val byKey = LinkedHashMap<String, Pair<String, String>>()
        integrantes.forEach { member ->
            val key = member.email.trim().lowercase()
            if (key.isNotBlank() && !byKey.containsKey(key)) {
                byKey[key] = member.email.trim() to member.displayName
            }
        }
        (dedupedPending + syncedMovimientos).forEach { mov ->
            val email = mov.pagadoPor.trim()
            val key = email.lowercase()
            if (key.isNotBlank() && !byKey.containsKey(key)) {
                byKey[key] = email to displayNameFor(email)
            }
        }
        byKey.values.toList()
    }

    val filteredPending: List<Movimiento> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        applyFilters(dedupedPending)
    }

    val filteredSynced: List<Movimiento> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        applyFilters(syncedMovimientos)
    }

    val filteredSyncedKeys: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildStableMovimientoKeys(filteredSynced, prefix = "synced_")
    }

    val groupedSyncedByDay: List<DailyMovimientosGroup> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (sortOrder == DatosSortOrder.RECIENTES) {
            groupMovimientosByDay(filteredSynced, filteredSyncedKeys)
        } else {
            emptyList()
        }
    }

    val filteredAll: List<Movimiento> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        filteredPending +
            filteredSynced
    }

    val filteredCount: Int
        get() = filteredAll.size

    val filteredGastosClp: Long by lazy(LazyThreadSafetyMode.PUBLICATION) {
        filteredAll.filter { it.tipoMovimiento == TipoMovimiento.GASTO }.sumOf { it.montoClp }
    }

    val filteredIngresosClp: Long by lazy(LazyThreadSafetyMode.PUBLICATION) {
        filteredAll.filter { it.tipoMovimiento == TipoMovimiento.INGRESO }.sumOf { it.montoClp }
    }

    val filteredTransferenciasClp: Long by lazy(LazyThreadSafetyMode.PUBLICATION) {
        filteredAll
            .filter { it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA }
            .sumOf { it.montoClp }
    }

    val activeFilterCount: Int
        get() = listOf(
            selectedYear != null,
            selectedMonth != null,
            selectedPayerEmail != null,
            selectedFilter != MovimientoFilter.TODOS,
            sortOrder != DatosSortOrder.RECIENTES
        ).count { it }

    val hasActiveFilters: Boolean
        get() = activeFilterCount > 0 || searchQuery.isNotBlank()

    private fun applyFilters(source: List<Movimiento>): List<Movimiento> {
        val byYear = if (selectedYear == null) {
            source
        } else {
            val prefix = "$selectedYear-"
            source.filter { it.mesAnio.startsWith(prefix) }
        }
        val byMonth = if (selectedMonth.isNullOrBlank()) {
            byYear
        } else {
            byYear.filter { it.mesAnio == selectedMonth }
        }
        val byPayer = if (selectedPayerEmail.isNullOrBlank()) {
            byMonth
        } else {
            byMonth.filter { it.pagadoPor.equals(selectedPayerEmail, ignoreCase = true) }
        }
        val byType = when (selectedFilter) {
            MovimientoFilter.TODOS -> byPayer

            MovimientoFilter.GASTOS -> byPayer.filter { it.tipoMovimiento == TipoMovimiento.GASTO }

            MovimientoFilter.INGRESOS -> byPayer.filter {
                it.tipoMovimiento == TipoMovimiento.INGRESO
            }

            MovimientoFilter.TRANSFERENCIAS -> byPayer.filter {
                it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
            }
        }
        val query = searchQuery.trim().lowercase()
        val searched = if (query.isBlank()) {
            byType
        } else {
            byType.filter { m ->
                val recipientName = recipientDisplayNameFor(m).orEmpty()
                m.descripcion.lowercase().contains(query) ||
                    m.categoria.lowercase().contains(query) ||
                    m.fecha.lowercase().contains(query) ||
                    m.pagadoPor.lowercase().contains(query) ||
                    displayNameFor(m.pagadoPor).lowercase().contains(query) ||
                    recipientName.lowercase().contains(query)
            }
        }
        return when (sortOrder) {
            DatosSortOrder.RECIENTES -> searched.sortedByDescending { it.fecha }

            DatosSortOrder.MAYOR_MONTO -> searched.sortedWith(
                compareByDescending<Movimiento> { it.montoClp }.thenByDescending { it.fecha }
            )

            DatosSortOrder.MENOR_MONTO -> searched.sortedWith(
                compareBy<Movimiento> { it.montoClp }.thenByDescending { it.fecha }
            )
        }
    }
}

@HiltViewModel
class DatosViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    syncStatusRepository: SyncStatusRepository,
    private val syncScheduler: SyncScheduler,
    private val csvExportRepository: CsvExportRepository,
    private val reauthCoordinator: ReauthCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(DatosUiState())
    val uiState: StateFlow<DatosUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val _undoableDeletes = Channel<Movimiento>(capacity = Channel.BUFFERED)
    val undoableDeletes: Flow<Movimiento> = _undoableDeletes.receiveAsFlow()

    private val _exportedCsvFiles = Channel<ExportedCsvFile>(capacity = Channel.BUFFERED)
    val exportedCsvFiles: Flow<ExportedCsvFile> = _exportedCsvFiles.receiveAsFlow()

    private val refreshGate = RefreshGate()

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
        viewModelScope.launch {
            crossTabNavigationRepository.datosFilterRequest.collect { pending ->
                if (pending != null) {
                    val request = crossTabNavigationRepository.consumeDatosFilter()
                    if (request != null) {
                        val reqPeriod = request.month?.trim().orEmpty()
                        val reqYear = reqPeriod.take(4).toIntOrNull()
                        val reqMonth = reqPeriod.takeIf { it.length == 7 && it[4] == '-' }
                        _uiState.update {
                            it.copy(
                                searchQuery = request.searchQuery,
                                selectedYear = reqYear,
                                selectedMonth = reqMonth,
                                selectedPayerEmail = request.payerEmail,
                                selectedFilter = request.filter,
                                sortOrder = DatosSortOrder.RECIENTES
                            )
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    refreshGate.invalidate()
                    _uiState.update { state ->
                        state.copy(
                            syncedMovimientos = emptyList(),
                            integrantes = emptyList(),
                            selectedYear = null,
                            selectedMonth = null,
                            selectedPayerEmail = null,
                            selectedFilter = MovimientoFilter.TODOS,
                            sortOrder = DatosSortOrder.RECIENTES,
                            searchQuery = "",
                            errorMessage = null
                        )
                    }
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(allowInteractiveReauth = false, force = true)
        }
    }

    fun onFilterSelected(filter: MovimientoFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun onYearSelected(year: Int?) {
        _uiState.update { state ->
            val keepMonth = state.selectedMonth?.takeIf {
                year == null || it.startsWith("$year-")
            }
            state.copy(selectedYear = year, selectedMonth = keepMonth)
        }
    }

    fun onMonthSelected(month: String?) {
        _uiState.update { it.copy(selectedMonth = month) }
    }

    fun onPayerSelected(email: String?) {
        _uiState.update { it.copy(selectedPayerEmail = email) }
    }

    fun onSortOrderSelected(order: DatosSortOrder) {
        _uiState.update { it.copy(sortOrder = order) }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearFilters() {
        _uiState.update {
            it.copy(
                selectedYear = null,
                selectedMonth = null,
                selectedPayerEmail = null,
                selectedFilter = MovimientoFilter.TODOS,
                sortOrder = DatosSortOrder.RECIENTES,
                searchQuery = ""
            )
        }
    }

    fun exportFilteredCsv() {
        val snapshot = _uiState.value
        viewModelScope.launch {
            try {
                val exported = csvExportRepository.exportMovimientosCsv(
                    pendingMovimientos = snapshot.filteredPending,
                    syncedMovimientos = snapshot.filteredSynced,
                    periodTag = snapshot.selectedMonth ?: snapshot.selectedYear?.toString(),
                    displayNameFor = snapshot::displayNameFor,
                    recipientDisplayNameFor = snapshot::recipientDisplayNameFor
                )
                _exportedCsvFiles.trySend(exported)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _snackbarMessages.trySend(
                    "No se pudo exportar el CSV: ${e.message ?: "error desconocido"}"
                )
            }
        }
    }

    fun refresh(force: Boolean = true) {
        refreshInternal(allowInteractiveReauth = true, force = force)
    }

    private fun refreshInternal(allowInteractiveReauth: Boolean, force: Boolean) {
        if (!force &&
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

                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )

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
                _snackbarMessages.trySend("Registro pendiente actualizado.")
            } else {
                _snackbarMessages.trySend(
                    "Este registro ya fue sincronizado con Google Sheets. Actualiza la lista para editarlo."
                )
            }
        }
    }

    fun deletePending(movimiento: Movimiento) {
        viewModelScope.launch {
            pendingMovimientoDao.deleteByUuid(movimiento.idUuid)
            _undoableDeletes.trySend(movimiento)
        }
    }

    fun restoreDeletedMovimiento(movimiento: Movimiento) {
        viewModelScope.launch {
            pendingMovimientoDao.insert(PendingMovimientoEntity.fromDomain(movimiento))
            syncScheduler.enqueueSync()
            _snackbarMessages.trySend("Registro restaurado. Sincronización encolada.")
        }
    }

    fun updateSynced(updated: Movimiento) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para guardar el registro.")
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
                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )
                _uiState.update {
                    it.copy(
                        syncedMovimientos = reloaded,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.trySend("Registro actualizado en Google Sheets.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend("No se pudo actualizar el registro: ${e.message}")
            }
        }
    }

    fun deleteSynced(movimiento: Movimiento) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para eliminar el registro.")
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
                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )
                _uiState.update { state ->
                    state.copy(
                        syncedMovimientos = state.syncedMovimientos.filterNot {
                            it.idUuid.equals(movimiento.idUuid, ignoreCase = true)
                        },
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _undoableDeletes.trySend(movimiento)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend("No se pudo eliminar el registro: ${e.message}")
            }
        }
    }
}
