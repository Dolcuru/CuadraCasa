package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.ArchiveExecutionResult
import cl.cuadracasa.app.domain.logic.ArchiveHistoryPlanner
import cl.cuadracasa.app.domain.logic.ArchiveProgressStep
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.services.sheets.v4.Sheets
import com.google.api.services.sheets.v4.model.BatchUpdateValuesRequest
import com.google.api.services.sheets.v4.model.ValueRange
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PresupuestoLoadResult(
    val currentMonth: String,
    val currentMonthItems: List<PresupuestoItem>,
    val previousMonthItems: List<PresupuestoItem>,
    val itemsByMonth: Map<String, List<PresupuestoItem>> = emptyMap()
)

/**
 * Repositorio enfocado en las hojas operativas de Google Sheets:
 * Movimientos, Presupuesto y Liquidacion.
 */
@Singleton
class SheetsRepository @Inject constructor(
    private val apiExecutor: SheetsApiExecutor,
    @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher =
        Dispatchers.Default
) {
    private val _dataVersion = AtomicLong(0L)
    val dataVersion: Long
        get() = _dataVersion.get()

    private val upgradedPresupuestoSheets: MutableSet<String> =
        Collections.synchronizedSet(HashSet())
    private val spreadsheetArgSeparators = ConcurrentHashMap<String, String>()
    private val writeMutex = Mutex()

    /**
     * Serializa flujos compuestos de lectura-escritura-liquidación entre el Worker y la UI
     * para evitar sobrescrituras obsoletas de `Liquidacion`. Nunca adquirir dentro de CRUD internos.
     */
    suspend fun <T> withWriteLock(block: suspend () -> T): T = writeMutex.withLock { block() }

    private fun bumpDataVersion() {
        _dataVersion.incrementAndGet()
    }

    /** Invalida las cachés de las pestañas operativas al cambiar o reiniciar la planilla activa. */
    fun notifyDataSourceChanged() {
        upgradedPresupuestoSheets.clear()
        spreadsheetArgSeparators.clear()
        bumpDataVersion()
    }

    /**
     * Mantiene sincronizada la hoja Presupuesto (y Movimientos al renombrar) cuando se agrega
     * o renombra una categoría de gasto.
     */
    suspend fun syncCurrentMonthPresupuestoForCategoryChange(
        spreadsheetId: String,
        addedCategory: String? = null,
        renamedFrom: String? = null,
        renamedTo: String? = null
    ) {
        val presupuesto = loadPresupuesto(spreadsheetId)
        val sheets = apiExecutor.sheets()
        val nowUtc = DateTimeUtils.nowUtcIso()

        if (!addedCategory.isNullOrBlank() && presupuesto.currentMonthItems.isNotEmpty()) {
            val cleanNew = addedCategory.trim()
            val exists = presupuesto.currentMonthItems.any {
                it.categoria.equals(cleanNew, ignoreCase = true)
            }
            if (!exists) {
                apiExecutor.executeApi {
                    val argSeparator = resolveFormulaArgSeparator(sheets, spreadsheetId)
                    val row = buildPresupuestoCategoryRows(
                        mesReferencia = presupuesto.currentMonth,
                        updatedAt = nowUtc,
                        categories = listOf(cleanNew),
                        argSeparator = argSeparator
                    )
                    sheets.spreadsheets().values()
                        .append(
                            spreadsheetId,
                            Constants.SHEET_PRESUPUESTO,
                            ValueRange().setValues(row)
                        )
                        .setValueInputOption("USER_ENTERED")
                        .execute()
                }
                bumpDataVersion()
            }
        }

        if (!renamedFrom.isNullOrBlank() && !renamedTo.isNullOrBlank()) {
            val cleanFrom = renamedFrom.trim()
            val cleanTo = renamedTo.trim()

            val matching = presupuesto.currentMonthItems.firstOrNull {
                it.categoria.equals(cleanFrom, ignoreCase = true)
            }
            if (matching != null) {
                apiExecutor.executeApi {
                    val request = BatchUpdateValuesRequest()
                        .setValueInputOption("RAW")
                        .setData(
                            listOf(
                                ValueRange()
                                    .setRange(
                                        "${Constants.SHEET_PRESUPUESTO}!A${matching.rowNumber}"
                                    )
                                    .setValues(listOf(listOf(cleanTo))),
                                ValueRange()
                                    .setRange(
                                        "${Constants.SHEET_PRESUPUESTO}!G${matching.rowNumber}"
                                    )
                                    .setValues(listOf(listOf(nowUtc)))
                            )
                        )
                    sheets.spreadsheets().values().batchUpdate(spreadsheetId, request).execute()
                }
                bumpDataVersion()
            }

            renameCategoryInMovimientos(
                spreadsheetId = spreadsheetId,
                oldName = cleanFrom,
                newName = cleanTo,
                tipoMovimiento = TipoMovimiento.GASTO
            )
        }
    }

    /**
     * Actualiza en lote la columna E (Categoria) en Movimientos solo para filas cuyo
     * Tipo_Movimiento (columna N) coincida con [tipoMovimiento].
     */
    suspend fun renameCategoryInMovimientos(
        spreadsheetId: String,
        oldName: String,
        newName: String,
        tipoMovimiento: TipoMovimiento
    ) {
        val sheets = apiExecutor.sheets()
        apiExecutor.executeApi {
            val rows = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!E2:N")
                .execute()
                .getValues()
                .orEmpty()

            val matchingRows = findCategoryRenameRowNumbers(rows, oldName, tipoMovimiento)
            val updates = matchingRows.map { sheetRow ->
                ValueRange()
                    .setRange("${Constants.SHEET_MOVIMIENTOS}!E$sheetRow")
                    .setValues(listOf(listOf(newName)))
            }
            if (updates.isNotEmpty()) {
                updates.chunked(500).forEach { chunk ->
                    val batch = BatchUpdateValuesRequest()
                        .setValueInputOption("RAW")
                        .setData(chunk)
                    sheets.spreadsheets().values().batchUpdate(spreadsheetId, batch).execute()
                }
                bumpDataVersion()
            }
        }
    }

    /**
     * Lee Presupuesto!A1:G (sin límite de filas) y devuelve las filas deduplicadas
     * del mes actual y del mes anterior.
     */
    suspend fun loadPresupuesto(spreadsheetId: String): PresupuestoLoadResult {
        val sheets = apiExecutor.sheets()
        val currentMonth = DateTimeUtils.currentMonthSantiago()
        val previousMonth = DateTimeUtils.previousMonthSantiago(currentMonth)

        return apiExecutor.executeApi {
            var rows = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_PRESUPUESTO}!A1:G")
                .setValueRenderOption("UNFORMATTED_VALUE")
                .execute()
                .getValues()
                .orEmpty()

            if (repairPresupuestoFormulasIfNeeded(sheets, spreadsheetId, rows)) {
                rows = sheets.spreadsheets().values()
                    .get(spreadsheetId, "${Constants.SHEET_PRESUPUESTO}!A1:G")
                    .setValueRenderOption("UNFORMATTED_VALUE")
                    .execute()
                    .getValues()
                    .orEmpty()
            }

            val byMonth = LinkedHashMap<String, LinkedHashMap<String, PresupuestoItem>>()

            for (index in 1 until rows.size) {
                val sheetRow = index + 1
                val item = parsePresupuestoRow(sheetRow, rows[index]) ?: continue
                val month = item.mesReferencia.trim()
                if (month.isBlank()) continue
                val key = item.categoria.trim().lowercase(Locale.ROOT)
                val monthMap = byMonth.getOrPut(month) { LinkedHashMap() }
                val existing = monthMap[key]
                val shouldReplace = existing == null ||
                    (existing.presupuestoMensualClp == 0L && item.presupuestoMensualClp > 0L)
                if (shouldReplace) {
                    monthMap[key] = item
                }
            }

            val itemsByMonth = byMonth.mapValues { (_, itemsMap) -> itemsMap.values.toList() }

            PresupuestoLoadResult(
                currentMonth = currentMonth,
                currentMonthItems = itemsByMonth[currentMonth].orEmpty(),
                previousMonthItems = itemsByMonth[previousMonth].orEmpty(),
                itemsByMonth = itemsByMonth
            )
        }
    }

    /**
     * Crea las filas del mes actual en Presupuesto y limpia posibles duplicados si otro
     * dispositivo abrió la pestaña simultáneamente el primer día del mes.
     */
    suspend fun createCurrentMonthPresupuestoRows(
        spreadsheetId: String,
        currentMonth: String,
        categories: List<String> = Constants.DEFAULT_CATEGORIES
    ) {
        val sheets = apiExecutor.sheets()
        val nowUtc = DateTimeUtils.nowUtcIso()
        val effectiveCategories = categories.ifEmpty { Constants.DEFAULT_CATEGORIES }

        apiExecutor.executeApi {
            val argSeparator = resolveFormulaArgSeparator(sheets, spreadsheetId)
            val rows = buildPresupuestoCategoryRows(
                mesReferencia = currentMonth,
                updatedAt = nowUtc,
                categories = effectiveCategories,
                argSeparator = argSeparator
            )
            val body = ValueRange().setValues(rows)
            sheets.spreadsheets().values()
                .append(spreadsheetId, Constants.SHEET_PRESUPUESTO, body)
                .setValueInputOption("USER_ENTERED")
                .execute()

            cleanupDuplicatePresupuestoRows(sheets, spreadsheetId, currentMonth)
        }
        bumpDataVersion()
    }

    private fun resolveFormulaArgSeparator(sheets: Sheets, spreadsheetId: String): String {
        spreadsheetArgSeparators[spreadsheetId]?.let { return it }
        val locale = try {
            sheets.spreadsheets()
                .get(spreadsheetId)
                .setFields("properties.locale")
                .execute()
                .properties
                ?.locale
        } catch (e: GoogleJsonResponseException) {
            if (e.statusCode == 401) throw e
            null
        } catch (_: Exception) {
            null
        }
        val separator = formulaArgSeparatorForLocale(locale)
        if (!locale.isNullOrBlank()) {
            spreadsheetArgSeparators[spreadsheetId] = separator
        }
        return separator
    }

    /**
     * Repara una sola vez por sesión las fórmulas en Presupuesto!D:F que presenten errores de
     * locale (`#ERROR!`) o usen el `=SUMIFS(...)` heredado, escribiendo las fórmulas con el
     * separador correcto del locale de la planilla. Devuelve `true` si actualizó celdas.
     */
    private fun repairPresupuestoFormulasIfNeeded(
        sheets: Sheets,
        spreadsheetId: String,
        unformattedRowsA1ToG: List<List<Any>>
    ): Boolean {
        if (spreadsheetId in upgradedPresupuestoSheets) return false
        val formulaRows = sheets.spreadsheets().values()
            .get(spreadsheetId, "${Constants.SHEET_PRESUPUESTO}!D2:D")
            .setValueRenderOption("FORMULA")
            .execute()
            .getValues()
            .orEmpty()
        val rowsToRepair = findPresupuestoRowsNeedingFormulaRepair(
            unformattedRowsA1ToG = unformattedRowsA1ToG,
            columnDFormulas = formulaRows
        )
        if (rowsToRepair.isNotEmpty()) {
            val argSeparator = resolveFormulaArgSeparator(sheets, spreadsheetId)
            val repairedFormulas = listOf<Any>(
                buildPresupuestoGastoFormula(argSeparator),
                buildPresupuestoDisponibleFormula(argSeparator),
                buildPresupuestoPorcentajeFormula(argSeparator)
            )
            val updates = rowsToRepair.map { rowNumber ->
                ValueRange()
                    .setRange("${Constants.SHEET_PRESUPUESTO}!D$rowNumber:F$rowNumber")
                    .setValues(listOf(repairedFormulas))
            }
            updates.chunked(500).forEach { chunk ->
                val batch = BatchUpdateValuesRequest()
                    .setValueInputOption("USER_ENTERED")
                    .setData(chunk)
                sheets.spreadsheets().values().batchUpdate(spreadsheetId, batch).execute()
            }
        }
        upgradedPresupuestoSheets.add(spreadsheetId)
        return rowsToRepair.isNotEmpty()
    }

    private fun cleanupDuplicatePresupuestoRows(
        sheets: Sheets,
        spreadsheetId: String,
        targetMonth: String
    ) {
        val allRows = sheets.spreadsheets().values()
            .get(spreadsheetId, "${Constants.SHEET_PRESUPUESTO}!A1:G")
            .setValueRenderOption("UNFORMATTED_VALUE")
            .execute()
            .getValues()
            .orEmpty()

        val rowsByCategory = LinkedHashMap<String, MutableList<Pair<Int, Long>>>()
        for (index in 1 until allRows.size) {
            val sheetRow = index + 1
            val item = parsePresupuestoRow(sheetRow, allRows[index]) ?: continue
            if (item.mesReferencia != targetMonth) continue
            val key = item.categoria.trim().lowercase(Locale.ROOT)
            rowsByCategory.getOrPut(key) { mutableListOf() }
                .add(sheetRow to item.presupuestoMensualClp)
        }
        val duplicateRowNumbers = mutableListOf<Int>()
        rowsByCategory.values.forEach { entries ->
            if (entries.size <= 1) return@forEach
            val hasPositive = entries.any { (_, budget) -> budget > 0L }
            var keptOneZero = false
            entries.forEach { (sheetRow, budget) ->
                if (budget == 0L) {
                    if (hasPositive || keptOneZero) {
                        duplicateRowNumbers.add(sheetRow)
                    } else {
                        keptOneZero = true
                    }
                }
            }
        }
        if (duplicateRowNumbers.isNotEmpty()) {
            apiExecutor.deleteRows(
                sheets = sheets,
                spreadsheetId = spreadsheetId,
                sheetTitle = Constants.SHEET_PRESUPUESTO,
                rowNumbers1Based = duplicateRowNumbers
            )
        }
    }

    suspend fun copyPreviousMonthBudgets(
        spreadsheetId: String,
        currentItems: List<PresupuestoItem>,
        previousItems: List<PresupuestoItem>
    ) {
        val prevByCategory = previousItems.associateBy {
            it.categoria.trim().lowercase(Locale.ROOT)
        }
        val nowUtc = DateTimeUtils.nowUtcIso()
        val updates = mutableListOf<ValueRange>()

        for (item in currentItems) {
            val prev = prevByCategory[item.categoria.trim().lowercase(Locale.ROOT)] ?: continue
            if (prev.presupuestoMensualClp > 0L) {
                updates.add(
                    ValueRange()
                        .setRange("${Constants.SHEET_PRESUPUESTO}!B${item.rowNumber}")
                        .setValues(listOf(listOf(prev.presupuestoMensualClp)))
                )
                updates.add(
                    ValueRange()
                        .setRange("${Constants.SHEET_PRESUPUESTO}!G${item.rowNumber}")
                        .setValues(listOf(listOf(nowUtc)))
                )
            }
        }
        if (updates.isEmpty()) return

        val sheets = apiExecutor.sheets()
        apiExecutor.executeApi {
            val request = BatchUpdateValuesRequest()
                .setValueInputOption("RAW")
                .setData(updates)
            sheets.spreadsheets().values().batchUpdate(spreadsheetId, request).execute()
        }
        bumpDataVersion()
    }

    suspend fun getPresupuestoRow(spreadsheetId: String, rowNumber: Int): PresupuestoItem? {
        val sheets = apiExecutor.sheets()
        return apiExecutor.executeApi {
            val response = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_PRESUPUESTO}!A$rowNumber:G$rowNumber")
                .setValueRenderOption("UNFORMATTED_VALUE")
                .execute()
            val row = response.getValues()?.firstOrNull() ?: return@executeApi null
            parsePresupuestoRow(rowNumber, row)
        }
    }

    suspend fun updatePresupuestoAmount(
        spreadsheetId: String,
        rowNumber: Int,
        newAmountClp: Long
    ): String {
        val sheets = apiExecutor.sheets()
        val nowUtc = DateTimeUtils.nowUtcIso()
        apiExecutor.executeApi {
            val request = BatchUpdateValuesRequest()
                .setValueInputOption("RAW")
                .setData(
                    listOf(
                        ValueRange()
                            .setRange("${Constants.SHEET_PRESUPUESTO}!B$rowNumber")
                            .setValues(listOf(listOf(newAmountClp))),
                        ValueRange()
                            .setRange("${Constants.SHEET_PRESUPUESTO}!G$rowNumber")
                            .setValues(listOf(listOf(nowUtc)))
                    )
                )
            sheets.spreadsheets().values().batchUpdate(spreadsheetId, request).execute()
        }
        bumpDataVersion()
        return nowUtc
    }

    suspend fun getMovimientos(spreadsheetId: String): List<Movimiento> {
        val sheets = apiExecutor.sheets()
        return apiExecutor.executeApi {
            val response = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:N")
                .setValueRenderOption("UNFORMATTED_VALUE")
                .execute()

            response.getValues().orEmpty().mapNotNull { row -> parseMovimientoRow(row) }
        }
    }

    /**
     * Inserta filas en Movimientos usando range = "Movimientos" (solo el nombre de la hoja)
     * y valueInputOption = "RAW", enviando 14 columnas (A a N) con montos numéricos.
     */
    suspend fun appendMovimientos(spreadsheetId: String, movimientos: List<Movimiento>) {
        if (movimientos.isEmpty()) return
        val sheets = apiExecutor.sheets()
        val rows: List<List<Any>> = movimientos.map { movimientoToSheetRow(it) }
        apiExecutor.executeApi {
            val body = ValueRange().setValues(rows)
            sheets.spreadsheets().values()
                .append(spreadsheetId, Constants.SHEET_MOVIMIENTOS, body)
                .setValueInputOption("RAW")
                .execute()
        }
        bumpDataVersion()
    }

    /**
     * Actualiza una fila existente en Movimientos localizándola en vivo por ID_UUID (columna A).
     */
    suspend fun updateMovimiento(spreadsheetId: String, movimiento: Movimiento) {
        val sheets = apiExecutor.sheets()
        apiExecutor.executeApi {
            val rowNumber = findMovimientoRowNumber(sheets, spreadsheetId, movimiento.idUuid)
            val body = ValueRange().setValues(listOf(movimientoToSheetRow(movimiento)))
            sheets.spreadsheets().values()
                .update(
                    spreadsheetId,
                    "${Constants.SHEET_MOVIMIENTOS}!A$rowNumber:N$rowNumber",
                    body
                )
                .setValueInputOption("RAW")
                .execute()
        }
        bumpDataVersion()
    }

    /**
     * Elimina físicamente la fila de un movimiento en la hoja Movimientos localizándola por ID_UUID.
     */
    suspend fun deleteMovimiento(spreadsheetId: String, idUuid: String) {
        val sheets = apiExecutor.sheets()
        apiExecutor.executeApi {
            val rowNumber = findMovimientoRowNumber(sheets, spreadsheetId, idUuid)
            apiExecutor.deleteRows(
                sheets = sheets,
                spreadsheetId = spreadsheetId,
                sheetTitle = Constants.SHEET_MOVIMIENTOS,
                rowNumbers1Based = listOf(rowNumber)
            )
        }
        bumpDataVersion()
    }

    /**
     * Completa en lote la columna L (Detalle_Reparto) de Movimientos para los UUID indicados.
     */
    suspend fun updateDetalleRepartoByUuids(
        spreadsheetId: String,
        detalleJsonByUuid: Map<String, String>
    ): Int {
        if (detalleJsonByUuid.isEmpty()) return 0
        val normalizedTargets = detalleJsonByUuid.entries.associate { (uuid, json) ->
            uuid.trim().lowercase(Locale.ROOT) to json
        }
        val sheets = apiExecutor.sheets()
        val updatedCount = apiExecutor.executeApi {
            val response = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:A")
                .execute()
            val rows = response.getValues().orEmpty()
            val updates = mutableListOf<ValueRange>()
            rows.forEachIndexed { index, row ->
                val uuid = row.getOrNull(0)?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val json = normalizedTargets[uuid] ?: return@forEachIndexed
                val rowNumber = index + 2
                updates.add(
                    ValueRange()
                        .setRange("${Constants.SHEET_MOVIMIENTOS}!L$rowNumber")
                        .setValues(listOf(listOf(json)))
                )
            }
            if (updates.isEmpty()) return@executeApi 0
            updates.chunked(500).forEach { chunk ->
                val request = BatchUpdateValuesRequest()
                    .setValueInputOption("RAW")
                    .setData(chunk)
                sheets.spreadsheets().values().batchUpdate(spreadsheetId, request).execute()
            }
            updates.size
        }
        if (updatedCount > 0) bumpDataVersion()
        return updatedCount
    }

    private fun findMovimientoRowNumber(
        sheets: Sheets,
        spreadsheetId: String,
        idUuid: String
    ): Int {
        val response = sheets.spreadsheets().values()
            .get(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:A")
            .execute()
        val rows = response.getValues().orEmpty()
        val index = rows.indexOfFirst { row ->
            row.getOrNull(0)?.toString()?.trim().equals(idUuid.trim(), ignoreCase = true)
        }
        if (index < 0) {
            throw IllegalStateException("El registro ya no existe en la planilla.")
        }
        return index + 2
    }

    private fun readColumnAUuids(
        sheets: Sheets,
        spreadsheetId: String,
        sheetTitle: String
    ): Set<String> = sheets.spreadsheets().values()
        .get(spreadsheetId, "$sheetTitle!A2:A")
        .execute()
        .getValues()
        .orEmpty()
        .mapNotNull { row ->
            row.getOrNull(0)?.toString()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        }
        .toSet()

    /**
     * Archiva movimientos de años cerrados en [targetSheetTitle] mediante un protocolo idempotente
     * de 5 pasos: preparar pestaña, copiar filas faltantes, verificar existencia en destino,
     * eliminar filas por UUID en vivo desde Movimientos y recalcular Liquidación.
     */
    suspend fun archiveMovimientosToHistorySheet(
        spreadsheetId: String,
        targetSheetTitle: String,
        movimientosToArchive: List<Movimiento>,
        fetchIntegrantes: suspend () -> List<Integrante>,
        onProgress: (ArchiveProgressStep) -> Unit = {}
    ): ArchiveExecutionResult {
        require(ArchiveHistoryPlanner.HISTORICO_TITLE_REGEX.matches(targetSheetTitle)) {
            "Nombre de pestaña histórica inválido: $targetSheetTitle"
        }
        require(movimientosToArchive.isNotEmpty()) {
            "No hay movimientos seleccionados para archivar."
        }
        require(movimientosToArchive.all { it.idUuid.isNotBlank() }) {
            "Todos los movimientos a archivar deben tener ID_UUID válido."
        }

        val targetUuidsNormalized = withContext(defaultDispatcher) {
            movimientosToArchive
                .map { it.idUuid.trim().lowercase(Locale.ROOT) }
                .toSet()
        }
        val sheets = apiExecutor.sheets(Constants.HTTP_SHEETS_ARCHIVE_READ_TIMEOUT_MS)

        // Paso 1: asegurar existencia y encabezados de la pestaña histórica
        onProgress(ArchiveProgressStep.PREPARING_SHEET)
        apiExecutor.executeApi {
            apiExecutor.ensureSheetWithHeaders(
                sheets = sheets,
                spreadsheetId = spreadsheetId,
                sheetTitle = targetSheetTitle,
                expectedHeaders = Constants.MOVIMIENTOS_HEADERS
            )
        }

        // Paso 2: copiar únicamente filas que aún no existan en destino
        onProgress(ArchiveProgressStep.COPYING_ROWS)
        val (archivedCount, skippedCount) = apiExecutor.executeApi {
            val existingArchiveUuids = readColumnAUuids(sheets, spreadsheetId, targetSheetTitle)
            val toAppend = filterMovimientosNotInArchive(
                movimientos = movimientosToArchive,
                existingArchiveUuidsNormalized = existingArchiveUuids
            )
            toAppend.chunked(Constants.ARCHIVE_APPEND_CHUNK_SIZE).forEach { chunk ->
                val body = ValueRange().setValues(chunk.map { movimientoToSheetRow(it) })
                sheets.spreadsheets().values()
                    .append(spreadsheetId, targetSheetTitle, body)
                    .setValueInputOption("RAW")
                    .execute()
            }
            val skipped = targetUuidsNormalized.size - toAppend.size
            toAppend.size to skipped
        }

        // Paso 3: verificar que todos los UUID estén en destino antes de borrar en origen
        onProgress(ArchiveProgressStep.VERIFYING_ARCHIVE)
        apiExecutor.executeApi {
            val verifiedArchiveUuids = readColumnAUuids(sheets, spreadsheetId, targetSheetTitle)
            val missing = targetUuidsNormalized - verifiedArchiveUuids
            if (missing.isNotEmpty()) {
                throw IllegalStateException(
                    "No se pudo confirmar que todas las filas se copiaron en " +
                        "$targetSheetTitle. No se modificó Movimientos; intenta nuevamente."
                )
            }
        }

        // Paso 4: ubicar filas en vivo por UUID y borrar en orden descendente
        onProgress(ArchiveProgressStep.CLEANING_SOURCE)
        val deletedCount = apiExecutor.executeApi {
            val sourceColA = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:A")
                .execute()
                .getValues()
                .orEmpty()
            val rowNumbersToDelete = findRowNumbersByUuids(sourceColA, targetUuidsNormalized)
            check(rowNumbersToDelete.all { it >= 2 }) {
                "Se detectó una fila inválida al limpiar Movimientos."
            }
            if (rowNumbersToDelete.isNotEmpty()) {
                apiExecutor.deleteRows(
                    sheets = sheets,
                    spreadsheetId = spreadsheetId,
                    sheetTitle = Constants.SHEET_MOVIMIENTOS,
                    rowNumbers1Based = rowNumbersToDelete
                )
            }
            rowNumbersToDelete.size
        }
        if (deletedCount > 0) bumpDataVersion()

        // Paso 5: recalcular y sobrescribir Liquidacion con el mismo cliente de 60s
        onProgress(ArchiveProgressStep.UPDATING_LIQUIDACION)
        val remainingMovimientos = apiExecutor.executeApi {
            val response = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:N")
                .setValueRenderOption("UNFORMATTED_VALUE")
                .execute()
            response.getValues().orEmpty().mapNotNull { row -> parseMovimientoRow(row) }
        }
        val integrantes = fetchIntegrantes()
        val rowsA2ToD30 = withContext(defaultDispatcher) {
            val liquidacionData = LiquidacionCalculator.calcular(
                integrantes = integrantes,
                movimientos = remainingMovimientos
            )
            LiquidacionCalculator.buildSheetRowsA2ToD30(liquidacionData)
        }
        apiExecutor.executeApi {
            val body = ValueRange().setValues(rowsA2ToD30)
            sheets.spreadsheets().values()
                .update(spreadsheetId, "${Constants.SHEET_LIQUIDACION}!A2:D30", body)
                .setValueInputOption("RAW")
                .execute()
        }
        bumpDataVersion()

        return ArchiveExecutionResult(
            targetSheetTitle = targetSheetTitle,
            archivedCount = archivedCount,
            skippedAlreadyArchivedCount = skippedCount,
            deletedFromSourceCount = deletedCount,
            remainingCount = remainingMovimientos.size
        )
    }

    suspend fun getLiquidacion(spreadsheetId: String): LiquidacionData {
        val sheets = apiExecutor.sheets()
        return apiExecutor.executeApi {
            val response = sheets.spreadsheets().values()
                .get(spreadsheetId, "${Constants.SHEET_LIQUIDACION}!A2:D30")
                .setValueRenderOption("UNFORMATTED_VALUE")
                .execute()

            parseLiquidacionRows(response.getValues().orEmpty())
        }
    }

    /**
     * Sobrescribe Liquidacion!A2:D30 en una sola llamada RAW con exactamente 29 filas
     * (las celdas sobrantes vienen rellenas con ""), evitando dejar la hoja vacía si falla.
     */
    suspend fun overwriteLiquidacion(spreadsheetId: String, rowsA2ToD30: List<List<Any>>) {
        val sheets = apiExecutor.sheets()
        val range = "${Constants.SHEET_LIQUIDACION}!A2:D30"
        apiExecutor.executeApi {
            val body = ValueRange().setValues(rowsA2ToD30)
            sheets.spreadsheets().values()
                .update(spreadsheetId, range, body)
                .setValueInputOption("RAW")
                .execute()
        }
        bumpDataVersion()
    }

    companion object {
        internal fun sanitizeForUserEntered(value: String): String =
            SheetsRowMapper.sanitizeForUserEntered(value)

        internal fun movimientoToSheetRow(m: Movimiento): List<Any> =
            SheetsRowMapper.movimientoToSheetRow(m)

        internal fun parseLiquidacionRows(rows: List<List<Any>>): LiquidacionData =
            SheetsRowMapper.parseLiquidacionRows(rows)

        internal fun parsePresupuestoRow(rowNumber: Int, row: List<Any>): PresupuestoItem? =
            SheetsRowMapper.parsePresupuestoRow(rowNumber, row)

        internal fun parseMovimientoRow(row: List<Any>): Movimiento? =
            SheetsRowMapper.parseMovimientoRow(row)

        internal fun parseSheetDateToIso(cell: Any?): String =
            SheetsRowMapper.parseSheetDateToIso(cell)

        internal fun parseSheetMesAnio(cell: Any?, fallbackFechaIso: String = ""): String =
            SheetsRowMapper.parseSheetMesAnio(cell, fallbackFechaIso)

        internal fun parseCellToDouble(cell: Any?): Double = SheetsRowMapper.parseCellToDouble(cell)

        internal fun formulaArgSeparatorForLocale(sheetsLocale: String?): String =
            SheetsRowMapper.formulaArgSeparatorForLocale(sheetsLocale)

        internal fun buildPresupuestoGastoFormula(argSeparator: String = ","): String =
            SheetsRowMapper.buildPresupuestoGastoFormula(argSeparator)

        internal fun buildPresupuestoDisponibleFormula(argSeparator: String = ","): String =
            SheetsRowMapper.buildPresupuestoDisponibleFormula(argSeparator)

        internal fun buildPresupuestoPorcentajeFormula(argSeparator: String = ","): String =
            SheetsRowMapper.buildPresupuestoPorcentajeFormula(argSeparator)

        internal fun buildPresupuestoCategoryRows(
            mesReferencia: String,
            updatedAt: String,
            categories: List<String> = Constants.DEFAULT_CATEGORIES,
            argSeparator: String = ","
        ): List<List<Any>> = SheetsRowMapper.buildPresupuestoCategoryRows(
            mesReferencia = mesReferencia,
            updatedAt = updatedAt,
            categories = categories,
            argSeparator = argSeparator
        )

        internal fun findPresupuestoRowsNeedingFormulaRepair(
            unformattedRowsA1ToG: List<List<Any>>,
            columnDFormulas: List<List<Any>>
        ): List<Int> = SheetsRowMapper.findPresupuestoRowsNeedingFormulaRepair(
            unformattedRowsA1ToG,
            columnDFormulas
        )

        internal fun findCategoryRenameRowNumbers(
            rowsE2ToN: List<List<Any>>,
            oldName: String,
            tipoMovimiento: TipoMovimiento
        ): List<Int> = SheetsRowMapper.findCategoryRenameRowNumbers(
            rowsE2ToN,
            oldName,
            tipoMovimiento
        )

        internal fun findRowNumbersByUuids(
            columnARows: List<List<Any>>,
            targetUuidsNormalized: Set<String>
        ): List<Int> = SheetsRowMapper.findRowNumbersByUuids(columnARows, targetUuidsNormalized)

        internal fun filterMovimientosNotInArchive(
            movimientos: List<Movimiento>,
            existingArchiveUuidsNormalized: Set<String>
        ): List<Movimiento> = SheetsRowMapper.filterMovimientosNotInArchive(
            movimientos,
            existingArchiveUuidsNormalized
        )
    }
}
