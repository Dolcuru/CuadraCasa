package cl.cuadracasa.app

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.ui.settings.ConfiguracionViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `plantillas e historial de categorias se aislan por spreadsheetId al cambiar de casa`() =
        runBlocking {
            val repo = PreferencesRepository(InMemoryPreferencesDataStore())

            val tplCasaA = GastoPlantilla(
                id = "tpl-a",
                descripcion = "Arriendo Depto",
                categoria = "Vivienda",
                moneda = "CLP",
                montoOriginal = 650000.0,
                modoReparto = "50/50"
            )
            val tplCasaB = GastoPlantilla(
                id = "tpl-b",
                descripcion = "Bencina Ruta 68",
                categoria = "Transporte",
                moneda = "CLP",
                montoOriginal = 45000.0,
                modoReparto = "Personal"
            )

            repo.saveSpreadsheetId("sheet_A", "Casa Santiago")
            repo.saveExpenseTemplate(tplCasaA)
            repo.recordCategoryForDescription("Jumbo Costanera", "Supermercado")

            assertEquals(listOf(tplCasaA), repo.expenseTemplatesFlow.first())
            assertEquals(
                mapOf("jumbo costanera" to "Supermercado"),
                repo.categoryHistoryFlow.first()
            )

            // Cambiar a una segunda casa debe mostrar listas vacías sin mezclar datos de Casa A
            repo.saveSpreadsheetId("sheet_B", "Casa Playa")
            assertTrue(repo.expenseTemplatesFlow.first().isEmpty())
            assertTrue(repo.categoryHistoryFlow.first().isEmpty())

            repo.saveExpenseTemplate(tplCasaB)
            repo.recordCategoryForDescription("Jumbo Costanera", "Vacaciones")

            assertEquals(listOf(tplCasaB), repo.expenseTemplatesFlow.first())
            assertEquals(
                mapOf("jumbo costanera" to "Vacaciones"),
                repo.categoryHistoryFlow.first()
            )

            // Borrar plantilla en Casa B no afecta a Casa A
            repo.deleteExpenseTemplate("tpl-b")
            assertTrue(repo.expenseTemplatesFlow.first().isEmpty())
            repo.saveExpenseTemplate(tplCasaB)

            // Volver a Casa A restaura intactas sus plantillas y su historial
            repo.saveSpreadsheetId("sheet_A")
            assertEquals(listOf(tplCasaA), repo.expenseTemplatesFlow.first())
            assertEquals(
                mapOf("jumbo costanera" to "Supermercado"),
                repo.categoryHistoryFlow.first()
            )

            // Quitar Casa B limpia también sus plantillas e historial guardados
            repo.removeHousehold("sheet_B")
            repo.saveSpreadsheetId("sheet_B")
            assertTrue(repo.expenseTemplatesFlow.first().isEmpty())
            assertTrue(repo.categoryHistoryFlow.first().isEmpty())
        }

    @Test
    fun `migra claves globales heredadas a la casa activa sin filtrarlas a casas nuevas`() =
        runBlocking {
            val dataStore = InMemoryPreferencesDataStore()
            val legacyTemplatesJson =
                """[{"id":"legacy-1","descripcion":"Internet Fibra",""" +
                    """"categoria":"Servicios","moneda":"CLP",""" +
                    """"montoOriginal":29990.0,"modoReparto":"50/50"}]"""
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("spreadsheet_id")] = "sheet_legacy"
                prefs[stringPreferencesKey("expense_templates_json")] = legacyTemplatesJson
                prefs[stringPreferencesKey("category_history_json")] =
                    """{"lider express":"Supermercado"}"""
            }

            val repo = PreferencesRepository(dataStore)

            // Lectura inicial en la casa heredada conserva los datos existentes
            assertEquals(
                listOf("Internet Fibra"),
                repo.expenseTemplatesFlow.first().map { it.descripcion }
            )
            assertEquals(
                mapOf("lider express" to "Supermercado"),
                repo.categoryHistoryFlow.first()
            )

            // Al agregar una segunda casa, lo heredado migra a sheet_legacy y la nueva nace limpia
            repo.saveSpreadsheetId("sheet_nueva", "Casa Nueva")
            assertTrue(repo.expenseTemplatesFlow.first().isEmpty())
            assertTrue(repo.categoryHistoryFlow.first().isEmpty())

            // Al regresar a sheet_legacy, sigue teniendo sus datos migrados
            repo.saveSpreadsheetId("sheet_legacy")
            assertEquals(
                listOf("Internet Fibra"),
                repo.expenseTemplatesFlow.first().map { it.descripcion }
            )
            assertEquals(
                mapOf("lider express" to "Supermercado"),
                repo.categoryHistoryFlow.first()
            )
        }

    @Test
    fun `clearSession aisla datos heredados y modo sin planilla activa`() = runBlocking {
        val dataStore = InMemoryPreferencesDataStore()
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("spreadsheet_id")] = "sheet_user1"
            prefs[stringPreferencesKey("category_history_json")] =
                """{"copec":"Transporte"}"""
        }

        val repo = PreferencesRepository(dataStore)
        repo.clearSession()

        // Sin sesión / modo demo no ve historial de sheet_user1
        assertTrue(repo.categoryHistoryFlow.first().isEmpty())

        // Otro hogar vinculado después no hereda historial del usuario anterior
        repo.saveSpreadsheetId("sheet_user2")
        assertTrue(repo.categoryHistoryFlow.first().isEmpty())

        // Si vuelve el hogar original, conserva su historial migrado
        repo.saveSpreadsheetId("sheet_user1")
        assertEquals(mapOf("copec" to "Transporte"), repo.categoryHistoryFlow.first())
    }
}

private class InMemoryPreferencesDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val mutex = Mutex()

    override val data: Flow<Preferences> = state

    override suspend fun updateData(
        transform: suspend (t: Preferences) -> Preferences
    ): Preferences = mutex.withLock {
        val updated = transform(state.value)
        state.value = updated
        updated
    }
}
