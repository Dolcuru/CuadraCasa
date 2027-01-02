package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.SaldoIntegrante
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

object LiquidacionCalculator {

    /**
     * Devuelve los gastos en partes iguales (o 100% común) cuyo Detalle_Reparto está vacío
     * o inválido y requieren confirmación del usuario antes de repartirse.
     */
    fun findMissingEqualSplitMovimientos(movimientos: List<Movimiento>): List<Movimiento> =
        movimientos.filter { mov ->
            mov.tipoMovimiento == TipoMovimiento.GASTO &&
                (
                    mov.modoReparto == ModoReparto.IGUALES ||
                        mov.modoReparto == ModoReparto.CIEN_COMUN
                    ) &&
                RepartoCalculator.fromJson(mov.detalleRepartoJson).isEmpty()
        }

    /**
     * Calcula Pagado_CLP, Corresponde_CLP, Saldo_Neto_CLP y Transferencias_Sugeridas
     * para los integrantes activos de Configuracion!A2:C12 a partir de los movimientos.
     *
     * Reglas de fallback cuando Detalle_Reparto viene vacío o inválido:
     * - Gasto Individual (PERSONAL): asigna automáticamente 100% al pagador (saldo neto 0).
     * - Gasto en partes iguales (IGUALES / CIEN_COMUN): solo reparte si
     *   [applyEqualSplitFallback] es true (previa confirmación del usuario); si es false,
     *   omite el movimiento de Pagado y Corresponde para evitar saldos fantasma.
     */
    fun calcular(
        integrantes: List<Integrante>,
        movimientos: List<Movimiento>,
        applyEqualSplitFallback: Boolean = false,
        onWarning: (String) -> Unit = {}
    ): LiquidacionData {
        val activeMembers = integrantes
            .filter { it.email.isNotBlank() }
            .distinctBy { it.email.trim().lowercase(Locale.ROOT) }
            .take(Constants.MAX_HOUSEHOLD_MEMBERS)

        val emailKeyToCanonical = activeMembers.associate {
            it.email.trim().lowercase(Locale.ROOT) to it.email.trim()
        }

        val pagadoMap = LinkedHashMap<String, Long>()
        val correspondeMap = LinkedHashMap<String, Long>()
        activeMembers.forEach { member ->
            val key = member.email.trim()
            pagadoMap[key] = 0L
            correspondeMap[key] = 0L
        }

        val movimientosLiquidables = movimientos.filter {
            it.tipoMovimiento == TipoMovimiento.GASTO ||
                it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
        }

        for (mov in movimientosLiquidables) {
            val payerKey = emailKeyToCanonical[mov.pagadoPor.trim().lowercase(Locale.ROOT)]
            val effectiveDetalle = resolveEffectiveDetalle(
                mov = mov,
                payerKey = payerKey,
                activeMembers = activeMembers,
                applyEqualSplitFallback = applyEqualSplitFallback
            ) ?: continue

            if (payerKey != null) {
                pagadoMap[payerKey] = (pagadoMap[payerKey] ?: 0L) + mov.montoClp
            }

            val sharesByEmail = RepartoCalculator.distribuirMovimientoClp(mov, effectiveDetalle)
            for ((emailLower, shareClp) in sharesByEmail) {
                val canonical = emailKeyToCanonical[emailLower]
                if (canonical != null) {
                    correspondeMap[canonical] = (correspondeMap[canonical] ?: 0L) + shareClp
                }
            }
        }

        val saldos = activeMembers.map { member ->
            val key = member.email.trim()
            val pagado = pagadoMap[key] ?: 0L
            val corresponde = correspondeMap[key] ?: 0L
            val saldoNeto = pagado - corresponde
            SaldoIntegrante(
                integrante = key,
                pagadoClp = pagado,
                correspondeClp = corresponde,
                saldoNetoClp = saldoNeto
            )
        }

        val transferencias = calcularTransferencias(saldos, onWarning)
        return LiquidacionData(saldos = saldos, transferencias = transferencias)
    }

    private fun resolveEffectiveDetalle(
        mov: Movimiento,
        payerKey: String?,
        activeMembers: List<Integrante>,
        applyEqualSplitFallback: Boolean
    ): Map<String, Double>? {
        val parsedDetalle = RepartoCalculator.fromJson(mov.detalleRepartoJson)
        if (parsedDetalle.isNotEmpty()) return parsedDetalle
        if (mov.tipoMovimiento != TipoMovimiento.GASTO) return null
        return when (mov.modoReparto) {
            ModoReparto.PERSONAL -> payerKey?.let { mapOf(it to 100.0) }

            ModoReparto.IGUALES, ModoReparto.CIEN_COMUN ->
                if (applyEqualSplitFallback && activeMembers.isNotEmpty()) {
                    RepartoCalculator.calcularDetalleReparto(
                        modo = mov.modoReparto,
                        integrantes = activeMembers,
                        pagadoPorEmail = payerKey ?: mov.pagadoPor
                    )
                } else {
                    null
                }

            else -> null
        }
    }

