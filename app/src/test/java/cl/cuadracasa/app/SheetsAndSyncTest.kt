package cl.cuadracasa.app

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.ListenableWorker
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.auth.SilentAuthResult
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.db.CuadraCasaMigrations
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.remote.ApiHttpException
import cl.cuadracasa.app.data.remote.GoogleApiProvider
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsApiExecutor
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.SheetsRowMapper
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.MissingTokenResolution
import cl.cuadracasa.app.data.sync.SyncMovimientosWorker
import cl.cuadracasa.app.data.sync.SyncStepOutcome
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetsAndSyncTest {

    @Test
    fun `sanitizeForUserEntered escapa prefijos de formula y conserva texto normal`() {
        assertEquals("'=SUM(A1:A2)", SheetsRowMapper.sanitizeForUserEntered("=SUM(A1:A2)"))
        assertEquals("'+Bonos", SheetsRowMapper.sanitizeForUserEntered(" +Bonos "))
        assertEquals("'-Descuento", SheetsRowMapper.sanitizeForUserEntered("-Descuento"))
        assertEquals("'@Casa", SheetsRowMapper.sanitizeForUserEntered("@Casa"))
        assertEquals("Supermercado", SheetsRowMapper.sanitizeForUserEntered(" Supermercado "))
        assertEquals("", SheetsRowMapper.sanitizeForUserEntered("   "))
    }

    @Test
    fun `formulaArgSeparatorForLocale distingue locales con coma y punto decimal`() {
        assertEquals(";", SheetsRowMapper.formulaArgSeparatorForLocale("es_CL"))
        assertEquals(";", SheetsRowMapper.formulaArgSeparatorForLocale("es_AR"))
        assertEquals(";", SheetsRowMapper.formulaArgSeparatorForLocale("es_ES"))
        assertEquals(";", SheetsRowMapper.formulaArgSeparatorForLocale("pt_BR"))
        assertEquals(",", SheetsRowMapper.formulaArgSeparatorForLocale("en_US"))
        assertEquals(",", SheetsRowMapper.formulaArgSeparatorForLocale("es_MX"))
        assertEquals(",", SheetsRowMapper.formulaArgSeparatorForLocale(null))
        assertEquals(",", SheetsRowMapper.formulaArgSeparatorForLocale(""))
    }

    @Test
    fun `buildPresupuestoCategoryRows usa separador de locale y escapa formulas`() {
        val rowsCl = SheetsRowMapper.buildPresupuestoCategoryRows(
            mesReferencia = "2026-12",
            updatedAt = "2026-12-03T12:00:00Z",
            categories = listOf("Supermercado", "=Hack"),
            argSeparator = ";"
        )

        assertEquals(2, rowsCl.size)
        assertEquals("Supermercado", rowsCl[0][0])
        assertEquals("'=Hack", rowsCl[1][0])
        assertEquals("'2026-12", rowsCl[0][2])

        val gastoCl = rowsCl[0][3].toString()
        val disponibleCl = rowsCl[0][4].toString()
        val porcentajeCl = rowsCl[0][5].toString()
        assertFalse("No debe truncar en fila 5000", gastoCl.contains("5000"))
        assertTrue("Debe usar SUMPRODUCT con TO_TEXT", gastoCl.startsWith("=SUMPRODUCT("))
        assertTrue("Debe comparar Mes_Anio como texto", gastoCl.contains("TO_TEXT("))
        assertTrue("Debe usar separador ; en locale CL", gastoCl.contains("INDEX(A:A;ROW())"))
        assertFalse("No debe contener comas en locale CL", gastoCl.contains(","))
        assertFalse("Disponible no debe contener comas en CL", disponibleCl.contains(","))
        assertFalse("Porcentaje no debe contener comas en CL", porcentajeCl.contains(","))
        assertTrue("Debe excluir ingresos", gastoCl.contains("<>\"INGRESO\""))
        assertTrue("Debe excluir transferencias", gastoCl.contains("<>\"TRANSFERENCIA\""))

        val rowsUs = SheetsRowMapper.buildPresupuestoCategoryRows(
            mesReferencia = "2026-12",
            updatedAt = "2026-12-03T12:00:00Z",
            categories = listOf("Supermercado"),
            argSeparator = ","
        )
        assertTrue(rowsUs[0][3].toString().contains("INDEX(A:A,ROW())"))
        assertTrue(rowsUs[0][5].toString().contains("=IF(INDEX(B:B,ROW())=0,0,"))
    }

    @Test
    fun `findPresupuestoRowsNeedingFormulaRepair detecta errores de formula y SUMIFS heredado`() {
        val unformatted = listOf(
            listOf<Any>("Categoria", "Presupuesto", "Mes", "Gastado", "Disponible", "Uso", "At"),
            listOf<Any>("Supermercado", 100000, "2026-12", "#ERROR!", "#ERROR!", "#ERROR!", "t"),
            listOf<Any>("Cuentas", 50000, "2026-12", 24990, 25010, 0.5, "t"),
            listOf<Any>("Salud", 40000, "2026-12", 0, 40000, 0, "t"),
            listOf<Any>("Ocio", 30000, "2026-12", 0, "#VALUE!", 0, "t")
        )
        val columnDFormulas = listOf(
            listOf<Any>(SheetsRowMapper.buildPresupuestoGastoFormula(",")),
            listOf<Any>(SheetsRowMapper.buildPresupuestoGastoFormula(";")),
            listOf<Any>("  =sumifs(Movimientos!\$J\$2:\$J, ...)"),
            listOf<Any>(SheetsRowMapper.buildPresupuestoGastoFormula(";"))
        )
        assertEquals(
            listOf(2, 4, 5),
            SheetsRowMapper.findPresupuestoRowsNeedingFormulaRepair(unformatted, columnDFormulas)
        )
    }

    @Test
    fun `parseCellToDouble interpreta numeros y textos con separadores de miles o decimales`() {
        assertEquals(1000.0, SheetsRowMapper.parseCellToDouble(1000), 0.0001)
        assertEquals(1000.0, SheetsRowMapper.parseCellToDouble("1,000"), 0.0001)
        assertEquals(1000.0, SheetsRowMapper.parseCellToDouble("1.000"), 0.0001)
        assertEquals(1250000.0, SheetsRowMapper.parseCellToDouble("$1.250.000"), 0.0001)
        assertEquals(950.25, SheetsRowMapper.parseCellToDouble("950,25"), 0.0001)
        assertEquals(950.25, SheetsRowMapper.parseCellToDouble("950.25"), 0.0001)
        assertEquals(1250.5, SheetsRowMapper.parseCellToDouble("1.250,50"), 0.0001)
        assertEquals(1250.5, SheetsRowMapper.parseCellToDouble("1,250.50"), 0.0001)
        assertEquals(0.0, SheetsRowMapper.parseCellToDouble("invalido"), 0.0001)
    }

    @Test
    fun `parseMovimientoRow parsea gasto USD y fila historica sin columna Tipo_Movimiento`() {
        val usdRow = listOf<Any>(
            "uuid-1",
            "2026-12-03",
            "'2026-12",
            "ana@hogar.cl",
            "Suscripciones",
            "Streaming",
            "USD",
            10.5,
            950.0,
            9975L,
            "Partes iguales",
            """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
            "ana@hogar.cl",
            "GASTO"
        )
        val parsedUsd = requireNotNull(SheetsRowMapper.parseMovimientoRow(usdRow))
        assertEquals("2026-12", parsedUsd.mesAnio)
        assertEquals(Moneda.USD, parsedUsd.moneda)
        assertEquals(10.5, parsedUsd.montoOriginal, 0.001)
        assertEquals(950.0, parsedUsd.tipoCambio, 0.001)
        assertEquals(9975L, parsedUsd.montoClp)
        assertEquals(ModoReparto.IGUALES, parsedUsd.modoReparto)
        assertEquals(TipoMovimiento.GASTO, parsedUsd.tipoMovimiento)

        // Fechas seriales de Google Sheets (cuando se importa un CSV en la web con conversión
        // automática): 46356 = 2026-11-30, 46327 = 2026-11-01
        val serialDateRow = listOf<Any>(
            "uuid-serial",
            46356,
            46327,
            "ana@hogar.cl",
            "Hogar/Mantención",
            "Giro en cajero",
            "CLP",
            200_000,
            1,
            200_000,
            "Individual",
            "{}",
            "ana@hogar.cl",
            "GASTO"
        )
        val parsedSerial = requireNotNull(SheetsRowMapper.parseMovimientoRow(serialDateRow))
        assertEquals("2026-11-30", parsedSerial.fecha)
        assertEquals("2026-11", parsedSerial.mesAnio)

        // También si Mes_Anio quedó con formato textual distinto, cae al mes de Fecha ISO
        assertEquals(
            "2026-11",
            SheetsRowMapper.parseSheetMesAnio("nov-26", fallbackFechaIso = "2026-11-30")
        )
        assertEquals("2026-11-30", SheetsRowMapper.parseSheetDateToIso("30/11/2026"))

        // Fila legada de 13 columnas (sin columna N) y tipoCambio 0 -> debe caer a GASTO y tipoCambio 1.0
        val legacyRow = listOf<Any>(
            "uuid-legacy",
            "2026-11-10",
            "2026-11",
            "ana@hogar.cl",
            "Supermercado",
            "Compra",
            "CLP",
            "50.000",
            0,
            "50.000",
            "Personal",
            """{"ana@hogar.cl":100.0}""",
            "ana@hogar.cl"
        )
        val parsedLegacy = requireNotNull(SheetsRowMapper.parseMovimientoRow(legacyRow))
        assertEquals(TipoMovimiento.GASTO, parsedLegacy.tipoMovimiento)
        assertEquals(ModoReparto.PERSONAL, parsedLegacy.modoReparto)
        assertEquals(1.0, parsedLegacy.tipoCambio, 0.001)
        assertEquals(50_000L, parsedLegacy.montoClp)

        // Fila de transferencia sin modoReparto -> debe parsear como TRANSFERENCIA
        val transferRow = listOf<Any>(
            "uuid-transfer",
            "2026-12-04",
            "'2026-12",
            "beto@hogar.cl",
            "Transferencia",
            "Liquidación a Ana",
            "CLP",
            10_000.0,
            1.0,
            10_000L,
            "",
            """{"ana@hogar.cl":100.0}""",
            "beto@hogar.cl",
            "TRANSFERENCIA"
        )
        val parsedTransfer = requireNotNull(SheetsRowMapper.parseMovimientoRow(transferRow))
        assertEquals(TipoMovimiento.TRANSFERENCIA, parsedTransfer.tipoMovimiento)
        assertEquals(ModoReparto.TRANSFERENCIA, parsedTransfer.modoReparto)

        // Fila sin UUID se descarta
        assertNull(SheetsRowMapper.parseMovimientoRow(listOf("   ", "2026-12-03")))
    }

    @Test
    fun `parsePresupuestoRow limpia apostrofo en Mes_Referencia y descarta filas vacias`() {
        val row = listOf<Any>(
            "Supermercado",
            250000L,
            "'2026-12",
            100000L,
            150000L,
            0.4,
            "2026-12-03T15:00:00Z"
        )
        val item = requireNotNull(SheetsRowMapper.parsePresupuestoRow(rowNumber = 2, row = row))
        assertEquals(2, item.rowNumber)
        assertEquals("Supermercado", item.categoria)
        assertEquals(250_000L, item.presupuestoMensualClp)
        assertEquals("2026-12", item.mesReferencia)
        assertEquals(100_000L, item.gastadoMesClp)
        assertEquals(150_000L, item.disponibleClp)
        assertEquals(0.4, item.porcentajeUso, 0.0001)

        assertNull(SheetsRowMapper.parsePresupuestoRow(rowNumber = 3, row = listOf("", 0)))
    }

    @Test
    fun `DateTimeUtils isRemoteNewer detecta conflictos de presupuesto`() {
        assertTrue(
            DateTimeUtils.isRemoteNewer(
                remoteIso = "2026-12-03T16:00:01Z",
                localIso = "2026-12-03T16:00:00Z"
            )
        )
        assertFalse(
            DateTimeUtils.isRemoteNewer(
                remoteIso = "2026-12-03T16:00:00Z",
                localIso = "2026-12-03T16:00:00Z"
            )
        )
        assertFalse(
            DateTimeUtils.isRemoteNewer(
                remoteIso = "2026-12-03T15:59:59Z",
                localIso = "2026-12-03T16:00:00Z"
            )
        )
        assertTrue(DateTimeUtils.isRemoteNewer(remoteIso = "2026-12-03T16:00:00Z", localIso = ""))
        assertFalse(DateTimeUtils.isRemoteNewer(remoteIso = "", localIso = "2026-12-03T16:00:00Z"))
        assertFalse(DateTimeUtils.isRemoteNewer(remoteIso = null, localIso = null))
    }

    @Test
    fun `SyncMovimientosWorker deduplica pendientes y limita reintentos`() {
        fun pending(id: String) = PendingMovimientoEntity(
            idUuid = id,
            fecha = "2026-12-03",
            mesAnio = "2026-12",
            pagadoPor = "ana@hogar.cl",
            categoria = "Supermercado",
            descripcion = "Compra $id",
            moneda = "CLP",
            montoOriginal = 10000.0,
            tipoCambio = 1.0,
            montoClp = 10000L,
            modoReparto = ModoReparto.IGUALES.sheetValue,
            detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
            registradoPor = "ana@hogar.cl"
        )

        // planPendingBatchWithRemote distingue filas sin cambios vs editadas en vuelo
        val u1 = pending("u1")
        val u2 = pending("u2")
        val u3Edited = pending("u3").copy(montoClp = 15_000L, montoOriginal = 15_000.0)
        val remotePlan = SyncMovimientosWorker.planPendingBatchWithRemote(
            batch = listOf(u1, u2, u3Edited),
            existingByUuid = mapOf(
                "u1" to u1.toDomain(),
                "u3" to pending("u3").toDomain()
            )
        )
        assertEquals(listOf("u1"), remotePlan.alreadyInSheetUuids)
        assertEquals(listOf("u1"), remotePlan.unchangedInSheetEntities.map { it.idUuid })
        assertEquals(listOf("u3"), remotePlan.modifiedInSheetEntities.map { it.idUuid })
        assertEquals(listOf("u2"), remotePlan.toSendEntities.map { it.idUuid })

        assertTrue(SyncMovimientosWorker.shouldRetry(0))
        assertTrue(SyncMovimientosWorker.shouldRetry(2))
        assertFalse(SyncMovimientosWorker.shouldRetry(SyncMovimientosWorker.MAX_RETRY_ATTEMPTS))
        assertFalse(SyncMovimientosWorker.shouldRetry(SyncMovimientosWorker.MAX_RETRY_ATTEMPTS + 1))
    }

    @Test
    fun `findCategoryRenameRowNumbers filtra por TipoMovimiento y columna N vacia es GASTO`() {
        // Columnas E..N -> índice 0 es Categoria, índice 9 es Tipo_Movimiento
        fun row(cat: String, tipo: String? = null): List<Any> {
            val list = MutableList<Any>(if (tipo == null) 5 else 10) { "" }
            list[0] = cat
            if (tipo != null) list[9] = tipo
            return list
        }

        val rows = listOf(
            row("Otros", "GASTO"), // fila 2
            row("Otros", "INGRESO"), // fila 3
            row(" otros ", null), // fila 4 (legada -> GASTO)
            row("Supermercado", "GASTO"), // fila 5
            row("OTROS", "INGRESO") // fila 6
        )

        assertEquals(
            listOf(2, 4),
            SheetsRowMapper.findCategoryRenameRowNumbers(rows, "Otros", TipoMovimiento.GASTO)
        )
        assertEquals(
            listOf(3, 6),
            SheetsRowMapper.findCategoryRenameRowNumbers(rows, "Otros", TipoMovimiento.INGRESO)
        )
    }

    @Test
    fun `SheetsApiExecutor mapea codigos HTTP y envuelve IOException como RetryableApiException`() =
        runBlocking {
            val executor = SheetsApiExecutor(
                googleApiProvider = GoogleApiProvider(
                    FakeHttpClientTransport(),
                    Json { ignoreUnknownKeys = true }
                ),
                tokenRepository = TokenRepository()
            )
            val cause = RuntimeException("boom")

            assertTrue(executor.mapHttpException(401, "unauth", cause) is UnauthorizedException)
            assertTrue(
                executor.mapHttpException(403, "denied", cause) is SheetAccessDeniedException
            )
            assertTrue(
                executor.mapHttpException(404, "missing", cause) is SheetAccessDeniedException
            )
            assertTrue(executor.mapHttpException(429, "quota", cause) is RetryableApiException)
            assertTrue(executor.mapHttpException(500, "err", cause) is RetryableApiException)
            assertTrue(executor.mapHttpException(503, "unavail", cause) is RetryableApiException)
            assertTrue(executor.mapHttpException(400, "bad", cause) is ApiHttpException)

            val caught = try {
                executor.executeApi<Unit> { throw IOException("network down") }
                null
            } catch (e: RetryableApiException) {
                e
            }
            assertEquals(0, caught?.statusCode)
        }

    @Test
    fun `SyncMovimientosWorker runSyncStep maneja reintentos, 401, errores y cancelacion`() =
        runBlocking {
            val statuses = mutableListOf<SyncStatus>()
            val noopLog: (String, Throwable) -> Unit = { _, _ -> }

            // 1. UnauthorizedException -> REQUIERE_REAUTORIZACION + failure
            val unauth = SyncMovimientosWorker.runSyncStep<Unit>(
                stepName = "test",
                runAttemptCount = 0,
                setStatus = { statuses.add(it) },
                logWarn = noopLog,
                logError = noopLog
            ) { throw UnauthorizedException("expired") }
            assertEquals(SyncStatus.REQUIERE_REAUTORIZACION, statuses.last())
            assertEquals(
                ListenableWorker.Result.failure(),
                (unauth as SyncStepOutcome.Terminal).result
            )

            // 2. RetryableApiException con intentos disponibles -> INACTIVO + retry
            val retried = SyncMovimientosWorker.runSyncStep<Unit>(
                stepName = "test",
                runAttemptCount = 1,
                setStatus = { statuses.add(it) },
                logWarn = noopLog,
                logError = noopLog
            ) { throw RetryableApiException(429, "rate limit") }
            assertEquals(SyncStatus.INACTIVO, statuses.last())
            assertEquals(
                ListenableWorker.Result.retry(),
                (retried as SyncStepOutcome.Terminal).result
            )

            // 3. RetryableApiException agotado -> ERROR_REINTENTAR_MANUAL + failure
            val exhausted = SyncMovimientosWorker.runSyncStep<Unit>(
                stepName = "test",
                runAttemptCount = SyncMovimientosWorker.MAX_RETRY_ATTEMPTS,
                setStatus = { statuses.add(it) },
                logWarn = noopLog,
                logError = noopLog
            ) { throw RetryableApiException(503, "unavailable") }
            assertEquals(SyncStatus.ERROR_REINTENTAR_MANUAL, statuses.last())
            assertEquals(
                ListenableWorker.Result.failure(),
                (exhausted as SyncStepOutcome.Terminal).result
            )

            // 4. CancellationException -> restablece INACTIVO y relanza
            statuses.clear()
            var rethrown = false
            try {
                SyncMovimientosWorker.runSyncStep<Unit>(
                    stepName = "test",
                    runAttemptCount = 0,
                    setStatus = { statuses.add(it) },
                    logWarn = noopLog,
                    logError = noopLog
                ) { throw CancellationException("cancelled") }
            } catch (_: CancellationException) {
                rethrown = true
            }
            assertTrue(rethrown)
            assertEquals(listOf(SyncStatus.INACTIVO), statuses)
        }

    @Test
    fun `CuadraCasaMigrations ejecuta SQL esperado para v1-v2 y v2-v3 preservando pendientes`() {
        val executedSql = mutableListOf<String>()
        val fakeDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0].toString())
            }
            null
        } as SupportSQLiteDatabase

        CuadraCasaMigrations.MIGRATION_1_2.migrate(fakeDb)
        assertEquals(1, executedSql.size)
        assertTrue(executedSql[0].contains("ADD COLUMN tipoMovimiento"))

        executedSql.clear()
        CuadraCasaMigrations.MIGRATION_2_3.migrate(fakeDb)
        assertEquals(4, executedSql.size)
        assertTrue(executedSql[0].contains("CREATE TABLE pending_movimientos_new"))
        assertFalse(executedSql[0].contains("isSynced"))
        assertTrue(executedSql[1].contains("WHERE isSynced = 0"))
        assertEquals("DROP TABLE pending_movimientos", executedSql[2])
        assertEquals(
            "ALTER TABLE pending_movimientos_new RENAME TO pending_movimientos",
            executedSql[3]
        )
    }

    @Test
    fun `GoogleApiProvider construye clientes REST Sheets y Drive sobre HttpClientTransport`() =
        runBlocking {
            val json = Json {
                ignoreUnknownKeys = true
                isLenient = true
                explicitNulls = false
            }
            val transport = FakeHttpClientTransport { req ->
                if (req.method == "GET") {
                    cl.cuadracasa.app.data.remote.HttpResponse(
                        200,
                        """{"range":"Movimientos!A1:B2","values":[["2026-12-22","Supermercado"]]}"""
                    )
                } else {
                    cl.cuadracasa.app.data.remote.HttpResponse(200, "{}")
                }
            }
            val provider = GoogleApiProvider(transport, json)

            val sheets = provider.sheets("test-token")
            val drive = provider.drive("test-token")

            val rows = sheets.getValues("sheet-1", "Movimientos!A1:B2")
            assertEquals(listOf(listOf<Any>("2026-12-22", "Supermercado")), rows)
            drive.deleteFile("sheet-1")
            assertEquals(2, transport.recordedRequests.size)
            assertEquals(
                "Bearer test-token",
                transport.recordedRequests[0].headers["Authorization"]
            )
            assertEquals("DELETE", transport.recordedRequests[1].method)
        }

    @Test
    fun `SyncMovimientosWorker resolveMissingTokenOutcome distingue reintento y reautorizacion`() {
        val retry = SyncMovimientosWorker.resolveMissingTokenOutcome(
            outcome = SilentAuthResult.TransientError(IOException("sin red")),
            runAttemptCount = 0
        ) as MissingTokenResolution.Terminal
        assertEquals(SyncStatus.INACTIVO, retry.syncStatus)
        assertEquals(ListenableWorker.Result.retry(), retry.workerResult)

        val exhausted = SyncMovimientosWorker.resolveMissingTokenOutcome(
            outcome = SilentAuthResult.TransientError(IOException("sin red")),
            runAttemptCount = SyncMovimientosWorker.MAX_RETRY_ATTEMPTS
        ) as MissingTokenResolution.Terminal
        assertEquals(SyncStatus.ERROR_REINTENTAR_MANUAL, exhausted.syncStatus)
        assertEquals(ListenableWorker.Result.failure(), exhausted.workerResult)

        val needsReauth = SyncMovimientosWorker.resolveMissingTokenOutcome(
            outcome = SilentAuthResult.ResolutionRequired,
            runAttemptCount = 0
        ) as MissingTokenResolution.Terminal
        assertEquals(SyncStatus.REQUIERE_REAUTORIZACION, needsReauth.syncStatus)
        assertEquals(ListenableWorker.Result.failure(), needsReauth.workerResult)

        val nonTransient = SyncMovimientosWorker.resolveMissingTokenOutcome(
            outcome = SilentAuthResult.TransientError(
                ApiException(Status(CommonStatusCodes.SIGN_IN_REQUIRED))
            ),
            runAttemptCount = 0
        ) as MissingTokenResolution.Terminal
        assertEquals(SyncStatus.REQUIERE_REAUTORIZACION, nonTransient.syncStatus)
        assertEquals(ListenableWorker.Result.failure(), nonTransient.workerResult)
    }

    @Test
    fun `SyncMovimientosWorker runSyncStep refresca token una vez ante 401 y evita bucles`() =
        runBlocking {
            val statuses = mutableListOf<SyncStatus>()
            val noopLog: (String, Throwable) -> Unit = { _, _ -> }

            // 1. Primer 401 -> onUnauthorized refresca y el reintento tiene éxito
            var attempts = 0
            var refreshCalls = 0
            val recovered = SyncMovimientosWorker.runSyncStep(
                stepName = "refresh-ok",
                runAttemptCount = 0,
                setStatus = { statuses.add(it) },
                onUnauthorized = {
                    refreshCalls++
                    true
                },
                logWarn = noopLog,
                logError = noopLog
            ) {
                attempts++
                if (attempts == 1) throw UnauthorizedException("stale")
                "ok"
            }
            assertEquals(2, attempts)
            assertEquals(1, refreshCalls)
            assertEquals("ok", (recovered as SyncStepOutcome.Success).value)
            assertTrue(statuses.isEmpty())

            // 2. Segundo 401 consecutivo -> no repite onUnauthorized, marca REQUIERE_REAUTORIZACION
            var doubleAttempts = 0
            var doubleRefreshes = 0
            val failedTwice = SyncMovimientosWorker.runSyncStep<Unit>(
                stepName = "refresh-still-401",
                runAttemptCount = 0,
                setStatus = { statuses.add(it) },
                onUnauthorized = {
                    doubleRefreshes++
                    true
                },
                logWarn = noopLog,
                logError = noopLog
            ) {
                doubleAttempts++
                throw UnauthorizedException("revoked")
            }
            assertEquals(2, doubleAttempts)
            assertEquals(1, doubleRefreshes)
            assertEquals(SyncStatus.REQUIERE_REAUTORIZACION, statuses.last())
            assertEquals(
                ListenableWorker.Result.failure(),
                (failedTwice as SyncStepOutcome.Terminal).result
            )
        }

    @Test
    fun `withWriteLock serializa bloques concurrentes sin solapar`() = runBlocking {
        val repo = SheetsRepository(
            apiExecutor = SheetsApiExecutor(
                googleApiProvider = GoogleApiProvider(
                    FakeHttpClientTransport(),
                    Json { ignoreUnknownKeys = true }
                ),
                tokenRepository = TokenRepository()
            )
        )
        var inFlight = 0
        var maxInFlight = 0
        val events = mutableListOf<String>()
        coroutineScope {
            val job1 = launch {
                repo.withWriteLock {
                    inFlight++
                    if (inFlight > maxInFlight) maxInFlight = inFlight
                    events.add("start1")
                    delay(50)
                    events.add("end1")
                    inFlight--
                }
            }
            val job2 = launch {
                delay(10)
                repo.withWriteLock {
                    inFlight++
                    if (inFlight > maxInFlight) maxInFlight = inFlight
                    events.add("start2")
                    delay(10)
                    events.add("end2")
                    inFlight--
                }
            }
            job1.join()
            job2.join()
        }
        assertEquals(1, maxInFlight)
        assertEquals(listOf("start1", "end1", "start2", "end2"), events)
    }
}
