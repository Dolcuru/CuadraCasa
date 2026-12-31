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
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.balances.displayNameFromMap
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.buildTransferRecipientNamesMap
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.components.buildStableMovimientoKeys
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

private data class DatosRemoteState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val hasLoadedOnce: Boolean = false,
    val syncedMovimientos: List<Movimiento> = emptyList(),
    val integrantes: List<Integrante> = emptyList(),
    val expenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
    val incomeCategories: List<String> = Constants.INCOME_CATEGORIES,
    val errorMessage: String? = null
)

private data class DatosFilterState(
    val selectedFilter: MovimientoFilter = MovimientoFilter.TODOS,
    val selectedYear: Int? = null,
    val selectedMonth: String? = null,
    val selectedPayerEmail: String? = null,
    val sortOrder: DatosSortOrder = DatosSortOrder.RECIENTES,
    val searchQuery: String = ""
)

private data class PreparedDatosBase(
    val remote: DatosRemoteState,
    val pendingMovimientos: List<Movimiento>,
    val memberNamesByEmail: Map<String, String>,
    val transferRecipientsByKey: Map<String, String>,
    val dedupedPending: List<Movimiento>,
    val availablePayers: List<Pair<String, String>>
)

data class DatosUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val hasLoadedOnce: Boolean = false,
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
    val errorMessage: String? = null,
    val memberNamesByEmail: Map<String, String> = emptyMap(),
    val transferRecipientsByKey: Map<String, String> = emptyMap(),
    val availableYears: List<Int> = emptyList(),
    val availableMonths: List<String> = emptyList(),
    val availablePayers: List<Pair<String, String>> = emptyList(),
    val filteredPending: List<Movimiento> = emptyList(),
    val filteredSynced: List<Movimiento> = emptyList(),
    val filteredSyncedKeys: List<String> = emptyList(),
    val groupedSyncedByDay: List<DailyMovimientosGroup> = emptyList(),
    val filteredCount: Int = 0,
    val filteredGastosClp: Long = 0L,
    val filteredIngresosClp: Long = 0L,
    val filteredTransferenciasClp: Long = 0L
) {
    fun displayNameFor(emailOrLabel: String): String =
        displayNameFromMap(memberNamesByEmail, emailOrLabel)

    fun recipientDisplayNameFor(movimiento: Movimiento): String? {
        if (movimiento.tipoMovimiento != TipoMovimiento.TRANSFERENCIA) return null
        val key = movimiento.idUuid.ifBlank { movimiento.detalleRepartoJson }
        return transferRecipientsByKey[key]
    }

    val activeFilterCount: Int
        get() = (if (selectedYear != null) 1 else 0) +
            (if (selectedMonth != null) 1 else 0) +
            (if (selectedPayerEmail != null) 1 else 0) +
            (if (selectedFilter != MovimientoFilter.TODOS) 1 else 0) +
            (if (sortOrder != DatosSortOrder.RECIENTES) 1 else 0)

    val hasActiveFilters: Boolean
        get() = activeFilterCount > 0 || searchQuery.isNotBlank()

    internal fun withDerived(): DatosUiState = computeDatosUiState(
        base = prepareDatosBase(
            remote = DatosRemoteState(
                isLoading = isLoading,
                isSaving = isSaving,
                hasLoadedOnce = hasLoadedOnce,
                syncedMovimientos = syncedMovimientos,
                integrantes = integrantes,
                expenseCategories = expenseCategories,
                incomeCategories = incomeCategories,
                errorMessage = errorMessage
            ),
            pendingMovimientos = pendingMovimientos
        ),
        filter = DatosFilterState(
            selectedFilter = selectedFilter,
            selectedYear = selectedYear,
            selectedMonth = selectedMonth,
            selectedPayerEmail = selectedPayerEmail,
            sortOrder = sortOrder,
            searchQuery = searchQuery
        )
    )
}

