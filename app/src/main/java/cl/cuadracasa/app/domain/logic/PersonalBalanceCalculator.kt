package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

data class PersonalBalanceData(
    val personEmail: String,
    val personDisplayName: String,
    val selectedYear: Int,
    val selectedMonth: String?,
    val isWholeYear: Boolean,
    val periodKey: String,
    val periodLabel: String,
    val availableYears: List<Int>,
    val totalMovimientosCount: Int,
    // Flujo de cuenta (para verificar contra el saldo del banco)
    val ingresosClp: Long,
    val transferenciasRecibidasClp: Long,
    val totalEntradasClp: Long,
    val gastosPagadosClp: Long,
    val transferenciasEnviadasClp: Long,
    val totalSalidasClp: Long,
    val flujoNetoClp: Long,
    val tasaAhorroFlujoPct: Double?,
    // Tu gasto real (lo que te corresponde en el período)
    val gastoRealIndividualClp: Long,
    val gastoRealCompartidoClp: Long,
    val gastoRealTotalClp: Long,
    val diferenciaPagadoVsRealClp: Long,
    val tasaAhorroRealPct: Double?,
    // Serie anual (Ene..Dic) de flujo bancario de la persona
    val historialAnual: List<ResumenMensual>,
    // Desglose por categoría (tanto por lo pagado como por gasto real)
    val categoriasPagado: List<CategoriaGastoResumen>,
    val categoriasGastoReal: List<CategoriaGastoResumen>,
    // Estadísticas del año
    val promedioMensualSalidasClp: Long,
    val mesesConActividadSalidas: Int
)

object PersonalBalanceCalculator {

    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    fun resolveMembers(
        integrantes: List<Integrante>,
        movimientos: List<Movimiento>
    ): List<Integrante> {
        val byKey = LinkedHashMap<String, Integrante>()
        integrantes.forEach { member ->
            val email = member.email.trim()
            val key = email.lowercase(Locale.ROOT)
            if (key.isNotBlank() && !byKey.containsKey(key)) {
                byKey[key] = member.copy(email = email)
            }
        }
        movimientos.forEach { mov ->
            val email = mov.pagadoPor.trim()
            val key = email.lowercase(Locale.ROOT)
            if (key.isNotBlank() && !byKey.containsKey(key)) {
                val fallbackName = email.substringBefore('@')
                    .replaceFirstChar { it.uppercase() }
                byKey[key] = Integrante(email = email, nombre = fallbackName)
            }
        }
        return byKey.values.toList()
    }

    fun availableYearsForPerson(movimientos: List<Movimiento>, personEmail: String): List<Int> {
        val personKey = personEmail.trim().lowercase(Locale.ROOT)
        val parsedDetalles = buildDetalleCache(movimientos)
        return availableYearsForPersonInternal(movimientos, personKey, parsedDetalles)
    }

    private fun availableYearsForPersonInternal(
        movimientos: List<Movimiento>,
        personKey: String,
        parsedDetalles: Map<Movimiento, Map<String, Double>>
    ): List<Int> {
        val personYears = if (personKey.isBlank()) {
            emptyList()
        } else {
            movimientos
                .filter { touchesPerson(it, personKey, parsedDetalles) }
                .mapNotNull { ResumenCalculator.resolveMesAnio(it).take(4).toIntOrNull() }
                .filter { it in 1990..2150 }
                .distinct()
                .sortedDescending()
        }
        return personYears.ifEmpty { ResumenCalculator.availableYears(movimientos) }
    }

