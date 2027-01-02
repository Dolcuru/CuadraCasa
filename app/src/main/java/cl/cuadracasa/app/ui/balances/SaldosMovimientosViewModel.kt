package cl.cuadracasa.app.ui.balances

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatusRepository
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
import cl.cuadracasa.app.ui.common.buildTransferRecipientNamesMap
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.common.observeSyncCompletion
import cl.cuadracasa.app.ui.components.buildStableMovimientoKeys
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

enum class MovimientoFilter(val label: String) {
    TODOS("Todos"),
    GASTOS("Gastos"),
    INGRESOS("Ingresos"),
    TRANSFERENCIAS("Transferencias")
}

internal fun settlementKey(deudor: String, acreedor: String, montoClp: Long): String =
    "${deudor.trim().lowercase(Locale.ROOT)}->${acreedor.trim().lowercase(Locale.ROOT)}:$montoClp"

private data class SaldosRemoteState(
    val isLoading: Boolean = false,
    val isSettling: Boolean = false,
    val isApplyingEqualSplitFallback: Boolean = false,
    val liquidacion: LiquidacionData = LiquidacionData(emptyList(), emptyList()),
    val movimientos: List<Movimiento> = emptyList(),
    val memberNamesByEmail: Map<String, String> = emptyMap(),
    val transferRecipientsByKey: Map<String, String> = emptyMap(),
    val activeMembersCount: Int = 0,
    val missingEqualSplitCount: Int = 0,
    val errorMessage: String? = null
)

data class SaldosMovimientosUiState(
    val isLoading: Boolean = false,
    val isSettling: Boolean = false,
    val isApplyingEqualSplitFallback: Boolean = false,
    val liquidacion: LiquidacionData = LiquidacionData(emptyList(), emptyList()),
    val movimientos: List<Movimiento> = emptyList(),
    val selectedFilter: MovimientoFilter = MovimientoFilter.TODOS,
    val memberNamesByEmail: Map<String, String> = emptyMap(),
    val transferRecipientsByKey: Map<String, String> = emptyMap(),
    val activeMembersCount: Int = 0,
    val missingEqualSplitCount: Int = 0,
    val pendingSettlementKeys: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val filteredMovimientos: List<Movimiento> = emptyList(),
    val filteredMovimientoKeys: List<String> = emptyList(),
    val actionableTransfers: List<TransferenciaSugerida> = emptyList()
) {
    fun isPendingSettlement(transferencia: TransferenciaSugerida): Boolean =
        settlementKey(transferencia.deudor, transferencia.acreedor, transferencia.montoClp) in
            pendingSettlementKeys

    fun displayNameFor(emailOrLabel: String): String =
        displayNameFromMap(memberNamesByEmail, emailOrLabel)

    fun recipientDisplayNameFor(movimiento: Movimiento): String? {
        if (movimiento.tipoMovimiento != TipoMovimiento.TRANSFERENCIA) return null
        val key = movimiento.idUuid.ifBlank { movimiento.detalleRepartoJson }
        return transferRecipientsByKey[key]
    }
}

internal fun displayNameFromMap(
    memberNamesByEmail: Map<String, String>,
    emailOrLabel: String
): String {
    val key = emailOrLabel.trim().lowercase(Locale.ROOT)
    return memberNamesByEmail[key]?.takeIf { it.isNotBlank() } ?: emailOrLabel
}

