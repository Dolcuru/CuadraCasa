package cl.cuadracasa.app

import cl.cuadracasa.app.domain.logic.ReceiptEngine
import cl.cuadracasa.app.domain.logic.ReceiptTextParser
import cl.cuadracasa.app.domain.model.Moneda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}
