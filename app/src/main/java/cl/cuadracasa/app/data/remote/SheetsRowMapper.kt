package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.SaldoIntegrante
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * Funciones puras de mapeo, sanitización, parseo de fechas/números y construcción de fórmulas
 * para las hojas operativas de Google Sheets (Movimientos, Presupuesto y Liquidacion).
 */
internal object SheetsRowMapper {
    private val FORMULA_PREFIXES = charArrayOf('=', '+', '-', '@')
    private val SHEETS_SERIAL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)
    private val ISO_DATE_PREFIX_REGEX = Regex("""^(\d{4})[-/](\d{2})[-/](\d{2}).*$""")
    private val DMY_DATE_REGEX = Regex("""^(\d{1,2})[-/](\d{1,2})[-/](\d{4})$""")
    private val ISO_MONTH_REGEX = Regex("""^(\d{4})[-/](\d{2})$""")
    private const val MIN_PLAUSIBLE_SERIAL_DATE = 20_000L // ~1954
    private const val MAX_PLAUSIBLE_SERIAL_DATE = 90_000L // ~2146

    /**
     * Escapa textos de usuario antes de escribirlos en rangos con valueInputOption =
     * "USER_ENTERED" para impedir inyección de fórmulas y conversiones accidentales.
     */
    fun sanitizeForUserEntered(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return trimmed
        return if (trimmed[0] in FORMULA_PREFIXES) "'$trimmed" else trimmed
    }

    fun movimientoToSheetRow(m: Movimiento): List<Any> = listOf(
        m.idUuid,
        m.fecha,
        m.mesAnio,
        m.pagadoPor,
        m.categoria,
        m.descripcion,
        m.moneda.code,
        m.montoOriginal,
        m.tipoCambio,
        m.montoClp,
        m.modoReparto.sheetValue,
        m.detalleRepartoJson,
        m.registradoPor,
        m.tipoMovimiento.sheetValue
    )

    /**
     * Parsea Liquidacion!A2:D30 ubicando dinámicamente la fila de encabezado "Deudor / Acreedor",
     * manteniendo compatibilidad tanto con planillas antiguas (5 integrantes) como actuales (11).
     */
    fun parseLiquidacionRows(rows: List<List<Any>>): LiquidacionData {
        val transfersHeaderIdx = rows.indexOfFirst { row ->
            row.getOrNull(0)?.toString()?.trim().equals("Deudor", ignoreCase = true) &&
                row.getOrNull(1)?.toString()?.trim().equals("Acreedor", ignoreCase = true)
        }
        val saldosLimit = if (transfersHeaderIdx >= 0) {
            minOf(transfersHeaderIdx, Constants.MAX_HOUSEHOLD_MEMBERS)
        } else {
            Constants.MAX_HOUSEHOLD_MEMBERS
        }
        val transfersStartIdx = if (transfersHeaderIdx >= 0) {
            transfersHeaderIdx + 1
        } else {
            Constants.MAX_HOUSEHOLD_MEMBERS + 2
        }

        val saldos = (0 until saldosLimit).mapNotNull { idx ->
            val row = rows.getOrNull(idx) ?: return@mapNotNull null
            val integrante = row.getOrNull(0)?.toString()?.trim().orEmpty()
            if (integrante.isBlank()) {
                null
            } else {
                SaldoIntegrante(
                    integrante = integrante,
                    pagadoClp = parseCellToLong(row.getOrNull(1)),
                    correspondeClp = parseCellToLong(row.getOrNull(2)),
                    saldoNetoClp = parseCellToLong(row.getOrNull(3))
                )
            }
        }

        val transferencias = mutableListOf<TransferenciaSugerida>()
        for (idx in transfersStartIdx until rows.size) {
            val row = rows[idx]
            val deudor = row.getOrNull(0)?.toString()?.trim().orEmpty()
            val acreedor = row.getOrNull(1)?.toString()?.trim().orEmpty()
            val monto = parseCellToLong(row.getOrNull(2))
            if (deudor.isNotBlank() && acreedor.isNotBlank() && monto > 0L) {
                transferencias.add(
                    TransferenciaSugerida(
                        deudor = deudor,
                        acreedor = acreedor,
                        montoClp = monto
                    )
                )
            }
        }

        return LiquidacionData(saldos = saldos, transferencias = transferencias)
    }

    fun parsePresupuestoRow(rowNumber: Int, row: List<Any>): PresupuestoItem? {
        val categoria = row.getOrNull(0)?.toString()?.trim().orEmpty()
        if (categoria.isBlank()) return null
        val mesRef = parseSheetMesAnio(row.getOrNull(2))
        return PresupuestoItem(
            rowNumber = rowNumber,
            categoria = categoria,
            presupuestoMensualClp = parseCellToLong(row.getOrNull(1)),
            mesReferencia = mesRef,
            gastadoMesClp = parseCellToLong(row.getOrNull(3)),
            disponibleClp = parseCellToLong(row.getOrNull(4)),
            porcentajeUso = parseCellToDouble(row.getOrNull(5)),
            updatedAt = row.getOrNull(6)?.toString()?.trim().orEmpty()
        )
    }

    fun parseMovimientoRow(row: List<Any>): Movimiento? {
        val uuid = row.getOrNull(0)?.toString()?.trim().orEmpty()
        if (uuid.isBlank()) return null
        val tipoMovimiento = TipoMovimiento.fromSheetValue(row.getOrNull(13)?.toString())
        val rawModoReparto = row.getOrNull(10)?.toString().orEmpty()
        val modoReparto = when {
            tipoMovimiento == TipoMovimiento.INGRESO && rawModoReparto.isBlank() ->
                ModoReparto.INGRESO

            tipoMovimiento == TipoMovimiento.TRANSFERENCIA && rawModoReparto.isBlank() ->
                ModoReparto.TRANSFERENCIA

            else -> ModoReparto.fromSheetValue(rawModoReparto)
        }
        val fechaIso = parseSheetDateToIso(row.getOrNull(1))
        val mesAnio = parseSheetMesAnio(row.getOrNull(2), fallbackFechaIso = fechaIso)
        return Movimiento(
            idUuid = uuid,
            fecha = fechaIso,
            mesAnio = mesAnio,
            pagadoPor = row.getOrNull(3)?.toString()?.trim().orEmpty(),
            categoria = row.getOrNull(4)?.toString()?.trim().orEmpty(),
            descripcion = row.getOrNull(5)?.toString()?.trim().orEmpty(),
            moneda = Moneda.fromCode(row.getOrNull(6)?.toString().orEmpty()),
            montoOriginal = parseCellToDouble(row.getOrNull(7)),
            tipoCambio = parseCellToDouble(row.getOrNull(8)).let { if (it == 0.0) 1.0 else it },
            montoClp = parseCellToLong(row.getOrNull(9)),
            modoReparto = modoReparto,
            detalleRepartoJson = row.getOrNull(11)?.toString().orEmpty(),
            registradoPor = row.getOrNull(12)?.toString()?.trim().orEmpty(),
            tipoMovimiento = tipoMovimiento
        )
    }

    /**
     * Normaliza fechas leídas con UNFORMATTED_VALUE desde Google Sheets.
     * Convierte seriales numéricos de Sheets/Excel (p. ej. 46356 -> "2026-11-30"),
     * además de formatos DD/MM/YYYY y YYYY/MM/DD.
     */
    fun parseSheetDateToIso(cell: Any?): String {
        parseSerialDate(cell)?.let { return it.toString() }
        val raw = cell?.toString()?.trim()?.removePrefix("'").orEmpty()
        if (raw.isBlank()) return ""
        val iso = ISO_DATE_PREFIX_REGEX.matchEntire(raw)?.let { m ->
            "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}"
        }
        val dmy = if (iso == null) {
            DMY_DATE_REGEX.matchEntire(raw)?.let { m ->
                val day = m.groupValues[1].toIntOrNull()
                val month = m.groupValues[2].toIntOrNull()
                val year = m.groupValues[3].toIntOrNull()
                if (day != null && month != null && year != null) {
                    runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
                } else {
                    null
                }
            }
        } else {
            null
        }
        return iso ?: dmy ?: raw
    }

    /**
     * Normaliza Mes_Anio / Mes_Referencia a "YYYY-MM", tolerando seriales numéricos
     * de Google Sheets (cuando se importa un CSV con conversión automática de fechas).
     */
    fun parseSheetMesAnio(cell: Any?, fallbackFechaIso: String = ""): String {
        parseSerialDate(cell)?.let { d ->
            return String.format(Locale.US, "%04d-%02d", d.year, d.monthValue)
        }
        val raw = cell?.toString()?.trim()?.removePrefix("'").orEmpty()
        ISO_MONTH_REGEX.matchEntire(raw)?.let { m ->
            return "${m.groupValues[1]}-${m.groupValues[2]}"
        }
        ISO_DATE_PREFIX_REGEX.matchEntire(raw)?.let { m ->
            return "${m.groupValues[1]}-${m.groupValues[2]}"
        }
        if (fallbackFechaIso.length >= 7 &&
            ISO_DATE_PREFIX_REGEX.matches(fallbackFechaIso)
        ) {
            return fallbackFechaIso.substring(0, 7)
        }
        return raw
    }

    private fun parseSerialDate(cell: Any?): LocalDate? {
        val numeric = when (cell) {
            is Number -> cell.toDouble().takeIf { it.isFinite() }

            is String -> cell.trim().removePrefix("'").toDoubleOrNull()
                ?.takeIf { it.isFinite() }

            else -> null
        } ?: return null
        val days = floor(numeric).toLong()
        if (days !in MIN_PLAUSIBLE_SERIAL_DATE..MAX_PLAUSIBLE_SERIAL_DATE) return null
        return runCatching { SHEETS_SERIAL_EPOCH.plusDays(days) }.getOrNull()
    }

    fun parseCellToDouble(cell: Any?): Double = when (cell) {
        is Number -> cell.toDouble().takeIf { it.isFinite() } ?: 0.0
        is String -> ValidationUtils.parseNumber(cell) ?: 0.0
        else -> 0.0
    }

    fun parseCellToLong(cell: Any?): Long = parseCellToDouble(cell).roundToLong()

    /**
     * Google Sheets API con `USER_ENTERED` usa nombres de función en inglés, pero exige el
     * separador de argumentos propio del locale de la planilla (`;` en locales con coma
     * decimal como `es_CL`, `es_AR`, `es_ES` o `pt_BR`; `,` en `en_US`, `es_MX`, etc.).
     */
    fun formulaArgSeparatorForLocale(sheetsLocale: String?): String {
        if (sheetsLocale.isNullOrBlank()) return ","
        val javaLocale = Locale.forLanguageTag(sheetsLocale.trim().replace('_', '-'))
        val decimalSep = DecimalFormatSymbols.getInstance(javaLocale).decimalSeparator
        return if (decimalSep == ',') ";" else ","
    }

    /**
     * Fórmula de gasto mensual para Presupuesto!D que compara Mes_Anio con TO_TEXT()
     * para evitar que Google Sheets auto-convierta criterios "YYYY-MM" a fecha (bug de
     * SUMIFS frente a celdas de texto escritas con RAW), sin límite de 5.000 filas y
     * excluyendo INGRESO y TRANSFERENCIA.
     */
    fun buildPresupuestoGastoFormula(argSeparator: String = ","): String {
        val dollar = '$'
        return buildString {
            append("=SUMPRODUCT(")
            append("(Movimientos!${dollar}E${dollar}2:${dollar}E=INDEX(A:A${argSeparator}ROW()))*")
            append(
                "(TO_TEXT(Movimientos!${dollar}C${dollar}2:${dollar}C)=" +
                    "TO_TEXT(INDEX(C:C${argSeparator}ROW())))*"
            )
            append("""(Movimientos!${dollar}N${dollar}2:${dollar}N<>"INGRESO")*""")
            append(
                """(Movimientos!${dollar}N${dollar}2:${dollar}N<>"TRANSFERENCIA")$argSeparator"""
            )
            append("Movimientos!${dollar}J${dollar}2:${dollar}J)")
        }
    }

    fun buildPresupuestoDisponibleFormula(argSeparator: String = ","): String =
        "=INDEX(B:B${argSeparator}ROW())-INDEX(D:D${argSeparator}ROW())"

    fun buildPresupuestoPorcentajeFormula(argSeparator: String = ","): String =
        "=IF(INDEX(B:B${argSeparator}ROW())=0${argSeparator}0$argSeparator" +
            "INDEX(D:D${argSeparator}ROW())/INDEX(B:B${argSeparator}ROW()))"

    /**
     * Construye filas de Presupuesto usando INDEX(..., ROW()) para ser independiente del número
     * de fila (seguro con append concurrente), sin límite de 5.000 filas y excluyendo INGRESO.
     */
    fun buildPresupuestoCategoryRows(
        mesReferencia: String,
        updatedAt: String,
        categories: List<String> = Constants.DEFAULT_CATEGORIES,
        argSeparator: String = ","
    ): List<List<Any>> = categories.map { category ->
        listOf(
            sanitizeForUserEntered(category),
            0,
            "'$mesReferencia",
            buildPresupuestoGastoFormula(argSeparator),
            buildPresupuestoDisponibleFormula(argSeparator),
            buildPresupuestoPorcentajeFormula(argSeparator),
            updatedAt
        )
    }

    /**
     * Detecta filas de Presupuesto (1-based) cuyas fórmulas en D:F presentan errores de
     * parseo/evaluación (`#ERROR!`, `#VALUE!`, etc.) o aún usan la fórmula heredada `=SUMIFS(`.
     */
    fun findPresupuestoRowsNeedingFormulaRepair(
        unformattedRowsA1ToG: List<List<Any>>,
        columnDFormulas: List<List<Any>>
    ): List<Int> {
        val rowsToRepair = LinkedHashSet<Int>()
        for (index in 1 until unformattedRowsA1ToG.size) {
            val row = unformattedRowsA1ToG[index]
            val hasFormulaError = (3..5).any { colIndex ->
                row.getOrNull(colIndex)?.toString()?.trim()?.startsWith("#") == true
            }
            if (hasFormulaError) {
                rowsToRepair.add(index + 1)
            }
        }
        columnDFormulas.forEachIndexed { index, row ->
            val formula = row.getOrNull(0)?.toString()?.trim().orEmpty()
            if (formula.startsWith("=SUMIFS(", ignoreCase = true)) {
                rowsToRepair.add(index + 2)
            }
        }
        return rowsToRepair.sorted()
    }

    fun findCategoryRenameRowNumbers(
        rowsE2ToN: List<List<Any>>,
        oldName: String,
        tipoMovimiento: TipoMovimiento
    ): List<Int> = rowsE2ToN.mapIndexedNotNull { index, row ->
        val currentCategory = row.getOrNull(0)?.toString()?.trim().orEmpty()
        val rowTipo = TipoMovimiento.fromSheetValue(row.getOrNull(9)?.toString())
        if (currentCategory.equals(oldName, ignoreCase = true) && rowTipo == tipoMovimiento) {
            index + 2
        } else {
            null
        }
    }

    fun findRowNumbersByUuids(
        columnARows: List<List<Any>>,
        targetUuidsNormalized: Set<String>
    ): List<Int> {
        if (targetUuidsNormalized.isEmpty()) return emptyList()
        return columnARows.mapIndexedNotNull { index, row ->
            val uuid = row.getOrNull(0)?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (uuid.isNotBlank() && uuid in targetUuidsNormalized) index + 2 else null
        }
    }

    fun filterMovimientosNotInArchive(
        movimientos: List<Movimiento>,
        existingArchiveUuidsNormalized: Set<String>
    ): List<Movimiento> {
        val seen = HashSet<String>(existingArchiveUuidsNormalized)
        return movimientos.filter { movimiento ->
            val normalized = movimiento.idUuid.trim().lowercase(Locale.ROOT)
            normalized.isNotBlank() && seen.add(normalized)
        }
    }
}
