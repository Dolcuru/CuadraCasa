package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.util.Locale

/**
 * Parser para Banco Itaú Chile:
 * - Estado de Cuenta Tarjeta de Crédito (formato 2024-2025 y formato 2025-2026).
 * - Cartola Cuenta Corriente (formato antiguo, Cartola Histórica y Estado de Cuenta Personal).
 */
object ItauStatementParser : BankStatementParser {

    override val bankName: String = "Banco Itaú"

    private val HIST_ROW_REGEX = Regex(
        "^(\\d{2}/\\d{2})\\s+(\\d+)\\s+(.+?)\\s+\\$(-?[\\d.]+)\\s+\\$(-?[\\d.]+)\\s+\\$(-?[\\d.]+)$"
    )
    private val CLASSIC_ROW_REGEX = Regex(
        "^(\\d{2}/\\d{2}/\\d{4})\\s+(?:(\\d{5,12})\\s+)?(\\d{4})\\s+(?:(\\d{3})\\s+)?(.+)$"
    )
    private val REST_TWO_AMOUNTS_REGEX = Regex(
        "^(.+?)\\s+(\\d{1,3}(?:\\.\\d{3})*)\\s+(-?\\d{1,3}(?:\\.\\d{3})*)$"
    )
    private val REST_ONE_AMOUNT_REGEX = Regex("^(.+?)\\s+(\\d{1,3}(?:\\.\\d{3})*)$")
    private val PERIOD_YEAR_REGEX = Regex("(20\\d{2})")
    private val DMY_DATE_REGEX = Regex("(\\d{2}/\\d{2}/20\\d{2})")
    private val CLP_NUMBER_REGEX = Regex("-?\\d{1,3}(?:\\.\\d{3})+|-?\\d+")
    private val LINEA_CREDITO_REGEX = Regex(
        "ESTADO DE L[IÍ]NEA DE CR[EÉ]DITO",
        RegexOption.IGNORE_CASE
    )

    override fun supports(fileName: String, text: String): Boolean {
        if (StatementCategorizer.isTextTableFileName(fileName)) return false
        val upperFile = fileName.uppercase(Locale.ROOT)
        val upper = text.uppercase(Locale.ROOT)
        val mentionsItau = "ITAU" in upper || "ITAÚ" in upper || "ITAU" in upperFile
        val looksLikeBci = "800 201 090" in upper ||
            "PERSONAS.BCI.CL" in upper ||
            "CASILLA 136-D" in upper
        if (looksLikeBci && !mentionsItau) return false

        val looksLikeBancoDeChile = "DÓLARES-PREMIO" in upper ||
            "DOLARES-PREMIO" in upper ||
            "BANCOCHILE" in upper ||
            "BBAANNCCOOCCHHIILLEE" in upper ||
            "EN BANCO EN LÍNEA" in upper ||
            "EN BANCO EN LINEA" in upper ||
            "BANCO DE CHILE" in upper
        if (looksLikeBancoDeChile && !mentionsItau) return false

        val looksLikeItauTc = (
            "ESTADO DE CUENTA NACIONAL" in upper ||
                "ESTADO DE CUENTA NACIONAL DE TARJETA" in upper
            ) && (
            mentionsItau ||
                "COMPROBANTE DE PAGO" in upper ||
                "PERÍODO ACTUAL" in upper ||
                "PERIODO ACTUAL" in upper ||
                "FECHA ESTADO DE CUENTA" in upper ||
                "FECHA DE ESTADO DE CUENTA" in upper
            )
        val looksLikeItauCartola = mentionsItau && (
            "CARTOLA HISTÓRICA" in upper ||
                "CARTOLA HISTORICA" in upper ||
                "ESTADO DE CUENTA PERSONAL" in upper ||
                "CARTOLA CUENTA CORRIENTE BANCO ITAU" in upper
            )
        return looksLikeItauTc || looksLikeItauCartola
    }