    fun calcular(
        movimientos: List<Movimiento>,
        integrantes: List<Integrante>,
        personEmail: String,
        selectedYear: Int? = null,
        selectedMonth: String? = null,
        wholeYear: Boolean = true,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): PersonalBalanceData {
        val resolvedMembers = resolveMembers(integrantes, movimientos)
        val personKey = personEmail.trim().lowercase(Locale.ROOT)
        val member = resolvedMembers.firstOrNull {
            it.email.trim().lowercase(Locale.ROOT) == personKey
        }
        val canonicalEmail = member?.email ?: personEmail.trim()
        val displayName = member?.displayName
            ?: canonicalEmail.substringBefore('@').replaceFirstChar { it.uppercase() }

        val parsedDetalles = buildDetalleCache(movimientos)
        val years = availableYearsForPersonInternal(movimientos, personKey, parsedDetalles)
        val effectiveYear = selectedYear
            ?: years.firstOrNull()
            ?: today.year

        val parsedSelectedYm = selectedMonth?.trim()
            ?.takeIf { it.length == 7 && it.startsWith("$effectiveYear-") }
            ?.let { runCatching { YearMonth.parse(it, monthFormatter) }.getOrNull() }
        val normalizedMonth = parsedSelectedYm?.format(monthFormatter)
        val effectiveWholeYear = wholeYear || parsedSelectedYm == null

        val periodKey = if (effectiveWholeYear || normalizedMonth == null) {
            effectiveYear.toString()
        } else {
            normalizedMonth
        }
        val periodLabel = if (effectiveWholeYear) {
            "Año $effectiveYear"
        } else {
            "${ResumenCalculator.fullSpanishMonth(parsedSelectedYm.month)} ${parsedSelectedYm.year}"
        }

        val movsByMonth = movimientos.groupBy { ResumenCalculator.resolveMesAnio(it) }
        val yearMonths = (1..12).map { monthNum -> YearMonth.of(effectiveYear, monthNum) }

        val monthlyFlows = LinkedHashMap<String, BankFlowResult>(12)
        val historialAnual = yearMonths.map { ym ->
            val key = ym.format(monthFormatter)
            val monthMovs = movsByMonth[key].orEmpty()
            val flow = computeBankFlow(monthMovs, personKey, parsedDetalles)
            monthlyFlows[key] = flow
            ResumenMensual(
                mesAnio = key,
                shortLabel = ResumenCalculator.shortSpanishMonth(ym.month),
                fullLabel = "${ResumenCalculator.fullSpanishMonth(ym.month)} ${ym.year}",
                ingresosClp = flow.totalEntradasClp,
                gastosClp = flow.totalSalidasClp
            )
        }

        val periodMovs = if (effectiveWholeYear) {
            yearMonths.flatMap { ym -> movsByMonth[ym.format(monthFormatter)].orEmpty() }
        } else {
            movsByMonth[normalizedMonth].orEmpty()
        }

        val flow = if (effectiveWholeYear) {
            aggregateBankFlows(monthlyFlows.values)
        } else {
            monthlyFlows[normalizedMonth] ?: computeBankFlow(periodMovs, personKey, parsedDetalles)
        }
        val realSpend = computeRealSpend(periodMovs, personKey, parsedDetalles)

        val flujoNeto = flow.totalEntradasClp - flow.totalSalidasClp
        val tasaAhorroFlujo = if (flow.totalEntradasClp > 0L) {
            (flujoNeto.toDouble() / flow.totalEntradasClp.toDouble()) * 100.0
        } else {
            null
        }
        val tasaAhorroReal = if (flow.ingresosClp > 0L) {
            ((flow.ingresosClp - realSpend.totalClp).toDouble() / flow.ingresosClp.toDouble()) *
                100.0
        } else {
            null
        }

        val monthsWithOutflow = historialAnual.filter { it.gastosClp > 0L }
        val avgOutflow = if (monthsWithOutflow.isNotEmpty()) {
            (monthsWithOutflow.sumOf { it.gastosClp }.toDouble() / monthsWithOutflow.size)
                .roundToLong()
        } else {
            0L
        }

        val personMovsCount = periodMovs.count { touchesPerson(it, personKey, parsedDetalles) }

        return PersonalBalanceData(
            personEmail = canonicalEmail,
            personDisplayName = displayName,
            selectedYear = effectiveYear,
            selectedMonth = if (effectiveWholeYear) null else normalizedMonth,
            isWholeYear = effectiveWholeYear,
            periodKey = periodKey,
            periodLabel = periodLabel,
            availableYears = years.ifEmpty { listOf(effectiveYear) },
            totalMovimientosCount = personMovsCount,
            ingresosClp = flow.ingresosClp,
            transferenciasRecibidasClp = flow.transferenciasRecibidasClp,
            totalEntradasClp = flow.totalEntradasClp,
            gastosPagadosClp = flow.gastosPagadosClp,
            transferenciasEnviadasClp = flow.transferenciasEnviadasClp,
            totalSalidasClp = flow.totalSalidasClp,
            flujoNetoClp = flujoNeto,
            tasaAhorroFlujoPct = tasaAhorroFlujo,
            gastoRealIndividualClp = realSpend.individualClp,
            gastoRealCompartidoClp = realSpend.compartidoClp,
            gastoRealTotalClp = realSpend.totalClp,
            diferenciaPagadoVsRealClp = flow.gastosPagadosClp - realSpend.totalClp,
            tasaAhorroRealPct = tasaAhorroReal,
            historialAnual = historialAnual,
            categoriasPagado = buildCategories(flow.gastosPagadosByCategory, flow.gastosPagadosClp),
            categoriasGastoReal = buildCategories(realSpend.byCategory, realSpend.totalClp),
            promedioMensualSalidasClp = avgOutflow,
            mesesConActividadSalidas = monthsWithOutflow.size
        )
    }

