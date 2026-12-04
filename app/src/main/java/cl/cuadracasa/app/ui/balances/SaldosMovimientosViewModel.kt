package cl.cuadracasa.app.ui.balances

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.common.runCatchingNonFatal
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class MovimientoFilter(val label: String) {
    TODOS("Todos"),
    GASTOS("Gastos"),
    INGRESOS("Ingresos")
}

data class SaldosMovimientosUiState(
    val isLoading: Boolean = false,
    val liquidacion: LiquidacionData = LiquidacionData(emptyList(), emptyList()),
    val movimientos: List<Movimiento> = emptyList(),
    val selectedFilter: MovimientoFilter = MovimientoFilter.TODOS,
    val memberNamesByEmail: Map<String, String> = emptyMap(),
    val errorMessage: String? = null
) {
    val filteredMovimientos: List<Movimiento> by lazy {
        when (selectedFilter) {
            MovimientoFilter.TODOS -> movimientos

            MovimientoFilter.GASTOS -> movimientos.filter {
                it.tipoMovimiento == TipoMovimiento.GASTO
            }

            MovimientoFilter.INGRESOS -> movimientos.filter {
                it.tipoMovimiento == TipoMovimiento.INGRESO
            }
        }
    }

    fun displayNameFor(emailOrLabel: String): String {
        val key = emailOrLabel.trim().lowercase()
        return memberNamesByEmail[key]?.takeIf { it.isNotBlank() } ?: emailOrLabel
    }
}

@HiltViewModel
class SaldosMovimientosViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    syncStatusRepository: SyncStatusRepository,
    private val topBarStateRepository: TopBarStateRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SaldosMovimientosUiState())
    val uiState: StateFlow<SaldosMovimientosUiState> = _uiState.asStateFlow()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
    private var lastDataVersion: Long = -1L

    init {
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(onRequireReauth = null, force = true)
        }
    }

    fun onFilterSelected(filter: MovimientoFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    /**
     * Lee Liquidacion, Movimientos y Configuracion en paralelo desde Google Sheets.
     * No escribe en la planilla ni dispara el Worker.
     */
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
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para actualizar saldos.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val (liquidacion, movimientos, integrantes) = coroutineScope {
                    val liqDeferred = async { sheetsRepository.getLiquidacion(spreadsheetId) }
                    val movsDeferred = async {
                        sheetsRepository.getMovimientos(spreadsheetId).sortedByDescending {
                            it.fecha
                        }
                    }
                    val configDeferred = async {
                        runCatchingNonFatal {
                            householdConfigRepository.getConfiguracion(spreadsheetId)
                        }
                    }
                    Triple(liqDeferred.await(), movsDeferred.await(), configDeferred.await())
                }
                val resolvedIntegrantes = integrantes?.takeIf { it.isNotEmpty() }
                    ?: preferencesRepository.getCachedMembers()
                val namesMap = resolvedIntegrantes.associate {
                    it.email.trim().lowercase() to it.displayName
                }
                val currentUserEmail = preferencesRepository.getUserEmail()?.trim().orEmpty()
                if (currentUserEmail.isNotBlank()) {
                    val userSaldo = liquidacion.saldos.firstOrNull {
                        it.integrante.equals(currentUserEmail, ignoreCase = true)
                    }
                    topBarStateRepository.updateUserBalance(userSaldo?.saldoNetoClp)
                }

                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                lastDataVersion = sheetsRepository.dataVersion

                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        liquidacion = liquidacion,
                        movimientos = movimientos,
                        memberNamesByEmail = namesMap.ifEmpty { state.memberNamesByEmail },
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
                        errorMessage =
                            e.message ?: "No se pudieron leer los datos de Google Sheets."
                    )
                }
            }
        }
    }
}
