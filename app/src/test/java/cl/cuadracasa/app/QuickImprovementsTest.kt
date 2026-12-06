package cl.cuadracasa.app

import androidx.compose.ui.text.AnnotatedString
import cl.cuadracasa.app.domain.logic.SettlementShareFormatter
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.SaldoIntegrante
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.common.ClpAmountVisualTransformation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickImprovementsTest {

    @Test
    fun clpVisualTransformationFormatsDigitsAndKeepsCursorOffsetsValid() {
        val cases = mapOf(
            "" to "",
            "5" to "5",
            "500" to "500",
            "5000" to "5.000",
            "53000" to "53.000",
            "1250000" to "1.250.000",
            "987654321" to "987.654.321"
        )

        cases.forEach { (raw, expected) ->
            val transformed = ClpAmountVisualTransformation.filter(AnnotatedString(raw))
            assertEquals("Formatted text for '$raw'", expected, transformed.text.text)

            for (offset in 0..raw.length) {
                val mapped = transformed.offsetMapping.originalToTransformed(offset)
                assertTrue(
                    "originalToTransformed($offset) out of bounds for '$raw' -> '$expected'",
                    mapped in 0..expected.length
                )
            }
            for (offset in 0..expected.length) {
                val mappedBack = transformed.offsetMapping.transformedToOriginal(offset)
                assertTrue(
                    "transformedToOriginal($offset) out of bounds for '$raw' -> '$expected'",
                    mappedBack in 0..raw.length
                )
            }
            assertEquals(
                expected.length,
                transformed.offsetMapping.originalToTransformed(raw.length)
            )
            assertEquals(
                raw.length,
                transformed.offsetMapping.transformedToOriginal(expected.length)
            )
        }
    }

    @Test
    fun settlementShareFormatterFormatsTransfersAndBalances() {
        val data = LiquidacionData(
            saldos = listOf(
                SaldoIntegrante(
                    "camila@casa.cl",
                    pagadoClp = 80000L,
                    correspondeClp = 55500L,
                    saldoNetoClp = 24500L
                ),
                SaldoIntegrante(
                    "nicolas@casa.cl",
                    pagadoClp = 31000L,
                    correspondeClp = 55500L,
                    saldoNetoClp = -24500L
                )
            ),
            transferencias = listOf(
                TransferenciaSugerida("nicolas@casa.cl", "camila@casa.cl", 24500L)
            )
        )
        val names = mapOf(
            "camila@casa.cl" to "Camila",
            "nicolas@casa.cl" to "Nicolás"
        )

        val formatted = SettlementShareFormatter.format(
            liquidacion = data,
            monthLabel = "Diciembre 2026",
            displayNameFor = { names[it] ?: it }
        )

        assertTrue(formatted.contains("CuadraCasa · Liquidación (Diciembre 2026)"))
        assertTrue(formatted.contains("Nicolás → Camila: \$24.500"))
        assertTrue(formatted.contains("Camila: +\$24.500 (pagó \$80.000)"))
        assertTrue(formatted.contains("Nicolás: -\$24.500 (pagó \$31.000)"))
    }

    @Test
    fun settlementShareFormatterHandlesSettledHousehold() {
        val data = LiquidacionData(saldos = emptyList(), transferencias = emptyList())
        val formatted = SettlementShareFormatter.format(
            liquidacion = data,
            monthLabel = "Diciembre 2026",
            displayNameFor = { it }
        )

        assertTrue(formatted.contains("Todo está cuadrado. No hay transferencias pendientes."))
    }
}