    override fun parse(
        fileName: String,
        text: String,
        availableExpenseCategories: List<String>,
        availableIncomeCategories: List<String>
    ): StatementParseResult {
        val upper = text.uppercase(Locale.ROOT)
        val isCartola = "CARTOLA HISTÓRICA" in upper ||
            "CARTOLA HISTORICA" in upper ||
            "ESTADO DE CUENTA PERSONAL" in upper ||
            "CARTOLA CUENTA CORRIENTE BANCO ITAU" in upper
        val isCreditCard = !isCartola && (
            "ESTADO DE CUENTA NACIONAL" in upper ||
                "TARJETA DE CRÉDITO" in upper ||
                "TARJETA DE CREDITO" in upper
            )
        return if (isCreditCard) {
            CmfCreditCardParser.parse(
                bankName = bankName,
                sourceLabel = "Itaú · TC",
                uuidPrefix = "ITAU_TC",
                fileName = fileName,
                text = text,
                expenseCategories = availableExpenseCategories,
                incomeCategories = availableIncomeCategories,
                normalizeRefSpaces = false,
                descriptionFixup = { rawDesc, cleanDesc ->
                    if ("686 0888" in rawDesc && "3475" in rawDesc) {
                        "Impuesto Decreto Ley 3475"
                    } else {
                        cleanDesc
                    }
                }
            )
        } else {
            parseCartola(
                fileName = fileName,
                text = text,
                expenseCategories = availableExpenseCategories,
                incomeCategories = availableIncomeCategories
            )
        }
    }

