package cl.cuadracasa.app.data.remote

import android.util.Log
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.di.IoDispatcher
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.domain.model.Integrante
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.Permission
import com.google.api.services.sheets.v4.model.BatchClearValuesRequest
import com.google.api.services.sheets.v4.model.BatchUpdateValuesRequest
import com.google.api.services.sheets.v4.model.Sheet
import com.google.api.services.sheets.v4.model.SheetProperties
import com.google.api.services.sheets.v4.model.Spreadsheet
import com.google.api.services.sheets.v4.model.SpreadsheetProperties
import com.google.api.services.sheets.v4.model.ValueRange
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class CategoriesConfig(
    val gastos: List<String> = Constants.DEFAULT_CATEGORIES,
    val ingresos: List<String> = Constants.INCOME_CATEGORIES
)

data class AddCategoryResult(
    val config: CategoriesConfig,
    val presupuestoSyncWarning: String? = null
)

data class SaveMembersResult(val integrantes: List<Integrante>, val unsharedEmails: List<String>)

data class CreateSpreadsheetResult(val spreadsheetId: String, val unsharedEmails: List<String>)

/**
 * Gestiona el ciclo de vida de la planilla del hogar en Google Drive/Sheets:
 * creación, vinculación, integrantes, categorías y reinicio total.
 */