    private data class BankFlowResult(
        val ingresosClp: Long,
        val transferenciasRecibidasClp: Long,
        val gastosPagadosClp: Long,
        val transferenciasEnviadasClp: Long,
        val gastosPagadosByCategory: Map<String, Long>
    ) {
        val totalEntradasClp: Long get() = ingresosClp + transferenciasRecibidasClp
        val totalSalidasClp: Long get() = gastosPagadosClp + transferenciasEnviadasClp
    }

    private data class RealSpendResult(
        val individualClp: Long,
        val compartidoClp: Long,
        val byCategory: Map<String, Long>
    ) {
        val totalClp: Long get() = individualClp + compartidoClp
    }

    private fun buildDetalleCache(
        movimientos: List<Movimiento>
    ): Map<Movimiento, Map<String, Double>> {
        val cache = java.util.IdentityHashMap<Movimiento, Map<String, Double>>(movimientos.size)
        for (mov in movimientos) {
            if (mov.tipoMovimiento != TipoMovimiento.INGRESO &&
                mov.detalleRepartoJson.isNotBlank()
            ) {
                cache[mov] = RepartoCalculator.fromJson(mov.detalleRepartoJson)
            }
        }
        return cache
    }

    private fun aggregateBankFlows(flows: Collection<BankFlowResult>): BankFlowResult {
        var ingresos = 0L
        var transRecibidas = 0L
        var gastosPagados = 0L
        var transEnviadas = 0L
        val pagadosByCat = LinkedHashMap<String, Pair<String, Long>>()

        for (flow in flows) {
            ingresos += flow.ingresosClp
            transRecibidas += flow.transferenciasRecibidasClp
            gastosPagados += flow.gastosPagadosClp
            transEnviadas += flow.transferenciasEnviadasClp
            for ((catName, amount) in flow.gastosPagadosByCategory) {
                val key = catName.lowercase(Locale.ROOT)
                val existing = pagadosByCat[key]
                pagadosByCat[key] = if (existing == null) {
                    catName to amount
                } else {
                    existing.first to (existing.second + amount)
                }
            }
        }
        return BankFlowResult(
            ingresosClp = ingresos,
            transferenciasRecibidasClp = transRecibidas,
            gastosPagadosClp = gastosPagados,
            transferenciasEnviadasClp = transEnviadas,
            gastosPagadosByCategory = pagadosByCat.values.associate { it }
        )
    }

    private fun computeBankFlow(
        movimientos: List<Movimiento>,
        personKey: String,
        parsedDetalles: Map<Movimiento, Map<String, Double>>
    ): BankFlowResult {
        if (personKey.isBlank()) {
            return BankFlowResult(0L, 0L, 0L, 0L, emptyMap())
        }
        var ingresos = 0L
        var transRecibidas = 0L
        var gastosPagados = 0L
        var transEnviadas = 0L
        val pagadosByCat = LinkedHashMap<String, Pair<String, Long>>()

        for (mov in movimientos) {
            val isPayer = mov.pagadoPor.trim().lowercase(Locale.ROOT) == personKey
            when (mov.tipoMovimiento) {
                TipoMovimiento.INGRESO -> {
                    if (isPayer) ingresos += mov.montoClp
                }

                TipoMovimiento.GASTO -> {
                    if (isPayer) {
                        gastosPagados += mov.montoClp
                        val displayName = mov.categoria.trim().ifBlank { "Sin categoría" }
                        val key = displayName.lowercase(Locale.ROOT)
                        val existing = pagadosByCat[key]
                        pagadosByCat[key] = if (existing == null) {
                            displayName to mov.montoClp
                        } else {
                            existing.first to (existing.second + mov.montoClp)
                        }
                    }
                }

                TipoMovimiento.TRANSFERENCIA -> {
                    if (isPayer) transEnviadas += mov.montoClp
                    val detalle = parsedDetalles[mov].orEmpty()
                    if (detalle.isNotEmpty()) {
                        val shares = RepartoCalculator.distribuirMovimientoClp(mov, detalle)
                        transRecibidas += shares[personKey] ?: 0L
                    }
                }
            }
        }

        return BankFlowResult(
            ingresosClp = ingresos,
            transferenciasRecibidasClp = transRecibidas,
            gastosPagadosClp = gastosPagados,
            transferenciasEnviadasClp = transEnviadas,
            gastosPagadosByCategory = pagadosByCat.values.associate { it }
        )
    }

