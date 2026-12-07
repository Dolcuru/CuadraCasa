package cl.cuadracasa.app

import androidx.compose.ui.text.AnnotatedString
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.MovimientosCsvExporter
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.ClpAmountVisualTransformation
import cl.cuadracasa.app.ui.data.DatosSortOrder
import cl.cuadracasa.app.ui.data.DatosUiState
import cl.cuadracasa.app.ui.expense.NuevoGastoViewModel
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundThreeImprovementsTest {

    @Test
    fun amountExpressionEvaluatorSanitizesAndSumsInlineClpExpressions() {
        assertEquals("12500+8900", AmountExpressionEvaluator.sanitizeClpExpression("+12a500++8900"))
        assertEquals("12500+", AmountExpressionEvaluator.appendPlus("12500"))
        assertEquals("12500+", AmountExpressionEvaluator.appendPlus("12500+"))
        assertEquals("", AmountExpressionEvaluator.appendPlus(""))

        assertEquals(24_600L, AmountExpressionEvaluator.evaluateClpExpression("12500+8900+3200"))
        assertEquals(12_500L, AmountExpressionEvaluator.evaluateClpExpression("12500+"))
        assertNull(AmountExpressionEvaluator.evaluateClpExpression(""))
        assertTrue(AmountExpressionEvaluator.hasAddition("12500+8900"))
        assertFalse(AmountExpressionEvaluator.hasAddition("12500"))
    }

    @Test
    fun clpVisualTransformationFormatsInlineAdditionAndMapsOffsets() {
        val cases = mapOf(
            "12500+8900" to "12.500+8.900",
            "12500+" to "12.500+",
            "1250000+500+32000" to "1.250.000+500+32.000"
        )
        cases.forEach { (raw, expected) ->
            val transformed = ClpAmountVisualTransformation.filter(AnnotatedString(raw))
            assertEquals("Formatted text for '$raw'", expected, transformed.text.text)

            for (offset in 0..raw.length) {
                val mapped = transformed.offsetMapping.originalToTransformed(offset)
                assertTrue(
                    "originalToTransformed($offset) out of bounds for '$raw'",
                    mapped in 0..expected.length
                )
            }
            for (offset in 0..expected.length) {
                val mappedBack = transformed.offsetMapping.transformedToOriginal(offset)
                assertTrue(
                    "transformedToOriginal($offset) out of bounds for '$raw'",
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
    fun movimientosCsvExporterFormatsBomEscapesCommasAndNeutralizesFormulas() {
        assertEquals("cuadracasa_2026-12.csv", MovimientosCsvExporter.buildFileName("2026-12"))
        assertEquals("cuadracasa_movimientos.csv", MovimientosCsvExporter.buildFileName(null))

        val pending = listOf(
            sampleMovimiento(
                id = "1",
                fecha = "2026-12-05",
                pagadoPor = "nicolas@casa.cl",
                categoria = "Supermercado",
                descripcion = "Pan, queso \"mantecoso\"",
                montoClp = 15_000L
            )
        )
        val synced = listOf(
            sampleMovimiento(
                id = "2",
                fecha = "2026-12-04",
                pagadoPor = "camila@casa.cl",
                categoria = "Otros",
                descripcion = "=SUM(A1:A5)",
                montoClp = 5_000L
            )
        )

        val csv = MovimientosCsvExporter.formatCsv(
            pendingMovimientos = pending,
            syncedMovimientos = synced,
            displayNameFor = { if (it.startsWith("nicolas")) "Nicolás" else "Camila" },
            recipientDisplayNameFor = { null }
        )

        assertTrue(csv.startsWith("\uFEFFFecha,Mes,Tipo,"))
        assertTrue(csv.contains("\"Pan, queso \"\"mantecoso\"\"\""))
        assertTrue(csv.contains("'=SUM(A1:A5)"))
        assertTrue(csv.contains("Pendiente"))
        assertTrue(csv.contains("Sincronizado"))
    }

    @Test
    fun datosUiStateFiltersByPayerAndSortsByAmountOrDate() {
        val m1 =
            sampleMovimiento("1", "2026-12-01", "nicolas@casa.cl", "Transporte", "Copec", 30_000L)
        val m2 =
            sampleMovimiento("2", "2026-12-05", "camila@casa.cl", "Supermercado", "Jumbo", 80_000L)
        val m3 =
            sampleMovimiento("3", "2026-12-03", "nicolas@casa.cl", "Salud", "Farmacia", 12_000L)

        val state = DatosUiState(
            syncedMovimientos = listOf(m1, m2, m3),
            integrantes = listOf(
                Integrante("nicolas@casa.cl", "Nicolás"),
                Integrante("camila@casa.cl", "Camila")
            )
        )

        val byPayer = state.copy(selectedPayerEmail = "nicolas@casa.cl")
        assertEquals(listOf("3", "1"), byPayer.filteredSynced.map { it.idUuid })

        val byHighest = state.copy(sortOrder = DatosSortOrder.MAYOR_MONTO)
        assertEquals(listOf("2", "1", "3"), byHighest.filteredSynced.map { it.idUuid })

        val byLowest = state.copy(sortOrder = DatosSortOrder.MENOR_MONTO)
        assertEquals(listOf("3", "1", "2"), byLowest.filteredSynced.map { it.idUuid })
    }

    @Test
    fun resumenCalculatorReturnsAllCategoriesWhileKeepingTopThree() {
        val movs = listOf(
            sampleMovimiento("1", "2026-12-01", "a@casa.cl", "Supermercado", "Jumbo", 90_000L),
            sampleMovimiento("2", "2026-12-02", "a@casa.cl", "Arriendo", "Depto", 500_000L),
            sampleMovimiento("3", "2026-12-03", "a@casa.cl", "Transporte", "Copec", 45_000L),
            sampleMovimiento("4", "2026-12-04", "a@casa.cl", "Salud", "Farmacia", 20_000L),
            sampleMovimiento("5", "2026-12-05", "a@casa.cl", "Ocio", "Cine", 10_000L)
        )

        val resumen = ResumenCalculator.calcular(
            movimientos = movs,
            presupuestoMesActual = emptyList(),
            integrantes = listOf(Integrante("a@casa.cl", "Ana")),
            today = LocalDate.of(2026, 12, 6)
        )

        assertEquals(3, resumen.topCategoriasGasto.size)
        assertEquals(5, resumen.todasCategoriasGasto.size)
        assertEquals(
            listOf("Arriendo", "Supermercado", "Transporte", "Salud", "Ocio"),
            resumen.todasCategoriasGasto.map { it.categoria }
        )
    }

    @Test
    fun appShortcutActionParsesKnownTargets() {
        assertEquals(AppShortcutAction.REGISTRAR, AppShortcutAction.fromExtra("registrar"))
        assertEquals(AppShortcutAction.PEGAR_COMPRA, AppShortcutAction.fromExtra("pegar_compra"))
        assertEquals(AppShortcutAction.SALDOS, AppShortcutAction.fromExtra("SALDOS"))
        assertNull(AppShortcutAction.fromExtra("desconocido"))
        assertNull(AppShortcutAction.fromExtra(null))
    }

    @Test
    fun resolveUsdTipoCambioInputClearsDefaultClpOneWhenOfflineAndFormatsFetchedRate() {
        assertEquals("", NuevoGastoViewModel.resolveUsdTipoCambioInput(null, "1.0"))
        assertEquals("", NuevoGastoViewModel.resolveUsdTipoCambioInput(null, "1"))
        assertEquals("945.5", NuevoGastoViewModel.resolveUsdTipoCambioInput(null, "945.5"))
        assertEquals("962.40", NuevoGastoViewModel.resolveUsdTipoCambioInput(962.4, "1.0"))
    }

    @Test
    fun parseSheetMesAnioUsesAsciiDigitsRegardlessOfDefaultLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            // 46023 = 2026-01-01 en serial de Google Sheets (base 1899-12-30)
            assertEquals("2026-01", SheetsRepository.parseSheetMesAnio(46023.0))
        } finally {
            Locale.setDefault(previous)
        }
    }

    private fun sampleMovimiento(
        id: String,
        fecha: String,
        pagadoPor: String,
        categoria: String,
        descripcion: String,
        montoClp: Long
    ): Movimiento = Movimiento(
        idUuid = id,
        fecha = fecha,
        mesAnio = fecha.take(7),
        pagadoPor = pagadoPor,
        categoria = categoria,
        descripcion = descripcion,
        moneda = Moneda.CLP,
        montoOriginal = montoClp.toDouble(),
        tipoCambio = 1.0,
        montoClp = montoClp,
        modoReparto = ModoReparto.IGUALES,
        detalleRepartoJson = """{"$pagadoPor":100.0}""",
        registradoPor = pagadoPor,
        tipoMovimiento = TipoMovimiento.GASTO
    )
}
