package cl.cuadracasa.app

import cl.cuadracasa.app.data.local.StatementFileReader
import cl.cuadracasa.app.domain.logic.MovimientosCsvExporter
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.logic.statements.StatementParserRegistry
import cl.cuadracasa.app.domain.logic.statements.StatementSourceKind
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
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

    @Test
    fun `parsea TC Banco de Chile sin nombre de banco en texto y excluye pago anterior`() {
        val sample = """
            1 de 3
            ESTADO DE CUENTA NACIONAL DE TARJETA DE CRÉDITO
            NOMBRE DEL TITULAR PEDRO A. MORALES DIAZ
            N° DE TARJETA DE CRÉDITO XXXX XXX2 0000 1234
            FECHA ESTADO DE CUENTA 20/11/2026
            2. PERÍODO ACTUAL
            1.TOTAL OPERACIONES
            29/10/26 301000000000 MONTO CANCELADO $ -500.000 $ -500.000 01/01 $ -500.000
            COLINA 22/10/26 231095717134 AHUM L343 CHICUREO C/INCOLINA $ 6.460 $ 6.460 01/01 $ 6.460
            V. DEL MAR 25/10/26 261052118076 PAYU *UBER EATS VINA DEL MAR $ 23.265 $ 23.265 01/01 $ 23.265
            11001SANTI 28/10/26 291021203421 DL *STARLINK 11001SANTIAGO $ 50.000 $ 50.000 01/01 $ 50.000
            SANTIAGO 02/10/26 031011112222 TIENDA HOGAR SANTIAGO $ 90.000 $ 90.000 02/03 $ 30.000
            SANTIAGO 04/11/26 051122223333 BCI SEGUROS GENERALES SANTIAGO $ 45.000 $ 45.000 01/01 $ 45.000
            3.CARGOS, COMISIONES, IMPUESTOS Y ABONOS
            05/11/26 051100000000 BANCHILE SEGUROS(REC) SANTIAGO $ 120.000 $ 120.000 01/01 $ 120.000
            06/11/26 061100000000 TRASPASO DEUDA INTERNACIONAL $ 5.343 $ 5.343 01/01 $ 5.343
            06/11/26 061100000000 IMPUESTO DECRETO LEY 3475 TASA 0,066 % $ 4 $ 4 01/01 $ 4
            20/11/26 201100000000 COMISION ADMINISTRACION MENSUAL $ 2.896 $ 2.896 01/01 $ 2.896
            20/11/26 201100000000 INTERESES ROTATIVOS $ 120 $ 120 01/01 $ 120
            4. INFORMACIÓN COMPRAS EN CUOTAS
            SANTIAGO 15/11/26 161144445555 COMERCIO DEMO SANTIAGO $ 60.000 $ 60.000 00/03 $ 20.000
            III. INFORMACIÓN DE PAGO
            MONTO TOTAL FACTURADO A PAGAR ( A+B+C+D+E+F+G ) $ 283.088
            CONOCE EL DETALLE DE ACUMULACIÓN, CANJE Y OTROS
            EN BANCO EN LÍNEA
            DÓLARES-PREMIO AL 18-NOV-2026
        """.trimIndent()

        val result = StatementParserRegistry.parse("Estado_Cuenta.pdf", sample)

        assertEquals("Banco de Chile", result.bankName)
        assertEquals(StatementSourceKind.TARJETA_CREDITO, result.sourceKind)
        assertEquals(10, result.movements.size)
        assertEquals(1, result.skipped.size)
        assertEquals(283_088L, result.movements.sumOf { it.montoClp })
        assertTrue(result.movements.all { it.sourceLabel == "Banco de Chile · TC" })
        assertEquals("2026-10-22", result.movements[0].fechaIso)
        assertEquals("Ocio/Salidas", result.movements[1].categoria)
        assertEquals("Cuentas y Servicios", result.movements[2].categoria)
        assertEquals("2026-11-20", result.movements[3].fechaIso)
        assertEquals(30_000L, result.movements[3].montoClp)
        assertTrue(result.movements[3].descripcion.contains("cuota 2/3"))
        assertEquals("Cuentas y Servicios", result.movements[4].categoria)
        assertEquals("Cuentas y Servicios", result.movements[5].categoria)
        assertEquals("Cuentas y Servicios", result.movements[7].categoria)
        assertEquals("Cuentas y Servicios", result.movements[8].categoria)
        assertEquals("Cuentas y Servicios", result.movements[9].categoria)
    }

    @Test
    fun `parsea Cartola Banco de Chile con saldos diarios, exclusiones y pie doble`() {
        val sample = """
            Estado de Cuenta
            00112233445520261130 CUENTA CORRIENTE
            LINEA DE CREDITO
            SR(A)(ES) APROBADO : 300.000
            Pedro Andres Morales Diaz UTILIZADO : 0
            pedro.morales@ejemplo.cl DISPONIBLE : 300.000
            VENCIMIENTO : INDEFINIDA
            EJECUTIVO DE CUENTA : Ana Perez Soto N° DE CUENTA : 1122334455 MONEDA : PESOS
            SUCURSAL : OFICINA QUILICURA SERVICIO AL CARTOLA N° : 11 N° DE PAGINA : 1 DE1
            TELEFONO : 220000000 DESDE : 30/10/2026 HASTA : 30/11/2026
            FECHA DETALLE DE TRANSACCION SUCURSAL N° DOCTO MONTO CHEQUES MONTO DEPOSITOS SALDO
            DIA/MES O CARGOS O ABONOS
            30/10 SALDO INICIAL 166.106
            02/11 INTERESES LINEA DE CREDITO OF. QUILICURA 5.301
            02/11 IMPUESTO LINEA DE CREDITO OF. QUILICURA 148 160.657
            03/11 TRASPASO DE:Pedro Andres Mora INTERNET 500.000 660.657
            06/11 PAGO AUTOMATICO TARJETA DE CREDITO CENTRAL 300.000
            06/11 TRANSFERENCIA DESDE LINEA DE CREDI OF. QUILICURA 200.000 560.657
            10/11 AMORTIZACION A LINEA DE CREDITO OF. QUILICURA 100.000
            10/11 PAGO LINEA DE CRED:011122334456 INTERNET 100.000 360.657
            15/11 GIRO CAJERO AUTOMATICO OF. QUILICURA 50.000
            15/11 CHEQUE PROPIO OF. QUILICURA 0045123 30.000
            15/11 TRASPASO DE:Maria Morales Diaz INTERNET 80.000 360.657
            27/11 PAGO TARJETA DE CREDITO INTERNET 200.000
            27/11 CARGO POR PAGO TC INTERNET 100.000
            27/11 TRASPASO A:Camila Rojas INTERNET 20.000
            27/11 TRASPASO DE:Pedro Andres Mora INTERNET 150.000
            27/11 TRASPASO DE:Camila Rojas INTERNET 100.000
            27/11 TRASPASO DE:Camila Rojas INTERNET 100.000
            27/11 MOVIMIENTO DESCONOCIDO XYZ INTERNET 15.000
            30/11 SALDO FINAL 405.657
            RETENCION A 1 DIA RETENCION A MAS DE 1 DIA SALDO DISPONIBLE A LA FECHA
            0 0 405.657
            DEPOSITOS CHEQUES OTROS ABONOS OTROS CARGOS GIROS CAJERO AUTOMATICO IMPUESTOS
            0 0 1.145.000 905.301 0 148
            EENN WWWWWW..BBAANNCCOOCCHHIILLEE..CCLL OO EENN WWWWWW..BBAANNCCOOEEDDWWAARRDDSS..CCLL
        """.trimIndent()

        val result = StatementParserRegistry.parse("Cartola-Emitida-Cuenta.pdf", sample)

        assertEquals("Banco de Chile", result.bankName)
        assertEquals(StatementSourceKind.CUENTA_CORRIENTE, result.sourceKind)
        // Conserva: intereses, impuesto, giro, cheque, traspaso familiar, traspaso a Camila,
        // 2x traspaso de Camila y movimiento desconocido (resuelto como INGRESO por saldo)
        assertEquals(9, result.movements.size)
        // Omite: 2x traspaso propio, pago automatico TC, transferencia desde LC,
        // amortizacion LC, pago LC, pago TC, cargo por pago TC
        assertEquals(8, result.skipped.size)
        assertTrue(result.movements.all { it.sourceLabel == "Banco de Chile · Cartola" })

        assertEquals("2026-11-02", result.movements[0].fechaIso)
        assertEquals("INTERESES LINEA DE CREDITO", result.movements[0].descripcion)
        assertEquals(TipoMovimiento.GASTO, result.movements[0].tipoMovimiento)
        assertEquals("Cuentas y Servicios", result.movements[0].categoria)
        assertEquals(5_301L, result.movements[0].montoClp)

        assertEquals("IMPUESTO LINEA DE CREDITO", result.movements[1].descripcion)
        assertEquals("Cuentas y Servicios", result.movements[1].categoria)
        assertEquals(148L, result.movements[1].montoClp)

        assertEquals("GIRO CAJERO AUTOMATICO", result.movements[2].descripcion)
        assertEquals(TipoMovimiento.GASTO, result.movements[2].tipoMovimiento)
        assertEquals(50_000L, result.movements[2].montoClp)

        assertEquals("CHEQUE PROPIO", result.movements[3].descripcion)
        assertEquals(TipoMovimiento.GASTO, result.movements[3].tipoMovimiento)
        assertEquals(30_000L, result.movements[3].montoClp)

        // Familiar con mismo apellido y distinto primer nombre NO se excluye
        assertEquals("TRASPASO DE:Maria Morales Diaz", result.movements[4].descripcion)
        assertEquals(TipoMovimiento.INGRESO, result.movements[4].tipoMovimiento)
        assertEquals(80_000L, result.movements[4].montoClp)

        assertEquals("TRASPASO A:Camila Rojas", result.movements[5].descripcion)
        assertEquals(TipoMovimiento.GASTO, result.movements[5].tipoMovimiento)
        assertEquals(20_000L, result.movements[5].montoClp)

        // Dos transferencias idénticas el mismo día reciben UUIDs distintos y deterministas
        assertEquals(TipoMovimiento.INGRESO, result.movements[6].tipoMovimiento)
        assertEquals(TipoMovimiento.INGRESO, result.movements[7].tipoMovimiento)
        assertEquals(100_000L, result.movements[6].montoClp)
        assertEquals(100_000L, result.movements[7].montoClp)
        assertTrue(result.movements[6].idUuid != result.movements[7].idUuid)

        // Saldo final 405.657 = 360.657 - 320.000 + 350.000 + 15.000 => resuelto como INGRESO
        assertEquals("MOVIMIENTO DESCONOCIDO XYZ", result.movements[8].descripcion)
        assertEquals(TipoMovimiento.INGRESO, result.movements[8].tipoMovimiento)
        assertEquals(15_000L, result.movements[8].montoClp)
    }

    @Test
    fun `cartola Banco de Chile resuelve cruce de anio diciembre a enero y no captura CSV`() {
        val sample = """
            Estado de Cuenta
            CUENTA CORRIENTE
            SR(A)(ES)
            Carla Soto Vega
            SUCURSAL : OFICINA PROVIDENCIA CARTOLA N° : 1 N° DE PAGINA : 1 DE 1
            DESDE : 30/12/2025 HASTA : 30/01/2026
            FECHA DETALLE DE TRANSACCION SUCURSAL N° DOCTO MONTO CHEQUES MONTO DEPOSITOS SALDO
            DIA/MES O CARGOS O ABONOS
            30/12 SALDO INICIAL 100.000
            31/12 GIRO CAJERO AUTOMATICO OF. PROVIDENCIA 20.000 80.000
            05/01 TRASPASO DE:EMPRESA DEMO SPA INTERNET 500.000 580.000
            30/01 SALDO FINAL 580.000
            EN WWW.BANCOCHILE.CL O EN WWW.BANCOEDWARDS.CL OPCION *CUENTAS*
        """.trimIndent()

        val result = StatementParserRegistry.parse("Cartola_BCH_Ene2026.pdf", sample)
        assertEquals("Banco de Chile", result.bankName)
        assertEquals(StatementSourceKind.CUENTA_CORRIENTE, result.sourceKind)
        assertEquals(2, result.movements.size)
        assertEquals("2025-12-31", result.movements[0].fechaIso)
        assertEquals("2026-01-05", result.movements[1].fechaIso)

        val csv = """
            Fecha;Descripción;Cargo;Abono
            05/01/2026;Compra Lider Banco de Chile;$25.000;
        """.trimIndent()
        val csvRes = StatementParserRegistry.parse("cartola_bancochile.csv", csv)
        assertEquals(StatementSourceKind.CSV_GENERICO, csvRes.sourceKind)
        assertEquals(1, csvRes.movements.size)
    }

    @Test
    fun `csv con preambulo punto y coma, encabezado Fecha Movimiento y signo mas funciona`() {
        val csv = """
            Cartola Cuenta Corriente
            Titular: Ana Demo
            Fecha Movimiento;Glosa;Cargo;Abono
            15/03/2026;LIDER EXPRESS;25.000;
            16/03/2026;DEVOLUCIÓN COMPRA;;+$15.000
        """.trimIndent()

        val result = StatementParserRegistry.parse("cartola_banco.csv", csv)
        assertEquals(StatementSourceKind.CSV_GENERICO, result.sourceKind)
        assertEquals(2, result.movements.size)
        assertEquals("LIDER EXPRESS", result.movements[0].descripcion)
        assertEquals(25_000L, result.movements[0].montoClp)
        assertEquals(TipoMovimiento.GASTO, result.movements[0].tipoMovimiento)
        assertEquals("DEVOLUCIÓN COMPRA", result.movements[1].descripcion)
        assertEquals(15_000L, result.movements[1].montoClp)
        assertEquals(TipoMovimiento.INGRESO, result.movements[1].tipoMovimiento)
    }

    @Test
    fun `cartola historica Itau resuelve cruce dic-ene y clasifica devolucion con tilde`() {
        val hist = """
            CARTOLA HISTÓRICA
            Banco Itaú
            Período: 20/12/2025 al 19/01/2026
            28/12 1001 COMPRA JUMBO $12.000 $0 $88.000
            05/01 1002 DEVOLUCIÓN COMERCIO $0 $5.000 $93.000
        """.trimIndent()

        val result = StatementParserRegistry.parse("Itau_Cartola.pdf", hist)
        assertEquals("Banco Itaú", result.bankName)
        assertEquals(2, result.movements.size)
        assertEquals("2025-12-28", result.movements[0].fechaIso)
        assertEquals("2026-01-05", result.movements[1].fechaIso)
        assertEquals(TipoMovimiento.INGRESO, result.movements[1].tipoMovimiento)
    }

    @Test
    fun `csv punto y coma con comas dentro de comillas detecta delimitador correcto`() {
        val csv = """
            Fecha;Descripción;Cargo;Abono
            15/03/2026;"LIDER, PROVI, STGO, CHILE, LOCAL 12";25.000;
            16/03/2026;"PANADERIA, CENTRO";4.500;
        """.trimIndent()

        val result = StatementParserRegistry.parse("cartola_comillas.csv", csv)
        assertEquals(StatementSourceKind.CSV_GENERICO, result.sourceKind)
        assertEquals(2, result.movements.size)
        assertEquals("LIDER, PROVI, STGO, CHILE, LOCAL 12", result.movements[0].descripcion)
        assertEquals(25_000L, result.movements[0].montoClp)
        assertEquals(4_500L, result.movements[1].montoClp)
    }

    @Test
    fun `csv exportado preserva gasto, ingreso, monto CLP y omite transferencias`() {
        val movimientos = listOf(
            Movimiento(
                idUuid = "g-1",
                fecha = "2026-12-10",
                mesAnio = "2026-12",
                pagadoPor = "ana@hogar.cl",
                categoria = "Supermercado",
                descripcion = "Jumbo semanal",
                moneda = Moneda.CLP,
                montoOriginal = 84_990.0,
                tipoCambio = 1.0,
                montoClp = 84_990L,
                modoReparto = ModoReparto.IGUALES,
                detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
                registradoPor = "ana@hogar.cl",
                tipoMovimiento = TipoMovimiento.GASTO
            ),
            Movimiento(
                idUuid = "g-usd",
                fecha = "2026-12-11",
                mesAnio = "2026-12",
                pagadoPor = "ana@hogar.cl",
                categoria = "Suscripciones",
                descripcion = "Cloud Storage",
                moneda = Moneda.USD,
                montoOriginal = 10.0,
                tipoCambio = 980.0,
                montoClp = 9_800L,
                modoReparto = ModoReparto.PERSONAL,
                detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
                registradoPor = "ana@hogar.cl",
                tipoMovimiento = TipoMovimiento.GASTO
            ),
            Movimiento(
                idUuid = "i-1",
                fecha = "2026-12-12",
                mesAnio = "2026-12",
                pagadoPor = "ana@hogar.cl",
                categoria = "Sueldo",
                descripcion = "Sueldo diciembre",
                moneda = Moneda.CLP,
                montoOriginal = 1_500_000.0,
                tipoCambio = 1.0,
                montoClp = 1_500_000L,
                modoReparto = ModoReparto.INGRESO,
                detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
                registradoPor = "ana@hogar.cl",
                tipoMovimiento = TipoMovimiento.INGRESO
            ),
            Movimiento(
                idUuid = "t-1",
                fecha = "2026-12-13",
                mesAnio = "2026-12",
                pagadoPor = "beto@hogar.cl",
                categoria = "Transferencia",
                descripcion = "Liquidación a Ana",
                moneda = Moneda.CLP,
                montoOriginal = 50_000.0,
                tipoCambio = 1.0,
                montoClp = 50_000L,
                modoReparto = ModoReparto.TRANSFERENCIA,
                detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
                registradoPor = "beto@hogar.cl",
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA
            )
        )

        val csv = MovimientosCsvExporter.formatCsv(
            pendingMovimientos = emptyList(),
            syncedMovimientos = movimientos,
            displayNameFor = { it },
            recipientDisplayNameFor = { null }
        )
        val parsed = StatementParserRegistry.parse("cuadracasa_export.csv", csv)

        assertEquals(StatementSourceKind.CSV_CUADRACASA, parsed.sourceKind)
        assertEquals(3, parsed.movements.size)
        assertEquals(1, parsed.skipped.size)
        assertEquals(TipoMovimiento.GASTO, parsed.movements[0].tipoMovimiento)
        assertEquals(84_990L, parsed.movements[0].montoClp)
        assertEquals("Supermercado", parsed.movements[0].categoria)
        assertEquals(TipoMovimiento.GASTO, parsed.movements[1].tipoMovimiento)
        assertEquals(9_800L, parsed.movements[1].montoClp)
        assertEquals(TipoMovimiento.INGRESO, parsed.movements[2].tipoMovimiento)
        assertEquals(1_500_000L, parsed.movements[2].montoClp)
    }

    @Test
    fun `csv nativo CuadraCasa de 14 columnas omite transferencias internas`() {
        val csv = """
            ID_UUID,Fecha,Mes_Anio,Pagado_Por,Categoria,Descripcion,Moneda,Monto_Original,Tipo_Cambio,Monto_CLP,Modo_Reparto,Detalle_Reparto_JSON,Registrado_Por,Tipo_Movimiento
            u-1,2026-12-10,2026-12,ana@hogar.cl,Supermercado,Lider,CLP,32000,1,32000,IGUALES,{},ana@hogar.cl,GASTO
            u-2,2026-12-11,2026-12,beto@hogar.cl,Transferencia,Abono Ana,CLP,16000,1,16000,TRANSFERENCIA,{},beto@hogar.cl,TRANSFERENCIA
        """.trimIndent()

        val parsed = StatementParserRegistry.parse("movimientos.csv", csv)
        assertEquals(StatementSourceKind.CSV_CUADRACASA, parsed.sourceKind)
        assertEquals(1, parsed.movements.size)
        assertEquals(1, parsed.skipped.size)
        assertEquals("u-1", parsed.movements[0].idUuid)
        assertEquals(TipoMovimiento.GASTO, parsed.movements[0].tipoMovimiento)
    }
}
