package cl.cuadracasa.app.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.CategoryHistoryMatcher
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.domain.model.BalancePersonalSection
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.PresupuestoSection
import cl.cuadracasa.app.domain.model.ResumenSection
import cl.cuadracasa.app.domain.model.SaldosSection
import cl.cuadracasa.app.domain.model.SectionLayout
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class UsdRateCache(val rate: Double, val fetchedAtMillis: Long)

/**
 * Repositorio de preferencias locales persistidas en Jetpack DataStore.
 */
@Singleton
class PreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher
) {
    internal constructor(dataStore: DataStore<Preferences>) : this(
        dataStore = dataStore,
        defaultDispatcher = Dispatchers.Default
    )
    private object Keys {
        val SPREADSHEET_ID = stringPreferencesKey("spreadsheet_id")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_NAME = stringPreferencesKey("user_name")
        val USD_RATE = doublePreferencesKey("usd_rate")
        val USD_RATE_FETCHED_AT = longPreferencesKey("usd_rate_fetched_at")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_THEME = stringPreferencesKey("app_theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val CACHED_MEMBERS_JSON = stringPreferencesKey("cached_members_json")
        val ENABLED_BANK_NOTIFICATION_IDS =
            stringSetPreferencesKey("enabled_bank_notification_ids")
        val LAST_MODO_REPARTO = stringPreferencesKey("last_modo_reparto")
        val EXPENSE_TEMPLATES_JSON = stringPreferencesKey("expense_templates_json")
        val EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON =
            stringPreferencesKey("expense_templates_by_household_json")
        val CATEGORY_HISTORY_JSON = stringPreferencesKey("category_history_json")
        val CATEGORY_HISTORY_BY_HOUSEHOLD_JSON =
            stringPreferencesKey("category_history_by_household_json")
        val SAVED_HOUSEHOLDS_JSON = stringPreferencesKey("saved_households_json")
        val LAYOUT_CONFIG_JSON = stringPreferencesKey("layout_config_json")
        val ANALYTICS_ENABLED = booleanPreferencesKey("analytics_enabled")
        val BILL_SPLIT_TRANSFER_INFO = stringPreferencesKey("bill_split_transfer_info")
    }

    private val safeData: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    val spreadsheetIdFlow: Flow<String?> = safeData
        .map { it[Keys.SPREADSHEET_ID] }
        .distinctUntilChanged()
    val savedHouseholdsFlow: Flow<List<HogarOrigen>> = safeData
        .map { prefs -> prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty() to prefs[Keys.SPREADSHEET_ID] }
        .distinctUntilChanged()
        .map { (raw, activeId) ->
            val stored = parseSavedHouseholds(raw)
            HogarOrigen.ensureActiveIncluded(stored, activeId)
        }
        .flowOn(defaultDispatcher)
    val activeHouseholdFlow: Flow<HogarOrigen?> = safeData
        .map { prefs -> prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty() to prefs[Keys.SPREADSHEET_ID] }
        .distinctUntilChanged()
        .map { (raw, activeIdRaw) ->
            val activeId = activeIdRaw?.trim().orEmpty()
            if (activeId.isBlank()) return@map null
            val households = HogarOrigen.ensureActiveIncluded(
                parseSavedHouseholds(raw),
                activeId
            )
            households.firstOrNull { it.spreadsheetId == activeId }
        }
        .flowOn(defaultDispatcher)
    val userEmailFlow: Flow<String?> = safeData
        .map { it[Keys.USER_EMAIL] }
        .distinctUntilChanged()
    val userNameFlow: Flow<String?> = safeData
        .map { it[Keys.USER_NAME] }
        .distinctUntilChanged()
    val themeModeFlow: Flow<ThemeMode> = safeData
        .map { it[Keys.THEME_MODE] }
        .distinctUntilChanged()
        .map { ThemeMode.fromStorageValue(it) }
    val appThemeFlow: Flow<AppThemeOption> = safeData
        .map { prefs -> prefs[Keys.APP_THEME] to prefs[Keys.DYNAMIC_COLOR] }
        .distinctUntilChanged()
        .map { (rawTheme, legacyDynamicColor) ->
            when {
                rawTheme != null -> AppThemeOption.fromStorageValue(rawTheme)
                legacyDynamicColor == false -> AppThemeOption.Fallback
                else -> AppThemeOption.Default
            }
        }
    val dynamicColorFlow: Flow<Boolean> = appThemeFlow
        .map { it == AppThemeOption.MATERIAL_YOU }
        .distinctUntilChanged()
    val analyticsEnabledFlow: Flow<Boolean> = safeData
        .map { it[Keys.ANALYTICS_ENABLED] ?: false }
        .distinctUntilChanged()
    val enabledBankNotificationIdsFlow: Flow<Set<String>> = safeData
        .map { it[Keys.ENABLED_BANK_NOTIFICATION_IDS] ?: emptySet() }
        .distinctUntilChanged()
    val lastModoRepartoFlow: Flow<ModoReparto> = safeData
        .map { it[Keys.LAST_MODO_REPARTO] }
        .distinctUntilChanged()
        .map { raw ->
            val parsed = raw?.let { ModoReparto.fromSheetValue(it) }
            if (parsed != null && parsed in ModoReparto.selectableModes) {
                parsed
            } else {
                ModoReparto.PERSONAL
            }
        }
    val expenseTemplatesFlow: Flow<List<GastoPlantilla>> = safeData
        .map { prefs ->
            Triple(
                prefs[Keys.SPREADSHEET_ID],
                prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON].orEmpty(),
                prefs[Keys.EXPENSE_TEMPLATES_JSON].orEmpty()
            )
        }
        .distinctUntilChanged()
        .map { (activeId, scopedRaw, legacyRaw) ->
            resolveExpenseTemplatesForActiveHousehold(activeId, scopedRaw, legacyRaw)
        }
        .flowOn(defaultDispatcher)
    val categoryHistoryFlow: Flow<Map<String, String>> = safeData
        .map { prefs ->
            Triple(
                prefs[Keys.SPREADSHEET_ID],
                prefs[Keys.CATEGORY_HISTORY_BY_HOUSEHOLD_JSON].orEmpty(),
                prefs[Keys.CATEGORY_HISTORY_JSON].orEmpty()
            )
        }
        .distinctUntilChanged()
        .map { (activeId, scopedRaw, legacyRaw) ->
            resolveCategoryHistoryForActiveHousehold(activeId, scopedRaw, legacyRaw)
        }
        .flowOn(defaultDispatcher)
    val layoutConfigFlow: Flow<AppLayoutConfig> = safeData
        .map { it[Keys.LAYOUT_CONFIG_JSON].orEmpty() }
        .distinctUntilChanged()
        .map { parseLayoutConfig(it) }
        .flowOn(defaultDispatcher)

    val billSplitTransferInfoFlow: Flow<String> = safeData
        .map { it[Keys.BILL_SPLIT_TRANSFER_INFO].orEmpty() }
        .distinctUntilChanged()

    suspend fun saveBillSplitTransferInfo(info: String) {
        val cleaned = info.trim().take(MAX_TRANSFER_INFO_LENGTH)
        dataStore.edit { prefs ->
            if (cleaned.isBlank()) {
                prefs.remove(Keys.BILL_SPLIT_TRANSFER_INFO)
            } else {
                prefs[Keys.BILL_SPLIT_TRANSFER_INFO] = cleaned
            }
        }
    }

    suspend fun updateLayoutConfig(transform: (AppLayoutConfig) -> AppLayoutConfig) {
        withContext(defaultDispatcher) {
            dataStore.edit { prefs ->
                val current = parseLayoutConfig(prefs[Keys.LAYOUT_CONFIG_JSON].orEmpty())
                val next = transform(current).normalized()
                prefs[Keys.LAYOUT_CONFIG_JSON] = serializeLayoutConfig(next)
            }
        }
    }

    suspend fun resetLayoutConfig() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.LAYOUT_CONFIG_JSON)
        }
    }

    suspend fun getSpreadsheetId(): String? = spreadsheetIdFlow.first()

    suspend fun saveSpreadsheetId(spreadsheetId: String, householdName: String? = null) {
        val cleanId = spreadsheetId.trim()
        if (cleanId.isBlank()) return
        withContext(defaultDispatcher) {
            dataStore.edit { prefs ->
                val previousId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
                if (previousId.isNotBlank() && previousId != cleanId) {
                    migrateLegacyHouseholdDataIfNeeded(prefs, previousId)
                    prefs.remove(Keys.CACHED_MEMBERS_JSON)
                }
                val stored = parseSavedHouseholds(prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty())
                val withPrevious = HogarOrigen.ensureActiveIncluded(stored, previousId)
                val updated = HogarOrigen.upsert(
                    current = withPrevious,
                    spreadsheetId = cleanId,
                    nombre = householdName
                )
                prefs[Keys.SPREADSHEET_ID] = cleanId
                prefs[Keys.SAVED_HOUSEHOLDS_JSON] = serializeSavedHouseholds(updated)
            }
        }
    }

    suspend fun renameHousehold(spreadsheetId: String, newName: String) {
        val cleanId = spreadsheetId.trim()
        val cleanName = newName.trim()
        if (cleanId.isBlank() || cleanName.isBlank()) return
        withContext(defaultDispatcher) {
            dataStore.edit { prefs ->
                val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
                val stored = parseSavedHouseholds(prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty())
                val ensured = HogarOrigen.ensureActiveIncluded(stored, activeId)
                val updated = HogarOrigen.rename(ensured, cleanId, cleanName)
                prefs[Keys.SAVED_HOUSEHOLDS_JSON] = serializeSavedHouseholds(updated)
            }
        }
    }

    suspend fun removeHousehold(spreadsheetId: String) {
        val cleanId = spreadsheetId.trim()
        if (cleanId.isBlank()) return
        withContext(defaultDispatcher) {
            dataStore.edit { prefs ->
                val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
                val stored = parseSavedHouseholds(prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty())
                val ensured = HogarOrigen.ensureActiveIncluded(stored, activeId)
                val updated = HogarOrigen.remove(ensured, cleanId, activeId)
                prefs[Keys.SAVED_HOUSEHOLDS_JSON] = serializeSavedHouseholds(updated)
                if (cleanId != activeId && updated.size < ensured.size) {
                    removeScopedHouseholdData(prefs, cleanId)
                }
            }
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
        val prefs = safeData.first()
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

    suspend fun saveAppTheme(option: AppThemeOption) {
        dataStore.edit { prefs ->
            prefs[Keys.APP_THEME] = option.storageValue
            prefs[Keys.DYNAMIC_COLOR] = (option == AppThemeOption.MATERIAL_YOU)
        }
    }

    suspend fun saveAnalyticsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.ANALYTICS_ENABLED] = enabled
        }
    }

    suspend fun getEnabledBankNotificationIds(): Set<String> =
        enabledBankNotificationIdsFlow.first()

    suspend fun setBankNotificationEnabled(bankId: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.ENABLED_BANK_NOTIFICATION_IDS] ?: emptySet()
            val updated = if (enabled) current + bankId else current - bankId
            prefs[Keys.ENABLED_BANK_NOTIFICATION_IDS] = updated
        }
    }

    suspend fun getLastModoReparto(): ModoReparto = lastModoRepartoFlow.first()

    suspend fun saveLastModoReparto(modo: ModoReparto) {
        if (modo !in ModoReparto.selectableModes) return
        dataStore.edit { prefs ->
            prefs[Keys.LAST_MODO_REPARTO] = modo.sheetValue
        }
    }

    suspend fun saveExpenseTemplate(plantilla: GastoPlantilla) {
        withContext(defaultDispatcher) {
            dataStore.edit { prefs ->
                val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
                if (activeId.isNotBlank()) {
                    migrateLegacyHouseholdDataIfNeeded(prefs, activeId)
                }
                val scopeKey = activeId.ifBlank { LOCAL_SCOPE_KEY }
                val byHousehold = parseExpenseTemplatesByHousehold(
                    prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON].orEmpty()
                ).toMutableMap()
                val current = byHousehold[scopeKey].orEmpty()
                val filtered = current.filterNot {
                    it.id == plantilla.id ||
                        it.descripcion.equals(plantilla.descripcion, ignoreCase = true)
                }
                val updated = (listOf(plantilla) + filtered).take(MAX_EXPENSE_TEMPLATES)
                byHousehold[scopeKey] = updated
                prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON] =
                    serializeExpenseTemplatesByHousehold(byHousehold)
            }
        }
    }

    suspend fun deleteExpenseTemplate(templateId: String) {
        withContext(defaultDispatcher) {
            dataStore.edit { prefs ->
                val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
                if (activeId.isNotBlank()) {
                    migrateLegacyHouseholdDataIfNeeded(prefs, activeId)
                }
                val scopeKey = activeId.ifBlank { LOCAL_SCOPE_KEY }
                val byHousehold = parseExpenseTemplatesByHousehold(
                    prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON].orEmpty()
                ).toMutableMap()
                val current = byHousehold[scopeKey].orEmpty()
                val updated = current.filterNot { it.id == templateId }
                if (updated.isEmpty()) {
                    byHousehold.remove(scopeKey)
                } else {
                    byHousehold[scopeKey] = updated
                }
                prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON] =
                    serializeExpenseTemplatesByHousehold(byHousehold)
            }
        }
    }

    suspend fun recordCategoryForDescription(description: String, category: String) {
        val key = CategoryHistoryMatcher.normalizeKey(description)
        val cleanCategory = category.trim()
        if (key.length < 3 || cleanCategory.isBlank()) return
        withContext(defaultDispatcher) {
            dataStore.edit { prefs ->
                val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
                if (activeId.isNotBlank()) {
                    migrateLegacyHouseholdDataIfNeeded(prefs, activeId)
                }
                val scopeKey = activeId.ifBlank { LOCAL_SCOPE_KEY }
                val byHousehold = parseCategoryHistoryByHousehold(
                    prefs[Keys.CATEGORY_HISTORY_BY_HOUSEHOLD_JSON].orEmpty()
                ).toMutableMap()
                val current = byHousehold[scopeKey].orEmpty()
                val updated = LinkedHashMap<String, String>(current.size + 1)
                for ((k, v) in current) {
                    if (k != key) {
                        updated[k] = v
                    }
                }
                updated[key] = cleanCategory
                while (updated.size > MAX_CATEGORY_HISTORY) {
                    val oldestKey = updated.keys.firstOrNull() ?: break
                    updated.remove(oldestKey)
                }
                byHousehold[scopeKey] = updated
                prefs[Keys.CATEGORY_HISTORY_BY_HOUSEHOLD_JSON] =
                    serializeCategoryHistoryByHousehold(byHousehold)
            }
        }
    }

    private fun resolveExpenseTemplatesForActiveHousehold(
        activeIdRaw: String?,
        scopedRaw: String,
        legacyRaw: String
    ): List<GastoPlantilla> {
        val activeId = activeIdRaw?.trim().orEmpty()
        val byHousehold = parseExpenseTemplatesByHousehold(scopedRaw)
        if (activeId.isBlank()) {
            return byHousehold[LOCAL_SCOPE_KEY].orEmpty()
        }
        val scoped = byHousehold[activeId]
        if (scoped != null) return scoped
        if (byHousehold.keys.none { it != LOCAL_SCOPE_KEY }) {
            return parseExpenseTemplates(legacyRaw)
        }
        return emptyList()
    }

    private fun resolveCategoryHistoryForActiveHousehold(
        activeIdRaw: String?,
        scopedRaw: String,
        legacyRaw: String
    ): Map<String, String> {
        val activeId = activeIdRaw?.trim().orEmpty()
        val byHousehold = parseCategoryHistoryByHousehold(scopedRaw)
        if (activeId.isBlank()) {
            return byHousehold[LOCAL_SCOPE_KEY].orEmpty()
        }
        val scoped = byHousehold[activeId]
        if (scoped != null) return scoped
        if (byHousehold.keys.none { it != LOCAL_SCOPE_KEY }) {
            return parseCategoryHistory(legacyRaw)
        }
        return emptyMap()
    }

    private fun migrateLegacyHouseholdDataIfNeeded(
        prefs: MutablePreferences,
        targetSpreadsheetId: String
    ) {
        val legacyTemplatesRaw = prefs[Keys.EXPENSE_TEMPLATES_JSON].orEmpty()
        if (legacyTemplatesRaw.isNotBlank()) {
            val byHousehold = parseExpenseTemplatesByHousehold(
                prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON].orEmpty()
            ).toMutableMap()
            if (byHousehold.keys.none { it != LOCAL_SCOPE_KEY }) {
                val legacyTemplates = parseExpenseTemplates(legacyTemplatesRaw)
                if (legacyTemplates.isNotEmpty()) {
                    byHousehold[targetSpreadsheetId] = legacyTemplates
                    prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON] =
                        serializeExpenseTemplatesByHousehold(byHousehold)
                }
            }
            prefs.remove(Keys.EXPENSE_TEMPLATES_JSON)
        }

        val legacyHistoryRaw = prefs[Keys.CATEGORY_HISTORY_JSON].orEmpty()
        if (legacyHistoryRaw.isNotBlank()) {
            val byHousehold = parseCategoryHistoryByHousehold(
                prefs[Keys.CATEGORY_HISTORY_BY_HOUSEHOLD_JSON].orEmpty()
            ).toMutableMap()
            if (byHousehold.keys.none { it != LOCAL_SCOPE_KEY }) {
                val legacyHistory = parseCategoryHistory(legacyHistoryRaw)
                if (legacyHistory.isNotEmpty()) {
                    byHousehold[targetSpreadsheetId] = legacyHistory
                    prefs[Keys.CATEGORY_HISTORY_BY_HOUSEHOLD_JSON] =
                        serializeCategoryHistoryByHousehold(byHousehold)
                }
            }
            prefs.remove(Keys.CATEGORY_HISTORY_JSON)
        }
    }

    private fun removeScopedHouseholdData(prefs: MutablePreferences, spreadsheetId: String) {
        val templatesRaw = prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON].orEmpty()
        if (templatesRaw.isNotBlank()) {
            val byHousehold = parseExpenseTemplatesByHousehold(templatesRaw).toMutableMap()
            if (byHousehold.remove(spreadsheetId) != null) {
                prefs[Keys.EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON] =
                    serializeExpenseTemplatesByHousehold(byHousehold)
            }
        }
        val historyRaw = prefs[Keys.CATEGORY_HISTORY_BY_HOUSEHOLD_JSON].orEmpty()
        if (historyRaw.isNotBlank()) {
            val byHousehold = parseCategoryHistoryByHousehold(historyRaw).toMutableMap()
            if (byHousehold.remove(spreadsheetId) != null) {
                prefs[Keys.CATEGORY_HISTORY_BY_HOUSEHOLD_JSON] =
                    serializeCategoryHistoryByHousehold(byHousehold)
            }
        }
    }

    val cachedMembersFlow: Flow<List<Integrante>> = safeData
        .map { prefs -> parseCachedMembers(prefs[Keys.CACHED_MEMBERS_JSON].orEmpty()) }
        .distinctUntilChanged()
        .flowOn(defaultDispatcher)

    suspend fun getCachedMembers(): List<Integrante> = withContext(defaultDispatcher) {
        parseCachedMembers(safeData.first()[Keys.CACHED_MEMBERS_JSON].orEmpty())
    }

    private fun parseCachedMembers(raw: String): List<Integrante> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = jsonParser.parseToJsonElement(raw) as? JsonArray
                ?: return emptyList()
            array.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val email = obj.trimmedString("email").orEmpty()
                if (email.isBlank()) return@mapNotNull null
                val nombre = obj.trimmedString("nombre").orEmpty()
                Integrante(email = email, nombre = nombre)
            }.distinctBy { it.email.lowercase(Locale.ROOT) }
        }.getOrDefault(emptyList())
    }

    suspend fun saveCachedMembers(integrantes: List<Integrante>) {
        val clean = integrantes
            .filter { it.email.isNotBlank() }
            .distinctBy { it.email.trim().lowercase(Locale.ROOT) }
        if (clean.isEmpty()) return
        withContext(defaultDispatcher) {
            val array = buildJsonArray {
                clean.forEach { member ->
                    add(
                        buildJsonObject {
                            put("email", member.email.trim())
                            put("nombre", member.nombre.trim())
                        }
                    )
                }
            }
            dataStore.edit { prefs ->
                prefs[Keys.CACHED_MEMBERS_JSON] = array.toString()
            }
        }
    }

    /** Elimina los datos de sesión y planilla conservando preferencias de dispositivo como el tema. */
    suspend fun clearSession() {
        dataStore.edit { prefs ->
            val previousId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
            if (previousId.isNotBlank()) {
                migrateLegacyHouseholdDataIfNeeded(prefs, previousId)
            }
            prefs.remove(Keys.SPREADSHEET_ID)
            prefs.remove(Keys.SAVED_HOUSEHOLDS_JSON)
            prefs.remove(Keys.USER_EMAIL)
            prefs.remove(Keys.USER_NAME)
            prefs.remove(Keys.CACHED_MEMBERS_JSON)
            prefs.remove(Keys.ENABLED_BANK_NOTIFICATION_IDS)
            prefs.remove(Keys.BILL_SPLIT_TRANSFER_INFO)
        }
    }

    /** Borra todas las preferencias locales para restablecer la aplicación desde cero. */
    suspend fun clearAll() {
        dataStore.edit { prefs ->
            prefs.clear()
        }
    }

    companion object {
        private const val MAX_EXPENSE_TEMPLATES = 15
        private const val MAX_TRANSFER_INFO_LENGTH = 240
        private const val MAX_CATEGORY_HISTORY = 100
        internal const val LOCAL_SCOPE_KEY = "__local__"
        private val jsonParser = Json { isLenient = true }

        private fun JsonObject.trimmedString(key: String): String? =
            (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()

        private fun JsonObject.rawString(key: String): String? =
            (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

        private fun JsonObject.doubleVal(key: String): Double? =
            (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull

        internal fun parseCategoryHistory(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val obj = jsonParser.parseToJsonElement(raw) as? JsonObject ?: return emptyMap()
                parseCategoryHistoryObject(obj)
            }.getOrDefault(emptyMap())
        }

        internal fun parseCategoryHistoryByHousehold(
            raw: String
        ): Map<String, Map<String, String>> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val root = jsonParser.parseToJsonElement(raw) as? JsonObject ?: return emptyMap()
                val result = LinkedHashMap<String, Map<String, String>>()
                for ((houseId, element) in root) {
                    val cleanId = houseId.trim()
                    val nested = element as? JsonObject
                    if (cleanId.isNotBlank() && nested != null) {
                        val map = parseCategoryHistoryObject(nested)
                        if (map.isNotEmpty()) {
                            result[cleanId] = map
                        }
                    }
                }
                result
            }.getOrDefault(emptyMap())
        }

        internal fun serializeCategoryHistoryByHousehold(
            byHousehold: Map<String, Map<String, String>>
        ): String = buildJsonObject {
            byHousehold.forEach { (houseId, history) ->
                if (houseId.isBlank() || history.isEmpty()) return@forEach
                putJsonObject(houseId) {
                    history.forEach { (key, value) -> put(key, value) }
                }
            }
        }.toString()

        private fun parseCategoryHistoryObject(obj: JsonObject): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            for ((key, element) in obj) {
                val value = (element as? JsonPrimitive)
                    ?.takeIf { it !is JsonNull }
                    ?.content
                    ?.trim()
                    .orEmpty()
                if (key.isNotBlank() && value.isNotBlank()) {
                    result[key] = value
                }
            }
            return result
        }

        internal fun parseExpenseTemplates(raw: String): List<GastoPlantilla> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val array = jsonParser.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
                parseExpenseTemplatesArray(array)
            }.getOrDefault(emptyList())
        }

        internal fun parseExpenseTemplatesByHousehold(
            raw: String
        ): Map<String, List<GastoPlantilla>> {
            if (raw.isBlank()) return emptyMap()
            return runCatching {
                val root = jsonParser.parseToJsonElement(raw) as? JsonObject ?: return emptyMap()
                val result = LinkedHashMap<String, List<GastoPlantilla>>()
                for ((houseId, element) in root) {
                    val cleanId = houseId.trim()
                    val array = element as? JsonArray
                    if (cleanId.isNotBlank() && array != null) {
                        val templates = parseExpenseTemplatesArray(array)
                        if (templates.isNotEmpty()) {
                            result[cleanId] = templates
                        }
                    }
                }
                result
            }.getOrDefault(emptyMap())
        }

        internal fun serializeExpenseTemplatesByHousehold(
            byHousehold: Map<String, List<GastoPlantilla>>
        ): String = buildJsonObject {
            byHousehold.forEach { (houseId, templates) ->
                if (houseId.isBlank() || templates.isEmpty()) return@forEach
                putJsonArray(houseId) {
                    templates.forEach { t ->
                        add(
                            buildJsonObject {
                                put("id", t.id)
                                put("descripcion", t.descripcion)
                                put("categoria", t.categoria)
                                put("moneda", t.moneda)
                                put("montoOriginal", t.montoOriginal)
                                put("modoReparto", t.modoReparto)
                            }
                        )
                    }
                }
            }
        }.toString()

        private fun parseExpenseTemplatesArray(array: JsonArray): List<GastoPlantilla> =
            array.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = obj.trimmedString("id").orEmpty()
                val desc = obj.trimmedString("descripcion").orEmpty()
                val cat = obj.trimmedString("categoria").orEmpty()
                val monto = obj.doubleVal("montoOriginal") ?: 0.0
                if (id.isBlank() || desc.isBlank() || monto <= 0.0) return@mapNotNull null
                val moneda = obj.rawString("moneda") ?: Moneda.CLP.code
                val modo = obj.rawString("modoReparto") ?: ModoReparto.PERSONAL.sheetValue
                GastoPlantilla(
                    id = id,
                    descripcion = desc,
                    categoria = cat,
                    moneda = moneda,
                    montoOriginal = monto,
                    modoReparto = modo
                )
            }

        internal fun parseSavedHouseholds(raw: String): List<HogarOrigen> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val array = jsonParser.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
                array.mapNotNull { element ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    val id = obj.trimmedString("spreadsheetId").orEmpty()
                    if (id.isBlank()) return@mapNotNull null
                    val name = obj.trimmedString("nombre").orEmpty()
                        .ifBlank { HogarOrigen.DEFAULT_NAME }
                    HogarOrigen(spreadsheetId = id, nombre = name)
                }.distinctBy { it.spreadsheetId }
            }.getOrDefault(emptyList())
        }

        internal fun serializeSavedHouseholds(households: List<HogarOrigen>): String =
            buildJsonArray {
                households.forEach { house ->
                    add(
                        buildJsonObject {
                            put("spreadsheetId", house.spreadsheetId.trim())
                            put("nombre", house.nombre.trim())
                        }
                    )
                }
            }.toString()

        internal fun parseLayoutConfig(raw: String): AppLayoutConfig {
            if (raw.isBlank()) return AppLayoutConfig.Default
            return runCatching {
                val obj = jsonParser.parseToJsonElement(raw) as? JsonObject
                    ?: return AppLayoutConfig.Default
                val startTab = AppNavTab.fromNameOrRoute(obj.rawString("startTab"))
                    ?: AppNavTab.RESUMEN
                val tabOrder = parseEnumList(
                    obj["tabOrder"] as? JsonArray,
                    AppNavTab.entries
                ).ifEmpty { AppNavTab.entries }
                val barTabSet = parseEnumList(
                    obj["barTabs"] as? JsonArray,
                    AppNavTab.entries
                ).toSet().ifEmpty { AppLayoutConfig.Default.barTabSet }

                AppLayoutConfig(
                    startTab = startTab,
                    tabOrder = tabOrder,
                    barTabSet = barTabSet,
                    resumenSections = parseSectionLayout(
                        obj["resumen"] as? JsonObject,
                        ResumenSection.entries
                    ),
                    saldosSections = parseSectionLayout(
                        obj["saldos"] as? JsonObject,
                        SaldosSection.entries
                    ),
                    presupuestoSections = parseSectionLayout(
                        obj["presupuesto"] as? JsonObject,
                        PresupuestoSection.entries
                    ),
                    balancePersonalSections = parseSectionLayout(
                        obj["balancePersonal"] as? JsonObject,
                        BalancePersonalSection.entries
                    )
                ).normalized()
            }.getOrDefault(AppLayoutConfig.Default)
        }

        internal fun serializeLayoutConfig(config: AppLayoutConfig): String {
            val normalized = config.normalized()
            return buildJsonObject {
                put("startTab", normalized.startTab.name)
                put("tabOrder", serializeEnumList(normalized.tabOrder))
                put("barTabs", serializeEnumList(normalized.barTabs))
                put("resumen", serializeSectionLayout(normalized.resumenSections))
                put("saldos", serializeSectionLayout(normalized.saldosSections))
                put("presupuesto", serializeSectionLayout(normalized.presupuestoSections))
                put("balancePersonal", serializeSectionLayout(normalized.balancePersonalSections))
            }.toString()
        }

        private fun <T : Enum<T>> parseSectionLayout(
            obj: JsonObject?,
            entries: List<T>
        ): SectionLayout<T> {
            if (obj == null) return SectionLayout(entries)
            val order = parseEnumList(obj["order"] as? JsonArray, entries).ifEmpty { entries }
            val hidden = parseEnumList(obj["hidden"] as? JsonArray, entries).toSet()
            return SectionLayout(order = order, hidden = hidden).normalized(entries)
        }

        private fun <T : Enum<T>> serializeSectionLayout(layout: SectionLayout<T>): JsonObject =
            buildJsonObject {
                put("order", serializeEnumList(layout.order))
                put("hidden", serializeEnumList(layout.hidden.toList()))
            }

        private fun <T : Enum<T>> parseEnumList(array: JsonArray?, entries: List<T>): List<T> {
            if (array == null) return emptyList()
            val byName = entries.associateBy { it.name }
            return array.mapNotNull { el ->
                val name = (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()
                    ?: return@mapNotNull null
                byName[name]
            }
        }

        private fun <T : Enum<T>> serializeEnumList(items: List<T>): JsonArray = buildJsonArray {
            items.forEach { add(JsonPrimitive(it.name)) }
        }
    }
}
