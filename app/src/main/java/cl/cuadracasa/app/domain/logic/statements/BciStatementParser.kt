package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.domain.model.TipoMovimiento

/**
 * Parser para Banco BCI Chile:
 * - Estado de Cuenta Nacional Tarjeta de Crédito (formato 2024–2025 y formato 2025–2026).
 * - Cartola de Cuenta Corriente BCI Personas (PDF con filas envueltas y Resumen del Período).
 */
object BciStatementParser : BankStatementParser {

    override val bankName: String = "Banco BCI"

    private const val BCI_CARD_BLOCK_PHONE = "800 201 090"
    private const val BCI_PO_BOX = "CASILLA 136-D"

    private val DATE_START_REGEX = Regex("^(\\d{2}/\\d{2}/\\d{4})\\s+(.+)$")
    private val TAIL_WITH_DOC_REGEX = Regex(
        "^(.+?)\\s+(\\d+)\\s+(\\d{1,3}(?:\\.\\d{3})*)\\s+(-?\\d{1,3}(?:\\.\\d{3})*)$"
    )
    private val TAIL_WITHOUT_DOC_REGEX = Regex(
        "^(.+?)\\s+(\\d{1,3}(?:\\.\\d{3})*)\\s+(-?\\d{1,3}(?:\\.\\d{3})*)$"
    )
    private val RESUMEN_EQUATION_REGEX = Regex(
        "(-?\\d{1,3}(?:\\.\\d{3})*)\\s*-\\s*(\\d{1,3}(?:\\.\\d{3})*)\\s*\\+\\s*" +
            "(\\d{1,3}(?:\\.\\d{3})*)\\s*=\\s*(-?\\d{1,3}(?:\\.\\d{3})*)"
    )
    private val HOLDER_REGEX = Regex(
        "Sr\\(a\\)\\s+(.+?)\\s+N[°º]\\s*CUENTA",
        RegexOption.IGNORE_CASE
    )
    private val OFFICE_REGEX = Regex(
        "^OFICINA:\\s*(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val PERIOD_LINE_REGEX = Regex(
        "^\\d{2}-\\d{2}-\\d{4}\\s+al\\s+",
        RegexOption.IGNORE_CASE
    )

    private val FIXED_BRANCH_PREFIXES = listOf(
        "OF CENTRAL",
        "OF CENTRA",
        "UGCA AUT",
        "OF VIRT U",
        "OF VIRTU",
        "INTERNET"
    )

    override fun supports(fileName: String, text: String): Boolean {
        val upperFile = fileName.uppercase()
        if (upperFile.endsWith(".CSV") ||
            upperFile.endsWith(".TSV") ||
            upperFile.endsWith(".TXT")
        ) {
            return false
        }
        val upper = text.uppercase()
        val mentionsItau = "ITAU" in upper || "ITAÚ" in upper || "686 0888" in upper
        if (mentionsItau) return false

        val looksLikeBciCartola = "CARTOLA DE CUENTA CORRIENTE" in upper && (
            "BCI" in upper ||
                "BCI.CL" in upper ||
                BCI_PO_BOX in upper ||
                "LINEA DE SOBREGIRO" in upper ||
                "BCI" in upperFile
            )
        if (looksLikeBciCartola) return true

        val looksLikeCreditCard = "ESTADO DE CUENTA NACIONAL" in upper ||
            "TARJETA DE CRÉDITO" in upper ||
            "TARJETA DE CREDITO" in upper
        val hasBciTcFingerprint = BCI_CARD_BLOCK_PHONE in upper ||
            "BANCO BCI" in upper ||
            "BANCO DE CREDITO E INVERSIONES" in upper ||
            "BANCO DE CRÉDITO E INVERSIONES" in upper ||
            "BCI.CL" in upper ||
            "BCI" in upperFile
        return looksLikeCreditCard && hasBciTcFingerprint
    }

