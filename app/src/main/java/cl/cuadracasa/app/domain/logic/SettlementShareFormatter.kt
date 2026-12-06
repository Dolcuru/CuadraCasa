package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.LiquidacionData

/**
 * Construye un resumen en texto plano listo para compartir por WhatsApp u otra app
 * a partir de los datos de liquidación del hogar.
 */
object SettlementShareFormatter {
    fun format(
        liquidacion: LiquidacionData,
        monthLabel: String,
        displayNameFor: (String) -> String
    ): String {
        val header = if (monthLabel.isNotBlank()) {
            "CuadraCasa · Liquidación ($monthLabel)"
        } else {
            "CuadraCasa · Liquidación del hogar"
        }

        return buildString {
            appendLine(header)
            appendLine()
            if (liquidacion.transferencias.isEmpty()) {
                append("Todo está cuadrado. No hay transferencias pendientes.")
            } else {
                appendLine("Transferencias pendientes:")
                liquidacion.transferencias.forEach { t ->
                    val deudor = displayNameFor(t.deudor)
                    val acreedor = displayNameFor(t.acreedor)
                    appendLine("• $deudor → $acreedor: ${ValidationUtils.formatClp(t.montoClp)}")
                }
            }

            if (liquidacion.saldos.isNotEmpty()) {
                appendLine()
                appendLine("Saldos por integrante:")
                liquidacion.saldos.forEach { s ->
                    val nombre = displayNameFor(s.integrante)
                    val prefix = if (s.saldoNetoClp > 0L) "+" else ""
                    val saldo = "$prefix${ValidationUtils.formatClp(s.saldoNetoClp)}"
                    val pagado = ValidationUtils.formatClp(s.pagadoClp)
                    appendLine("• $nombre: $saldo (pagó $pagado)")
                }
            }
        }.trimEnd()
    }
}
