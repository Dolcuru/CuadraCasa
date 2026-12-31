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
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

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
        private val jsonParser = Json { isLenient = true }

        internal fun serializeDraft(draft: BillSplitDraft): String = buildJsonObject {
            put("id", draft.id)
            put("titulo", draft.titulo)
            put("fechaIso", draft.fechaIso)
            put("mode", draft.mode.name)
            put("manualTotalClp", draft.manualTotalClp)
            draft.scannedTotalClp?.let { put("scannedTotalClp", it) }
            draft.payerId?.let { put("payerId", it) }
            draft.tipPercent?.let { put("tipPercent", it) }
            put("customTipClp", draft.customTipClp)
            put("adjustmentClp", draft.adjustmentClp)
            put("extraDistributionMode", draft.extraDistributionMode.name)
            put("createdAt", draft.createdAt)
            putJsonArray("items") {
                for (item in draft.items) {
                    add(
                        buildJsonObject {
                            put("id", item.id)
                            put("nombre", item.nombre)
                            put("cantidad", item.cantidad)
                            put("precioTotalClp", item.precioTotalClp)
                            if (item.descuentoAplicadoClp > 0L) {
                                put("descuentoAplicadoClp", item.descuentoAplicadoClp)
                            }
                            putJsonArray("asignadosIds") {
                                item.asignadosIds.forEach { add(JsonPrimitive(it)) }
                            }
                        }
                    )
                }
            }
            putJsonArray("participants") {
                for (p in draft.participants) {
                    add(
                        buildJsonObject {
                            put("id", p.id)
                            put("nombre", p.nombre)
                            if (!p.householdEmail.isNullOrBlank()) {
                                put("householdEmail", p.householdEmail)
                            }
                            put("isPagado", p.isPagado)
                        }
                    )
                }
            }
        }.toString()

        internal fun deserializeDraft(raw: String): BillSplitDraft? {
            if (raw.isBlank()) return null
            return runCatching {
                val obj = jsonParser.parseToJsonElement(raw) as? JsonObject ?: return null
                val id = obj.str("id").orEmpty()
                if (id.isBlank()) return null
                val modeName = obj.str("mode").orEmpty()
                val mode = BillSplitMode.entries.firstOrNull { it.name == modeName }
                    ?: BillSplitMode.POR_ITEM
                val extraModeName = obj.str("extraDistributionMode").orEmpty()
                val extraMode = ExtraDistributionMode.entries
                    .firstOrNull { it.name == extraModeName }
                    ?: ExtraDistributionMode.PROPORCIONAL
                BillSplitDraft(
                    id = id,
                    titulo = obj.str("titulo").orEmpty(),
                    fechaIso = obj.str("fechaIso").orEmpty(),
                    mode = mode,
                    manualTotalClp = obj.longVal("manualTotalClp") ?: 0L,
                    scannedTotalClp = obj.longVal("scannedTotalClp"),
                    items = parseItems(obj["items"] as? JsonArray),
                    participants = parseParticipants(obj["participants"] as? JsonArray),
                    payerId = obj.str("payerId"),
                    tipPercent = obj.intVal("tipPercent"),
                    customTipClp = obj.longVal("customTipClp") ?: 0L,
                    adjustmentClp = obj.longVal("adjustmentClp") ?: 0L,
                    extraDistributionMode = extraMode,
                    createdAt = obj.longVal("createdAt") ?: 0L
                )
            }.getOrNull()
        }

        private fun parseItems(array: JsonArray?): List<BillSplitItem> = array?.mapNotNull { el ->
            val itemObj = el as? JsonObject ?: return@mapNotNull null
            val itemId = itemObj.str("id").orEmpty()
            val nombre = itemObj.str("nombre").orEmpty()
            if (itemId.isBlank() || nombre.isBlank()) return@mapNotNull null
            val assigned = (itemObj["asignadosIds"] as? JsonArray)
                ?.mapNotNull { a -> (a as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content }
                ?.toSet()
                .orEmpty()
            BillSplitItem(
                id = itemId,
                nombre = nombre,
                cantidad = (itemObj.intVal("cantidad") ?: 1).coerceAtLeast(1),
                precioTotalClp = (itemObj.longVal("precioTotalClp") ?: 0L).coerceAtLeast(0L),
                descuentoAplicadoClp = (itemObj.longVal("descuentoAplicadoClp") ?: 0L)
                    .coerceAtLeast(0L),
                asignadosIds = assigned
            )
        }.orEmpty()

        private fun parseParticipants(array: JsonArray?): List<BillSplitParticipant> =
            array?.mapNotNull { el ->
                val pObj = el as? JsonObject ?: return@mapNotNull null
                val pId = pObj.str("id").orEmpty()
                val pName = pObj.str("nombre").orEmpty()
                if (pId.isBlank() || pName.isBlank()) return@mapNotNull null
                BillSplitParticipant(
                    id = pId,
                    nombre = pName,
                    householdEmail = pObj.str("householdEmail"),
                    isPagado = pObj.boolVal("isPagado") ?: false
                )
            }.orEmpty()

        private fun JsonObject.str(key: String): String? =
            (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

        private fun JsonObject.longVal(key: String): Long? =
            (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

        private fun JsonObject.intVal(key: String): Int? =
            (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

        private fun JsonObject.boolVal(key: String): Boolean? =
            (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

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