    /**
     * Empareja iterativamente al deudor con mayor deuda (Saldo_Neto_CLP ascendente)
     * contra el acreedor con mayor saldo a favor (Saldo_Neto_CLP descendente),
     * aplicando min(abs(deuda), saldo) hasta saldar exactamente en $0 CLP.
     */
    fun calcularTransferencias(
        saldos: List<SaldoIntegrante>,
        onWarning: (String) -> Unit = {}
    ): List<TransferenciaSugerida> {
        data class MutableSaldo(val integrante: String, var saldo: Long)

        val deudores = saldos
            .filter { it.saldoNetoClp < 0L }
            .sortedBy { it.saldoNetoClp } // Ascendente: más negativo (mayor deuda) primero
            .map { MutableSaldo(it.integrante, it.saldoNetoClp) }
            .toMutableList()

        val acreedores = saldos
            .filter { it.saldoNetoClp > 0L }
            .sortedByDescending { it.saldoNetoClp } // Descendente: mayor saldo a favor primero
            .map { MutableSaldo(it.integrante, it.saldoNetoClp) }
            .toMutableList()

        val result = mutableListOf<TransferenciaSugerida>()
        var i = 0
        var j = 0
        while (i < deudores.size && j < acreedores.size) {
            val deudor = deudores[i]
            val acreedor = acreedores[j]
            val deuda = abs(deudor.saldo)
            val credito = acreedor.saldo

            when {
                deuda <= 0L -> i++

                credito <= 0L -> j++

                else -> {
                    val monto = min(deuda, credito)
                    if (monto > 0L) {
                        result.add(
                            TransferenciaSugerida(
                                deudor = deudor.integrante,
                                acreedor = acreedor.integrante,
                                montoClp = monto
                            )
                        )
                    }
                    deudor.saldo += monto
                    acreedor.saldo -= monto
                    if (abs(deudor.saldo) <= 0L) i++
                    if (acreedor.saldo <= 0L) j++
                }
            }
        }

        if (result.size > Constants.MAX_SUGGESTED_TRANSFERS) {
            onWarning(
                "Transferencias sugeridas (${result.size}) exceden el máximo teórico de " +
                    "${Constants.MAX_SUGGESTED_TRANSFERS}; se trunca a ${Constants.MAX_SUGGESTED_TRANSFERS}."
            )
            return result.take(Constants.MAX_SUGGESTED_TRANSFERS)
        }
        return result
    }

    /**
     * Construye el bloque exacto de 29 filas para Liquidacion!A2:D30 (valueInputOption = "RAW"):
     * - Filas 2..12 (índices 0..10): hasta 11 integrantes con montos numéricos.
     * - Fila 13 (índice 11): separadora vacía.
     * - Fila 14 (índice 12): encabezados Deudor, Acreedor, Monto_CLP (D vacía).
     * - Filas 15..30 (índices 13..28): transferencias sugeridas (máx 10) + relleno vacío.
     */
    fun buildSheetRowsA2ToD30(
        data: LiquidacionData,
        onWarning: (String) -> Unit = {}
    ): List<List<Any>> {
        val rows = ArrayList<List<Any>>(Constants.LIQUIDACION_DATA_ROW_COUNT)

        if (data.saldos.size > Constants.MAX_HOUSEHOLD_MEMBERS) {
            onWarning(
                "Saldos de liquidación (${data.saldos.size}) exceden ${Constants.MAX_HOUSEHOLD_MEMBERS}; se truncan."
            )
        }
        val saldosTrunc = data.saldos.take(Constants.MAX_HOUSEHOLD_MEMBERS)

        // Filas 2..12 (11 filas)
        for (idx in 0 until Constants.MAX_HOUSEHOLD_MEMBERS) {
            val saldo = saldosTrunc.getOrNull(idx)
            if (saldo != null) {
                rows.add(
                    listOf(
                        saldo.integrante,
                        saldo.pagadoClp,
                        saldo.correspondeClp,
                        saldo.saldoNetoClp
                    )
                )
            } else {
                rows.add(listOf("", "", "", ""))
            }
        }

        // Fila 13: separadora vacía
        rows.add(listOf("", "", "", ""))

        // Fila 14: etiquetas de transferencias (A14:C14, D vacía)
        rows.add(listOf("Deudor", "Acreedor", "Monto_CLP", ""))

        // Filas 15..30 (16 filas disponibles; máximo teórico de transferencias = 10)
        val transferenciasTrunc = if (data.transferencias.size >
            Constants.MAX_SUGGESTED_TRANSFERS
        ) {
            onWarning(
                "Transferencias sugeridas (${data.transferencias.size}) exceden " +
                    "${Constants.MAX_SUGGESTED_TRANSFERS}; se truncan."
            )
            data.transferencias.take(Constants.MAX_SUGGESTED_TRANSFERS)
        } else {
            data.transferencias
        }

        for (t in transferenciasTrunc) {
            rows.add(listOf(t.deudor, t.acreedor, t.montoClp, ""))
        }

        // Rellenar hasta exactamente 29 filas (A2:D30)
        while (rows.size < Constants.LIQUIDACION_DATA_ROW_COUNT) {
            rows.add(listOf("", "", "", ""))
        }

        if (rows.size > Constants.LIQUIDACION_DATA_ROW_COUNT) {
            onWarning("Bloque de Liquidación excede 29 filas; se trunca a A2:D30.")
            return rows.take(Constants.LIQUIDACION_DATA_ROW_COUNT)
        }

        return rows
    }
}
