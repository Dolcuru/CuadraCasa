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
        "FECHA\\s+(?:DE\\s+)?ESTADO\\s+DE\\s+CUENTA:?\\s*(\\d{2}[-/]\\d{2}[-/]\\d{4})",
        RegexOption.IGNORE_CASE
    )
    private val TC_ROW_REGEX = Regex(
        "^(?:[A-Za-z0-9ÁÉÍÓÚÑáéíóúñ.#/\\-\\s]{1,24}?\\s+)?" +
            "(\\d{2}/\\d{2}/\\d{2,4})\\s+" +
            "(\\d{4}\\s+\\d{6,10}|\\d{10,20})\\s+" +
            "(.+?)\\s+" +
            "\\$\\s*(-?[\\d.]+)\\s+" +
            "(?:\\$\\s*(-?[\\d.]+)\\s+)?" +
            "(\\d{2}/\\d{1,2})" +
            "(?:\\s+(.*))?$"
    )
    private val SECTION_4_REGEX = Regex(
        "^4\\.\\s*INFORMACI[ÓO]N\\s+COMPRAS\\s+EN\\s+CUOTAS",
        RegexOption.IGNORE_CASE
    )
    private val TAIL_CLP_REGEX = Regex("\\$\\s*(-?[\\d.]+)")
    private val INTERNATIONAL_SPLIT_REGEX = Regex(
        "ESTADO DE CUENTA INTERNACIONAL",
        RegexOption.IGNORE_CASE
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
        val lines = nationalText.lines()
        val statementDateIso = TC_DATE_REGEX.find(nationalText)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::normalizeDateDmy)

        val movements = mutableListOf<ParsedStatementMovement>()
        val skipped = mutableListOf<SkippedStatementLine>()
        val seenSeeds = HashMap<String, Int>()

        var inSection4 = false
        var inAfterDetail = false

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank()) continue
            val upper = line.uppercase(Locale.ROOT)

            if (SECTION_4_REGEX.containsMatchIn(upper)) {
                inSection4 = true
                continue
            }
            if (upper.startsWith("III.") || upper.startsWith("III ")) {
                inAfterDetail = true
                continue
            }
            if (inSection4 || inAfterDetail) continue

            val match = TC_ROW_REGEX.matchEntire(line) ?: continue
            val dateRaw = match.groupValues[1]
            val rawRef = match.groupValues[2].trim()
            val ref = if (normalizeRefSpaces) rawRef.replace(" ", "") else rawRef
            val rawDesc = match.groupValues[3]
            val m1 = parseClp(match.groupValues[4]) ?: continue
            val cuota = match.groupValues[6]
            val tail = match.groupValues[7].trim()

            val cuotaParts = cuota.split("/")
            val cuotaNum = cuotaParts.getOrNull(0)?.toIntOrNull() ?: 1
            val cuotaDen = cuotaParts.getOrNull(1)?.toIntOrNull() ?: 1
            if (cuotaNum == 0) {
                skipped.add(
                    SkippedStatementLine(
                        fileName = fileName,
                        detail = StatementCategorizer.cleanDescription(rawDesc),
                        reason = "Compra en cuotas informativa ($cuota)"
                    )
                )
                continue
            }

            val cleaned = StatementCategorizer.cleanDescription(rawDesc)
            val descClean = descriptionFixup(rawDesc, cleaned).ifBlank {
                "Cargo tarjeta de crédito"
            }

            val cargoMes = if (cuotaDen <= 1) {
                m1
            } else {
                TAIL_CLP_REGEX.find(tail)?.groupValues?.getOrNull(1)?.let(::parseClp)
                    ?: (m1.toDouble() / cuotaDen.toDouble()).roundToLong()
            }

            if ("MONTO CANCELADO" in descClean.uppercase(Locale.ROOT)) {
                skipped.add(
                    SkippedStatementLine(
                        fileName = fileName,
                        detail = "$descClean ($cargoMes)",
                        reason = "Pago del período anterior de tarjeta"
                    )
                )
                continue
            }
            if (cargoMes == 0L) continue

            val opDateIso = normalizeDateDmy(dateRaw) ?: continue
            val (effectiveDate, finalDesc) = if (cuotaDen > 1 && statementDateIso != null) {
                statementDateIso to "$descClean (cuota $cuotaNum/$cuotaDen, compra $opDateIso)"
            } else {
                opDateIso to descClean
            }

            val tipo = if (cargoMes > 0L) TipoMovimiento.GASTO else TipoMovimiento.INGRESO
            val absAmount = abs(cargoMes)
            val category = StatementCategorizer.categorize(
                description = finalDesc,
                tipo = tipo,
                availableExpenseCategories = expenseCategories,
                availableIncomeCategories = incomeCategories
            )
            val uuid = StatementIdGenerator.nextDeterministicUuid(
                "$uuidPrefix|$ref|$opDateIso|$cuota|$cargoMes|${descClean.take(30)}",
                seenSeeds
            )

            movements.add(
                ParsedStatementMovement(
                    idUuid = uuid,
                    fechaIso = effectiveDate,
                    descripcion = finalDesc,
                    montoClp = absAmount,
                    tipoMovimiento = tipo,
                    categoria = category,
                    sourceLabel = sourceLabel,
                    sourceFileName = fileName
                )
            )
        }

        return StatementParseResult(
            bankName = bankName,
            sourceKind = StatementSourceKind.TARJETA_CREDITO,
            movements = movements,
            skipped = skipped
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
