package cl.cuadracasa.app.data.local

import cl.cuadracasa.app.data.local.db.BillSplitDao
import cl.cuadracasa.app.data.local.db.BillSplitEntity
import cl.cuadracasa.app.di.IoDispatcher
import cl.cuadracasa.app.domain.logic.BillSplitCalculator
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitParticipant
import cl.cuadracasa.app.domain.model.BillSplitRecord
import cl.cuadracasa.app.domain.model.ExtraDistributionMode
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class BillSplitRepository @Inject constructor(
    private val billSplitDao: BillSplitDao,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {

    fun observeHistory(): Flow<List<BillSplitRecord>> = billSplitDao
        .observeAll()
        .map { entities -> entities.mapNotNull(::entityToRecord) }
        .flowOn(ioDispatcher)

    suspend fun saveDraft(draft: BillSplitDraft, nowMs: Long = System.currentTimeMillis()) =
        withContext(ioDispatcher) {
            val calculation = BillSplitCalculator.calculate(draft)
            val entity = BillSplitEntity(
                id = draft.id,
                titulo = draft.titulo.trim().ifBlank { "Cuenta dividida" },
                fechaIso = draft.fechaIso,
                totalClp = calculation.finalTotalClp,
                mode = draft.mode.name,
                payloadJson = serializeDraft(draft),
                allPaid = calculation.allTransfersPaid,
                createdAt = draft.createdAt,
                updatedAt = nowMs
            )
            billSplitDao.upsert(entity)
        }

    suspend fun deleteById(id: String) = withContext(ioDispatcher) {
        billSplitDao.deleteById(id)
    }

    suspend fun deleteAll() = withContext(ioDispatcher) {
        billSplitDao.deleteAll()
    }

    companion object {
        internal fun serializeDraft(draft: BillSplitDraft): String {
            val root = JsonObject().apply {
                addProperty("id", draft.id)
                addProperty("titulo", draft.titulo)
                addProperty("fechaIso", draft.fechaIso)
                addProperty("mode", draft.mode.name)
                addProperty("manualTotalClp", draft.manualTotalClp)
                if (draft.scannedTotalClp != null) {
                    addProperty("scannedTotalClp", draft.scannedTotalClp)
                }
                if (draft.payerId != null) {
                    addProperty("payerId", draft.payerId)
                }
                if (draft.tipPercent != null) {
                    addProperty("tipPercent", draft.tipPercent)
                }
                addProperty("customTipClp", draft.customTipClp)
                addProperty("adjustmentClp", draft.adjustmentClp)
                addProperty("extraDistributionMode", draft.extraDistributionMode.name)
                addProperty("createdAt", draft.createdAt)

                val itemsArr = JsonArray()
                for (item in draft.items) {
                    itemsArr.add(
                        JsonObject().apply {
                            addProperty("id", item.id)
                            addProperty("nombre", item.nombre)
                            addProperty("cantidad", item.cantidad)
                            addProperty("precioTotalClp", item.precioTotalClp)
                            if (item.descuentoAplicadoClp > 0L) {
                                addProperty("descuentoAplicadoClp", item.descuentoAplicadoClp)
                            }
                            val assignedArr = JsonArray()
                            item.asignadosIds.forEach { assignedArr.add(it) }
                            add("asignadosIds", assignedArr)
                        }
                    )
                }
                add("items", itemsArr)

                val participantsArr = JsonArray()
                for (p in draft.participants) {
                    participantsArr.add(
                        JsonObject().apply {
                            addProperty("id", p.id)
                            addProperty("nombre", p.nombre)
                            if (!p.householdEmail.isNullOrBlank()) {
                                addProperty("householdEmail", p.householdEmail)
                            }
                            addProperty("isPagado", p.isPagado)
                        }
                    )
                }
                add("participants", participantsArr)
            }
            return root.toString()
        }

        internal fun deserializeDraft(raw: String): BillSplitDraft? {
            if (raw.isBlank()) return null
            return runCatching {
                val obj = JsonParser.parseString(raw).asJsonObject
                val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                if (id.isBlank()) return null
                val titulo = obj.get("titulo")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val fechaIso = obj.get("fechaIso")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val modeName = obj.get("mode")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val mode = BillSplitMode.entries.firstOrNull { it.name == modeName }
                    ?: BillSplitMode.POR_ITEM
                val manualTotalClp = obj.get("manualTotalClp")
                    ?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                val scannedTotalClp = obj.get("scannedTotalClp")
                    ?.takeIf { !it.isJsonNull }?.asLong
                val payerId = obj.get("payerId")?.takeIf { !it.isJsonNull }?.asString
                val tipPercent = obj.get("tipPercent")?.takeIf { !it.isJsonNull }?.asInt
                val customTipClp = obj.get("customTipClp")
                    ?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                val adjustmentClp = obj.get("adjustmentClp")
                    ?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                val extraModeName = obj.get("extraDistributionMode")
                    ?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val extraMode = ExtraDistributionMode.entries
                    .firstOrNull { it.name == extraModeName }
                    ?: ExtraDistributionMode.PROPORCIONAL
                val createdAt = obj.get("createdAt")?.takeIf { !it.isJsonNull }?.asLong ?: 0L

                val items = obj.getAsJsonArray("items")?.mapNotNull { el ->
                    if (!el.isJsonObject) return@mapNotNull null
                    val itemObj = el.asJsonObject
                    val itemId = itemObj.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    val nombre = itemObj.get("nombre")
                        ?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    if (itemId.isBlank() || nombre.isBlank()) return@mapNotNull null
                    val cantidad = itemObj.get("cantidad")?.takeIf { !it.isJsonNull }?.asInt ?: 1
                    val precio = itemObj.get("precioTotalClp")
                        ?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    val descuentoAplicado = itemObj.get("descuentoAplicadoClp")
                        ?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    val assigned = itemObj.getAsJsonArray("asignadosIds")
                        ?.mapNotNull { a -> a.takeIf { !it.isJsonNull }?.asString }
                        ?.toSet()
                        ?: emptySet()
                    BillSplitItem(
                        id = itemId,
                        nombre = nombre,
                        cantidad = cantidad.coerceAtLeast(1),
                        precioTotalClp = precio.coerceAtLeast(0L),
                        descuentoAplicadoClp = descuentoAplicado.coerceAtLeast(0L),
                        asignadosIds = assigned
                    )
                }.orEmpty()

                val participants = obj.getAsJsonArray("participants")?.mapNotNull { el ->
                    if (!el.isJsonObject) return@mapNotNull null
                    val pObj = el.asJsonObject
                    val pId = pObj.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    val pName = pObj.get("nombre")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    if (pId.isBlank() || pName.isBlank()) return@mapNotNull null
                    val email = pObj.get("householdEmail")?.takeIf { !it.isJsonNull }?.asString
                    val isPagado = pObj.get("isPagado")?.takeIf { !it.isJsonNull }?.asBoolean
                        ?: false
                    BillSplitParticipant(
                        id = pId,
                        nombre = pName,
                        householdEmail = email,
                        isPagado = isPagado
                    )
                }.orEmpty()

                BillSplitDraft(
                    id = id,
                    titulo = titulo,
                    fechaIso = fechaIso,
                    mode = mode,
                    manualTotalClp = manualTotalClp,
                    scannedTotalClp = scannedTotalClp,
                    items = items,
                    participants = participants,
                    payerId = payerId,
                    tipPercent = tipPercent,
                    customTipClp = customTipClp,
                    adjustmentClp = adjustmentClp,
                    extraDistributionMode = extraMode,
                    createdAt = createdAt
                )
            }.getOrNull()
        }

        private fun entityToRecord(entity: BillSplitEntity): BillSplitRecord? {
            val draft = deserializeDraft(entity.payloadJson) ?: return null
            val mode = BillSplitMode.entries.firstOrNull { it.name == entity.mode } ?: draft.mode
            return BillSplitRecord(
                id = entity.id,
                titulo = entity.titulo,
                fechaIso = entity.fechaIso,
                totalClp = entity.totalClp,
                mode = mode,
                draft = draft,
                allPaid = entity.allPaid,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt
            )
        }
    }
}
