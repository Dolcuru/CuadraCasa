package cl.cuadracasa.app

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.work.ListenableWorker
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.GoogleApiProvider
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.HouseholdFullException
import cl.cuadracasa.app.data.remote.HttpRequest
import cl.cuadracasa.app.data.remote.HttpResponse
import cl.cuadracasa.app.data.remote.MovimientoNotFoundException
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsApiExecutor
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.sync.SyncMovimientosWorker
import cl.cuadracasa.app.data.sync.SyncStepOutcome
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineSyncChaosTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val noopLog: (String, Throwable) -> Unit = { _, _ -> }

    private fun buildExecutor(
        transport: FakeHttpClientTransport,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher
    ): SheetsApiExecutor {
        val tokenRepo = TokenRepository().apply {
            setAccessToken("chaos-token", hasDriveAccess = true)
        }
        return SheetsApiExecutor(
            googleApiProvider = GoogleApiProvider(transport, json),
            tokenRepository = tokenRepo,
            ioDispatcher = dispatcher
        )
    }

    @Test
    fun `runSyncStep reintenta en 429, 5xx y timeout hasta limite y luego falla`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transientTriggers: List<suspend (HttpRequest) -> HttpResponse> = listOf(
            { HttpResponse(429, """{"error":{"message":"Rate limit"}}""") },
            { HttpResponse(500, """{"error":{"message":"Internal error"}}""") },
            { HttpResponse(503, """{"error":{"message":"Backend unavailable"}}""") },
            { throw SocketTimeoutException("read timed out") }
        )

        for (trigger in transientTriggers) {
            val transport = FakeHttpClientTransport(trigger)
            val executor = buildExecutor(transport, dispatcher)
            val sheetsRepo = SheetsRepository(executor, dispatcher)

            val retryStatuses = mutableListOf<SyncStatus>()
            val retryOutcome = SyncMovimientosWorker.runSyncStep(
                stepName = "chaos-retry",
                runAttemptCount = SyncMovimientosWorker.MAX_RETRY_ATTEMPTS - 1,
                setStatus = { retryStatuses.add(it) },
                logWarn = noopLog,
                logError = noopLog
            ) {
                sheetsRepo.getMovimientos("sheet-1")
            }
            assertEquals(SyncStatus.INACTIVO, retryStatuses.last())
            assertEquals(
                ListenableWorker.Result.retry(),
                (retryOutcome as SyncStepOutcome.Terminal).result
            )

            val exhaustedStatuses = mutableListOf<SyncStatus>()
            val exhaustedOutcome = SyncMovimientosWorker.runSyncStep(
                stepName = "chaos-exhausted",
                runAttemptCount = SyncMovimientosWorker.MAX_RETRY_ATTEMPTS,
                setStatus = { exhaustedStatuses.add(it) },
                logWarn = noopLog,
                logError = noopLog
            ) {
                sheetsRepo.getMovimientos("sheet-1")
            }
            assertEquals(SyncStatus.ERROR_REINTENTAR_MANUAL, exhaustedStatuses.last())
            assertEquals(
                ListenableWorker.Result.failure(),
                (exhaustedOutcome as SyncStepOutcome.Terminal).result
            )
        }
    }

    @Test
    fun `runSyncStep falla sin reintentar en 403 solo lectura y 404 inexistente`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        for (statusCode in listOf(403, 404)) {
            val transport = FakeHttpClientTransport.staticResponse(
                statusCode = statusCode,
                body = """{"error":{"code":$statusCode,"message":"Denied or missing"}}"""
            )
            val executor = buildExecutor(transport, dispatcher)
            val sheetsRepo = SheetsRepository(executor, dispatcher)

            val directError = runCatching { sheetsRepo.getMovimientos("sheet-x") }.exceptionOrNull()
            assertTrue(directError is SheetAccessDeniedException)
            assertEquals(statusCode, (directError as SheetAccessDeniedException).statusCode)

            val statuses = mutableListOf<SyncStatus>()
            val outcome = SyncMovimientosWorker.runSyncStep(
                stepName = "chaos-$statusCode",
                runAttemptCount = 0,
                setStatus = { statuses.add(it) },
                logWarn = noopLog,
                logError = noopLog
            ) {
                sheetsRepo.getMovimientos("sheet-x")
            }
            assertEquals(SyncStatus.ERROR_REINTENTAR_MANUAL, statuses.last())
            assertEquals(
                ListenableWorker.Result.failure(),
                (outcome as SyncStepOutcome.Terminal).result
            )
        }
    }

    @Test
    fun `runSyncStep restablece estado INACTIVO y propaga CancellationException`() = runTest {
        val statuses = mutableListOf<SyncStatus>()
        val thrown = runCatching {
            SyncMovimientosWorker.runSyncStep<Unit>(
                stepName = "chaos-cancel",
                runAttemptCount = 0,
                setStatus = { statuses.add(it) },
                logWarn = noopLog,
                logError = noopLog
            ) {
                throw CancellationException("worker cancelled")
            }
        }.exceptionOrNull()

        assertTrue(thrown is CancellationException)
        assertEquals(listOf(SyncStatus.INACTIVO), statuses)
    }

    @Test
    fun `planPendingBatchWithRemote clasifica duplicados, editados y nuevos`() {
        val unchanged = pendingEntity(idUuid = "UUID-1", descripcion = "Lider", montoClp = 15_000L)
        val editedLocally = pendingEntity(
            idUuid = "UUID-2",
            descripcion = "Jumbo editado",
            montoClp = 28_000L
        )
        val brandNew = pendingEntity(idUuid = "UUID-3", descripcion = "Farmacia", montoClp = 9_500L)

        val remoteEdited = editedLocally.toDomain().copy(
            descripcion = "Jumbo original",
            montoClp = 22_000L
        )
        val existingByUuid = mapOf(
            "uuid-1" to unchanged.toDomain(),
            "uuid-2" to remoteEdited
        )

        val plan = SyncMovimientosWorker.planPendingBatchWithRemote(
            batch = listOf(unchanged, editedLocally, brandNew),
            existingByUuid = existingByUuid
        )

        assertEquals(listOf("UUID-1"), plan.unchangedInSheetEntities.map { it.idUuid })
        assertEquals(listOf("UUID-2"), plan.modifiedInSheetEntities.map { it.idUuid })
        assertEquals(listOf("UUID-3"), plan.toSendEntities.map { it.idUuid })
    }

    @Test
    fun `cache de separador no se envenena en fallo transitorio y se aisla por casa`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val localeCallCount = AtomicInteger(0)
        val transport = FakeHttpClientTransport { req ->
            when {
                req.method == "GET" && req.url.contains("fields=properties.locale") -> {
                    val call = localeCallCount.incrementAndGet()
                    when {
                        req.url.contains("casa-cl") && call == 1 ->
                            HttpResponse(503, """{"error":{"message":"Transient"}}""")

                        req.url.contains("casa-cl") ->
                            HttpResponse(200, """{"properties":{"locale":"es_CL"}}""")

                        else ->
                            HttpResponse(200, """{"properties":{"locale":"en_US"}}""")
                    }
                }

                req.method == "POST" && req.url.contains(":append") ->
                    HttpResponse(200, "{}")

                req.method == "GET" && req.url.contains("/values/") ->
                    HttpResponse(200, """{"values":[]}""")

                else -> HttpResponse(200, "{}")
            }
        }
        val sheetsRepo = SheetsRepository(buildExecutor(transport, dispatcher), dispatcher)

        // 1. Primer intento en casa-cl falla la sonda de locale (503) -> propaga RetryableApiException
        // sin corromper la hoja con ',' ni envenenar la caché de separadores.
        val firstError = runCatching {
            sheetsRepo.createCurrentMonthPresupuestoRows(
                spreadsheetId = "casa-cl",
                currentMonth = "2026-12",
                categories = listOf("Supermercado")
            )
        }.exceptionOrNull()
        assertTrue(firstError is RetryableApiException)
        assertTrue(transport.recordedRequests.none { it.url.contains(":append") })

        // 2. Segundo intento en casa-cl reintenta sonda y cachea ';' (es_CL)
        sheetsRepo.createCurrentMonthPresupuestoRows("casa-cl", "2026-12", listOf("Salud"))
        val secondAppendBody = transport.recordedRequests
            .last { it.url.contains(":append") }.body.orEmpty()
        assertTrue(secondAppendBody.contains("SUMPRODUCT("))
        assertTrue(secondAppendBody.contains(";"))
        val callsAfterClCache = localeCallCount.get()
        assertEquals(2, callsAfterClCache)

        // 3. Tercer intento en casa-cl usa caché (sin nueva consulta de locale)
        sheetsRepo.createCurrentMonthPresupuestoRows("casa-cl", "2026-12", listOf("Transporte"))
        assertEquals(callsAfterClCache, localeCallCount.get())

        // 4. Casa distinta (en_US) consulta su propio locale y usa ','
        sheetsRepo.createCurrentMonthPresupuestoRows("casa-us", "2026-12", listOf("Groceries"))
        val usAppendBody = transport.recordedRequests
            .last { it.url.contains(":append") }.body.orEmpty()
        assertTrue(usAppendBody.contains(","))
        assertEquals(callsAfterClCache + 1, localeCallCount.get())

        // 5. notifyDataSourceChanged limpia cachés y fuerza reconsulta en siguiente ciclo
        val versionBefore = sheetsRepo.dataVersion
        sheetsRepo.notifyDataSourceChanged()
        assertTrue(sheetsRepo.dataVersion > versionBefore)
        sheetsRepo.createCurrentMonthPresupuestoRows("casa-cl", "2026-12", listOf("Ocio"))
        assertEquals(callsAfterClCache + 2, localeCallCount.get())
    }

    @Test
    fun `withWriteLock resiste 8 coroutines concurrentes y libera el mutex tras una excepcion`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val sheetsRepo = SheetsRepository(
                buildExecutor(FakeHttpClientTransport(), dispatcher),
                dispatcher
            )
            val inFlight = AtomicInteger(0)
            val maxInFlight = AtomicInteger(0)
            val completed = AtomicInteger(0)

            coroutineScope {
                val jobs = (1..8).map { idx ->
                    async {
                        runCatching {
                            sheetsRepo.withWriteLock {
                                val current = inFlight.incrementAndGet()
                                maxInFlight.accumulateAndGet(current, ::maxOf)
                                delay(10)
                                if (idx == 3) {
                                    inFlight.decrementAndGet()
                                    throw IllegalStateException("fallo inyectado")
                                }
                                completed.incrementAndGet()
                                inFlight.decrementAndGet()
                            }
                        }
                    }
                }
                jobs.awaitAll()
            }

            assertEquals(1, maxInFlight.get())
            assertEquals(7, completed.get())
        }

    @Test
    fun `createHouseholdSpreadsheet hace rollback en Drive si falla inicializacion`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = FakeHttpClientTransport { req ->
            when {
                req.method == "POST" && req.url.endsWith("/v4/spreadsheets") ->
                    HttpResponse(
                        200,
                        """{"spreadsheetId":"sheet-orphan","properties":{"locale":"es_CL"}}"""
                    )

                req.method == "POST" && req.url.contains("values:batchUpdate") ->
                    HttpResponse(500, """{"error":{"message":"Write failure"}}""")

                req.method == "DELETE" && req.url.endsWith("/drive/v3/files/sheet-orphan") ->
                    HttpResponse(204, "")

                else -> HttpResponse(200, "{}")
            }
        }
        val executor = buildExecutor(transport, dispatcher)
        val prefs = PreferencesRepository(ChaosPreferencesDataStore(), dispatcher)
        val sheetsRepo = SheetsRepository(executor, dispatcher)
        val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)

        val thrown = runCatching {
            householdRepo.createHouseholdSpreadsheet(
                creatorEmail = "ana@hogar.cl",
                creatorName = "Ana",
                additionalEmails = listOf("beto@hogar.cl"),
                houseName = "Casa Fallida"
            )
        }.exceptionOrNull()

        assertTrue(thrown is RetryableApiException)
        assertTrue(
            "Debe eliminar la planilla huérfana en Drive",
            transport.recordedRequests.any {
                it.method == "DELETE" && it.url.endsWith("/drive/v3/files/sheet-orphan")
            }
        )
        assertNull(prefs.getSpreadsheetId())
    }

    @Test
    fun `linkExistingSpreadsheet resuelve carrera de 2 dispositivos y detecta hogar lleno`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var getConfigCall = 0
            val raceTransport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("/values/Configuracion") -> {
                        getConfigCall++
                        when (getConfigCall) {
                            1 -> HttpResponse(
                                200,
                                """{"values":[["Email","Nombre","Saldo"],["ana@hogar.cl","Ana",0]]}"""
                            )

                            // Otro dispositivo ganó la fila 3 justo antes de la verificación
                            2 -> HttpResponse(
                                200,
                                """{"values":[["Email","Nombre","Saldo"],""" +
                                    """["ana@hogar.cl","Ana",0],["carla@hogar.cl","Carla",0]]}"""
                            )

                            // Segundo intento lee 2 miembros y tras escribir en fila 4 verifica OK
                            3 -> HttpResponse(
                                200,
                                """{"values":[["Email","Nombre","Saldo"],""" +
                                    """["ana@hogar.cl","Ana",0],["carla@hogar.cl","Carla",0]]}"""
                            )

                            else -> HttpResponse(
                                200,
                                """{"values":[["Email","Nombre","Saldo"],""" +
                                    """["ana@hogar.cl","Ana",0],["carla@hogar.cl","Carla",0],""" +
                                    """["beto@hogar.cl","Beto",0]]}"""
                            )
                        }
                    }

                    req.method == "PUT" -> HttpResponse(200, "{}")

                    else -> HttpResponse(200, "{}")
                }
            }
            val raceExecutor = buildExecutor(raceTransport, dispatcher)
            val racePrefs = PreferencesRepository(ChaosPreferencesDataStore(), dispatcher)
            val raceSheets = SheetsRepository(raceExecutor, dispatcher)
            val raceHousehold = HouseholdConfigRepository(
                raceExecutor,
                racePrefs,
                raceSheets,
                dispatcher
            )

            raceHousehold.linkExistingSpreadsheet(
                spreadsheetId = "sheet-race",
                userEmail = "beto@hogar.cl",
                userName = "Beto",
                houseName = "Casa Carrera"
            )
            assertEquals("sheet-race", racePrefs.getSpreadsheetId())
            val putUrls = raceTransport.recordedRequests
                .filter { it.method == "PUT" }
                .map { it.url }
            assertEquals(2, putUrls.size)
            assertTrue(putUrls[0].contains("A3%3AC3"))
            assertTrue(putUrls[1].contains("A4%3AC4"))

            // Hogar lleno (11 integrantes en A2:C12) -> HouseholdFullException sin PUT
            val fullRows = buildString {
                append("""{"values":[["Email","Nombre","Saldo"]""")
                for (i in 1..Constants.MAX_HOUSEHOLD_MEMBERS) {
                    append(""",["u$i@hogar.cl","User $i",0]""")
                }
                append("]}")
            }
            val fullTransport = FakeHttpClientTransport.staticResponse(200, fullRows)
            val fullExecutor = buildExecutor(fullTransport, dispatcher)
            val fullPrefs = PreferencesRepository(ChaosPreferencesDataStore(), dispatcher)
            val fullRepo = HouseholdConfigRepository(
                fullExecutor,
                fullPrefs,
                SheetsRepository(fullExecutor, dispatcher),
                dispatcher
            )
            val fullErr = runCatching {
                fullRepo.linkExistingSpreadsheet("sheet-full", "extra@hogar.cl", "Extra")
            }.exceptionOrNull()
            assertTrue(fullErr is HouseholdFullException)
            assertTrue(fullTransport.recordedRequests.none { it.method == "PUT" })
        }

    @Test
    fun `archiveMovimientosToHistorySheet aborta antes de limpiar Movimientos si falta UUID`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("fields=sheets.properties") ->
                        HttpResponse(
                            200,
                            """{"sheets":[{"properties":{"sheetId":1,"title":"Movimientos"}},""" +
                                """{"properties":{"sheetId":2,"title":"Historico_2024"}}]}"""
                        )

                    req.method == "GET" && req.url.contains("Historico_2024%211%3A1") ->
                        HttpResponse(
                            200,
                            """{"values":[[${Constants.MOVIMIENTOS_HEADERS.joinToString(",") {
                                "\"$it\""
                            }}]]}"""
                        )

                    // Simula fallo silencioso remoto: solo quedó archivado uuid-a y falta uuid-b
                    req.method == "GET" && req.url.contains("Historico_2024%21A2%3AA") ->
                        HttpResponse(200, """{"values":[["uuid-a"]]}""")

                    else -> HttpResponse(200, "{}")
                }
            }
            val sheetsRepo = SheetsRepository(buildExecutor(transport, dispatcher), dispatcher)
            val toArchive = listOf(
                movimiento("uuid-a", "2024-06-10"),
                movimiento("uuid-b", "2024-06-11")
            )

            val thrown = runCatching {
                sheetsRepo.archiveMovimientosToHistorySheet(
                    spreadsheetId = "sheet-arch",
                    targetSheetTitle = "Historico_2024",
                    movimientosToArchive = toArchive,
                    fetchIntegrantes = { listOf(Integrante("ana@hogar.cl", "Ana")) }
                )
            }.exceptionOrNull()

            assertTrue(thrown is IllegalStateException)
            assertTrue(
                "No debe tocar Movimientos si la verificación de destino falló",
                transport.recordedRequests.none {
                    it.url.contains(":batchUpdate") &&
                        it.body.orEmpty().contains("deleteDimension")
                }
            )
        }

    @Test
    fun `loadPresupuesto no corrompe formulas es_CL ante error 503 al consultar locale`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var localeCalls = 0
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Presupuesto%21A1%3AG") ->
                        HttpResponse(
                            200,
                            """{"values":[["Categoria","Presupuesto","Mes","Gastado","Disp","Pct","Upd"],["Supermercado",200000,"2026-12","#ERROR!",0,0,"2026-12-01"]]}"""
                        )

                    req.method == "GET" && req.url.contains("Presupuesto%21D2%3AD") ->
                        HttpResponse(
                            200,
                            """{"values":[["=SUMIFS(Movimientos!J:J,Movimientos!E:E,A2)"]]}"""
                        )

                    req.method == "GET" && req.url.contains("fields=properties.locale") -> {
                        localeCalls++
                        if (localeCalls == 1) {
                            HttpResponse(503, """{"error":{"message":"backend error"}}""")
                        } else {
                            HttpResponse(200, """{"properties":{"locale":"es_CL"}}""")
                        }
                    }

                    req.method == "POST" && req.url.contains("values:batchUpdate") ->
                        HttpResponse(200, """{"totalUpdatedCells":3}""")

                    else -> HttpResponse(200, "{}")
                }
            }
            val sheetsRepo = SheetsRepository(buildExecutor(transport, dispatcher), dispatcher)

            // 1° intento: 503 en properties.locale debe fallar como RetryableApiException
            // y NO escribir fórmulas con ',' ni marcar la planilla como reparada.
            val firstError = runCatching {
                sheetsRepo.loadPresupuesto("sheet-es-cl")
            }.exceptionOrNull()
            assertTrue(
                "Se esperaba RetryableApiException ante 503 en locale, pero fue $firstError",
                firstError is RetryableApiException
            )
            assertTrue(
                "No debe ejecutar values:batchUpdate tras 503 en locale",
                transport.recordedRequests.none { it.url.contains("values:batchUpdate") }
            )

            // 2° intento: locale es_CL disponible -> repara con ';'
            sheetsRepo.loadPresupuesto("sheet-es-cl")
            val repairRequest = transport.recordedRequests.firstOrNull {
                it.url.contains("values:batchUpdate")
            }
            assertTrue("Debe reparar fórmulas al recuperarse locale", repairRequest != null)
            assertTrue(
                "Las fórmulas reparadas deben usar ';' para es_CL",
                repairRequest!!.body.orEmpty().contains(";")
            )
        }

    @Test
    fun `planPendingBatchWithRemote separa tombstones y processTombstoneStep preserva en error`() =
        runTest {
            val active =
                pendingEntity(idUuid = "UUID-ACTIVO", descripcion = "Lider", montoClp = 12_000L)
            val tombstone = pendingEntity(
                idUuid = "UUID-BORRAR",
                descripcion = "Cancelado en vuelo",
                montoClp = 8_000L
            ).copy(isDeletedPending = true)

            val plan = SyncMovimientosWorker.planPendingBatchWithRemote(
                batch = listOf(active, tombstone),
                existingByUuid = mapOf("uuid-borrar" to tombstone.toDomain())
            )
            assertEquals(listOf("UUID-BORRAR"), plan.deletedPendingEntities.map { it.idUuid })
            assertEquals(listOf("UUID-ACTIVO"), plan.toSendEntities.map { it.idUuid })
            assertTrue(plan.unchangedInSheetEntities.isEmpty())
            assertTrue(plan.modifiedInSheetEntities.isEmpty())

            // 1. Si el borrado remoto falla con 503 (reintentable), NO se borra el tombstone localmente
            var deletedLocally = false
            val retryResult = SyncMovimientosWorker.processTombstoneStep(
                idUuid = tombstone.idUuid,
                executeRemoteDelete = {
                    SyncMovimientosWorker.runSyncStep(
                        stepName = "tombstone-503",
                        runAttemptCount = 0,
                        setStatus = {},
                        logWarn = noopLog,
                        logError = noopLog
                    ) {
                        throw RetryableApiException(statusCode = 503, message = "503 temporal")
                    }
                },
                onConfirmed = { deletedLocally = true }
            )
            assertEquals(ListenableWorker.Result.retry(), retryResult)
            assertTrue("Tombstone debe persistir hasta confirmación remota", !deletedLocally)

            // 2. Si el registro ya no existe en Sheets (MovimientoNotFoundException), se confirma idempotente
            var confirmedId: String? = null
            val notFoundResult = SyncMovimientosWorker.processTombstoneStep(
                idUuid = tombstone.idUuid,
                executeRemoteDelete = {
                    SyncMovimientosWorker.runSyncStep(
                        stepName = "tombstone-not-found",
                        runAttemptCount = 0,
                        setStatus = {},
                        logWarn = noopLog,
                        logError = noopLog
                    ) {
                        try {
                            throw MovimientoNotFoundException(tombstone.idUuid)
                        } catch (_: MovimientoNotFoundException) {
                            // Idempotente
                        }
                    }
                },
                onConfirmed = { confirmedId = it }
            )
            assertNull(notFoundResult)
            assertEquals("UUID-BORRAR", confirmedId)
        }

    private fun pendingEntity(idUuid: String, descripcion: String, montoClp: Long) =
        PendingMovimientoEntity(
            idUuid = idUuid,
            fecha = "2026-12-10",
            mesAnio = "2026-12",
            pagadoPor = "ana@hogar.cl",
            categoria = "Supermercado",
            descripcion = descripcion,
            moneda = "CLP",
            montoOriginal = montoClp.toDouble(),
            tipoCambio = 1.0,
            montoClp = montoClp,
            modoReparto = ModoReparto.IGUALES.sheetValue,
            detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
            registradoPor = "ana@hogar.cl",
            tipoMovimiento = TipoMovimiento.GASTO.name,
            createdAt = 1_000L
        )

    private fun movimiento(idUuid: String, fecha: String) = Movimiento(
        idUuid = idUuid,
        fecha = fecha,
        mesAnio = fecha.take(7),
        pagadoPor = "ana@hogar.cl",
        categoria = "Supermercado",
        descripcion = "Compra histórica",
        moneda = Moneda.CLP,
        montoOriginal = 10_000.0,
        tipoCambio = 1.0,
        montoClp = 10_000L,
        modoReparto = ModoReparto.IGUALES,
        detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
        registradoPor = "ana@hogar.cl",
        tipoMovimiento = TipoMovimiento.GASTO
    )
}

private class ChaosPreferencesDataStore(initial: Preferences = emptyPreferences()) :
    DataStore<Preferences> {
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
