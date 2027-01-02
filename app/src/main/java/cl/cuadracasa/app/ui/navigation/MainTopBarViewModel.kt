package cl.cuadracasa.app.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.widget.CuadraCasaWidgetSnapshot
import cl.cuadracasa.app.widget.CuadraCasaWidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainTopBarUiState(
    val metrics: TopBarLiveMetrics = TopBarLiveMetrics(),
    val usdRate: Double? = null,
    val isRefreshingUsd: Boolean = false,
    val activeHouseholdName: String? = null,
    val hasMultipleHouseholds: Boolean = false,
    val layoutConfig: AppLayoutConfig = AppLayoutConfig.Default
)

@HiltViewModel
class MainTopBarViewModel @Inject constructor(
    private val topBarStateRepository: TopBarStateRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val mindicadorClient: MindicadorClient,
    private val sheetsRepository: SheetsRepository,
    private val preferencesRepository: PreferencesRepository,
    private val widgetUpdater: CuadraCasaWidgetUpdater,
    syncStatusRepository: SyncStatusRepository
) : ViewModel() {

    private val usdRate = MutableStateFlow<Double?>(null)
    private val isRefreshingUsd = MutableStateFlow(false)
    private var activeBalanceJob: Job? = null

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    val uiState: StateFlow<MainTopBarUiState> = combine(
        combine(
            topBarStateRepository.metrics,
            usdRate,
            isRefreshingUsd,
            preferencesRepository.activeHouseholdFlow,
            preferencesRepository.savedHouseholdsFlow
        ) { metrics, currentUsdRate, refreshingUsd, activeHousehold, savedHouseholds ->
            MainTopBarUiState(
                metrics = metrics,
                usdRate = currentUsdRate,
                isRefreshingUsd = refreshingUsd,
                activeHouseholdName = activeHousehold?.nombre,
                hasMultipleHouseholds = savedHouseholds.size > 1
            )
        },
        preferencesRepository.layoutConfigFlow
    ) { base, layoutConfig ->
        base.copy(layoutConfig = layoutConfig)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainTopBarUiState()
    )

    init {
        loadInitialData()
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshUserBalanceSilently()
        }
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect { spreadsheetId ->
                    activeBalanceJob?.cancel()
                    topBarStateRepository.updateUserBalance(null)
                    widgetUpdater.clearSnapshot()
                    if (!spreadsheetId.isNullOrBlank()) {
                        refreshUserBalanceSilently()
                    }
                }
        }
        viewModelScope.launch {
            combine(
                topBarStateRepository.metrics,
                preferencesRepository.activeHouseholdFlow
            ) { metrics, activeHousehold ->
                CuadraCasaWidgetSnapshot(
                    userBalanceClp = metrics.userNetBalanceClp,
                    monthlyExpenseClp = metrics.monthlyExpenseClp,
                    monthLabel = metrics.currentMonthLabel,
                    householdName = activeHousehold?.nombre.orEmpty()
                )
            }
                .distinctUntilChanged()
                .collect { snapshot ->
                    if (snapshot.userBalanceClp != null || snapshot.monthlyExpenseClp != null) {
                        widgetUpdater.updateSnapshot(snapshot)
                    }
                }
        }
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            val result = try {
                mindicadorClient.getUsdToClpRate(forceRefresh = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result?.rate != null) {
                usdRate.value = result.rate
            }
        }
        refreshUserBalanceSilently()
    }

    fun refreshUsdRate(forceRefresh: Boolean = true) {
        if (isRefreshingUsd.value) return
        viewModelScope.launch {
            isRefreshingUsd.value = true
            try {
                val result = mindicadorClient.getUsdToClpRate(forceRefresh = forceRefresh)
                if (result.rate != null) {
                    usdRate.value = result.rate
                    val formatted = ValidationUtils.formatClp(result.rate.roundToLong())
                    val suffix = if (result.isStaleFallback) " (último valor en caché)" else ""
                    _snackbarMessages.trySend("Dólar observado: $formatted$suffix")
                } else {
                    _snackbarMessages.trySend("No se pudo obtener el valor del dólar.")
                }
            } finally {
                isRefreshingUsd.value = false
            }
        }
    }

    fun refreshUserBalanceSilently() {
        activeBalanceJob?.cancel()
        activeBalanceJob = viewModelScope.launch {
            val spreadsheetId = preferencesRepository.getSpreadsheetId() ?: return@launch
            val userEmail = preferencesRepository.getUserEmail()?.trim().orEmpty()
            if (userEmail.isBlank()) return@launch
            val liquidacion = try {
                sheetsRepository.getLiquidacion(spreadsheetId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            if (preferencesRepository.getSpreadsheetId() != spreadsheetId) return@launch
            val userSaldo = liquidacion.saldos.firstOrNull {
                it.integrante.equals(userEmail, ignoreCase = true)
            }
            topBarStateRepository.updateUserBalance(userSaldo?.saldoNetoClp)
        }
    }

    fun requestDatosCategoryFilter(category: String, month: String?, payerEmail: String? = null) {
        crossTabNavigationRepository.requestDatosFilter(
            searchQuery = category,
            month = month,
            filter = MovimientoFilter.GASTOS,
            payerEmail = payerEmail
        )
    }

    fun requestDatosTypeFilter(filter: MovimientoFilter, month: String?) {
        crossTabNavigationRepository.requestDatosFilter(
            searchQuery = "",
            month = month,
            filter = filter
        )
    }

    fun requestPersonalBalanceMember(memberEmail: String) {
        crossTabNavigationRepository.requestPersonalBalanceMember(memberEmail)
    }

    val shortcutAction: StateFlow<AppShortcutAction?> =
        crossTabNavigationRepository.shortcutAction

    fun consumeShortcutAction(): AppShortcutAction? =
        crossTabNavigationRepository.consumeShortcutAction()

    fun requestAutoPasteFromClipboard() {
        crossTabNavigationRepository.requestAutoPasteFromClipboard()
    }

    fun requestOpenReceiptScanner() {
        crossTabNavigationRepository.requestOpenReceiptScanner()
    }

    fun requestDuplicateMovimiento(movimiento: Movimiento) {
        crossTabNavigationRepository.requestDuplicateMovimiento(movimiento)
    }
}
