package cl.cuadracasa.app.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import cl.cuadracasa.app.domain.model.Integrante
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class UsdRateCache(val rate: Double, val fetchedAtMillis: Long)

/**
 * Repositorio de preferencias locales persistidas en Jetpack DataStore.
 */
@Singleton
class PreferencesRepository @Inject constructor(private val dataStore: DataStore<Preferences>) {
    private object Keys {
        val SPREADSHEET_ID = stringPreferencesKey("spreadsheet_id")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_NAME = stringPreferencesKey("user_name")
        val USD_RATE = doublePreferencesKey("usd_rate")
        val USD_RATE_FETCHED_AT = longPreferencesKey("usd_rate_fetched_at")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val CACHED_MEMBERS_JSON = stringPreferencesKey("cached_members_json")
    }

    val spreadsheetIdFlow: Flow<String?> = dataStore.data.map { it[Keys.SPREADSHEET_ID] }
    val userEmailFlow: Flow<String?> = dataStore.data.map { it[Keys.USER_EMAIL] }
    val userNameFlow: Flow<String?> = dataStore.data.map { it[Keys.USER_NAME] }
    val themeModeFlow: Flow<ThemeMode> = dataStore.data.map {
        ThemeMode.fromStorageValue(it[Keys.THEME_MODE])
    }
    val dynamicColorFlow: Flow<Boolean> = dataStore.data.map { it[Keys.DYNAMIC_COLOR] ?: false }

    suspend fun getSpreadsheetId(): String? = spreadsheetIdFlow.first()

    suspend fun saveSpreadsheetId(spreadsheetId: String) {
        dataStore.edit { prefs ->
            prefs[Keys.SPREADSHEET_ID] = spreadsheetId.trim()
        }
    }

    suspend fun getUserEmail(): String? = userEmailFlow.first()

    suspend fun saveUserProfile(email: String?, name: String?) {
        dataStore.edit { prefs ->
            if (!email.isNullOrBlank()) {
                prefs[Keys.USER_EMAIL] = email.trim()
            }
            if (!name.isNullOrBlank()) {
                prefs[Keys.USER_NAME] = name.trim()
            }
        }
    }

    suspend fun saveUserName(name: String) {
        dataStore.edit { prefs ->
            prefs[Keys.USER_NAME] = name.trim()
        }
    }

    suspend fun getUsdRateCache(): UsdRateCache? {
        val prefs = dataStore.data.first()
        val rate = prefs[Keys.USD_RATE] ?: return null
        val timestamp = prefs[Keys.USD_RATE_FETCHED_AT] ?: 0L
        return UsdRateCache(rate = rate, fetchedAtMillis = timestamp)
    }

    suspend fun saveUsdRateCache(rate: Double, fetchedAtMillis: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.USD_RATE] = rate
            prefs[Keys.USD_RATE_FETCHED_AT] = fetchedAtMillis
        }
    }

    suspend fun saveThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.storageValue
        }
    }

    suspend fun saveDynamicColor(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun getCachedMembers(): List<Integrante> {
        val raw = dataStore.data.first()[Keys.CACHED_MEMBERS_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JsonParser.parseString(raw).asJsonArray
            array.mapNotNull { element ->
                val obj = element.asJsonObject
                val email = obj.get("email")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (email.isBlank()) return@mapNotNull null
                val nombre = obj.get("nombre")?.takeIf { !it.isJsonNull }?.asString?.trim()
                    .orEmpty()
                Integrante(email = email, nombre = nombre)
            }.distinctBy { it.email.lowercase() }
        }.getOrDefault(emptyList())
    }

    suspend fun saveCachedMembers(integrantes: List<Integrante>) {
        val clean = integrantes
            .filter { it.email.isNotBlank() }
            .distinctBy { it.email.trim().lowercase() }
        if (clean.isEmpty()) return
        val array = JsonArray()
        clean.forEach { member ->
            array.add(
                JsonObject().apply {
                    addProperty("email", member.email.trim())
                    addProperty("nombre", member.nombre.trim())
                }
            )
        }
        dataStore.edit { prefs ->
            prefs[Keys.CACHED_MEMBERS_JSON] = array.toString()
        }
    }

    /** Elimina los datos de sesión y planilla conservando preferencias de dispositivo como el tema. */
    suspend fun clearSession() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.SPREADSHEET_ID)
            prefs.remove(Keys.USER_EMAIL)
            prefs.remove(Keys.USER_NAME)
            prefs.remove(Keys.CACHED_MEMBERS_JSON)
        }
    }

    /** Borra todas las preferencias locales para restablecer la aplicación desde cero. */
    suspend fun clearAll() {
        dataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
