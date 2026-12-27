package cl.cuadracasa.app

import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.logic.ReceiptEngine
import cl.cuadracasa.app.domain.logic.ReceiptTextParser
import cl.cuadracasa.app.domain.model.Moneda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptTextParserTest {

    @Test
    fun parseOcrText_chileanSiiSupermarketBoleta_extractsTotalMerchantDateAndCategory() {
        val ocr = """
            BOLETA ELECTRONICA N 18492034
            R.U.T.: 76.123.456-7
            S.I.I. - SANTIAGO ORIENTE
            SUPERMERCADOS LIDER S.A.
            GIRO: SUPERMERCADOS
            DIRECCION: AV APOQUINDO 4500
            FECHA: 18/05/2026  HORA: 19:42
            PAN MARRAQUETA         $1.890
            LECHE ENTERA 1L        $1.290
            PALTA HASS             $4.590
            NETO                   $6.529
            IVA 19%                $1.241
            TOTAL                  $7.770
            EFECTIVO               $10.000
            VUELTO                 $2.230
        """.trimIndent()

        val result = ReceiptTextParser.parseOcrText(ocr)

        assertNotNull(result)
        assertEquals(7770.0, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.CLP, result.moneda)
        assertEquals("Supermercados Lider", result.descripcion)
        assertEquals("2026-05-18", result.fechaIso)
        assertEquals("Supermercado", result.suggestedCategory)
        assertEquals(ReceiptEngine.LOCAL_OCR, result.engine)
    }

    @Test
    fun parseOcrText_splitTotalAcrossNextLine_detectsAmount() {
        val ocr = """
            COPEC S.A.
            R.U.T. 99.520.000-7
            ESTACION VITACURA
            03-04-2026 08:15
            95 OCTANOS 28.5 L
            TOTAL A PAGAR
            $38.450
            GRACIAS POR SU PREFERENCIA
        """.trimIndent()

        val result = ReceiptTextParser.parseOcrText(ocr)

        assertNotNull(result)
        assertEquals(38450.0, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.CLP, result.moneda)
        assertEquals("Copec", result.descripcion)
        assertEquals("2026-04-03", result.fechaIso)
        assertEquals("Transporte/Bencina", result.suggestedCategory)
    }

    @Test
    fun parseOcrText_restaurantWithSubtotalAndPropina_prefersTotalAPagar() {
        val ocr = """
            CAFE DEL PARQUE SPA
            RUT: 77.890.123-K
            15 de abril de 2026
            2x CAPUCCINO          $7.000
            1x SANDWICH PALTA     $6.500
            SUBTOTAL              $13.500
            PROPINA SUGERIDA 10%  $1.350
            TOTAL A PAGAR         $14.850
        """.trimIndent()

        val result = ReceiptTextParser.parseOcrText(ocr)

        assertNotNull(result)
        assertEquals(14850.0, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.CLP, result.moneda)
        assertEquals("Cafe Del Parque", result.descripcion)
        assertEquals("2026-04-15", result.fechaIso)
    }

    @Test
    fun parseOcrText_transbankVoucher_skipsPosHeaders() {
        val ocr = """
            TRANSBANK
            COMPROBANTE DE PAGO
            VENTA DEBITO
            FARMACIAS AHUMADA S.A.
            FECHA: 22/06/26 14:22
            TARJETA ****4821
            MONTO: $12.990
            CODIGO AUTORIZACION 883211
            COPIA CLIENTE
        """.trimIndent()

        val result = ReceiptTextParser.parseOcrText(ocr)

        assertNotNull(result)
        assertEquals(12990.0, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.CLP, result.moneda)
        assertEquals("Farmacias Ahumada", result.descripcion)
        assertEquals("2026-06-22", result.fechaIso)
        assertEquals("Salud/Farmacia", result.suggestedCategory)
    }

    @Test
    fun parseOcrText_usdReceipt_detectsUsdCurrencyAndDecimals() {
        val ocr = """
            AMAZON PRIME STORE
            2026-05-01
            SUBTOTAL US$ 18.00
            TOTAL US$ 19.99
        """.trimIndent()

        val result = ReceiptTextParser.parseOcrText(ocr)

        assertNotNull(result)
        assertEquals(19.99, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.USD, result.moneda)
        assertEquals("Amazon Prime Store", result.descripcion)
        assertEquals("2026-05-01", result.fechaIso)
    }

    @Test
    fun parseGeminiJson_markdownFencedJson_extractsAllFields() {
        val response = """
            ```json
            {
              "comercio": "Jumbo Costanera",
              "monto": 45890,
              "moneda": "CLP",
              "fecha": "2026-05-12",
              "categoria": "Supermercado"
            }
            ```
        """.trimIndent()

        val result = ReceiptTextParser.parseGeminiJson(response)

        assertNotNull(result)
        assertEquals(45890.0, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.CLP, result.moneda)
        assertEquals("Jumbo Costanera", result.descripcion)
        assertEquals("2026-05-12", result.fechaIso)
        assertEquals("Supermercado", result.suggestedCategory)
        assertEquals(ReceiptEngine.GEMINI_NANO, result.engine)
    }

    @Test
    fun parseGeminiJson_nullFechaAndStringMontoUsd_handlesGracefully() {
        val response = """
            {"comercio": "Apple Store", "monto": "12.99", "moneda": "USD", "fecha": null}
        """.trimIndent()

        val result = ReceiptTextParser.parseGeminiJson(response)

        assertNotNull(result)
        assertEquals(12.99, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.USD, result.moneda)
        assertEquals("Apple Store", result.descripcion)
        assertNull(result.fechaIso)
        assertEquals(ReceiptEngine.GEMINI_NANO, result.engine)
    }

    @Test
    fun parseOcrText_unreadableOrEmpty_returnsNull() {
        assertNull(ReceiptTextParser.parseOcrText(""))
        assertNull(
            ReceiptTextParser.parseOcrText(
                """
                BOLETA ELECTRONICA
                R.U.T.: 76.123.456-7
                FOLIO 99887766
                GRACIAS POR SU VISITA
                """.trimIndent()
            )
        )
    }

    @Test
    fun parseOcrText_electronicPdfWithLoyaltyDateAndDiscounts_picksPurchaseDateAndTotal() {
        val ocr = """
            JUMBO.CL
            NUMERO OP: 9988776655
            RUT 76000000-K
            BOLETA ELECTRONICA Nº1234567890
            SII VALPARAISO
            - - - - - - - - - - - - - - - - - - - -
            EMPRESA RETAIL S.A.
            AV EJEMPLO 1234
            123456 PAN INTEGRAL 2.500
            654321 QUESO LAMINADO 12.990
            SUB TOTAL $ 15.490
            DESCUENTOS $ 2.000
            TOTAL $ 13.490
            NETO $ 11.336
            TOTAL IVA 19,00% $ 2.154
            T. CREDITO $ 13.490
            VUELTO $ 0
            Timbre Electronico SII Res. 36 de 2005
            SALDO DE PUNTOS al 14-12-2026: 12000
            FECHA HORA LOCAL CA TRX ID
            16/12/26 10:16 1408 300 7796 750
        """.trimIndent()

        val result = ReceiptTextParser.parseOcrText(ocr)

        assertNotNull(result)
        assertEquals(13490.0, result!!.montoOriginal, 0.001)
        assertEquals(Moneda.CLP, result.moneda)
        assertEquals("Jumbo.cl", result.descripcion)
        assertEquals("2026-12-16", result.fechaIso)
        assertEquals("Supermercado", result.suggestedCategory)
    }

    @Test
    fun parseOcrText_skipsNumeroOpAndSiiRegionHeadersWhenPickingMerchant() {
        val ocr = """
            NUMERO OP: 123456789
            BOLETA ELECTRONICA Nº998877
            SII VALPARAISO
            SANTA ISABEL S.A.
            FECHA: 10/11/2026
            TOTAL $ 8.990
        """.trimIndent()

        val result = ReceiptTextParser.parseOcrText(ocr)

        assertNotNull(result)
        assertEquals("Santa Isabel", result!!.descripcion)
        assertEquals(8990.0, result.montoOriginal, 0.001)
        assertEquals("2026-11-10", result.fechaIso)
    }

    @Test
    fun computePdfRenderSize_preservesSharpWidthOnNarrowThermalReceiptAndCapsLargePages() {
        val (thermalW, thermalH) = ReceiptImageAnalyzer.computePdfRenderSize(296, 1155)
        assertEquals(888, thermalW)
        assertEquals(3465, thermalH)

        val (a4W, a4H) = ReceiptImageAnalyzer.computePdfRenderSize(595, 842)
        assertEquals(1488, a4W)
        assertEquals(2105, a4H)

        val (hugeW, hugeH) = ReceiptImageAnalyzer.computePdfRenderSize(4000, 4000)
        assertTrue(hugeW <= 4096 && hugeH <= 4096)
        assertTrue(hugeW.toLong() * hugeH.toLong() <= 8_000_000L)
    }

    @Test
    fun parseGeminiJson_handlesDecimalClpAndThousandsUsdWithoutScalingErrors() {
        val clpFloat = ReceiptTextParser.parseGeminiJson(
            """{"comercio":"Lider","monto":15990.0,"moneda":"CLP","fecha":"2026-12-10"}"""
        )
        assertNotNull(clpFloat)
        assertEquals(15990.0, clpFloat!!.montoOriginal, 0.001)

        val clpCents = ReceiptTextParser.parseGeminiJson(
            """{"comercio":"Jumbo","monto":"$15.990,50","moneda":"CLP"}"""
        )
        assertNotNull(clpCents)
        assertEquals(15991.0, clpCents!!.montoOriginal, 0.001)

        val clpMultiDotCents = ReceiptTextParser.parseGeminiJson(
            """{"comercio":"Jumbo","monto":"$15.990.00","moneda":"CLP"}"""
        )
        assertNotNull(clpMultiDotCents)
        assertEquals(15990.0, clpMultiDotCents!!.montoOriginal, 0.001)

        val clpMultiCommaCents = ReceiptTextParser.parseGeminiJson(
            """{"comercio":"Jumbo","monto":"$15,990,50","moneda":"CLP"}"""
        )
        assertNotNull(clpMultiCommaCents)
        assertEquals(15991.0, clpMultiCommaCents!!.montoOriginal, 0.001)

        val usdThousands = ReceiptTextParser.parseGeminiJson(
            """{"comercio":"Apple","monto":"US$ 1.250","moneda":"USD"}"""
        )
        assertNotNull(usdThousands)
        assertEquals(1250.0, usdThousands!!.montoOriginal, 0.001)

        val usdOneDecimalComma = ReceiptTextParser.parseGeminiJson(
            """{"comercio":"Coffee","monto":"12,5","moneda":"USD"}"""
        )
        assertNotNull(usdOneDecimalComma)
        assertEquals(12.5, usdOneDecimalComma!!.montoOriginal, 0.001)
    }
}
