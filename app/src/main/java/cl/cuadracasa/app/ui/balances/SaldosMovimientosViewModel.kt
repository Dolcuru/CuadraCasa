package cl.cuadracasa.app.ui.balances

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.components.buildStableMovimientoKeys
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext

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
    val isApplyingEqualSplitFallback: Boolean = false,
    val liquidacion: LiquidacionData = LiquidacionData(emptyList(), emptyList()),
    val movimientos: List<Movimiento> = emptyList(),
    val selectedFilter: MovimientoFilter = MovimientoFilter.TODOS,
    val memberNamesByEmail: Map<String, String> = emptyMap(),
    val activeMembersCount: Int = 0,
    val missingEqualSplitCount: Int = 0,
    val pendingSettlementKeys: Set<String> = emptySet(),
    val errorMessage: String? = null
) {
    val filteredMovimientos: List<Movimiento> by lazy(LazyThreadSafetyMode.PUBLICATION) {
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

    val filteredMovimientoKeys: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildStableMovimientoKeys(filteredMovimientos)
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
    private val topBarStateRepository: TopBarStateRepository,
    private val reauthCoordinator: ReauthCoordinator,
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) : ViewModel() {

    private val _uiState = MutableStateFlow(SaldosMovimientosUiState())
    val uiState: StateFlow<SaldosMovimientosUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val refreshGate = RefreshGate()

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
                    refreshGate.invalidate()
                    _uiState.update { state ->
                        state.copy(
                            liquidacion = LiquidacionData(emptyList(), emptyList()),
                            movimientos = emptyList(),
                            memberNamesByEmail = emptyMap(),
                            activeMembersCount = 0,
                            missingEqualSplitCount = 0,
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
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSettling = false) }
                _snackbarMessages.trySend("No se pudo registrar la transferencia: ${e.message}")
            }
        }
    }

    /**
     * Lee Liquidacion, Movimientos y Configuracion en paralelo desde Google Sheets.
     * No escribe en la planilla ni dispara el Worker.
     */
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
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para actualizar saldos.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val (sheetLiquidacion, movimientos, integrantes) = coroutineScope {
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
                val activeMembersCount = resolvedIntegrantes.count { it.email.isNotBlank() }
                val (missingEqualSplit, liquidacion, liquidacionRows) =
                    withContext(defaultDispatcher) {
                        val missing = LiquidacionCalculator.findMissingEqualSplitMovimientos(
                            movimientos
                        )
                        val computed = if (resolvedIntegrantes.isNotEmpty() &&
                            movimientos.isNotEmpty()
                        ) {
                            LiquidacionCalculator.calcular(
                                integrantes = resolvedIntegrantes,
                                movimientos = movimientos,
                                applyEqualSplitFallback = false
                            )
                        } else {
                            sheetLiquidacion
                        }
                        val rows = if (resolvedIntegrantes.isNotEmpty() &&
                            movimientos.isNotEmpty() &&
                            computed != sheetLiquidacion
                        ) {
                            LiquidacionCalculator.buildSheetRowsA2ToD30(computed)
                        } else {
                            null
                        }
                        Triple(missing, computed, rows)
                    }
                if (liquidacionRows != null) {
                    runCatchingNonFatal {
                        sheetsRepository.overwriteLiquidacion(spreadsheetId, liquidacionRows)
                    }
                }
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

                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )

                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        liquidacion = liquidacion,
                        movimientos = movimientos,
                        memberNamesByEmail = namesMap.ifEmpty { state.memberNamesByEmail },
                        activeMembersCount = activeMembersCount,
                        missingEqualSplitCount = missingEqualSplit.size,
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

    fun applyEqualSplitFallback() {
        if (_uiState.value.isApplyingEqualSplitFallback) return
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = {
                _uiState.update { it.copy(isApplyingEqualSplitFallback = false) }
            },
            onAuthExpired = {
                _uiState.update {
                    it.copy(
                        isApplyingEqualSplitFallback = false,
                        errorMessage = "Sesión expirada. Reautoriza para actualizar los gastos."
                    )
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isApplyingEqualSplitFallback = true, errorMessage = null) }
            try {
                val (movimientos, integrantes) = coroutineScope {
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
                    movsDeferred.await() to configDeferred.await()
                }
                val resolvedIntegrantes = integrantes?.takeIf { it.isNotEmpty() }
                    ?: preferencesRepository.getCachedMembers()
                val activeMembers = resolvedIntegrantes.filter { it.email.isNotBlank() }
                val missing = withContext(defaultDispatcher) {
                    LiquidacionCalculator.findMissingEqualSplitMovimientos(movimientos)
                        .filter { it.idUuid.isNotBlank() }
                }
                if (missing.isEmpty() || activeMembers.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isApplyingEqualSplitFallback = false,
                            activeMembersCount = activeMembers.size,
                            missingEqualSplitCount = 0
                        )
                    }
                    return@launchWithReauthRetry
                }

                val equalDetalleJson = RepartoCalculator.toJson(
                    RepartoCalculator.calcularDetalleReparto(
                        modo = ModoReparto.IGUALES,
                        integrantes = activeMembers,
                        pagadoPorEmail = activeMembers.first().email
                    )
                )
                val updatesByUuid = missing.associate { it.idUuid to equalDetalleJson }
                val updatedCount = sheetsRepository.updateDetalleRepartoByUuids(
                    spreadsheetId = spreadsheetId,
                    detalleJsonByUuid = updatesByUuid
                )

                val (updatedMovimientos, liquidacion, liquidacionRows) =
                    withContext(defaultDispatcher) {
                        val patched = movimientos.map { mov ->
                            val newDetalle = updatesByUuid[mov.idUuid]
                            if (newDetalle != null) {
                                mov.copy(detalleRepartoJson = newDetalle)
                            } else {
                                mov
                            }
                        }
                        val computed = LiquidacionCalculator.calcular(
                            integrantes = resolvedIntegrantes,
                            movimientos = patched,
                            applyEqualSplitFallback = false
                        )
                        Triple(
                            patched,
                            computed,
                            LiquidacionCalculator.buildSheetRowsA2ToD30(computed)
                        )
                    }
                runCatchingNonFatal {
                    sheetsRepository.overwriteLiquidacion(spreadsheetId, liquidacionRows)
                }

                val currentUserEmail = preferencesRepository.getUserEmail()?.trim().orEmpty()
                if (currentUserEmail.isNotBlank()) {
                    val userSaldo = liquidacion.saldos.firstOrNull {
                        it.integrante.equals(currentUserEmail, ignoreCase = true)
                    }
                    topBarStateRepository.updateUserBalance(userSaldo?.saldoNetoClp)
                }

                refreshGate.markLoaded(
                    configVersion = householdConfigRepository.configVersion,
                    dataVersion = sheetsRepository.dataVersion
                )

                val namesMap = resolvedIntegrantes.associate {
                    it.email.trim().lowercase() to it.displayName
                }
                val remainingMissing = withContext(defaultDispatcher) {
                    LiquidacionCalculator
                        .findMissingEqualSplitMovimientos(updatedMovimientos)
                        .size
                }
                _uiState.update { state ->
                    state.copy(
                        isApplyingEqualSplitFallback = false,
                        liquidacion = liquidacion,
                        movimientos = updatedMovimientos,
                        memberNamesByEmail = namesMap.ifEmpty { state.memberNamesByEmail },
                        activeMembersCount = activeMembers.size,
                        missingEqualSplitCount = remainingMissing,
                        errorMessage = null
                    )
                }

                val message = if (updatedCount == 1) {
                    "Se repartió 1 gasto en partes iguales y se actualizaron los saldos."
                } else {
                    "Se repartieron $updatedCount gastos en partes iguales y se actualizaron los saldos."
                }
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isApplyingEqualSplitFallback = false) }
                _snackbarMessages.trySend(
                    "No se pudieron actualizar los gastos: ${e.message ?: "error desconocido"}"
                )
            }
        }
    }
}
