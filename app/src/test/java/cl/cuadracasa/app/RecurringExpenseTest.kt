package cl.cuadracasa.app

import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.RecurringExpensePlanner
import cl.cuadracasa.app.domain.logic.RecurringMonthStatus
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringExpenseTest {

    private val ana = Integrante("ana@hogar.cl", "Ana")
    private val beto = Integrante("beto@hogar.cl", "Beto")
    private val pair = listOf(ana, beto)

    private fun recurring(
        id: String,
        descripcion: String = "Arriendo",
        montoOriginal: Double = 500_000.0,
        moneda: Moneda = Moneda.CLP,
        dayOfMonth: Int = 5,
        modoReparto: ModoReparto = ModoReparto.IGUALES,
        pagadoPor: String = ana.email,
        lastAppliedMesAnio: String? = null,
        lastSkippedMesAnio: String? = null,
        isActive: Boolean = true
    ) = RecurringExpenseEntity(
        id = id,
        spreadsheetId = "sheet-1",
        descripcion = descripcion,
        categoria = "Arriendo/Dividendo",
        moneda = moneda.code,
        montoOriginal = montoOriginal,
        modoReparto = modoReparto.sheetValue,
        dayOfMonth = dayOfMonth,
        pagadoPor = pagadoPor,
        lastAppliedMesAnio = lastAppliedMesAnio,
        lastSkippedMesAnio = lastSkippedMesAnio,
        isActive = isActive
    )

    @Test
    fun `resolveDueDate ajusta dias 31 a fin de mes y respeta bisiesto`() {
        assertEquals(
            LocalDate.of(2025, 2, 28),
            RecurringExpensePlanner.resolveDueDate(31, YearMonth.of(2025, 2))
        )
        assertEquals(
            LocalDate.of(2024, 2, 29),
            RecurringExpensePlanner.resolveDueDate(31, YearMonth.of(2024, 2))
        )
        assertEquals(
            LocalDate.of(2026, 4, 30),
            RecurringExpensePlanner.resolveDueDate(31, YearMonth.of(2026, 4))
        )
        assertEquals(
            LocalDate.of(2026, 4, 1),
            RecurringExpensePlanner.resolveDueDate(0, YearMonth.of(2026, 4))
        )
    }

    @Test
    fun `evaluateForMonth clasifica estados y recalcula al cambiar de mes`() {
        val items = listOf(
            recurring("due", "Arriendo", montoOriginal = 500_000.0, dayOfMonth = 5),
            recurring("up", "Luz", montoOriginal = 40_000.0, dayOfMonth = 20),
            recurring(
                "applied",
                "Internet",
                montoOriginal = 25_000.0,
                dayOfMonth = 3,
                lastAppliedMesAnio = "2026-11"
            ),
            recurring(
                "skipped",
                "Gas",
                montoOriginal = 18_000.0,
                dayOfMonth = 4,
                lastSkippedMesAnio = "2026-11"
            ),
            recurring(
                "paused",
                "Gym",
                montoOriginal = 30_000.0,
                dayOfMonth = 1,
                isActive = false
            )
        )

        val nov = RecurringExpensePlanner.evaluateForMonth(items, LocalDate.of(2026, 11, 10))
        assertEquals("2026-11", nov.currentMesAnio)
        assertEquals(listOf("due"), nov.dueNow.map { it.entity.id })
        assertEquals(listOf("up"), nov.upcoming.map { it.entity.id })
        assertEquals(583_000L, nov.monthlyActiveClpTotal)
        assertEquals(
            RecurringMonthStatus.APPLIED,
            nov.items.first { it.entity.id == "applied" }.status
        )
        assertEquals(
            RecurringMonthStatus.SKIPPED,
            nov.items.first { it.entity.id == "skipped" }.status
        )
        assertEquals(
            RecurringMonthStatus.PAUSED,
            nov.items.first { it.entity.id == "paused" }.status
        )

        // Al cambiar de mes, aplicadas y omitidas vuelven a estar vencidas
        val dec = RecurringExpensePlanner.evaluateForMonth(items, LocalDate.of(2026, 12, 10))
        assertEquals(listOf("applied", "skipped", "due"), dec.dueNow.map { it.entity.id })
    }

    @Test
    fun `buildPendingMovimiento arma reparto IGUALES, PERSONAL, CIEN_COMUN y USD`() {
        val ym = YearMonth.of(2026, 12)
        val iguales = RecurringExpensePlanner.buildPendingMovimiento(
            entity = recurring("r1", montoOriginal = 100_000.0, modoReparto = ModoReparto.IGUALES),
            yearMonth = ym,
            integrantes = pair,
            currentUserEmail = ana.email,
            idUuid = "u-1"
        )
        assertEquals("2026-12-05", iguales.fecha)
        assertEquals(100_000L, iguales.montoClp)
        assertEquals(ModoReparto.IGUALES.sheetValue, iguales.modoReparto)
        assertEquals(TipoMovimiento.GASTO.sheetValue, iguales.tipoMovimiento)
        assertTrue(iguales.detalleRepartoJson.contains("50.0"))

        val personal = RecurringExpensePlanner.buildPendingMovimiento(
            entity = recurring(
                "r2",
                montoOriginal = 20_000.0,
                modoReparto = ModoReparto.PERSONAL,
                pagadoPor = beto.email
            ),
            yearMonth = ym,
            integrantes = pair,
            currentUserEmail = ana.email,
            idUuid = "u-2"
        )
        assertEquals(beto.email, personal.pagadoPor)
        assertTrue(personal.detalleRepartoJson.contains("\"beto@hogar.cl\":100.0"))

        val comun = RecurringExpensePlanner.buildPendingMovimiento(
            entity = recurring(
                "r3",
                montoOriginal = 60_000.0,
                modoReparto = ModoReparto.CIEN_COMUN,
                pagadoPor = "otro@externo.cl"
            ),
            yearMonth = ym,
            integrantes = pair,
            currentUserEmail = ana.email,
            idUuid = "u-3"
        )
        assertEquals(ana.email, comun.pagadoPor)
        assertEquals(ModoReparto.CIEN_COMUN.sheetValue, comun.modoReparto)

        val usd = RecurringExpensePlanner.buildPendingMovimiento(
            entity = recurring("r4", montoOriginal = 10.0, moneda = Moneda.USD, dayOfMonth = 31),
            yearMonth = YearMonth.of(2026, 2),
            integrantes = pair,
            currentUserEmail = ana.email,
            usdToClpRate = 950.0,
            idUuid = "u-4"
        )
        assertEquals("2026-02-28", usd.fecha)
        assertEquals(9_500L, usd.montoClp)
        assertEquals(950.0, usd.tipoCambio, 0.001)
    }
}
