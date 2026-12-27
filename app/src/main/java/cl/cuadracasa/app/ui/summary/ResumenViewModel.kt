package cl.cuadracasa.app.ui.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.ResumenFamiliarData
import cl.cuadracasa.app.domain.logic.ResumenMensual
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.navigation.TopBarMonthOption
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ResumenRemoteState(
    val sheetMovimientos: List<Movimiento> = emptyList(),
    val presupuestoByMonth: Map<String, List<PresupuestoItem>> = emptyMap(),
    val integrantes: List<Integrante> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

private data class ResumenPeriodSelection(
    val selectedYear: Int? = null,
    val selectedMonth: String = DateTimeUtils.currentMonthSantiago(),
    val wholeYear: Boolean = false
)

data class ResumenUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val data: ResumenFamiliarData = ResumenCalculator.calcular(
        movimientos = emptyList(),
        presupuestoMesActual = emptyList(),
        integrantes = emptyList()
    ),
    val selectedMonth: String = DateTimeUtils.currentMonthSantiago(),
    val selectedMonthDetail: ResumenMensual? = null
)

@HiltViewModel
class ResumenViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    pendingMovimientoDao: PendingMovimientoDao,
    syncStatusRepository: SyncStatusRepository,
    private val topBarStateRepository: TopBarStateRepository,
    private val reauthCoordinator: ReauthCoordinator,
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) : ViewModel() {

    private val remoteState = MutableStateFlow(ResumenRemoteState())
    private val periodSelection = MutableStateFlow(ResumenPeriodSelection())

    private val refreshGate = RefreshGate()
    private var userPickedPeriod: Boolean = false
    private var selectLast12MonthsJob: Job? = null

    private val pendingMovimientosState: StateFlow<List<Movimiento>> = pendingMovimientoDao
        .observePending()
        .map { entities -> entities.map(PendingMovimientoEntity::toDomain) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val uiState: StateFlow<ResumenUiState> = combine(
        remoteState,
        pendingMovimientosState,
        periodSelection
    ) { remote, pendingMovimientos, selection ->
        val mergedMovimientos = ResumenCalculator.mergeMovimientos(
            sheetMovimientos = remote.sheetMovimientos,
            pendingMovimientos = pendingMovimientos
        )

        val effectiveYear = selection.selectedYear
        val effectiveWholeYear = effectiveYear != null && selection.wholeYear
        val monthForBudget = if (effectiveWholeYear) "" else selection.selectedMonth
        val budgetForMonth = remote.presupuestoByMonth[monthForBudget].orEmpty()

        val resumenData = ResumenCalculator.calcular(
            movimientos = mergedMovimientos,
            presupuestoMesActual = budgetForMonth,
            integrantes = remote.integrantes,
            selectedYear = effectiveYear,
            selectedMonth = if (effectiveWholeYear) null else selection.selectedMonth,
            wholeYear = effectiveWholeYear
        )

        val selectedDetail = if (resumenData.isWholeYear) {
            ResumenMensual(
                mesAnio = resumenData.currentMonth,
                shortLabel = resumenData.selectedYear?.toString().orEmpty(),
                fullLabel = resumenData.currentMonthLabel,
                ingresosClp = resumenData.ingresosMesClp,
                gastosClp = resumenData.gastosMesClp
            )
        } else {
            resumenData.historial12Meses
                .firstOrNull { it.mesAnio == resumenData.currentMonth }
                ?: resumenData.historial12Meses.lastOrNull()
        }

        ResumenUiState(
            isLoading = remote.isLoading,
            errorMessage = remote.errorMessage,
            data = resumenData,
            selectedMonth = resumenData.currentMonth,
            selectedMonthDetail = selectedDetail
        )
    }.flowOn(defaultDispatcher)
        .onEach { state ->
            topBarStateRepository.updateFromResumen(
                currentMonthLabel = state.data.currentMonthLabel,
                monthlyExpenseClp = state.data.gastosMesClp,
                availableMonths = state.data.historial12Meses.map { m ->
                    TopBarMonthOption(
                        mesAnio = m.mesAnio,
                        shortLabel = m.shortLabel,
                        fullLabel = m.fullLabel
                    )
                },
                selectedResumenMonth = state.selectedMonth
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ResumenUiState()
        )

    init {
        viewModelScope.launch {
            topBarStateRepository.metrics
                .map { it.selectedResumenMonth }
                .distinctUntilChanged()
                .collect { month ->
                    if (month.length == 7) {
                        var changed = false
                        periodSelection.update { current ->
                            if (current.wholeYear || current.selectedMonth != month) {
                                changed = true
                                current.copy(
                                    selectedMonth = month,
                                    wholeYear = false
                                )
                            } else {
                                current
                            }
                        }
                        if (changed) {
                            userPickedPeriod = true
                        }
                    }
                }
        }
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    selectLast12MonthsJob?.cancel()
                    userPickedPeriod = false
                    refreshGate.invalidate()
                    periodSelection.value = ResumenPeriodSelection()
                    remoteState.value = ResumenRemoteState()
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(allowInteractiveReauth = false, force = true)
        }
    }

    fun onSelectLast12Months() {
        userPickedPeriod = true
        selectLast12MonthsJob?.cancel()
        val sheetMovimientos = remoteState.value.sheetMovimientos
        val pendingMovimientos = pendingMovimientosState.value
        selectLast12MonthsJob = viewModelScope.launch {
            val currentMonth = DateTimeUtils.currentMonthSantiago()
            val targetMonth = withContext(defaultDispatcher) {
                val movs = ResumenCalculator.mergeMovimientos(
                    sheetMovimientos = sheetMovimientos,
                    pendingMovimientos = pendingMovimientos
                )
                val base = ResumenCalculator.calcular(
                    movimientos = movs,
                    presupuestoMesActual = emptyList(),
                    integrantes = emptyList()
                )
                if (base.ingresosMesClp > 0L || base.gastosMesClp > 0L) {
                    currentMonth
                } else {
                    ResumenCalculator.mostRecentActiveMonth(
                        movimientos = movs,
                        windowMonths = base.historial12Meses.map { it.mesAnio }
                    ) ?: currentMonth
                }
            }
            periodSelection.value = ResumenPeriodSelection(
                selectedYear = null,
                selectedMonth = targetMonth,
                wholeYear = false
            )
            topBarStateRepository.selectResumenMonth(targetMonth)
        }
    }

    fun onSelectYear(year: Int) {
        selectLast12MonthsJob?.cancel()
        userPickedPeriod = true
        periodSelection.value = ResumenPeriodSelection(
            selectedYear = year,
            selectedMonth = "$year-12",
            wholeYear = true
        )
        topBarStateRepository.selectResumenMonth(year.toString())
    }

    fun onSelectWholeYear() {
        selectLast12MonthsJob?.cancel()
        var resolvedYear: Int? = null
        periodSelection.update { current ->
            val year = current.selectedYear ?: return@update current
            resolvedYear = year
            current.copy(wholeYear = true)
        }
        val year = resolvedYear ?: return
        userPickedPeriod = true
        topBarStateRepository.selectResumenMonth(year.toString())
    }

    fun onMonthSelected(mesAnio: String) {
        selectLast12MonthsJob?.cancel()
        userPickedPeriod = true
        periodSelection.update {
            it.copy(selectedMonth = mesAnio, wholeYear = false)
        }
        topBarStateRepository.selectResumenMonth(mesAnio)
    }

    fun refresh(force: Boolean = true) {
        refreshInternal(allowInteractiveReauth = true, force = force)
    }

    private fun refreshInternal(allowInteractiveReauth: Boolean, force: Boolean) {
        if (!userPickedPeriod) {
            val currentMonth = DateTimeUtils.currentMonthSantiago()
            if (periodSelection.value.selectedMonth != currentMonth &&
                periodSelection.value.selectedYear == null
            ) {
                periodSelection.update { it.copy(selectedMonth = currentMonth) }
            }
        }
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
                        errorMessage = "Sesión expirada. Reautoriza para actualizar el resumen."
                    )
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            remoteState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val (movimientos, presupuestoResult, integrantes) = coroutineScope {
                    val movsDeferred = async { sheetsRepository.getMovimientos(spreadsheetId) }
                    val presupuestoDeferred = async {
                        sheetsRepository.loadPresupuesto(spreadsheetId)
                    }
                    val configDeferred = async {
                        householdConfigRepository.getConfiguracion(spreadsheetId)
                    }
                    Triple(
                        movsDeferred.await(),
                        presupuestoDeferred.await(),
                        configDeferred.await()
                    )
                }

                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )

                // Si el usuario aún no eligió período y el mes calendario actual está en $0,
                // enfocar automáticamente el mes más reciente con actividad en los últimos 12 meses
                if (!userPickedPeriod && periodSelection.value.selectedYear == null) {
                    val currentMonth = DateTimeUtils.currentMonthSantiago()
                    val pendingSnapshot = pendingMovimientosState.value
                    val latestActive = withContext(defaultDispatcher) {
                        val mergedForFocus = ResumenCalculator.mergeMovimientos(
                            sheetMovimientos = movimientos,
                            pendingMovimientos = pendingSnapshot
                        )
                        val preview = ResumenCalculator.calcular(
                            movimientos = mergedForFocus,
                            presupuestoMesActual = emptyList(),
                            integrantes = emptyList()
                        )
                        if (preview.ingresosMesClp == 0L && preview.gastosMesClp == 0L) {
                            ResumenCalculator.mostRecentActiveMonth(
                                movimientos = mergedForFocus,
                                windowMonths = preview.historial12Meses.map { it.mesAnio }
                            )
                        } else {
                            null
                        }
                    }
                    if (!userPickedPeriod &&
                        periodSelection.value.selectedYear == null &&
                        latestActive != null &&
                        latestActive != currentMonth
                    ) {
                        periodSelection.update {
                            it.copy(selectedMonth = latestActive, wholeYear = false)
                        }
                    }
                }

                remoteState.update {
                    it.copy(
                        sheetMovimientos = movimientos,
                        presupuestoByMonth = presupuestoResult.itemsByMonth,
                        integrantes = integrantes,
                        isLoading = false,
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
                        errorMessage =
                            e.message ?: "No se pudieron cargar los datos de Google Sheets."
                    )
                }
            }
        }
    }
}
