package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.AssignedItemDetail
import cl.cuadracasa.app.domain.model.BillSplitCalculation
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitMode
import java.util.Locale

object BillSplitShareFormatter {

    private data class GroupedItemLine(
        val displayName: String,
        val count: Int,
        val totalShareClp: Long,
        val sharedWithCount: Int
    )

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
                            val grouped = groupAssignedItems(share.assignedItems)
                            for (line in grouped) {
                                append("\n  - ")
                                if (line.count > 1) {
                                    append(line.count).append("x ")
                                }
                                append(line.displayName)
                                    .append(" · ")
                                    .append(ValidationUtils.formatClp(line.totalShareClp))
                                if (line.sharedWithCount > 1) {
                                    append(" (1/").append(line.sharedWithCount).append(")")
                                }
                            }
                            if (share.tipClp > 0L) {
                                append("\n  - Propina · ")
                                    .append(ValidationUtils.formatClp(share.tipClp))
                            }
                            if (share.adjustmentClp < 0L) {
                                append("\n  - Descuento · -")
                                    .append(ValidationUtils.formatClp(-share.adjustmentClp))
                            } else if (share.adjustmentClp > 0L) {
                                append("\n  - Cargo · +")
                                    .append(ValidationUtils.formatClp(share.adjustmentClp))
                            }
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

    private fun groupAssignedItems(items: List<AssignedItemDetail>): List<GroupedItemLine> {
        val grouped = LinkedHashMap<Pair<String, Int>, GroupedItemLine>()
        for (item in items) {
            val cleanName = ReceiptItemsParser.cleanItemName(item.nombre).ifBlank { item.nombre }
            val key = cleanName.lowercase(Locale.ROOT) to item.sharedWithCount
            val existing = grouped[key]
            grouped[key] = if (existing == null) {
                GroupedItemLine(
                    displayName = cleanName,
                    count = 1,
                    totalShareClp = item.shareClp,
                    sharedWithCount = item.sharedWithCount
                )
            } else {
                existing.copy(
                    count = existing.count + 1,
                    totalShareClp = existing.totalShareClp + item.shareClp
                )
            }
        }
        return grouped.values.toList()
    }
}
