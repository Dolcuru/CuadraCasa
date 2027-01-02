package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.domain.model.AssignedItemDetail
import cl.cuadracasa.app.domain.model.BillSplitCalculation
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitExpensePrefill
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitPrefillScope
import cl.cuadracasa.app.domain.model.BillSplitTransfer
import cl.cuadracasa.app.domain.model.ExtraDistributionMode
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.ParticipantShare
import java.math.BigInteger
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

object BillSplitCalculator {

    private const val MAX_ITEM_UNITS = 30
    private val HUNDRED = BigInteger.valueOf(100L)
    private val FIFTY = BigInteger.valueOf(50L)

    fun resolveTipClp(baseSubtotalClp: Long, tipPercent: Int?, customTipClp: Long): Long {
        val safeBase = baseSubtotalClp.coerceAtLeast(0L)
        return if (tipPercent != null) {
            val safePct = tipPercent.coerceIn(0, 100)
            BigInteger.valueOf(safeBase)
                .multiply(BigInteger.valueOf(safePct.toLong()))
                .add(FIFTY)
                .divide(HUNDRED)
                .longValueExact()
        } else {
            customTipClp.coerceAtLeast(0L)
        }
    }

    fun splitItemIntoUnits(item: BillSplitItem): List<BillSplitItem> {
        val count = item.cantidad.coerceIn(1, MAX_ITEM_UNITS)
        if (count <= 1) return listOf(item)
        val unitWeights = List(count) { 1L }
        val unitPrices = distributeAmount(item.precioTotalClp.coerceAtLeast(0L), unitWeights)
        val unitDiscounts =
            distributeAmount(item.descuentoAplicadoClp.coerceAtLeast(0L), unitWeights)
        return unitPrices.mapIndexed { idx, price ->
            BillSplitItem(
                id = if (idx == 0) item.id else UUID.randomUUID().toString(),
                nombre = "${item.nombre} (${idx + 1}/$count)",
                cantidad = 1,
                precioTotalClp = price,
                descuentoAplicadoClp = unitDiscounts[idx],
                asignadosIds = emptySet()
            )
        }
    }

