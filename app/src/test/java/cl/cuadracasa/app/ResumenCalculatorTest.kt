package cl.cuadracasa.app

import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumenCalculatorTest {

    private fun mov(
        id: String,
        fecha: String,
        mesAnio: String,
        pagadoPor: String = "ana@hogar.cl",
        categoria: String = "Supermercado",
        montoClp: Long,
        tipo: TipoMovimiento = TipoMovimiento.GASTO
    ): Movimiento = Movimiento(
        idUuid = id,
        fecha = fecha,
        mesAnio = mesAnio,
        pagadoPor = pagadoPor,
        categoria = categoria,
        descripcion = "Mov $id",
        moneda = Moneda.CLP,
        montoOriginal = montoClp.toDouble(),
        tipoCambio = 1.0,
        montoClp = montoClp,
        modoReparto = if (tipo ==
            TipoMovimiento.INGRESO
        ) {
            ModoReparto.INGRESO
        } else {
            ModoReparto.IGUALES
        },
        detalleRepartoJson = """{"$pagadoPor":100.0}""",
        registradoPor = pagadoPor,
        tipoMovimiento = tipo
    )

    @Test
    fun `genera serie cronologica exacta de 12 meses consecutivos cruzando cambio de anio`() {
        val today = LocalDate.of(2026, 3, 15)
        val movimientos = listOf(
            mov("m1", "2025-04-10", "2025-04", montoClp = 100_000L, tipo = TipoMovimiento.GASTO),
            mov("m2", "2025-04-11", "2025-04", montoClp = 500_000L, tipo = TipoMovimiento.INGRESO),
            mov("m3", "2026-02-20", "2026-02", montoClp = 200_000L, tipo = TipoMovimiento.GASTO),
            mov("m4", "2026-03-05", "2026-03", montoClp = 300_000L, tipo = TipoMovimiento.GASTO),
            mov(
                "m5",
                "2026-03-01",
                "2026-03",
                montoClp = 1_000_000L,
                tipo = TipoMovimiento.INGRESO
            ),
            // Movimiento fuera de la ventana de 12 meses (2025-03) no debe aparecer en historial12Meses
            mov("old", "2025-03-31", "2025-03", montoClp = 999_999L, tipo = TipoMovimiento.GASTO)
        )

        val result = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = emptyList(),
            integrantes = listOf(Integrante("ana@hogar.cl", "Ana")),
            today = today
        )

        assertEquals(12, result.historial12Meses.size)
        assertEquals(
            listOf(
                "2025-04", "2025-05", "2025-06", "2025-07", "2025-08", "2025-09",
                "2025-10", "2025-11", "2025-12", "2026-01", "2026-02", "2026-03"
            ),
            result.historial12Meses.map { it.mesAnio }
        )

        // Primer mes de la serie (2025-04)
        val abril2025 = result.historial12Meses.first()
        assertEquals(500_000L, abril2025.ingresosClp)
        assertEquals(100_000L, abril2025.gastosClp)
        assertEquals(400_000L, abril2025.balanceClp)

        // Último mes de la serie (2026-03)
        val marzo2026 = result.historial12Meses.last()
        assertEquals(1_000_000L, marzo2026.ingresosClp)
        assertEquals(300_000L, marzo2026.gastosClp)
        assertEquals(700_000L, marzo2026.balanceClp)

        // KPIs del mes actual (2026-03)
        assertEquals(1_000_000L, result.ingresosMesClp)
        assertEquals(300_000L, result.gastosMesClp)
        assertEquals(700_000L, result.balanceNetoMesClp)
        assertEquals(70.0, requireNotNull(result.tasaAhorroPct), 0.001)

        // Promedio mensual considerando solo los 3 meses con actividad de gasto (100k + 200k + 300k) / 3 = 200k
        assertEquals(3, result.mesesConActividadGastos)
        assertEquals(200_000L, result.promedioMensualGastos12MesesClp)

        // Variación vs mes anterior (300k - 200k = +100k = +50%)
        assertEquals(200_000L, result.gastosMesAnteriorClp)
        assertEquals(100_000L, result.variacionVsMesAnteriorClp)
        assertEquals(50.0, requireNotNull(result.variacionVsMesAnteriorPct), 0.001)
    }

    @Test
    fun `tasa de ahorro es null cuando no hay ingresos registrados en el mes`() {
        val today = LocalDate.of(2026, 12, 3)
        val movimientos = listOf(
            mov("g1", "2026-12-01", "2026-12", montoClp = 150_000L, tipo = TipoMovimiento.GASTO)
        )

        val result = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = emptyList(),
            integrantes = emptyList(),
            today = today
        )

        assertEquals(0L, result.ingresosMesClp)
        assertEquals(150_000L, result.gastosMesClp)
        assertEquals(-150_000L, result.balanceNetoMesClp)
        assertNull(result.tasaAhorroPct)
    }

    @Test
    fun `deduplica movimientos por idUuid al combinar Sheets y Room pendientes`() {
        val sheetList = listOf(
            mov("uuid-1", "2026-12-01", "2026-12", montoClp = 50_000L, tipo = TipoMovimiento.GASTO)
        )
        val pendingList = listOf(
            // Duplicado de Sheets (aún marcado pendiente en transición): no debe duplicarse
            mov("uuid-1", "2026-12-01", "2026-12", montoClp = 50_000L, tipo = TipoMovimiento.GASTO),
            // Nuevo ingreso offline: sí debe incluirse inmediatamente
            mov(
                "uuid-2",
                "2026-12-02",
                "2026-12",
                montoClp = 400_000L,
                tipo = TipoMovimiento.INGRESO
            )
        )

        val merged = ResumenCalculator.mergeMovimientos(sheetList, pendingList)
        assertEquals(2, merged.size)

        val result = ResumenCalculator.calcular(
            movimientos = merged,
            presupuestoMesActual = emptyList(),
            integrantes = emptyList(),
            today = LocalDate.of(2026, 12, 3)
        )
        assertEquals(50_000L, result.gastosMesClp)
        assertEquals(400_000L, result.ingresosMesClp)
        assertEquals(350_000L, result.balanceNetoMesClp)
        assertEquals(87.5, requireNotNull(result.tasaAhorroPct), 0.001)
    }

    @Test
    fun `calcula presupuesto top 3 categorias con alerta y aportes por integrante`() {
        val today = LocalDate.of(2026, 12, 15)
        val integrantes = listOf(
            Integrante("ana@hogar.cl", "Ana"),
            Integrante("beto@hogar.cl", "Beto")
        )
        val presupuestos = listOf(
            PresupuestoItem(2, "Supermercado", 100_000L, "2026-12", 0, 0, 0.0, ""),
            PresupuestoItem(3, "Arriendo/Dividendo", 500_000L, "2026-12", 0, 0, 0.0, ""),
            PresupuestoItem(4, "Transporte/Bencina", 100_000L, "2026-12", 0, 0, 0.0, ""),
            PresupuestoItem(5, "Ocio/Salidas", 100_000L, "2026-12", 0, 0, 0.0, "")
        )
        val movimientos = listOf(
            mov(
                "g1",
                "2026-12-01",
                "2026-12",
                "ana@hogar.cl",
                "Arriendo/Dividendo",
                450_000L,
                TipoMovimiento.GASTO
            ),
            mov(
                "g2",
                "2026-12-02",
                "2026-12",
                "beto@hogar.cl",
                "Supermercado",
                150_000L,
                TipoMovimiento.GASTO
            ), // Supera presupuesto 100k
            mov(
                "g3",
                "2026-12-03",
                "2026-12",
                "ana@hogar.cl",
                "Transporte/Bencina",
                80_000L,
                TipoMovimiento.GASTO
            ),
            mov(
                "g4",
                "2026-12-04",
                "2026-12",
                "beto@hogar.cl",
                "Ocio/Salidas",
                20_000L,
                TipoMovimiento.GASTO
            ),
            mov(
                "i1",
                "2026-12-01",
                "2026-12",
                "ana@hogar.cl",
                "Sueldo / Pensión",
                1_200_000L,
                TipoMovimiento.INGRESO
            ),
            mov(
                "i2",
                "2026-12-02",
                "2026-12",
                "beto@hogar.cl",
                "Honorarios / Boletas",
                800_000L,
                TipoMovimiento.INGRESO
            )
        )

        val result = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = presupuestos,
            integrantes = integrantes,
            today = today
        )

        // Presupuesto total 800k, gastado 700k -> 87.5% ejecutado, 100k disponible
        assertEquals(800_000L, result.totalPresupuestadoClp)
        assertEquals(700_000L, result.gastosMesClp)
        assertEquals(100_000L, result.disponiblePresupuestoClp)
        assertEquals(87.5, requireNotNull(result.porcentajeEjecutadoPresupuesto), 0.001)
        assertEquals(15, result.dayOfMonth)
        assertEquals(31, result.daysInMonth)

        // Top 3 categorías (excluye Ocio/Salidas que es 4ta)
        assertEquals(3, result.topCategoriasGasto.size)
        assertEquals("Arriendo/Dividendo", result.topCategoriasGasto[0].categoria)
        assertFalse(result.topCategoriasGasto[0].superaPresupuesto)
        assertEquals("Supermercado", result.topCategoriasGasto[1].categoria)
        assertTrue(result.topCategoriasGasto[1].superaPresupuesto)
        assertEquals("Transporte/Bencina", result.topCategoriasGasto[2].categoria)
        assertFalse(result.topCategoriasGasto[2].superaPresupuesto)

        // Aportes por integrante
        assertEquals(2, result.aportesPorIntegrante.size)
        assertEquals("Ana", result.aportesPorIntegrante[0].displayName)
        assertEquals(1_200_000L, result.aportesPorIntegrante[0].montoClp)
        assertEquals("Beto", result.aportesPorIntegrante[1].displayName)
        assertEquals(800_000L, result.aportesPorIntegrante[1].montoClp)
    }

    @Test
    fun `TipoMovimiento interpreta columna N vacia o nula como GASTO por compatibilidad`() {
        assertEquals(TipoMovimiento.GASTO, TipoMovimiento.fromSheetValue(null))
        assertEquals(TipoMovimiento.GASTO, TipoMovimiento.fromSheetValue(""))
        assertEquals(TipoMovimiento.GASTO, TipoMovimiento.fromSheetValue("   "))
        assertEquals(TipoMovimiento.GASTO, TipoMovimiento.fromSheetValue("GASTO"))
        assertEquals(TipoMovimiento.INGRESO, TipoMovimiento.fromSheetValue("INGRESO"))
        assertEquals(TipoMovimiento.INGRESO, TipoMovimiento.fromSheetValue("ingreso"))
        assertEquals(TipoMovimiento.TRANSFERENCIA, TipoMovimiento.fromSheetValue("TRANSFERENCIA"))
        assertEquals(TipoMovimiento.TRANSFERENCIA, TipoMovimiento.fromSheetValue("transferencia"))
    }

    @Test
    fun `transferencias no alteran gastos ingresos ni aportes del resumen`() {
        val today = LocalDate.of(2026, 12, 15)
        val integrantes = listOf(
            Integrante("ana@hogar.cl", "Ana"),
            Integrante("beto@hogar.cl", "Beto")
        )
        val movimientos = listOf(
            mov("g1", "2026-12-01", "2026-12", "ana@hogar.cl", "Supermercado", 40_000L),
            mov(
                "i1",
                "2026-12-01",
                "2026-12",
                "ana@hogar.cl",
                "Sueldo",
                500_000L,
                TipoMovimiento.INGRESO
            ),
            mov(
                "t1",
                "2026-12-02",
                "2026-12",
                "beto@hogar.cl",
                "Transferencia",
                20_000L,
                TipoMovimiento.TRANSFERENCIA
            )
        )

        val result = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = emptyList(),
            integrantes = integrantes,
            today = today
        )

        assertEquals(40_000L, result.gastosMesClp)
        assertEquals(500_000L, result.ingresosMesClp)
        assertEquals(460_000L, result.balanceNetoMesClp)
        assertEquals(1, result.topCategoriasGasto.size)
        assertEquals("Supermercado", result.topCategoriasGasto.first().categoria)
        assertEquals(0L, result.aportesPorIntegrante.first { it.email == "beto@hogar.cl" }.montoClp)
    }

    @Test
    fun `deduplica integrantes repetidos en aportesPorIntegrante`() {
        val today = LocalDate.of(2026, 12, 15)
        val integrantesConDuplicado = listOf(
            Integrante("ana@hogar.cl", "Ana"),
            Integrante(" ANA@hogar.cl ", "Ana dup"),
            Integrante("beto@hogar.cl", "Beto")
        )
        val movimientos = listOf(
            mov(
                id = "i1",
                fecha = "2026-12-01",
                mesAnio = "2026-12",
                pagadoPor = "ana@hogar.cl",
                categoria = "Sueldo",
                montoClp = 1_000_000L,
                tipo = TipoMovimiento.INGRESO
            )
        )

        val result = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = emptyList(),
            integrantes = integrantesConDuplicado,
            today = today
        )

        assertEquals(2, result.aportesPorIntegrante.size)
        assertEquals(1_000_000L, result.aportesPorIntegrante[0].montoClp)
        assertEquals(0L, result.aportesPorIntegrante[1].montoClp)
    }

    @Test
    fun `formatMonthLabel convierte YYYY-MM a mes completo en espanol`() {
        assertEquals("Diciembre 2026", ResumenCalculator.formatMonthLabel("2026-12"))
        assertEquals("Enero 2026", ResumenCalculator.formatMonthLabel("2026-01"))
        assertEquals("invalido", ResumenCalculator.formatMonthLabel("invalido"))
    }

    @Test
    fun `KPIs y categorias responden al mes seleccionado y soporta filtro anual y Todo Anio`() {
        val today = LocalDate.of(2026, 12, 6)
        val integrantes = listOf(Integrante("ana@hogar.cl", "Ana"))
        val movimientos = listOf(
            mov("y25_1", "2025-03-10", "2025-03", categoria = "Salud", montoClp = 120_000L),
            mov(
                "y25_2",
                "2025-03-15",
                "2025-03",
                categoria = "Sueldo",
                montoClp = 800_000L,
                tipo = TipoMovimiento.INGRESO
            ),
            mov("y25_3", "2025-11-05", "2025-11", categoria = "Supermercado", montoClp = 280_000L),
            mov("y26_1", "2026-10-10", "2026-10", categoria = "Supermercado", montoClp = 300_000L),
            mov("y26_2", "2026-11-12", "2026-11", categoria = "Arriendo", montoClp = 600_000L),
            mov(
                "y26_3",
                "2026-11-20",
                "2026-11",
                categoria = "Sueldo",
                montoClp = 1_500_000L,
                tipo = TipoMovimiento.INGRESO
            )
        )

        // 1. Últimos 12 meses enfocando Noviembre 2026 (mientras Diciembre 2026 está en $0)
        val nov2026 = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = emptyList(),
            integrantes = integrantes,
            today = today,
            selectedYear = null,
            selectedMonth = "2026-11",
            wholeYear = false
        )
        assertEquals("2026-11", nov2026.currentMonth)
        assertEquals("Noviembre 2026", nov2026.currentMonthLabel)
        assertEquals(1_500_000L, nov2026.ingresosMesClp)
        assertEquals(600_000L, nov2026.gastosMesClp)
        assertEquals(900_000L, nov2026.balanceNetoMesClp)
        assertEquals(300_000L, nov2026.gastosMesAnteriorClp)
        assertEquals(listOf(2026, 2025), nov2026.availableYears)
        assertEquals("Arriendo", nov2026.topCategoriasGasto.first().categoria)

        // 2. Vista anual completa: Todo 2025
        val todo2025 = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = emptyList(),
            integrantes = integrantes,
            today = today,
            selectedYear = 2025,
            wholeYear = true
        )
        assertTrue(todo2025.isWholeYear)
        assertEquals(2025, todo2025.selectedYear)
        assertEquals("2025", todo2025.currentMonth)
        assertEquals("Año 2025", todo2025.currentMonthLabel)
        assertEquals(12, todo2025.historial12Meses.size)
        assertEquals("2025-01", todo2025.historial12Meses.first().mesAnio)
        assertEquals("2025-12", todo2025.historial12Meses.last().mesAnio)
        assertEquals(800_000L, todo2025.ingresosMesClp)
        assertEquals(400_000L, todo2025.gastosMesClp)
        assertEquals(400_000L, todo2025.balanceNetoMesClp)
        assertEquals(2, todo2025.mesesConActividadGastos)
        assertEquals(200_000L, todo2025.promedioMensualGastos12MesesClp)
        assertEquals("Supermercado", todo2025.topCategoriasGasto.first().categoria)

        // 3. Mes puntual dentro del año 2025: Marzo 2025
        val mar2025 = ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = emptyList(),
            integrantes = integrantes,
            today = today,
            selectedYear = 2025,
            selectedMonth = "2025-03",
            wholeYear = false
        )
        assertFalse(mar2025.isWholeYear)
        assertEquals("2025-03", mar2025.currentMonth)
        assertEquals("Marzo 2025", mar2025.currentMonthLabel)
        assertEquals(800_000L, mar2025.ingresosMesClp)
        assertEquals(120_000L, mar2025.gastosMesClp)
        assertEquals("Salud", mar2025.topCategoriasGasto.first().categoria)
    }
}
