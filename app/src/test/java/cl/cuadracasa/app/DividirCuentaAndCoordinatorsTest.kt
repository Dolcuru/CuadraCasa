package cl.cuadracasa.app

import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.BillSplitRepository
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.RecurringExpenseRepository
import cl.cuadracasa.app.data.local.db.BillSplitDao
import cl.cuadracasa.app.data.local.db.BillSplitEntity
import cl.cuadracasa.app.data.local.db.RecurringExpenseDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.data.remote.GoogleApiProvider
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.HttpResponse
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.SheetsApiExecutor
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.ReceiptEngine
import cl.cuadracasa.app.domain.logic.RecurringMonthStatus
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.ParsedReceiptDetailed
import cl.cuadracasa.app.domain.model.ParsedReceiptItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.expense.ExpenseHouseholdCoordinator
import cl.cuadracasa.app.ui.expense.NuevoGastoUiState
import cl.cuadracasa.app.ui.expense.RecurringExpenseCoordinator
import cl.cuadracasa.app.ui.expense.RecurringExpenseInput
import cl.cuadracasa.app.ui.expense.RecurringRegisterAllResult
import cl.cuadracasa.app.ui.expense.RecurringRegisterSingleResult
import cl.cuadracasa.app.ui.split.BillSplitDraftCoordinator
import cl.cuadracasa.app.ui.split.BillSplitReceiptCoordinator
import cl.cuadracasa.app.ui.split.DividirCuentaStep
import cl.cuadracasa.app.ui.split.DividirCuentaUiState
import cl.cuadracasa.app.ui.split.DividirCuentaViewModel
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DividirCuentaAndCoordinatorsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private fun runVmTest(block: suspend TestScope.(TestDispatcher) -> Unit) {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            runTest(dispatcher) {
                block(dispatcher)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun buildExecutor(
        transport: FakeHttpClientTransport,
        dispatcher: CoroutineDispatcher
    ): SheetsApiExecutor {
        val tokenRepo = TokenRepository().apply {
            setAccessToken("coord-test-token", hasDriveAccess = true)
        }
        return SheetsApiExecutor(
            googleApiProvider = GoogleApiProvider(transport, json),
            tokenRepository = tokenRepo,
            ioDispatcher = dispatcher
        )
    }

    @Test
    fun `DividirCuentaViewModel edita items, persiste pagos, comparte y precarga Registrar`() =
        runVmTest { dispatcher ->
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            prefs.saveCachedMembers(
                listOf(
                    Integrante("ana@hogar.cl", "Ana"),
                    Integrante("beto@hogar.cl", "Beto")
                )
            )
            val billSplitDao = FakeBillSplitDao()
            val crossTabRepo = CrossTabNavigationRepository()
            val receiptCoordinator = BillSplitReceiptCoordinator(
                receiptImageAnalyzer = ReceiptImageAnalyzer(dispatcher, backgroundScope),
                billSplitRepository = BillSplitRepository(billSplitDao, dispatcher),
                preferencesRepository = prefs
            )
            val vm = DividirCuentaViewModel(
                receiptCoordinator = receiptCoordinator,
                draftCoordinator = BillSplitDraftCoordinator(),
                crossTabNavigationRepository = crossTabRepo
            )
            advanceUntilIdle()

            // Modo por ítem: crear 2x pizza y dividir en unidades individuales
            vm.onTitleChanged("Cena de viernes")
            vm.onModeSelected(BillSplitMode.POR_ITEM)
            vm.upsertItem(
                editingId = null,
                nombre = "Pizza",
                cantidad = 2,
                precioTotalClp = 20_000L
            )
            val pizzaId = vm.uiState.value.draft.items.single().id
            vm.splitItemIntoUnits(pizzaId)
            assertEquals(2, vm.uiState.value.draft.items.size)
            assertEquals(20_000L, vm.uiState.value.calculation.itemsSubtotalClp)

            // Pasar a paso REPARTO inicializa al usuario actual; luego agregar integrante + externo
            vm.selectStep(DividirCuentaStep.REPARTO)
            vm.toggleHouseholdMember(Integrante("beto@hogar.cl", "Beto"))
            vm.addParticipant("Carlos")
            assertEquals(3, vm.uiState.value.draft.participants.size)
            vm.assignRemainingItemsToAll()

            // Marcar pago persiste en BillSplitDao y buildShareText incluye total
            val carlos = vm.uiState.value.draft.participants.first { it.nombre == "Carlos" }
            vm.toggleParticipantPaid(carlos.id)
            advanceUntilIdle()
            assertEquals(1, billSplitDao.observeAll().first().size)
            assertTrue(vm.buildShareText().contains("Cena de viernes"))

            // Con >=2 miembros del hogar + externo: ofrece selector de alcance
            vm.onRequestLoadInRegistrar()
            assertTrue(vm.uiState.value.showPrefillScopeSheet)

            // Al quitar externo, precarga directamente hacia Registrar sin mostrar hoja de alcance
            vm.dismissPrefillScopeSheet()
            vm.removeParticipant(carlos.id)
            vm.onRequestLoadInRegistrar()
            assertFalse(vm.uiState.value.showPrefillScopeSheet)
            assertNotNull(crossTabRepo.consumeBillSplitPrefill())

            // Eliminar registro del historial
            val savedId = billSplitDao.observeAll().first().single().id
            vm.deleteHistoryRecord(savedId)
            advanceUntilIdle()
            assertTrue(billSplitDao.observeAll().first().isEmpty())
        }

    @Test
    fun `BillSplitReceiptCoordinator aplica propina 10 pct y diferencia escaneada`() =
        runVmTest { dispatcher ->
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            val receiptCoordinator = BillSplitReceiptCoordinator(
                receiptImageAnalyzer = ReceiptImageAnalyzer(dispatcher, backgroundScope),
                billSplitRepository = BillSplitRepository(FakeBillSplitDao(), dispatcher),
                preferencesRepository = prefs
            )
            val draftCoordinator = BillSplitDraftCoordinator()

            val applied = receiptCoordinator.applyParsedReceipt(
                state = DividirCuentaUiState(),
                parsed = ParsedReceiptDetailed(
                    comercio = "Bistró Sur",
                    fechaIso = "2026-12-20",
                    items = listOf(
                        ParsedReceiptItem("Pasta", 1, 10_000L),
                        ParsedReceiptItem("Bebida", 1, 5_000L)
                    ),
                    subtotalClp = 15_000L,
                    propinaClp = 1_500L,
                    descuentoClp = 1_000L,
                    totalClp = 17_700L,
                    engine = ReceiptEngine.LOCAL_OCR
                ),
                shareUriString = "content://cuadracasa/share/boleta.jpg"
            )

            assertEquals(BillSplitMode.POR_ITEM, applied.updatedState.draft.mode)
            assertEquals(10, applied.updatedState.draft.tipPercent)
            assertEquals(-1_000L, applied.updatedState.draft.adjustmentClp)
            assertEquals("1000", applied.updatedState.adjustmentInput)
            assertTrue(applied.updatedState.attachReceiptImage)
            assertTrue(applied.snackbarMessage.contains("2 ítems"))

            // Agregar la diferencia escaneada ajusta con precisión considerando el 10% de propina
            val reconciled = draftCoordinator.addScannedDifferenceAsItem(applied.updatedState)
            assertEquals(3, reconciled.draft.items.size)
            assertEquals(17_700L, reconciled.calculation.finalTotalClp)

            // Validación de avance a COBRO bloquea cuando faltan ítems por asignar
            val withOne = draftCoordinator.addParticipant(reconciled, "Ana").updatedState
            val withTwo = draftCoordinator.addParticipant(withOne, "Beto").updatedState
            val duplicate = draftCoordinator.addParticipant(withTwo, "ana")
            assertNotNull(duplicate.snackbarMessage)

            val blocked = draftCoordinator.resolveStepTransition(withTwo, DividirCuentaStep.COBRO)
            assertEquals(DividirCuentaStep.REPARTO, blocked.updatedState.currentStep)
            assertFalse(blocked.shouldPersistDraft)
            assertNotNull(blocked.snackbarMessage)
        }

    @Test
    fun `ExpenseHouseholdCoordinator carga integrantes, valida y agrega categoria e integrante`() =
        runVmTest { dispatcher ->
            var cats = listOf("Supermercado", "Salud")
            var members = listOf(
                Integrante("ana@hogar.cl", "Ana"),
                Integrante("beto@hogar.cl", "Beto")
            )
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Configuracion%21A") -> {
                        val rows = members.joinToString(",") {
                            """["${it.email}","${it.nombre}",0]"""
                        }
                        HttpResponse(200, """{"values":[$rows]}""")
                    }

                    req.method == "GET" && req.url.contains("Configuracion%21E2%3AF") -> {
                        val rows = cats.mapIndexed { i, c ->
                            val inc = if (i == 0) "Sueldo" else ""
                            """["$c","$inc"]"""
                        }.joinToString(",")
                        HttpResponse(200, """{"values":[$rows]}""")
                    }

                    req.method == "PUT" && req.url.contains("Configuracion%21E") -> {
                        cats = cats + "Mascotas"
                        HttpResponse(200, "{}")
                    }

                    req.method == "PUT" && req.url.contains("Configuracion%21A") -> {
                        members = members + Integrante("carla@hogar.cl", "Carla")
                        HttpResponse(200, "{}")
                    }

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-hc", "Casa 1")
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)
            val coordinator = ExpenseHouseholdCoordinator(
                householdConfigRepository = householdRepo,
                preferencesRepository = prefs,
                mindicadorClient = MindicadorClient(transport, prefs, dispatcher),
                syncScheduler = SyncScheduler(),
                reauthCoordinator = ReauthCoordinator()
            )

            val state = MutableStateFlow(
                NuevoGastoUiState(
                    tipoMovimiento = TipoMovimiento.GASTO,
                    userEmail = "ana@hogar.cl",
                    userName = "Ana"
                )
            )
            val snackbars = mutableListOf<String>()

            coordinator.launchLoadMembers(
                scope = this,
                force = true,
                updateState = { transform -> state.value = transform(state.value) }
            )
            advanceUntilIdle()
            assertEquals(
                "urls=${transport.recordedRequests.map {
                    it.url
                }}, err=${state.value.membersError}",
                2,
                state.value.integrantes.size
            )
            assertEquals(listOf("Supermercado", "Salud"), state.value.expenseCategories)

            // Validación rechaza categoría duplicada
            coordinator.launchAddCategory(
                scope = this,
                state = state.value,
                name = "salud",
                updateState = { transform -> state.value = transform(state.value) },
                emitSnackbar = { snackbars += it }
            )
            assertTrue(snackbars.last().contains("Ya existe", ignoreCase = true))

            // Categoría válida se agrega y queda seleccionada
            coordinator.launchAddCategory(
                scope = this,
                state = state.value,
                name = "Mascotas",
                updateState = { transform -> state.value = transform(state.value) },
                emitSnackbar = { snackbars += it }
            )
            advanceUntilIdle()
            assertEquals("Mascotas", state.value.categoria)
            assertTrue("Mascotas" in state.value.expenseCategories)

            // Integrante inválido rechazado; válido agregado
            coordinator.launchAddMember(
                scope = this,
                state = state.value,
                newMember = Integrante("no-es-correo", "Error"),
                updateState = { transform -> state.value = transform(state.value) },
                emitSnackbar = { snackbars += it }
            )
            assertTrue(snackbars.last().contains("correo", ignoreCase = true))

            coordinator.launchAddMember(
                scope = this,
                state = state.value,
                newMember = Integrante("carla@hogar.cl", "Carla"),
                updateState = { transform -> state.value = transform(state.value) },
                emitSnackbar = { snackbars += it }
            )
            advanceUntilIdle()
            assertEquals(3, state.value.integrantes.size)
            assertTrue(state.value.integrantes.any { it.email == "carla@hogar.cl" })
        }

    @Test
    fun `RecurringExpenseCoordinator guarda, registra, deshace, omite y elimina cuentas fijas`() =
        runVmTest { dispatcher ->
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-rec", "Casa")
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            val recurringDao = FakeRecurringExpenseDao()
            val pendingDao = VmFakePendingMovimientoDao()
            var syncCount = 0
            val repo = RecurringExpenseRepository(
                recurringExpenseDao = recurringDao,
                pendingMovimientoDao = pendingDao,
                preferencesRepository = prefs,
                onEnqueueSync = { syncCount++ },
                defaultDispatcher = dispatcher
            )
            val coordinator = RecurringExpenseCoordinator(repo)

            // 1. Validación + creación
            val invalidMsg = coordinator.save(
                RecurringExpenseInput(
                    existingId = null,
                    descripcion = "",
                    categoria = "Cuentas y Servicios",
                    montoClp = 0L,
                    dayOfMonth = 5,
                    modoReparto = ModoReparto.IGUALES,
                    pagadoPor = "ana@hogar.cl"
                ),
                fallbackCategory = "Otros"
            )
            assertTrue(invalidMsg.isNotBlank())
            assertTrue(recurringDao.getByHousehold("sheet-rec").isEmpty())

            val savedMsg = coordinator.save(
                RecurringExpenseInput(
                    existingId = null,
                    descripcion = "Internet Fibra",
                    categoria = "Cuentas y Servicios",
                    montoClp = 29_990L,
                    dayOfMonth = 5,
                    modoReparto = ModoReparto.IGUALES,
                    pagadoPor = "ana@hogar.cl"
                ),
                fallbackCategory = "Otros"
            )
            assertTrue(savedMsg.contains("guardada", ignoreCase = true))
            val entity = recurringDao.getByHousehold("sheet-rec").single()

            val evaluated = EvaluatedRecurringExpense(
                entity = entity,
                dueDate = LocalDate.of(2026, 12, 5),
                status = RecurringMonthStatus.DUE_NOW
            )
            val uiState = NuevoGastoUiState(
                integrantes = listOf(
                    Integrante("ana@hogar.cl", "Ana"),
                    Integrante("beto@hogar.cl", "Beto")
                ),
                userEmail = "ana@hogar.cl",
                userName = "Ana"
            )

            // 2. registerNow + undoRegister (pendiente)
            val regResult = coordinator.registerNow(evaluated, uiState)
            assertTrue(regResult is RecurringRegisterSingleResult.Registered)
            assertEquals(1, pendingDao.countPending())
            assertEquals(1, syncCount)

            val undoAction = (regResult as RecurringRegisterSingleResult.Registered).undoAction
            val undoMsg = coordinator.undoRegister(undoAction)
            assertTrue(undoMsg.contains("deshecho", ignoreCase = true))
            assertEquals(0, pendingDao.countPending())

            // 3. skipForMonth + undoSkip
            val skipUndo = coordinator.skipForMonth(evaluated)
            assertNotNull(recurringDao.getByHousehold("sheet-rec").single().lastSkippedMesAnio)
            coordinator.undoSkip(skipUndo)
            assertEquals(null, recurringDao.getByHousehold("sheet-rec").single().lastSkippedMesAnio)

            // 4. registerAllDue registra en lote
            val summary = coordinator.observeSummary().first()
            val allState = uiState.copy(recurringSummary = summary)
            val allResult = coordinator.registerAllDue(allState)
            assertTrue(
                allResult is RecurringRegisterAllResult.Registered ||
                    allResult is RecurringRegisterAllResult.Ignored
            )

            // 5. toggleActive y delete
            coordinator.toggleActive(entity.id, active = false)
            assertFalse(recurringDao.getByHousehold("sheet-rec").single().isActive)
            val deleteMsg = coordinator.delete(entity.id)
            assertTrue(deleteMsg.contains("eliminada", ignoreCase = true))
            assertTrue(recurringDao.getByHousehold("sheet-rec").isEmpty())
        }
}

