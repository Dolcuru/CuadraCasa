package cl.cuadracasa.app.ui.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.ResumenFamiliarData
import cl.cuadracasa.app.domain.logic.ResumenMensual
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.navigation.TopBarMonthOption
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class ResumenRemoteState(
    val sheetMovimientos: List<Movimiento> = emptyList(),
    val presupuestoMesActual: List<PresupuestoItem> = emptyList(),
    val integrantes: List<Integrante> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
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
    private val topBarStateRepository: TopBarStateRepository
) : ViewModel() {

    private val remoteState = MutableStateFlow(ResumenRemoteState())
    private val selectedMonth = MutableStateFlow(DateTimeUtils.currentMonthSantiago())

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
    private var lastDataVersion: Long = -1L
    private var userPickedMonth: Boolean = false

    private val resumenBaseFlow = combine(
        remoteState,
        pendingMovimientoDao.observePending()
    ) { remote, pendingEntities ->
        val pendingMovimientos = pendingEntities.map { it.toDomain() }
        val mergedMovimientos = ResumenCalculator.mergeMovimientos(
            sheetMovimientos = remote.sheetMovimientos,
            pendingMovimientos = pendingMovimientos
        )
        val resumenData = ResumenCalculator.calcular(
            movimientos = mergedMovimientos,
            presupuestoMesActual = remote.presupuestoMesActual,
            integrantes = remote.integrantes
        )
        Triple(remote.isLoading, remote.errorMessage, resumenData)
    }

    val uiState: StateFlow<ResumenUiState> = combine(
        resumenBaseFlow,
        selectedMonth
    ) { (isLoading, errorMessage, resumenData), currentSelectedMonth ->
        val effectiveSelectedMonth = if (resumenData.historial12Meses.any {
                it.mesAnio == currentSelectedMonth
            }
        ) {
            currentSelectedMonth
        } else {
            resumenData.currentMonth
        }
        val selectedDetail = resumenData.historial12Meses
            .firstOrNull { it.mesAnio == effectiveSelectedMonth }
            ?: resumenData.historial12Meses.lastOrNull()

        ResumenUiState(
            isLoading = isLoading,
            errorMessage = errorMessage,
            data = resumenData,
            selectedMonth = effectiveSelectedMonth,
            selectedMonthDetail = selectedDetail
        )
    }.onEach { state ->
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
                    if (selectedMonth.value != month) {
                        userPickedMonth = true
                        selectedMonth.value = month
                    }
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(onRequireReauth = null, force = true)
        }
    }

    fun onMonthSelected(mesAnio: String) {
        userPickedMonth = true
        selectedMonth.value = mesAnio
        topBarStateRepository.selectResumenMonth(mesAnio)
    }

    fun refresh(onRequireReauth: (onAuthorized: () -> Unit) -> Unit, force: Boolean = true) {
        refreshInternal(onRequireReauth = onRequireReauth, force = force)
    }

    private fun refreshInternal(
        onRequireReauth: ((onAuthorized: () -> Unit) -> Unit)?,
        force: Boolean
    ) {
        if (!userPickedMonth) {
            val currentMonth = DateTimeUtils.currentMonthSantiago()
            if (selectedMonth.value != currentMonth) {
                selectedMonth.value = currentMonth
            }
        }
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
                val (movimientos, presupuestoItems, integrantes) = coroutineScope {
                    val movsDeferred = async { sheetsRepository.getMovimientos(spreadsheetId) }
                    val presupuestoDeferred = async {
                        sheetsRepository.loadPresupuesto(spreadsheetId).currentMonthItems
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

                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                lastDataVersion = sheetsRepository.dataVersion

                remoteState.update {
                    it.copy(
                        sheetMovimientos = movimientos,
                        presupuestoMesActual = presupuestoItems,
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
