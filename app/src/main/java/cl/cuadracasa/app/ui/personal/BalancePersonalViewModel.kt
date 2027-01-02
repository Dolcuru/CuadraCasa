package cl.cuadracasa.app.ui.personal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.PersonalBalanceCalculator
import cl.cuadracasa.app.domain.logic.PersonalBalanceData
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.ResumenMensual
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CategoryMetricMode(val label: String) {
    PAGADO("Lo pagado"),
    GASTO_REAL("Gasto real")
}

private data class PersonalBalanceRemoteState(
    val sheetMovimientos: List<Movimiento> = emptyList(),
    val integrantes: List<Integrante> = emptyList(),
    val loggedInUserEmail: String = "",
    val isLoading: Boolean = false,
    val hasLoadedOnce: Boolean = false,
    val errorMessage: String? = null
)

private data class PersonalBalanceSelection(
    val personEmail: String? = null,
    val selectedYear: Int? = null,
    val selectedMonth: String? = null,
    val wholeYear: Boolean = true,
    val categoryMode: CategoryMetricMode = CategoryMetricMode.PAGADO
)

data class BalancePersonalUiState(
    val isLoading: Boolean = false,
    val hasLoadedOnce: Boolean = false,
    val errorMessage: String? = null,
    val members: List<Integrante> = emptyList(),
    val data: PersonalBalanceData = PersonalBalanceCalculator.calcular(
        movimientos = emptyList(),
        integrantes = emptyList(),
        personEmail = ""
    ),
    val selectedMonthDetail: ResumenMensual? = null,
    val categoryMode: CategoryMetricMode = CategoryMetricMode.PAGADO
)

