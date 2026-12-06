package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.DateTimeUtils
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

data class BudgetMonthPace(
    val dayOfMonth: Int,
    val daysInMonth: Int,
    val elapsedFraction: Double,
    val elapsedPercent: Int
)

/**
 * Calcula el avance temporal del mes en curso para detectar categorías que gastan
 * más rápido que el ritmo esperado del mes.
 */
object BudgetPaceCalculator {
    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
    private const val MIN_SPENT_FRACTION_FOR_PACE_ALERT = 0.25
    private const val OVER_PACE_MARGIN = 0.12

    fun paceForMonth(
        monthIso: String,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): BudgetMonthPace? {
        val targetMonth = runCatching { YearMonth.parse(monthIso.trim(), monthFormatter) }
            .getOrNull() ?: return null
        if (targetMonth != YearMonth.from(today)) return null

        val daysInMonth = targetMonth.lengthOfMonth().coerceAtLeast(1)
        val dayOfMonth = today.dayOfMonth.coerceIn(1, daysInMonth)
        val elapsedFraction = dayOfMonth.toDouble() / daysInMonth.toDouble()
        val elapsedPercent = (elapsedFraction * 100.0).roundToInt().coerceIn(0, 100)

        return BudgetMonthPace(
            dayOfMonth = dayOfMonth,
            daysInMonth = daysInMonth,
            elapsedFraction = elapsedFraction,
            elapsedPercent = elapsedPercent
        )
    }

    fun isOverPace(spentClp: Long, budgetClp: Long, pace: BudgetMonthPace?): Boolean {
        if (pace == null || budgetClp <= 0L || spentClp <= 0L) return false
        if (spentClp > budgetClp) return false
        val spentFraction = spentClp.toDouble() / budgetClp.toDouble()
        if (spentFraction < MIN_SPENT_FRACTION_FOR_PACE_ALERT) return false
        return spentFraction > (pace.elapsedFraction + OVER_PACE_MARGIN)
    }
}
