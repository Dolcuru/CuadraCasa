package cl.cuadracasa.app

import cl.cuadracasa.app.domain.model.SupportedBank
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.imports.CsvBankExportGuides
import cl.cuadracasa.app.ui.onboarding.DemoHouseholdData
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingDemoAndGuidesTest {

    @Test
    fun `demo snapshot genera 12 meses coherentes con saldos en suma cero`() {
        val snapshot = DemoHouseholdData.create(today = LocalDate.of(2026, 12, 21))

        assertEquals("Casa Demo", snapshot.householdName)
        assertEquals("2026-12", snapshot.referenceMonth)
        assertEquals(2, snapshot.integrantes.size)
        assertTrue(snapshot.integrantes.all { it.email.endsWith("@cuadracasa.local") })

        val resumen = snapshot.resumenForMonth(snapshot.referenceMonth)
        assertEquals(12, resumen.historial12Meses.size)
        assertTrue(resumen.ingresosMesClp > 0L)
        assertTrue(resumen.gastosMesClp > 0L)
        assertTrue(resumen.totalPresupuestadoClp > 0L)
        assertTrue(resumen.topCategoriasGasto.isNotEmpty())
        assertEquals(2, resumen.aportesPorIntegrante.size)

        val totalSaldoNeto = snapshot.liquidacion.saldos.sumOf { it.saldoNetoClp }
        assertEquals(0L, totalSaldoNeto)
        assertTrue(snapshot.liquidacion.transferencias.isNotEmpty())
    }

    @Test
    fun `demo snapshot maneja inicio de mes corto sin fechas invalidas`() {
        val snapshot = DemoHouseholdData.create(today = LocalDate.of(2026, 2, 1))

        assertEquals("2026-02", snapshot.referenceMonth)
        val currentMonthMovs = snapshot.movimientos.filter { it.mesAnio == "2026-02" }
        assertTrue(currentMonthMovs.isNotEmpty())
        assertTrue(currentMonthMovs.all { it.fecha == "2026-02-01" })
        assertTrue(currentMonthMovs.any { it.tipoMovimiento == TipoMovimiento.GASTO })
        assertTrue(currentMonthMovs.any { it.tipoMovimiento == TipoMovimiento.INGRESO })
    }

    @Test
    fun `guia CSV cubre los seis bancos chilenos principales`() {
        val expectedBanks = setOf(
            "BCI",
            "Santander",
            "Banco de Chile",
            "BancoEstado",
            "Falabella",
            "Scotiabank"
        )
        val covered = CsvBankExportGuides.all.map { it.bankName }.toSet()

        assertEquals(expectedBanks, covered)
        assertTrue(CsvBankExportGuides.all.all { it.steps.isNotBlank() })
    }

    @Test
    fun `catalogo de notificaciones cubre los bancos, fintech y Billetera de Google`() {
        val expectedNames = setOf(
            "Itaú",
            "BCI",
            "Banco de Chile",
            "Santander",
            "BancoEstado",
            "Falabella",
            "Scotiabank",
            "MACH",
            "Tenpo",
            "Billetera de Google"
        )
        assertEquals(expectedNames, SupportedBank.entries.map { it.displayName }.toSet())
    }
}