private fun prepareDatosBase(
    remote: DatosRemoteState,
    pendingMovimientos: List<Movimiento>
): PreparedDatosBase {
    val memberNamesByEmail = remote.integrantes.associate {
        it.email.trim().lowercase(Locale.ROOT) to it.displayName
    }
    fun displayNameFor(emailOrLabel: String): String =
        displayNameFromMap(memberNamesByEmail, emailOrLabel)
    val syncedUuidSet = HashSet<String>(remote.syncedMovimientos.size)
    remote.syncedMovimientos.forEach { mov ->
        val key = mov.idUuid.trim().lowercase(Locale.ROOT)
        if (key.isNotBlank()) syncedUuidSet.add(key)
    }
    val dedupedPending = pendingMovimientos.filterNot { mov ->
        val key = mov.idUuid.trim().lowercase(Locale.ROOT)
        key.isNotBlank() && key in syncedUuidSet
    }
    val transferRecipientsByKey = buildTransferRecipientNamesMap(
        movimientos = dedupedPending + remote.syncedMovimientos,
        displayNameFor = ::displayNameFor
    )
    val payersByKey = LinkedHashMap<String, Pair<String, String>>()
    remote.integrantes.forEach { member ->
        val key = member.email.trim().lowercase(Locale.ROOT)
        if (key.isNotBlank() && !payersByKey.containsKey(key)) {
            payersByKey[key] = member.email.trim() to member.displayName
        }
    }
    val registerPayer: (Movimiento) -> Unit = { mov ->
        val email = mov.pagadoPor.trim()
        val key = email.lowercase(Locale.ROOT)
        if (key.isNotBlank() && !payersByKey.containsKey(key)) {
            payersByKey[key] = email to displayNameFor(email)
        }
    }
    dedupedPending.forEach(registerPayer)
    remote.syncedMovimientos.forEach(registerPayer)
    return PreparedDatosBase(
        remote = remote,
        pendingMovimientos = pendingMovimientos,
        memberNamesByEmail = memberNamesByEmail,
        transferRecipientsByKey = transferRecipientsByKey,
        dedupedPending = dedupedPending,
        availablePayers = payersByKey.values.toList()
    )
}

private fun computeDatosUiState(base: PreparedDatosBase, filter: DatosFilterState): DatosUiState {
    val yearPrefix = filter.selectedYear?.let { "$it-" }
    val years = HashSet<Int>()
    val months = HashSet<String>()
    val collectPeriod: (Movimiento) -> Unit = { mov ->
        mov.mesAnio.take(4).toIntOrNull()?.let { years.add(it) }
        if (mov.mesAnio.isNotBlank() &&
            (yearPrefix == null || mov.mesAnio.startsWith(yearPrefix))
        ) {
            months.add(mov.mesAnio)
        }
    }
    base.dedupedPending.forEach(collectPeriod)
    base.remote.syncedMovimientos.forEach(collectPeriod)
    filter.selectedYear?.let { years.add(it) }
    filter.selectedMonth?.takeIf {
        it.isNotBlank() && (yearPrefix == null || it.startsWith(yearPrefix))
    }?.let { months.add(it) }

    val filteredPending = applyDatosFilters(
        source = base.dedupedPending,
        filter = filter,
        memberNamesByEmail = base.memberNamesByEmail,
        transferRecipientsByKey = base.transferRecipientsByKey
    )
    val filteredSynced = applyDatosFilters(
        source = base.remote.syncedMovimientos,
        filter = filter,
        memberNamesByEmail = base.memberNamesByEmail,
        transferRecipientsByKey = base.transferRecipientsByKey
    )
    val filteredSyncedKeys = buildStableMovimientoKeys(filteredSynced, prefix = "synced_")
    val groupedSyncedByDay = if (filter.sortOrder == DatosSortOrder.RECIENTES) {
        groupMovimientosByDay(filteredSynced, filteredSyncedKeys)
    } else {
        emptyList()
    }

    var gastosClp = 0L
    var ingresosClp = 0L
    var transferenciasClp = 0L
    val accumulate: (Movimiento) -> Unit = { mov ->
        when (mov.tipoMovimiento) {
            TipoMovimiento.GASTO -> gastosClp += mov.montoClp
            TipoMovimiento.INGRESO -> ingresosClp += mov.montoClp
            TipoMovimiento.TRANSFERENCIA -> transferenciasClp += mov.montoClp
        }
    }
    filteredPending.forEach(accumulate)
    filteredSynced.forEach(accumulate)

    return DatosUiState(
        isLoading = base.remote.isLoading,
        isSaving = base.remote.isSaving,
        hasLoadedOnce = base.remote.hasLoadedOnce,
        pendingMovimientos = base.pendingMovimientos,
        syncedMovimientos = base.remote.syncedMovimientos,
        integrantes = base.remote.integrantes,
        expenseCategories = base.remote.expenseCategories,
        incomeCategories = base.remote.incomeCategories,
        selectedFilter = filter.selectedFilter,
        selectedYear = filter.selectedYear,
        selectedMonth = filter.selectedMonth,
        selectedPayerEmail = filter.selectedPayerEmail,
        sortOrder = filter.sortOrder,
        searchQuery = filter.searchQuery,
        errorMessage = base.remote.errorMessage,
        memberNamesByEmail = base.memberNamesByEmail,
        transferRecipientsByKey = base.transferRecipientsByKey,
        availableYears = years.sortedDescending(),
        availableMonths = months.sortedDescending(),
        availablePayers = base.availablePayers,
        filteredPending = filteredPending,
        filteredSynced = filteredSynced,
        filteredSyncedKeys = filteredSyncedKeys,
        groupedSyncedByDay = groupedSyncedByDay,
        filteredCount = filteredPending.size + filteredSynced.size,
        filteredGastosClp = gastosClp,
        filteredIngresosClp = ingresosClp,
        filteredTransferenciasClp = transferenciasClp
    )
}

