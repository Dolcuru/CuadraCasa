package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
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
            val key = email.lowercase()
            if (key.isNotBlank() && !byKey.containsKey(key)) {
                byKey[key] = member.copy(email = email)
            }
        }
        movimientos.forEach { mov ->
            val email = mov.pagadoPor.trim()
            val key = email.lowercase()
            if (key.isNotBlank() && !byKey.containsKey(key)) {
                val fallbackName = email.substringBefore('@')
                    .replaceFirstChar { it.uppercase() }
                byKey[key] = Integrante(email = email, nombre = fallbackName)
            }
        }
        return byKey.values.toList()
    }

    fun availableYearsForPerson(movimientos: List<Movimiento>, personEmail: String): List<Int> {
        val personKey = personEmail.trim().lowercase()
        val personYears = if (personKey.isBlank()) {
            emptyList()
        } else {
            movimientos
                .filter { touchesPerson(it, personKey) }
                .mapNotNull { resolveMesAnio(it).take(4).toIntOrNull() }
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
        val personKey = personEmail.trim().lowercase()
        val member = resolvedMembers.firstOrNull {
            it.email.trim().lowercase() == personKey
        }
        val canonicalEmail = member?.email ?: personEmail.trim()
        val displayName = member?.displayName
            ?: canonicalEmail.substringBefore('@').replaceFirstChar { it.uppercase() }

        val years = availableYearsForPerson(movimientos, canonicalEmail)
        val effectiveYear = selectedYear
            ?: years.firstOrNull()
            ?: today.year

        val normalizedMonth = selectedMonth?.trim()
            ?.takeIf { it.length == 7 && it.startsWith("$effectiveYear-") }
        val effectiveWholeYear = wholeYear || normalizedMonth == null

        val periodKey = if (effectiveWholeYear) {
            effectiveYear.toString()
        } else {
            normalizedMonth
        }
        val periodLabel = if (effectiveWholeYear) {
            "Año $effectiveYear"
        } else {
            val ym = YearMonth.parse(normalizedMonth, monthFormatter)
            "${fullSpanishMonth(ym.month)} ${ym.year}"
        }

        val movsByMonth = movimientos.groupBy { resolveMesAnio(it) }
        val yearMonths = (1..12).map { monthNum -> YearMonth.of(effectiveYear, monthNum) }

        val historialAnual = yearMonths.map { ym ->
            val key = ym.format(monthFormatter)
            val monthMovs = movsByMonth[key].orEmpty()
            val flow = computeBankFlow(monthMovs, personKey)
            ResumenMensual(
                mesAnio = key,
                shortLabel = shortSpanishMonth(ym.month),
                fullLabel = "${fullSpanishMonth(ym.month)} ${ym.year}",
                ingresosClp = flow.totalEntradasClp,
                gastosClp = flow.totalSalidasClp
            )
        }

        val periodMovs = if (effectiveWholeYear) {
            yearMonths.flatMap { ym -> movsByMonth[ym.format(monthFormatter)].orEmpty() }
        } else {
            movsByMonth[normalizedMonth].orEmpty()
        }

        val flow = computeBankFlow(periodMovs, personKey)
        val realSpend = computeRealSpend(periodMovs, personKey)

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
            monthsWithOutflow.sumOf { it.gastosClp } / monthsWithOutflow.size
        } else {
            0L
        }

        val personMovsCount = periodMovs.count { touchesPerson(it, personKey) }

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

    private fun computeBankFlow(movimientos: List<Movimiento>, personKey: String): BankFlowResult {
        if (personKey.isBlank()) {
            return BankFlowResult(0L, 0L, 0L, 0L, emptyMap())
        }
        var ingresos = 0L
        var transRecibidas = 0.0
        var gastosPagados = 0L
        var transEnviadas = 0L
        val pagadosByCat = LinkedHashMap<String, Long>()

        for (mov in movimientos) {
            val isPayer = mov.pagadoPor.trim().lowercase() == personKey
            when (mov.tipoMovimiento) {
                TipoMovimiento.INGRESO -> {
                    if (isPayer) ingresos += mov.montoClp
                }

                TipoMovimiento.GASTO -> {
                    if (isPayer) {
                        gastosPagados += mov.montoClp
                        val cat = mov.categoria.trim().ifBlank { "Sin categoría" }
                        pagadosByCat[cat] = (pagadosByCat[cat] ?: 0L) + mov.montoClp
                    }
                }

                TipoMovimiento.TRANSFERENCIA -> {
                    if (isPayer) transEnviadas += mov.montoClp
                    val detalle = RepartoCalculator.fromJson(mov.detalleRepartoJson)
                    for ((emailRaw, pct) in detalle) {
                        if (emailRaw.trim().lowercase() == personKey) {
                            transRecibidas += mov.montoClp.toDouble() * (pct / 100.0)
                        }
                    }
                }
            }
        }

        return BankFlowResult(
            ingresosClp = ingresos,
            transferenciasRecibidasClp = transRecibidas.roundToLong(),
            gastosPagadosClp = gastosPagados,
            transferenciasEnviadasClp = transEnviadas,
            gastosPagadosByCategory = pagadosByCat
        )
    }

    private fun computeRealSpend(
        movimientos: List<Movimiento>,
        personKey: String
    ): RealSpendResult {
        if (personKey.isBlank()) {
            return RealSpendResult(0L, 0L, emptyMap())
        }
        var individual = 0.0
        var compartido = 0.0
        val byCat = LinkedHashMap<String, Double>()

        for (mov in movimientos) {
            if (mov.tipoMovimiento != TipoMovimiento.GASTO) continue
            val parsedDetalle = RepartoCalculator.fromJson(mov.detalleRepartoJson)
            val effectiveDetalle = when {
                parsedDetalle.isNotEmpty() -> parsedDetalle

                mov.modoReparto == ModoReparto.PERSONAL && mov.pagadoPor.isNotBlank() ->
                    mapOf(mov.pagadoPor.trim() to 100.0)

                else -> continue
            }

            var personPct = 0.0
            for ((emailRaw, pct) in effectiveDetalle) {
                if (emailRaw.trim().lowercase() == personKey) {
                    personPct += pct
                }
            }
            if (personPct <= 0.0) continue

            val share = mov.montoClp.toDouble() * (personPct / 100.0)
            val isIndividual = mov.modoReparto == ModoReparto.PERSONAL ||
                (effectiveDetalle.size == 1 && personPct >= 99.99)
            if (isIndividual) {
                individual += share
            } else {
                compartido += share
            }

            val cat = mov.categoria.trim().ifBlank { "Sin categoría" }
            byCat[cat] = (byCat[cat] ?: 0.0) + share
        }

        return RealSpendResult(
            individualClp = individual.roundToLong(),
            compartidoClp = compartido.roundToLong(),
            byCategory = byCat.mapValues { (_, amount) -> amount.roundToLong() }
        )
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

    private fun touchesPerson(mov: Movimiento, personKey: String): Boolean {
        if (personKey.isBlank()) return false
        if (mov.pagadoPor.trim().lowercase() == personKey) return true
        if (mov.tipoMovimiento == TipoMovimiento.INGRESO) return false
        val detalle = RepartoCalculator.fromJson(mov.detalleRepartoJson)
        return detalle.keys.any { it.trim().lowercase() == personKey }
    }

    private fun resolveMesAnio(mov: Movimiento): String {
        val m = mov.mesAnio.trim()
        if (m.length == 7 && m[4] == '-') return m
        return DateTimeUtils.deriveMesAnio(mov.fecha)
    }

    private fun shortSpanishMonth(month: Month): String = when (month) {
        Month.JANUARY -> "Ene"
        Month.FEBRUARY -> "Feb"
        Month.MARCH -> "Mar"
        Month.APRIL -> "Abr"
        Month.MAY -> "May"
        Month.JUNE -> "Jun"
        Month.JULY -> "Jul"
        Month.AUGUST -> "Ago"
        Month.SEPTEMBER -> "Sep"
        Month.OCTOBER -> "Oct"
        Month.NOVEMBER -> "Nov"
        Month.DECEMBER -> "Dic"
    }

    private fun fullSpanishMonth(month: Month): String = when (month) {
        Month.JANUARY -> "Enero"
        Month.FEBRUARY -> "Febrero"
        Month.MARCH -> "Marzo"
        Month.APRIL -> "Abril"
        Month.MAY -> "Mayo"
        Month.JUNE -> "Junio"
        Month.JULY -> "Julio"
        Month.AUGUST -> "Agosto"
        Month.SEPTEMBER -> "Septiembre"
        Month.OCTOBER -> "Octubre"
        Month.NOVEMBER -> "Noviembre"
        Month.DECEMBER -> "Diciembre"
    }
}
