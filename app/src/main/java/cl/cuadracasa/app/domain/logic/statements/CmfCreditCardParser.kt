package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Parser compartido para el formato estándar CMF de Estado de Cuenta Nacional de Tarjeta de Crédito
 * en Chile (usado por Banco Itaú, Banco BCI, Banco de Chile y otros emisores locales).
 */
internal object CmfCreditCardParser {

    private val TC_DATE_REGEX = Regex(
        """FECHA\s+(?:DE\s+)?ESTADO\s+DE\s+CUENTA:?\s*(\d{2}[-/]\d{2}[-/]\d{4})""",
        RegexOption.IGNORE_CASE
    )
    private val TC_ROW_REGEX = Regex(
        """^(?:[A-Za-z0-9ÁÉÍÓÚÑáéíóúñ.#/\-\s]{1,24}?\s+)?""" +
            """(\d{2}/\d{2}/\d{2,4})\s+""" +
            """(\d{4}\s+\d{6,10}|\d{10,20})\s+""" +
            """(.+?)\s+""" +
            """\$\s*(-?[\d.]+)\s+""" +
            """(?:\$\s*(-?[\d.]+)\s+)?""" +
            """(\d{2}/\d{1,2})""" +
            """(?:\s+(.*))?$"""
    )
    private val SECTION_4_REGEX = Regex(
        """^4\.\s*INFORMACI[ÓO]N\s+COMPRAS\s+EN\s+CUOTAS""",
        RegexOption.IGNORE_CASE
    )
    private val TAIL_CLP_REGEX = Regex("""\$\s*(-?[\d.]+)""")
    private val INTERNATIONAL_SPLIT_REGEX = Regex(
        "ESTADO DE CUENTA INTERNACIONAL",
        RegexOption.IGNORE_CASE
    )

    private data class CmfParseContext(
        val sourceLabel: String,
        val uuidPrefix: String,
        val fileName: String,
        val statementDateIso: String?,
        val expenseCategories: List<String>,
        val incomeCategories: List<String>,
        val normalizeRefSpaces: Boolean,
        val descriptionFixup: (rawDesc: String, cleanDesc: String) -> String,
        val movements: MutableList<ParsedStatementMovement> = mutableListOf(),
        val skipped: MutableList<SkippedStatementLine> = mutableListOf(),
        val seenSeeds: MutableMap<String, Int> = HashMap()
    )

    fun parse(
        bankName: String,
        sourceLabel: String,
        uuidPrefix: String,
        fileName: String,
        text: String,
        expenseCategories: List<String>,
        incomeCategories: List<String>,
        normalizeRefSpaces: Boolean = false,
        descriptionFixup: (rawDesc: String, cleanDesc: String) -> String = { _, clean -> clean }
    ): StatementParseResult {
        val nationalText = text.split(INTERNATIONAL_SPLIT_REGEX, limit = 2).first()
        val statementDateIso = TC_DATE_REGEX.find(nationalText)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::normalizeDateDmy)

        val context = CmfParseContext(
            sourceLabel = sourceLabel,
            uuidPrefix = uuidPrefix,
            fileName = fileName,
            statementDateIso = statementDateIso,
            expenseCategories = expenseCategories,
            incomeCategories = incomeCategories,
            normalizeRefSpaces = normalizeRefSpaces,
            descriptionFixup = descriptionFixup
        )