    override fun parse(
        fileName: String,
        text: String,
        availableExpenseCategories: List<String>,
        availableIncomeCategories: List<String>
    ): StatementParseResult {
        val upper = text.uppercase()
        val isCartola = "CARTOLA DE CUENTA CORRIENTE" in upper
        val isCreditCard = !isCartola && (
            "ESTADO DE CUENTA NACIONAL" in upper ||
                "TARJETA DE CRÉDITO" in upper ||
                "TARJETA DE CREDITO" in upper
            )
        return if (isCreditCard) {
            CmfCreditCardParser.parse(
                bankName = bankName,
                sourceLabel = "BCI · TC",
                uuidPrefix = "BCI_TC",
                fileName = fileName,
                text = text,
                expenseCategories = availableExpenseCategories,
                incomeCategories = availableIncomeCategories,
                normalizeRefSpaces = true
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
        val lines = text.lines().map { it.trim() }
        val holderTokens = StatementCategorizer.extractHolderTokens(extractHolderName(lines))
        val branchPrefixes = buildBranchPrefixes(lines)
        var prevSaldo = extractSaldoAnterior(lines)

        val records = extractLogicalRows(lines)
        val movements = mutableListOf<ParsedStatementMovement>()
        val skipped = mutableListOf<SkippedStatementLine>()
        val seenSeeds = HashMap<String, Int>()

        for (record in records) {
            val dateMatch = DATE_START_REGEX.matchEntire(record) ?: continue
            val fechaIso = CmfCreditCardParser.normalizeDateDmy(dateMatch.groupValues[1])
                ?: continue
            val rest = dateMatch.groupValues[2].trim()

            val withDoc = TAIL_WITH_DOC_REGEX.matchEntire(rest)
            val withoutDoc = if (withDoc == null) TAIL_WITHOUT_DOC_REGEX.matchEntire(rest) else null
            val rawBody: String
            val doc: String
            val monto: Long
            val saldo: Long
            when {
                withDoc != null -> {
                    rawBody = withDoc.groupValues[1].trim()
                    doc = withDoc.groupValues[2]
                    monto = CmfCreditCardParser.parseClp(withDoc.groupValues[3]) ?: continue
                    saldo = CmfCreditCardParser.parseClp(withDoc.groupValues[4]) ?: continue
                }

                withoutDoc != null -> {
                    rawBody = withoutDoc.groupValues[1].trim()
                    doc = "0"
                    monto = CmfCreditCardParser.parseClp(withoutDoc.groupValues[2]) ?: continue
                    saldo = CmfCreditCardParser.parseClp(withoutDoc.groupValues[3]) ?: continue
                }

                else -> continue
            }

            if (monto <= 0L) {
                prevSaldo = saldo
                continue
            }

            val desc = cleanBciCartolaDescription(rawBody, doc, branchPrefixes)
            val tipo = when {
                prevSaldo != null && prevSaldo - monto == saldo -> TipoMovimiento.GASTO
                prevSaldo != null && prevSaldo + monto == saldo -> TipoMovimiento.INGRESO
                else -> inferTipoFromDescription(desc)
            }
            prevSaldo = saldo

            if (desc.isBlank()) continue
            val exclusion = StatementCategorizer.exclusionReasonForCartola(desc, holderTokens)
            if (exclusion != null) {
                skipped.add(
                    SkippedStatementLine(
                        fileName = fileName,
                        detail = "$fechaIso · $desc ($monto)",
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
                "BCI_CC|$fechaIso|$doc|${tipo.sheetValue}|$monto|${desc.take(30)}",
                seenSeeds
            )
            movements.add(
                ParsedStatementMovement(
                    idUuid = uuid,
                    fechaIso = fechaIso,
                    descripcion = desc,
                    montoClp = monto,
                    tipoMovimiento = tipo,
                    categoria = category,
                    sourceLabel = "BCI · Cartola",
                    sourceFileName = fileName
                )
            )
        }

        return StatementParseResult(
            bankName = bankName,
            sourceKind = StatementSourceKind.CUENTA_CORRIENTE,
            movements = movements,
            skipped = skipped
        )
    }

    private fun extractLogicalRows(lines: List<String>): List<String> {
        val records = mutableListOf<String>()
        var inTable = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val upper = line.uppercase()
            if (isTableHeaderLine(upper)) {
                inTable = true
                i++
                continue
            }
            if (isSectionEndLine(upper)) {
                inTable = false
                i++
                continue
            }
            if (!inTable || line.isBlank() || isRepeatedHeaderOrFooter(line, upper)) {
                i++
                continue
            }
            if (DATE_START_REGEX.matches(line)) {
                val builder = StringBuilder(line)
                var j = i + 1
                while (j < lines.size) {
                    val next = lines[j]
                    val nextUpper = next.uppercase()
                    if (
                        next.isBlank() ||
                        DATE_START_REGEX.matches(next) ||
                        isSectionEndLine(nextUpper) ||
                        isRepeatedHeaderOrFooter(next, nextUpper)
                    ) {
                        break
                    }
                    builder.append(' ').append(next)
                    j++
                }
                records.add(builder.toString())
                i = j
            } else {
                i++
            }
        }
        return records
    }

    private fun isTableHeaderLine(upper: String): Boolean =
        upper.startsWith("FECHA SUCURSAL DESCRIPCION") ||
            upper.startsWith("FECHA SUCURSAL DESCRIPCIÓN")

    private fun isSectionEndLine(upper: String): Boolean =
        upper.startsWith("RESUMEN DEL PERIODO") ||
            upper.startsWith("RESUMEN DEL PERÍODO") ||
            upper.startsWith("CONSIDERAMOS APROBADO") ||
            upper.startsWith("RETENCIONES SALDO DISPONIBLE")

    private fun isRepeatedHeaderOrFooter(line: String, upper: String): Boolean =
        line.startsWith("http://", ignoreCase = true) ||
            line.startsWith("https://", ignoreCase = true) ||
            upper.startsWith("CHEQUES Y") ||
            upper.startsWith("N° DE OTROS") ||
            upper.startsWith("Nº DE OTROS") ||
            isTableHeaderLine(upper) ||
            "BCI- CARTOLA DE CUENTA CORRIENTE" in upper ||
            PERIOD_LINE_REGEX.containsMatchIn(line) ||
            RESUMEN_EQUATION_REGEX.containsMatchIn(line)

    private fun extractHolderName(lines: List<String>): String? {
        for (line in lines) {
            val match = HOLDER_REGEX.find(line)
            if (match != null) {
                val name = match.groupValues[1].trim()
                if (name.isNotBlank()) return name
            }
        }
        return null
    }

    private fun buildBranchPrefixes(lines: List<String>): List<String> {
        val prefixes = LinkedHashSet<String>()
        for (line in lines) {
            val match = OFFICE_REGEX.matchEntire(line) ?: continue
            val office = match.groupValues[1].trim().uppercase()
            if (office.length >= 3) {
                prefixes.add(office)
                // La columna SUCURSAL de BCI trunca el nombre de la oficina a 9 caracteres
                if (office.length > 9) {
                    prefixes.add(office.take(9).trim())
                }
            }
            break
        }
        prefixes.addAll(FIXED_BRANCH_PREFIXES)
        return prefixes.sortedByDescending { it.length }
    }

    private fun extractSaldoAnterior(lines: List<String>): Long? {
        for (line in lines) {
            val match = RESUMEN_EQUATION_REGEX.find(line) ?: continue
            return CmfCreditCardParser.parseClp(match.groupValues[1])
        }
        return null
    }

    private fun cleanBciCartolaDescription(
        rawBody: String,
        doc: String,
        branchPrefixes: List<String>
    ): String {
        var text = rawBody.trim()
        val upper = text.uppercase()
        for (prefix in branchPrefixes) {
            if (upper.startsWith("$prefix ")) {
                text = text.substring(prefix.length).trim()
                break
            }
        }
        if (doc.length >= 4 && doc != "0" && text.endsWith(" $doc")) {
            text = text.removeSuffix(" $doc").trim()
        }
        return StatementCategorizer.cleanDescription(text)
    }

    private fun inferTipoFromDescription(desc: String): TipoMovimiento {
        val u = desc.uppercase()
        val looksLikeIncome = "TRANSFER DE " in u ||
            "TRANSFERENCIA DE " in u ||
            "TRANSF. DE " in u ||
            "ABONO" in u ||
            "PAGO RECIBIDO" in u ||
            "REMUNERACION" in u ||
            "DEVOLUCION" in u ||
            "DEPOSITO" in u
        return if (looksLikeIncome) TipoMovimiento.INGRESO else TipoMovimiento.GASTO
    }
}
