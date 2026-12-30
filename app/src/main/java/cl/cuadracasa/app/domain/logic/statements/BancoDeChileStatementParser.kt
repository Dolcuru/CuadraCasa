package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.util.Locale

/**
 * Parser para Banco de Chile (y Banco Edwards, que comparte el mismo formato):
 * - Estado de Cuenta Nacional de Tarjeta de Crédito (formato CMF).
 * - Cartola Emitida de Cuenta Corriente (formato Altiuz Reports con saldo al cierre diario).
 */
object BancoDeChileStatementParser : BankStatementParser {

    override val bankName: String = "Banco de Chile"

    private const val MAX_SOLVER_GROUP_SIZE = 16
    private const val HIGH_CONFIDENCE_FLIP_COST = 100
    private const val LOW_CONFIDENCE_FLIP_COST = 1

    private val ROW_DATE_START_REGEX = Regex("^(\\d{2}/\\d{2})\\s+(.+)$")
    private val DESDE_DATE_REGEX = Regex(
        "DESDE\\s*:\\s*(\\d{2}/\\d{2}/\\d{4})",
        RegexOption.IGNORE_CASE
    )
    private val HASTA_DATE_REGEX = Regex(
        "HASTA\\s*:\\s*(\\d{2}/\\d{2}/\\d{4})",
        RegexOption.IGNORE_CASE
    )
    private val HEADER_OFFICE_REGEX = Regex(
        "SUCURSAL\\s*:\\s*(.+?)(?:\\s+CARTOLA\\s+N|$)",
        RegexOption.IGNORE_CASE
    )
    private val OFFICE_SERVICE_SUFFIX_REGEX = Regex(
        "\\s+SERVICIO\\s+AL.*$",
        RegexOption.IGNORE_CASE
    )
    private val HOLDER_TRAILING_CREDIT_REGEX = Regex(
        "\\s+(?:APROBADO|UTILIZADO|DISPONIBLE|VENCIMIENTO)\\s*:.*$",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_AMOUNT_REGEX = Regex("(-?\\d{1,3}(?:\\.\\d{3})*)$")
    private val TAIL_THREE_NUMS_REGEX = Regex(
        "^(.+?)\\s+(\\d{1,12})\\s+(\\d{1,3}(?:\\.\\d{3})*)\\s+(-?\\d{1,3}(?:\\.\\d{3})*)$"
    )
    private val TAIL_DOC_AND_AMOUNT_REGEX = Regex(
        "^(.+?)\\s+(\\d{4,12})\\s+(\\d{1,3}(?:\\.\\d{3})*)$"
    )
    private val TAIL_TWO_CLP_REGEX = Regex(
        "^(.+?)\\s+(\\d{1,3}(?:\\.\\d{3})*)\\s+(-?\\d{1,3}(?:\\.\\d{3})*)$"
    )
    private val TAIL_ONE_CLP_REGEX = Regex("^(.+?)\\s+(\\d{1,3}(?:\\.\\d{3})*)$")
    private val GENERIC_OFFICE_SUFFIX_REGEX = Regex(
        "\\s+(?:OF\\.|SUC\\.|OFICINA|AGENCIA)\\s+[A-ZÁÉÍÓÚÑ0-9.\\- ]{2,25}$",
        RegexOption.IGNORE_CASE
    )
    private val FIXED_BRANCH_SUFFIXES = listOf(
        "BANCA TELEFONICA",
        "CASA MATRIZ",
        "INTERNET",
        "CENTRAL",
        "CAJERO",
        "MOVIL",
        "APP"
    )

    override fun supports(fileName: String, text: String): Boolean {
        if (StatementCategorizer.isTextTableFileName(fileName)) return false
        val upperFile = fileName.uppercase(Locale.ROOT)
        val upper = text.uppercase(Locale.ROOT)
        val isExplicitItau = "BANCO ITAU" in upper ||
            "BANCO ITAÚ" in upper ||
            "686 0888" in upper ||
            "CARTOLA CUENTA CORRIENTE BANCO ITAU" in upper
        val isExplicitBci = "800 201 090" in upper ||
            "PERSONAS.BCI.CL" in upper ||
            "CASILLA 136-D" in upper ||
            "BCI- CARTOLA DE CUENTA CORRIENTE" in upper ||
            "BANCO BCI" in upper
        if (isExplicitItau || isExplicitBci) return false

        if (looksLikeCartola(upper, upperFile)) return true
        return looksLikeCreditCard(upper, upperFile)
    }

    override fun parse(
        fileName: String,
        text: String,
        availableExpenseCategories: List<String>,
        availableIncomeCategories: List<String>
    ): StatementParseResult {
        val upper = text.uppercase(Locale.ROOT)
        val isCartola = "DETALLE DE TRANSACCION" in upper ||
            "DETALLE DE TRANSACCIÓN" in upper ||
            ("CUENTA CORRIENTE" in upper && "SALDO INICIAL" in upper)
        return if (!isCartola) {
            CmfCreditCardParser.parse(
                bankName = bankName,
                sourceLabel = "Banco de Chile · TC",
                uuidPrefix = "BCH_TC",
                fileName = fileName,
                text = text,
                expenseCategories = availableExpenseCategories,
                incomeCategories = availableIncomeCategories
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

    private fun looksLikeCartola(upper: String, upperFile: String): Boolean {
        val hasCheckingStructure = "CUENTA CORRIENTE" in upper && (
            "DETALLE DE TRANSACCION" in upper ||
                "DETALLE DE TRANSACCIÓN" in upper ||
                "SALDO INICIAL" in upper
            )
        if (!hasCheckingStructure) return false
        val hasBrand = "BANCOCHILE" in upper ||
            "BBAANNCCOOCCHHIILLEE" in upper ||
            "BANCOEDWARDS" in upper ||
            "BBAANNCCOOEEDDWWAARRDDSS" in upper ||
            "BANCO DE CHILE" in upper ||
            "BANCO EDWARDS" in upper ||
            "CARTOLA-EMITIDA-CUENTA" in upperFile ||
            "BANCOCHILE" in upperFile ||
            "BANCO_DE_CHILE" in upperFile ||
            "BCH" in upperFile
        val hasAltiuzSummary = "RETENCION A 1 DIA" in upper ||
            "RETENCIÓN A 1 DÍA" in upper ||
            "OTROS ABONOS OTROS CARGOS" in upper
        return hasBrand || hasAltiuzSummary
    }

    private fun looksLikeCreditCard(upper: String, upperFile: String): Boolean {
        val hasCardHeader = "ESTADO DE CUENTA NACIONAL" in upper ||
            "TARJETA DE CRÉDITO" in upper ||
            "TARJETA DE CREDITO" in upper
        if (!hasCardHeader) return false
        return "DÓLARES-PREMIO" in upper ||
            "DOLARES-PREMIO" in upper ||
            "DÓLARES PREMIO" in upper ||
            "DOLARES PREMIO" in upper ||
            "EN BANCO EN LÍNEA" in upper ||
            "EN BANCO EN LINEA" in upper ||
            "BANCO DE CHILE" in upper ||
            "BANCOCHILE" in upper ||
            "BANCO EDWARDS" in upper ||
            "BANCOEDWARDS" in upper ||
            "ACELERACIÓN DE CUOTAS A BANCA" in upper ||
            "ACELERACION DE CUOTAS A BANCA" in upper ||
            "BANCOCHILE" in upperFile ||
            "BANCO_DE_CHILE" in upperFile ||
            "BANCO DE CHILE" in upperFile ||
            "BCH" in upperFile
    }

    private data class RawCartolaRow(
        val dayMonth: String,
        val fechaIso: String,
        val doc: String,
        val description: String,
        val amount: Long,
        val rowSaldo: Long?
    )

    private data class SignGuess(val tipo: TipoMovimiento, val highConfidence: Boolean)

    private fun parseCartola(
        fileName: String,
        text: String,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult {
        val lines = text.lines().map { it.trim() }
        val holderTokens = StatementCategorizer.extractHolderTokens(extractHolderName(lines))
        val desdeDate = extractPeriodDate(text, DESDE_DATE_REGEX)
        val hastaDate = extractPeriodDate(text, HASTA_DATE_REGEX)
        val branchSuffixes = buildBranchSuffixes(lines)
        val tableRows = extractTableLines(lines)

        val movements = mutableListOf<ParsedStatementMovement>()
        val skipped = mutableListOf<SkippedStatementLine>()
        val seenSeeds = HashMap<String, Int>()
        val pendingGroup = mutableListOf<RawCartolaRow>()
        var runningSaldo: Long? = null

        fun flushGroup(targetSaldo: Long?) {
            if (pendingGroup.isEmpty()) {
                if (targetSaldo != null) runningSaldo = targetSaldo
                return
            }
            val resolvedTypes = resolveGroupSigns(
                group = pendingGroup,
                prevSaldo = runningSaldo,
                targetSaldo = targetSaldo
            )
            pendingGroup.forEachIndexed { idx, row ->
                val tipo = resolvedTypes[idx]
                addCartolaItem(
                    movements = movements,
                    skipped = skipped,
                    seenSeeds = seenSeeds,
                    fileName = fileName,
                    row = row,
                    tipo = tipo,
                    holderTokens = holderTokens,
                    expenseCategories = expenseCategories,
                    incomeCategories = incomeCategories
                )
            }
            pendingGroup.clear()
            if (targetSaldo != null) {
                runningSaldo = targetSaldo
            }
        }

        for (i in tableRows.indices) {
            val line = tableRows[i]
            val match = ROW_DATE_START_REGEX.matchEntire(line) ?: continue
            val dayMonth = match.groupValues[1]
            val rest = match.groupValues[2].trim()
            val restUpper = rest.uppercase(Locale.ROOT)

            if (restUpper.startsWith("SALDO INICIAL")) {
                val initial = TRAILING_AMOUNT_REGEX.find(rest)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.let(CmfCreditCardParser::parseClp)
                if (runningSaldo == null && initial != null) {
                    runningSaldo = initial
                }
                continue
            }
            if (restUpper.startsWith("SALDO FINAL")) {
                val closing = TRAILING_AMOUNT_REGEX.find(rest)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.let(CmfCreditCardParser::parseClp)
                flushGroup(targetSaldo = closing)
                continue
            }

            val nextDayMonth = tableRows.getOrNull(i + 1)
                ?.let { nextLine ->
                    val nextMatch = ROW_DATE_START_REGEX.matchEntire(nextLine)
                    val nextRest = nextMatch?.groupValues?.getOrNull(
                        2
                    )?.trim()?.uppercase(Locale.ROOT)
                    if (nextMatch != null && nextRest?.startsWith("SALDO ") != true) {
                        nextMatch.groupValues[1]
                    } else {
                        null
                    }
                }
            val parsed = parseTransactionBody(
                rest = rest,
                sameDateFollows = nextDayMonth == dayMonth,
                branchSuffixes = branchSuffixes
            ) ?: continue
            val fechaIso = resolveRowDateIso(dayMonth, desdeDate, hastaDate) ?: continue

            val row = RawCartolaRow(
                dayMonth = dayMonth,
                fechaIso = fechaIso,
                doc = parsed.doc,
                description = parsed.description,
                amount = parsed.amount,
                rowSaldo = parsed.saldo
            )
            pendingGroup.add(row)
            if (row.rowSaldo != null) {
                flushGroup(targetSaldo = row.rowSaldo)
            }
        }
        flushGroup(targetSaldo = null)

        return StatementParseResult(
            bankName = bankName,
            sourceKind = StatementSourceKind.CUENTA_CORRIENTE,
            movements = movements,
            skipped = skipped
        )
    }

    private data class ParsedBody(
        val doc: String,
        val description: String,
        val amount: Long,
        val saldo: Long?
    )

    private fun parseTransactionBody(
        rest: String,
        sameDateFollows: Boolean,
        branchSuffixes: List<String>
    ): ParsedBody? {
        val m3 = TAIL_THREE_NUMS_REGEX.matchEntire(rest)
        if (m3 != null) {
            val amount = CmfCreditCardParser.parseClp(m3.groupValues[3]) ?: return null
            val saldo = CmfCreditCardParser.parseClp(m3.groupValues[4]) ?: return null
            val desc = cleanCartolaDescription(m3.groupValues[1], branchSuffixes)
            return ParsedBody(m3.groupValues[2], desc, amount, saldo)
        }

        val mDoc = TAIL_DOC_AND_AMOUNT_REGEX.matchEntire(rest)
        if (mDoc != null) {
            val amount = CmfCreditCardParser.parseClp(mDoc.groupValues[3]) ?: return null
            val desc = cleanCartolaDescription(mDoc.groupValues[1], branchSuffixes)
            return ParsedBody(mDoc.groupValues[2], desc, amount, null)
        }

        val m2 = TAIL_TWO_CLP_REGEX.matchEntire(rest)
        if (m2 != null) {
            val rawFirst = m2.groupValues[2]
            val rawSecond = m2.groupValues[3]
            val firstVal = CmfCreditCardParser.parseClp(rawFirst) ?: return null
            val secondVal = CmfCreditCardParser.parseClp(rawSecond) ?: return null
            val desc = cleanCartolaDescription(m2.groupValues[1], branchSuffixes)
            val firstLooksLikeShortDoc = sameDateFollows && '.' !in rawFirst && '.' in rawSecond
            return if (firstLooksLikeShortDoc) {
                ParsedBody(rawFirst, desc, secondVal, null)
            } else {
                ParsedBody("", desc, firstVal, secondVal)
            }
        }

        val m1 = TAIL_ONE_CLP_REGEX.matchEntire(rest) ?: return null
        val amount = CmfCreditCardParser.parseClp(m1.groupValues[2]) ?: return null
        val desc = cleanCartolaDescription(m1.groupValues[1], branchSuffixes)
        return ParsedBody("", desc, amount, null)
    }

    private fun extractTableLines(lines: List<String>): List<String> {
        val rows = mutableListOf<String>()
        var inTable = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val upper = line.uppercase(Locale.ROOT)
            if (isTableStartLine(upper)) {
                inTable = true
                i++
                continue
            }
            if (!inTable && ROW_DATE_START_REGEX.matches(line) && "SALDO INICIAL" in upper) {
                inTable = true
            }
            if (isTableEndLine(upper)) {
                inTable = false
                i++
                continue
            }
            if (!inTable || line.isBlank() || isTableSubHeader(upper)) {
                i++
                continue
            }
            if (ROW_DATE_START_REGEX.matches(line)) {
                val builder = StringBuilder(line)
                var j = i + 1
                while (
                    j < lines.size &&
                    !TRAILING_AMOUNT_REGEX.containsMatchIn(builder.toString())
                ) {
                    val next = lines[j]
                    val nextUpper = next.uppercase(Locale.ROOT)
                    if (
                        next.isBlank() ||
                        ROW_DATE_START_REGEX.matches(next) ||
                        isTableEndLine(nextUpper) ||
                        isTableStartLine(nextUpper) ||
                        isTableSubHeader(nextUpper)
                    ) {
                        break
                    }
                    builder.append(' ').append(next)
                    j++
                }
                rows.add(builder.toString())
                i = j
            } else {
                i++
            }
        }
        return rows
    }

    private fun isTableStartLine(upper: String): Boolean = "DETALLE DE TRANSACCION" in upper ||
        "DETALLE DE TRANSACCIÓN" in upper

    private fun isTableSubHeader(upper: String): Boolean = upper.startsWith("DIA/MES") ||
        upper.startsWith("DÍA/MES") ||
        upper.startsWith("O CARGOS")

    private fun isTableEndLine(upper: String): Boolean = upper.startsWith("RETENCION A 1 DIA") ||
        upper.startsWith("RETENCIÓN A 1 DÍA") ||
        upper.startsWith("DEPOSITOS CHEQUES") ||
        upper.startsWith("DEPÓSITOS CHEQUES") ||
        upper.startsWith("INFÓRMESE SOBRE LA GARANTÍA") ||
        upper.startsWith("INFORMESE SOBRE LA GARANTIA")

    private fun resolveGroupSigns(
        group: List<RawCartolaRow>,
        prevSaldo: Long?,
        targetSaldo: Long?
    ): List<TipoMovimiento> {
        val guesses = group.map { guessSignFromDescription(it.description) }
        if (prevSaldo == null || targetSaldo == null) {
            return guesses.map { it.tipo }
        }
        val expectedDelta = targetSaldo - prevSaldo
        val heuristicDelta = group.indices.sumOf { i ->
            if (guesses[i].tipo == TipoMovimiento.INGRESO) group[i].amount else -group[i].amount
        }
        if (heuristicDelta == expectedDelta) {
            return guesses.map { it.tipo }
        }
        if (group.size == 1) {
            val amount = group[0].amount
            return when (expectedDelta) {
                amount -> listOf(TipoMovimiento.INGRESO)
                -amount -> listOf(TipoMovimiento.GASTO)
                else -> listOf(guesses[0].tipo)
            }
        }
        if (group.size > MAX_SOLVER_GROUP_SIZE) {
            return guesses.map { it.tipo }
        }

        val suffixMaxAbs = LongArray(group.size + 1)
        for (i in group.lastIndex downTo 0) {
            suffixMaxAbs[i] = suffixMaxAbs[i + 1] + group[i].amount
        }
        val current = BooleanArray(group.size)
        var best: BooleanArray? = null
        var bestCost = Int.MAX_VALUE

        fun dfs(index: Int, sum: Long, cost: Int) {
            if (cost >= bestCost) return
            val remaining = suffixMaxAbs[index]
            if (sum + remaining < expectedDelta || sum - remaining > expectedDelta) return
            if (index == group.size) {
                if (sum == expectedDelta) {
                    bestCost = cost
                    best = current.copyOf()
                }
                return
            }
            val guess = guesses[index]
            val flipCost = if (guess.highConfidence) {
                HIGH_CONFIDENCE_FLIP_COST
            } else {
                LOW_CONFIDENCE_FLIP_COST
            }
            val preferIncome = guess.tipo == TipoMovimiento.INGRESO
            val amount = group[index].amount

            // Explorar primero el signo preferido por heurística
            current[index] = preferIncome
            dfs(index + 1, sum + if (preferIncome) amount else -amount, cost)

            current[index] = !preferIncome
            dfs(index + 1, sum + if (!preferIncome) amount else -amount, cost + flipCost)
        }

        dfs(index = 0, sum = 0L, cost = 0)
        val solved = best ?: return guesses.map { it.tipo }
        return solved.map { isIncome ->
            if (isIncome) TipoMovimiento.INGRESO else TipoMovimiento.GASTO
        }
    }

    private fun guessSignFromDescription(desc: String): SignGuess {
        val u = desc.uppercase(Locale.ROOT)
        val isIncome = "TRASPASO DE:" in u ||
            "TRASPASO DE " in u ||
            "TRANSFERENCIA DE " in u ||
            "TRANSFERENCIA DESDE" in u ||
            "TRANSF. DE " in u ||
            "ABONO" in u ||
            "DEPOSITO" in u ||
            "DEPÓSITO" in u ||
            "REMUNERACION" in u ||
            "REMUNERACIÓN" in u ||
            "DEVOLUCION" in u ||
            "DEVOLUCIÓN" in u ||
            "REVERSA" in u ||
            "REEMBOLSO" in u ||
            "RESCATE" in u
        if (isIncome) return SignGuess(TipoMovimiento.INGRESO, highConfidence = true)

        val isExpense = "TRASPASO A:" in u ||
            "TRASPASO A " in u ||
            "TRANSFERENCIA A " in u ||
            "TRANSF. A " in u ||
            "CARGO " in u ||
            "PAGO " in u ||
            "GIRO " in u ||
            "COMPRA " in u ||
            "INTERESES " in u ||
            "INTERÉS " in u ||
            "IMPUESTO " in u ||
            "COMISION" in u ||
            "COMISIÓN" in u ||
            "AMORTIZACION" in u ||
            "AMORTIZACIÓN" in u ||
            "CHEQUE" in u ||
            "PAC " in u ||
            "PAT " in u ||
            "CUOTA " in u ||
            "SEGURO " in u
        return SignGuess(TipoMovimiento.GASTO, highConfidence = isExpense)
    }

    private fun addCartolaItem(
        movements: MutableList<ParsedStatementMovement>,
        skipped: MutableList<SkippedStatementLine>,
        seenSeeds: MutableMap<String, Int>,
        fileName: String,
        row: RawCartolaRow,
        tipo: TipoMovimiento,
        holderTokens: List<String>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ) {
        if (row.amount <= 0L || row.description.isBlank()) return
        val exclusion = StatementCategorizer.exclusionReasonForCartola(
            description = row.description,
            holderNameTokens = holderTokens
        )
        if (exclusion != null) {
            skipped.add(
                SkippedStatementLine(
                    fileName = fileName,
                    detail = "${row.fechaIso} · ${row.description} (${row.amount})",
                    reason = exclusion
                )
            )
            return
        }
        val category = StatementCategorizer.categorize(
            description = row.description,
            tipo = tipo,
            availableExpenseCategories = expenseCategories,
            availableIncomeCategories = incomeCategories
        )
        val uuid = StatementIdGenerator.nextDeterministicUuid(
            "BCH_CC|${row.fechaIso}|${row.doc}|${tipo.sheetValue}|" +
                "${row.amount}|${row.description.take(30)}",
            seenSeeds
        )
        movements.add(
            ParsedStatementMovement(
                idUuid = uuid,
                fechaIso = row.fechaIso,
                descripcion = row.description,
                montoClp = row.amount,
                tipoMovimiento = tipo,
                categoria = category,
                sourceLabel = "Banco de Chile · Cartola",
                sourceFileName = fileName
            )
        )
    }

    private fun extractHolderName(lines: List<String>): String? {
        for (i in lines.indices) {
            val line = lines[i]
            val upper = line.uppercase(Locale.ROOT)
            if (!upper.startsWith("SR(A)(ES)") && !upper.startsWith("SR(A)")) continue

            val sameLineRemainder = line
                .substringAfter(")", "")
                .replace(HOLDER_TRAILING_CREDIT_REGEX, "")
                .trim()
            if (sameLineRemainder.length >= 6 && sameLineRemainder.none { it.isDigit() }) {
                return sameLineRemainder
            }
            for (j in i + 1 until minOf(i + 4, lines.size)) {
                val candidate = lines[j]
                    .replace(HOLDER_TRAILING_CREDIT_REGEX, "")
                    .trim()
                if (candidate.isBlank() || "@" in candidate) continue
                if (candidate.length >= 6 && candidate.none { it.isDigit() }) {
                    return candidate
                }
            }
        }
        return null
    }

    private fun extractPeriodDate(text: String, regex: Regex): LocalDate? {
        val raw = regex.find(text)?.groupValues?.getOrNull(1) ?: return null
        val iso = CmfCreditCardParser.normalizeDateDmy(raw) ?: return null
        return runCatching { LocalDate.parse(iso) }.getOrNull()
    }

    private fun resolveRowDateIso(
        dayMonth: String,
        desdeDate: LocalDate?,
        hastaDate: LocalDate?
    ): String? {
        val parts = dayMonth.split('/')
        val day = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val month = parts.getOrNull(1)?.toIntOrNull() ?: return null
        val year = when {
            desdeDate != null && hastaDate != null -> {
                if (desdeDate.year == hastaDate.year) {
                    hastaDate.year
                } else if (month >= desdeDate.monthValue) {
                    desdeDate.year
                } else {
                    hastaDate.year
                }
            }

            hastaDate != null -> hastaDate.year

            desdeDate != null -> desdeDate.year

            else -> DateTimeUtils.todaySantiago().year
        }
        return runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
    }

    private fun buildBranchSuffixes(lines: List<String>): List<String> {
        val suffixes = LinkedHashSet<String>()
        for (line in lines) {
            val match = HEADER_OFFICE_REGEX.find(line) ?: continue
            val rawOffice = match.groupValues[1]
                .replace(OFFICE_SERVICE_SUFFIX_REGEX, "")
                .trim()
                .uppercase(Locale.ROOT)
            if (rawOffice.length >= 3) {
                suffixes.add(rawOffice)
                if (rawOffice.startsWith("OFICINA ")) {
                    val shortName = rawOffice.removePrefix("OFICINA ").trim()
                    if (shortName.isNotBlank()) {
                        suffixes.add("OF. $shortName")
                        suffixes.add("OF $shortName")
                        val firstWord = shortName.substringBefore(' ')
                        if (firstWord.length >= 3) {
                            suffixes.add("OF. $firstWord")
                        }
                    }
                }
            }
            break
        }
        suffixes.addAll(FIXED_BRANCH_SUFFIXES)
        return suffixes.sortedByDescending { it.length }
    }

    private fun cleanCartolaDescription(rawBody: String, branchSuffixes: List<String>): String {
        var text = rawBody.trim()
        val upper = text.uppercase(Locale.ROOT)
        var stripped = false
        for (suffix in branchSuffixes) {
            if (upper.endsWith(" $suffix") && text.length > suffix.length + 1) {
                text = text.dropLast(suffix.length + 1).trim()
                stripped = true
                break
            }
        }
        if (!stripped) {
            val candidate = text.replace(GENERIC_OFFICE_SUFFIX_REGEX, "").trim()
            if (candidate.isNotBlank()) {
                text = candidate
            }
        }
        return StatementCategorizer.cleanDescription(text)
    }
}
