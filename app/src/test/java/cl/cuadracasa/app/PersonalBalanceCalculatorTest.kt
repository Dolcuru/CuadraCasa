package cl.cuadracasa.app

import cl.cuadracasa.app.domain.logic.PersonalBalanceCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalBalanceCalculatorTest {

    private val miembros = listOf(
        Integrante(email = "nico@x.cl", nombre = "Nicolás"),
        Integrante(email = "dani@x.cl", nombre = "Daniela")
    )

    @Test
    fun `separa flujo bancario y gasto real incluyendo compartidos y transferencias`() {
        val movimientos = listOf(
            mov(
                id = "ing-1",
                fecha = "2026-03-01",
                pagadoPor = "nico@x.cl",
                categoria = "Sueldo",
                montoClp = 1_000_000L,
                modoReparto = ModoReparto.INGRESO,
                detalle = "{}",
                tipo = TipoMovimiento.INGRESO
            ),
            mov(
                id = "g-ind",
                fecha = "2026-03-05",
                pagadoPor = "nico@x.cl",
                categoria = "Transporte",
                montoClp = 200_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalle = """{"nico@x.cl":100.0}""",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "g-comp-nico",
                fecha = "2026-03-10",
                pagadoPor = "nico@x.cl",
                categoria = "Supermercado",
                montoClp = 100_000L,
                modoReparto = ModoReparto.IGUALES,
                detalle = """{"nico@x.cl":50.0,"dani@x.cl":50.0}""",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "g-comp-dani",
                fecha = "2026-03-12",
                pagadoPor = "dani@x.cl",
                categoria = "Cuentas y Servicios",
                montoClp = 60_000L,
                modoReparto = ModoReparto.IGUALES,
                detalle = """{"nico@x.cl":50.0,"dani@x.cl":50.0}""",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "tr-1",
                fecha = "2026-03-20",
                pagadoPor = "dani@x.cl",
                categoria = "Transferencia",
                montoClp = 20_000L,
                modoReparto = ModoReparto.TRANSFERENCIA,
                detalle = """{"nico@x.cl":100.0}""",
                tipo = TipoMovimiento.TRANSFERENCIA
            )
        )

        val nico = PersonalBalanceCalculator.calcular(
            movimientos = movimientos,
            integrantes = miembros,
            personEmail = "nico@x.cl",
            selectedYear = 2026,
            wholeYear = true,
            today = LocalDate.of(2026, 3, 25)
        )

        assertEquals(1_000_000L, nico.ingresosClp)
        assertEquals(20_000L, nico.transferenciasRecibidasClp)
        assertEquals(1_020_000L, nico.totalEntradasClp)
        assertEquals(300_000L, nico.gastosPagadosClp)
        assertEquals(0L, nico.transferenciasEnviadasClp)
        assertEquals(300_000L, nico.totalSalidasClp)
        assertEquals(720_000L, nico.flujoNetoClp)

        assertEquals(200_000L, nico.gastoRealIndividualClp)
        assertEquals(80_000L, nico.gastoRealCompartidoClp)
        assertEquals(280_000L, nico.gastoRealTotalClp)
        assertEquals(20_000L, nico.diferenciaPagadoVsRealClp)

        assertEquals(2, nico.categoriasPagado.size)
        assertEquals(3, nico.categoriasGastoReal.size)

        val dani = PersonalBalanceCalculator.calcular(
            movimientos = movimientos,
            integrantes = miembros,
            personEmail = "dani@x.cl",
            selectedYear = 2026,
            wholeYear = true,
            today = LocalDate.of(2026, 3, 25)
        )
        assertEquals(0L, dani.totalEntradasClp)
        assertEquals(60_000L, dani.gastosPagadosClp)
        assertEquals(20_000L, dani.transferenciasEnviadasClp)
        assertEquals(80_000L, dani.totalSalidasClp)
        assertEquals(-80_000L, dani.flujoNetoClp)
        assertEquals(80_000L, dani.gastoRealCompartidoClp)
        assertEquals(-20_000L, dani.diferenciaPagadoVsRealClp)
    }

    @Test
    fun `fallback seguro en gastos sin Detalle_Reparto`() {
        val movimientos = listOf(
            mov(
                id = "legacy-ind",
                fecha = "2026-05-01",
                pagadoPor = "nico@x.cl",
                categoria = "Salud",
                montoClp = 45_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalle = "",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "legacy-eq",
                fecha = "2026-05-02",
                pagadoPor = "nico@x.cl",
                categoria = "Hogar",
                montoClp = 50_000L,
                modoReparto = ModoReparto.IGUALES,
                detalle = "",
                tipo = TipoMovimiento.GASTO
            )
        )

        val nico = PersonalBalanceCalculator.calcular(
            movimientos = movimientos,
            integrantes = miembros,
            personEmail = "nico@x.cl",
            selectedYear = 2026,
            wholeYear = true
        )

        // Ambos salieron del banco de Nicolás
        assertEquals(95_000L, nico.gastosPagadosClp)
        // Solo el Individual entra automático al gasto real; el de partes iguales espera confirmación
        assertEquals(45_000L, nico.gastoRealIndividualClp)
        assertEquals(0L, nico.gastoRealCompartidoClp)
        assertEquals(45_000L, nico.gastoRealTotalClp)
    }

    @Test
    fun `filtra correctamente por anio completo y por mes puntual`() {
        val movimientos = listOf(
            mov(
                id = "y25",
                fecha = "2025-12-15",
                pagadoPor = "nico@x.cl",
                categoria = "Regalos",
                montoClp = 100_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalle = """{"nico@x.cl":100.0}""",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "y26-ene",
                fecha = "2026-01-10",
                pagadoPor = "nico@x.cl",
                categoria = "Supermercado",
                montoClp = 80_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalle = """{"nico@x.cl":100.0}""",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "y26-feb",
                fecha = "2026-02-10",
                pagadoPor = "nico@x.cl",
                categoria = "Supermercado",
                montoClp = 120_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalle = """{"nico@x.cl":100.0}""",
                tipo = TipoMovimiento.GASTO
            )
        )

        val full2026 = PersonalBalanceCalculator.calcular(
            movimientos = movimientos,
            integrantes = miembros,
            personEmail = "nico@x.cl",
            selectedYear = 2026,
            wholeYear = true
        )
        assertTrue(full2026.isWholeYear)
        assertEquals(listOf(2026, 2025), full2026.availableYears)
        assertEquals(200_000L, full2026.totalSalidasClp)
        assertEquals(12, full2026.historialAnual.size)
        assertEquals(100_000L, full2026.promedioMensualSalidasClp)
        assertEquals(2, full2026.mesesConActividadSalidas)

        val feb2026 = PersonalBalanceCalculator.calcular(
            movimientos = movimientos,
            integrantes = miembros,
            personEmail = "nico@x.cl",
            selectedYear = 2026,
            selectedMonth = "2026-02",
            wholeYear = false
        )
        assertFalse(feb2026.isWholeYear)
        assertEquals("2026-02", feb2026.periodKey)
        assertEquals("Febrero 2026", feb2026.periodLabel)
        assertEquals(120_000L, feb2026.totalSalidasClp)
    }

    @Test
    fun calcular_handlesMalformedDatesInvalidSelectedMonthAndMixedCaseCategories() {
        val malformed = mov(
            id = "m-bad",
            fecha = "15/01/2026",
            pagadoPor = "ana@hogar.cl",
            categoria = "Supermercado",
            montoClp = 10_000L,
            modoReparto = ModoReparto.PERSONAL,
            detalle = """{"ana@hogar.cl":100.0}""",
            tipo = TipoMovimiento.GASTO
        ).copy(mesAnio = "")
        val m1 = mov(
            id = "m1",
            fecha = "2026-03-01",
            pagadoPor = "ana@hogar.cl",
            categoria = "Supermercado",
            montoClp = 30_000L,
            modoReparto = ModoReparto.PERSONAL,
            detalle = """{"ana@hogar.cl":100.0}""",
            tipo = TipoMovimiento.GASTO
        )
        val m2 = mov(
            id = "m2",
            fecha = "2026-03-05",
            pagadoPor = "ana@hogar.cl",
            categoria = "supermercado",
            montoClp = 20_000L,
            modoReparto = ModoReparto.PERSONAL,
            detalle = """{"ana@hogar.cl":100.0}""",
            tipo = TipoMovimiento.GASTO
        )

        val result = PersonalBalanceCalculator.calcular(
            movimientos = listOf(malformed, m1, m2),
            integrantes = listOf(Integrante("ana@hogar.cl", "Ana")),
            personEmail = "ana@hogar.cl",
            selectedYear = 2026,
            selectedMonth = "2026-13",
            wholeYear = false
        )

        assertTrue(result.isWholeYear)
        assertEquals("2026", result.periodKey)
        assertEquals(1, result.categoriasPagado.size)
        assertEquals(50_000L, result.categoriasPagado.first().gastadoClp)
        assertEquals(1, result.categoriasGastoReal.size)
        assertEquals(50_000L, result.categoriasGastoReal.first().gastadoClp)
    }

    @Test
    fun `gasto real en montos impares cuadra con liquidacion y con la suma de categorias`() {
        val movimientos = listOf(
            mov(
                id = "odd-1",
                fecha = "2026-04-01",
                pagadoPor = "nico@x.cl",
                categoria = "Supermercado",
                montoClp = 1_001L,
                modoReparto = ModoReparto.IGUALES,
                detalle = """{"nico@x.cl":50.0,"dani@x.cl":50.0}""",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "odd-2",
                fecha = "2026-04-02",
                pagadoPor = "dani@x.cl",
                categoria = "Farmacia",
                montoClp = 3_333L,
                modoReparto = ModoReparto.IGUALES,
                detalle = """{"nico@x.cl":50.0,"dani@x.cl":50.0}""",
                tipo = TipoMovimiento.GASTO
            ),
            mov(
                id = "odd-3",
                fecha = "2026-04-03",
                pagadoPor = "nico@x.cl",
                categoria = "Restaurante",
                montoClp = 9_999L,
                modoReparto = ModoReparto.IGUALES,
                detalle = """{"nico@x.cl":50.0,"dani@x.cl":50.0}""",
                tipo = TipoMovimiento.GASTO
            )
        )

        val nico = PersonalBalanceCalculator.calcular(
            movimientos = movimientos,
            integrantes = miembros,
            personEmail = "nico@x.cl",
            selectedYear = 2026,
            wholeYear = true
        )
        val dani = PersonalBalanceCalculator.calcular(
            movimientos = movimientos,
            integrantes = miembros,
            personEmail = "dani@x.cl",
            selectedYear = 2026,
            wholeYear = true
        )
        val liq = cl.cuadracasa.app.domain.logic.LiquidacionCalculator.calcular(
            integrantes = miembros,
            movimientos = movimientos
        )

        assertEquals(14_333L, nico.gastoRealTotalClp + dani.gastoRealTotalClp)
        assertEquals(nico.gastoRealTotalClp, nico.categoriasGastoReal.sumOf { it.gastadoClp })
        assertEquals(dani.gastoRealTotalClp, dani.categoriasGastoReal.sumOf { it.gastadoClp })
        assertEquals(liq.saldos[0].correspondeClp, nico.gastoRealTotalClp)
        assertEquals(liq.saldos[1].correspondeClp, dani.gastoRealTotalClp)
    }

    private fun mov(
        id: String,
        fecha: String,
        pagadoPor: String,
        categoria: String,
        montoClp: Long,
        modoReparto: ModoReparto,
        detalle: String,
        tipo: TipoMovimiento
    ): Movimiento = Movimiento(
        idUuid = id,
        fecha = fecha,
        mesAnio = fecha.take(7),
        pagadoPor = pagadoPor,
        categoria = categoria,
        descripcion = categoria,
        moneda = Moneda.CLP,
        montoOriginal = montoClp.toDouble(),
        tipoCambio = 1.0,
        montoClp = montoClp,
        modoReparto = modoReparto,
        detalleRepartoJson = detalle,
        registradoPor = pagadoPor,
        tipoMovimiento = tipo
    )
}