    fun calculate(draft: BillSplitDraft): BillSplitCalculation {
        val participants = draft.participants
        val validIds = participants.map { it.id }.toSet()

        val itemsSubtotalClp = draft.items.sumOf { it.precioTotalClp.coerceAtLeast(0L) }
        val baseTotalClp = when (draft.mode) {
            BillSplitMode.IGUALES -> draft.manualTotalClp.coerceAtLeast(0L)
            BillSplitMode.POR_ITEM -> itemsSubtotalClp
        }
        val tipClp = resolveTipClp(baseTotalClp, draft.tipPercent, draft.customTipClp)
        val effectiveAdjustment = draft.adjustmentClp.coerceAtLeast(-(baseTotalClp + tipClp))
        val finalTotalClp = (baseTotalClp + tipClp + effectiveAdjustment).coerceAtLeast(0L)

        var unassignedCount = 0
        var unassignedAmount = 0L

        val baseByParticipant = LongArray(participants.size)
        val assignedItemsByParticipant = Array(participants.size) {
            mutableListOf<AssignedItemDetail>()
        }

        if (participants.isNotEmpty()) {
            when (draft.mode) {
                BillSplitMode.IGUALES -> {
                    val equalBases = distributeAmount(
                        total = baseTotalClp,
                        weights = List(participants.size) { 1L },
                        seed = RepartoCalculator.stableSeed("${draft.id}:base")
                    )
                    for (i in participants.indices) {
                        baseByParticipant[i] = equalBases[i]
                    }
                }

                BillSplitMode.POR_ITEM -> {
                    val idToIndex = participants.withIndex().associate { it.value.id to it.index }
                    for (item in draft.items) {
                        val price = item.precioTotalClp.coerceAtLeast(0L)
                        val activeAssignees = item.asignadosIds
                            .filter { it in validIds }
                            .mapNotNull { idToIndex[it] }
                            .sorted()
                        if (activeAssignees.isEmpty()) {
                            unassignedCount++
                            unassignedAmount += price
                        } else {
                            val itemShares = distributeAmount(
                                total = price,
                                weights = List(activeAssignees.size) { 1L },
                                seed = RepartoCalculator.stableSeed("${draft.id}:item:${item.id}")
                            )
                            activeAssignees.forEachIndexed { pos, participantIdx ->
                                val share = itemShares[pos]
                                baseByParticipant[participantIdx] += share
                                assignedItemsByParticipant[participantIdx] += AssignedItemDetail(
                                    itemId = item.id,
                                    nombre = item.nombre,
                                    shareClp = share,
                                    sharedWithCount = activeAssignees.size
                                )
                            }
                        }
                    }
                }
            }
        } else if (draft.mode == BillSplitMode.POR_ITEM) {
            unassignedCount = draft.items.size
            unassignedAmount = itemsSubtotalClp
        }

        val assignedBaseSum = baseByParticipant.sum()
        val extraWeights = if (participants.isEmpty()) {
            emptyList()
        } else if (draft.mode == BillSplitMode.POR_ITEM &&
            draft.extraDistributionMode == ExtraDistributionMode.PROPORCIONAL &&
            assignedBaseSum > 0L
        ) {
            baseByParticipant.toList()
        } else {
            List(participants.size) { 1L }
        }

        val tipShares = if (participants.isEmpty()) {
            emptyList()
        } else {
            distributeAmount(
                total = tipClp,
                weights = extraWeights,
                seed = RepartoCalculator.stableSeed("${draft.id}:tip")
            )
        }

        val adjustmentShares = if (participants.isEmpty()) {
            emptyList()
        } else if (effectiveAdjustment < 0L) {
            // Un descuento nunca deja la cuota de alguien en negativo.
            val capacities = participants.indices.map { i ->
                (baseByParticipant[i] + tipShares[i]).coerceAtLeast(0L)
            }
            distributeDiscountWithinCapacity(
                discountAbs = -effectiveAdjustment,
                preferredWeights = extraWeights,
                capacities = capacities,
                seed = RepartoCalculator.stableSeed("${draft.id}:adjustment")
            ).map { -it }
        } else {
            distributeAmount(
                total = effectiveAdjustment,
                weights = extraWeights,
                seed = RepartoCalculator.stableSeed("${draft.id}:adjustment")
            )
        }

        val shares = participants.mapIndexed { idx, participant ->
            val base = baseByParticipant[idx]
            val tip = tipShares[idx]
            val adj = adjustmentShares[idx]
            val total = (base + tip + adj).coerceAtLeast(0L)
            ParticipantShare(
                participant = participant,
                baseClp = base,
                tipClp = tip,
                adjustmentClp = adj,
                totalClp = total,
                assignedItems = assignedItemsByParticipant[idx]
            )
        }

        val payer = participants.firstOrNull { it.id == draft.payerId }
            ?: participants.firstOrNull()

        val transfers = if (payer == null) {
            emptyList()
        } else {
            shares.mapNotNull { share ->
                if (share.participant.id == payer.id || share.totalClp <= 0L) {
                    null
                } else {
                    BillSplitTransfer(
                        from = share.participant,
                        to = payer,
                        amountClp = share.totalClp,
                        isPagado = share.participant.isPagado
                    )
                }
            }
        }

        val pendingReceive = transfers.filterNot { it.isPagado }.sumOf { it.amountClp }
        val paidReceive = transfers.filter { it.isPagado }.sumOf { it.amountClp }

        val scannedDiff = if (draft.mode == BillSplitMode.POR_ITEM &&
            draft.scannedTotalClp != null &&
            draft.scannedTotalClp > 0L
        ) {
            draft.scannedTotalClp - finalTotalClp
        } else {
            null
        }?.takeIf { it != 0L }

        return BillSplitCalculation(
            itemsSubtotalClp = itemsSubtotalClp,
            baseTotalClp = baseTotalClp,
            tipClp = tipClp,
            adjustmentClp = effectiveAdjustment,
            finalTotalClp = finalTotalClp,
            scannedTotalDiffClp = scannedDiff,
            unassignedItemsCount = unassignedCount,
            unassignedAmountClp = unassignedAmount,
            shares = shares,
            transfers = transfers,
            pendingReceiveClp = pendingReceive,
            paidReceiveClp = paidReceive
        )
    }

