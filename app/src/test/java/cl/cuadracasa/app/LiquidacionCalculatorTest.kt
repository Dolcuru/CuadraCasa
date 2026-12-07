package cl.cuadracasa.app

import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidacionCalculatorTest {

    @Test
    fun `calcula saldos y transferencias y construye exactamente 29 filas A2 a D30`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto"),
            Integrante("c@x.cl", "Cata")
        )
        val detalleIguales = RepartoCalculator.toJson(
            RepartoCalculator.calcularDetalleReparto(ModoReparto.IGUALES, miembros, "a@x.cl")
        )
        val movimientos = listOf(
            Movimiento(
                idUuid = "1",
                fecha = "2026-12-01",
                mesAnio = "2026-12",
                pagadoPor = "a@x.cl",
                categoria = "Supermercado",
                descripcion = "Compras",
                moneda = Moneda.CLP,
                montoOriginal = 30000.0,
                tipoCambio = 1.0,
                montoClp = 30000L,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = detalleIguales,
                registradoPor = "a@x.cl"
            )
        )

        val result = LiquidacionCalculator.calcular(miembros, movimientos)
        assertEquals(3, result.saldos.size)
        assertEquals(20001L, result.saldos[0].saldoNetoClp)
        assertEquals(-9999L, result.saldos[1].saldoNetoClp)
        assertEquals(-10002L, result.saldos[2].saldoNetoClp)

        assertEquals(2, result.transferencias.size)
        assertEquals("c@x.cl", result.transferencias[0].deudor)
        assertEquals("a@x.cl", result.transferencias[0].acreedor)
        assertEquals(10002L, result.transferencias[0].montoClp)

        val sheetRows = LiquidacionCalculator.buildSheetRowsA2ToD30(result)
        assertEquals(29, sheetRows.size)
        // Fila 13 (índice 11): separadora vacía
        assertEquals(listOf("", "", "", ""), sheetRows[11])
        // Fila 14 (índice 12): etiquetas Deudor, Acreedor, Monto_CLP, ""
        assertEquals(listOf("Deudor", "Acreedor", "Monto_CLP", ""), sheetRows[12])
        // Montos numéricos (Long), nunca String
        assertTrue(sheetRows[0][1] is Long)
        assertTrue(sheetRows[13][2] is Long)
    }

    @Test
    fun `ignora movimientos con TipoMovimiento INGRESO al calcular saldos y transferencias`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto")
        )
        val detalleIguales = RepartoCalculator.toJson(
            RepartoCalculator.calcularDetalleReparto(ModoReparto.IGUALES, miembros, "a@x.cl")
        )
        val movimientos = listOf(
            Movimiento(
                idUuid = "g1",
                fecha = "2026-12-01",
                mesAnio = "2026-12",
                pagadoPor = "a@x.cl",
                categoria = "Supermercado",
                descripcion = "Compras",
                moneda = Moneda.CLP,
                montoOriginal = 20000.0,
                tipoCambio = 1.0,
                montoClp = 20000L,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = detalleIguales,
                registradoPor = "a@x.cl",
                tipoMovimiento = TipoMovimiento.GASTO
            ),
            Movimiento(
                idUuid = "i1",
                fecha = "2026-12-02",
                mesAnio = "2026-12",
                pagadoPor = "b@x.cl",
                categoria = "Sueldo / Pensión",
                descripcion = "Sueldo diciembre",
                moneda = Moneda.CLP,
                montoOriginal = 1500000.0,
                tipoCambio = 1.0,
                montoClp = 1500000L,
                modoReparto = ModoReparto.INGRESO,
                detalleRepartoJson = """{"b@x.cl":100.0}""",
                registradoPor = "b@x.cl",
                tipoMovimiento = TipoMovimiento.INGRESO
            ),
            Movimiento(
                idUuid = "i2",
                fecha = "2026-12-03",
                mesAnio = "2026-12",
                pagadoPor = "a@x.cl",
                categoria = "Bono / Aguinaldo",
                descripcion = "Aguinaldo",
                moneda = Moneda.CLP,
                montoOriginal = 300000.0,
                tipoCambio = 1.0,
                montoClp = 300000L,
                // Incluso con otro modoReparto, debe ignorarse por ser INGRESO
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = detalleIguales,
                registradoPor = "a@x.cl",
                tipoMovimiento = TipoMovimiento.INGRESO
            )
        )

        val result = LiquidacionCalculator.calcular(miembros, movimientos)
        // Solo cuenta el gasto de 20.000 pagado por Ana (10.000 cada uno)
        assertEquals(20000L, result.saldos[0].pagadoClp)
        assertEquals(10000L, result.saldos[0].correspondeClp)
        assertEquals(10000L, result.saldos[0].saldoNetoClp)

        assertEquals(0L, result.saldos[1].pagadoClp)
        assertEquals(10000L, result.saldos[1].correspondeClp)
        assertEquals(-10000L, result.saldos[1].saldoNetoClp)

        assertEquals(1, result.transferencias.size)
        assertEquals("b@x.cl", result.transferencias[0].deudor)
        assertEquals("a@x.cl", result.transferencias[0].acreedor)
        assertEquals(10000L, result.transferencias[0].montoClp)
    }

    @Test
    fun `solo ingresos no generan deudas ni transferencias`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto")
        )
        val soloIngresos = listOf(
            Movimiento(
                idUuid = "i1",
                fecha = "2026-12-01",
                mesAnio = "2026-12",
                pagadoPor = "a@x.cl",
                categoria = "Sueldo / Pensión",
                descripcion = "Sueldo Ana",
                moneda = Moneda.CLP,
                montoOriginal = 1200000.0,
                tipoCambio = 1.0,
                montoClp = 1200000L,
                modoReparto = ModoReparto.INGRESO,
                detalleRepartoJson = """{"a@x.cl":100.0}""",
                registradoPor = "a@x.cl",
                tipoMovimiento = TipoMovimiento.INGRESO
            )
        )

        val result = LiquidacionCalculator.calcular(miembros, soloIngresos)
        assertEquals(0L, result.saldos[0].pagadoClp)
        assertEquals(0L, result.saldos[0].correspondeClp)
        assertEquals(0L, result.saldos[0].saldoNetoClp)
        assertEquals(0L, result.saldos[1].saldoNetoClp)
        assertTrue(result.transferencias.isEmpty())
    }

    @Test
    fun `soporta 11 integrantes con 10 transferencias y parsea formato actual y legado`() {
        val miembros = (1..11).map { i -> Integrante("p$i@hogar.cl", "Persona $i") }
        val detalle = RepartoCalculator.toJson(
            RepartoCalculator.calcularDetalleReparto(ModoReparto.IGUALES, miembros, "p1@hogar.cl")
        )
        val movimientos = listOf(
            Movimiento(
                idUuid = "g11",
                fecha = "2026-12-03",
                mesAnio = "2026-12",
                pagadoPor = "p1@hogar.cl",
                categoria = "Supermercado",
                descripcion = "Compra grande",
                moneda = Moneda.CLP,
                montoOriginal = 110_000.0,
                tipoCambio = 1.0,
                montoClp = 110_000L,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = detalle,
                registradoPor = "p1@hogar.cl"
            )
        )

        val result = LiquidacionCalculator.calcular(miembros, movimientos)
        assertEquals(11, result.saldos.size)
        assertEquals(10, result.transferencias.size)

        val sheetRows = LiquidacionCalculator.buildSheetRowsA2ToD30(result)
        assertEquals(29, sheetRows.size)
        assertEquals(listOf("Deudor", "Acreedor", "Monto_CLP", ""), sheetRows[12])

        val parsedNew = SheetsRepository.parseLiquidacionRows(sheetRows)
        assertEquals(11, parsedNew.saldos.size)
        assertEquals(10, parsedNew.transferencias.size)

        // Compatibilidad con planilla legada de 5 integrantes (encabezado en índice 6 / fila 8)
        val legacyRows: List<List<Any>> = listOf(
            listOf("a@x.cl", 20000L, 10000L, 10000L),
            listOf("b@x.cl", 0L, 10000L, -10000L),
            listOf("", "", "", ""),
            listOf("", "", "", ""),
            listOf("", "", "", ""),
            listOf("", "", "", ""),
            listOf("Deudor", "Acreedor", "Monto_CLP", ""),
            listOf("b@x.cl", "a@x.cl", 10000L, "")
        )
        val parsedLegacy = SheetsRepository.parseLiquidacionRows(legacyRows)
        assertEquals(2, parsedLegacy.saldos.size)
        assertEquals(1, parsedLegacy.transferencias.size)
        assertEquals("b@x.cl", parsedLegacy.transferencias[0].deudor)
        assertEquals(10000L, parsedLegacy.transferencias[0].montoClp)
    }

    @Test
    fun `deduplica integrantes con correo repetido sin duplicar saldos ni transferencias`() {
        val miembrosConDuplicado = listOf(
            Integrante("ana@x.cl", "Ana"),
            Integrante(" ANA@x.cl ", "Ana duplicada"),
            Integrante("beto@x.cl", "Beto")
        )
        val movimientos = listOf(
            Movimiento(
                idUuid = "g-dup",
                fecha = "2026-12-03",
                mesAnio = "2026-12",
                pagadoPor = "ana@x.cl",
                categoria = "Supermercado",
                descripcion = "Compras",
                moneda = Moneda.CLP,
                montoOriginal = 20_000.0,
                tipoCambio = 1.0,
                montoClp = 20_000L,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = """{"ana@x.cl":50.0,"beto@x.cl":50.0}""",
                registradoPor = "ana@x.cl"
            )
        )

        val result = LiquidacionCalculator.calcular(miembrosConDuplicado, movimientos)
        assertEquals(2, result.saldos.size)
        assertEquals(10_000L, result.saldos[0].saldoNetoClp)
        assertEquals(-10_000L, result.saldos[1].saldoNetoClp)
        assertEquals(1, result.transferencias.size)
        assertEquals(10_000L, result.transferencias[0].montoClp)
    }

    @Test
    fun `transferencias saldan deudas entre dos o mas integrantes`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto"),
            Integrante("c@x.cl", "Cata")
        )
        val movimientos = listOf(
            // Ana paga 15.000 (5.000 cada uno), Beto paga 15.000 (5.000 cada uno)
            // Antes de transferencias: Ana +5.000, Beto +5.000, Cata -10.000
            Movimiento(
                idUuid = "g1",
                fecha = "2026-12-01",
                mesAnio = "2026-12",
                pagadoPor = "a@x.cl",
                categoria = "Supermercado",
                descripcion = "Compras 1",
                moneda = Moneda.CLP,
                montoOriginal = 15_000.0,
                tipoCambio = 1.0,
                montoClp = 15_000L,
                modoReparto = ModoReparto.PORCENTAJE,
                detalleRepartoJson = """{"a@x.cl":33.33,"b@x.cl":33.33,"c@x.cl":33.34}""",
                registradoPor = "a@x.cl",
                tipoMovimiento = TipoMovimiento.GASTO
            ),
            Movimiento(
                idUuid = "g2",
                fecha = "2026-12-02",
                mesAnio = "2026-12",
                pagadoPor = "b@x.cl",
                categoria = "Cuentas",
                descripcion = "Luz",
                moneda = Moneda.CLP,
                montoOriginal = 15_000.0,
                tipoCambio = 1.0,
                montoClp = 15_000L,
                modoReparto = ModoReparto.PORCENTAJE,
                detalleRepartoJson = """{"a@x.cl":33.33,"b@x.cl":33.33,"c@x.cl":33.34}""",
                registradoPor = "b@x.cl",
                tipoMovimiento = TipoMovimiento.GASTO
            ),
            // Cata transfiere a 2 personas (Ana y Beto) para saldar
            Movimiento(
                idUuid = "t1",
                fecha = "2026-12-03",
                mesAnio = "2026-12",
                pagadoPor = "c@x.cl",
                categoria = "Transferencia",
                descripcion = "Transferencia a Ana",
                moneda = Moneda.CLP,
                montoOriginal = 5_000.0,
                tipoCambio = 1.0,
                montoClp = 5_000L,
                modoReparto = ModoReparto.TRANSFERENCIA,
                detalleRepartoJson = """{"a@x.cl":100.0}""",
                registradoPor = "c@x.cl",
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            ),
            Movimiento(
                idUuid = "t2",
                fecha = "2026-12-03",
                mesAnio = "2026-12",
                pagadoPor = "c@x.cl",
                categoria = "Transferencia",
                descripcion = "Transferencia a Beto",
                moneda = Moneda.CLP,
                montoOriginal = 5_000.0,
                tipoCambio = 1.0,
                montoClp = 5_000L,
                modoReparto = ModoReparto.TRANSFERENCIA,
                detalleRepartoJson = """{"b@x.cl":100.0}""",
                registradoPor = "c@x.cl",
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            )
        )

        val result = LiquidacionCalculator.calcular(miembros, movimientos)
        assertTrue(result.transferencias.isEmpty())
        assertTrue(result.saldos.all { kotlin.math.abs(it.saldoNetoClp) <= 2L })
    }

    @Test
    fun `gasto Individual sin Detalle_Reparto asigna 100 por ciento al pagador con saldo cero`() {
        val miembros = listOf(
            Integrante("nico@x.cl", "Nicolás"),
            Integrante("dani@x.cl", "Daniela")
        )
        val movimientos = listOf(
            Movimiento(
                idUuid = "ind-1",
                fecha = "2026-11-30",
                mesAnio = "2026-11",
                pagadoPor = "nico@x.cl",
                categoria = "Supermercado",
                descripcion = "Compra importada sin JSON",
                moneda = Moneda.CLP,
                montoOriginal = 50_000.0,
                tipoCambio = 1.0,
                montoClp = 50_000L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = "",
                registradoPor = "nico@x.cl",
                tipoMovimiento = TipoMovimiento.GASTO
            )
        )

        val result = LiquidacionCalculator.calcular(miembros, movimientos)
        assertEquals(50_000L, result.saldos[0].pagadoClp)
        assertEquals(50_000L, result.saldos[0].correspondeClp)
        assertEquals(0L, result.saldos[0].saldoNetoClp)
        assertEquals(0L, result.saldos[1].saldoNetoClp)
        assertTrue(result.transferencias.isEmpty())
        assertTrue(LiquidacionCalculator.findMissingEqualSplitMovimientos(movimientos).isEmpty())
    }

    @Test
    fun `gasto en partes iguales sin detalle requiere confirmacion sin saldo fantasma`() {
        val miembros = listOf(
            Integrante("nico@x.cl", "Nicolás"),
            Integrante("dani@x.cl", "Daniela")
        )
        val movimientos = listOf(
            Movimiento(
                idUuid = "eq-1",
                fecha = "2026-11-30",
                mesAnio = "2026-11",
                pagadoPor = "nico@x.cl",
                categoria = "Cuentas y Servicios",
                descripcion = "Luz sin detalle",
                moneda = Moneda.CLP,
                montoOriginal = 40_000.0,
                tipoCambio = 1.0,
                montoClp = 40_000L,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = "",
                registradoPor = "nico@x.cl",
                tipoMovimiento = TipoMovimiento.GASTO
            )
        )

        // Sin confirmación: se detecta como pendiente y no genera saldo fantasma
        assertEquals(1, LiquidacionCalculator.findMissingEqualSplitMovimientos(movimientos).size)
        val beforeConfirm = LiquidacionCalculator.calcular(
            integrantes = miembros,
            movimientos = movimientos,
            applyEqualSplitFallback = false
        )
        assertEquals(0L, beforeConfirm.saldos[0].pagadoClp)
        assertEquals(0L, beforeConfirm.saldos[0].correspondeClp)
        assertEquals(0L, beforeConfirm.saldos[0].saldoNetoClp)
        assertTrue(beforeConfirm.transferencias.isEmpty())

        // Con confirmación: se reparte 50/50 entre los integrantes actuales
        val afterConfirm = LiquidacionCalculator.calcular(
            integrantes = miembros,
            movimientos = movimientos,
            applyEqualSplitFallback = true
        )
        assertEquals(40_000L, afterConfirm.saldos[0].pagadoClp)
        assertEquals(20_000L, afterConfirm.saldos[0].correspondeClp)
        assertEquals(20_000L, afterConfirm.saldos[0].saldoNetoClp)
        assertEquals(-20_000L, afterConfirm.saldos[1].saldoNetoClp)
        assertEquals(1, afterConfirm.transferencias.size)
        assertEquals(20_000L, afterConfirm.transferencias[0].montoClp)
    }
}