private class FakeBillSplitDao : BillSplitDao {
    private val items = MutableStateFlow<List<BillSplitEntity>>(emptyList())

    override fun observeAll(): Flow<List<BillSplitEntity>> = items

    override suspend fun getById(id: String): BillSplitEntity? =
        items.value.firstOrNull { it.id == id }

    override suspend fun upsert(entity: BillSplitEntity) {
        items.value = (items.value.filterNot { it.id == entity.id } + entity)
            .sortedByDescending { it.updatedAt }
    }

    override suspend fun deleteById(id: String) {
        items.value = items.value.filterNot { it.id == id }
    }

    override suspend fun deleteAll() {
        items.value = emptyList()
    }
}

private class FakeRecurringExpenseDao : RecurringExpenseDao {
    private val items = MutableStateFlow<List<RecurringExpenseEntity>>(emptyList())

    override fun observeByHousehold(spreadsheetId: String): Flow<List<RecurringExpenseEntity>> =
        items.map { list -> list.filter { it.spreadsheetId == spreadsheetId } }

    override suspend fun getByHousehold(spreadsheetId: String): List<RecurringExpenseEntity> =
        items.value.filter { it.spreadsheetId == spreadsheetId }

    override suspend fun upsert(entity: RecurringExpenseEntity) {
        items.value = items.value.filterNot { it.id == entity.id } + entity
    }

    override suspend fun setActive(id: String, isActive: Boolean) {
        items.value = items.value.map { if (it.id == id) it.copy(isActive = isActive) else it }
    }

    override suspend fun markApplied(id: String, mesAnio: String?) {
        items.value = items.value.map {
            if (it.id == id) it.copy(lastAppliedMesAnio = mesAnio) else it
        }
    }

    override suspend fun markAppliedBatch(ids: List<String>, mesAnio: String) {
        val set = ids.toSet()
        items.value = items.value.map {
            if (it.id in set) it.copy(lastAppliedMesAnio = mesAnio) else it
        }
    }

    override suspend fun markSkipped(id: String, mesAnio: String?) {
        items.value = items.value.map {
            if (it.id == id) it.copy(lastSkippedMesAnio = mesAnio) else it
        }
    }

    override suspend fun deleteById(id: String) {
        items.value = items.value.filterNot { it.id == id }
    }

    override suspend fun deleteByHousehold(spreadsheetId: String) {
        items.value = items.value.filterNot { it.spreadsheetId == spreadsheetId }
    }

    override suspend fun deleteAll() {
        items.value = emptyList()
    }
}
