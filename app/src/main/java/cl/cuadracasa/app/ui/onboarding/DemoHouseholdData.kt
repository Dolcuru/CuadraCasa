package cl.cuadracasa.app.ui.onboarding

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.ResumenFamiliarData
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

data class DemoSnapshot(
    val householdName: String,
    val referenceMonth: String,
    val integrantes: List<Integrante>,
    val movimientos: List<Movimiento>,
    val presupuestosMesActual: List<PresupuestoItem>,
    val liquidacion: LiquidacionData
) {
    fun resumenForMonth(selectedMonth: String): ResumenFamiliarData {
        val budget = if (selectedMonth == referenceMonth) {
            presupuestosMesActual
        } else {
            emptyList()
        }
        return ResumenCalculator.calcular(
            movimientos = movimientos,
            presupuestoMesActual = budget,
            integrantes = integrantes,
            selectedYear = null,
            selectedMonth = selectedMonth,
            wholeYear = false
        )
    }

    fun displayNameFor(email: String): String =
        integrantes.firstOrNull { it.email.equals(email, ignoreCase = true) }?.displayName
            ?: email.substringBefore("@")
}

/**
 * Datos locales de ejemplo 100% ficticios (sin PII ni llamadas a Google Drive/OAuth)
 * para que nuevos usuarios exploren CuadraCasa antes de vincular su planilla.
 */
object DemoHouseholdData {
    const val HOUSEHOLD_NAME = "Casa Demo"
    const val SOFIA_EMAIL = "sofia.demo@cuadracasa.local"
    const val MATIAS_EMAIL = "matias.demo@cuadracasa.local"

    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    val integrantes: List<Integrante> = listOf(
        Integrante(email = SOFIA_EMAIL, nombre = "Sofía"),
        Integrante(email = MATIAS_EMAIL, nombre = "Matías")
    )

    private val monthlyBudgetCaps: List<Pair<String, Long>> = listOf(
        "Arriendo/Dividendo" to 580_000L,
        "Supermercado" to 320_000L,
        "Cuentas y Servicios" to 130_000L,
        "Transporte/Bencina" to 95_000L,
        "Salud/Farmacia" to 60_000L,
        "Ocio/Salidas" to 90_000L,
        "Suscripciones" to 35_000L
    )

