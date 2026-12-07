package cl.cuadracasa.app

import cl.cuadracasa.app.data.local.StatementFileReader
import cl.cuadracasa.app.domain.logic.MovimientosCsvExporter
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.logic.statements.StatementParserRegistry
import cl.cuadracasa.app.domain.logic.statements.StatementSourceKind
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.expense.NuevoGastoUiState
import cl.cuadracasa.app.ui.imports.ImportarCartolaUiState
import cl.cuadracasa.app.ui.imports.ImportarCartolaViewModel
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatementImportTest {

    @Test
    fun `parsea TC Itau 2025 antiguo con PAT, cuotas y excluye 00 y pago`() {
        val sample = """
            ESTADO DE CUENTA NACIONAL DE TARJETA DE CRÉDITO
            NOMBRE DEL TITULAR NICOLAS A. GONZALEZ
            FECHA ESTADO DE CUENTA 24/01/2025
            2. PERÍODO ACTUAL
            09/01/25 0901 00000010 MONTO CANCELADO $-1.879.720 $-1.879.720 01/01 $-1.879.720
            SANTIAGO 26/12/24 3012 11268851 SEGUR. FALABELLA RR. SANTIAGO $41.888 $41.888 01/01 $41.888
            VINA DEL MA 31/12/24 0201 10160649 UNIMARC JARDIN DEL MAR VINA DEL MAR $21.920 $21.920 01/01 $21.920
            SANTIAGO 28/02/24 1301 10551709 MERCADO PAGO 4 TCOM TASA INT. 0,00% $387.480 $387.480 11/12 $32.290
            08/01/25 0801 00038631 COPEC ZERVO LAS CONDES $-9.757 $-9.757 01/01 $-9.757
            4.INFORMACION COMPRAS EN CUOTAS EN PERIODO $132.197
            VINA DEL MAR 13/01/25 1401 10092132 SALCOBRAND LIBERTAD TASA INT 0,00% $132.197 $132.197 00/03 $44.066
            ESTADO DE CUENTA INTERNACIONAL DE TARJETA DE CRÉDITO
            0301 12703995003000724851988 01/01/25 ALIEXPRESS.COM 125 LONDON GB 10.167,00 10,36
        """.trimIndent()

        val result = StatementParserRegistry.parse("tc 2025 01.pdf", sample)

        assertEquals(StatementSourceKind.TARJETA_CREDITO, result.sourceKind)
        assertEquals(4, result.movements.size)
        assertEquals(1, result.skipped.size)

        val seg = result.movements[0]
        assertEquals("2024-12-26", seg.fechaIso)
        assertEquals(41_888L, seg.montoClp)
        assertEquals("Cuentas y Servicios", seg.categoria)

        val unimarc = result.movements[1]
        assertEquals("Supermercado", unimarc.categoria)

        val cuota = result.movements[2]
        assertEquals("2025-01-24", cuota.fechaIso)
        assertEquals(32_290L, cuota.montoClp)
        assertTrue(cuota.descripcion.contains("cuota 11/12"))

        val refund = result.movements[3]
        assertEquals(TipoMovimiento.INGRESO, refund.tipoMovimiento)
        assertEquals(9_757L, refund.montoClp)
        assertEquals("Reembolso / Devolución", refund.categoria)
    }

    @Test
    fun `parsea TC Itau 2025-2026 tolerando colision de pie de pagina`() {
        val sample = """
            Estado de cuenta nacional 06/12/2026 14:31:10
            Fecha de estado de cuenta: 26/06/2025
            © 2014 Banco Itaú. Todos los derechos reservados
            2. Período actual
            17/04/2025 2025041710627190 Mp Mercado Libre Tasa Int. 0,00% $ 156.990 $ 156.990 03/3 $ 52.330
            11/06/2025 2025061100000010 Monto Cancelado $ -149.568 $ -149.568 01/1 $ -149.568
            Vina Del Ma 02/06/2025 2025060210643801 Shell F077 Vina Del Mar $ 19.745 $ 19.745 01/1 $ 19.745
            23/06/2025 2025062300025328 Copec Zervo Las Condes $ -25.688 $ -25.688 01/1 Págin${'$'}a - 225.688
            24/06/2025 2025062401927810 Cashback Com Jun25 $ -11.777 $ -11.777 01/1 $ -11.777
        """.trimIndent()

        val result = StatementParserRegistry.parse("tc 2025 06.pdf", sample)

        assertEquals(4, result.movements.size)
        assertEquals(52_330L, result.movements[0].montoClp)
        assertEquals("Transporte/Bencina", result.movements[1].categoria)
        assertEquals(25_688L, result.movements[2].montoClp)
        assertEquals(TipoMovimiento.INGRESO, result.movements[2].tipoMovimiento)
        assertEquals(11_777L, result.movements[3].montoClp)
    }

    @Test
    fun `parsea Cartola Itau en 3 formatos excluyendo pago TC, LC y propios`() {
        val histSample = """
            Cartola Histórica Cuenta corriente
            Nombre : Nicolas Alejandro Gonzalez Grau
            Período : 01-Mar-2025 - 31-Mar-2025
            © 2014 Banco Itaú
            07/03 445427374 Transferencia A Cecilia Ballad $210.084 $0 $4.966.791
            10/03 000000000 Pago Hipotecario $651.230 $0 $3.878.391
            12/03 000000000 Pago Automat. Tarjeta Credito $2.222.489 $0 $1.445.818
            21/03 000000000 Remuneraciones 611020139 $0 $3.183.928 $5.131.461
        """.trimIndent()

        val hist = StatementParserRegistry.parse("Cartola_Itau_2025-03.pdf", histSample)
        assertEquals(StatementSourceKind.CUENTA_CORRIENTE, hist.sourceKind)
        assertEquals(3, hist.movements.size)
        assertEquals(1, hist.skipped.size)
        assertEquals("Arriendo/Dividendo", hist.movements[1].categoria)
        assertEquals("Sueldo / Pensión", hist.movements[2].categoria)
        assertEquals(TipoMovimiento.INGRESO, hist.movements[2].tipoMovimiento)

        val newSample = """
            ESTADO DE CUENTA PERSONAL
            NICOLAS ALEJANDRO GONZALEZ GRAU
            Saldo Anterior Cuenta Corriente
            2.000.000 0 2.000.000 Indefinida 2.978.045
            06/05/2026 561676708 1980 099 TRANSFERENCIA A COMUNIDAD EDIF 165.435 2.812.610
            12/05/2026 0005 806 PAGO AUTOMAT. TARJETA CREDITO 2.312.472 500.138
            12/05/2026 563579917 1980 169 TRANSF. A NICOLAS ALEJANDRO GO 500.138
            15/05/2026 1980 795 Devolucion Impst 608050000 146.866 146.866
            ESTADO DE LINEA DE CREDITO
            12/05/2026 0005 610 CARGO LC POR FALTA DE FONDOS 585.483 -585.483
        """.trimIndent()

        val newRes = StatementParserRegistry.parse("Cartola_Itau_2026-05.pdf", newSample)
        assertEquals(2, newRes.movements.size)
        assertEquals(2, newRes.skipped.size)
        assertEquals("Cuentas y Servicios", newRes.movements[0].categoria)
        assertEquals(TipoMovimiento.GASTO, newRes.movements[0].tipoMovimiento)
        assertEquals(TipoMovimiento.INGRESO, newRes.movements[1].tipoMovimiento)
        assertEquals("Reembolso / Devolución", newRes.movements[1].categoria)
    }

    @Test
    fun `parsea CSV de CuadraCasa y CSV generico de otro banco con UUID determinista`() {
        val ccCsv = "\uFEFF" +
            "ID_UUID,Fecha,Mes_Anio,Pagado_Por,Categoria,Descripcion,Moneda,Monto_Original," +
            "Tipo_Cambio,Monto_CLP,Modo_Reparto,Detalle_Reparto,Registrado_Por,Tipo_Movimiento\n" +
            "uuid-123,2026-11-02,2026-11,dolcuru@gmail.com,Supermercado,Hip Lider,CLP,21560,1.0," +
            "21560,IGUALES,{},dolcuru@gmail.com,GASTO"

        val ccRes = StatementParserRegistry.parse("Movimientos_Itau_2025_2026.csv", ccCsv)
        assertEquals(StatementSourceKind.CSV_CUADRACASA, ccRes.sourceKind)
        assertEquals(1, ccRes.movements.size)
        assertEquals("uuid-123", ccRes.movements[0].idUuid)
        assertEquals(21_560L, ccRes.movements[0].montoClp)

        val genericCsv = """
            Fecha;Descripción;Cargo;Abono
            05/11/2026;Compra Jumbo Viña;$34.500;
            06/11/2026;Sueldo Mensual;;$1.800.000
            07/11/2026;Pago Tarjeta Credito;$500.000;
        """.trimIndent()

        val gen1 = StatementParserRegistry.parse("cartola_bci.csv", genericCsv)
        val gen2 = StatementParserRegistry.parse("cartola_bci.csv", genericCsv)
        assertEquals(StatementSourceKind.CSV_GENERICO, gen1.sourceKind)
        assertEquals(2, gen1.movements.size)
        assertEquals(1, gen1.skipped.size)
        assertEquals("Supermercado", gen1.movements[0].categoria)
        assertEquals("Sueldo / Pensión", gen1.movements[1].categoria)
        assertEquals(gen1.movements[0].idUuid, gen2.movements[0].idUuid)
    }

    @Test
    fun `devuelve advertencia clara para PDF de banco no soportado`() {
        val result = StatementParserRegistry.parse(
            "cartola_otro_banco.pdf",
            "Banco Desconocido Estado Mensual 01/01/2026"
        )
        assertTrue(result.movements.isEmpty())
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test
    fun `reparto por defecto es Individual y genera detalleRepartoJson valido al importar`() {
        assertEquals(ModoReparto.PERSONAL, NuevoGastoUiState().modoReparto)
        assertEquals(ModoReparto.PERSONAL, ImportarCartolaUiState().selectedModoReparto)
        assertEquals(ModoReparto.PERSONAL, ModoReparto.selectableModes.first())

        val members = listOf(
            Integrante("nico@casa.cl", "Nico"),
            Integrante("cony@casa.cl", "Cony")
        )

        val (modoInd, jsonInd) = ImportarCartolaViewModel.resolveImportReparto(
            tipoMovimiento = TipoMovimiento.GASTO,
            selectedModoReparto = ModoReparto.PERSONAL,
            integrantes = members,
            pagadoPorEmail = "nico@casa.cl"
        )
        assertEquals(ModoReparto.PERSONAL, modoInd)
        assertEquals(mapOf("nico@casa.cl" to 100.0), RepartoCalculator.fromJson(jsonInd))

        val (modoEq, jsonEq) = ImportarCartolaViewModel.resolveImportReparto(
            tipoMovimiento = TipoMovimiento.GASTO,
            selectedModoReparto = ModoReparto.IGUALES,
            integrantes = members,
            pagadoPorEmail = "nico@casa.cl"
        )
        assertEquals(ModoReparto.IGUALES, modoEq)
        assertEquals(
            mapOf("nico@casa.cl" to 50.0, "cony@casa.cl" to 50.0),
            RepartoCalculator.fromJson(jsonEq)
        )

        val (modoIng, jsonIng) = ImportarCartolaViewModel.resolveImportReparto(
            tipoMovimiento = TipoMovimiento.INGRESO,
            selectedModoReparto = ModoReparto.PERSONAL,
            integrantes = members,
            pagadoPorEmail = "nico@casa.cl"
        )
        assertEquals(ModoReparto.INGRESO, modoIng)
        assertEquals("{}", jsonIng)

        // Sin pagador o sin integrantes no lanza excepción
        val (_, jsonBlankPayer) = ImportarCartolaViewModel.resolveImportReparto(
            tipoMovimiento = TipoMovimiento.GASTO,
            selectedModoReparto = ModoReparto.PERSONAL,
            integrantes = members,
            pagadoPorEmail = ""
        )
        assertEquals("{}", jsonBlankPayer)
    }

    @Test
    fun `preserva compras identicas del mismo dia y rechaza fechas invalidas`() {
        val csv = """
            Fecha;Descripción;Cargo;Abono
            '2026-03-10;Metro Valparaiso;850;
            '2026-03-10;Metro Valparaiso;850;
            31/02/2026;Fecha imposible;5000;
        """.trimIndent()

        val firstPass = StatementParserRegistry.parse("cartola.csv", csv)
        val secondPass = StatementParserRegistry.parse("cartola.csv", csv)

        assertEquals(2, firstPass.movements.size)
        assertNotEquals(firstPass.movements[0].idUuid, firstPass.movements[1].idUuid)
        assertEquals(firstPass.movements[0].idUuid, secondPass.movements[0].idUuid)
        assertEquals(firstPass.movements[1].idUuid, secondPass.movements[1].idUuid)
    }

    @Test
    fun `decodifica CSV en Windows-1252 y genera nombre de archivo anual en CsvExporter`() {
        val win1252Bytes = "Mantención;Pensión;Crédito".toByteArray(Charset.forName("windows-1252"))
        assertEquals(
            "Mantención;Pensión;Crédito",
            StatementFileReader.decodeUtf8OrWindows1252(win1252Bytes)
        )
        assertEquals("cuadracasa_2025.csv", MovimientosCsvExporter.buildFileName("2025"))
        assertEquals("cuadracasa_2025-07.csv", MovimientosCsvExporter.buildFileName("2025-07"))
        assertEquals("cuadracasa_movimientos.csv", MovimientosCsvExporter.buildFileName(null))
    }
}