        var stopped = false
        nationalText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank() || stopped) return@forEach
            val upper = line.uppercase(Locale.ROOT)
            if (SECTION_4_REGEX.containsMatchIn(upper) ||
                upper.startsWith("III.") ||
                upper.startsWith("III ")
            ) {
                stopped = true
                return@forEach
            }
            parseCreditCardRow(line, context)
        }

        return StatementParseResult(
            bankName = bankName,
            sourceKind = StatementSourceKind.TARJETA_CREDITO,
            movements = context.movements,
            skipped = context.skipped
        )
    }

    private fun parseCreditCardRow(line: String, context: CmfParseContext) {
        val match = TC_ROW_REGEX.matchEntire(line) ?: return
        val dateRaw = match.groupValues[1]
        val rawRef = match.groupValues[2].trim()
        val ref = if (context.normalizeRefSpaces) rawRef.replace(" ", "") else rawRef
        val rawDesc = match.groupValues[3]
        val m1 = parseClp(match.groupValues[4]) ?: return
        val cuota = match.groupValues[6]
        val tail = match.groupValues[7].trim()

        val cuotaParts = cuota.split("/")
        val cuotaNum = cuotaParts.getOrNull(0)?.toIntOrNull() ?: 1
        val cuotaDen = cuotaParts.getOrNull(1)?.toIntOrNull() ?: 1
        if (cuotaNum == 0) {
            context.skipped.add(
                SkippedStatementLine(
                    fileName = context.fileName,
                    detail = StatementCategorizer.cleanDescription(rawDesc),
                    reason = "Compra en cuotas informativa ($cuota)"
                )
            )
            return
        }

        val cleaned = StatementCategorizer.cleanDescription(rawDesc)
        val descClean = context.descriptionFixup(rawDesc, cleaned).ifBlank {
            "Cargo tarjeta de crédito"
        }
        val cargoMes = resolveMonthlyCharge(m1, cuotaDen, tail)
        if ("MONTO CANCELADO" in descClean.uppercase(Locale.ROOT)) {
            context.skipped.add(
                SkippedStatementLine(
                    fileName = context.fileName,
                    detail = "$descClean ($cargoMes)",
                    reason = "Pago del período anterior de tarjeta"
                )
            )
            return
        }
        val opDateIso = if (cargoMes == 0L) null else normalizeDateDmy(dateRaw)
        if (opDateIso != null) {
            appendCreditCardMovement(
                context = context,
                charge = ParsedCardCharge(
                    ref = ref,
                    opDateIso = opDateIso,
                    cuota = cuota,
                    cuotaNum = cuotaNum,
                    cuotaDen = cuotaDen,
                    descClean = descClean,
                    cargoMes = cargoMes
                )
            )
        }
    }

    private data class ParsedCardCharge(
        val ref: String,
        val opDateIso: String,
        val cuota: String,
        val cuotaNum: Int,
        val cuotaDen: Int,
        val descClean: String,
        val cargoMes: Long
    )

    private fun resolveMonthlyCharge(m1: Long, cuotaDen: Int, tail: String): Long =
        if (cuotaDen <= 1) {
            m1
        } else {
            TAIL_CLP_REGEX.find(tail)?.groupValues?.getOrNull(1)?.let(::parseClp)
                ?: (m1.toDouble() / cuotaDen.toDouble()).roundToLong()
        }

    private fun appendCreditCardMovement(context: CmfParseContext, charge: ParsedCardCharge) {
        val (effectiveDate, finalDesc) =
            if (charge.cuotaDen > 1 && context.statementDateIso != null) {
                context.statementDateIso to
                    "${charge.descClean} (cuota ${charge.cuotaNum}/${charge.cuotaDen}, " +
                    "compra ${charge.opDateIso})"
            } else {
                charge.opDateIso to charge.descClean
            }
        val tipo = if (charge.cargoMes > 0L) TipoMovimiento.GASTO else TipoMovimiento.INGRESO
        val category = StatementCategorizer.categorize(
            description = finalDesc,
            tipo = tipo,
            availableExpenseCategories = context.expenseCategories,
            availableIncomeCategories = context.incomeCategories
        )
        val uuid = StatementIdGenerator.nextDeterministicUuid(
            "${context.uuidPrefix}|${charge.ref}|${charge.opDateIso}|${charge.cuota}|" +
                "${charge.cargoMes}|${charge.descClean.take(30)}",
            context.seenSeeds
        )
        context.movements.add(
            ParsedStatementMovement(
                idUuid = uuid,
                fechaIso = effectiveDate,
                descripcion = finalDesc,
                montoClp = abs(charge.cargoMes),
                tipoMovimiento = tipo,
                categoria = category,
                sourceLabel = context.sourceLabel,
                sourceFileName = context.fileName
            )
        )
    }

    internal fun normalizeDateDmy(raw: String): String? {
        val parts = raw.trim().split('/', '-')
        if (parts.size != 3) return null
        val day = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        var year = parts[2].toIntOrNull() ?: return null
        if (year < 100) year += 2000
        return runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
    }

    internal fun parseClp(raw: String): Long? {
        val clean = raw.replace("$", "").replace(" ", "").replace(".", "").trim()
        return clean.toLongOrNull()
    }
}