    fun create(today: LocalDate = DateTimeUtils.todaySantiago()): DemoSnapshot {
        val currentYm = YearMonth.from(today)
        val currentMonthIso = currentYm.format(monthFormatter)
        val equalSplitJson = RepartoCalculator.toJson(
            RepartoCalculator.calcularDetalleReparto(
                modo = ModoReparto.IGUALES,
                integrantes = integrantes,
                pagadoPorEmail = SOFIA_EMAIL
            )
        )
        val sofiaPersonalJson = RepartoCalculator.toJson(mapOf(SOFIA_EMAIL to 100.0))
        val matiasPersonalJson = RepartoCalculator.toJson(mapOf(MATIAS_EMAIL to 100.0))

        val movimientos = mutableListOf<Movimiento>()
        var seq = 1

        fun addMov(
            ym: YearMonth,
            day: Int,
            pagadoPor: String,
            categoria: String,
            descripcion: String,
            montoClp: Long,
            modo: ModoReparto,
            detalleJson: String,
            tipo: TipoMovimiento = TipoMovimiento.GASTO
        ) {
            val safeDay = day.coerceIn(1, ym.lengthOfMonth())
            val dateIso = ym.atDay(safeDay).toString()
            val monthIso = ym.format(monthFormatter)
            movimientos += Movimiento(
                idUuid = "demo-${seq++}",
                fecha = dateIso,
                mesAnio = monthIso,
                pagadoPor = pagadoPor,
                categoria = categoria,
                descripcion = descripcion,
                moneda = Moneda.CLP,
                montoOriginal = montoClp.toDouble(),
                tipoCambio = 1.0,
                montoClp = montoClp,
                modoReparto = modo,
                detalleRepartoJson = detalleJson,
                registradoPor = pagadoPor,
                tipoMovimiento = tipo
            )
        }

        // Genera 12 meses de historial coherente para poblar el gráfico anual y las métricas
        for (monthsAgo in 11 downTo 1) {
            val ym = currentYm.minusMonths(monthsAgo.toLong())
            val seasonalShift = ((monthsAgo % 4) - 1) * 14_000L

            addMov(
                ym = ym,
                day = 1,
                pagadoPor = SOFIA_EMAIL,
                categoria = "Sueldo / Pensión",
                descripcion = "Sueldo Sofía",
                montoClp = 1_150_000L,
                modo = ModoReparto.INGRESO,
                detalleJson = "{}",
                tipo = TipoMovimiento.INGRESO
            )
            addMov(
                ym = ym,
                day = 2,
                pagadoPor = MATIAS_EMAIL,
                categoria = "Sueldo / Pensión",
                descripcion = "Sueldo Matías",
                montoClp = 1_050_000L,
                modo = ModoReparto.INGRESO,
                detalleJson = "{}",
                tipo = TipoMovimiento.INGRESO
            )
            addMov(
                ym = ym,
                day = 4,
                pagadoPor = SOFIA_EMAIL,
                categoria = "Arriendo/Dividendo",
                descripcion = "Arriendo Depto",
                montoClp = 560_000L,
                modo = ModoReparto.IGUALES,
                detalleJson = equalSplitJson
            )
            addMov(
                ym = ym,
                day = 10,
                pagadoPor = MATIAS_EMAIL,
                categoria = "Supermercado",
                descripcion = "Compra mensual Líder",
                montoClp = 265_000L + seasonalShift,
                modo = ModoReparto.IGUALES,
                detalleJson = equalSplitJson
            )
            addMov(
                ym = ym,
                day = 15,
                pagadoPor = MATIAS_EMAIL,
                categoria = "Cuentas y Servicios",
                descripcion = "Luz, agua e internet",
                montoClp = 112_000L + (monthsAgo % 3) * 8_000L,
                modo = ModoReparto.IGUALES,
                detalleJson = equalSplitJson
            )
            addMov(
                ym = ym,
                day = 20,
                pagadoPor = SOFIA_EMAIL,
                categoria = "Transporte/Bencina",
                descripcion = "Copec y Bip!",
                montoClp = 74_000L,
                modo = ModoReparto.IGUALES,
                detalleJson = equalSplitJson
            )
            addMov(
                ym = ym,
                day = 24,
                pagadoPor = MATIAS_EMAIL,
                categoria = "Ocio/Salidas",
                descripcion = "Salidas del mes",
                montoClp = 68_000L + (monthsAgo % 2) * 18_000L,
                modo = ModoReparto.IGUALES,
                detalleJson = equalSplitJson
            )
            // Transferencia de cierre en meses anteriores para mantener la liquidación al día
            val monthMovs = movimientos.filter { it.mesAnio == ym.format(monthFormatter) }
            val pastSettlement = LiquidacionCalculator.calcular(integrantes, monthMovs)
            pastSettlement.transferencias.forEach { tx ->
                addMov(
                    ym = ym,
                    day = 28,
                    pagadoPor = tx.deudor,
                    categoria = "Transferencia",
                    descripcion = "Cierre de mes",
                    montoClp = tx.montoClp,
                    modo = ModoReparto.TRANSFERENCIA,
                    detalleJson = RepartoCalculator.toJson(mapOf(tx.acreedor to 100.0)),
                    tipo = TipoMovimiento.TRANSFERENCIA
                )
            }
        }

        // Mes actual: movimientos realistas de un hogar en Chile
        val maxDay = today.dayOfMonth.coerceAtLeast(1)
        fun recentDay(target: Int): Int = target.coerceAtMost(maxDay)

        addMov(
            ym = currentYm,
            day = recentDay(1),
            pagadoPor = SOFIA_EMAIL,
            categoria = "Sueldo / Pensión",
            descripcion = "Sueldo Sofía",
            montoClp = 1_180_000L,
            modo = ModoReparto.INGRESO,
            detalleJson = "{}",
            tipo = TipoMovimiento.INGRESO
        )
        addMov(
            ym = currentYm,
            day = recentDay(2),
            pagadoPor = MATIAS_EMAIL,
            categoria = "Sueldo / Pensión",
            descripcion = "Sueldo Matías",
            montoClp = 1_080_000L,
            modo = ModoReparto.INGRESO,
            detalleJson = "{}",
            tipo = TipoMovimiento.INGRESO
        )
        addMov(
            ym = currentYm,
            day = recentDay(4),
            pagadoPor = SOFIA_EMAIL,
            categoria = "Arriendo/Dividendo",
            descripcion = "Arriendo Depto",
            montoClp = 580_000L,
            modo = ModoReparto.IGUALES,
            detalleJson = equalSplitJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(6),
            pagadoPor = MATIAS_EMAIL,
            categoria = "Supermercado",
            descripcion = "Líder Express",
            montoClp = 148_900L,
            modo = ModoReparto.IGUALES,
            detalleJson = equalSplitJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(8),
            pagadoPor = SOFIA_EMAIL,
            categoria = "Cuentas y Servicios",
            descripcion = "Enel + Aguas Andinas",
            montoClp = 84_500L,
            modo = ModoReparto.IGUALES,
            detalleJson = equalSplitJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(11),
            pagadoPor = MATIAS_EMAIL,
            categoria = "Supermercado",
            descripcion = "Jumbo (boleta escaneada)",
            montoClp = 126_400L,
            modo = ModoReparto.IGUALES,
            detalleJson = equalSplitJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(13),
            pagadoPor = MATIAS_EMAIL,
            categoria = "Transporte/Bencina",
            descripcion = "Copec 95 octanos",
            montoClp = 54_000L,
            modo = ModoReparto.IGUALES,
            detalleJson = equalSplitJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(15),
            pagadoPor = SOFIA_EMAIL,
            categoria = "Salud/Farmacia",
            descripcion = "Farmacia Cruz Verde",
            montoClp = 28_600L,
            modo = ModoReparto.PERSONAL,
            detalleJson = sofiaPersonalJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(17),
            pagadoPor = SOFIA_EMAIL,
            categoria = "Suscripciones",
            descripcion = "Internet hogar + Spotify",
            montoClp = 32_990L,
            modo = ModoReparto.IGUALES,
            detalleJson = equalSplitJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(19),
            pagadoPor = MATIAS_EMAIL,
            categoria = "Ocio/Salidas",
            descripcion = "Cena viernes",
            montoClp = 46_800L,
            modo = ModoReparto.IGUALES,
            detalleJson = equalSplitJson
        )
        addMov(
            ym = currentYm,
            day = recentDay(20),
            pagadoPor = MATIAS_EMAIL,
            categoria = "Ocio/Salidas",
            descripcion = "Café y almuerzo oficina",
            montoClp = 19_500L,
            modo = ModoReparto.PERSONAL,
            detalleJson = matiasPersonalJson
        )

        val currentMonthExpensesByCategory = movimientos
            .filter {
                it.mesAnio == currentMonthIso && it.tipoMovimiento == TipoMovimiento.GASTO
            }
            .groupBy { it.categoria }
            .mapValues { (_, list) -> list.sumOf { it.montoClp } }

        val presupuestos = monthlyBudgetCaps.mapIndexed { index, (category, capClp) ->
            val spent = currentMonthExpensesByCategory[category] ?: 0L
            val available = capClp - spent
            val pct = if (capClp > 0L) (spent.toDouble() / capClp.toDouble()) * 100.0 else 0.0
            PresupuestoItem(
                rowNumber = index + 2,
                categoria = category,
                presupuestoMensualClp = capClp,
                mesReferencia = currentMonthIso,
                gastadoMesClp = spent,
                disponibleClp = available,
                porcentajeUso = pct,
                updatedAt = today.toString()
            )
        }

        val liquidacion = LiquidacionCalculator.calcular(
            integrantes = integrantes,
            movimientos = movimientos
        )

        return DemoSnapshot(
            householdName = HOUSEHOLD_NAME,
            referenceMonth = currentMonthIso,
            integrantes = integrantes,
            movimientos = movimientos,
            presupuestosMesActual = presupuestos,
            liquidacion = liquidacion
        )
    }
}
