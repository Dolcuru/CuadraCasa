package cl.cuadracasa.app.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
        val ENABLED_BANK_NOTIFICATION_IDS =
            stringSetPreferencesKey("enabled_bank_notification_ids")
        val LAST_MODO_REPARTO = stringPreferencesKey("last_modo_reparto")
        val EXPENSE_TEMPLATES_JSON = stringPreferencesKey("expense_templates_json")
        val CATEGORY_HISTORY_JSON = stringPreferencesKey("category_history_json")
        val SAVED_HOUSEHOLDS_JSON = stringPreferencesKey("saved_households_json")
        val LAYOUT_CONFIG_JSON = stringPreferencesKey("layout_config_json")
        val ANALYTICS_ENABLED = booleanPreferencesKey("analytics_enabled")
    }

    val spreadsheetIdFlow: Flow<String?> = dataStore.data.map { it[Keys.SPREADSHEET_ID] }
    val savedHouseholdsFlow: Flow<List<HogarOrigen>> = dataStore.data.map { prefs ->
        val stored = parseSavedHouseholds(prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty())
        HogarOrigen.ensureActiveIncluded(stored, prefs[Keys.SPREADSHEET_ID])
    }
    val activeHouseholdFlow: Flow<HogarOrigen?> = dataStore.data.map { prefs ->
        val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
        if (activeId.isBlank()) return@map null
        val households = HogarOrigen.ensureActiveIncluded(
            parseSavedHouseholds(prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty()),
            activeId
        )
        households.firstOrNull { it.spreadsheetId == activeId }
    }
    val userEmailFlow: Flow<String?> = dataStore.data.map { it[Keys.USER_EMAIL] }
    val userNameFlow: Flow<String?> = dataStore.data.map { it[Keys.USER_NAME] }
    val themeModeFlow: Flow<ThemeMode> = dataStore.data.map {
        ThemeMode.fromStorageValue(it[Keys.THEME_MODE])
    }
    val dynamicColorFlow: Flow<Boolean> = dataStore.data.map { it[Keys.DYNAMIC_COLOR] ?: true }
    val analyticsEnabledFlow: Flow<Boolean> = dataStore.data.map {
        it[Keys.ANALYTICS_ENABLED] ?: true
    }
    val enabledBankNotificationIdsFlow: Flow<Set<String>> = dataStore.data.map {
        it[Keys.ENABLED_BANK_NOTIFICATION_IDS] ?: emptySet()
    }
    val lastModoRepartoFlow: Flow<ModoReparto> = dataStore.data.map { prefs ->
        val raw = prefs[Keys.LAST_MODO_REPARTO]
        val parsed = raw?.let { ModoReparto.fromSheetValue(it) }
        if (parsed != null && parsed in ModoReparto.selectableModes) {
            parsed
        } else {
            ModoReparto.PERSONAL
        }
    }
    val expenseTemplatesFlow: Flow<List<GastoPlantilla>> = dataStore.data.map { prefs ->
        parseExpenseTemplates(prefs[Keys.EXPENSE_TEMPLATES_JSON].orEmpty())
    }
    val categoryHistoryFlow: Flow<Map<String, String>> = dataStore.data.map { prefs ->
        parseCategoryHistory(prefs[Keys.CATEGORY_HISTORY_JSON].orEmpty())
    }
    val layoutConfigFlow: Flow<AppLayoutConfig> = dataStore.data.map { prefs ->
        parseLayoutConfig(prefs[Keys.LAYOUT_CONFIG_JSON].orEmpty())
    }

    suspend fun getLayoutConfig(): AppLayoutConfig = layoutConfigFlow.first()

    suspend fun updateLayoutConfig(transform: (AppLayoutConfig) -> AppLayoutConfig) {
        dataStore.edit { prefs ->
            val current = parseLayoutConfig(prefs[Keys.LAYOUT_CONFIG_JSON].orEmpty())
            val next = transform(current).normalized()
            prefs[Keys.LAYOUT_CONFIG_JSON] = serializeLayoutConfig(next)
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
        dataStore.edit { prefs ->
            val previousId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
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

    suspend fun renameHousehold(spreadsheetId: String, newName: String) {
        val cleanId = spreadsheetId.trim()
        val cleanName = newName.trim()
        if (cleanId.isBlank() || cleanName.isBlank()) return
        dataStore.edit { prefs ->
            val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
            val stored = parseSavedHouseholds(prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty())
            val ensured = HogarOrigen.ensureActiveIncluded(stored, activeId)
            val updated = HogarOrigen.rename(ensured, cleanId, cleanName)
            prefs[Keys.SAVED_HOUSEHOLDS_JSON] = serializeSavedHouseholds(updated)
        }
    }

    suspend fun removeHousehold(spreadsheetId: String) {
        val cleanId = spreadsheetId.trim()
        if (cleanId.isBlank()) return
        dataStore.edit { prefs ->
            val activeId = prefs[Keys.SPREADSHEET_ID]?.trim().orEmpty()
            val stored = parseSavedHouseholds(prefs[Keys.SAVED_HOUSEHOLDS_JSON].orEmpty())
            val ensured = HogarOrigen.ensureActiveIncluded(stored, activeId)
            val updated = HogarOrigen.remove(ensured, cleanId, activeId)
            prefs[Keys.SAVED_HOUSEHOLDS_JSON] = serializeSavedHouseholds(updated)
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
        dataStore.edit { prefs ->
            val current = parseExpenseTemplates(prefs[Keys.EXPENSE_TEMPLATES_JSON].orEmpty())
            val filtered = current.filterNot {
                it.id == plantilla.id ||
                    it.descripcion.equals(plantilla.descripcion, ignoreCase = true)
            }
            val updated = (listOf(plantilla) + filtered).take(MAX_EXPENSE_TEMPLATES)
            prefs[Keys.EXPENSE_TEMPLATES_JSON] = serializeExpenseTemplates(updated)
        }
    }

    suspend fun deleteExpenseTemplate(templateId: String) {
        dataStore.edit { prefs ->
            val current = parseExpenseTemplates(prefs[Keys.EXPENSE_TEMPLATES_JSON].orEmpty())
            val updated = current.filterNot { it.id == templateId }
            prefs[Keys.EXPENSE_TEMPLATES_JSON] = serializeExpenseTemplates(updated)
        }
    }

    suspend fun recordCategoryForDescription(description: String, category: String) {
        val key = CategoryHistoryMatcher.normalizeKey(description)
        val cleanCategory = category.trim()
        if (key.length < 3 || cleanCategory.isBlank()) return
        dataStore.edit { prefs ->
            val current = parseCategoryHistory(prefs[Keys.CATEGORY_HISTORY_JSON].orEmpty())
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
            prefs[Keys.CATEGORY_HISTORY_JSON] = serializeCategoryHistory(updated)
        }
    }

    private fun parseCategoryHistory(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JsonParser.parseString(raw).asJsonObject
            val result = LinkedHashMap<String, String>()
            for ((key, element) in obj.entrySet()) {
                val value = element?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (key.isNotBlank() && value.isNotBlank()) {
                    result[key] = value
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun serializeCategoryHistory(history: Map<String, String>): String {
        val obj = JsonObject()
        history.forEach { (key, value) ->
            obj.addProperty(key, value)
        }
        return obj.toString()
    }

    private fun parseExpenseTemplates(raw: String): List<GastoPlantilla> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JsonParser.parseString(raw).asJsonArray
            array.mapNotNull { element ->
                val obj = element.asJsonObject
                val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                val desc = obj.get("descripcion")?.takeIf { !it.isJsonNull }?.asString?.trim()
                    .orEmpty()
                val cat = obj.get("categoria")?.takeIf { !it.isJsonNull }?.asString?.trim()
                    .orEmpty()
                val monto = obj.get("montoOriginal")?.takeIf { !it.isJsonNull }?.asDouble ?: 0.0
                if (id.isBlank() || desc.isBlank() || monto <= 0.0) return@mapNotNull null
                val moneda = obj.get("moneda")?.takeIf { !it.isJsonNull }?.asString
                    ?: Moneda.CLP.code
                val modo = obj.get("modoReparto")?.takeIf { !it.isJsonNull }?.asString
                    ?: ModoReparto.PERSONAL.sheetValue
                GastoPlantilla(
                    id = id,
                    descripcion = desc,
                    categoria = cat,
                    moneda = moneda,
                    montoOriginal = monto,
                    modoReparto = modo
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeExpenseTemplates(templates: List<GastoPlantilla>): String {
        val array = JsonArray()
        templates.forEach { t ->
            array.add(
                JsonObject().apply {
                    addProperty("id", t.id)
                    addProperty("descripcion", t.descripcion)
                    addProperty("categoria", t.categoria)
                    addProperty("moneda", t.moneda)
                    addProperty("montoOriginal", t.montoOriginal)
                    addProperty("modoReparto", t.modoReparto)
                }
            )
        }
        return array.toString()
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
            prefs.remove(Keys.SAVED_HOUSEHOLDS_JSON)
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

    companion object {
        private const val MAX_EXPENSE_TEMPLATES = 15
        private const val MAX_CATEGORY_HISTORY = 100

        internal fun parseSavedHouseholds(raw: String): List<HogarOrigen> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val array = JsonParser.parseString(raw).asJsonArray
                array.mapNotNull { element ->
                    val obj = element.asJsonObject
                    val id = obj.get("spreadsheetId")?.takeIf { !it.isJsonNull }?.asString?.trim()
                        .orEmpty()
                    if (id.isBlank()) return@mapNotNull null
                    val name = obj.get("nombre")?.takeIf { !it.isJsonNull }?.asString?.trim()
                        .orEmpty().ifBlank { HogarOrigen.DEFAULT_NAME }
                    HogarOrigen(spreadsheetId = id, nombre = name)
                }.distinctBy { it.spreadsheetId }
            }.getOrDefault(emptyList())
        }

        internal fun serializeSavedHouseholds(households: List<HogarOrigen>): String {
            val array = JsonArray()
            households.forEach { house ->
                array.add(
                    JsonObject().apply {
                        addProperty("spreadsheetId", house.spreadsheetId.trim())
                        addProperty("nombre", house.nombre.trim())
                    }
                )
            }
            return array.toString()
        }

        internal fun parseLayoutConfig(raw: String): AppLayoutConfig {
            if (raw.isBlank()) return AppLayoutConfig.Default
            return runCatching {
                val obj = JsonParser.parseString(raw).asJsonObject
                val startTab = AppNavTab.fromNameOrRoute(
                    obj.get("startTab")?.takeIf { !it.isJsonNull }?.asString
                ) ?: AppNavTab.RESUMEN
                val tabOrder = parseEnumList(
                    obj.getAsJsonArray("tabOrder"),
                    AppNavTab.entries
                ).ifEmpty { AppNavTab.entries }
                val barTabSet = parseEnumList(
                    obj.getAsJsonArray("barTabs"),
                    AppNavTab.entries
                ).toSet().ifEmpty { AppLayoutConfig.Default.barTabSet }

                AppLayoutConfig(
                    startTab = startTab,
                    tabOrder = tabOrder,
                    barTabSet = barTabSet,
                    resumenSections = parseSectionLayout(
                        obj.getAsJsonObject("resumen"),
                        ResumenSection.entries
                    ),
                    saldosSections = parseSectionLayout(
                        obj.getAsJsonObject("saldos"),
                        SaldosSection.entries
                    ),
                    presupuestoSections = parseSectionLayout(
                        obj.getAsJsonObject("presupuesto"),
                        PresupuestoSection.entries
                    ),
                    balancePersonalSections = parseSectionLayout(
                        obj.getAsJsonObject("balancePersonal"),
                        BalancePersonalSection.entries
                    )
                ).normalized()
            }.getOrDefault(AppLayoutConfig.Default)
        }

        internal fun serializeLayoutConfig(config: AppLayoutConfig): String {
            val normalized = config.normalized()
            return JsonObject().apply {
                addProperty("startTab", normalized.startTab.name)
                add("tabOrder", serializeEnumList(normalized.tabOrder))
                add("barTabs", serializeEnumList(normalized.barTabs))
                add("resumen", serializeSectionLayout(normalized.resumenSections))
                add("saldos", serializeSectionLayout(normalized.saldosSections))
                add("presupuesto", serializeSectionLayout(normalized.presupuestoSections))
                add("balancePersonal", serializeSectionLayout(normalized.balancePersonalSections))
            }.toString()
        }

        private fun <T : Enum<T>> parseSectionLayout(
            obj: JsonObject?,
            entries: List<T>
        ): SectionLayout<T> {
            if (obj == null) return SectionLayout(entries)
            val order = parseEnumList(obj.getAsJsonArray("order"), entries).ifEmpty { entries }
            val hidden = parseEnumList(obj.getAsJsonArray("hidden"), entries).toSet()
            return SectionLayout(order = order, hidden = hidden).normalized(entries)
        }

        private fun <T : Enum<T>> serializeSectionLayout(layout: SectionLayout<T>): JsonObject =
            JsonObject().apply {
                add("order", serializeEnumList(layout.order))
                add("hidden", serializeEnumList(layout.hidden.toList()))
            }

        private fun <T : Enum<T>> parseEnumList(array: JsonArray?, entries: List<T>): List<T> {
            if (array == null) return emptyList()
            val byName = entries.associateBy { it.name }
            return array.mapNotNull { el ->
                val name = el?.takeIf { !it.isJsonNull }?.asString?.trim() ?: return@mapNotNull null
                byName[name]
            }
        }

        private fun <T : Enum<T>> serializeEnumList(items: List<T>): JsonArray = JsonArray().apply {
            items.forEach { add(it.name) }
        }
    }
}