    private fun computeRealSpend(
        movimientos: List<Movimiento>,
        personKey: String,
        parsedDetalles: Map<Movimiento, Map<String, Double>>
    ): RealSpendResult {
        if (personKey.isBlank()) {
            return RealSpendResult(0L, 0L, emptyMap())
        }
        var individual = 0L
        var compartido = 0L
        val byCat = LinkedHashMap<String, Pair<String, Long>>()

        movimientos
            .asSequence()
            .filter { it.tipoMovimiento == TipoMovimiento.GASTO }
            .forEach { mov ->
                val effectiveDetalle = resolveRealSpendDetalle(mov, parsedDetalles)
                val shares = if (effectiveDetalle.isEmpty()) {
                    emptyMap()
                } else {
                    RepartoCalculator.distribuirMovimientoClp(mov, effectiveDetalle)
                }
                val shareClp = shares[personKey] ?: 0L
                if (shareClp > 0L) {
                    val isIndividual = mov.modoReparto == ModoReparto.PERSONAL ||
                        (shares.size == 1 && shareClp == mov.montoClp)
                    if (isIndividual) {
                        individual += shareClp
                    } else {
                        compartido += shareClp
                    }
                    accumulateCategoryShare(byCat, mov.categoria, shareClp)
                }
            }

        return RealSpendResult(
            individualClp = individual,
            compartidoClp = compartido,
            byCategory = byCat.values.associate { it }
        )
    }

    private fun resolveRealSpendDetalle(
        mov: Movimiento,
        parsedDetalles: Map<Movimiento, Map<String, Double>>
    ): Map<String, Double> {
        val parsedDetalle = parsedDetalles[mov].orEmpty()
        return when {
            parsedDetalle.isNotEmpty() -> parsedDetalle

            mov.modoReparto == ModoReparto.PERSONAL && mov.pagadoPor.isNotBlank() ->
                mapOf(mov.pagadoPor.trim() to 100.0)

            else -> emptyMap()
        }
    }

    private fun accumulateCategoryShare(
        byCat: MutableMap<String, Pair<String, Long>>,
        rawCategory: String,
        shareClp: Long
    ) {
        val displayName = rawCategory.trim().ifBlank { "Sin categoría" }
        val key = displayName.lowercase(Locale.ROOT)
        val existing = byCat[key]
        byCat[key] = if (existing == null) {
            displayName to shareClp
        } else {
            existing.first to (existing.second + shareClp)
        }
    }

    private fun buildCategories(
        byCategory: Map<String, Long>,
        totalClp: Long
    ): List<CategoriaGastoResumen> = byCategory.entries
        .filter { it.value > 0L }
        .sortedByDescending { it.value }
        .map { (categoria, monto) ->
            val pct = if (totalClp > 0L) {
                (monto.toDouble() / totalClp.toDouble()) * 100.0
            } else {
                0.0
            }
            CategoriaGastoResumen(
                categoria = categoria,
                gastadoClp = monto,
                porcentajeDelGastoTotal = pct,
                presupuestoMensualClp = 0L,
                superaPresupuesto = false
            )
        }

    private fun touchesPerson(
        mov: Movimiento,
        personKey: String,
        parsedDetalles: Map<Movimiento, Map<String, Double>>
    ): Boolean {
        if (personKey.isBlank()) return false
        if (mov.pagadoPor.trim().lowercase(Locale.ROOT) == personKey) return true
        if (mov.tipoMovimiento == TipoMovimiento.INGRESO) return false
        val detalle = parsedDetalles[mov].orEmpty()
        return detalle.keys.any { it.trim().lowercase(Locale.ROOT) == personKey }
    }
}