@Singleton
class HouseholdConfigRepository @Inject constructor(
    private val apiExecutor: SheetsApiExecutor,
    private val preferencesRepository: PreferencesRepository,
    private val sheetsRepository: SheetsRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _configVersion = AtomicLong(0L)
    val configVersion: Long
        get() = _configVersion.get()

    private fun bumpConfigVersion() {
        _configVersion.incrementAndGet()
    }

    /**
     * Crea la planilla del hogar con 4 hojas, escribe encabezados/datos/fórmulas,
     * persiste spreadsheetId con rollback en Drive si falla cualquier paso obligatorio y
     * comparte permisos de Editor tolerando fallos individuales por correo.
     */
    suspend fun createHouseholdSpreadsheet(
        creatorEmail: String,
        creatorName: String,
        additionalEmails: List<String>,
        houseName: String? = null
    ): CreateSpreadsheetResult {
        val cleanCreatorEmail = creatorEmail.trim()
        if (cleanCreatorEmail.isBlank()) {
            throw MissingEmailException("Se requiere un correo válido para crear la planilla.")
        }
        val cleanCreatorName = creatorName.trim().ifBlank {
            ValidationUtils.localPartOfEmail(cleanCreatorEmail)
        }
        val cleanAdditional = additionalEmails
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(cleanCreatorEmail, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(Constants.MAX_ADDITIONAL_MEMBERS)

        val sheets = apiExecutor.sheets()
        val drive = apiExecutor.drive()
        val spreadsheetTitle = HogarOrigen.buildSpreadsheetTitle(houseName)

        val createdSpreadsheet = apiExecutor.executeApi {
            val spreadsheet = Spreadsheet()
                .setProperties(SpreadsheetProperties().setTitle(spreadsheetTitle))
                .setSheets(
                    listOf(
                        Constants.SHEET_MOVIMIENTOS,
                        Constants.SHEET_PRESUPUESTO,
                        Constants.SHEET_LIQUIDACION,
                        Constants.SHEET_CONFIGURACION
                    ).map { title ->
                        Sheet().setProperties(SheetProperties().setTitle(title))
                    }
                )
            sheets.spreadsheets().create(spreadsheet).execute()
        }
        val createdId = createdSpreadsheet.spreadsheetId
            ?: throw IllegalStateException("Google Sheets no devolvió spreadsheetId.")
        val formulaArgSeparator = SheetsRepository.formulaArgSeparatorForLocale(
            createdSpreadsheet.properties?.locale
        )

        val initialMembers = listOf(Integrante(cleanCreatorEmail, cleanCreatorName)) +
            cleanAdditional.map { Integrante(it, ValidationUtils.localPartOfEmail(it)) }

        try {
            apiExecutor.executeApi {
                val configRows = listOf(Constants.CONFIGURACION_HEADERS) +
                    buildConfiguracionDataRows(initialMembers)
                val categoryRows =
                    buildCategoryRows(Constants.DEFAULT_CATEGORIES, Constants.INCOME_CATEGORIES)
                val rawBatch = BatchUpdateValuesRequest()
                    .setValueInputOption("RAW")
                    .setData(
                        listOf(
                            ValueRange()
                                .setRange("${Constants.SHEET_MOVIMIENTOS}!A1:N1")
                                .setValues(listOf(Constants.MOVIMIENTOS_HEADERS)),
                            ValueRange()
                                .setRange(
                                    "${Constants.SHEET_CONFIGURACION}!A1:C" +
                                        "${Constants.CONFIGURACION_LAST_ROW}"
                                )
                                .setValues(configRows),
                            ValueRange()
                                .setRange(
                                    "${Constants.SHEET_CONFIGURACION}!E1:F" +
                                        "${1 + Constants.MAX_CATEGORIES_PER_TYPE}"
                                )
                                .setValues(categoryRows),
                            ValueRange()
                                .setRange("${Constants.SHEET_LIQUIDACION}!A1:D1")
                                .setValues(listOf(Constants.LIQUIDACION_HEADERS))
                        )
                    )
                sheets.spreadsheets().values().batchUpdate(createdId, rawBatch).execute()

                val currentMonth = DateTimeUtils.currentMonthSantiago()
                val nowUtc = DateTimeUtils.nowUtcIso()
                val presupuestoRows = ArrayList<List<Any>>(
                    1 + Constants.DEFAULT_CATEGORIES.size
                ).apply {
                    add(Constants.PRESUPUESTO_HEADERS)
                    addAll(
                        SheetsRepository.buildPresupuestoCategoryRows(
                            mesReferencia = currentMonth,
                            updatedAt = nowUtc,
                            argSeparator = formulaArgSeparator
                        )
                    )
                }
                val userEnteredBatch = BatchUpdateValuesRequest()
                    .setValueInputOption("USER_ENTERED")
                    .setData(
                        listOf(
                            ValueRange()
                                .setRange(
                                    "${Constants.SHEET_PRESUPUESTO}!A1:G" +
                                        "${1 + Constants.DEFAULT_CATEGORIES.size}"
                                )
                                .setValues(presupuestoRows)
                        )
                    )
                sheets.spreadsheets().values().batchUpdate(createdId, userEnteredBatch).execute()
            }
        } catch (error: Throwable) {
            Log.e(
                TAG,
                "Fallo inicializando planilla; eliminando huérfana " +
                    "(${error.safeLogSummary()})"
            )
            try {
                withContext(NonCancellable + ioDispatcher) {
                    drive.files().delete(createdId).execute()
                }
            } catch (deleteError: Exception) {
                Log.e(
                    TAG,
                    "No se pudo eliminar la planilla huérfana (${deleteError.safeLogSummary()})"
                )
            }
            throw error
        }

        preferencesRepository.saveSpreadsheetId(createdId, householdName = houseName)
        preferencesRepository.saveCachedMembers(initialMembers)
        bumpConfigVersion()
        sheetsRepository.notifyDataSourceChanged()

        val unsharedEmails = shareEmailsBestEffort(drive, createdId, cleanAdditional)
        return CreateSpreadsheetResult(
            spreadsheetId = createdId,
            unsharedEmails = unsharedEmails
        )
    }

    /**
     * Vincula una planilla existente verificando acceso a Configuracion!A1:C12,
     * agregando al usuario actual si no existe (máx 11 integrantes) con verificación
     * post-escritura frente a vinculaciones simultáneas, y persistiendo spreadsheetId.
     */
    suspend fun linkExistingSpreadsheet(
        spreadsheetId: String,
        userEmail: String,
        userName: String,
        houseName: String? = null
    ) {
        val sheets = apiExecutor.sheets()
        val cachedMembers = apiExecutor.executeApi {
            val cleanEmail = userEmail.trim()
            if (cleanEmail.isBlank()) {
                throw MissingEmailException(
                    "Necesitamos tu correo para agregarte al hogar. Ingrésalo para continuar."
                )
            }
            val displayName = userName.trim().ifBlank {
                ValidationUtils.localPartOfEmail(cleanEmail)
            }
            val range = "${Constants.SHEET_CONFIGURACION}!A1:C${Constants.CONFIGURACION_LAST_ROW}"

            fun extractMembers(rows: List<List<Any>>): List<Integrante> =
                (2..Constants.CONFIGURACION_LAST_ROW).mapNotNull { sheetRow ->
                    val rowValues = rows.getOrNull(sheetRow - 1).orEmpty()
                    val cellEmail = rowValues.getOrNull(0)?.toString()?.trim().orEmpty()
                    if (cellEmail.isBlank()) return@mapNotNull null
                    val cellName = rowValues.getOrNull(1)?.toString()?.trim().orEmpty()
                    Integrante(email = cellEmail, nombre = cellName)
                }.distinctBy { it.email.lowercase(Locale.ROOT) }

            repeat(2) { attempt ->
                val allRows = sheets.spreadsheets().values().get(spreadsheetId, range)
                    .execute()
                    .getValues()
                    .orEmpty()

                var alreadyMember = false
                var firstEmptySheetRow: Int? = null

                for (sheetRow in 2..Constants.CONFIGURACION_LAST_ROW) {
                    val rowValues = allRows.getOrNull(sheetRow - 1).orEmpty()
                    val cellEmail = rowValues.getOrNull(0)?.toString()?.trim().orEmpty()
                    if (cellEmail.equals(cleanEmail, ignoreCase = true)) {
                        alreadyMember = true
                        break
                    }
                    if (cellEmail.isBlank() && firstEmptySheetRow == null) {
                        firstEmptySheetRow = sheetRow
                    }
                }

                if (alreadyMember) return@executeApi extractMembers(allRows)

                val targetRow = firstEmptySheetRow ?: throw HouseholdFullException()
                val body = ValueRange().setValues(listOf(listOf(cleanEmail, displayName, 0)))
                sheets.spreadsheets().values()
                    .update(
                        spreadsheetId,
                        "${Constants.SHEET_CONFIGURACION}!A$targetRow:C$targetRow",
                        body
                    )
                    .setValueInputOption("RAW")
                    .execute()

                val verifiedRows = sheets.spreadsheets().values().get(spreadsheetId, range)
                    .execute()
                    .getValues()
                    .orEmpty()
                val isStored = (2..Constants.CONFIGURACION_LAST_ROW).any { sheetRow ->
                    verifiedRows.getOrNull(sheetRow - 1)
                        ?.getOrNull(0)?.toString()?.trim()
                        .equals(cleanEmail, ignoreCase = true)
                }
                if (isStored) return@executeApi extractMembers(verifiedRows)
                if (attempt == 1) {
                    throw IllegalStateException(
                        "Otro integrante se vinculó al mismo tiempo. Intenta vincular nuevamente."
                    )
                }
            }
            emptyList()
        }

        preferencesRepository.saveSpreadsheetId(spreadsheetId, householdName = houseName)
        if (cachedMembers.isNotEmpty()) {
            preferencesRepository.saveCachedMembers(cachedMembers)
        }
        bumpConfigVersion()
        sheetsRepository.notifyDataSourceChanged()
    }

    /** Lee Configuracion!A2:C12 directamente desde Google Sheets y actualiza caché local. */
    suspend fun getConfiguracion(spreadsheetId: String): List<Integrante> {
        val sheets = apiExecutor.sheets()
        val members = apiExecutor.executeApi {
            val response = sheets.spreadsheets().values()
                .get(
                    spreadsheetId,
                    "${Constants.SHEET_CONFIGURACION}!A2:C${Constants.CONFIGURACION_LAST_ROW}"
                )
                .execute()
            response.getValues().orEmpty().mapNotNull { row ->
                val email = row.getOrNull(0)?.toString()?.trim().orEmpty()
                if (email.isBlank()) return@mapNotNull null
                val nombre = row.getOrNull(1)?.toString()?.trim().orEmpty()
                Integrante(email = email, nombre = nombre)
            }.distinctBy { it.email.lowercase(Locale.ROOT) }
        }
        if (members.isNotEmpty()) {
            preferencesRepository.saveCachedMembers(members)
        }
        return members
    }

    /**
     * Sobrescribe Configuracion!A2:C12 con los integrantes actualizados (hasta 11) en modo RAW
     * e intenta compartir la planilla en Drive con [shareNewEmails].
     */
    suspend fun saveConfiguracion(
        spreadsheetId: String,
        integrantes: List<Integrante>,
        shareNewEmails: List<String> = emptyList()
    ): List<String> {
        val rows = buildConfiguracionDataRows(integrantes)
        val sheets = apiExecutor.sheets()
        val drive = apiExecutor.drive()

        apiExecutor.executeApi {
            val body = ValueRange().setValues(rows)
            sheets.spreadsheets().values()
                .update(
                    spreadsheetId,
                    "${Constants.SHEET_CONFIGURACION}!A2:C${Constants.CONFIGURACION_LAST_ROW}",
                    body
                )
                .setValueInputOption("RAW")
                .execute()
        }
        bumpConfigVersion()

        return shareEmailsBestEffort(drive, spreadsheetId, shareNewEmails)
    }

    /**
     * Relee la lista viva de integrantes desde Sheets, agrega el nuevo integrante si no existe
     * ni excede el límite, guarda, comparte en Drive y recarga.
     */
    suspend fun addMemberAndShare(
        spreadsheetId: String,
        email: String,
        nombre: String
    ): SaveMembersResult {
        val cleanEmail = email.trim()
        val cleanName = nombre.trim().ifBlank { ValidationUtils.localPartOfEmail(cleanEmail) }
        return updateMembersLive(
            spreadsheetId = spreadsheetId,
            shareNewEmails = listOf(cleanEmail)
        ) { liveMembers ->
            require(liveMembers.none { it.email.equals(cleanEmail, ignoreCase = true) }) {
                "Ese correo ya está registrado como integrante."
            }
            require(liveMembers.size < Constants.MAX_HOUSEHOLD_MEMBERS) {
                "El hogar ya tiene el máximo de ${Constants.MAX_HOUSEHOLD_MEMBERS} integrantes."
            }
            liveMembers + Integrante(email = cleanEmail, nombre = cleanName)
        }
    }

    /**
     * Relee Configuracion!A2:C12 antes de aplicar [transform] para no sobrescribir
     * cambios hechos en paralelo por otro integrante del hogar.
     */
    suspend fun updateMembersLive(
        spreadsheetId: String,
        shareNewEmails: List<String> = emptyList(),
        transform: (List<Integrante>) -> List<Integrante>
    ): SaveMembersResult {
        val liveMembers = getConfiguracion(spreadsheetId)
        val updatedMembers = transform(liveMembers)
        val unsharedEmails = saveConfiguracion(
            spreadsheetId = spreadsheetId,
            integrantes = updatedMembers,
            shareNewEmails = shareNewEmails
        )
        val reloaded = getConfiguracion(spreadsheetId)
        return SaveMembersResult(integrantes = reloaded, unsharedEmails = unsharedEmails)
    }

    /** Lee Configuracion!E2:F51 con fallback automático a las categorías por defecto. */
    suspend fun getCategories(spreadsheetId: String): CategoriesConfig {
        val sheets = apiExecutor.sheets()
        val endRow = 1 + Constants.MAX_CATEGORIES_PER_TYPE
        return apiExecutor.executeApi {
            val response = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_CONFIGURACION}!E2:F$endRow")
                .execute()
            val rows = response.getValues().orEmpty()
            val gastos = rows.mapNotNull { row ->
                row.getOrNull(0)?.toString()?.trim()?.takeIf { it.isNotBlank() }
            }.distinctBy { it.lowercase(Locale.ROOT) }
            val ingresos = rows.mapNotNull { row ->
                row.getOrNull(1)?.toString()?.trim()?.takeIf { it.isNotBlank() }
            }.distinctBy { it.lowercase(Locale.ROOT) }

            CategoriesConfig(
                gastos = gastos.ifEmpty { Constants.DEFAULT_CATEGORIES },
                ingresos = ingresos.ifEmpty { Constants.INCOME_CATEGORIES }
            )
        }
    }

    suspend fun saveCategories(
        spreadsheetId: String,
        gastos: List<String>,
        ingresos: List<String>
    ) {
        val rows = buildCategoryRows(gastos, ingresos)
        val sheets = apiExecutor.sheets()
        val endRow = 1 + Constants.MAX_CATEGORIES_PER_TYPE
        apiExecutor.executeApi {
            val body = ValueRange().setValues(rows)
            sheets.spreadsheets().values()
                .update(spreadsheetId, "${Constants.SHEET_CONFIGURACION}!E1:F$endRow", body)
                .setValueInputOption("RAW")
                .execute()
        }
        bumpConfigVersion()
    }

    /**
     * Relee las categorías vivas desde Sheets, agrega [name] validando duplicados y límite,
     * sincroniza Presupuesto si es de gasto y recarga.
     */
    suspend fun addCategoryAndSync(
        spreadsheetId: String,
        name: String,
        isIngreso: Boolean
    ): AddCategoryResult {
        val clean = name.trim()
        val reloaded = updateCategoriesLive(spreadsheetId) { live ->
            val target = if (isIngreso) live.ingresos else live.gastos
            require(target.none { it.equals(clean, ignoreCase = true) }) {
                "Ya existe una categoría con ese nombre."
            }
            require(target.size < Constants.MAX_CATEGORIES_PER_TYPE) {
                "Se alcanzó el límite de ${Constants.MAX_CATEGORIES_PER_TYPE} categorías."
            }
            if (isIngreso) {
                live.copy(ingresos = live.ingresos + clean)
            } else {
                live.copy(gastos = live.gastos + clean)
            }
        }
        var presupuestoWarning: String? = null
        if (!isIngreso) {
            try {
                sheetsRepository.syncCurrentMonthPresupuestoForCategoryChange(
                    spreadsheetId = spreadsheetId,
                    addedCategory = clean
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo agregar categoría a Presupuesto (${e.safeLogSummary()})")
                presupuestoWarning =
                    "Categoría guardada, pero no se pudo actualizar la hoja Presupuesto."
            }
        }
        return AddCategoryResult(
            config = reloaded,
            presupuestoSyncWarning = presupuestoWarning
        )
    }

    /**
     * Relee Configuracion!E2:F51 antes de aplicar [transform] para evitar pérdida de
     * categorías editadas en paralelo desde otro dispositivo.
     */
    suspend fun updateCategoriesLive(
        spreadsheetId: String,
        transform: (CategoriesConfig) -> CategoriesConfig
    ): CategoriesConfig {
        val live = getCategories(spreadsheetId)
        val updated = transform(live)
        saveCategories(
            spreadsheetId = spreadsheetId,
            gastos = updated.gastos,
            ingresos = updated.ingresos
        )
        return getCategories(spreadsheetId)
    }

    /**
     * Borra todos los datos de la planilla (Movimientos, Presupuesto, Liquidacion e integrantes),
     * conserva encabezados y restablece las categorías por defecto.
     */
    suspend fun resetSpreadsheetData(spreadsheetId: String) {
        val sheets = apiExecutor.sheets()
        val defaultCategoryRows = buildCategoryRows(
            Constants.DEFAULT_CATEGORIES,
            Constants.INCOME_CATEGORIES
        )

        apiExecutor.executeApi {
            val clearRequest = BatchClearValuesRequest().setRanges(
                listOf(
                    "${Constants.SHEET_MOVIMIENTOS}!A2:N",
                    "${Constants.SHEET_PRESUPUESTO}!A2:G",
                    "${Constants.SHEET_LIQUIDACION}!A2:D",
                    "${Constants.SHEET_CONFIGURACION}!A2:C${Constants.CONFIGURACION_LAST_ROW}"
                )
            )
            sheets.spreadsheets().values().batchClear(spreadsheetId, clearRequest).execute()

            val resetCategoriesBatch = BatchUpdateValuesRequest()
                .setValueInputOption("RAW")
                .setData(
                    listOf(
                        ValueRange()
                            .setRange(
                                "${Constants.SHEET_CONFIGURACION}!E1:F" +
                                    "${1 + Constants.MAX_CATEGORIES_PER_TYPE}"
                            )
                            .setValues(defaultCategoryRows)
                    )
                )
            sheets.spreadsheets().values().batchUpdate(
                spreadsheetId,
                resetCategoriesBatch
            ).execute()
        }
        bumpConfigVersion()
        sheetsRepository.notifyDataSourceChanged()
    }

    private suspend fun shareEmailsBestEffort(
        drive: Drive,
        spreadsheetId: String,
        emails: List<String>
    ): List<String> {
        val unsharedEmails = mutableListOf<String>()
        val uniqueEmails = emails
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        for (email in uniqueEmails) {
            try {
                withContext(ioDispatcher) {
                    val permission = Permission()
                        .setType("user")
                        .setRole("writer")
                        .setEmailAddress(email)
                    drive.permissions().create(spreadsheetId, permission).execute()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                Log.w(
                    TAG,
                    "No se pudo compartir automáticamente la planilla con un integrante " +
                        "(${error.safeLogSummary()})"
                )
                unsharedEmails.add(email)
            }
        }
        return unsharedEmails
    }

    companion object {
        private const val TAG = "HouseholdConfigRepo"

        /**
         * Construye exactamente MAX_HOUSEHOLD_MEMBERS filas para Configuracion!A2:C12
         * (Email, Nombre, Porcentaje_Default = 0). Limpia espacios, elimina correos vacíos
         * o duplicados y rellena huecos hasta 11 filas.
         */
        internal fun buildConfiguracionDataRows(integrantes: List<Integrante>): List<List<Any>> {
            val cleaned = integrantes
                .mapNotNull { member ->
                    val cleanEmail = member.email.trim()
                    if (cleanEmail.isBlank()) return@mapNotNull null
                    val cleanName = member.nombre.trim()
                        .ifBlank { ValidationUtils.localPartOfEmail(cleanEmail) }
                    Integrante(email = cleanEmail, nombre = cleanName)
                }
                .distinctBy { it.email.lowercase(Locale.ROOT) }
                .take(Constants.MAX_HOUSEHOLD_MEMBERS)

            require(cleaned.isNotEmpty()) {
                "Debe existir al menos un integrante en la configuración del hogar."
            }

            return List(Constants.MAX_HOUSEHOLD_MEMBERS) { index ->
                val member = cleaned.getOrNull(index)
                if (member != null) {
                    listOf(member.email, member.nombre, 0)
                } else {
                    listOf("", "", 0)
                }
            }
        }

        /**
         * Construye encabezado + MAX_CATEGORIES_PER_TYPE filas para Configuracion!E1:F51.
         */
        internal fun buildCategoryRows(
            gastos: List<String>,
            ingresos: List<String>
        ): List<List<Any>> {
            val cleanGastos = gastos
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .take(Constants.MAX_CATEGORIES_PER_TYPE)
            val cleanIngresos = ingresos
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .take(Constants.MAX_CATEGORIES_PER_TYPE)

            require(cleanGastos.isNotEmpty()) {
                "Debe existir al menos una categoría de gasto."
            }
            require(cleanIngresos.isNotEmpty()) {
                "Debe existir al menos una categoría de ingreso."
            }

            val rows = ArrayList<List<Any>>(1 + Constants.MAX_CATEGORIES_PER_TYPE)
            rows.add(Constants.CONFIGURACION_CATEGORIAS_HEADERS)
            for (index in 0 until Constants.MAX_CATEGORIES_PER_TYPE) {
                rows.add(
                    listOf(
                        cleanGastos.getOrNull(index).orEmpty(),
                        cleanIngresos.getOrNull(index).orEmpty()
                    )
                )
            }
            return rows
        }
    }
}
