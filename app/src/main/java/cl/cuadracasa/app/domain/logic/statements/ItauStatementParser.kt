package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Parser para Banco Itaú Chile:
 * - Estado de Cuenta Tarjeta de Crédito (formato 2024-2025 y formato 2025-2026).
 * - Cartola Cuenta Corriente (formato antiguo, Cartola Histórica y Estado de Cuenta Personal).
 */
object ItauStatementParser : BankStatementParser {

    override val bankName: String = "Banco Itaú"

    private val TC_DATE_REGEX = Regex(
        "FECHA\\s+(?:DE\\s+)?ESTADO\\s+DE\\s+CUENTA:?\\s*(\\d{2}/\\d{2}/\\d{4})",
        RegexOption.IGNORE_CASE
    )
    private val TC_ROW_REGEX = Regex(
        "^(?:[A-Za-zÁÉÍÓÚÑáéíóúñ.\\s]{2,22}?\\s+)?" +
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
    private val CLP_NUMBER_REGEX = Regex("-?\\d{1,3}(?:\\.\\d{3})+|-?\\d+")

    override fun supports(fileName: String, text: String): Boolean {
        val upper = text.uppercase()
        val upperFile = fileName.uppercase()
        val mentionsItau = "ITAU" in upper || "ITAÚ" in upper || "ITAU" in upperFile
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
        val upper = text.uppercase()
        val isCreditCard = "ESTADO DE CUENTA NACIONAL" in upper ||
            "TARJETA DE CRÉDITO" in upper ||
            "TARJETA DE CREDITO" in upper
        return if (isCreditCard) {
            parseCreditCard(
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

    private fun parseCreditCard(
        fileName: String,
        text: String,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult {
        val nationalText = text.split(
            Regex("ESTADO DE CUENTA INTERNACIONAL", RegexOption.IGNORE_CASE),
            limit = 2
        ).first()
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
            val upper = line.uppercase()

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
            val ref = match.groupValues[2].trim()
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

            var descClean = StatementCategorizer.cleanDescription(rawDesc)
            if ("686 0888" in rawDesc && "3475" in rawDesc) {
                descClean = "Impuesto Decreto Ley 3475"
            } else if (descClean.isBlank()) {
                descClean = "Cargo tarjeta de crédito"
            }

            val cargoMes = if (cuotaDen <= 1) {
                m1
            } else {
                TAIL_CLP_REGEX.find(tail)?.groupValues?.getOrNull(1)?.let(::parseClp)
                    ?: (m1.toDouble() / cuotaDen.toDouble()).roundToLong()
            }

            if ("MONTO CANCELADO" in descClean.uppercase()) {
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
                "ITAU_TC|$ref|$opDateIso|$cuota|$cargoMes|${descClean.take(30)}",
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
                    sourceLabel = "Itaú · TC",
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

    private fun parseCartola(
        fileName: String,
        text: String,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): StatementParseResult {
        // Descartar sección de Línea de Crédito para no duplicar cargos/abonos espejo
        val checkingText = text.split(
            Regex("ESTADO DE L[IÍ]NEA DE CR[EÉ]DITO", RegexOption.IGNORE_CASE),
            limit = 2
        ).first()
        val lines = checkingText.lines()
        val holderTokens = StatementCategorizer.extractHolderTokens(extractHolderName(lines))

        val isHist = "CARTOLA HISTÓRICA" in checkingText.uppercase() ||
            "CARTOLA HISTORICA" in checkingText.uppercase()

        val movements = mutableListOf<ParsedStatementMovement>()
        val skipped = mutableListOf<SkippedStatementLine>()
        val seenSeeds = HashMap<String, Int>()

        if (isHist) {
            val year = resolveStatementYear(fileName, checkingText)
            for (rawLine in lines) {
                val match = HIST_ROW_REGEX.matchEntire(rawLine.trim()) ?: continue
                val dm = match.groupValues[1].split("/")
                val day = dm.getOrNull(0)?.toIntOrNull() ?: continue
                val month = dm.getOrNull(1)?.toIntOrNull() ?: continue
                val fechaIso = runCatching { LocalDate.of(year, month, day).toString() }
                    .getOrNull() ?: continue
                val oper = match.groupValues[2]
                val desc = StatementCategorizer.cleanDescription(match.groupValues[3])
                val cargo = parseClp(match.groupValues[4]) ?: 0L
                val abono = parseClp(match.groupValues[5]) ?: 0L
                val amount = if (cargo > 0L) cargo else abono
                val tipo = if (cargo > 0L) TipoMovimiento.GASTO else TipoMovimiento.INGRESO

                addCartolaItem(
                    movements = movements,
                    skipped = skipped,
                    seenSeeds = seenSeeds,
                    fileName = fileName,
                    fechaIso = fechaIso,
                    oper = oper,
                    desc = desc,
                    amount = amount,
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
                val fechaIso = normalizeDateDmy(match.groupValues[1]) ?: continue
                val oper = match.groupValues[2].ifBlank { "0" }
                val rest = match.groupValues[5].trim()

                val two = REST_TWO_AMOUNTS_REGEX.matchEntire(rest)
                val one = if (two == null) REST_ONE_AMOUNT_REGEX.matchEntire(rest) else null
                val desc: String
                val monto: Long
                val saldo: Long
                when {
                    two != null -> {
                        desc = StatementCategorizer.cleanDescription(two.groupValues[1])
                        monto = parseClp(two.groupValues[2]) ?: continue
                        saldo = parseClp(two.groupValues[3]) ?: continue
                    }

                    one != null -> {
                        desc = StatementCategorizer.cleanDescription(one.groupValues[1])
                        monto = parseClp(one.groupValues[2]) ?: continue
                        saldo = 0L
                    }

                    else -> continue
                }

                val tipo = when {
                    prevSaldo != null && prevSaldo - monto == saldo -> TipoMovimiento.GASTO
                    prevSaldo != null && prevSaldo + monto == saldo -> TipoMovimiento.INGRESO
                    else -> inferTipoFromDescription(desc)
                }
                prevSaldo = saldo

                addCartolaItem(
                    movements = movements,
                    skipped = skipped,
                    seenSeeds = seenSeeds,
                    fileName = fileName,
                    fechaIso = fechaIso,
                    oper = oper,
                    desc = desc,
                    amount = monto,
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

    private fun addCartolaItem(
        movements: MutableList<ParsedStatementMovement>,
        skipped: MutableList<SkippedStatementLine>,
        seenSeeds: MutableMap<String, Int>,
        fileName: String,
        fechaIso: String,
        oper: String,
        desc: String,
        amount: Long,
        tipo: TipoMovimiento,
        holderTokens: List<String>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ) {
        if (amount <= 0L || desc.isBlank()) return
        val exclusion = StatementCategorizer.exclusionReasonForCartola(desc, holderTokens)
        if (exclusion != null) {
            skipped.add(
                SkippedStatementLine(
                    fileName = fileName,
                    detail = "$fechaIso · $desc ($amount)",
                    reason = exclusion
                )
            )
            return
        }

        val category = StatementCategorizer.categorize(
            description = desc,
            tipo = tipo,
            availableExpenseCategories = expenseCategories,
            availableIncomeCategories = incomeCategories
        )
        val uuid = StatementIdGenerator.nextDeterministicUuid(
            "ITAU_CC|$fechaIso|$oper|${tipo.sheetValue}|$amount|${desc.take(30)}",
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
                sourceLabel = "Itaú · Cartola",
                sourceFileName = fileName
            )
        )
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
                return parseClp(last)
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

    private fun inferTipoFromDescription(desc: String): TipoMovimiento {
        val u = desc.uppercase()
        val looksLikeIncome = "TRANSFERENCIA DE " in u ||
            "TRANSF. DE " in u ||
            "REMUNERACION" in u ||
            "ABONO" in u ||
            "DEVOLUCION" in u ||
            "DEPOSITO" in u ||
            "PAGO PROVEEDORES" in u
        return if (looksLikeIncome) TipoMovimiento.INGRESO else TipoMovimiento.GASTO
    }

    private fun normalizeDateDmy(raw: String): String? {
        val parts = raw.trim().split("/")
        if (parts.size != 3) return null
        val day = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        var year = parts[2].toIntOrNull() ?: return null
        if (year < 100) year += 2000
        return runCatching { LocalDate.of(year, month, day).toString() }.getOrNull()
    }

    private fun parseClp(raw: String): Long? {
        val clean = raw.replace("$", "").replace(" ", "").replace(".", "").trim()
        return clean.toLongOrNull()
    }
}
