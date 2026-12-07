package cl.cuadracasa.app.ui.balances

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.common.runCatchingNonFatal
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MovimientoFilter(val label: String) {
    TODOS("Todos"),
    GASTOS("Gastos"),
    INGRESOS("Ingresos"),
    TRANSFERENCIAS("Transferencias")
}

internal fun settlementKey(deudor: String, acreedor: String, montoClp: Long): String =
    "${deudor.trim().lowercase()}->${acreedor.trim().lowercase()}:$montoClp"

data class SaldosMovimientosUiState(
    val isLoading: Boolean = false,
    val isSettling: Boolean = false,
    val liquidacion: LiquidacionData = LiquidacionData(emptyList(), emptyList()),
    val movimientos: List<Movimiento> = emptyList(),
    val selectedFilter: MovimientoFilter = MovimientoFilter.TODOS,
    val memberNamesByEmail: Map<String, String> = emptyMap(),
    val pendingSettlementKeys: Set<String> = emptySet(),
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

            MovimientoFilter.TRANSFERENCIAS -> movimientos.filter {
                it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
            }
        }
    }

    val actionableTransfers: List<TransferenciaSugerida>
        get() = liquidacion.transferencias.filterNot { isPendingSettlement(it) }

    fun isPendingSettlement(transferencia: TransferenciaSugerida): Boolean =
        settlementKey(transferencia.deudor, transferencia.acreedor, transferencia.montoClp) in
            pendingSettlementKeys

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
}

@HiltViewModel
class SaldosMovimientosViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val syncScheduler: SyncScheduler,
    syncStatusRepository: SyncStatusRepository,
    private val topBarStateRepository: TopBarStateRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SaldosMovimientosUiState())
    val uiState: StateFlow<SaldosMovimientosUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>()
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L
    private var lastDataVersion: Long = -1L

    init {
        viewModelScope.launch {
            pendingMovimientoDao.observePending().collect { entities ->
                val keys = entities
                    .filter {
                        TipoMovimiento.fromSheetValue(it.tipoMovimiento) ==
                            TipoMovimiento.TRANSFERENCIA
                    }
                    .mapNotNull { entity ->
                        val recipient = RepartoCalculator.fromJson(entity.detalleRepartoJson)
                            .keys
                            .firstOrNull()
                            ?: return@mapNotNull null
                        settlementKey(entity.pagadoPor, recipient, entity.montoClp)
                    }
                    .toSet()
                _uiState.update { it.copy(pendingSettlementKeys = keys) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    lastLoadedAtMillis = 0L
                    _uiState.update { state ->
                        state.copy(
                            liquidacion = LiquidacionData(emptyList(), emptyList()),
                            movimientos = emptyList(),
                            memberNamesByEmail = emptyMap(),
                            errorMessage = null
                        )
                    }
                }
        }
        viewModelScope.observeSyncCompletion(syncStatusRepository) {
            refreshInternal(onRequireReauth = null, force = true)
        }
    }

    fun onFilterSelected(filter: MovimientoFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun settleTransfer(transferencia: TransferenciaSugerida) {
        settleTransfers(listOf(transferencia))
    }

    fun settleAllTransfers() {
        settleTransfers(_uiState.value.actionableTransfers)
    }

    private fun settleTransfers(transfers: List<TransferenciaSugerida>) {
        val state = _uiState.value
        if (state.isSettling) return
        val pendingFree = transfers.filterNot { state.isPendingSettlement(it) }
        if (pendingFree.isEmpty()) return

        _uiState.update { it.copy(isSettling = true) }
        viewModelScope.launch {
            try {
                val fechaIso = DateTimeUtils.todayIsoSantiago()
                val mesAnio = DateTimeUtils.deriveMesAnio(fechaIso)
                val userEmail = preferencesRepository.getUserEmail()?.trim().orEmpty()
                val entities = pendingFree.map { t ->
                    val receptorNombre = state.displayNameFor(t.acreedor)
                    PendingMovimientoEntity(
                        idUuid = UUID.randomUUID().toString(),
                        fecha = fechaIso,
                        mesAnio = mesAnio,
                        pagadoPor = t.deudor.trim(),
                        categoria = Constants.CATEGORY_TRANSFERENCIA,
                        descripcion = "Liquidación a $receptorNombre",
                        moneda = Moneda.CLP.code,
                        montoOriginal = t.montoClp.toDouble(),
                        tipoCambio = 1.0,
                        montoClp = t.montoClp,
                        modoReparto = ModoReparto.TRANSFERENCIA.sheetValue,
                        detalleRepartoJson = RepartoCalculator.toJson(
                            linkedMapOf(t.acreedor.trim() to 100.0)
                        ),
                        registradoPor = userEmail.ifBlank { t.deudor.trim() },
                        tipoMovimiento = TipoMovimiento.TRANSFERENCIA.sheetValue
                    )
                }
                pendingMovimientoDao.insertAll(entities)
                syncScheduler.enqueueSync()
                _uiState.update { it.copy(isSettling = false) }
                val message = if (entities.size == 1) {
                    "Transferencia registrada. Sincronizando saldos…"
                } else {
                    "${entities.size} transferencias registradas. Sincronizando saldos…"
                }
                _snackbarMessages.emit(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSettling = false) }
                _snackbarMessages.emit("No se pudo registrar la transferencia: ${e.message}")
            }
        }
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