private fun applyDatosFilters(
    source: List<Movimiento>,
    filter: DatosFilterState,
    memberNamesByEmail: Map<String, String>,
    transferRecipientsByKey: Map<String, String>
): List<Movimiento> {
    val yearPrefix = filter.selectedYear?.let { "$it-" }
    val month = filter.selectedMonth?.takeIf { it.isNotBlank() }
    val payer = filter.selectedPayerEmail?.takeIf { it.isNotBlank() }
    val requiredTipo = when (filter.selectedFilter) {
        MovimientoFilter.TODOS -> null
        MovimientoFilter.GASTOS -> TipoMovimiento.GASTO
        MovimientoFilter.INGRESOS -> TipoMovimiento.INGRESO
        MovimientoFilter.TRANSFERENCIAS -> TipoMovimiento.TRANSFERENCIA
    }
    val query = filter.searchQuery.trim().lowercase(Locale.ROOT)
    val filtered = source.filter { m ->
        if (yearPrefix != null && !m.mesAnio.startsWith(yearPrefix)) return@filter false
        if (month != null && m.mesAnio != month) return@filter false
        if (payer != null && !m.pagadoPor.equals(payer, ignoreCase = true)) return@filter false
        if (requiredTipo != null && m.tipoMovimiento != requiredTipo) return@filter false
        if (query.isNotEmpty()) {
            val payerKey = m.pagadoPor.trim().lowercase(Locale.ROOT)
            val payerName = memberNamesByEmail[payerKey]?.takeIf { it.isNotBlank() } ?: m.pagadoPor
            val recipientName = if (m.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
                val key = m.idUuid.ifBlank { m.detalleRepartoJson }
                transferRecipientsByKey[key].orEmpty()
            } else {
                ""
            }
            val matches = m.descripcion.lowercase(Locale.ROOT).contains(query) ||
                m.categoria.lowercase(Locale.ROOT).contains(query) ||
                m.fecha.lowercase(Locale.ROOT).contains(query) ||
                payerKey.contains(query) ||
                payerName.lowercase(Locale.ROOT).contains(query) ||
                recipientName.lowercase(Locale.ROOT).contains(query)
            if (!matches) return@filter false
        }
        true
    }
    return when (filter.sortOrder) {
        DatosSortOrder.RECIENTES -> filtered.sortedByDescending { it.fecha }

        DatosSortOrder.MAYOR_MONTO -> filtered.sortedWith(
            compareByDescending<Movimiento> { it.montoClp }.thenByDescending { it.fecha }
        )

        DatosSortOrder.MENOR_MONTO -> filtered.sortedWith(
            compareBy<Movimiento> { it.montoClp }.thenByDescending { it.fecha }
        )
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
    private val reauthCoordinator: ReauthCoordinator,
    @param:DefaultDispatcher
    private val defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) : ViewModel() {

    private val remoteState = MutableStateFlow(DatosRemoteState())
    private val filterState = MutableStateFlow(DatosFilterState())
    private val pendingMovimientosFlow = pendingMovimientoDao
        .observePending()
        .map { entities -> entities.map { it.toDomain() } }

    private val preparedBaseFlow = combine(
        remoteState,
        pendingMovimientosFlow
    ) { remote, pending ->
        prepareDatosBase(remote, pending)
    }.flowOn(defaultDispatcher)

    val uiState: StateFlow<DatosUiState> = combine(
        preparedBaseFlow,
        filterState
    ) { base, filter ->
        computeDatosUiState(base, filter)
    }
        .flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = DatosUiState()
        )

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
                remoteState.update { state ->
                    if (state.integrantes.isEmpty()) {
                        state.copy(integrantes = cachedMembers)
                    } else {
                        state
                    }
                }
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
                        filterState.update {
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
                    remoteState.update { state ->
                        state.copy(
                            hasLoadedOnce = false,
                            syncedMovimientos = emptyList(),
                            integrantes = emptyList(),
                            errorMessage = null
                        )
                    }
                    filterState.value = DatosFilterState()
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(allowInteractiveReauth = false, force = true)
        }
    }

    fun onFilterSelected(filter: MovimientoFilter) {
        filterState.update { it.copy(selectedFilter = filter) }
    }

    fun onYearSelected(year: Int?) {
        filterState.update { state ->
            val keepMonth = state.selectedMonth?.takeIf {
                year == null || it.startsWith("$year-")
            }
            state.copy(selectedYear = year, selectedMonth = keepMonth)
        }
    }

    fun onMonthSelected(month: String?) {
        filterState.update { it.copy(selectedMonth = month) }
    }

    fun onPayerSelected(email: String?) {
        filterState.update { it.copy(selectedPayerEmail = email) }
    }

    fun onSortOrderSelected(order: DatosSortOrder) {
        filterState.update { it.copy(sortOrder = order) }
    }

    fun onSearchQueryChanged(query: String) {
        filterState.update { it.copy(searchQuery = query) }
    }

    fun clearFilters() {
        filterState.value = DatosFilterState()
    }

    fun exportFilteredCsv() {
        val snapshot = uiState.value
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
                    formatUserFacingError(e, "No se pudo exportar el CSV.")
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
            onBeforeRetryOrExpire = { remoteState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                remoteState.update {
                    it.copy(
                        hasLoadedOnce = true,
                        errorMessage = "Sesión expirada. Reautoriza para ver los registros."
                    )
                }
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                remoteState.update { it.copy(isLoading = false, hasLoadedOnce = true) }
                return@launchWithReauthRetry
            }
            remoteState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val (movimientos, integrantes, categories) = coroutineScope {
                    val movsDeferred = async(defaultDispatcher) {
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

                remoteState.update { state ->
                    state.copy(
                        isLoading = false,
                        hasLoadedOnce = true,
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
                remoteState.update {
                    it.copy(
                        isLoading = false,
                        hasLoadedOnce = true,
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "No se pudieron cargar los registros."
                        )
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
            val deletedRows = pendingMovimientoDao.deleteByUuid(movimiento.idUuid)
            if (deletedRows > 0) {
                _undoableDeletes.trySend(movimiento)
            } else {
                _snackbarMessages.trySend(
                    "Este registro ya fue sincronizado con Google Sheets. " +
                        "Actualiza la lista para eliminarlo."
                )
            }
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
        if (remoteState.value.isSaving) return
        remoteState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { remoteState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para guardar el registro.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                remoteState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            remoteState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val reloaded = sheetsRepository.withWriteLock {
                    sheetsRepository.updateMovimiento(spreadsheetId, updated)
                    val fetched = sheetsRepository.getMovimientos(spreadsheetId)
                    withContext(defaultDispatcher) {
                        fetched.sortedByDescending { it.fecha }
                    }
                }
                syncScheduler.enqueueSync()
                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )
                remoteState.update {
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
                remoteState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo actualizar el registro.")
                )
            }
        }
    }

    fun deleteSynced(movimiento: Movimiento) {
        if (remoteState.value.isSaving) return
        remoteState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { remoteState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para eliminar el registro.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                remoteState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            remoteState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                sheetsRepository.withWriteLock {
                    sheetsRepository.deleteMovimiento(spreadsheetId, movimiento.idUuid)
                }
                syncScheduler.enqueueSync()
                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )
                remoteState.update { state ->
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
                remoteState.update { it.copy(isSaving = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo eliminar el registro.")
                )
            }
        }
    }
}
