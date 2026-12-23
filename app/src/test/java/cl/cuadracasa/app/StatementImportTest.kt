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
            NOMBRE DEL TITULAR CARLOS M. PEREZ
            FECHA ESTADO DE CUENTA 24/01/2025
            2. PERÍODO ACTUAL
            09/01/25 0901 00000010 MONTO CANCELADO $-850.000 $-850.000 01/01 $-850.000
            SANTIAGO 26/12/24 3012 11000001 SEGUR. FALABELLA RR. SANTIAGO $41.888 $41.888 01/01 $41.888
            VINA DEL MA 31/12/24 0201 11000002 UNIMARC JARDIN DEL MAR VINA DEL MAR $21.920 $21.920 01/01 $21.920
            SANTIAGO 28/02/24 1301 11000003 MERCADO PAGO 4 TCOM TASA INT. 0,00% $387.480 $387.480 11/12 $32.290
            08/01/25 0801 11000004 COPEC ZERVO LAS CONDES $-9.757 $-9.757 01/01 $-9.757
            4.INFORMACION COMPRAS EN CUOTAS EN PERIODO $132.197
            VINA DEL MAR 13/01/25 1401 11000005 SALCOBRAND LIBERTAD TASA INT 0,00% $132.197 $132.197 00/03 $44.066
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
            Nombre : Carlos Andres Perez Diaz
            Período : 01-Mar-2025 - 31-Mar-2025
            © 2014 Banco Itaú
            07/03 100000001 Transferencia A Marta Rojas $120.000 $0 $1.880.000
            10/03 000000000 Pago Hipotecario $450.000 $0 $1.430.000
            12/03 000000000 Pago Automat. Tarjeta Credito $500.000 $0 $930.000
            21/03 000000000 Remuneraciones 611020139 $0 $1.500.000 $2.430.000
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
            CARLOS ANDRES PEREZ DIAZ
            Saldo Anterior Cuenta Corriente
            2.000.000 0 2.000.000 Indefinida 2.000.000
            06/05/2026 100000002 1980 099 TRANSFERENCIA A COMUNIDAD EDIF 150.000 1.850.000
            12/05/2026 0005 806 PAGO AUTOMAT. TARJETA CREDITO 1.350.000 500.000
            12/05/2026 100000003 1980 169 TRANSF. A CARLOS ANDRES PE 500.000
            15/05/2026 1980 795 Devolucion Impst 608050000 100.000 100.000
            ESTADO DE LINEA DE CREDITO
            12/05/2026 0005 610 CARGO LC POR FALTA DE FONDOS 250.000 -250.000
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
            "uuid-123,2026-11-02,2026-11,ana@hogar.cl,Supermercado,Hip Lider,CLP,21560,1.0," +
            "21560,IGUALES,{},ana@hogar.cl,GASTO"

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

    @Test
    fun `parsea TC BCI formato 2025 y 2025-2026 con lugares alfanumericos y UUID equivalente`() {
        val sampleOld = """
            1 de 4
            ESTADO DE CUENTA NACIONAL DE TARJETA DE CRÉDITO
            NOMBRE DEL TITULAR MARIA P. LOPEZ
            Nº DE TARJETA DE CRÉDITO XXXX XXXX XXXX 9999
            FECHA ESTADO DE CUENTA 19/12/2025
            2. PERÍODO ACTUAL
            21/11/25 2111 00032610 MONTO CANCELADO $-500.000 $-500.000 01/01 $-500.000
            SANTIAGO 25/11/25 2711 11158230 JUMBO PROVIDENCIA SANTIAGO $45.990 $45.990 01/01 $45.990
            SANTIAGO 02/09/25 0912 10764776 TIENDA DEMO TASA INT. 0,00% $90.000 $90.000 03/03 $30.000
            04/12/25 0412 00000000 TRASPASO DEUDA INTERNACIONAL $18.500 $18.500 01/01 $18.500
            10/12/25 1012 00000510 Abono Canje OpenSky $-25.000 $-25.000 01/01 $-25.000
            19/12/25 1912 00000000 COBRO ADM MENSUAL $2.380 $2.380 01/01 $2.380
            4.INFORMACION COMPRAS EN CUOTAS EN PERIO DO $60.000
            SANTIAGO 07/12/25 0912 76175773 FARMACIA DEMO TASA INT 0,00% $60.000 $60.000 00/03 $20.000
            III. INFORMACIÓN DE PAGO
            EN CASO DE PERDIDA O ROBO DE SU TARJETA DE CREDITO, LLAME GRATIS AL
            800 201 090 PARA SOLICITAR EL BLOQUEO
            ESTADO DE CUENTA INTERNACIONAL DE TARJETA DE CRÉDITO
            0801 74609055008500003219016 08/01/25 NETFLIX.COM 866-5797172 US 9.990,00 10,50
        """.trimIndent()

        val sampleNew = """
            1 de 3
            ESTADO DE CUENTA NACIONAL DE TARJETA DE CREDITO
            NOMBRE DEL TITULAR MARIA P. LOPEZ
            N° DE TARJETA DE CRÉDITO XXXXXXXXXXXX9999
            FECHA ESTADO DE CUENTA 19/12/2025
            2. PERIODO ACTUAL
            21/11/25 211100032610 MONTO CANCELADO $ -500.000 $ -500.000 01/01 $ -500.000
            SANTIAGO 25/11/25 271111158230 JUMBO PROVIDENCIA SANTIAGO $ 45.990 $ 45.990 01/01 $ 45.990
            11001SANTIA 04/12/25 051221313419 TGR 11001SANTIAGO $ 1.560 $ 1.560 01/01 $ 1.560
            g.co/helppay# 10/12/25 111251114250 GOOGLE *GOOGLE*ONE g.co/helppay# $ 2.690 $ 2.690 01/01 $ 2.690
            866-579-7172 11/12/25 121229003621 NETFLIX.COM 866-579-7172 $ 9.990 $ 9.990 01/01 $ 9.990
            4.INFORMACION COMPRAS EN CUOTAS EN PERIO DO $ 30.000
            SANTIAGO 12/12/25 131276175773 COMERCIO DEMO TASA INT 0,00% $ 30.000 $ 30.000 00/03 $ 10.000
            III. INFORMACIÓN DE PAGO
            800 201 090 PARA SOLICITAR EL BLOQUEO
        """.trimIndent()

        val oldRes = StatementParserRegistry.parse("dic 25.pdf", sampleOld)
        val newRes = StatementParserRegistry.parse("dic 26.pdf", sampleNew)

        assertEquals("Banco BCI", oldRes.bankName)
        assertEquals(StatementSourceKind.TARJETA_CREDITO, oldRes.sourceKind)
        assertEquals(5, oldRes.movements.size)
        assertEquals(1, oldRes.skipped.size)
        assertEquals("BCI · TC", oldRes.movements[0].sourceLabel)
        assertEquals("Supermercado", oldRes.movements[0].categoria)
        assertEquals("2025-12-19", oldRes.movements[1].fechaIso)
        assertEquals(30_000L, oldRes.movements[1].montoClp)
        assertTrue(oldRes.movements[1].descripcion.contains("cuota 3/3"))
        assertEquals(18_500L, oldRes.movements[2].montoClp)
        assertEquals(TipoMovimiento.INGRESO, oldRes.movements[3].tipoMovimiento)
        assertEquals("Reembolso / Devolución", oldRes.movements[3].categoria)
        assertEquals("Cuentas y Servicios", oldRes.movements[4].categoria)

        assertEquals("Banco BCI", newRes.bankName)
        assertEquals(4, newRes.movements.size)
        assertEquals(oldRes.movements[0].idUuid, newRes.movements[0].idUuid)
        assertEquals("Cuentas y Servicios", newRes.movements[1].categoria)
        assertEquals(1_560L, newRes.movements[1].montoClp)
        assertEquals(2_690L, newRes.movements[2].montoClp)
        assertEquals("Suscripciones", newRes.movements[3].categoria)
        assertEquals(9_990L, newRes.movements[3].montoClp)
    }

    @Test
    fun `TC Itau con cargo de BCI Seguros sigue detectandose como Banco Itau`() {
        val sampleItau = """
            Estado de cuenta nacional
            Fecha de estado de cuenta: 26/06/2025
            © 2014 Banco Itaú. Todos los derechos reservados
            2. Período actual
            LASCONDES 02/06/2025 2025060210643801 BCI Seguros General LASCONDES $ 85.000 $ 85.000 01/1 $ 85.000
        """.trimIndent()

        val result = StatementParserRegistry.parse("tc_itau.pdf", sampleItau)

        assertEquals("Banco Itaú", result.bankName)
        assertEquals(StatementSourceKind.TARJETA_CREDITO, result.sourceKind)
        assertEquals(1, result.movements.size)
        assertEquals("Itaú · TC", result.movements[0].sourceLabel)
    }

    @Test
    fun `parsea Cartola Cuenta Corriente BCI con filas envueltas, exclusiones y saldo exacto`() {
        val sample = """
            6/12/26, 22:25 BCI- CARTOLA DE CUENTA CORRIENTE
            CARTOLA DE CUENTA CORRIENTE  CARTOLA N° 1
            Sr(a) MARIA PAZ LOPEZ SOTO N° CUENTA 12345678 MONEDA PESOS
            OFICINA: PROVIDENCIA
            PERIODO 31-12-2024 al 31-01-2025
            E S T A D O   D E   C U E N TA   L I N E A   D E   S O B R E G I R O
            CHEQUES Y
            N° DE OTROS DEPOSITOS
            FECHA SUCURSAL DESCRIPCION DOCUMENTO CARGOS Y ABONOS SALDO DIARIO
            02/01/2025 PROVIDENC IMPUESTO LINEA DE SOBREGIRO 707 150 99.850
            03/01/2025 UGCA AUT JUMBO PROVIDENCIA 300994 300994 19.850 80.000
            05/01/2025 PROVIDENC TRASPASO DESDE LINEA
            SOBREGIRO A CTA CTE 517 50.000 130.000
            10/01/2025 OF CENTRA TRANSFER A MARIA LOPEZ SOTO 1110001 20.000 110.000
            10/01/2025 OF CENTRA TRANSFER A P.LOPEZ SOTO 1110002 10.000 100.000
            15/01/2025 OF CENTRA ABONO CASHBACK BCIPLUS 1379 5.000 105.000
            20/01/2025 OF VIRT U PAGO RECIBIDO REM 099999999-K
            BCO ESTAD 8424502 1.500.000 1.605.000
            21/01/2025 OF CENTRA AMORTIZACION LINEA DE
            SOBREGIRO 11 50.000 1.555.000
            21/01/2025 PROVIDENC PAGO AUTO SOBREGIRO 22001122 500 5.000 1.550.000
            22/01/2025 OF CENTRA PAGO DEUDA TARJETA CREDITO
            US$ 448165 15.000 1.535.000
            22/01/2025 OF CENTRA PAGO DEUDA TARJETA DE CREDITO 125 600.000 935.000
            Resumen del Periodo
            Periodo Saldo Anterior Total Cargos y Total Abonos y Saldo Contable Final del
            Cheques Depositos Periodo
            31-12-2024 al 31-
            01-2025 100.000 - 720.000   +  1.555.000  = 935.000
            https://personas.bci.cl/web/embedded 1/2
            Retenciones Saldo Disponible
            0 935.000
            CONSIDERAMOS APROBADO ESTE ESTADO DE CUENTA... CASILLA 136-D.
        """.trimIndent()

        val result = StatementParserRegistry.parse("Bci Personas ene 25.pdf", sample)

        assertEquals("Banco BCI", result.bankName)
        assertEquals(StatementSourceKind.CUENTA_CORRIENTE, result.sourceKind)
        assertEquals(6, result.movements.size)
        assertEquals(5, result.skipped.size)

        // Impuesto línea de sobregiro se conserva como gasto real (sin prefijo de sucursal)
        assertEquals("IMPUESTO LINEA DE SOBREGIRO", result.movements[0].descripcion)
        assertEquals(TipoMovimiento.GASTO, result.movements[0].tipoMovimiento)
        assertEquals(150L, result.movements[0].montoClp)
        assertEquals("Cuentas y Servicios", result.movements[0].categoria)
        assertEquals("BCI · Cartola", result.movements[0].sourceLabel)

        // Compra Redcompra sin prefijo UGCA AUT ni número de documento duplicado al final
        assertEquals("JUMBO PROVIDENCIA", result.movements[1].descripcion)
        assertEquals("Supermercado", result.movements[1].categoria)
        assertEquals(19_850L, result.movements[1].montoClp)

        // Transferencia a familiar con mismo apellido NO se excluye como traspaso propio
        assertEquals("TRANSFER A P.LOPEZ SOTO", result.movements[2].descripcion)
        assertEquals(TipoMovimiento.GASTO, result.movements[2].tipoMovimiento)
        assertEquals(10_000L, result.movements[2].montoClp)

        // Cashback BCIPlus y remuneración envuelta en dos líneas
        assertEquals(TipoMovimiento.INGRESO, result.movements[3].tipoMovimiento)
        assertEquals("Reembolso / Devolución", result.movements[3].categoria)
        assertEquals(5_000L, result.movements[3].montoClp)

        assertEquals(TipoMovimiento.INGRESO, result.movements[4].tipoMovimiento)
        assertEquals("Sueldo / Pensión", result.movements[4].categoria)
        assertEquals(1_500_000L, result.movements[4].montoClp)
        assertTrue(result.movements[4].descripcion.contains("BCO ESTAD"))

        // Pago TC internacional US$ se mantiene porque la TC nacional solo importa CLP
        assertEquals("PAGO DEUDA TARJETA CREDITO US$", result.movements[5].descripcion)
        assertEquals(TipoMovimiento.GASTO, result.movements[5].tipoMovimiento)
        assertEquals(15_000L, result.movements[5].montoClp)
    }

    @Test
    fun `CSV de BCI e Itau con texto de tarjeta no son capturados por parsers PDF`() {
        val bciCsv = """
            Fecha;Descripción;Cargo;Abono
            05/11/2026;Compra Jumbo;$25.000;
            07/11/2026;Pago Tarjeta de Credito;$300.000;
        """.trimIndent()
        val bciRes = StatementParserRegistry.parse("cartola_bci.csv", bciCsv)
        assertEquals(StatementSourceKind.CSV_GENERICO, bciRes.sourceKind)
        assertEquals(1, bciRes.movements.size)
        assertEquals(1, bciRes.skipped.size)

        val itauCsv = """
            Fecha;Descripción;Cargo;Abono
            05/11/2026;Cartola Histórica Banco Itaú Compra Lider;$18.500;
        """.trimIndent()
        val itauRes = StatementParserRegistry.parse("cartola_itau.csv", itauCsv)
        assertEquals(StatementSourceKind.CSV_GENERICO, itauRes.sourceKind)
        assertEquals(1, itauRes.movements.size)
    }

    @Test
    fun `cartola Itau con fila Pago Tarjeta de Credito se rutea a Cuenta Corriente`() {
        val sample = """
            Cartola Histórica Cuenta corriente
            Nombre : Carlos Andres Perez Diaz
            Período : 01-Jun-2026 - 30-Jun-2026
            © 2014 Banco Itaú
            08/06 100000010 Compra Supermercado $45.000 $0 $955.000
            12/06 000000000 Pago Tarjeta de Crédito $250.000 $0 $705.000
        """.trimIndent()

        val result = StatementParserRegistry.parse("Cartola_Itau_2026-06.pdf", sample)
        assertEquals(StatementSourceKind.CUENTA_CORRIENTE, result.sourceKind)
        assertEquals(1, result.movements.size)
        assertEquals(1, result.skipped.size)
        assertEquals(45_000L, result.movements[0].montoClp)
    }

    @Test
    fun `cartola BCI tolera acentos en descripcion y resumen del periodo`() {
        val sample = """
            BCI- CARTOLA DE CUENTA CORRIENTE
            OFICINA: PROVIDENCIA
            Sr(a) MARIA PAZ LOPEZ SOTO N° CUENTA 12345678
            Fecha Sucursal Descripción Documento Cargo / Abono Saldo
            05/02/2025 UGCA AUT JUMBO PROVIDENCIA 00012345 20.000 80.000
            Resumen del Período
            01-02-2025 al 28-02-2025 100.000 - 20.000 + 0 = 80.000
            CASILLA 136-D
        """.trimIndent()

        val result = StatementParserRegistry.parse("Bci_Personas_feb_25.pdf", sample)
        assertEquals(StatementSourceKind.CUENTA_CORRIENTE, result.sourceKind)
        assertEquals(1, result.movements.size)
        assertEquals("JUMBO PROVIDENCIA", result.movements[0].descripcion)
        assertEquals(20_000L, result.movements[0].montoClp)
    }
}
