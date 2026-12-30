package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

enum class RecurringMonthStatus {
    DUE_NOW,
    UPCOMING,
    APPLIED,
    SKIPPED,
    PAUSED
}

data class EvaluatedRecurringExpense(
    val entity: RecurringExpenseEntity,
    val dueDate: LocalDate,
    val status: RecurringMonthStatus
)

data class RecurringMonthSummary(
    val currentMesAnio: String,
    val items: List<EvaluatedRecurringExpense>,
    val dueNow: List<EvaluatedRecurringExpense>,
    val upcoming: List<EvaluatedRecurringExpense>,
    val monthlyActiveClpTotal: Long
)

data class RecurringPreset(
    val descripcion: String,
    val categoria: String,
    val dayOfMonth: Int,
    val modoReparto: ModoReparto
)

/**
 * Planificador puro para cuentas fijas y gastos recurrentes mensuales 100% locales.
 * No requiere servidores propios ni permisos de alarma exacta.
 */
object RecurringExpensePlanner {

    val defaultPresets: List<RecurringPreset> = listOf(
        RecurringPreset("Arriendo", "Arriendo/Dividendo", 5, ModoReparto.IGUALES),
        RecurringPreset("Dividendo", "Arriendo/Dividendo", 5, ModoReparto.IGUALES),
        RecurringPreset("Luz", "Cuentas y Servicios", 15, ModoReparto.IGUALES),
        RecurringPreset("Agua", "Cuentas y Servicios", 15, ModoReparto.IGUALES),
        RecurringPreset("Internet", "Cuentas y Servicios", 10, ModoReparto.IGUALES),
        RecurringPreset("Gastos comunes", "Hogar/Mantención", 5, ModoReparto.IGUALES)
    )

    fun resolveDueDate(dayOfMonth: Int, yearMonth: YearMonth): LocalDate {
        val clampedDay = dayOfMonth.coerceIn(1, yearMonth.lengthOfMonth())
        return yearMonth.atDay(clampedDay)
    }

    fun evaluateForMonth(
        items: List<RecurringExpenseEntity>,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): RecurringMonthSummary {
        val yearMonth = YearMonth.from(today)
        val mesAnio = yearMonth.toString()

        val evaluated = items.map { entity ->
            val dueDate = resolveDueDate(entity.dayOfMonth, yearMonth)
            val status = when {
                !entity.isActive -> RecurringMonthStatus.PAUSED
                entity.lastAppliedMesAnio == mesAnio -> RecurringMonthStatus.APPLIED
                entity.lastSkippedMesAnio == mesAnio -> RecurringMonthStatus.SKIPPED
                !dueDate.isAfter(today) -> RecurringMonthStatus.DUE_NOW
                else -> RecurringMonthStatus.UPCOMING
            }
            EvaluatedRecurringExpense(entity = entity, dueDate = dueDate, status = status)
        }.sortedWith(
            compareBy<EvaluatedRecurringExpense>(
                { statusSortOrder(it.status) },
                { it.dueDate },
                { it.entity.descripcion.lowercase(Locale.ROOT) }
            )
        )

        val monthlyActiveClpTotal = items
            .filter { it.isActive && Moneda.fromCode(it.moneda) == Moneda.CLP }
            .sumOf { it.montoOriginal.roundToLong().coerceAtLeast(0L) }

        return RecurringMonthSummary(
            currentMesAnio = mesAnio,
            items = evaluated,
            dueNow = evaluated.filter { it.status == RecurringMonthStatus.DUE_NOW },
            upcoming = evaluated.filter { it.status == RecurringMonthStatus.UPCOMING },
            monthlyActiveClpTotal = monthlyActiveClpTotal
        )
    }

    fun buildPendingMovimiento(
        entity: RecurringExpenseEntity,
        yearMonth: YearMonth,
        integrantes: List<Integrante>,
        currentUserEmail: String,
        usdToClpRate: Double = 1.0,
        idUuid: String = UUID.randomUUID().toString()
    ): PendingMovimientoEntity {
        val moneda = Moneda.fromCode(entity.moneda)
        val effectiveRate = if (moneda == Moneda.CLP) 1.0 else usdToClpRate
        require(effectiveRate.isFinite() && effectiveRate > 0.0) {
            "Tipo de cambio inválido para convertir la cuenta fija."
        }
        val montoClpRaw = entity.montoOriginal * effectiveRate
        require(montoClpRaw.isFinite() && montoClpRaw <= Long.MAX_VALUE.toDouble()) {
            "El monto equivalente en CLP es demasiado grande."
        }
        val montoClp = montoClpRaw.roundToLong()
        require(montoClp > 0L) {
            "El monto de la cuenta fija debe ser mayor a \$0."
        }

        val cleanUser = currentUserEmail.trim()
        val payer = entity.pagadoPor.trim()
            .takeIf { candidate ->
                candidate.isNotBlank() &&
                    (
                        integrantes.isEmpty() ||
                            integrantes.any { it.email.equals(candidate, ignoreCase = true) }
                        )
            }
            ?: integrantes.firstOrNull { it.email.equals(cleanUser, ignoreCase = true) }?.email
            ?: cleanUser
        require(payer.isNotBlank()) {
            "Configura tu correo antes de registrar una cuenta fija."
        }

        val rawModo = ModoReparto.fromSheetValue(entity.modoReparto)
        val safeModo = when (rawModo) {
            ModoReparto.IGUALES, ModoReparto.CIEN_COMUN, ModoReparto.PERSONAL -> rawModo
            else -> ModoReparto.IGUALES
        }
        val effectiveMembers = integrantes.ifEmpty { listOf(Integrante(payer, payer)) }
        val detalleMap = RepartoCalculator.calcularDetalleReparto(
            modo = safeModo,
            integrantes = effectiveMembers,
            pagadoPorEmail = payer
        )
        val dueDate = resolveDueDate(entity.dayOfMonth, yearMonth)
        val fechaIso = DateTimeUtils.formatLocalDate(dueDate)

        return PendingMovimientoEntity(
            idUuid = idUuid,
            fecha = fechaIso,
            mesAnio = yearMonth.toString(),
            pagadoPor = payer,
            categoria = entity.categoria.trim(),
            descripcion = entity.descripcion.trim(),
            moneda = moneda.code,
            montoOriginal = entity.montoOriginal,
            tipoCambio = effectiveRate,
            montoClp = montoClp,
            modoReparto = safeModo.sheetValue,
            detalleRepartoJson = RepartoCalculator.toJson(detalleMap),
            registradoPor = cleanUser.ifBlank { payer },
            tipoMovimiento = TipoMovimiento.GASTO.sheetValue
        )
    }

    private fun statusSortOrder(status: RecurringMonthStatus): Int = when (status) {
        RecurringMonthStatus.DUE_NOW -> 0
        RecurringMonthStatus.UPCOMING -> 1
        RecurringMonthStatus.APPLIED -> 2
        RecurringMonthStatus.SKIPPED -> 3
        RecurringMonthStatus.PAUSED -> 4
    }
}
