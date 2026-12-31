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
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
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
                    sheets.appendValues(
                        spreadsheetId = spreadsheetId,
                        range = Constants.SHEET_PRESUPUESTO,
                        values = row,
                        valueInputOption = "USER_ENTERED"
                    )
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
                    sheets.batchUpdateValues(
                        spreadsheetId = spreadsheetId,
                        valueInputOption = "RAW",
                        data = listOf(
                            "${Constants.SHEET_PRESUPUESTO}!A${matching.rowNumber}" to
                                listOf(listOf(cleanTo)),
                            "${Constants.SHEET_PRESUPUESTO}!G${matching.rowNumber}" to
                                listOf(listOf(nowUtc))
                        )
                    )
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
            val rows = sheets.getValues(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!E2:N")

            val matchingRows = findCategoryRenameRowNumbers(rows, oldName, tipoMovimiento)
            val updates = matchingRows.map { sheetRow ->
                "${Constants.SHEET_MOVIMIENTOS}!E$sheetRow" to listOf(listOf<Any>(newName))
            }
            if (updates.isNotEmpty()) {
                updates.chunked(500).forEach { chunk ->
                    sheets.batchUpdateValues(
                        spreadsheetId = spreadsheetId,
                        valueInputOption = "RAW",
                        data = chunk
                    )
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
            var rows = sheets.getValues(
                spreadsheetId = spreadsheetId,
                range = "${Constants.SHEET_PRESUPUESTO}!A1:G",
                valueRenderOption = "UNFORMATTED_VALUE"
            )

            if (repairPresupuestoFormulasIfNeeded(sheets, spreadsheetId, rows)) {
                rows = sheets.getValues(
                    spreadsheetId = spreadsheetId,
                    range = "${Constants.SHEET_PRESUPUESTO}!A1:G",
                    valueRenderOption = "UNFORMATTED_VALUE"
                )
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
            sheets.appendValues(
                spreadsheetId = spreadsheetId,
                range = Constants.SHEET_PRESUPUESTO,
                values = rows,
                valueInputOption = "USER_ENTERED"
            )

            cleanupDuplicatePresupuestoRows(sheets, spreadsheetId, currentMonth)
        }
        bumpDataVersion()
    }

    private suspend fun resolveFormulaArgSeparator(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String
    ): String {
        spreadsheetArgSeparators[spreadsheetId]?.let { return it }
        val locale = try {
            sheets.getSpreadsheet(spreadsheetId = spreadsheetId, fields = "properties.locale")
                .properties
                ?.locale
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpStatusException) {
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
    private suspend fun repairPresupuestoFormulasIfNeeded(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String,
        unformattedRowsA1ToG: List<List<Any>>
    ): Boolean {
        if (spreadsheetId in upgradedPresupuestoSheets) return false
        val formulaRows = sheets.getValues(
            spreadsheetId = spreadsheetId,
            range = "${Constants.SHEET_PRESUPUESTO}!D2:D",
            valueRenderOption = "FORMULA"
        )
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
                "${Constants.SHEET_PRESUPUESTO}!D$rowNumber:F$rowNumber" to
                    listOf(repairedFormulas)
            }
            updates.chunked(500).forEach { chunk ->
                sheets.batchUpdateValues(
                    spreadsheetId = spreadsheetId,
                    valueInputOption = "USER_ENTERED",
                    data = chunk
                )
            }
        }
        upgradedPresupuestoSheets.add(spreadsheetId)
        return rowsToRepair.isNotEmpty()
    }

    private suspend fun cleanupDuplicatePresupuestoRows(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String,
        targetMonth: String
    ) {
        val allRows = sheets.getValues(
            spreadsheetId = spreadsheetId,
            range = "${Constants.SHEET_PRESUPUESTO}!A1:G",
            valueRenderOption = "UNFORMATTED_VALUE"
        )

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
        val updates = mutableListOf<Pair<String, List<List<Any>>>>()

        for (item in currentItems) {
            val prev = prevByCategory[item.categoria.trim().lowercase(Locale.ROOT)] ?: continue
            if (prev.presupuestoMensualClp > 0L) {
                updates.add(
                    "${Constants.SHEET_PRESUPUESTO}!B${item.rowNumber}" to
                        listOf(listOf(prev.presupuestoMensualClp))
                )
                updates.add(
                    "${Constants.SHEET_PRESUPUESTO}!G${item.rowNumber}" to
                        listOf(listOf(nowUtc))
                )
            }
        }
        if (updates.isEmpty()) return

        val sheets = apiExecutor.sheets()
        apiExecutor.executeApi {
            sheets.batchUpdateValues(
                spreadsheetId = spreadsheetId,
                valueInputOption = "RAW",
                data = updates
            )
        }
        bumpDataVersion()
    }

    suspend fun getPresupuestoRow(spreadsheetId: String, rowNumber: Int): PresupuestoItem? {
        val sheets = apiExecutor.sheets()
        return apiExecutor.executeApi {
            val row = sheets.getValues(
                spreadsheetId = spreadsheetId,
                range = "${Constants.SHEET_PRESUPUESTO}!A$rowNumber:G$rowNumber",
                valueRenderOption = "UNFORMATTED_VALUE"
            ).firstOrNull() ?: return@executeApi null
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
            sheets.batchUpdateValues(
                spreadsheetId = spreadsheetId,
                valueInputOption = "RAW",
                data = listOf(
                    "${Constants.SHEET_PRESUPUESTO}!B$rowNumber" to listOf(listOf(newAmountClp)),
                    "${Constants.SHEET_PRESUPUESTO}!G$rowNumber" to listOf(listOf(nowUtc))
                )
            )
        }
        bumpDataVersion()
        return nowUtc
    }

    suspend fun getMovimientos(spreadsheetId: String): List<Movimiento> {
        val sheets = apiExecutor.sheets()
        return apiExecutor.executeApi {
            val rows = sheets.getValues(
                spreadsheetId = spreadsheetId,
                range = "${Constants.SHEET_MOVIMIENTOS}!A2:N",
                valueRenderOption = "UNFORMATTED_VALUE"
            )
            rows.mapNotNull { row -> parseMovimientoRow(row) }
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
            sheets.appendValues(
                spreadsheetId = spreadsheetId,
                range = Constants.SHEET_MOVIMIENTOS,
                values = rows,
                valueInputOption = "RAW"
            )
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
            sheets.updateValues(
                spreadsheetId = spreadsheetId,
                range = "${Constants.SHEET_MOVIMIENTOS}!A$rowNumber:N$rowNumber",
                values = listOf(movimientoToSheetRow(movimiento)),
                valueInputOption = "RAW"
            )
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
            val rows = sheets.getValues(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:A")
            val updates = mutableListOf<Pair<String, List<List<Any>>>>()
            rows.forEachIndexed { index, row ->
                val uuid = row.getOrNull(0)?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val json = normalizedTargets[uuid] ?: return@forEachIndexed
                val rowNumber = index + 2
                updates.add("${Constants.SHEET_MOVIMIENTOS}!L$rowNumber" to listOf(listOf(json)))
            }
            if (updates.isEmpty()) return@executeApi 0
            updates.chunked(500).forEach { chunk ->
                sheets.batchUpdateValues(
                    spreadsheetId = spreadsheetId,
                    valueInputOption = "RAW",
                    data = chunk
                )
            }
            updates.size
        }
        if (updatedCount > 0) bumpDataVersion()
        return updatedCount
    }

    private suspend fun findMovimientoRowNumber(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String,
        idUuid: String
    ): Int {
        val rows = sheets.getValues(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:A")
        val index = rows.indexOfFirst { row ->
            row.getOrNull(0)?.toString()?.trim().equals(idUuid.trim(), ignoreCase = true)
        }
        if (index < 0) {
            throw MovimientoNotFoundException()
        }
        return index + 2
    }

    private suspend fun readColumnAUuids(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String,
        sheetTitle: String
    ): Set<String> = sheets.getValues(spreadsheetId, "$sheetTitle!A2:A")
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
                sheets.appendValues(
                    spreadsheetId = spreadsheetId,
                    range = targetSheetTitle,
                    values = chunk.map { movimientoToSheetRow(it) },
                    valueInputOption = "RAW"
                )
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
                error(
                    "No se pudo confirmar que todas las filas se copiaron en " +
                        "$targetSheetTitle. No se modificó Movimientos; intenta nuevamente."
                )
            }
        }

        // Paso 4: ubicar filas en vivo por UUID y borrar en orden descendente
        onProgress(ArchiveProgressStep.CLEANING_SOURCE)
        val deletedCount = apiExecutor.executeApi {
            val sourceColA = sheets.getValues(spreadsheetId, "${Constants.SHEET_MOVIMIENTOS}!A2:A")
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
            val rows = sheets.getValues(
                spreadsheetId = spreadsheetId,
                range = "${Constants.SHEET_MOVIMIENTOS}!A2:N",
                valueRenderOption = "UNFORMATTED_VALUE"
            )
            rows.mapNotNull { row -> parseMovimientoRow(row) }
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
            sheets.updateValues(
                spreadsheetId = spreadsheetId,
                range = "${Constants.SHEET_LIQUIDACION}!A2:D30",
                values = rowsA2ToD30,
                valueInputOption = "RAW"
            )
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
            val rows = sheets.getValues(
                spreadsheetId = spreadsheetId,
                range = "${Constants.SHEET_LIQUIDACION}!A2:D30",
                valueRenderOption = "UNFORMATTED_VALUE"
            )
            parseLiquidacionRows(rows)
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
            sheets.updateValues(
                spreadsheetId = spreadsheetId,
                range = range,
                values = rowsA2ToD30,
                valueInputOption = "RAW"
            )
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
