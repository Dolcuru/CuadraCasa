package cl.cuadracasa.app

import cl.cuadracasa.app.domain.logic.SettlementShareFormatter
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.SaldoIntegrante
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.common.ClpAmountOutputTransformation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickImprovementsTest {

    @Test
    fun clpOutputTransformationFormatsDigitsWithValidInsertionIndices() {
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
            val formatted = ClpAmountOutputTransformation.formatExpressionWithDots(raw)
            assertEquals("Formatted text for '$raw'", expected, formatted)
            val indices = mutableListOf<Int>()
            ClpAmountOutputTransformation.applyDotInsertions(raw) { indices.add(it) }
            assertEquals(expected.count { it == '.' }, indices.size)
            assertTrue(indices.zipWithNext().all { (a, b) -> a < b })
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
