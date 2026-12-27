package cl.cuadracasa.app

import cl.cuadracasa.app.domain.logic.BudgetPaceCalculator
import cl.cuadracasa.app.domain.logic.CategoryHistoryMatcher
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.budget.PresupuestoUiState
import cl.cuadracasa.app.ui.data.DatosUiState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundTwoImprovementsTest {

    @Test
    fun categoryHistoryMatcherNormalizesAccentsAndBankNoise() {
        assertEquals(
            "copec marina",
            CategoryHistoryMatcher.normalizeKey("COPEC *P MARINA MALL /SANTIAGO /CHL")
        )
        assertEquals(
            "lider express",
            CategoryHistoryMatcher.normalizeKey("Compra Líder Express 1234 Viña del Mar")
        )
        assertEquals(
            "farmacia cruz verde",
            CategoryHistoryMatcher.normalizeKey("Farmacia Cruz Verde Sucursal 42")
        )
    }

    @Test
    fun categoryHistoryMatcherSuggestsExactPrefixAndPrimaryTokenMatches() {
        val history = mapOf(
            "copec" to "Transporte",
            "jumbo" to "Supermercado",
            "farmacia cruz verde" to "Salud"
        )
        val categories = listOf("Supermercado", "Transporte", "Salud", "Otros")

        assertEquals(
            "Transporte",
            CategoryHistoryMatcher.suggestCategory(
                description = "COPEC *P MARINA MALL /SANTIAGO",
                history = history,
                availableCategories = categories
            )
        )
        assertEquals(
            "Supermercado",
            CategoryHistoryMatcher.suggestCategory(
                description = "Jumbo Viña del Mar",
                history = history,
                availableCategories = categories
            )
        )
        assertEquals(
            "Salud",
            CategoryHistoryMatcher.suggestCategory(
                description = "Farmacia Cruz Verde",
                history = history,
                availableCategories = categories
            )
        )
        assertNull(
            CategoryHistoryMatcher.suggestCategory(
                description = "Decathlon",
                history = history,
                availableCategories = categories
            )
        )
    }

    @Test
    fun categoryHistoryMatcherIgnoresRemovedCategories() {
        val history = mapOf("netflix" to "Streaming")
        val categories = listOf("Supermercado", "Transporte", "Otros")

        assertNull(
            CategoryHistoryMatcher.suggestCategory(
                description = "Netflix",
                history = history,
                availableCategories = categories
            )
        )
    }

    @Test
    fun budgetPaceCalculatorComputesCurrentMonthPaceAndDetectsOverPace() {
        val today = LocalDate.of(2026, 12, 6)
        val pace = BudgetPaceCalculator.paceForMonth("2026-12", today = today)

        assertNotNull(pace)
        assertEquals(6, pace!!.dayOfMonth)
        assertEquals(31, pace.daysInMonth)
        assertEquals(19, pace.elapsedPercent)

        // Past and future months have no active pace indicator
        assertNull(BudgetPaceCalculator.paceForMonth("2026-11", today = today))
        assertNull(BudgetPaceCalculator.paceForMonth("2027-01", today = today))

        // 45% spent on day 6 (19% elapsed) -> over pace
        assertTrue(BudgetPaceCalculator.isOverPace(45_000L, 100_000L, pace))

        // 25% spent on day 6 (19% + 12% margin = 31%) -> still within margin
        assertFalse(BudgetPaceCalculator.isOverPace(25_000L, 100_000L, pace))

        // 15% spent (< 25% minimum threshold) -> no noisy alert
        assertFalse(BudgetPaceCalculator.isOverPace(15_000L, 100_000L, pace))

        // Already over budget (>100%) -> handled as "Excedido", not "Sobre ritmo"
        assertFalse(BudgetPaceCalculator.isOverPace(120_000L, 100_000L, pace))

        // Budget = 0 or null pace -> never over pace
        assertFalse(BudgetPaceCalculator.isOverPace(50_000L, 0L, pace))
        assertFalse(BudgetPaceCalculator.isOverPace(50_000L, 100_000L, null))
    }

    @Test
    fun datosUiStateFiltersByMonthAndComputesLiveSubtotals() {
        val decGasto = sampleMovimiento(
            id = "1",
            mesAnio = "2026-12",
            categoria = "Supermercado",
            descripcion = "Jumbo",
            montoClp = 53_000L,
            tipo = TipoMovimiento.GASTO
        )
        val decIngreso = sampleMovimiento(
            id = "2",
            mesAnio = "2026-12",
            categoria = "Sueldo",
            descripcion = "Aporte mensual",
            montoClp = 200_000L,
            tipo = TipoMovimiento.INGRESO
        )
        val novGasto = sampleMovimiento(
            id = "3",
            mesAnio = "2026-11",
            categoria = "Supermercado",
            descripcion = "Líder",
            montoClp = 41_500L,
            tipo = TipoMovimiento.GASTO
        )

        val stateAll = DatosUiState(
            pendingMovimientos = listOf(decGasto),
            syncedMovimientos = listOf(decIngreso, novGasto)
        ).withDerived()
        assertEquals(listOf("2026-12", "2026-11"), stateAll.availableMonths)
        assertEquals(3, stateAll.filteredCount)
        assertEquals(94_500L, stateAll.filteredGastosClp)
        assertEquals(200_000L, stateAll.filteredIngresosClp)
        assertFalse(stateAll.hasActiveFilters)

        val stateDecGastos = stateAll.copy(
            selectedMonth = "2026-12",
            selectedFilter = MovimientoFilter.GASTOS,
            searchQuery = "Supermercado"
        ).withDerived()
        assertTrue(stateDecGastos.hasActiveFilters)
        assertEquals(1, stateDecGastos.filteredCount)
        assertEquals(53_000L, stateDecGastos.filteredGastosClp)
        assertEquals(0L, stateDecGastos.filteredIngresosClp)

        // Si un registro pendiente ya aterrizó en Sheets (mismo UUID con distinta caja),
        // no debe duplicarse ni sumarse dos veces en Datos.
        val syncedCopy = decGasto.copy(idUuid = "1".uppercase())
        val stateWithOverlap = DatosUiState(
            pendingMovimientos = listOf(decGasto.copy(idUuid = "abc-1")),
            syncedMovimientos = listOf(syncedCopy.copy(idUuid = "ABC-1"), novGasto)
        ).withDerived()
        assertEquals(0, stateWithOverlap.filteredPending.size)
        assertEquals(2, stateWithOverlap.filteredCount)
        assertEquals(94_500L, stateWithOverlap.filteredGastosClp)
    }

    @Test
    fun presupuestoUiStateComputesAvailableMonthsAndNavigationBounds() {
        val novItem = PresupuestoItem(
            rowNumber = 2,
            categoria = "Supermercado",
            presupuestoMensualClp = 300_000L,
            mesReferencia = "2026-11",
            gastadoMesClp = 280_000L,
            disponibleClp = 20_000L,
            porcentajeUso = 0.93,
            updatedAt = ""
        )
        val decItem = novItem.copy(rowNumber = 3, mesReferencia = "2026-12")
        val stateDec = PresupuestoUiState(
            currentMonth = "2026-12",
            selectedMonth = "2026-12",
            itemsByMonth = mapOf("2026-11" to listOf(novItem), "2026-12" to listOf(decItem)),
            items = listOf(decItem)
        )

        assertEquals(listOf("2026-11", "2026-12"), stateDec.availableMonths)
        assertTrue(stateDec.isViewingCurrentMonth)
        assertTrue(stateDec.canGoPreviousMonth)
        assertFalse(stateDec.canGoNextMonth)

        val stateNov = stateDec.copy(selectedMonth = "2026-11", items = listOf(novItem))
        assertFalse(stateNov.isViewingCurrentMonth)
        assertFalse(stateNov.canGoPreviousMonth)
        assertTrue(stateNov.canGoNextMonth)
    }

    private fun sampleMovimiento(
        id: String,
        mesAnio: String,
        categoria: String,
        descripcion: String,
        montoClp: Long,
        tipo: TipoMovimiento
    ): Movimiento = Movimiento(
        idUuid = id,
        fecha = "$mesAnio-05",
        mesAnio = mesAnio,
        pagadoPor = "nicolas@casa.cl",
        categoria = categoria,
        descripcion = descripcion,
        moneda = Moneda.CLP,
        montoOriginal = montoClp.toDouble(),
        tipoCambio = 1.0,
        montoClp = montoClp,
        modoReparto = ModoReparto.IGUALES,
        detalleRepartoJson = """{"nicolas@casa.cl":100.0}""",
        registradoPor = "nicolas@casa.cl",
        tipoMovimiento = tipo
    )
}
