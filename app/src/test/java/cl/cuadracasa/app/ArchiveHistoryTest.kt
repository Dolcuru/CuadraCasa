package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.remote.GoogleApiProvider
import cl.cuadracasa.app.data.remote.SheetsApiExecutor
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.domain.logic.ArchiveBlocker
import cl.cuadracasa.app.domain.logic.ArchiveHistoryPlanner
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import com.google.api.client.http.LowLevelHttpRequest
import com.google.api.client.http.LowLevelHttpResponse
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpRequest
import com.google.api.client.testing.http.MockLowLevelHttpResponse
import com.google.api.services.sheets.v4.Sheets
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveHistoryTest {

    private val ana = Integrante("ana@hogar.cl", "Ana")
    private val beto = Integrante("beto@hogar.cl", "Beto")
    private val pair = listOf(ana, beto)
    private val equalPairJson = RepartoCalculator.toJson(
        RepartoCalculator.calcularDetalleReparto(ModoReparto.IGUALES, pair, ana.email)
    )
    private val toAnaJson = """{"ana@hogar.cl":100.0}"""
    private val toBetoJson = """{"beto@hogar.cl":100.0}"""

    private fun mov(
        idUuid: String,
        fecha: String,
        mesAnio: String = fecha.take(7),
        pagadoPor: String = ana.email,
        montoClp: Long = 10_000L,
        modoReparto: ModoReparto = ModoReparto.IGUALES,
        detalleRepartoJson: String = equalPairJson,
        tipoMovimiento: TipoMovimiento = TipoMovimiento.GASTO,
        descripcion: String = "Gasto"
    ) = Movimiento(
        idUuid = idUuid,
        fecha = fecha,
        mesAnio = mesAnio,
        pagadoPor = pagadoPor,
        categoria = if (tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
            Constants.CATEGORY_TRANSFERENCIA
        } else {
            "Supermercado"
        },
        descripcion = descripcion,
        moneda = Moneda.CLP,
        montoOriginal = montoClp.toDouble(),
        tipoCambio = 1.0,
        montoClp = montoClp,
        modoReparto = modoReparto,
        detalleRepartoJson = detalleRepartoJson,
        registradoPor = pagadoPor,
        tipoMovimiento = tipoMovimiento
    )

    @Test
    fun `computeMaxEligibleClosedYear protege el mes anterior en enero`() {
        assertEquals(
            2024,
            ArchiveHistoryPlanner.computeMaxEligibleClosedYear(LocalDate.of(2026, 1, 15))
        )
        assertEquals(
            2025,
            ArchiveHistoryPlanner.computeMaxEligibleClosedYear(LocalDate.of(2026, 2, 1))
        )
        assertEquals(
            2025,
            ArchiveHistoryPlanner.computeMaxEligibleClosedYear(LocalDate.of(2026, 12, 23))
        )
    }

    @Test
    fun `buildTargetSheetTitle y HISTORICO_TITLE_REGEX validan nombres historicos`() {
        assertEquals("Historico_2024", ArchiveHistoryPlanner.buildTargetSheetTitle(listOf(2024)))
        assertEquals(
            "Historico_2024",
            ArchiveHistoryPlanner.buildTargetSheetTitle(listOf(2024, 2024))
        )
        assertEquals(
            "Historico_2021_2024",
            ArchiveHistoryPlanner.buildTargetSheetTitle(listOf(2024, 2021, 2023))
        )
        assertNull(ArchiveHistoryPlanner.buildTargetSheetTitle(emptyList()))
        assertNull(ArchiveHistoryPlanner.buildTargetSheetTitle(listOf(1800, 2200)))

        val regex = ArchiveHistoryPlanner.HISTORICO_TITLE_REGEX
        assertTrue(regex.matches("Historico_2024"))
        assertTrue(regex.matches("Historico_2021_2024"))
        assertFalse(regex.matches("Movimientos"))
        assertFalse(regex.matches("Historico_24"))
        assertFalse(regex.matches("Historico_2021_2022_2023"))
    }

    @Test
    fun `resolveYear prioriza mesAnio, cae a fecha y descarta uuid vacio o invalido`() {
        assertEquals(2024, ArchiveHistoryPlanner.resolveYear(mov("u1", "2024-06-15", "2024-06")))
        assertEquals(2024, ArchiveHistoryPlanner.resolveYear(mov("u2", "2024-06-15", "2024/06")))
        assertNull(ArchiveHistoryPlanner.resolveYear(mov("   ", "2024-06-15", "2024-06")))
        assertEquals(
            2023,
            ArchiveHistoryPlanner.resolveYear(mov("u3", "2023-11-10", "invalido"))
        )
        assertEquals(
            2023,
            ArchiveHistoryPlanner.resolveYear(mov("u4", "2023-11-10", "2024-13"))
        )
        assertNull(ArchiveHistoryPlanner.resolveYear(mov("u5", "sin-fecha", "invalido")))
    }

    @Test
    fun `plan bloquea pendientes locales y sincronizacion en curso`() {
        val movimientos = listOf(
            mov("g1", "2024-03-10", montoClp = 10_000L),
            mov(
                "t1",
                "2024-03-20",
                pagadoPor = beto.email,
                montoClp = 5_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson,
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            )
        )

        val pendingPlan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = pair,
            pendingCount = 2,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )
        assertFalse(pendingPlan.canArchive)
        assertTrue(pendingPlan.blockers.contains(ArchiveBlocker.PendingLocalMovimientos(2)))

        val syncingPlan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = true,
            today = LocalDate.of(2026, 6, 1)
        )
        assertFalse(syncingPlan.canArchive)
        assertTrue(syncingPlan.blockers.contains(ArchiveBlocker.SyncInProgress))
    }

    @Test
    fun `plan bloquea gastos iguales o comun sin Detalle_Reparto`() {
        val movimientos = listOf(
            mov("g1", "2024-04-01", modoReparto = ModoReparto.IGUALES, detalleRepartoJson = ""),
            mov(
                "g2",
                "2024-04-02",
                modoReparto = ModoReparto.CIEN_COMUN,
                detalleRepartoJson = "{}"
            ),
            mov("g3", "2024-04-03", modoReparto = ModoReparto.PERSONAL, detalleRepartoJson = "")
        )

        val plan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )
        assertFalse(plan.canArchive)
        assertTrue(plan.blockers.contains(ArchiveBlocker.MissingEqualSplitDetails(2)))
    }

    @Test
    fun `plan aplica tolerancia de 1 CLP y bloquea descuadre global mayor`() {
        val gasto = mov("g1", "2024-05-01", montoClp = 10_000L)
        val transferenciaExactaMenosUno = mov(
            "t1",
            "2024-05-10",
            pagadoPor = beto.email,
            montoClp = 4_999L,
            modoReparto = ModoReparto.PERSONAL,
            detalleRepartoJson = toAnaJson,
            tipoMovimiento = TipoMovimiento.TRANSFERENCIA
        )
        val transferenciaMenosDos = transferenciaExactaMenosUno.copy(
            idUuid = "t2",
            montoClp = 4_998L
        )

        val withinTolerance = ArchiveHistoryPlanner.plan(
            allMovimientos = listOf(gasto, transferenciaExactaMenosUno),
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )
        assertTrue(withinTolerance.canArchive)
        assertTrue(withinTolerance.blockers.isEmpty())

        val unsettled = ArchiveHistoryPlanner.plan(
            allMovimientos = listOf(gasto, transferenciaMenosDos),
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )
        assertFalse(unsettled.canArchive)
        val globalBlocker = unsettled.blockers
            .filterIsInstance<ArchiveBlocker.UnsettledGlobalBalance>()
            .single()
        assertEquals(2L, globalBlocker.maxAbsBalanceClp)
    }

    @Test
    fun `plan bloquea cruce entre anos y permite archivar al extender corte`() {
        val movimientos = listOf(
            mov("g2024", "2024-12-20", montoClp = 10_000L),
            mov(
                "t2025",
                "2025-01-05",
                pagadoPor = beto.email,
                montoClp = 5_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson,
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            )
        )

        val blockedPlan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            selectedCutoffYear = 2024,
            today = LocalDate.of(2026, 6, 1)
        )
        assertFalse(blockedPlan.canArchive)
        assertTrue(
            blockedPlan.blockers.none { it is ArchiveBlocker.UnsettledGlobalBalance }
        )
        val crossYearBlocker = blockedPlan.blockers
            .filterIsInstance<ArchiveBlocker.CrossYearSettlementBalance>()
            .single()
        assertEquals(5_000L, crossYearBlocker.maxAbsBalanceClp)

        val extendedPlan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            selectedCutoffYear = 2025,
            today = LocalDate.of(2026, 6, 1)
        )
        assertTrue(extendedPlan.canArchive)
        assertTrue(extendedPlan.blockers.isEmpty())
        assertEquals("Historico_2024_2025", extendedPlan.targetSheetTitle)
        assertEquals(1, extendedPlan.archivedGastosCount)
        assertEquals(0, extendedPlan.archivedIngresosCount)
        assertEquals(1, extendedPlan.archivedTransferenciasCount)
    }

    @Test
    fun `plan permite archivar hogar de un solo integrante`() {
        val solo = listOf(ana)
        val movimientos = listOf(
            mov(
                "g1",
                "2024-08-12",
                pagadoPor = ana.email,
                montoClp = 25_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson
            ),
            mov(
                "i1",
                "2024-08-15",
                pagadoPor = ana.email,
                montoClp = 100_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson,
                tipoMovimiento = TipoMovimiento.INGRESO
            )
        )

        val plan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = solo,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )
        assertTrue(plan.canArchive)
        assertEquals("Historico_2024", plan.targetSheetTitle)
        assertEquals(1, plan.archivedGastosCount)
        assertEquals(1, plan.archivedIngresosCount)
    }

    @Test
    fun `plan mantiene en activos filas con uuid vacio o fecha invalida`() {
        val validOld = mov(
            "valid-2024",
            "2024-02-10",
            modoReparto = ModoReparto.PERSONAL,
            detalleRepartoJson = toAnaJson
        )
        val blankUuid = mov(
            "   ",
            "2024-02-11",
            modoReparto = ModoReparto.PERSONAL,
            detalleRepartoJson = toAnaJson
        )
        val invalidDate = mov(
            "bad-date",
            "no-es-fecha",
            mesAnio = "2024-99",
            modoReparto = ModoReparto.PERSONAL,
            detalleRepartoJson = toAnaJson
        )

        val plan = ArchiveHistoryPlanner.plan(
            allMovimientos = listOf(validOld, blankUuid, invalidDate),
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )
        assertTrue(plan.canArchive)
        assertEquals(listOf("valid-2024"), plan.movimientosToArchive.map { it.idUuid })
        assertEquals(listOf("   ", "bad-date"), plan.remainingMovimientos.map { it.idUuid })
    }

    @Test
    fun `plan marca isRecommended solo desde 8000 filas`() {
        val belowThreshold = List(7_999) { index ->
            mov(
                idUuid = "b-$index",
                fecha = "2024-07-01",
                montoClp = 1_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson
            )
        }
        val atThreshold = belowThreshold + mov(
            idUuid = "b-7999",
            fecha = "2024-07-02",
            montoClp = 1_000L,
            modoReparto = ModoReparto.PERSONAL,
            detalleRepartoJson = toAnaJson
        )

        val planBelow = ArchiveHistoryPlanner.plan(
            allMovimientos = belowThreshold,
            integrantes = listOf(ana),
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )
        val planAt = ArchiveHistoryPlanner.plan(
            allMovimientos = atThreshold,
            integrantes = listOf(ana),
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 6, 1)
        )

        assertFalse(planBelow.isRecommended)
        assertTrue(planAt.isRecommended)
    }

    @Test
    fun `suggestDefaultCutoffYear elige el mayor ano cerrado con saldo restante limpio`() {
        val movimientos = listOf(
            mov("g2023", "2023-06-01", montoClp = 4_000L),
            mov(
                "t2023",
                "2023-06-15",
                pagadoPor = beto.email,
                montoClp = 2_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson,
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            ),
            mov("g2024", "2024-12-20", montoClp = 10_000L),
            mov(
                "t2025",
                "2025-01-05",
                pagadoPor = beto.email,
                montoClp = 5_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson,
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            )
        )

        val suggested = ArchiveHistoryPlanner.suggestDefaultCutoffYear(
            allMovimientos = movimientos,
            integrantes = pair,
            today = LocalDate.of(2026, 1, 15)
        )
        assertEquals(2023, suggested)

        val plan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 1, 15)
        )
        assertEquals(2023, plan.selectedCutoffYear)
        assertTrue(plan.canArchive)
    }

    @Test
    fun `plan reporta NoArchivableYears y hasArchivableClosedYears respeta enero vs febrero`() {
        val dic2025 = listOf(
            mov(
                "g2025",
                "2025-12-20",
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson
            )
        )

        assertFalse(
            ArchiveHistoryPlanner.hasArchivableClosedYears(dic2025, LocalDate.of(2026, 1, 15))
        )
        assertTrue(
            ArchiveHistoryPlanner.hasArchivableClosedYears(dic2025, LocalDate.of(2026, 2, 1))
        )

        val noYearsPlan = ArchiveHistoryPlanner.plan(
            allMovimientos = dic2025,
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 1, 15)
        )
        assertFalse(noYearsPlan.canArchive)
        assertNull(noYearsPlan.selectedCutoffYear)
        assertNull(noYearsPlan.targetSheetTitle)
        assertTrue(noYearsPlan.blockers.contains(ArchiveBlocker.NoArchivableYears))
    }

    @Test
    fun `coalesceRowRangesDescending agrupa contiguos, deduplica y filtra menores a 1`() {
        val grouped = SheetsApiExecutor.coalesceRowRangesDescending(listOf(5, 2, 3, 2, 7, 8, 9))
        val empty = SheetsApiExecutor.coalesceRowRangesDescending(emptyList())
        val filtered = SheetsApiExecutor.coalesceRowRangesDescending(listOf(0, -1, 3, 4))

        assertEquals(listOf(7..9, 5..5, 2..3), grouped)
        assertEquals(emptyList<IntRange>(), empty)
        assertEquals(listOf(3..4), filtered)
    }

    @Test
    fun `headersMatch tolera espacios, mayusculas y celdas finales en blanco`() {
        val expected = listOf("ID_UUID", "Fecha")
        assertTrue(
            SheetsApiExecutor.headersMatch(
                Constants.MOVIMIENTOS_HEADERS,
                Constants.MOVIMIENTOS_HEADERS
            )
        )
        assertTrue(SheetsApiExecutor.headersMatch(listOf("  id_uuid ", "FECHA"), expected))
        assertTrue(SheetsApiExecutor.headersMatch(listOf("ID_UUID", "Fecha", "  "), expected))
        assertFalse(SheetsApiExecutor.headersMatch(listOf("ID_UUID", "Fecha", "Extra"), expected))
        assertFalse(SheetsApiExecutor.headersMatch(listOf("ID_UUID"), expected))
        assertFalse(SheetsApiExecutor.headersMatch(listOf("UUID", "Fecha"), expected))
    }

    @Test
    fun `findRowNumbersByUuids y filterMovimientosNotInArchive normalizan y deduplican`() {
        val columnA = listOf(
            listOf<Any>(""),
            listOf<Any>("  UUID-1 "),
            listOf<Any>("uuid-otro"),
            listOf<Any>("uuid-2"),
            listOf<Any>("   ")
        )
        val rows = SheetsRepository.findRowNumbersByUuids(columnA, setOf("uuid-1", "uuid-2"))
        assertEquals(listOf(3, 5), rows)
        assertTrue(rows.all { it >= 2 })
        assertEquals(emptyList<Int>(), SheetsRepository.findRowNumbersByUuids(columnA, emptySet()))

        val candidates = listOf(
            mov("u1", "2024-01-01", descripcion = "Ya en archivo"),
            mov("  U1  ", "2024-01-02", descripcion = "Ya en archivo mayus"),
            mov("u2", "2024-01-03", descripcion = "Primero"),
            mov(" U2 ", "2024-01-04", descripcion = "Segundo duplicado"),
            mov(
                "u3",
                "2024-01-05",
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toBetoJson,
                descripcion = "Nuevo"
            ),
            mov("   ", "2024-01-06", descripcion = "UUID vacio")
        )
        val filtered = SheetsRepository.filterMovimientosNotInArchive(
            movimientos = candidates,
            existingArchiveUuidsNormalized = setOf("u1")
        )
        assertEquals(listOf("Primero", "Nuevo"), filtered.map { it.descripcion })
    }

    @Test
    fun `plan bloquea si existe un ID_UUID duplicado en los movimientos a archivar`() {
        val movimientos = listOf(
            mov(
                "dup-uuid",
                "2024-03-10",
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson
            ),
            mov(
                "DUP-UUID",
                "2026-01-15",
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = toAnaJson
            )
        )

        val plan = ArchiveHistoryPlanner.plan(
            allMovimientos = movimientos,
            integrantes = pair,
            pendingCount = 0,
            isSyncInProgress = false,
            today = LocalDate.of(2026, 12, 23)
        )

        assertFalse(plan.canArchive)
        assertTrue(plan.blockers.contains(ArchiveBlocker.DuplicateUuids(1)))
    }

    @Test
    fun `deleteRows agrega fila vacia antes de borrar cuando se eliminan todas las filas`() {
        val batchBodies = mutableListOf<String>()
        val executor = SheetsApiExecutor(
            googleApiProvider = GoogleApiProvider(
                NetHttpTransport(),
                GsonFactory.getDefaultInstance()
            ),
            tokenRepository = TokenRepository()
        )
        val mockSheets = buildMockSheets(
            rowCount = 5,
            onBatchBody = { batchBodies.add(it) }
        )

        executor.deleteRows(
            sheets = mockSheets,
            spreadsheetId = "sheet-id",
            sheetTitle = Constants.SHEET_MOVIMIENTOS,
            rowNumbers1Based = listOf(2, 3, 4, 5)
        )

        assertEquals(1, batchBodies.size)
        val body = batchBodies.single()
        assertTrue(
            "Debe incluir appendDimension para conservar fila 2",
            body.contains("appendDimension")
        )
        assertTrue(
            "appendDimension debe ejecutarse antes que deleteDimension",
            body.indexOf("appendDimension") < body.indexOf("deleteDimension")
        )
    }

    @Test
    fun `deleteRows no agrega fila vacia cuando quedan filas de datos en Movimientos`() {
        val batchBodies = mutableListOf<String>()
        val executor = SheetsApiExecutor(
            googleApiProvider = GoogleApiProvider(
                NetHttpTransport(),
                GsonFactory.getDefaultInstance()
            ),
            tokenRepository = TokenRepository()
        )
        val mockSheets = buildMockSheets(
            rowCount = 6,
            onBatchBody = { batchBodies.add(it) }
        )

        executor.deleteRows(
            sheets = mockSheets,
            spreadsheetId = "sheet-id",
            sheetTitle = Constants.SHEET_MOVIMIENTOS,
            rowNumbers1Based = listOf(2, 3, 4, 5)
        )

        assertEquals(1, batchBodies.size)
        assertFalse(batchBodies.single().contains("appendDimension"))
        assertTrue(batchBodies.single().contains("deleteDimension"))
    }

    private fun buildMockSheets(rowCount: Int, onBatchBody: (String) -> Unit): Sheets {
        val transport = object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): LowLevelHttpRequest =
                object : MockLowLevelHttpRequest(url) {
                    override fun execute(): LowLevelHttpResponse {
                        if (method == "POST" && url.contains(":batchUpdate")) {
                            onBatchBody(contentAsString)
                            return MockLowLevelHttpResponse()
                                .setStatusCode(200)
                                .setContentType("application/json")
                                .setContent("""{"spreadsheetId":"sheet-id","replies":[]}""")
                        }
                        val metadata = """
                            {
                              "sheets": [
                                {
                                  "properties": {
                                    "sheetId": 0,
                                    "title": "Movimientos",
                                    "gridProperties": { "rowCount": $rowCount }
                                  }
                                }
                              ]
                            }
                        """.trimIndent()
                        return MockLowLevelHttpResponse()
                            .setStatusCode(200)
                            .setContentType("application/json")
                            .setContent(metadata)
                    }
                }
        }
        return Sheets.Builder(transport, GsonFactory.getDefaultInstance(), null)
            .setApplicationName(Constants.APP_NAME)
            .build()
    }
}
