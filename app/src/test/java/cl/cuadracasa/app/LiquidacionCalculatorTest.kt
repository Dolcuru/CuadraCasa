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
        assertEquals(20_000L, result.saldos[0].saldoNetoClp)
        assertEquals(-10_000L, result.saldos[1].saldoNetoClp)
        assertEquals(-10_000L, result.saldos[2].saldoNetoClp)

        assertEquals(2, result.transferencias.size)
        assertEquals("a@x.cl", result.transferencias[0].acreedor)
        assertEquals(10_000L, result.transferencias[0].montoClp)
        assertEquals(10_000L, result.transferencias[1].montoClp)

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
                modoReparto = ModoReparto.IGUALES,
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
                modoReparto = ModoReparto.IGUALES,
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
        assertTrue(result.saldos.all { it.saldoNetoClp == 0L })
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

    @Test
    fun `saldar multiples gastos impares deja saldos en cero exacto sin diferencia de 1 peso`() {
        val miembros = listOf(
            Integrante("nico@x.cl", "Nicolás"),
            Integrante("dani@x.cl", "Daniela")
        )
        val detalle5050 = """{"nico@x.cl":50.0,"dani@x.cl":50.0}"""
        // Número impar de gastos impares: antes ambos .5 redondeaban hacia arriba generando -$1.
        val gastos = (1..229).map { idx ->
            val payer = if (idx % 5 == 0) "dani@x.cl" else "nico@x.cl"
            val monto = 1_001L + (idx * 17L) * 2L // siempre impar
            Movimiento(
                idUuid = "odd-mov-$idx",
                fecha = "2026-12-01",
                mesAnio = "2026-12",
                pagadoPor = payer,
                categoria = "Supermercado",
                descripcion = "Gasto $idx",
                moneda = Moneda.CLP,
                montoOriginal = monto.toDouble(),
                tipoCambio = 1.0,
                montoClp = monto,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = detalle5050,
                registradoPor = payer
            )
        }

        val beforeSettle = LiquidacionCalculator.calcular(miembros, gastos)
        assertEquals(
            beforeSettle.saldos.sumOf { it.pagadoClp },
            beforeSettle.saldos.sumOf { it.correspondeClp }
        )
        assertEquals(0L, beforeSettle.saldos.sumOf { it.saldoNetoClp })
        assertTrue(beforeSettle.transferencias.isNotEmpty())

        val transferMovs = beforeSettle.transferencias.mapIndexed { i, tx ->
            Movimiento(
                idUuid = "settle-$i",
                fecha = "2026-12-27",
                mesAnio = "2026-12",
                pagadoPor = tx.deudor,
                categoria = "Transferencia",
                descripcion = "Liquidación",
                moneda = Moneda.CLP,
                montoOriginal = tx.montoClp.toDouble(),
                tipoCambio = 1.0,
                montoClp = tx.montoClp,
                modoReparto = ModoReparto.TRANSFERENCIA,
                detalleRepartoJson = RepartoCalculator.toJson(mapOf(tx.acreedor to 100.0)),
                registradoPor = tx.deudor,
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            )
        }

        val afterSettle = LiquidacionCalculator.calcular(miembros, gastos + transferMovs)
        assertTrue(afterSettle.transferencias.isEmpty())
        assertTrue(afterSettle.saldos.all { it.saldoNetoClp == 0L })
        assertEquals(
            afterSettle.saldos.sumOf { it.pagadoClp },
            afterSettle.saldos.sumOf { it.correspondeClp }
        )
    }

    @Test
    fun `resto de division en partes iguales se reparte aleatoriamente y es reproducible`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto"),
            Integrante("c@x.cl", "Cata")
        )
        val detalle = RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.IGUALES,
            integrantes = miembros,
            pagadoPorEmail = "a@x.cl"
        )
        val extraRecipients = mutableSetOf<String>()

        for (idx in 1..60) {
            val mov = Movimiento(
                idUuid = "rand-split-$idx",
                fecha = "2026-12-01",
                mesAnio = "2026-12",
                pagadoPor = "a@x.cl",
                categoria = "Supermercado",
                descripcion = "Compra $idx",
                moneda = Moneda.CLP,
                montoOriginal = 10_000.0,
                tipoCambio = 1.0,
                montoClp = 10_000L,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = RepartoCalculator.toJson(detalle),
                registradoPor = "a@x.cl"
            )
            val shares1 = RepartoCalculator.distribuirMovimientoClp(mov, detalle)
            val shares2 = RepartoCalculator.distribuirMovimientoClp(mov, detalle)
            assertEquals(shares1, shares2)
            assertEquals(10_000L, shares1.values.sum())
            assertEquals(listOf(3_334L, 3_333L, 3_333L), shares1.values.sortedDescending())
            extraRecipients.add(shares1.entries.first { it.value == 3_334L }.key)
        }

        assertEquals(setOf("a@x.cl", "b@x.cl", "c@x.cl"), extraRecipients)
    }

    @Test
    fun `reparto por porcentaje cuadra al peso exacto y deuda de 1 peso sugiere transferencia`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto"),
            Integrante("c@x.cl", "Cata")
        )
        val gastoPorcentaje = Movimiento(
            idUuid = "pct-1",
            fecha = "2026-12-01",
            mesAnio = "2026-12",
            pagadoPor = "a@x.cl",
            categoria = "Cuentas",
            descripcion = "Servicio",
            moneda = Moneda.CLP,
            montoOriginal = 15_000.0,
            tipoCambio = 1.0,
            montoClp = 15_000L,
            modoReparto = ModoReparto.PORCENTAJE,
            detalleRepartoJson = """{"a@x.cl":33.33,"b@x.cl":33.33,"c@x.cl":33.34}""",
            registradoPor = "a@x.cl"
        )
        val calc = LiquidacionCalculator.calcular(miembros, listOf(gastoPorcentaje))
        assertEquals(15_000L, calc.saldos.sumOf { it.correspondeClp })
        assertEquals(0L, calc.saldos.sumOf { it.saldoNetoClp })

        // Un desfase real de $1 debe generar una transferencia sugerida de $1.
        val pair = listOf(Integrante("a@x.cl", "Ana"), Integrante("b@x.cl", "Beto"))
        val gasto1000 = Movimiento(
            idUuid = "g-1000",
            fecha = "2026-12-01",
            mesAnio = "2026-12",
            pagadoPor = "a@x.cl",
            categoria = "Café",
            descripcion = "Café",
            moneda = Moneda.CLP,
            montoOriginal = 1_000.0,
            tipoCambio = 1.0,
            montoClp = 1_000L,
            modoReparto = ModoReparto.IGUALES,
            detalleRepartoJson = """{"a@x.cl":50.0,"b@x.cl":50.0}""",
            registradoPor = "a@x.cl"
        )
        val pago499 = Movimiento(
            idUuid = "t-499",
            fecha = "2026-12-02",
            mesAnio = "2026-12",
            pagadoPor = "b@x.cl",
            categoria = "Transferencia",
            descripcion = "Abono",
            moneda = Moneda.CLP,
            montoOriginal = 499.0,
            tipoCambio = 1.0,
            montoClp = 499L,
            modoReparto = ModoReparto.TRANSFERENCIA,
            detalleRepartoJson = """{"a@x.cl":100.0}""",
            registradoPor = "b@x.cl",
            tipoMovimiento = TipoMovimiento.TRANSFERENCIA
        )
        val onePesoResult = LiquidacionCalculator.calcular(pair, listOf(gasto1000, pago499))
        assertEquals(1, onePesoResult.transferencias.size)
        assertEquals(1L, onePesoResult.transferencias.single().montoClp)
    }

    @Test
    fun `distribuirMovimientoClp maneja duplicados, ceros, parciales, negativos y uuid vacio`() {
        val base = Movimiento(
            idUuid = "",
            fecha = "2026-12-01",
            mesAnio = "2026-12",
            pagadoPor = "ana@x.cl",
            categoria = "Supermercado",
            descripcion = "Compra",
            moneda = Moneda.CLP,
            montoOriginal = 101.0,
            tipoCambio = 1.0,
            montoClp = 101L,
            modoReparto = ModoReparto.PORCENTAJE,
            detalleRepartoJson = "",
            registradoPor = "ana@x.cl"
        )

        // Correos duplicados con distinta capitalización + peso cero + suma != 100%
        val dupInput = mapOf(
            "Ana@X.cl" to 25.0,
            "ana@x.cl" to 25.0,
            "beto@x.cl" to 0.0,
            "cata@x.cl" to 50.0
        )
        val dupShares = RepartoCalculator.distribuirMovimientoClp(
            mov = base,
            effectiveDetalle = dupInput
        )
        assertEquals(101L, dupShares.values.sum())
        assertEquals(0L, dupShares["beto@x.cl"] ?: 0L)
        assertEquals(dupShares, RepartoCalculator.distribuirMovimientoClp(base, dupInput))

        // Porcentaje parcial (<100%) escala el total al porcentaje efectivo
        val partialShares = RepartoCalculator.distribuirMovimientoClp(
            mov = base.copy(idUuid = "partial-1", montoClp = 1_000L),
            effectiveDetalle = mapOf("ana@x.cl" to 25.0, "beto@x.cl" to 25.0)
        )
        assertEquals(500L, partialShares.values.sum())
        assertEquals(250L, partialShares["ana@x.cl"])
        assertEquals(250L, partialShares["beto@x.cl"])

        // Monto negativo mantiene suma exacta
        val negativeShares = RepartoCalculator.distribuirMovimientoClp(
            mov = base.copy(idUuid = "neg-1", montoClp = -101L),
            effectiveDetalle = mapOf("ana@x.cl" to 50.0, "beto@x.cl" to 50.0)
        )
        assertEquals(-101L, negativeShares.values.sum())
        assertTrue(negativeShares.values.all { it <= 0L })
    }
}
