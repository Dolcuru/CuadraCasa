package cl.cuadracasa.app.domain.model

import cl.cuadracasa.app.core.DateTimeUtils
import java.util.UUID

enum class BillSplitMode {
    IGUALES,
    POR_ITEM
}

enum class ExtraDistributionMode {
    PROPORCIONAL,
    IGUALES
}

enum class BillSplitPrefillScope {
    MY_SHARE,
    HOUSEHOLD_SHARE
}

data class BillSplitItem(
    val id: String = UUID.randomUUID().toString(),
    val nombre: String,
    val cantidad: Int = 1,
    val precioTotalClp: Long,
    val descuentoAplicadoClp: Long = 0L,
    val asignadosIds: Set<String> = emptySet()
)

data class BillSplitParticipant(
    val id: String = UUID.randomUUID().toString(),
    val nombre: String,
    val householdEmail: String? = null,
    val isPagado: Boolean = false
) {
    val isHouseholdMember: Boolean
        get() = !householdEmail.isNullOrBlank()
}

data class BillSplitDraft(
    val id: String = UUID.randomUUID().toString(),
    val titulo: String = "",
    val fechaIso: String = DateTimeUtils.todayIsoSantiago(),
    val mode: BillSplitMode = BillSplitMode.POR_ITEM,
    val manualTotalClp: Long = 0L,
    val scannedTotalClp: Long? = null,
    val items: List<BillSplitItem> = emptyList(),
    val participants: List<BillSplitParticipant> = emptyList(),
    val payerId: String? = null,
    val tipPercent: Int? = 0,
    val customTipClp: Long = 0L,
    val adjustmentClp: Long = 0L,
    val extraDistributionMode: ExtraDistributionMode = ExtraDistributionMode.PROPORCIONAL,
    val createdAt: Long = System.currentTimeMillis()
)

data class AssignedItemDetail(
    val itemId: String,
    val nombre: String,
    val shareClp: Long,
    val sharedWithCount: Int
)

data class ParticipantShare(
    val participant: BillSplitParticipant,
    val baseClp: Long,
    val tipClp: Long,
    val adjustmentClp: Long,
    val totalClp: Long,
    val assignedItems: List<AssignedItemDetail>
)

data class BillSplitTransfer(
    val from: BillSplitParticipant,
    val to: BillSplitParticipant,
    val amountClp: Long,
    val isPagado: Boolean
)

data class BillSplitCalculation(
    val itemsSubtotalClp: Long,
    val baseTotalClp: Long,
    val tipClp: Long,
    val adjustmentClp: Long,
    val finalTotalClp: Long,
    val scannedTotalDiffClp: Long?,
    val unassignedItemsCount: Int,
    val unassignedAmountClp: Long,
    val shares: List<ParticipantShare>,
    val transfers: List<BillSplitTransfer>,
    val pendingReceiveClp: Long,
    val paidReceiveClp: Long
) {
    val allTransfersPaid: Boolean
        get() = transfers.isNotEmpty() && transfers.all { it.isPagado }
}

data class BillSplitRecord(
    val id: String,
    val titulo: String,
    val fechaIso: String,
    val totalClp: Long,
    val mode: BillSplitMode,
    val draft: BillSplitDraft,
    val allPaid: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

data class BillSplitExpensePrefill(
    val descripcion: String,
    val fechaIso: String,
    val montoClp: Long,
    val pagadoPorEmail: String,
    val modoReparto: ModoReparto,
    val porcentajesPorEmail: Map<String, Double> = emptyMap()
)

data class ParsedReceiptItem(
    val nombre: String,
    val cantidad: Int = 1,
    val precioTotalClp: Long,
    val descuentoAplicadoClp: Long = 0L
)

data class ParsedReceiptDetailed(
    val comercio: String,
    val fechaIso: String?,
    val items: List<ParsedReceiptItem>,
    val subtotalClp: Long?,
    val propinaClp: Long?,
    val descuentoClp: Long?,
    val totalClp: Long?,
    val engine: cl.cuadracasa.app.domain.logic.ReceiptEngine
)
