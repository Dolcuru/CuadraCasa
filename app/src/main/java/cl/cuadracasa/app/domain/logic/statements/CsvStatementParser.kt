package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Parser flexible para archivos CSV/TSV:
 * 1. Formato nativo CuadraCasa (14 columnas A..N, ej. exportaciones o lote consolidado).
 * 2. Formato genérico de cualquier banco (detecta delimitador `,`, `;` o `\t` y columnas
 *    Fecha, Descripción/Detalle/Glosa y Cargo/Abono o Monto).
 */
object CsvStatementParser : BankStatementParser {

    override val bankName: String = "CSV / Otros bancos"

    private val ISO_DATE_REGEX = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})""")
    private val DMY_DATE_REGEX = Regex("""^(\d{1,2})[-/](\d{1,2})[-/](\d{2,4})""")

    override fun supports(fileName: String, text: String): Boolean {
        val lower = fileName.lowercase(Locale.ROOT)
        if (lower.endsWith(".csv") || lower.endsWith(".tsv") || lower.endsWith(".txt")) {
            return true
        }
        val firstNonBlank = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return false
        return firstNonBlank.count { it == ',' || it == ';' || it == '\t' } >= 2
    }

    override fun parse(
        fileName: String,
        text: String,
        availableExpenseCategories: List<String>,
        availableIncomeCategories: List<String>
    ): StatementParseResult {
        val cleanText = text.removePrefix("\uFEFF")
        val rawLines = cleanText.lines().filter { it.isNotBlank() }
        if (rawLines.isEmpty()) {
            return StatementParseResult(
                bankName = bankName,
                sourceKind = StatementSourceKind.CSV_GENERICO,
                movements = emptyList(),
                warnings = listOf("El archivo \"$fileName\" está vacío.")
            )
        }

        val delimiter = detectDelimiter(rawLines)
        val rows = rawLines.map { splitCsvLine(it, delimiter) }
        val header = rows.first().map { it.trim().lowercase(Locale.ROOT) }

        return when {
            isCuadraCasaHeader(header) -> parseCuadraCasaCsv(
                fileName = fileName,
                dataRows = rows.drop(1),
                expenseCategories = availableExpenseCategories,
                incomeCategories = availableIncomeCategories
            )

            isCuadraCasaExportHeader(header) -> parseCuadraCasaExportCsv(
                fileName = fileName,
                header = header,
                dataRows = rows.drop(1),
                expenseCategories = availableExpenseCategories,
                incomeCategories = availableIncomeCategories
            )

            else -> parseGenericBankCsv(
                fileName = fileName,
                rows = rows,
                expenseCategories = availableExpenseCategories,
                incomeCategories = availableIncomeCategories
            )
        }
    }

    private fun isCuadraCasaHeader(header: List<String>): Boolean = header.size >= 10 &&
        header[0] == "id_uuid" &&
        header[1] == "fecha" &&
        header.any { it == "monto_clp" }

    private fun isCuadraCasaExportHeader(header: List<String>): Boolean = header.size >= 11 &&
        header[0] == "fecha" &&
        header.any { it == "tipo" } &&
        header.any { it == "monto clp" }

    private fun parseCuadraCasaCsv(
        fileName: String,
        dataRows: List<List<String>>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult = parseCuadraCasaRows(
        fileName = fileName,
        dataRows = dataRows,
        columns = CuadraCasaCsvColumns(
            uuidCol = 0,
            dateCol = 1,
            catCol = 4,
            descCol = 5,
            montoCol = 9,
            tipoCol = 13,
            minColumns = 10
        ),
        expenseCategories = expenseCategories,
        incomeCategories = incomeCategories
    )

    private fun parseCuadraCasaExportCsv(
        fileName: String,
        header: List<String>,
        dataRows: List<List<String>>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult = parseCuadraCasaRows(
        fileName = fileName,
        dataRows = dataRows,
        columns = CuadraCasaCsvColumns(
            uuidCol = -1,
            dateCol = header.indexOf("fecha"),
            catCol = header.indexOfFirst { it == "categoría" || it == "categoria" },
            descCol = header.indexOfFirst { it == "descripción" || it == "descripcion" },
            montoCol = header.indexOf("monto clp"),
            tipoCol = header.indexOf("tipo"),
            minColumns = 1
        ),
        expenseCategories = expenseCategories,
        incomeCategories = incomeCategories
    )

    private data class CuadraCasaCsvColumns(
        val uuidCol: Int,
        val dateCol: Int,
        val catCol: Int,
        val descCol: Int,
        val montoCol: Int,
        val tipoCol: Int,
        val minColumns: Int
    )

    private data class CuadraCasaCsvContext(
        val fileName: String,
        val columns: CuadraCasaCsvColumns,
        val expenseCategories: List<String>,
        val incomeCategories: List<String>,
        val seenSeeds: MutableMap<String, Int> = HashMap()
    )

    private fun parseCuadraCasaRows(
        fileName: String,
        dataRows: List<List<String>>,
        columns: CuadraCasaCsvColumns,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult {
        val movements = mutableListOf<ParsedStatementMovement>()
        val skipped = mutableListOf<SkippedStatementLine>()
        val context = CuadraCasaCsvContext(
            fileName = fileName,
            columns = columns,
            expenseCategories = expenseCategories,
            incomeCategories = incomeCategories
        )
        for (row in dataRows) {
            if (row.size < columns.minColumns) continue
            parseSingleCuadraCasaRow(
                row = row,
                context = context,
                movements = movements,
                skipped = skipped
            )
        }
        return StatementParseResult(
            bankName = "CuadraCasa CSV",
            sourceKind = StatementSourceKind.CSV_CUADRACASA,
            movements = movements,
            skipped = skipped
        )
    }

    private fun parseSingleCuadraCasaRow(
        row: List<String>,
        context: CuadraCasaCsvContext,
        movements: MutableList<ParsedStatementMovement>,
        skipped: MutableList<SkippedStatementLine>
    ) {
        val columns = context.columns
        val fechaIso = parseFlexibleDate(row.cellAt(columns.dateCol)) ?: return
        val desc = StatementCategorizer.cleanDescription(row.cellAt(columns.descCol))
        val monto = parseAmountClp(row.cellAt(columns.montoCol))?.let(::abs) ?: return
        if (monto <= 0L || desc.isBlank()) return

        val parsedTipo = TipoMovimiento.fromSheetValue(row.cellAt(columns.tipoCol).trim())
        if (parsedTipo == TipoMovimiento.TRANSFERENCIA) {
            skipped.add(
                SkippedStatementLine(
                    fileName = context.fileName,
                    detail = "$fechaIso · $desc ($monto)",
                    reason = "Transferencia interna omitida"
                )
            )
            return
        }
        val tipo = if (parsedTipo == TipoMovimiento.INGRESO) {
            TipoMovimiento.INGRESO
        } else {
            TipoMovimiento.GASTO
        }
        val rawCat = row.cellAt(columns.catCol).trim()
        val category = rawCat.ifBlank {
            StatementCategorizer.categorize(
                description = desc,
                tipo = tipo,
                availableExpenseCategories = context.expenseCategories,
                availableIncomeCategories = context.incomeCategories
            )
        }
        val uuid = row.cellAt(columns.uuidCol).trim().ifBlank {
            StatementIdGenerator.nextDeterministicUuid(
                "CSV_CC|$fechaIso|${tipo.sheetValue}|$monto|${desc.take(30)}",
                context.seenSeeds
            )
        }
        movements.add(
            ParsedStatementMovement(
                idUuid = uuid,
                fechaIso = fechaIso,
                descripcion = desc,
                montoClp = monto,
                tipoMovimiento = tipo,
                categoria = category,
                sourceLabel = "CSV CuadraCasa",
                sourceFileName = context.fileName
            )
        )
    }

    private fun List<String>.cellAt(index: Int): String =
        if (index >= 0) getOrNull(index).orEmpty() else ""

    private val GENERIC_HEADER_HINTS = listOf(
        "descrip",
        "detalle",
        "glosa",
        "movimiento",
        "comercio",
        "cargo",
        "monto"
    )
    private val DESC_COL_TOKENS = listOf(
        "descrip",
        "detalle",
        "glosa",
        "movimiento",
        "comercio",
        "concepto"
    )
    private val CARGO_COL_TOKENS = listOf("cargo", "debito", "débito", "egreso", "giro")
    private val ABONO_COL_TOKENS = listOf(
        "abono",
        "credito",
        "crédito",
        "ingreso",
        "deposito",
        "depósito"
    )
    private val MONTO_CLP_TOKENS = listOf("monto clp", "monto_clp")
    private val MONTO_COL_TOKENS = listOf("monto", "importe", "valor")

    private data class GenericCsvColumns(
        val dateCol: Int,
        val descCol: Int,
        val cargoCol: Int,
        val abonoCol: Int,
        val montoCol: Int
    ) {
        val isValid: Boolean
            get() = dateCol >= 0 && descCol >= 0 &&
                (cargoCol >= 0 || abonoCol >= 0 || montoCol >= 0)
    }

    private data class GenericCsvContext(
        val fileName: String,
        val columns: GenericCsvColumns,
        val expenseCategories: List<String>,
        val incomeCategories: List<String>,
        val movements: MutableList<ParsedStatementMovement> = mutableListOf(),
        val skipped: MutableList<SkippedStatementLine> = mutableListOf(),
        val seenSeeds: MutableMap<String, Int> = HashMap()
    )

    private fun parseGenericBankCsv(
        fileName: String,
        rows: List<List<String>>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult {
        val headerIdx = rows.indexOfFirst { cols ->
            val joined = cols.joinToString(" ") { it.lowercase(Locale.ROOT) }
            "fecha" in joined && GENERIC_HEADER_HINTS.any { it in joined }
        }
        if (headerIdx < 0) {
            return genericCsvWarning(
                "No se reconocieron encabezados de Fecha/Descripción/Monto en \"$fileName\"."
            )
        }

        val columns = resolveGenericCsvColumns(rows[headerIdx])
        if (!columns.isValid) {
            return genericCsvWarning(
                "Faltan columnas mínimas (Fecha, Descripción y Monto o Cargo/Abono) en " +
                    "\"$fileName\"."
            )
        }

        val context = GenericCsvContext(
            fileName = fileName,
            columns = columns,
            expenseCategories = expenseCategories,
            incomeCategories = incomeCategories
        )
        rows.drop(headerIdx + 1).forEach { row -> parseGenericCsvRow(row, context) }

        return StatementParseResult(
            bankName = bankName,
            sourceKind = StatementSourceKind.CSV_GENERICO,
            movements = context.movements,
            skipped = context.skipped
        )
    }

    private fun genericCsvWarning(warning: String): StatementParseResult = StatementParseResult(
        bankName = bankName,
        sourceKind = StatementSourceKind.CSV_GENERICO,
        movements = emptyList(),
        warnings = listOf(warning)
    )

    private fun resolveGenericCsvColumns(rawHeader: List<String>): GenericCsvColumns {
        val headers = rawHeader.map { it.trim().lowercase(Locale.ROOT) }
        val usedCols = HashSet<Int>()
        val dateCol = claimHeaderIndex(headers, usedCols, listOf("fecha"))
        val descCol = claimHeaderIndex(headers, usedCols, DESC_COL_TOKENS)
        val cargoCol = claimHeaderIndex(headers, usedCols, CARGO_COL_TOKENS)
        val abonoCol = claimHeaderIndex(headers, usedCols, ABONO_COL_TOKENS)
        val montoCol = headers.indices.firstOrNull { i ->
            i !in usedCols && MONTO_CLP_TOKENS.any { it in headers[i] }
        } ?: headers.indices.firstOrNull { i ->
            i !in usedCols && MONTO_COL_TOKENS.any { it in headers[i] }
        } ?: -1
        return GenericCsvColumns(dateCol, descCol, cargoCol, abonoCol, montoCol)
    }

    private fun claimHeaderIndex(
        headers: List<String>,
        usedCols: MutableSet<Int>,
        tokens: List<String>
    ): Int {
        val found = headers.indices.firstOrNull { i ->
            i !in usedCols && tokens.any { token -> token in headers[i] }
        } ?: return -1
        usedCols.add(found)
        return found
    }

    private fun parseGenericCsvRow(row: List<String>, context: GenericCsvContext) {
        val fechaIso = parseFlexibleDate(row.getOrNull(context.columns.dateCol).orEmpty()) ?: return
        val desc = StatementCategorizer.cleanDescription(
            row.getOrNull(context.columns.descCol).orEmpty()
        )
        if (desc.isBlank()) return
        val (tipo, amount) = resolveGenericRowAmount(row, context.columns) ?: return

        val exclusion = StatementCategorizer.exclusionReasonForCartola(desc)
        if (exclusion != null) {
            context.skipped.add(
                SkippedStatementLine(
                    fileName = context.fileName,
                    detail = "$fechaIso · $desc ($amount)",
                    reason = exclusion
                )
            )
            return
        }

        val category = StatementCategorizer.categorize(
            description = desc,
            tipo = tipo,
            availableExpenseCategories = context.expenseCategories,
            availableIncomeCategories = context.incomeCategories
        )
        val uuid = StatementIdGenerator.nextDeterministicUuid(
            "CSV_GEN|$fechaIso|${tipo.sheetValue}|$amount|${desc.take(30)}",
            context.seenSeeds
        )
        context.movements.add(
            ParsedStatementMovement(
                idUuid = uuid,
                fechaIso = fechaIso,
                descripcion = desc,
                montoClp = amount,
                tipoMovimiento = tipo,
                categoria = category,
                sourceLabel = "CSV bancario",
                sourceFileName = context.fileName
            )
        )
    }

    private fun resolveGenericRowAmount(
        row: List<String>,
        columns: GenericCsvColumns
    ): Pair<TipoMovimiento, Long>? {
        if (columns.cargoCol >= 0 || columns.abonoCol >= 0) {
            val cargo = columns.cargoCol.takeIf { it >= 0 }
                ?.let { parseAmountClp(row.getOrNull(it).orEmpty()) }
                ?.let(::abs) ?: 0L
            val abono = columns.abonoCol.takeIf { it >= 0 }
                ?.let { parseAmountClp(row.getOrNull(it).orEmpty()) }
                ?.let(::abs) ?: 0L
            return when {
                cargo > 0L -> TipoMovimiento.GASTO to cargo
                abono > 0L -> TipoMovimiento.INGRESO to abono
                else -> null
            }
        }
        val signed = parseAmountClp(row.getOrNull(columns.montoCol).orEmpty()) ?: return null
        return when {
            signed < 0L -> TipoMovimiento.GASTO to abs(signed)
            signed > 0L -> TipoMovimiento.INGRESO to signed
            else -> null
        }
    }

    private fun detectDelimiter(rawLines: List<String>): Char {
        val counts = intArrayOf(0, 0, 0) // tabs, semis, commas
        rawLines.take(20).forEach { countUnquotedDelimiters(it, counts) }
        val (tabs, semis, commas) = counts
        return when {
            tabs >= semis && tabs >= commas && tabs > 0 -> '\t'
            semis >= commas && semis > 0 -> ';'
            else -> ','
        }
    }

    private fun countUnquotedDelimiters(line: String, counts: IntArray) {
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (!inQuotes) {
                when (ch) {
                    '\t' -> counts[0]++
                    ';' -> counts[1]++
                    ',' -> counts[2]++
                }
            }
            i++
        }
    }

    internal fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }

                ch == delimiter && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }

                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    internal fun parseFlexibleDate(raw: String): String? {
        val clean = raw.trim().removePrefix("'").trim()
        val isoMatch = ISO_DATE_REGEX.find(clean)
        if (isoMatch != null) {
            return buildValidIsoDate(
                year = isoMatch.groupValues[1].toIntOrNull(),
                month = isoMatch.groupValues[2].toIntOrNull(),
                day = isoMatch.groupValues[3].toIntOrNull()
            )
        }
        val dmyMatch = DMY_DATE_REGEX.find(clean) ?: return null
        val rawYear = dmyMatch.groupValues[3].toIntOrNull()
        val normalizedYear = rawYear?.let { if (it < 100) it + 2000 else it }
        return buildValidIsoDate(
            year = normalizedYear,
            month = dmyMatch.groupValues[2].toIntOrNull(),
            day = dmyMatch.groupValues[1].toIntOrNull()
        )
    }

    private fun buildValidIsoDate(year: Int?, month: Int?, day: Int?): String? {
        if (year == null || month == null || day == null) return null
        return runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
    }

    internal fun parseAmountClp(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val isParenthesizedNegative = trimmed.startsWith("(") && trimmed.endsWith(")")
        val unwrapped = (
            if (isParenthesizedNegative) {
                trimmed.substring(1, trimmed.length - 1)
            } else {
                trimmed
            }
            )
            .replace("CLP", "", ignoreCase = true)
            .trim()
            .removePrefix("+")
            .trim()
        val parsed = ValidationUtils.parseNumber(unwrapped) ?: return null
        val rounded = parsed.roundToLong()
        return if (isParenthesizedNegative && rounded > 0L) -rounded else rounded
    }
}
