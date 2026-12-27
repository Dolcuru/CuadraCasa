package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.domain.logic.statements.ParsedStatementMovement
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.budget.PresupuestoUiState
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.components.buildStableMovimientoKeys
import cl.cuadracasa.app.ui.data.DatosSortOrder
import cl.cuadracasa.app.ui.data.DatosUiState
import cl.cuadracasa.app.ui.expense.NuevoGastoUiState
import cl.cuadracasa.app.ui.expense.equalPorcentajesInput
import cl.cuadracasa.app.ui.expense.formatDecimalUs
import cl.cuadracasa.app.ui.imports.ImportMovementFilter
import cl.cuadracasa.app.ui.imports.ImportarCartolaUiState
import cl.cuadracasa.app.ui.onboarding.googleScopeDescriptionRes
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewModelsAndUiLogicTest {

    private val ana = Integrante(email = "ana@hogar.cl", nombre = "Ana")
    private val benja = Integrante(email = "benja@hogar.cl", nombre = "Benja")
    private val carla = Integrante(email = "carla@hogar.cl", nombre = "Carla")

    // --- RefreshGate ---

    @Test
    fun refreshGate_freshWithinTtl_andStaleOnExpiryOrVersionBump() {
        var now = 10_000L
        val gate = RefreshGate(ttlMs = 30_000L, clock = { now })

        assertFalse(gate.isFresh(configVersion = 1L, dataVersion = 1L))

        gate.markLoaded(configVersion = 1L, dataVersion = 1L)
        assertTrue(gate.isFresh(configVersion = 1L, dataVersion = 1L))

        now += 29_999L
        assertTrue(gate.isFresh(configVersion = 1L, dataVersion = 1L))

        // Config version changed -> stale immediately
        assertFalse(gate.isFresh(configVersion = 2L, dataVersion = 1L))
        // Data version changed -> stale immediately
        assertFalse(gate.isFresh(configVersion = 1L, dataVersion = 2L))

        // TTL reached -> stale
        now += 1L
        assertFalse(gate.isFresh(configVersion = 1L, dataVersion = 1L))

        // Re-marked and then explicitly invalidated
        gate.markLoaded(configVersion = 2L, dataVersion = 2L)
        assertTrue(gate.isFresh(configVersion = 2L, dataVersion = 2L))
        gate.invalidate()
        assertFalse(gate.isFresh(configVersion = 2L, dataVersion = 2L))
    }

    // --- LoginScreen scope descriptions ---

    @Test
    fun googleScopeDescriptionRes_mapsKnownScopesToStringResources() {
        assertEquals(
            R.string.onboarding_scope_drive_file,
            googleScopeDescriptionRes(Constants.SCOPE_DRIVE_FILE)
        )
        assertEquals(
            R.string.onboarding_scope_email,
            googleScopeDescriptionRes(Constants.SCOPE_USERINFO_EMAIL)
        )
        assertEquals(
            R.string.onboarding_scope_profile,
            googleScopeDescriptionRes(Constants.SCOPE_USERINFO_PROFILE)
        )
        assertNull(googleScopeDescriptionRes("custom.scope"))
    }

    // --- NuevoGastoUiState & helpers ---

    @Test
    fun nuevoGastoUiState_clpInlineAdditionAndUsdConversionPreview() {
        val clpState = NuevoGastoUiState(
            moneda = Moneda.CLP,
            montoInput = "12500+4500+3000"
        )
        assertEquals(20_000L, clpState.montoClpPreview)

        val usdState = NuevoGastoUiState(
            moneda = Moneda.USD,
            montoInput = "25.50",
            tipoCambioInput = "950.00"
        )
        assertEquals(24_225L, usdState.montoClpPreview)
    }

    @Test
    fun nuevoGastoUiState_multiRecipientTransferSumsPerRecipient() {
        val state = NuevoGastoUiState(
            tipoMovimiento = TipoMovimiento.TRANSFERENCIA,
            integrantes = listOf(ana, benja, carla),
            pagadoPorEmail = ana.email,
            transferRecipientEmails = setOf(benja.email, carla.email),
            transferRecipientAmounts = mapOf(
                benja.email to "15000",
                carla.email to "25000+5000"
            ),
            moneda = Moneda.CLP
        )

        assertTrue(state.isMultiRecipientTransfer)
        assertEquals(2, state.selectedTransferRecipients.size)
        assertEquals(45_000L, state.montoClpPreview)
    }

    @Test
    fun nuevoGastoUiState_percentageValidationRejectsNegativeAndWrongSum() {
        val valid = NuevoGastoUiState(
            integrantes = listOf(ana, benja),
            modoReparto = ModoReparto.PORCENTAJE,
            porcentajesInput = mapOf(ana.email to "60.00", benja.email to "40.00")
        )
        assertTrue(valid.isPorcentajeSumValid)
        assertFalse(valid.hasNegativePorcentaje)

        val negative = valid.copy(
            porcentajesInput = mapOf(ana.email to "120.00", benja.email to "-20.00")
        )
        assertTrue(negative.hasNegativePorcentaje)
        assertFalse(negative.isPorcentajeSumValid)

        val wrongSum = valid.copy(
            porcentajesInput = mapOf(ana.email to "50.00", benja.email to "30.00")
        )
        assertFalse(wrongSum.isPorcentajeSumValid)
    }

    @Test
    fun formatDecimalUs_usesDotDecimalSeparatorRegardlessOfDefaultLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("es-CL"))
            assertEquals("33.33", formatDecimalUs(33.3333))
            val split = equalPorcentajesInput(listOf(ana, benja, carla), ana.email)
            assertTrue(split.values.all { !it.contains(",") })
        } finally {
            Locale.setDefault(previous)
        }
    }

    // --- ImportarCartolaUiState ---

    @Test
    fun importarCartolaUiState_filtersAndExcludesAlreadyInSheetFromTotals() {
        val gastoNuevo = ParsedStatementMovement(
            idUuid = "1",
            fechaIso = "2026-04-05",
            descripcion = "Supermercado",
            montoClp = 35_000L,
            tipoMovimiento = TipoMovimiento.GASTO,
            categoria = "Supermercado",
            sourceLabel = "Itaú",
            sourceFileName = "cartola.pdf",
            selected = true,
            alreadyInSheet = false
        )
        val gastoDuplicado = ParsedStatementMovement(
            idUuid = "2",
            fechaIso = "2026-04-04",
            descripcion = "Farmacia",
            montoClp = 12_000L,
            tipoMovimiento = TipoMovimiento.GASTO,
            categoria = "Salud/Farmacia",
            sourceLabel = "Itaú",
            sourceFileName = "cartola.pdf",
            selected = true,
            alreadyInSheet = true
        )
        val ingresoNuevo = ParsedStatementMovement(
            idUuid = "3",
            fechaIso = "2026-04-01",
            descripcion = "Sueldo",
            montoClp = 1_200_000L,
            tipoMovimiento = TipoMovimiento.INGRESO,
            categoria = "Sueldo / Pensión",
            sourceLabel = "Itaú",
            sourceFileName = "cartola.pdf",
            selected = true,
            alreadyInSheet = false
        )

        val state = ImportarCartolaUiState(
            items = listOf(gastoNuevo, gastoDuplicado, ingresoNuevo),
            filter = ImportMovementFilter.TODOS
        )

        assertEquals(3, state.filteredItems.size)
        assertEquals(2, state.selectedItems.size)
        assertEquals(35_000L, state.selectedExpenseTotalClp)
        assertEquals(1_200_000L, state.selectedIncomeTotalClp)

        assertEquals(2, state.copy(filter = ImportMovementFilter.GASTOS).filteredItems.size)
        assertEquals(1, state.copy(filter = ImportMovementFilter.INGRESOS).filteredItems.size)
    }

    // --- PresupuestoUiState ---

    @Test
    fun presupuestoUiState_computesTotalsAndMonthNavigationBounds() {
        val items = listOf(
            PresupuestoItem(
                rowNumber = 2,
                categoria = "Supermercado",
                presupuestoMensualClp = 300_000L,
                mesReferencia = "2026-04",
                gastadoMesClp = 180_000L,
                disponibleClp = 120_000L,
                porcentajeUso = 0.6,
                updatedAt = "2026-04-10T12:00:00Z"
            ),
            PresupuestoItem(
                rowNumber = 3,
                categoria = "Cuentas y Servicios",
                presupuestoMensualClp = 100_000L,
                mesReferencia = "2026-04",
                gastadoMesClp = 110_000L,
                disponibleClp = -10_000L,
                porcentajeUso = 1.1,
                updatedAt = "2026-04-10T12:00:00Z"
            )
        )

        val state = PresupuestoUiState(
            currentMonth = "2026-04",
            selectedMonth = "2026-04",
            itemsByMonth = mapOf("2026-03" to emptyList(), "2026-04" to items),
            items = items
        )

        assertEquals(400_000L, state.totalPresupuestado)
        assertEquals(290_000L, state.totalGastado)
        assertEquals(110_000L, state.totalDisponible)
        assertTrue(state.isViewingCurrentMonth)
        assertTrue(state.canGoPreviousMonth)
        assertFalse(state.canGoNextMonth)

        val prev = state.copy(selectedMonth = "2026-03")
        assertFalse(prev.isViewingCurrentMonth)
        assertFalse(prev.canGoPreviousMonth)
        assertTrue(prev.canGoNextMonth)
    }

    // --- DatosUiState ---

    @Test
    fun datosUiState_activeFilterCountAndSubtotalFiltering() {
        val m1 = Movimiento(
            idUuid = "u1",
            fecha = "2026-04-10",
            mesAnio = "2026-04",
            pagadoPor = ana.email,
            categoria = "Supermercado",
            descripcion = "Lider",
            moneda = Moneda.CLP,
            montoOriginal = 50_000.0,
            tipoCambio = 1.0,
            montoClp = 50_000L,
            modoReparto = ModoReparto.IGUALES,
            detalleRepartoJson = "{}",
            registradoPor = ana.email,
            tipoMovimiento = TipoMovimiento.GASTO
        )
        val m2 = m1.copy(
            idUuid = "u2",
            fecha = "2026-03-15",
            mesAnio = "2026-03",
            pagadoPor = benja.email,
            categoria = "Sueldo / Pensión",
            descripcion = "Sueldo",
            montoOriginal = 800_000.0,
            montoClp = 800_000L,
            tipoMovimiento = TipoMovimiento.INGRESO
        )

        val base = DatosUiState(
            integrantes = listOf(ana, benja),
            syncedMovimientos = listOf(m1, m2)
        ).withDerived()
        assertEquals(0, base.activeFilterCount)
        assertFalse(base.hasActiveFilters)
        assertEquals(2, base.filteredCount)

        val filtered = base.copy(
            selectedFilter = MovimientoFilter.GASTOS,
            selectedMonth = "2026-04",
            sortOrder = DatosSortOrder.MAYOR_MONTO
        ).withDerived()
        assertEquals(3, filtered.activeFilterCount)
        assertTrue(filtered.hasActiveFilters)
        assertEquals(1, filtered.filteredCount)
        assertEquals(50_000L, filtered.filteredGastosClp)
        assertEquals(0L, filtered.filteredIngresosClp)
    }

    @Test
    fun buildStableMovimientoKeys_preservesIdentityAndDisambiguatesDuplicates() {
        val m1 = Movimiento(
            idUuid = "u1",
            fecha = "2026-04-10",
            mesAnio = "2026-04",
            pagadoPor = ana.email,
            categoria = "Supermercado",
            descripcion = "Lider",
            moneda = Moneda.CLP,
            montoOriginal = 10_000.0,
            tipoCambio = 1.0,
            montoClp = 10_000L,
            modoReparto = ModoReparto.IGUALES,
            detalleRepartoJson = "{}",
            registradoPor = ana.email,
            tipoMovimiento = TipoMovimiento.GASTO
        )
        val m2 = m1.copy(idUuid = "u2")
        val dup = m1.copy(descripcion = "Copia manual")

        assertEquals(
            listOf("synced_u1", "synced_u2", "synced_u1#2"),
            buildStableMovimientoKeys(listOf(m1, m2, dup), prefix = "synced_")
        )
        assertEquals(
            listOf("synced_u2", "synced_u1"),
            buildStableMovimientoKeys(listOf(m2, m1), prefix = "synced_")
        )
    }
}