private fun filterSaldosMovimientos(
    movimientos: List<Movimiento>,
    selectedFilter: MovimientoFilter
): List<Movimiento> = when (selectedFilter) {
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

@HiltViewModel
class SaldosMovimientosViewModel @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientosRepository: PendingMovimientosRepository,
    private val syncScheduler: SyncScheduler,
    syncStatusRepository: SyncStatusRepository,
    private val topBarStateRepository: TopBarStateRepository,
    private val reauthCoordinator: ReauthCoordinator,
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) : ViewModel() {

    private val remoteState = MutableStateFlow(SaldosRemoteState())
    private val selectedFilterState = MutableStateFlow(MovimientoFilter.TODOS)
    private val pendingSettlementKeysFlow = pendingMovimientosRepository
        .observePending()
        .map { pendingMovimientos ->
            pendingMovimientos
                .filter { it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA }
                .mapNotNull { mov ->
                    val recipient = RepartoCalculator.fromJson(mov.detalleRepartoJson)
                        .keys
                        .firstOrNull()
                        ?: return@mapNotNull null
                    settlementKey(mov.pagadoPor, recipient, mov.montoClp)
                }
                .toSet()
        }
        .flowOn(defaultDispatcher)

    val uiState: StateFlow<SaldosMovimientosUiState> = combine(
        remoteState,
        selectedFilterState,
        pendingSettlementKeysFlow
    ) { remote, selectedFilter, pendingKeys ->
        val filtered = filterSaldosMovimientos(remote.movimientos, selectedFilter)
        val keys = buildStableMovimientoKeys(filtered)
        val actionable = remote.liquidacion.transferencias.filterNot { t ->
            settlementKey(t.deudor, t.acreedor, t.montoClp) in pendingKeys
        }
        SaldosMovimientosUiState(
            isLoading = remote.isLoading,
            isSettling = remote.isSettling,
            isApplyingEqualSplitFallback = remote.isApplyingEqualSplitFallback,
            liquidacion = remote.liquidacion,
            movimientos = remote.movimientos,
            selectedFilter = selectedFilter,
            memberNamesByEmail = remote.memberNamesByEmail,
            transferRecipientsByKey = remote.transferRecipientsByKey,
            activeMembersCount = remote.activeMembersCount,
            missingEqualSplitCount = remote.missingEqualSplitCount,
            pendingSettlementKeys = pendingKeys,
            errorMessage = remote.errorMessage,
            filteredMovimientos = filtered,
            filteredMovimientoKeys = keys,
            actionableTransfers = actionable
        )
    }
        .flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = SaldosMovimientosUiState()
        )

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val refreshGate = RefreshGate()
    private var activeRefreshJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    activeRefreshJob?.cancel()
                    refreshGate.invalidate()
                    remoteState.update { state ->
                        state.copy(
                            isLoading = false,
                            liquidacion = LiquidacionData(emptyList(), emptyList()),
                            movimientos = emptyList(),
                            memberNamesByEmail = emptyMap(),
                            transferRecipientsByKey = emptyMap(),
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
        selectedFilterState.value = filter
    }

    fun settleTransfer(transferencia: TransferenciaSugerida) {
        settleTransfers(listOf(transferencia))
    }

    fun settleAllTransfers() {
        settleTransfers(uiState.value.actionableTransfers)
    }

    private suspend fun loadLivePendingSettlementKeys(): Set<String> =
        pendingMovimientosRepository.getPendingBatch(100)
            .mapNotNull { mov ->
                if (mov.tipoMovimiento != TipoMovimiento.TRANSFERENCIA) {
                    return@mapNotNull null
                }
                val recipient = RepartoCalculator.fromJson(mov.detalleRepartoJson)
                    .keys
                    .firstOrNull()
                    ?: return@mapNotNull null
                settlementKey(mov.pagadoPor, recipient, mov.montoClp)
            }
            .toSet()

    private fun settleTransfers(transfers: List<TransferenciaSugerida>) {
        if (remoteState.value.isSettling) return
        val state = uiState.value
        val pendingFree = transfers.filterNot { state.isPendingSettlement(it) }
        if (pendingFree.isEmpty()) return

        remoteState.update { it.copy(isSettling = true) }
        viewModelScope.launch {
            try {
                // Reconsulta Room antes de insertar para evitar duplicados si el usuario confirma
                // dos veces seguidas antes de que el Flow de pendientes vuelva a emitir.
                val livePendingKeys = loadLivePendingSettlementKeys()
                val trulyPendingFree = pendingFree.filterNot {
                    settlementKey(it.deudor, it.acreedor, it.montoClp) in livePendingKeys
                }
                if (trulyPendingFree.isEmpty()) {
                    remoteState.update { it.copy(isSettling = false) }
                    return@launch
                }
                val fechaIso = DateTimeUtils.todayIsoSantiago()
                val mesAnio = DateTimeUtils.deriveMesAnio(fechaIso)
                val userEmail = preferencesRepository.getUserEmail()?.trim().orEmpty()
                val movimientos = trulyPendingFree.map { t ->
                    val receptorNombre = state.displayNameFor(t.acreedor)
                    Movimiento(
                        idUuid = UUID.randomUUID().toString(),
                        fecha = fechaIso,
                        mesAnio = mesAnio,
                        pagadoPor = t.deudor.trim(),
                        categoria = Constants.CATEGORY_TRANSFERENCIA,
                        descripcion = "Liquidación a $receptorNombre",
                        moneda = Moneda.CLP,
                        montoOriginal = t.montoClp.toDouble(),
                        tipoCambio = 1.0,
                        montoClp = t.montoClp,
                        modoReparto = ModoReparto.TRANSFERENCIA,
                        detalleRepartoJson = RepartoCalculator.toJson(
                            linkedMapOf(t.acreedor.trim() to 100.0)
                        ),
                        registradoPor = userEmail.ifBlank { t.deudor.trim() },
                        tipoMovimiento = TipoMovimiento.TRANSFERENCIA
                    )
                }
                pendingMovimientosRepository.insertAll(movimientos)
                syncScheduler.enqueueSync()
                remoteState.update { it.copy(isSettling = false) }
                val message = if (movimientos.size == 1) {
                    "Transferencia registrada. Sincronizando saldos…"
                } else {
                    "${movimientos.size} transferencias registradas. Sincronizando saldos…"
                }
                _snackbarMessages.trySend(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                remoteState.update { it.copy(isSettling = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudo registrar la transferencia.")
                )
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
        activeRefreshJob?.cancel()
        activeRefreshJob = viewModelScope.launchWithReauthRetry(
            reauthCoordinator = if (allowInteractiveReauth) reauthCoordinator else null,
            onBeforeRetryOrExpire = { remoteState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                remoteState.update {
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para actualizar saldos.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            remoteState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                sheetsRepository.withWriteLock {
                    val (sheetLiquidacion, movimientos, integrantes) = coroutineScope {
                        val liqDeferred = async { sheetsRepository.getLiquidacion(spreadsheetId) }
                        val movsDeferred = async(defaultDispatcher) {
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
                    val namesMap = resolvedIntegrantes.associate {
                        it.email.trim().lowercase(Locale.ROOT) to it.displayName
                    }
                    val effectiveNames = namesMap.ifEmpty { remoteState.value.memberNamesByEmail }
                    val (missingEqualSplit, liquidacion, liquidacionRows, recipientsMap) =
                        withContext(defaultDispatcher) {
                            val missing = LiquidacionCalculator.findMissingEqualSplitMovimientos(
                                movimientos
                            )
                            val computed = if (resolvedIntegrantes.isNotEmpty()) {
                                LiquidacionCalculator.calcular(
                                    integrantes = resolvedIntegrantes,
                                    movimientos = movimientos,
                                    applyEqualSplitFallback = false
                                )
                            } else {
                                sheetLiquidacion
                            }
                            val rows = if (resolvedIntegrantes.isNotEmpty() &&
                                computed != sheetLiquidacion
                            ) {
                                LiquidacionCalculator.buildSheetRowsA2ToD30(computed)
                            } else {
                                null
                            }
                            val recipients = buildTransferRecipientNamesMap(movimientos) { email ->
                                displayNameFromMap(effectiveNames, email)
                            }
                            SaldosRefreshComputation(missing, computed, rows, recipients)
                        }
                    if (liquidacionRows != null) {
                        runCatchingNonFatal {
                            sheetsRepository.overwriteLiquidacion(spreadsheetId, liquidacionRows)
                        }
                    }
                    if (preferencesRepository.getSpreadsheetId() != spreadsheetId) {
                        remoteState.update { it.copy(isLoading = false) }
                        return@withWriteLock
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

                    remoteState.update { state ->
                        state.copy(
                            isLoading = false,
                            liquidacion = liquidacion,
                            movimientos = movimientos,
                            memberNamesByEmail = effectiveNames,
                            transferRecipientsByKey = recipientsMap,
                            activeMembersCount = activeMembersCount,
                            missingEqualSplitCount = missingEqualSplit.size,
                            errorMessage = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                remoteState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "No se pudieron leer los datos de Google Sheets."
                        )
                    )
                }
            }
        }
    }

    fun applyEqualSplitFallback() {
        if (remoteState.value.isApplyingEqualSplitFallback) return
        remoteState.update {
            it.copy(isApplyingEqualSplitFallback = true, errorMessage = null)
        }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = {
                remoteState.update { it.copy(isApplyingEqualSplitFallback = false) }
            },
            onAuthExpired = {
                remoteState.update {
                    it.copy(
                        isApplyingEqualSplitFallback = false,
                        errorMessage = "Sesión expirada. Reautoriza para actualizar los gastos."
                    )
                }
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                remoteState.update { it.copy(isApplyingEqualSplitFallback = false) }
                return@launchWithReauthRetry
            }
            remoteState.update {
                it.copy(isApplyingEqualSplitFallback = true, errorMessage = null)
            }
            try {
                sheetsRepository.withWriteLock {
                    val (movimientos, integrantes) = coroutineScope {
                        val movsDeferred = async(defaultDispatcher) {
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
                        remoteState.update {
                            it.copy(
                                isApplyingEqualSplitFallback = false,
                                activeMembersCount = activeMembers.size,
                                missingEqualSplitCount = 0
                            )
                        }
                        return@withWriteLock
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

                    val namesMap = resolvedIntegrantes.associate {
                        it.email.trim().lowercase(Locale.ROOT) to it.displayName
                    }
                    val effectiveNames = namesMap.ifEmpty { remoteState.value.memberNamesByEmail }
                    val (
                        updatedMovimientos,
                        liquidacion,
                        liquidacionRows,
                        recipientsMap,
                        remaining
                    ) =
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
                            val rows = LiquidacionCalculator.buildSheetRowsA2ToD30(computed)
                            val recipients = buildTransferRecipientNamesMap(patched) { email ->
                                displayNameFromMap(effectiveNames, email)
                            }
                            val remainingMissing = LiquidacionCalculator
                                .findMissingEqualSplitMovimientos(patched)
                                .size
                            SaldosFallbackComputation(
                                patched,
                                computed,
                                rows,
                                recipients,
                                remainingMissing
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

                    remoteState.update { state ->
                        state.copy(
                            isApplyingEqualSplitFallback = false,
                            liquidacion = liquidacion,
                            movimientos = updatedMovimientos,
                            memberNamesByEmail = effectiveNames,
                            transferRecipientsByKey = recipientsMap,
                            activeMembersCount = activeMembers.size,
                            missingEqualSplitCount = remaining,
                            errorMessage = null
                        )
                    }

                    val message = if (updatedCount == 1) {
                        "Se repartió 1 gasto en partes iguales y se actualizaron los saldos."
                    } else {
                        "Se repartieron $updatedCount gastos en partes iguales y " +
                            "se actualizaron los saldos."
                    }
                    _snackbarMessages.trySend(message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                remoteState.update { it.copy(isApplyingEqualSplitFallback = false) }
                _snackbarMessages.trySend(
                    formatUserFacingError(e, "No se pudieron actualizar los gastos.")
                )
            }
        }
    }
}

private data class SaldosRefreshComputation(
    val missingEqualSplit: List<Movimiento>,
    val liquidacion: LiquidacionData,
    val liquidacionRows: List<List<Any>>?,
    val recipientsMap: Map<String, String>
)

private data class SaldosFallbackComputation(
    val updatedMovimientos: List<Movimiento>,
    val liquidacion: LiquidacionData,
    val liquidacionRows: List<List<Any>>,
    val recipientsMap: Map<String, String>,
    val remainingMissing: Int
)
