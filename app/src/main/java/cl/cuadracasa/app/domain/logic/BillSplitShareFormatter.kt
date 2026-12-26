package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.BillSplitCalculation
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitMode

object BillSplitShareFormatter {

    fun formatForSharing(
        draft: BillSplitDraft,
        calculation: BillSplitCalculation,
        includeItemBreakdown: Boolean,
        transferInfo: String? = null
    ): String {
        val title = draft.titulo.trim().ifBlank { "Cuenta dividida" }
        val payer = draft.participants.firstOrNull { it.id == draft.payerId }
            ?: draft.participants.firstOrNull()

        return buildString {
            append("*").append(title).append("*")
            if (draft.fechaIso.isNotBlank()) {
                append(" (").append(draft.fechaIso).append(")")
            }
            append("\nTotal: ").append(ValidationUtils.formatClp(calculation.finalTotalClp))

            if (calculation.tipClp > 0L) {
                append(" · Propina: ").append(ValidationUtils.formatClp(calculation.tipClp))
            }
            if (calculation.adjustmentClp < 0L) {
                append(" · Desc.: -").append(ValidationUtils.formatClp(-calculation.adjustmentClp))
            } else if (calculation.adjustmentClp > 0L) {
                append(" · Cargo: +").append(ValidationUtils.formatClp(calculation.adjustmentClp))
            }

            if (payer != null) {
                append("\nPagó: ").append(payer.nombre)
            }

            if (calculation.transfers.isNotEmpty() && payer != null) {
                append("\n\nTransferir a ").append(payer.nombre).append(":")
                for (transfer in calculation.transfers) {
                    append("\n• ")
                        .append(transfer.from.nombre)
                        .append(": ")
                        .append(ValidationUtils.formatClp(transfer.amountClp))
                    if (transfer.isPagado) {
                        append(" (Pagado ✓)")
                    }
                    if (includeItemBreakdown && draft.mode == BillSplitMode.POR_ITEM) {
                        val share = calculation.shares.firstOrNull {
                            it.participant.id == transfer.from.id
                        }
                        if (share != null && share.assignedItems.isNotEmpty()) {
                            val summary = share.assignedItems.joinToString(", ") { item ->
                                if (item.sharedWithCount > 1) {
                                    "${item.nombre} (1/${item.sharedWithCount})"
                                } else {
                                    item.nombre
                                }
                            }
                            append("\n   ").append(summary)
                        }
                    }
                }
            } else if (calculation.shares.isNotEmpty()) {
                append("\n\nDetalle por persona:")
                for (share in calculation.shares) {
                    append("\n• ")
                        .append(share.participant.nombre)
                        .append(": ")
                        .append(ValidationUtils.formatClp(share.totalClp))
                }
            }

            val cleanTransferInfo = transferInfo?.trim().orEmpty()
            if (cleanTransferInfo.isNotBlank()) {
                append("\n\nDatos de transferencia:\n").append(cleanTransferInfo)
            }
        }
    }
}