    private fun parseCartola(
        fileName: String,
        text: String,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult {
        // Descartar sección de Línea de Crédito para no duplicar cargos/abonos espejo
        val checkingText = text.split(LINEA_CREDITO_REGEX, limit = 2).first()
        val lines = checkingText.lines()
        val holderTokens = StatementCategorizer.extractHolderTokens(extractHolderName(lines))

        val isHist = "CARTOLA HISTÓRICA" in checkingText.uppercase(Locale.ROOT) ||
            "CARTOLA HISTORICA" in checkingText.uppercase(Locale.ROOT)

        val movements = mutableListOf<ParsedStatementMovement>()
        val skipped = mutableListOf<SkippedStatementLine>()
        val seenSeeds = HashMap<String, Int>()

        if (isHist) {
            val periodBounds = resolveHistPeriodBounds(fileName, checkingText)
            for (rawLine in lines) {
                val match = HIST_ROW_REGEX.matchEntire(rawLine.trim()) ?: continue
                val dm = match.groupValues[1].split("/")
                val day = dm.getOrNull(0)?.toIntOrNull() ?: continue
                val month = dm.getOrNull(1)?.toIntOrNull() ?: continue
                val rowYear = resolveHistRowYear(month, periodBounds)
                val fechaIso = runCatching { LocalDate.of(rowYear, month, day).toString() }
                    .getOrNull() ?: continue
                val oper = match.groupValues[2]
                val desc = StatementCategorizer.cleanDescription(match.groupValues[3])
                val cargo = CmfCreditCardParser.parseClp(match.groupValues[4]) ?: 0L
                val abono = CmfCreditCardParser.parseClp(match.groupValues[5]) ?: 0L
                val amount = if (cargo > 0L) cargo else abono
                val tipo = if (cargo > 0L) TipoMovimiento.GASTO else TipoMovimiento.INGRESO

                StatementCategorizer.appendCartolaMovement(
                    movements = movements,
                    skipped = skipped,
                    seenSeeds = seenSeeds,
                    uuidPrefix = "ITAU_CC",
                    sourceLabel = "Itaú · Cartola",
                    fileName = fileName,
                    fechaIso = fechaIso,
                    operationId = oper,
                    description = desc,
                    amountClp = amount,
                    tipo = tipo,
                    holderTokens = holderTokens,
                    expenseCategories = expenseCategories,
                    incomeCategories = incomeCategories
                )
            }
        } else {
            val saldoAnterior = extractSaldoAnterior(lines)
            var prevSaldo = saldoAnterior
            for (rawLine in lines) {
                val match = CLASSIC_ROW_REGEX.matchEntire(rawLine.trim()) ?: continue
                val fechaIso = CmfCreditCardParser.normalizeDateDmy(match.groupValues[1])
                    ?: continue
                val oper = match.groupValues[2].ifBlank { "0" }
                val rest = match.groupValues[5].trim()

                val two = REST_TWO_AMOUNTS_REGEX.matchEntire(rest)
                val one = if (two == null) REST_ONE_AMOUNT_REGEX.matchEntire(rest) else null
                val desc: String
                val monto: Long
                val saldo: Long?
                when {
                    two != null -> {
                        desc = StatementCategorizer.cleanDescription(two.groupValues[1])
                        monto = CmfCreditCardParser.parseClp(two.groupValues[2]) ?: continue
                        saldo = CmfCreditCardParser.parseClp(two.groupValues[3]) ?: continue
                    }

                    one != null -> {
                        desc = StatementCategorizer.cleanDescription(one.groupValues[1])
                        monto = CmfCreditCardParser.parseClp(one.groupValues[2]) ?: continue
                        saldo = null
                    }

                    else -> continue
                }

                val tipo = when {
                    prevSaldo != null && saldo != null && prevSaldo - monto == saldo ->
                        TipoMovimiento.GASTO

                    prevSaldo != null && saldo != null && prevSaldo + monto == saldo ->
                        TipoMovimiento.INGRESO

                    else -> StatementCategorizer.inferCartolaTipo(desc)
                }
                prevSaldo = saldo

                StatementCategorizer.appendCartolaMovement(
                    movements = movements,
                    skipped = skipped,
                    seenSeeds = seenSeeds,
                    uuidPrefix = "ITAU_CC",
                    sourceLabel = "Itaú · Cartola",
                    fileName = fileName,
                    fechaIso = fechaIso,
                    operationId = oper,
                    description = desc,
                    amountClp = monto,
                    tipo = tipo,
                    holderTokens = holderTokens,
                    expenseCategories = expenseCategories,
                    incomeCategories = incomeCategories
                )
            }
        }

        return StatementParseResult(
            bankName = bankName,
            sourceKind = StatementSourceKind.CUENTA_CORRIENTE,
            movements = movements,
            skipped = skipped
        )
    }

    private data class HistPeriodBounds(
        val fallbackYear: Int,
        val startDate: LocalDate? = null,
        val endDate: LocalDate? = null
    )

    private fun resolveHistPeriodBounds(fileName: String, text: String): HistPeriodBounds {
        val periodLine = text.lines().firstOrNull { "Período" in it || "Periodo" in it }
        if (periodLine != null) {
            val dates = DMY_DATE_REGEX.findAll(periodLine)
                .mapNotNull { m ->
                    CmfCreditCardParser.normalizeDateDmy(m.groupValues[1])
                        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                }
                .toList()
            if (dates.size >= 2) {
                return HistPeriodBounds(
                    fallbackYear = dates.last().year,
                    startDate = dates.first(),
                    endDate = dates.last()
                )
            }
            if (dates.size == 1) {
                return HistPeriodBounds(fallbackYear = dates.first().year)
            }
        }
        return HistPeriodBounds(fallbackYear = resolveStatementYear(fileName, text))
    }

    private fun resolveHistRowYear(month: Int, bounds: HistPeriodBounds): Int {
        val start = bounds.startDate
        val end = bounds.endDate
        return when {
            start != null && end != null -> {
                if (start.year == end.year) {
                    end.year
                } else if (month >= start.monthValue) {
                    start.year
                } else {
                    end.year
                }
            }

            else -> bounds.fallbackYear
        }
    }

    private fun extractHolderName(lines: List<String>): String? {
        for (idx in lines.indices) {
            val line = lines[idx].trim()
            if (line.startsWith("Nombre", ignoreCase = true) && ":" in line) {
                val afterColon = line.substringAfter(":").trim()
                if (afterColon.isNotBlank()) return afterColon
            }
            if (line.equals("ESTADO DE CUENTA PERSONAL", ignoreCase = true) &&
                idx + 1 < lines.size
            ) {
                val next = lines[idx + 1].trim()
                if (next.length >= 6 && next.none { it.isDigit() }) return next
            }
        }
        return null
    }

    private fun extractSaldoAnterior(lines: List<String>): Long? {
        for (idx in lines.indices) {
            if ("Saldo Anterior Cuenta Corriente" in lines[idx] && idx + 1 < lines.size) {
                val nums = CLP_NUMBER_REGEX.findAll(lines[idx + 1]).map { it.value }.toList()
                val last = nums.lastOrNull() ?: continue
                return CmfCreditCardParser.parseClp(last)
            }
        }
        return null
    }

    private fun resolveStatementYear(fileName: String, text: String): Int {
        PERIOD_YEAR_REGEX.find(fileName)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            return it
        }
        val periodLine = text.lines().firstOrNull { "Período" in it || "Periodo" in it }
        if (periodLine != null) {
            PERIOD_YEAR_REGEX.find(periodLine)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                return it
            }
        }
        return DateTimeUtils.todaySantiago().year
    }
}
