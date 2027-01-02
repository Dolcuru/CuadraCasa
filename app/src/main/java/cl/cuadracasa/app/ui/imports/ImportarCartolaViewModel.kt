package cl.cuadracasa.app.ui.imports

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.StatementFileReader
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.remote.safeLogSummary
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.logic.statements.ParsedStatementMovement
import cl.cuadracasa.app.domain.logic.statements.SkippedStatementLine
import cl.cuadracasa.app.domain.logic.statements.StatementParserRegistry
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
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

enum class ImportMovementFilter(val label: String) {
    TODOS("Todos"),
    GASTOS("Gastos"),
    INGRESOS("Ingresos")
}

data class ImportarCartolaUiState(
    val activeHouseName: String = "",
    val integrantes: List<Integrante> = emptyList(),
    val expenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
    val incomeCategories: List<String> = Constants.INCOME_CATEGORIES,
    val selectedPayerEmail: String = "",
    val selectedModoReparto: ModoReparto = ModoReparto.PERSONAL,
    val loadedFileNames: List<String> = emptyList(),
    val detectedSourcesSummary: String = "",
    val items: List<ParsedStatementMovement> = emptyList(),
    val skippedLines: List<SkippedStatementLine> = emptyList(),
    val warnings: List<String> = emptyList(),
    val filter: ImportMovementFilter = ImportMovementFilter.TODOS,
    val isReadingFiles: Boolean = false,
    val isImporting: Boolean = false,
    val importProgressText: String? = null,
    val lastImportSummary: String? = null,
    val errorMessage: String? = null
) {
    val filteredItems: List<ParsedStatementMovement> = when (filter) {
        ImportMovementFilter.TODOS -> items

        ImportMovementFilter.GASTOS -> items.filter {
            it.tipoMovimiento == TipoMovimiento.GASTO
        }

        ImportMovementFilter.INGRESOS -> items.filter {
            it.tipoMovimiento == TipoMovimiento.INGRESO
        }
    }

    val selectedItems: List<ParsedStatementMovement> =
        items.filter { it.selected && !it.alreadyInSheet }

    val selectedExpenseTotalClp: Long = selectedItems
        .filter { it.tipoMovimiento == TipoMovimiento.GASTO }
        .sumOf { it.montoClp }

    val selectedIncomeTotalClp: Long = selectedItems
        .filter { it.tipoMovimiento == TipoMovimiento.INGRESO }
        .sumOf { it.montoClp }
}

private data class ImportUploadOutcome(
    val existingIds: Set<String>,
    val builtMovimientos: List<Movimiento>,
    val duplicateCount: Int,
    val liquidacionUpdated: Boolean
)

