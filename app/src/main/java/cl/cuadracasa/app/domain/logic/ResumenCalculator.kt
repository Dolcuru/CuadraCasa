package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

data class ResumenMensual(
    val mesAnio: String,
    val shortLabel: String,
    val fullLabel: String,
    val ingresosClp: Long,
    val gastosClp: Long
) {
    val balanceClp: Long get() = ingresosClp - gastosClp
}

data class CategoriaGastoResumen(
    val categoria: String,
    val gastadoClp: Long,
    val porcentajeDelGastoTotal: Double,
    val presupuestoMensualClp: Long,
    val superaPresupuesto: Boolean
)

data class AporteIntegranteResumen(val email: String, val displayName: String, val montoClp: Long)

data class ResumenFamiliarData(
    val currentMonth: String,
    val currentMonthLabel: String,
    val dayOfMonth: Int,
    val daysInMonth: Int,
    val monthTimeProgressPct: Double,
    val totalMovimientosCount: Int,
    val ingresosMesClp: Long,
    val gastosMesClp: Long,
    val balanceNetoMesClp: Long,
    val tasaAhorroPct: Double?,
    val historial12Meses: List<ResumenMensual>,
    val totalPresupuestadoClp: Long,
    val disponiblePresupuestoClp: Long,
    val porcentajeEjecutadoPresupuesto: Double?,
    val topCategoriasGasto: List<CategoriaGastoResumen>,
    val todasCategoriasGasto: List<CategoriaGastoResumen> = topCategoriasGasto,
    val gastosMesAnteriorClp: Long,
    val variacionVsMesAnteriorClp: Long,
    val variacionVsMesAnteriorPct: Double?,
    val promedioMensualGastos12MesesClp: Long,
    val mesesConActividadGastos: Int,
    val aportesPorIntegrante: List<AporteIntegranteResumen>,
    val isWholeYear: Boolean = false,
    val selectedYear: Int? = null,
    val availableYears: List<Int> = emptyList()
)

object ResumenCalculator {

    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    /**
     * Combina los movimientos remotos de Google Sheets con los pendientes de Room,
     * deduplicando por idUuid (priorizando los registros ya presentes en Sheets).
     */
    fun mergeMovimientos(
        sheetMovimientos: List<Movimiento>,
        pendingMovimientos: List<Movimiento>
    ): List<Movimiento> {
        val byId =
            LinkedHashMap<String, Movimiento>(sheetMovimientos.size + pendingMovimientos.size)
        val withoutId = mutableListOf<Movimiento>()

        for (mov in sheetMovimientos) {
            val id = mov.idUuid.trim()
            if (id.isBlank()) {
                withoutId.add(mov)
            } else {
                byId[id] = mov
            }
        }
        for (mov in pendingMovimientos) {
            val id = mov.idUuid.trim()
            if (id.isBlank()) {
                withoutId.add(mov)
            } else if (!byId.containsKey(id)) {
                byId[id] = mov
            }
        }
        return byId.values.toList() + withoutId
    }

    /**
     * Devuelve los años con al menos un movimiento registrado, ordenados del más reciente al
     * más antiguo.
     */
    fun availableYears(movimientos: List<Movimiento>): List<Int> = movimientos
        .mapNotNull { resolveMesAnio(it).take(4).toIntOrNull() }
        .filter { it in 1990..2150 }
        .distinct()
        .sortedDescending()

    /**
     * Devuelve el mes más reciente (YYYY-MM) que tiene algún movimiento dentro de [windowMonths],
     * o `null` si ninguno de esos meses tiene movimientos.
     */
    fun mostRecentActiveMonth(movimientos: List<Movimiento>, windowMonths: List<String>): String? {
        val activeSet = movimientos.mapTo(HashSet()) { resolveMesAnio(it) }
        return windowMonths.lastOrNull { it in activeSet }
    }

