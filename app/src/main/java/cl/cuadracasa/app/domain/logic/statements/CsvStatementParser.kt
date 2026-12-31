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

    private val ISO_DATE_REGEX = Regex("^(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})")
    private val DMY_DATE_REGEX = Regex("^(\\d{1,2})[-/](\\d{1,2})[-/](\\d{2,4})")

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

    private fun parseGenericBankCsv(
        fileName: String,
        rows: List<List<String>>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult {
        val headerIdx = rows.indexOfFirst { cols ->
            val joined = cols.joinToString(" ") { it.lowercase(Locale.ROOT) }
            "fecha" in joined && (
                "descrip" in joined ||
                    "detalle" in joined ||
                    "glosa" in joined ||
                    "movimiento" in joined ||
                    "comercio" in joined ||
                    "cargo" in joined ||
                    "monto" in joined
                )
        }
        if (headerIdx < 0) {
            return StatementParseResult(
                bankName = bankName,
                sourceKind = StatementSourceKind.CSV_GENERICO,
                movements = emptyList(),
                warnings = listOf(
                    "No se reconocieron encabezados de Fecha/Descripción/Monto en \"$fileName\"."
                )
            )
        }

        val headers = rows[headerIdx].map { it.trim().lowercase(Locale.ROOT) }
        val usedCols = HashSet<Int>()
        val dateCol = headers.indexOfFirst { "fecha" in it }.also { if (it >= 0) usedCols.add(it) }
        val descCol = headers.indices.firstOrNull { i ->
            i !in usedCols && (
                "descrip" in headers[i] || "detalle" in headers[i] || "glosa" in headers[i] ||
                    "movimiento" in headers[i] || "comercio" in headers[i] ||
                    "concepto" in headers[i]
                )
        }?.also { usedCols.add(it) } ?: -1
        val cargoCol = headers.indices.firstOrNull { i ->
            i !in usedCols && (
                "cargo" in headers[i] || "debito" in headers[i] || "débito" in headers[i] ||
                    "egreso" in headers[i] || "giro" in headers[i]
                )
        }?.also { usedCols.add(it) } ?: -1
        val abonoCol = headers.indices.firstOrNull { i ->
            i !in usedCols && (
                "abono" in headers[i] || "credito" in headers[i] || "crédito" in headers[i] ||
                    "ingreso" in headers[i] || "deposito" in headers[i] || "depósito" in headers[i]
                )
        }?.also { usedCols.add(it) } ?: -1
        val montoCol = headers.indices.firstOrNull { i ->
            i !in usedCols && ("monto clp" in headers[i] || "monto_clp" in headers[i])
        } ?: headers.indices.firstOrNull { i ->
            i !in usedCols && (
                "monto" in headers[i] || "importe" in headers[i] || "valor" in headers[i]
                )
        } ?: -1

        if (dateCol < 0 || descCol < 0 || (cargoCol < 0 && abonoCol < 0 && montoCol < 0)) {
            return StatementParseResult(
                bankName = bankName,
                sourceKind = StatementSourceKind.CSV_GENERICO,
                movements = emptyList(),
                warnings = listOf(
                    "Faltan columnas mínimas (Fecha, Descripción y Monto o Cargo/Abono) en " +
                        "\"$fileName\"."
                )
            )
        }

        val movements = mutableListOf<ParsedStatementMovement>()
        val skipped = mutableListOf<SkippedStatementLine>()
        val seenSeeds = HashMap<String, Int>()

        for (row in rows.drop(headerIdx + 1)) {
            val fechaIso = parseFlexibleDate(row.getOrNull(dateCol).orEmpty()) ?: continue
            val desc = StatementCategorizer.cleanDescription(row.getOrNull(descCol).orEmpty())
            if (desc.isBlank()) continue

            val (tipo, amount) = if (cargoCol >= 0 || abonoCol >= 0) {
                val cargo = cargoCol.takeIf { it >= 0 }
                    ?.let { parseAmountClp(row.getOrNull(it).orEmpty()) }
                    ?.let(::abs) ?: 0L
                val abono = abonoCol.takeIf { it >= 0 }
                    ?.let { parseAmountClp(row.getOrNull(it).orEmpty()) }
                    ?.let(::abs) ?: 0L
                when {
                    cargo > 0L -> TipoMovimiento.GASTO to cargo
                    abono > 0L -> TipoMovimiento.INGRESO to abono
                    else -> continue
                }
            } else {
                val signed = parseAmountClp(row.getOrNull(montoCol).orEmpty()) ?: continue
                if (signed == 0L) continue
                if (signed < 0L) {
                    TipoMovimiento.GASTO to abs(signed)
                } else {
                    TipoMovimiento.INGRESO to signed
                }
            }

            val exclusion = StatementCategorizer.exclusionReasonForCartola(desc)
            if (exclusion != null) {
                skipped.add(
                    SkippedStatementLine(
                        fileName = fileName,
                        detail = "$fechaIso · $desc ($amount)",
                        reason = exclusion
                    )
                )
                continue
            }

            val category = StatementCategorizer.categorize(
                description = desc,
                tipo = tipo,
                availableExpenseCategories = expenseCategories,
                availableIncomeCategories = incomeCategories
            )
            val uuid = StatementIdGenerator.nextDeterministicUuid(
                "CSV_GEN|$fechaIso|${tipo.sheetValue}|$amount|${desc.take(30)}",
                seenSeeds
            )
            movements.add(
                ParsedStatementMovement(
                    idUuid = uuid,
                    fechaIso = fechaIso,
                    descripcion = desc,
                    montoClp = amount,
                    tipoMovimiento = tipo,
                    categoria = category,
                    sourceLabel = "CSV bancario",
                    sourceFileName = fileName
                )
            )
        }

        return StatementParseResult(
            bankName = bankName,
            sourceKind = StatementSourceKind.CSV_GENERICO,
            movements = movements,
            skipped = skipped
        )
    }

    private fun detectDelimiter(rawLines: List<String>): Char {
        var tabs = 0
        var semis = 0
        var commas = 0
        for (line in rawLines.take(20)) {
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '"' -> {
                        if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                            i++
                        } else {
                            inQuotes = !inQuotes
                        }
                    }

                    !inQuotes -> when (ch) {
                        '\t' -> tabs++
                        ';' -> semis++
                        ',' -> commas++
                    }
                }
                i++
            }
        }
        return when {
            tabs >= semis && tabs >= commas && tabs > 0 -> '\t'
            semis >= commas && semis > 0 -> ';'
            else -> ','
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
        ISO_DATE_REGEX.find(clean)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val d = m.groupValues[3].toIntOrNull() ?: return null
            return runCatching { LocalDate.of(y, mo, d).toString() }.getOrNull()
        }
        DMY_DATE_REGEX.find(clean)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            var y = m.groupValues[3].toIntOrNull() ?: return null
            if (y < 100) y += 2000
            return runCatching { LocalDate.of(y, mo, d).toString() }.getOrNull()
        }
        return null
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