@HiltViewModel
class BalancePersonalViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    pendingMovimientosRepository: PendingMovimientosRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    syncStatusRepository: SyncStatusRepository,
    private val reauthCoordinator: ReauthCoordinator,
    @DefaultDispatcher defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) : ViewModel() {

    private val remoteState = MutableStateFlow(PersonalBalanceRemoteState())
    private val selectionState = MutableStateFlow(PersonalBalanceSelection())
    private val refreshGate = RefreshGate()
    private var activeRefreshJob: Job? = null

    val uiState: StateFlow<BalancePersonalUiState> = combine(
        remoteState,
        pendingMovimientosRepository.observePending(),
        selectionState
    ) { remote, pendingMovimientos, selection ->
        val mergedMovimientos = ResumenCalculator.mergeMovimientos(
            sheetMovimientos = remote.sheetMovimientos,
            pendingMovimientos = pendingMovimientos
        )
        val members = PersonalBalanceCalculator.resolveMembers(
            integrantes = remote.integrantes,
            movimientos = mergedMovimientos
        )

        val resolvedEmail = selection.personEmail
            ?.takeIf { email ->
                members.any { it.email.equals(email, ignoreCase = true) }
            }
            ?: remote.loggedInUserEmail.takeIf { email ->
                email.isNotBlank() && members.any { it.email.equals(email, ignoreCase = true) }
            }
            ?: members.firstOrNull()?.email
            ?: remote.loggedInUserEmail

        val availableYears = PersonalBalanceCalculator.availableYearsForPerson(
            movimientos = mergedMovimientos,
            personEmail = resolvedEmail
        )
        val effectiveYear = selection.selectedYear
            ?.takeIf { availableYears.isEmpty() || it in availableYears }
            ?: availableYears.firstOrNull()

        val data = PersonalBalanceCalculator.calcular(
            movimientos = mergedMovimientos,
            integrantes = members,
            personEmail = resolvedEmail,
            selectedYear = effectiveYear,
            selectedMonth = if (selection.wholeYear) null else selection.selectedMonth,
            wholeYear = selection.wholeYear
        )

        val selectedDetail = if (data.isWholeYear) {
            ResumenMensual(
                mesAnio = data.periodKey,
                shortLabel = data.selectedYear.toString(),
                fullLabel = data.periodLabel,
                ingresosClp = data.totalEntradasClp,
                gastosClp = data.totalSalidasClp
            )
        } else {
            data.historialAnual.firstOrNull { it.mesAnio == data.selectedMonth }
        }

        BalancePersonalUiState(
            isLoading = remote.isLoading,
            hasLoadedOnce = remote.hasLoadedOnce,
            errorMessage = remote.errorMessage,
            members = members,
            data = data,
            selectedMonthDetail = selectedDetail,
            categoryMode = selection.categoryMode
        )
    }.flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BalancePersonalUiState()
        )

    init {
        viewModelScope.launch {
            val cachedMembers = preferencesRepository.getCachedMembers()
            val userEmail = preferencesRepository.getUserEmail()?.trim().orEmpty()
            remoteState.update { state ->
                state.copy(
                    integrantes = if (state.integrantes.isEmpty()) {
                        cachedMembers
                    } else {
                        state.integrantes
                    },
                    loggedInUserEmail = userEmail
                )
            }
        }
        viewModelScope.launch {
            crossTabNavigationRepository.personalBalanceMemberRequest.collect { pending ->
                if (pending != null) {
                    val requestedEmail = crossTabNavigationRepository.consumePersonalBalanceMember()
                    if (!requestedEmail.isNullOrBlank()) {
                        selectionState.update {
                            it.copy(
                                personEmail = requestedEmail,
                                selectedMonth = null,
                                wholeYear = true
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
                    activeRefreshJob?.cancel()
                    refreshGate.invalidate()
                    remoteState.update { current ->
                        PersonalBalanceRemoteState(
                            loggedInUserEmail = current.loggedInUserEmail
                        )
                    }
                    selectionState.value = PersonalBalanceSelection()
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(allowInteractiveReauth = false, force = true)
        }
    }

    fun onSelectPerson(email: String) {
        selectionState.update {
            it.copy(
                personEmail = email.trim(),
                selectedMonth = null,
                wholeYear = true
            )
        }
    }

    fun onSelectYear(year: Int) {
        selectionState.update {
            it.copy(
                selectedYear = year,
                selectedMonth = null,
                wholeYear = true
            )
        }
    }

    fun onSelectWholeYear() {
        selectionState.update {
            it.copy(
                selectedMonth = null,
                wholeYear = true
            )
        }
    }

    fun onSelectMonth(mesAnio: String) {
        val year = mesAnio.take(4).toIntOrNull()
        selectionState.update {
            it.copy(
                selectedYear = year ?: it.selectedYear,
                selectedMonth = mesAnio,
                wholeYear = false
            )
        }
    }

    fun onSelectCategoryMode(mode: CategoryMetricMode) {
        selectionState.update { it.copy(categoryMode = mode) }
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
        activeRefreshJob?.cancel()
        activeRefreshJob = viewModelScope.launchWithReauthRetry(
            reauthCoordinator = if (allowInteractiveReauth) reauthCoordinator else null,
            onBeforeRetryOrExpire = { remoteState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                remoteState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Sesión expirada. Reautoriza para actualizar tu balance."
                    )
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            remoteState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val userEmail = preferencesRepository.getUserEmail()?.trim().orEmpty()
                val (movimientos, integrantes) = coroutineScope {
                    val movsDeferred = async { sheetsRepository.getMovimientos(spreadsheetId) }
                    val configDeferred = async {
                        runCatchingNonFatal {
                            householdConfigRepository.getConfiguracion(spreadsheetId)
                        }
                    }
                    movsDeferred.await() to configDeferred.await()
                }
                val resolvedIntegrantes = integrantes?.takeIf { it.isNotEmpty() }
                    ?: preferencesRepository.getCachedMembers()

                if (preferencesRepository.getSpreadsheetId() != spreadsheetId) {
                    return@launchWithReauthRetry
                }

                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )

                remoteState.update {
                    it.copy(
                        sheetMovimientos = movimientos,
                        integrantes = resolvedIntegrantes,
                        loggedInUserEmail = userEmail.ifBlank { it.loggedInUserEmail },
                        isLoading = false,
                        hasLoadedOnce = true,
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
                            fallback = "No se pudo cargar el balance personal desde Sheets."
                        )
                    )
                }
            }
        }
    }
}
