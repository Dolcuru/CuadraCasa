package cl.cuadracasa.app

import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.ui.onboarding.AuthResolutionQueue
import cl.cuadracasa.app.ui.settings.ConfiguracionViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfiguracionTest {

    @Test
    fun `resuelve ThemeMode desde almacenamiento con fallback a SYSTEM`() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStorageValue("light"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStorageValue("DARK"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue("system"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue("desconocido"))
    }

    @Test
    fun `construye 11 filas limpiando duplicados y rellenando huecos`() {
        val rows = HouseholdConfigRepository.buildConfiguracionDataRows(
            listOf(
                Integrante(" ana@ejemplo.cl ", " Ana "),
                Integrante("ANA@ejemplo.cl", "Duplicada"),
                Integrante("pedro@ejemplo.cl", "")
            )
        )

        assertEquals(11, rows.size)
        assertEquals(listOf("ana@ejemplo.cl", "Ana", 0), rows[0])
        assertEquals(listOf("pedro@ejemplo.cl", "pedro", 0), rows[1])
        for (idx in 2 until 11) {
            assertEquals(listOf("", "", 0), rows[idx])
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rechaza configuracion sin integrantes validos`() {
        HouseholdConfigRepository.buildConfiguracionDataRows(
            listOf(Integrante("   ", "Sin correo"))
        )
    }

    @Test
    fun `construye filas de categorias deduplicadas con encabezado y relleno`() {
        val rows = HouseholdConfigRepository.buildCategoryRows(
            gastos = listOf(" Supermercado ", "supermercado", "Mascotas"),
            ingresos = listOf("Sueldo", "  ", "Bono")
        )

        assertEquals(51, rows.size)
        assertEquals(listOf("Categoria_Gasto", "Categoria_Ingreso"), rows[0])
        assertEquals(listOf("Supermercado", "Sueldo"), rows[1])
        assertEquals(listOf("Mascotas", "Bono"), rows[2])
        assertEquals(listOf("", ""), rows[3])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rechaza lista de categorias de gasto vacia`() {
        HouseholdConfigRepository.buildCategoryRows(
            gastos = listOf(" "),
            ingresos = listOf("Sueldo")
        )
    }

    @Test
    fun `bloquea mutacion de integrante con pendientes locales o saldo abierto`() {
        assertNotNull(
            ConfiguracionViewModel.validateMemberMutationAllowed(
                pendingCount = 2,
                saldoNetoClp = 0L,
                memberLabel = "ana@hogar.cl"
            )
        )
        assertNotNull(
            ConfiguracionViewModel.validateMemberMutationAllowed(
                pendingCount = 0,
                saldoNetoClp = 5_000L,
                memberLabel = "ana@hogar.cl"
            )
        )
        assertNotNull(
            ConfiguracionViewModel.validateMemberMutationAllowed(
                pendingCount = 0,
                saldoNetoClp = -2L,
                memberLabel = "ana@hogar.cl"
            )
        )
        assertNull(
            ConfiguracionViewModel.validateMemberMutationAllowed(
                pendingCount = 0,
                saldoNetoClp = 0L,
                memberLabel = "ana@hogar.cl"
            )
        )
        assertNotNull(
            ConfiguracionViewModel.validateMemberMutationAllowed(
                pendingCount = 0,
                saldoNetoClp = 1L,
                memberLabel = "ana@hogar.cl"
            )
        )
        assertNull(
            ConfiguracionViewModel.validateMemberMutationAllowed(
                pendingCount = 0,
                saldoNetoClp = null,
                memberLabel = "ana@hogar.cl"
            )
        )
    }

    @Test
    fun `AuthResolutionQueue deduplica lanzamientos y ejecuta callbacks`() {
        val queue = AuthResolutionQueue()
        val calls = mutableListOf<String>()

        assertFalse(queue.isInFlight)
        assertTrue(queue.beginIfIdle { ok -> calls.add("primero:$ok") })
        assertTrue(queue.isInFlight)
        assertFalse(queue.beginIfIdle { ok -> calls.add("segundo:$ok") })
        queue.enqueue { ok -> calls.add("tercero:$ok") }

        queue.consumeAndRun(authorized = true)
        assertFalse(queue.isInFlight)
        assertEquals(listOf("primero:true", "segundo:true", "tercero:true"), calls)

        assertTrue(queue.beginIfIdle { ok -> calls.add("cancelado:$ok") })
        queue.clear()
        assertFalse(queue.isInFlight)
        queue.consumeAndRun(authorized = true)
        assertEquals(
            listOf("primero:true", "segundo:true", "tercero:true", "cancelado:false"),
            calls
        )
    }

    @Test
    fun `SPREADSHEET_ID_REGEX acepta IDs validos y rechaza cadenas malformadas`() {
        val regex = cl.cuadracasa.app.ui.settings.ConfiguracionViewModel.SPREADSHEET_ID_REGEX
        assertTrue(regex.matches("1BxiMVs0XRA5nFMdKvBdBZjgmUUqptlbs74OgvE2upms"))
        assertTrue(regex.matches("abc_123-XYZ"))
        assertFalse(regex.matches("id?foo=bar"))
        assertFalse(regex.matches("../secret"))
        assertFalse(regex.matches("has space"))
        assertFalse(regex.matches(""))
    }
}
