package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.ui.settings.ConfiguracionViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MultiHouseholdTest {

    @Test
    fun `ensureActiveIncluded conserva planilla activa heredada como Casa principal`() {
        val result = HogarOrigen.ensureActiveIncluded(
            current = emptyList(),
            activeSpreadsheetId = "sheet_principal_123"
        )

        assertEquals(
            listOf(HogarOrigen("sheet_principal_123", HogarOrigen.DEFAULT_NAME)),
            result
        )
    }

    @Test
    fun `upsert agrega casas nuevas y conserva nombre existente si nombre es nulo`() {
        val initial = listOf(HogarOrigen("sheet_a", "Casa Santiago"))

        val withSecond = HogarOrigen.upsert(initial, "sheet_b", "Casa Playa")
        assertEquals(
            listOf(
                HogarOrigen("sheet_a", "Casa Santiago"),
                HogarOrigen("sheet_b", "Casa Playa")
            ),
            withSecond
        )

        val switchingBackWithoutName = HogarOrigen.upsert(withSecond, "sheet_a", null)
        assertEquals("Casa Santiago", switchingBackWithoutName.first().nombre)

        val renamedViaUpsert = HogarOrigen.upsert(withSecond, "sheet_a", "Depto Providencia")
        assertEquals("Depto Providencia", renamedViaUpsert.first().nombre)
    }

    @Test
    fun `rename y remove protegen casa activa y permiten quitar inactivas`() {
        val list = listOf(
            HogarOrigen("sheet_a", "Casa A"),
            HogarOrigen("sheet_b", "Casa B")
        )

        val renamed = HogarOrigen.rename(list, "sheet_b", "  Casa Playa  ")
        assertEquals("Casa Playa", renamed[1].nombre)

        val blockedRemoveActive = HogarOrigen.remove(renamed, "sheet_a", "sheet_a")
        assertEquals(2, blockedRemoveActive.size)

        val removedInactive = HogarOrigen.remove(renamed, "sheet_b", "sheet_a")
        assertEquals(listOf(HogarOrigen("sheet_a", "Casa A")), removedInactive)
    }

    @Test
    fun `serializacion JSON de casas guardadas preserva ids sensibles a mayusculas`() {
        val original = listOf(
            HogarOrigen("1AbCdEfGhIjKlMnOpQrStUv", "Casa Santiago"),
            HogarOrigen("1aBcDeFgHiJkLmNoPqRsTuV", "Casa Playa")
        )

        val json = PreferencesRepository.serializeSavedHouseholds(original)
        val parsed = PreferencesRepository.parseSavedHouseholds(json)

        assertEquals(original, parsed)
    }

    @Test
    fun `buildSpreadsheetTitle y shortSpreadsheetId formatean nombres e IDs`() {
        assertEquals(Constants.SPREADSHEET_TITLE, HogarOrigen.buildSpreadsheetTitle(null))
        assertEquals(Constants.SPREADSHEET_TITLE, HogarOrigen.buildSpreadsheetTitle("   "))
        assertEquals("CuadraCasa - Casa Playa", HogarOrigen.buildSpreadsheetTitle(" Casa Playa "))
        assertEquals("CuadraCasa Viña", HogarOrigen.buildSpreadsheetTitle("CuadraCasa Viña"))

        assertEquals("abc123", HogarOrigen.shortSpreadsheetId("abc123"))
        assertEquals(
            "1AbCdE…wXyZ",
            HogarOrigen.shortSpreadsheetId("1AbCdEfGhIjKlMnOpQrStUvWxYz".replace("WxYz", "wXyZ"))
        )
    }

    @Test
    fun `validateHouseholdSwitchAllowed bloquea cambio con movimientos pendientes`() {
        assertNotNull(ConfiguracionViewModel.validateHouseholdSwitchAllowed(pendingCount = 1))
        assertNotNull(ConfiguracionViewModel.validateHouseholdSwitchAllowed(pendingCount = 5))
        assertNull(ConfiguracionViewModel.validateHouseholdSwitchAllowed(pendingCount = 0))
    }
}