    /**
     * Construye el prefill para precargar [cl.cuadracasa.app.ui.expense.NuevoGastoViewModel]
     * respetando el esquema existente de Google Sheets (`Individual`, `Partes iguales`, `Porcentaje`).
     */
    fun buildRegistrarPrefill(
        draft: BillSplitDraft,
        calculation: BillSplitCalculation,
        householdMembers: List<Integrante>,
        currentUserEmail: String,
        scope: BillSplitPrefillScope
    ): BillSplitExpensePrefill? {
        val cleanUserEmail = currentUserEmail.trim()
        val description = draft.titulo.trim().ifBlank { "Cuenta dividida" }
        val householdEmails = householdMembers
            .map { it.email.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        val payerHouseholdEmail = calculation.shares
            .firstOrNull { it.participant.id == draft.payerId }
            ?.participant
            ?.householdEmail
            ?.takeIf { email -> householdEmails.any { it.equals(email, ignoreCase = true) } }
            ?: cleanUserEmail.takeIf { it.isNotBlank() }
            ?: householdEmails.firstOrNull().orEmpty()

        return when (scope) {
            BillSplitPrefillScope.MY_SHARE -> buildMySharePrefill(
                draft = draft,
                calculation = calculation,
                description = description,
                cleanUserEmail = cleanUserEmail,
                payerHouseholdEmail = payerHouseholdEmail
            )

            BillSplitPrefillScope.HOUSEHOLD_SHARE -> buildHouseholdSharePrefill(
                draft = draft,
                calculation = calculation,
                description = description,
                householdEmails = householdEmails,
                payerHouseholdEmail = payerHouseholdEmail
            )
        }
    }

    private fun buildMySharePrefill(
        draft: BillSplitDraft,
        calculation: BillSplitCalculation,
        description: String,
        cleanUserEmail: String,
        payerHouseholdEmail: String
    ): BillSplitExpensePrefill? {
        val myShare = calculation.shares.firstOrNull {
            it.participant.householdEmail.equals(cleanUserEmail, ignoreCase = true)
        } ?: calculation.shares.firstOrNull { it.participant.id == draft.payerId }
            ?: calculation.shares.firstOrNull()
            ?: return null
        if (myShare.totalClp <= 0L) return null
        return BillSplitExpensePrefill(
            descripcion = description,
            fechaIso = draft.fechaIso,
            montoClp = myShare.totalClp,
            pagadoPorEmail = cleanUserEmail.ifBlank { payerHouseholdEmail },
            modoReparto = ModoReparto.PERSONAL
        )
    }

    private fun buildHouseholdSharePrefill(
        draft: BillSplitDraft,
        calculation: BillSplitCalculation,
        description: String,
        householdEmails: List<String>,
        payerHouseholdEmail: String
    ): BillSplitExpensePrefill? {
        val matchedShares = LinkedHashMap<String, Long>()
        for (email in householdEmails) {
            matchedShares[email] = calculation.shares
                .filter { it.participant.householdEmail.equals(email, ignoreCase = true) }
                .sumOf { it.totalClp }
        }
        val householdTotal = matchedShares.values.sum()
        if (householdTotal <= 0L) return null

        val activeParticipating = matchedShares.filterValues { it > 0L }
        if (activeParticipating.size == 1) {
            return buildSingleHouseholdMemberPrefill(
                draft = draft,
                householdEmails = householdEmails,
                onlyEmail = activeParticipating.keys.first(),
                payerHouseholdEmail = payerHouseholdEmail,
                householdTotal = householdTotal
            )
        }

        val allHouseholdEqual = householdEmails.isNotEmpty() &&
            activeParticipating.size == householdEmails.size &&
            (matchedShares.values.max() - matchedShares.values.min() <= 1L)
        if (allHouseholdEqual) {
            return BillSplitExpensePrefill(
                descripcion = description,
                fechaIso = draft.fechaIso,
                montoClp = householdTotal,
                pagadoPorEmail = payerHouseholdEmail,
                modoReparto = ModoReparto.IGUALES
            )
        }

        val centis = distributeAmount(
            total = 10_000L,
            weights = householdEmails.map { matchedShares[it] ?: 0L }
        )
        val percentages = LinkedHashMap<String, Double>(householdEmails.size)
        householdEmails.forEachIndexed { idx, email ->
            percentages[email] = centis[idx] / 100.0
        }
        return BillSplitExpensePrefill(
            descripcion = description,
            fechaIso = draft.fechaIso,
            montoClp = householdTotal,
            pagadoPorEmail = payerHouseholdEmail,
            modoReparto = ModoReparto.PORCENTAJE,
            porcentajesPorEmail = percentages
        )
    }

    private fun buildSingleHouseholdMemberPrefill(
        draft: BillSplitDraft,
        householdEmails: List<String>,
        onlyEmail: String,
        payerHouseholdEmail: String,
        householdTotal: Long
    ): BillSplitExpensePrefill {
        val description = draft.titulo.trim().ifBlank { "Cuenta dividida" }
        if (onlyEmail.equals(payerHouseholdEmail, ignoreCase = true)) {
            return BillSplitExpensePrefill(
                descripcion = description,
                fechaIso = draft.fechaIso,
                montoClp = householdTotal,
                pagadoPorEmail = onlyEmail,
                modoReparto = ModoReparto.PERSONAL
            )
        }
        val percentages = householdEmails.associateWith { email ->
            if (email.equals(onlyEmail, ignoreCase = true)) 100.0 else 0.0
        }
        return BillSplitExpensePrefill(
            descripcion = description,
            fechaIso = draft.fechaIso,
            montoClp = householdTotal,
            pagadoPorEmail = payerHouseholdEmail,
            modoReparto = ModoReparto.PORCENTAJE,
            porcentajesPorEmail = percentages
        )
    }

    /**
     * Distribuye un monto entero [total] (positivo o negativo) proporcionalmente a [weights]
     * usando aritmética entera exacta (resto mayor / Hamilton) para que la suma sea exactamente
     * [total]. Cuando [seed] es no nulo, los empates de resto se asignan en forma aleatoria
     * reproducible.
     */
    internal fun distributeAmount(
        total: Long,
        weights: List<Long>,
        seed: Long? = null
    ): List<Long> = RepartoCalculator.distribuirMontoEntero(total, weights, seed)

    private fun distributeDiscountWithinCapacity(
        discountAbs: Long,
        preferredWeights: List<Long>,
        capacities: List<Long>,
        seed: Long? = null
    ): List<Long> {
        val totalCap = capacities.sum()
        if (totalCap <= 0L || discountAbs <= 0L) return List(capacities.size) { 0L }
        val cappedDiscount = discountAbs.coerceAtMost(totalCap)
        val allocated = LongArray(capacities.size)
        var remaining = cappedDiscount
        val active = capacities.indices.filter { capacities[it] > 0L }.toMutableList()
        var step = 0

        while (remaining > 0L && active.isNotEmpty()) {
            val stepWeights = active.map { idx ->
                val pref = preferredWeights.getOrElse(idx) { 1L }.coerceAtLeast(0L)
                if (pref > 0L) pref else 1L
            }
            val stepSeed = seed?.let { it xor (step.toLong() * -7046029254386353131L) }
            val proposal = distributeAmount(remaining, stepWeights, stepSeed)
            var overflow = 0L
            val nextActive = mutableListOf<Int>()
            active.forEachIndexed { pos, idx ->
                val room = capacities[idx] - allocated[idx]
                val wanted = proposal[pos]
                if (wanted >= room) {
                    allocated[idx] += room
                    overflow += wanted - room
                } else {
                    allocated[idx] += wanted
                    nextActive += idx
                }
            }
            if (abs(overflow - remaining) == 0L) break
            remaining = overflow
            active.clear()
            active.addAll(nextActive)
            step++
        }
        return allocated.toList()
    }
}