@HiltViewModel
class ImportarCartolaViewModel @Inject constructor(
    private val statementFileReader: StatementFileReader,
    private val sheetsRepository: SheetsRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val topBarStateRepository: TopBarStateRepository,
    private val syncScheduler: SyncScheduler,
    private val analyticsTracker: AnalyticsTracker,
    private val reauthCoordinator: ReauthCoordinator,
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) : ViewModel() {

    fun onCsvGuideOpened() {
        analyticsTracker.logCsvGuideOpened()
    }

    private val _uiState = MutableStateFlow(ImportarCartolaUiState())
    val uiState: StateFlow<ImportarCartolaUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private var lastConfigVersion: Long = -1L

    init {
        viewModelScope.launch {
            preferencesRepository.activeHouseholdFlow.collect { house ->
                _uiState.update { it.copy(activeHouseName = house?.nombre.orEmpty()) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    lastConfigVersion = -1L
                    _uiState.update { state ->
                        state.copy(
                            integrantes = emptyList(),
                            selectedPayerEmail = "",
                            lastImportSummary = null,
                            errorMessage = null,
                            items = state.items.map { item ->
                                if (item.alreadyInSheet) {
                                    item.copy(alreadyInSheet = false, selected = true)
                                } else {
                                    item
                                }
                            }
                        )
                    }
                }
        }
    }

    fun loadContext() {
        if (lastConfigVersion == householdConfigRepository.configVersion &&
            _uiState.value.integrantes.isNotEmpty()
        ) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = {},
            onAuthExpired = {}
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            val userEmail = preferencesRepository.getUserEmail().orEmpty().trim()
            try {
                val members = householdConfigRepository.getConfiguracion(spreadsheetId)
                val categories = householdConfigRepository.getCategories(spreadsheetId)
                lastConfigVersion = householdConfigRepository.configVersion
                _uiState.update { state ->
                    val defaultPayer = when {
                        members.any {
                            it.email.equals(state.selectedPayerEmail, ignoreCase = true)
                        } -> state.selectedPayerEmail

                        members.any { it.email.equals(userEmail, ignoreCase = true) } ->
                            members.first { it.email.equals(userEmail, ignoreCase = true) }.email

                        else -> members.firstOrNull()?.email ?: userEmail
                    }
                    state.copy(
                        integrantes = members,
                        expenseCategories = categories.gastos,
                        incomeCategories = categories.ingresos,
                        selectedPayerEmail = defaultPayer
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "No se pudo cargar configuración remota para importar (${e.safeLogSummary()})"
                )
                val cached = preferencesRepository.getCachedMembers()
                _uiState.update { state ->
                    state.copy(
                        integrantes = cached,
                        selectedPayerEmail = state.selectedPayerEmail.ifBlank {
                            userEmail.ifBlank { cached.firstOrNull()?.email.orEmpty() }
                        }
                    )
                }
            }
        }
    }

    fun processSelectedFiles(uris: List<Uri>) {
        if (uris.isEmpty() || _uiState.value.isReadingFiles || _uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isReadingFiles = true,
                    errorMessage = null,
                    lastImportSummary = null
                )
            }
            val currentState = _uiState.value
            val parseOutcome = withContext(defaultDispatcher) {
                val parsedByUuid = LinkedHashMap<String, ParsedStatementMovement>()
                val allSkipped = mutableListOf<SkippedStatementLine>()
                val allWarnings = mutableListOf<String>()
                val fileNames = mutableListOf<String>()
                val sourceKinds = linkedSetOf<String>()

                for (uri in uris) {
                    try {
                        val file = statementFileReader.read(uri)
                        fileNames.add(file.fileName)
                        val result = StatementParserRegistry.parse(
                            fileName = file.fileName,
                            extractedText = file.text,
                            availableExpenseCategories = currentState.expenseCategories,
                            availableIncomeCategories = currentState.incomeCategories
                        )
                        if (result.movements.isNotEmpty()) {
                            sourceKinds.add("${result.bankName} (${result.sourceKind.label})")
                        }
                        result.movements.forEach { mov ->
                            parsedByUuid.putIfAbsent(mov.idUuid.lowercase(Locale.ROOT), mov)
                        }
                        allSkipped.addAll(result.skipped)
                        allWarnings.addAll(result.warnings)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        allWarnings.add(
                            formatUserFacingError(e, "No se pudo leer uno de los archivos.")
                        )
                    }
                }

                val sorted = parsedByUuid.values.sortedWith(
                    compareByDescending<ParsedStatementMovement> { it.fechaIso }
                        .thenBy { it.descripcion }
                )
                StatementBatchOutcome(
                    fileNames = fileNames,
                    detectedSourcesSummary = sourceKinds.joinToString(" · "),
                    items = sorted,
                    skippedLines = allSkipped,
                    warnings = allWarnings
                )
            }

            _uiState.update {
                it.copy(
                    isReadingFiles = false,
                    loadedFileNames = parseOutcome.fileNames,
                    detectedSourcesSummary = parseOutcome.detectedSourcesSummary,
                    items = parseOutcome.items,
                    skippedLines = parseOutcome.skippedLines,
                    warnings = parseOutcome.warnings,
                    errorMessage = if (parseOutcome.items.isEmpty() &&
                        parseOutcome.warnings.isEmpty()
                    ) {
                        "No se encontraron movimientos reconocibles en los archivos seleccionados."
                    } else {
                        null
                    }
                )
            }
        }
    }

    fun toggleItemSelected(idUuid: String) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.idUuid == idUuid && !item.alreadyInSheet) {
                        item.copy(selected = !item.selected)
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun setVisibleItemsSelected(selected: Boolean) {
        _uiState.update { state ->
            val visibleIds = state.filteredItems.map { it.idUuid }.toSet()
            state.copy(
                items = state.items.map { item ->
                    if (item.idUuid in visibleIds && !item.alreadyInSheet) {
                        item.copy(selected = selected)
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun updateItemCategory(idUuid: String, newCategory: String) {
        val clean = newCategory.trim()
        if (clean.isBlank()) return
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.idUuid == idUuid) item.copy(categoria = clean) else item
                }
            )
        }
    }

    fun setFilter(filter: ImportMovementFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun setSelectedPayer(email: String) {
        _uiState.update { it.copy(selectedPayerEmail = email) }
    }

    fun setModoReparto(modo: ModoReparto) {
        if (modo != ModoReparto.IGUALES && modo != ModoReparto.PERSONAL) return
        _uiState.update { it.copy(selectedModoReparto = modo) }
    }

    fun clearLoadedFiles() {
        _uiState.update {
            it.copy(
                loadedFileNames = emptyList(),
                detectedSourcesSummary = "",
                items = emptyList(),
                skippedLines = emptyList(),
                warnings = emptyList(),
                lastImportSummary = null,
                errorMessage = null
            )
        }
    }

    fun importSelected() {
        val snapshot = _uiState.value
        val toImport = snapshot.selectedItems
        if (snapshot.isImporting || toImport.isEmpty()) return

        _uiState.update {
            it.copy(
                isImporting = true,
                importProgressText = "Verificando duplicados en Google Sheets…",
                errorMessage = null
            )
        }

        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = {
                _uiState.update { it.copy(isImporting = false, importProgressText = null) }
            },
            onAuthExpired = {
                _snackbarMessages.trySend("Sesión expirada. Reautoriza para importar la cartola.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgressText = null,
                        errorMessage = "No hay una planilla activa vinculada."
                    )
                }
                return@launchWithReauthRetry
            }

            val userEmail = preferencesRepository.getUserEmail().orEmpty().trim()
            val payerEmail = snapshot.selectedPayerEmail.ifBlank { userEmail }
            if (payerEmail.isBlank()) {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgressText = null,
                        errorMessage =
                            "Configura tu correo o selecciona quién pagó antes de importar."
                    )
                }
                return@launchWithReauthRetry
            }
            val modoReparto = snapshot.selectedModoReparto

            try {
                _uiState.update {
                    it.copy(
                        isImporting = true,
                        importProgressText =
                            "Leyendo movimientos existentes para evitar duplicados…"
                    )
                }
                val importOutcome =
                    sheetsRepository.withWriteLock {
                        val existingMovimientos = sheetsRepository.getMovimientos(spreadsheetId)
                        val existingIds = existingMovimientos
                            .map { it.idUuid.trim().lowercase(Locale.ROOT) }
                            .filter { it.isNotBlank() }
                            .toHashSet()

                        val uniqueNew = toImport.filterNot {
                            it.idUuid.trim().lowercase(Locale.ROOT) in existingIds
                        }
                        val dupCount = toImport.size - uniqueNew.size

                        val integrantes = householdConfigRepository.getConfiguracion(spreadsheetId)
                        val effectiveMembers = integrantes.ifEmpty {
                            listOf(Integrante(email = payerEmail, nombre = ""))
                        }
                        val builtMovimientos = withContext(defaultDispatcher) {
                            uniqueNew.map { item ->
                                val (resolvedModo, resolvedDetalleJson) = resolveImportReparto(
                                    tipoMovimiento = item.tipoMovimiento,
                                    selectedModoReparto = modoReparto,
                                    integrantes = effectiveMembers,
                                    pagadoPorEmail = payerEmail
                                )
                                Movimiento(
                                    idUuid = item.idUuid,
                                    fecha = item.fechaIso,
                                    mesAnio = item.mesAnio,
                                    pagadoPor = payerEmail,
                                    categoria = item.categoria,
                                    descripcion = item.descripcion,
                                    moneda = Moneda.CLP,
                                    montoOriginal = item.montoClp.toDouble(),
                                    tipoCambio = 1.0,
                                    montoClp = item.montoClp,
                                    modoReparto = resolvedModo,
                                    detalleRepartoJson = resolvedDetalleJson,
                                    registradoPor = userEmail.ifBlank { payerEmail },
                                    tipoMovimiento = item.tipoMovimiento
                                )
                            }
                        }

                        val liquidacionUpdated = if (builtMovimientos.isNotEmpty()) {
                            uploadMovementChunksAndRecalculate(
                                spreadsheetId = spreadsheetId,
                                builtMovimientos = builtMovimientos,
                                existingMovimientos = existingMovimientos,
                                effectiveMembers = effectiveMembers,
                                userEmail = userEmail
                            )
                        } else {
                            true
                        }
                        ImportUploadOutcome(
                            existingIds = existingIds,
                            builtMovimientos = builtMovimientos,
                            duplicateCount = dupCount,
                            liquidacionUpdated = liquidacionUpdated
                        )
                    }

                val existingUuids = importOutcome.existingIds
                val newMovimientos = importOutcome.builtMovimientos
                val duplicateCount = importOutcome.duplicateCount
                val uploadedIds = (
                    existingUuids + newMovimientos.map { it.idUuid.trim().lowercase(Locale.ROOT) }
                    ).toSet()
                val houseLabel = snapshot.activeHouseName.ifBlank { "la planilla activa" }
                val liquidacionSuffix = if (importOutcome.liquidacionUpdated) {
                    "y se actualizó Liquidación."
                } else {
                    "(Liquidación se actualizará en la próxima sincronización)."
                }
                val summary = when {
                    newMovimientos.isEmpty() && duplicateCount > 0 ->
                        "Los $duplicateCount movimientos seleccionados ya existían en \"$houseLabel\"."

                    duplicateCount > 0 ->
                        "Se importaron ${newMovimientos.size} movimientos a \"$houseLabel\" " +
                            "($duplicateCount duplicados omitidos) $liquidacionSuffix"

                    else ->
                        "Se importaron ${newMovimientos.size} movimientos a \"$houseLabel\" " +
                            liquidacionSuffix
                }

                _uiState.update { state ->
                    state.copy(
                        isImporting = false,
                        importProgressText = null,
                        lastImportSummary = summary,
                        items = state.items.map { item ->
                            if (item.idUuid.trim().lowercase(Locale.ROOT) in uploadedIds) {
                                item.copy(alreadyInSheet = true, selected = false)
                            } else {
                                item
                            }
                        }
                    )
                }
                _snackbarMessages.trySend(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isImporting = false,
                        importProgressText = null,
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "No se pudo importar la cartola a Google Sheets."
                        )
                    )
                }
            }
        }
    }

    private suspend fun uploadMovementChunksAndRecalculate(
        spreadsheetId: String,
        builtMovimientos: List<Movimiento>,
        existingMovimientos: List<Movimiento>,
        effectiveMembers: List<Integrante>,
        userEmail: String
    ): Boolean {
        val chunks = builtMovimientos.chunked(IMPORT_BATCH_SIZE)
        val uploadedSoFar = mutableListOf<Movimiento>()
        var chunkFailure: Throwable? = null
        for ((index, chunk) in chunks.withIndex()) {
            _uiState.update {
                it.copy(
                    importProgressText =
                        "Subiendo lote ${index + 1} de ${chunks.size} " +
                            "(${builtMovimientos.size} movimientos)…"
                )
            }
            try {
                sheetsRepository.appendMovimientos(spreadsheetId, chunk)
                uploadedSoFar.addAll(chunk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                chunkFailure = e
                break
            }
        }

        var liquidacionUpdated = true
        if (uploadedSoFar.isNotEmpty()) {
            liquidacionUpdated = try {
                recalculateAndOverwriteLiquidacion(
                    spreadsheetId = spreadsheetId,
                    combinedMovimientos = existingMovimientos + uploadedSoFar,
                    effectiveMembers = effectiveMembers,
                    userEmail = userEmail
                )
            } catch (e: UnauthorizedException) {
                markUploadedItemsInState(uploadedSoFar)
                syncScheduler.enqueueSync()
                if (chunkFailure == null) chunkFailure = e
                false
            }
            if (chunkFailure != null) {
                markUploadedItemsInState(uploadedSoFar)
            }
        }
        chunkFailure?.let { throw it }
        return liquidacionUpdated
    }

    private suspend fun recalculateAndOverwriteLiquidacion(
        spreadsheetId: String,
        combinedMovimientos: List<Movimiento>,
        effectiveMembers: List<Integrante>,
        userEmail: String
    ): Boolean {
        _uiState.update {
            it.copy(importProgressText = "Recalculando saldos y liquidación…")
        }
        val (liquidacionData, rowsA2ToD30) = withContext(defaultDispatcher) {
            val data = LiquidacionCalculator.calcular(
                integrantes = effectiveMembers,
                movimientos = combinedMovimientos,
                onWarning = { msg -> Log.w(TAG, msg) }
            )
            val rows = LiquidacionCalculator.buildSheetRowsA2ToD30(
                data = data,
                onWarning = { msg -> Log.w(TAG, msg) }
            )
            data to rows
        }
        return try {
            sheetsRepository.overwriteLiquidacion(spreadsheetId, rowsA2ToD30)
            if (preferencesRepository.getSpreadsheetId() == spreadsheetId) {
                val userSaldo = liquidacionData.saldos.firstOrNull {
                    it.integrante.equals(userEmail, ignoreCase = true)
                }
                topBarStateRepository.updateUserBalance(userSaldo?.saldoNetoClp)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo actualizar Liquidacion tras importar: ${e.safeLogSummary()}")
            syncScheduler.enqueueSync()
            false
        }
    }

    private fun markUploadedItemsInState(uploaded: List<Movimiento>) {
        val uploadedIds = uploaded.map { it.idUuid.trim().lowercase(Locale.ROOT) }.toSet()
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.idUuid.trim().lowercase(Locale.ROOT) in uploadedIds) {
                        item.copy(alreadyInSheet = true, selected = false)
                    } else {
                        item
                    }
                }
            )
        }
    }

    companion object {
        private const val TAG = "ImportarCartolaVM"
        private const val IMPORT_BATCH_SIZE = 350

        internal fun resolveImportReparto(
            tipoMovimiento: TipoMovimiento,
            selectedModoReparto: ModoReparto,
            integrantes: List<Integrante>,
            pagadoPorEmail: String
        ): Pair<ModoReparto, String> {
            if (tipoMovimiento == TipoMovimiento.INGRESO) {
                return ModoReparto.INGRESO to "{}"
            }
            val cleanPayer = pagadoPorEmail.trim()
            val activeMembers = integrantes.filter { it.email.isNotBlank() }
            if (selectedModoReparto == ModoReparto.PERSONAL && cleanPayer.isBlank()) {
                return selectedModoReparto to "{}"
            }
            if (selectedModoReparto == ModoReparto.IGUALES && activeMembers.isEmpty()) {
                return selectedModoReparto to "{}"
            }
            val detalle = RepartoCalculator.calcularDetalleReparto(
                modo = selectedModoReparto,
                integrantes = activeMembers,
                pagadoPorEmail = cleanPayer
            )
            return selectedModoReparto to RepartoCalculator.toJson(detalle)
        }
    }

    private data class StatementBatchOutcome(
        val fileNames: List<String>,
        val detectedSourcesSummary: String,
        val items: List<ParsedStatementMovement>,
        val skippedLines: List<SkippedStatementLine>,
        val warnings: List<String>
    )
}
