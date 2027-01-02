package cl.cuadracasa.app

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.CsvExportRepository
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.GoogleApiProvider
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.HttpResponse
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.SheetsApiExecutor
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.balances.SaldosMovimientosViewModel
import cl.cuadracasa.app.ui.categories.CategoriasViewModel
import cl.cuadracasa.app.ui.data.DatosViewModel
import cl.cuadracasa.app.ui.navigation.MainTopBarViewModel
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import cl.cuadracasa.app.widget.CuadraCasaWidgetSnapshot
import cl.cuadracasa.app.widget.CuadraCasaWidgetUpdater
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FinancialViewModelsTest {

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
            setAccessToken("vm-test-token", hasDriveAccess = true)
        }
        return SheetsApiExecutor(
            googleApiProvider = GoogleApiProvider(transport, json),
            tokenRepository = tokenRepo,
            ioDispatcher = dispatcher
        )
    }

    @Test
    fun `DatosViewModel deletePending borra en reposo, marca tombstone en sync y restaura`() =
        runVmTest { dispatcher ->
            val transport = FakeHttpClientTransport.staticResponse(200, """{"values":[]}""")
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-datos", "Casa")
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)
            val pendingDao = VmFakePendingMovimientoDao()
            val syncStatusRepo = SyncStatusRepository(VmTestDataStore())
            var enqueuedSyncs = 0
            val syncScheduler = SyncScheduler(onEnqueue = { enqueuedSyncs++ })

            val vm = DatosViewModel(
                sheetsRepository = sheetsRepo,
                householdConfigRepository = householdRepo,
                preferencesRepository = prefs,
                pendingMovimientosRepository = PendingMovimientosRepository(pendingDao),
                crossTabNavigationRepository = CrossTabNavigationRepository(),
                syncStatusRepository = syncStatusRepo,
                syncScheduler = syncScheduler,
                csvExportRepository = CsvExportRepository(dispatcher),
                reauthCoordinator = ReauthCoordinator(),
                defaultDispatcher = dispatcher
            )

            val undoDeletes = mutableListOf<Movimiento>()
            val collectJob = backgroundScope.launch(dispatcher) {
                vm.undoableDeletes.collect { undoDeletes += it }
            }
            val uiJob = backgroundScope.launch(dispatcher) {
                vm.uiState.collect {}
            }

            // 1. En reposo (INACTIVO): deletePending borra físicamente
            val movIdle = sampleMovimiento("uuid-idle", "Panadería", 4_500L)
            pendingDao.insert(PendingMovimientoEntity.fromDomain(movIdle))
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.filteredPending.size)

            vm.deletePending(movIdle)
            advanceUntilIdle()
            assertNull(pendingDao.getByUuid("uuid-idle"))
            assertEquals(0, enqueuedSyncs)
            assertEquals(listOf("uuid-idle"), undoDeletes.map { it.idUuid })

            // 2. Durante SINCRONIZANDO: deletePending marca tombstone y encola sync
            val movInFlight = sampleMovimiento("uuid-inflight", "Farmacia", 12_000L)
            pendingDao.insert(PendingMovimientoEntity.fromDomain(movInFlight))
            syncStatusRepo.setSyncStatus(SyncStatus.SINCRONIZANDO)
            advanceUntilIdle()

            vm.deletePending(movInFlight)
            advanceUntilIdle()
            val persisted = pendingDao.getByUuid("uuid-inflight")
            assertTrue(
                "Debe persistir tombstone mientras sincroniza",
                persisted?.isDeletedPending == true
            )
            assertEquals(0, vm.uiState.value.filteredPending.size)
            assertEquals(1, enqueuedSyncs)

            // 3. restoreDeletedMovimiento revierte el tombstone y re-encola sync
            vm.restoreDeletedMovimiento(movInFlight)
            advanceUntilIdle()
            assertFalse(pendingDao.getByUuid("uuid-inflight")?.isDeletedPending ?: true)
            assertEquals(1, vm.uiState.value.filteredPending.size)
            assertEquals(2, enqueuedSyncs)

            collectJob.cancel()
            uiJob.cancel()
        }

    @Test
    fun `DatosViewModel updateSynced y deleteSynced mutan Sheets y actualizan estado`() =
        runVmTest { dispatcher ->
            val rows = mutableListOf(
                listOf(
                    "uuid-sync-1", "2026-12-15", "2026-12", "ana@hogar.cl", "Supermercado",
                    "Lider", "CLP", "20000", "1", "20000", "Partes iguales",
                    """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""", "ana@hogar.cl", "GASTO"
                )
            )
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Movimientos%21A2%3AA") -> {
                        val uuidsJson = rows.joinToString(",") { """["${it[0]}"]""" }
                        HttpResponse(200, """{"values":[$uuidsJson]}""")
                    }

                    req.method == "GET" && req.url.contains("Movimientos%21A2%3AN") -> {
                        val valuesJson = rows.joinToString(",") { row ->
                            "[" + row.joinToString(",") { cell ->
                                "\"${cell.replace("\"", "\\\"")}\""
                            } + "]"
                        }
                        HttpResponse(200, """{"values":[$valuesJson]}""")
                    }

                    req.method == "GET" && req.url.contains("Configuracion") ->
                        HttpResponse(
                            200,
                            """{"values":[["Email","Nombre","Saldo"],["ana@hogar.cl","Ana",0],["beto@hogar.cl","Beto",0]]}"""
                        )

                    req.method == "GET" && req.url.contains("fields=sheets.properties") ->
                        HttpResponse(
                            200,
                            """{"sheets":[{"properties":{"sheetId":42,"title":"Movimientos"}}]}"""
                        )

                    req.method == "PUT" && req.url.contains("Movimientos%21A2%3AN2") -> {
                        rows[0] = rows[0].toMutableList().apply {
                            this[5] = "Lider Express"
                            this[7] = "25000"
                            this[9] = "25000"
                        }
                        HttpResponse(200, "{}")
                    }

                    req.method == "POST" && req.url.contains(":batchUpdate") -> {
                        rows.clear()
                        HttpResponse(200, "{}")
                    }

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-sync", "Casa")
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)
            var syncEnqueues = 0

            val vm = DatosViewModel(
                sheetsRepository = sheetsRepo,
                householdConfigRepository = householdRepo,
                preferencesRepository = prefs,
                pendingMovimientosRepository = PendingMovimientosRepository(
                    VmFakePendingMovimientoDao()
                ),
                crossTabNavigationRepository = CrossTabNavigationRepository(),
                syncStatusRepository = SyncStatusRepository(VmTestDataStore()),
                syncScheduler = SyncScheduler(onEnqueue = { syncEnqueues++ }),
                csvExportRepository = CsvExportRepository(dispatcher),
                reauthCoordinator = ReauthCoordinator(),
                defaultDispatcher = dispatcher
            )

            val uiJob = backgroundScope.launch(dispatcher) { vm.uiState.collect {} }
            val undoDeletes = mutableListOf<Movimiento>()
            val undoJob = backgroundScope.launch(dispatcher) {
                vm.undoableDeletes.collect { undoDeletes += it }
            }

            vm.refresh(force = true)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.filteredSynced.size)

            val updated = vm.uiState.value.filteredSynced.single().copy(
                descripcion = "Lider Express",
                montoOriginal = 25_000.0,
                montoClp = 25_000L
            )
            vm.updateSynced(updated)
            advanceUntilIdle()
            assertEquals("Lider Express", vm.uiState.value.filteredSynced.single().descripcion)
            assertEquals(25_000L, vm.uiState.value.filteredSynced.single().montoClp)
            assertEquals(1, syncEnqueues)

            vm.deleteSynced(updated)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.filteredSynced.isEmpty())
            assertEquals(listOf("uuid-sync-1"), undoDeletes.map { it.idUuid })
            assertEquals(2, syncEnqueues)

            uiJob.cancel()
            undoJob.cancel()
        }

    @Test
    fun `SaldosMovimientosViewModel deduplica settleTransfers y aplica applyEqualSplitFallback`() =
        runVmTest { dispatcher ->
            var movDetalle = ""
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Movimientos%21A2%3AA") ->
                        HttpResponse(200, """{"values":[["uuid-legacy"]]}""")

                    req.method == "GET" && req.url.contains("Movimientos%21A2%3AN") ->
                        HttpResponse(
                            200,
                            """{"values":[["uuid-legacy","2026-12-10","2026-12","ana@hogar.cl","Supermercado","Compra sin detalle","CLP",20000,1,20000,"Partes iguales","${movDetalle.replace(
                                "\"",
                                "\\\""
                            )}","ana@hogar.cl","GASTO"]]}"""
                        )

                    req.method == "GET" && req.url.contains("Configuracion") ->
                        HttpResponse(
                            200,
                            """{"values":[["Email","Nombre","Saldo"],["ana@hogar.cl","Ana",0],["beto@hogar.cl","Beto",0]]}"""
                        )

                    req.method == "POST" && req.url.contains("values:batchUpdate") -> {
                        movDetalle = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}"""
                        HttpResponse(200, """{"totalUpdatedCells":1}""")
                    }

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-saldos", "Casa")
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)
            val pendingDao = VmFakePendingMovimientoDao()
            var syncEnqueues = 0

            val vm = SaldosMovimientosViewModel(
                sheetsRepository = sheetsRepo,
                householdConfigRepository = householdRepo,
                preferencesRepository = prefs,
                pendingMovimientosRepository = PendingMovimientosRepository(pendingDao),
                syncStatusRepository = SyncStatusRepository(VmTestDataStore()),
                syncScheduler = SyncScheduler(onEnqueue = { syncEnqueues++ }),
                topBarStateRepository = TopBarStateRepository(),
                reauthCoordinator = ReauthCoordinator(),
                defaultDispatcher = dispatcher
            )
            val uiJob = backgroundScope.launch(dispatcher) { vm.uiState.collect {} }

            vm.refresh(force = true)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.missingEqualSplitCount)

            // 1. applyEqualSplitFallback repara el gasto sin detalle y actualiza Liquidacion
            vm.applyEqualSplitFallback()
            advanceUntilIdle()
            assertEquals(0, vm.uiState.value.missingEqualSplitCount)
            assertTrue(
                transport.recordedRequests.any {
                    it.method == "POST" && it.url.contains("values:batchUpdate")
                }
            )

            // 2. settleTransfer registra una sola vez aunque se invoque dos veces seguidas
            val suggested = TransferenciaSugerida(
                deudor = "beto@hogar.cl",
                acreedor = "ana@hogar.cl",
                montoClp = 10_000L
            )
            vm.settleTransfer(suggested)
            vm.settleTransfer(suggested)
            advanceUntilIdle()
            assertEquals(1, pendingDao.countPending())
            assertEquals(1, syncEnqueues)

            // Reintentar con la transferencia ya en Room tampoco duplica
            vm.settleTransfer(suggested)
            advanceUntilIdle()
            assertEquals(1, pendingDao.countPending())
            assertEquals(1, syncEnqueues)

            uiJob.cancel()
        }

    @Test
    fun `CategoriasViewModel renameCategory valida duplicados y actualiza Sheets y Room`() =
        runVmTest { dispatcher ->
            var gastoCats = listOf("Supermercado", "Salud")
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Configuracion%21E2%3AF") -> {
                        val rowsJson = gastoCats.mapIndexed { idx, cat ->
                            val inc = if (idx == 0) "Sueldo" else ""
                            """["$cat","$inc"]"""
                        }.joinToString(",")
                        HttpResponse(200, """{"values":[$rowsJson]}""")
                    }

                    req.method == "GET" && req.url.contains("Movimientos%21A2%3AN") ->
                        HttpResponse(200, """{"values":[]}""")

                    req.method == "PUT" && req.url.contains("Configuracion%21E") -> {
                        gastoCats = listOf("Alimentos", "Salud")
                        HttpResponse(200, "{}")
                    }

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-cats", "Casa")
            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)
            val pendingDao = VmFakePendingMovimientoDao()
            pendingDao.insert(
                PendingMovimientoEntity.fromDomain(
                    sampleMovimiento("uuid-cat-1", "Jumbo", 18_000L, categoria = "Supermercado")
                )
            )

            val vm = CategoriasViewModel(
                householdConfigRepository = householdRepo,
                sheetsRepository = sheetsRepo,
                preferencesRepository = prefs,
                pendingMovimientosRepository = PendingMovimientosRepository(pendingDao),
                reauthCoordinator = ReauthCoordinator()
            )

            vm.loadCategories(force = true)
            advanceUntilIdle()
            assertEquals(listOf("Supermercado", "Salud"), vm.uiState.value.gastos)

            // Rechaza duplicado sin tocar red
            val reqsBefore = transport.recordedRequests.size
            vm.renameCategory("Supermercado", "salud")
            advanceUntilIdle()
            assertEquals(reqsBefore, transport.recordedRequests.size)
            assertTrue(vm.snackbarMessages.first().contains("Ya existe", ignoreCase = true))

            // Renombre válido actualiza Configuracion y Room pendientes
            vm.renameCategory("Supermercado", "Alimentos")
            advanceUntilIdle()
            assertEquals(listOf("Alimentos", "Salud"), vm.uiState.value.gastos)
            assertEquals("Alimentos", pendingDao.getByUuid("uuid-cat-1")?.categoria)
            assertTrue(vm.snackbarMessages.first().contains("actualizada", ignoreCase = true))
        }

    @Test
    fun `PendingMovimientosRepository encapsula CRUD, tombstones y transacciones atomicas`() =
        runVmTest {
            val pendingDao = VmFakePendingMovimientoDao()
            var txCalls = 0
            val repo = PendingMovimientosRepository(
                pendingMovimientoDao = pendingDao,
                transactionRunner = { block ->
                    txCalls++
                    block()
                }
            )
            val mov = sampleMovimiento("uuid-repo-1", "Feria", 9_000L, categoria = "Supermercado")

            // Insert simple sin side-effects no abre transacción
            repo.insert(mov)
            assertEquals(0, txCalls)
            assertEquals(1, repo.countPending())
            assertEquals(1, repo.observePendingCount().first())
            assertEquals(listOf("uuid-repo-1"), repo.getPendingBatch().map { it.idUuid })
            assertTrue(
                repo.hasMatchingRecent(
                    fecha = mov.fecha,
                    montoClp = mov.montoClp,
                    descripcion = "  feria ",
                    tipoMovimiento = TipoMovimiento.GASTO
                )
            )

            // Insert con callback ejecuta dentro de transactionRunner
            val mov2 = sampleMovimiento("uuid-repo-2", "Farmacia", 12_000L, categoria = "Salud")
            var sideEffectRan = false
            repo.insert(mov2) { sideEffectRan = true }
            assertEquals(1, txCalls)
            assertTrue(sideEffectRan)
            assertEquals(2, repo.countPending())

            // Update y rename
            assertTrue(repo.updatePendingIfUnsynced(mov.copy(montoClp = 10_500L)))
            val updatedMov = repo.observePending().first().first { it.idUuid == mov.idUuid }
            assertEquals(10_500L, updatedMov.montoClp)
            assertEquals(1, repo.renameCategory("Supermercado", "Alimentos", TipoMovimiento.GASTO))
            assertEquals("Alimentos", pendingDao.getByUuid(mov.idUuid)?.categoria)

            // Tombstone oculta del conteo UI pero permanece en conteo de sync
            assertTrue(repo.deletePending(mov.idUuid, markAsTombstone = true))
            assertEquals(1, repo.countPending(includeTombstones = false))
            assertEquals(2, repo.countPending(includeTombstones = true))

            // Borrado físico elimina fila por completo
            assertTrue(repo.deletePending(mov2.idUuid, markAsTombstone = false))
            assertEquals(0, repo.countPending(includeTombstones = false))
            assertEquals(1, repo.countPending(includeTombstones = true))

            // insertAll vacío no falla y lote inserta todos
            repo.insertAll(emptyList())
            repo.insertAll(listOf(sampleMovimiento("uuid-repo-3", "Luz", 25_000L)))
            assertEquals(1, repo.countPending())
        }

    @Test
    fun `MainTopBarViewModel limpia saldo y widget al cambiar de hogar`() =
        runVmTest { dispatcher ->
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.url.contains("mindicador") ->
                        HttpResponse(200, """{"serie":[{"valor":950.0}]}""")

                    req.url.contains("sheet-b") && req.url.contains("Liquidacion") ->
                        HttpResponse(200, """{"values":[["ana@hogar.cl",0,0,42000]]}""")

                    req.url.contains("Liquidacion") ->
                        HttpResponse(200, """{"values":[["ana@hogar.cl",0,0,15000]]}""")

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            prefs.saveSpreadsheetId("sheet-a", "Casa A")
            prefs.saveSpreadsheetId("sheet-b", "Casa B")
            prefs.saveSpreadsheetId("sheet-a", "Casa A")

            var widgetClears = 0
            val widgetSnapshots = mutableListOf<CuadraCasaWidgetSnapshot>()
            val widgetUpdater = CuadraCasaWidgetUpdater(
                ioDispatcher = dispatcher,
                onUpdate = { widgetSnapshots += it },
                onClear = { widgetClears++ }
            )
            val topBarRepo = TopBarStateRepository()
            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val vm = MainTopBarViewModel(
                topBarStateRepository = topBarRepo,
                crossTabNavigationRepository = CrossTabNavigationRepository(),
                mindicadorClient = MindicadorClient(transport, prefs, dispatcher),
                sheetsRepository = sheetsRepo,
                preferencesRepository = prefs,
                widgetUpdater = widgetUpdater,
                syncStatusRepository = SyncStatusRepository(VmTestDataStore())
            )
            val uiJob = backgroundScope.launch(dispatcher) { vm.uiState.collect {} }

            advanceUntilIdle()
            assertEquals("Casa A", vm.uiState.value.activeHouseholdName)
            assertTrue(vm.uiState.value.hasMultipleHouseholds)

            // Cambiar de hogar -> limpia widget y refresca saldo del nuevo hogar
            prefs.saveSpreadsheetId("sheet-b", "Casa B")
            advanceUntilIdle()
            assertTrue("Debe limpiar widget al cambiar hogar", widgetClears >= 1)
            assertEquals("Casa B", vm.uiState.value.activeHouseholdName)
            assertEquals(42_000L, vm.uiState.value.metrics.userNetBalanceClp)
            assertEquals(42_000L, widgetSnapshots.lastOrNull()?.userBalanceClp)

            uiJob.cancel()
        }

    private fun sampleMovimiento(
        idUuid: String,
        descripcion: String,
        montoClp: Long,
        categoria: String = "Supermercado"
    ) = Movimiento(
        idUuid = idUuid,
        fecha = "2026-12-15",
        mesAnio = "2026-12",
        pagadoPor = "ana@hogar.cl",
        categoria = categoria,
        descripcion = descripcion,
        moneda = Moneda.CLP,
        montoOriginal = montoClp.toDouble(),
        tipoCambio = 1.0,
        montoClp = montoClp,
        modoReparto = ModoReparto.IGUALES,
        detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
        registradoPor = "ana@hogar.cl",
        tipoMovimiento = TipoMovimiento.GASTO
    )
}

internal class VmTestDataStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
    private val state = MutableStateFlow(initial)
    override val data: Flow<Preferences> = state

    override suspend fun updateData(
        transform: suspend (t: Preferences) -> Preferences
    ): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}

internal class VmFakePendingMovimientoDao : PendingMovimientoDao {
    private val itemsFlow = MutableStateFlow<List<PendingMovimientoEntity>>(emptyList())

    override suspend fun insert(entity: PendingMovimientoEntity) {
        itemsFlow.value = itemsFlow.value.filterNot { it.idUuid == entity.idUuid } + entity
    }

    override suspend fun insertAll(entities: List<PendingMovimientoEntity>) {
        entities.forEach { insert(it) }
    }

    override suspend fun getPendingBatch(limit: Int): List<PendingMovimientoEntity> =
        itemsFlow.value.filterNot { it.isDeletedPending }.take(limit)

    override suspend fun getSyncBatch(limit: Int): List<PendingMovimientoEntity> =
        itemsFlow.value.take(limit)

    override suspend fun updatePendingIfUnsynced(
        idUuid: String,
        fecha: String,
        mesAnio: String,
        pagadoPor: String,
        categoria: String,
        descripcion: String,
        moneda: String,
        montoOriginal: Double,
        tipoCambio: Double,
        montoClp: Long,
        modoReparto: String,
        detalleRepartoJson: String,
        tipoMovimiento: String
    ): Int {
        var updated = 0
        itemsFlow.value = itemsFlow.value.map {
            if (it.idUuid == idUuid && !it.isDeletedPending) {
                updated++
                it.copy(
                    fecha = fecha,
                    mesAnio = mesAnio,
                    pagadoPor = pagadoPor,
                    categoria = categoria,
                    descripcion = descripcion,
                    moneda = moneda,
                    montoOriginal = montoOriginal,
                    tipoCambio = tipoCambio,
                    montoClp = montoClp,
                    modoReparto = modoReparto,
                    detalleRepartoJson = detalleRepartoJson,
                    tipoMovimiento = tipoMovimiento
                )
            } else {
                it
            }
        }
        return updated
    }

    override suspend fun getByUuid(idUuid: String): PendingMovimientoEntity? =
        itemsFlow.value.firstOrNull { it.idUuid == idUuid }

    override suspend fun deleteIfUnchanged(
        idUuid: String,
        fecha: String,
        mesAnio: String,
        pagadoPor: String,
        categoria: String,
        descripcion: String,
        moneda: String,
        montoOriginal: Double,
        tipoCambio: Double,
        montoClp: Long,
        modoReparto: String,
        detalleRepartoJson: String,
        tipoMovimiento: String
    ): Int {
        val before = itemsFlow.value.size
        itemsFlow.value = itemsFlow.value.filterNot {
            !it.isDeletedPending &&
                it.idUuid == idUuid &&
                it.fecha == fecha &&
                it.mesAnio == mesAnio &&
                it.pagadoPor == pagadoPor &&
                it.categoria == categoria &&
                it.descripcion == descripcion &&
                it.moneda == moneda &&
                it.montoOriginal == montoOriginal &&
                it.tipoCambio == tipoCambio &&
                it.montoClp == montoClp &&
                it.modoReparto == modoReparto &&
                it.detalleRepartoJson == detalleRepartoJson &&
                it.tipoMovimiento == tipoMovimiento
        }
        return before - itemsFlow.value.size
    }

    override suspend fun getExistingUuids(uuids: List<String>): List<String> {
        val set = uuids.toSet()
        return itemsFlow.value
            .filterNot { it.isDeletedPending }
            .map { it.idUuid }
            .filter { it in set }
    }

    override suspend fun deleteByUuids(uuids: List<String>): Int {
        val before = itemsFlow.value.size
        val set = uuids.toSet()
        itemsFlow.value = itemsFlow.value.filterNot { it.idUuid in set }
        return before - itemsFlow.value.size
    }

    override suspend fun countPending(): Int = itemsFlow.value.count { !it.isDeletedPending }

    override suspend fun countPendingForSync(): Int = itemsFlow.value.size

    override fun observePendingCount(): Flow<Int> =
        itemsFlow.map { list -> list.count { !it.isDeletedPending } }

    override fun observePending(): Flow<List<PendingMovimientoEntity>> =
        itemsFlow.map { list -> list.filterNot { it.isDeletedPending } }

    override suspend fun renameCategory(
        oldName: String,
        newName: String,
        tipoMovimiento: String
    ): Int {
        var updated = 0
        itemsFlow.value = itemsFlow.value.map {
            if (!it.isDeletedPending &&
                it.categoria.equals(oldName, ignoreCase = true) &&
                it.tipoMovimiento.equals(tipoMovimiento, ignoreCase = true)
            ) {
                updated++
                it.copy(categoria = newName)
            } else {
                it
            }
        }
        return updated
    }

    override suspend fun countMatchingRecent(
        fecha: String,
        montoClp: Long,
        descripcion: String,
        tipoMovimiento: String
    ): Int = itemsFlow.value.count {
        !it.isDeletedPending &&
            it.fecha == fecha &&
            it.montoClp == montoClp &&
            it.descripcion.trim().equals(descripcion.trim(), ignoreCase = true) &&
            it.tipoMovimiento.equals(tipoMovimiento, ignoreCase = true)
    }

    override suspend fun markDeletedPending(idUuid: String): Int {
        var updated = 0
        itemsFlow.value = itemsFlow.value.map {
            if (it.idUuid == idUuid && !it.isDeletedPending) {
                updated++
                it.copy(isDeletedPending = true)
            } else {
                it
            }
        }
        return updated
    }

    override suspend fun deleteTombstoneByUuid(idUuid: String): Int {
        val before = itemsFlow.value.size
        itemsFlow.value = itemsFlow.value.filterNot { it.idUuid == idUuid && it.isDeletedPending }
        return before - itemsFlow.value.size
    }

    override suspend fun deleteByUuid(idUuid: String): Int {
        val before = itemsFlow.value.size
        itemsFlow.value = itemsFlow.value.filterNot { it.idUuid == idUuid }
        return before - itemsFlow.value.size
    }

    override suspend fun deleteAll() {
        itemsFlow.value = emptyList()
    }
}