    /**
     * Calcula todos los KPIs, serie cronológica de 12 meses (últimos 12 meses rodantes o los 12
     * meses de [selectedYear]), indicadores de presupuesto y aportes por integrante.
     *
     * Cuando [selectedMonth] se indica, las tarjetas KPI, categorías, comparación y aportes se
     * calculan sobre ese mes. Cuando [selectedYear] != null y [wholeYear] == true, se calcula el
     * acumulado completo de ese año.
     */
    fun calcular(
        movimientos: List<Movimiento>,
        presupuestoMesActual: List<PresupuestoItem>,
        integrantes: List<Integrante>,
        today: LocalDate = DateTimeUtils.todaySantiago(),
        selectedYear: Int? = null,
        selectedMonth: String? = null,
        wholeYear: Boolean = false
    ): ResumenFamiliarData {
        val todayYm = YearMonth.from(today)
        val movsByMonth = movimientos.groupBy { resolveMesAnio(it) }
        val years = movsByMonth.keys
            .mapNotNull { it.take(4).toIntOrNull() }
            .filter { it in 1990..2150 }
            .distinct()
            .sortedDescending()

        // Serie de 12 meses: Ene..Dic del año elegido, o últimos 12 meses rodantes
        val seriesYearMonths = if (selectedYear != null) {
            (1..12).map { monthNum -> YearMonth.of(selectedYear, monthNum) }
        } else {
            (11 downTo 0).map { offset -> todayYm.minusMonths(offset.toLong()) }
        }

        val historial12Meses = seriesYearMonths.map { ym ->
            val key = ym.format(monthFormatter)
            val monthMovs = movsByMonth[key].orEmpty()
            val ing = monthMovs
                .filter { it.tipoMovimiento == TipoMovimiento.INGRESO }
                .sumOf { it.montoClp }
            val gas = monthMovs
                .filter { it.tipoMovimiento == TipoMovimiento.GASTO }
                .sumOf { it.montoClp }
            ResumenMensual(
                mesAnio = key,
                shortLabel = shortSpanishMonth(ym.month),
                fullLabel = "${fullSpanishMonth(ym.month)} ${ym.year}",
                ingresosClp = ing,
                gastosClp = gas
            )
        }

        val isWholeYearView = selectedYear != null && wholeYear
        val seriesKeys = historial12Meses.map { it.mesAnio }.toSet()

        val focusYm: YearMonth = if (!isWholeYearView) {
            val requested = selectedMonth?.trim()?.takeIf { it in seriesKeys }
                ?.let { runCatching { YearMonth.parse(it, monthFormatter) }.getOrNull() }
            requested ?: if (selectedYear == null) {
                todayYm
            } else {
                val activeInYear = historial12Meses.lastOrNull {
                    it.ingresosClp > 0L || it.gastosClp > 0L
                }?.mesAnio
                activeInYear?.let {
                    runCatching { YearMonth.parse(it, monthFormatter) }.getOrNull()
                }
                    ?: YearMonth.of(selectedYear, 12)
            }
        } else {
            todayYm
        }

        val currentMonth = if (isWholeYearView) {
            selectedYear.toString()
        } else {
            focusYm.format(monthFormatter)
        }
        val currentMonthLabel = if (isWholeYearView) {
            "Año $selectedYear"
        } else {
            "${fullSpanishMonth(focusYm.month)} ${focusYm.year}"
        }

        val (dayOfMonth, daysInMonth) = when {
            isWholeYearView && selectedYear == today.year ->
                today.dayOfYear to today.lengthOfYear()

            isWholeYearView && selectedYear < today.year -> {
                val total = LocalDate.of(selectedYear, 1, 1).lengthOfYear()
                total to total
            }

            isWholeYearView -> 0 to LocalDate.of(selectedYear, 1, 1).lengthOfYear()

            focusYm == todayYm -> today.dayOfMonth to focusYm.lengthOfMonth()

            focusYm.isBefore(todayYm) -> focusYm.lengthOfMonth() to focusYm.lengthOfMonth()

            else -> 0 to focusYm.lengthOfMonth()
        }
        val monthTimeProgressPct = if (daysInMonth > 0) {
            (dayOfMonth.toDouble() / daysInMonth.toDouble()) * 100.0
        } else {
            0.0
        }

        val focusMovs = if (isWholeYearView) {
            val prefix = "$selectedYear-"
            movsByMonth.entries
                .filter { (key, _) -> key.startsWith(prefix) }
                .flatMap { it.value }
        } else {
            movsByMonth[currentMonth].orEmpty()
        }

        val ingresosMesClp = focusMovs
            .filter { it.tipoMovimiento == TipoMovimiento.INGRESO }
            .sumOf { it.montoClp }

        val gastosMesMovs = focusMovs
            .filter { it.tipoMovimiento == TipoMovimiento.GASTO }
        val gastosMesClp = gastosMesMovs.sumOf { it.montoClp }

        val balanceNetoMesClp = ingresosMesClp - gastosMesClp
        val tasaAhorroPct = if (ingresosMesClp > 0L) {
            (balanceNetoMesClp.toDouble() / ingresosMesClp.toDouble()) * 100.0
        } else {
            null
        }

        // Presupuesto familiar (solo aplica a vista mensual; en acumulado anual no hay presupuesto anual)
        val currentBudgets = if (isWholeYearView) {
            emptyList()
        } else {
            presupuestoMesActual.filter {
                it.mesReferencia.isBlank() || it.mesReferencia == currentMonth
            }
        }
        val totalPresupuestadoClp = currentBudgets.sumOf { it.presupuestoMensualClp }
        val disponiblePresupuestoClp = totalPresupuestadoClp - gastosMesClp
        val porcentajeEjecutadoPresupuesto = if (totalPresupuestadoClp > 0L) {
            (gastosMesClp.toDouble() / totalPresupuestadoClp.toDouble()) * 100.0
        } else {
            null
        }

        val budgetByCategoryKey = currentBudgets.associateBy(
            keySelector = { it.categoria.trim().lowercase(Locale.ROOT) },
            valueTransform = { it.presupuestoMensualClp }
        )

        // Top 3 categorías con mayor gasto del mes actual
        val gastosPorCategoria = LinkedHashMap<String, Pair<String, Long>>()
        for (gasto in gastosMesMovs) {
            val displayName = gasto.categoria.trim().ifBlank { "Sin categoría" }
            val key = displayName.lowercase(Locale.ROOT)
            val existing = gastosPorCategoria[key]
            gastosPorCategoria[key] = if (existing == null) {
                displayName to gasto.montoClp
            } else {
                existing.first to (existing.second + gasto.montoClp)
            }
        }

        val todasCategoriasGasto = gastosPorCategoria.entries
            .sortedByDescending { it.value.second }
            .map { (key, pair) ->
                val (catName, spent) = pair
                val budget = budgetByCategoryKey[key] ?: 0L
                val pctOfTotal = if (gastosMesClp > 0L) {
                    (spent.toDouble() / gastosMesClp.toDouble()) * 100.0
                } else {
                    0.0
                }
                CategoriaGastoResumen(
                    categoria = catName,
                    gastadoClp = spent,
                    porcentajeDelGastoTotal = pctOfTotal,
                    presupuestoMensualClp = budget,
                    superaPresupuesto = budget > 0L && spent > budget
                )
            }
        val topCategoriasGasto = todasCategoriasGasto.take(3)

        // Comparación vs período anterior (mes anterior o año anterior) y promedio mensual
        val gastosMesAnteriorClp = if (isWholeYearView) {
            val prevYearPrefix = "${selectedYear - 1}-"
            movsByMonth.entries
                .filter { (key, _) -> key.startsWith(prevYearPrefix) }
                .sumOf { (_, list) ->
                    list.filter { it.tipoMovimiento == TipoMovimiento.GASTO }
                        .sumOf { it.montoClp }
                }
        } else {
            val previousMonth = focusYm.minusMonths(1).format(monthFormatter)
            movsByMonth[previousMonth]
                .orEmpty()
                .filter { it.tipoMovimiento == TipoMovimiento.GASTO }
                .sumOf { it.montoClp }
        }

        val variacionVsMesAnteriorClp = gastosMesClp - gastosMesAnteriorClp
        val variacionVsMesAnteriorPct = if (gastosMesAnteriorClp > 0L) {
            (variacionVsMesAnteriorClp.toDouble() / gastosMesAnteriorClp.toDouble()) * 100.0
        } else {
            null
        }

        val activeExpenseMonths = historial12Meses.filter { it.gastosClp > 0L }
        val promedioMensualGastos12MesesClp = if (activeExpenseMonths.isNotEmpty()) {
            (
                activeExpenseMonths.sumOf {
                    it.gastosClp
                }.toDouble() / activeExpenseMonths.size
                ).roundToLong()
        } else {
            0L
        }

        // Aportes / Ingresos por integrante activo de Configuracion durante el período enfocado
        val activeMembers = integrantes
            .filter { it.email.isNotBlank() }
            .distinctBy { it.email.trim().lowercase(Locale.ROOT) }
        val incomeByEmailLower = focusMovs
            .filter { it.tipoMovimiento == TipoMovimiento.INGRESO }
            .groupBy { it.pagadoPor.trim().lowercase(Locale.ROOT) }
            .mapValues { (_, list) -> list.sumOf { it.montoClp } }

        val knownEmailsLower = activeMembers.map { it.email.trim().lowercase(Locale.ROOT) }.toSet()
        val memberAportes = activeMembers.map { member ->
            val key = member.email.trim().lowercase(Locale.ROOT)
            AporteIntegranteResumen(
                email = member.email.trim(),
                displayName = member.displayName,
                montoClp = incomeByEmailLower[key] ?: 0L
            )
        }.toMutableList()

        // Incluir ingresos locales cuyo email aún no estuviera cargado en Configuracion
        for ((emailLower, amount) in incomeByEmailLower) {
            if (emailLower.isNotBlank() && emailLower !in knownEmailsLower && amount > 0L) {
                memberAportes.add(
                    AporteIntegranteResumen(
                        email = emailLower,
                        displayName = ValidationUtils.localPartOfEmail(emailLower),
                        montoClp = amount
                    )
                )
            }
        }

        val aportesOrdenados = memberAportes.sortedByDescending { it.montoClp }

        return ResumenFamiliarData(
            currentMonth = currentMonth,
            currentMonthLabel = currentMonthLabel,
            dayOfMonth = dayOfMonth,
            daysInMonth = daysInMonth,
            monthTimeProgressPct = monthTimeProgressPct,
            totalMovimientosCount = movimientos.size,
            ingresosMesClp = ingresosMesClp,
            gastosMesClp = gastosMesClp,
            balanceNetoMesClp = balanceNetoMesClp,
            tasaAhorroPct = tasaAhorroPct,
            historial12Meses = historial12Meses,
            totalPresupuestadoClp = totalPresupuestadoClp,
            disponiblePresupuestoClp = disponiblePresupuestoClp,
            porcentajeEjecutadoPresupuesto = porcentajeEjecutadoPresupuesto,
            topCategoriasGasto = topCategoriasGasto,
            todasCategoriasGasto = todasCategoriasGasto,
            gastosMesAnteriorClp = gastosMesAnteriorClp,
            variacionVsMesAnteriorClp = variacionVsMesAnteriorClp,
            variacionVsMesAnteriorPct = variacionVsMesAnteriorPct,
            promedioMensualGastos12MesesClp = promedioMensualGastos12MesesClp,
            mesesConActividadGastos = activeExpenseMonths.size,
            aportesPorIntegrante = aportesOrdenados,
            isWholeYear = isWholeYearView,
            selectedYear = selectedYear,
            availableYears = years
        )
    }

    internal fun resolveMesAnio(mov: Movimiento): String {
        val raw = mov.mesAnio.trim()
        if (raw.length == 7 && raw[4] == '-') return raw
        return runCatching { DateTimeUtils.deriveMesAnio(mov.fecha) }.getOrDefault(raw)
    }

    fun shortSpanishMonth(month: Month): String = when (month) {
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

    fun fullSpanishMonth(month: Month): String = when (month) {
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

    fun formatMonthLabel(mesAnio: String): String = runCatching {
        val ym = YearMonth.parse(mesAnio.trim(), monthFormatter)
        "${fullSpanishMonth(ym.month)} ${ym.year}"
    }.getOrDefault(mesAnio)
}
