package cl.cuadracasa.app.data.local

import androidx.room.withTransaction
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.data.local.db.CuadraCasaDatabase
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.CategoryHistoryMatcher
import cl.cuadracasa.app.domain.logic.statements.StatementCategorizer
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class RegisteredSuggestionEntry(val pendingUuid: String, val suggestion: BankSuggestionEntity)

sealed interface RegisterBankSuggestionsBatchOutcome {
    data object Empty : RegisterBankSuggestionsBatchOutcome
    data class Registered(val entries: List<RegisteredSuggestionEntry>) :
        RegisterBankSuggestionsBatchOutcome
}

sealed interface UndoBankSuggestionsBatchOutcome {
    data object AlreadySynced : UndoBankSuggestionsBatchOutcome
    data class Undone(val restoredCount: Int, val alreadySyncedCount: Int) :
        UndoBankSuggestionsBatchOutcome
}

/**
 * Repositorio local de sugerencias bancarias (Room) que centraliza registro masivo atómico
 * y deshacer seguro sin duplicar movimientos que ya se sincronizaron en Google Sheets.
 */
@Singleton
class BankSuggestionRepository internal constructor(
    private val bankSuggestionDao: BankSuggestionDao,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val onEnqueueSync: () -> Unit,
    private val isSyncing: suspend () -> Boolean = { false },
    private val database: CuadraCasaDatabase? = null,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    @Inject
    constructor(
        database: CuadraCasaDatabase,
        bankSuggestionDao: BankSuggestionDao,
        pendingMovimientoDao: PendingMovimientoDao,
        syncScheduler: SyncScheduler,
        syncStatusRepository: SyncStatusRepository,
        @DefaultDispatcher defaultDispatcher: CoroutineDispatcher
    ) : this(
        bankSuggestionDao = bankSuggestionDao,
        pendingMovimientoDao = pendingMovimientoDao,
        onEnqueueSync = syncScheduler::enqueueSync,
        isSyncing = { syncStatusRepository.syncStatus.first() == SyncStatus.SINCRONIZANDO },
        database = database,
        defaultDispatcher = defaultDispatcher
    )

    private val batchMutex = Mutex()

    private suspend fun <T> runInTransaction(block: suspend () -> T): T =
        database?.withTransaction { block() } ?: block()

    fun observeAll(): Flow<List<BankSuggestionEntity>> = bankSuggestionDao.observeAll()

    suspend fun dismiss(suggestionId: Long) {
        bankSuggestionDao.deleteById(suggestionId)
    }

    suspend fun restore(suggestion: BankSuggestionEntity) {
        bankSuggestionDao.insertIgnore(suggestion.copy(id = 0L))
    }

    suspend fun registerAll(
        suggestions: List<BankSuggestionEntity>,
        pagadoPor: String,
        registradoPor: String,
        modoReparto: ModoReparto,
        detalleRepartoJson: String,
        usdRate: Double,
        categoryHistory: Map<String, String>,
        expenseCategories: List<String>
    ): RegisterBankSuggestionsBatchOutcome = batchMutex.withLock {
        val pairs = withContext(defaultDispatcher) {
            buildBatchSuggestionPairs(
                suggestions = suggestions,
                pagadoPor = pagadoPor,
                registradoPor = registradoPor,
                modoReparto = modoReparto,
                detalleRepartoJson = detalleRepartoJson,
                usdRate = usdRate,
                categoryHistory = categoryHistory,
                expenseCategories = expenseCategories
            )
        }
        if (pairs.isEmpty()) return@withLock RegisterBankSuggestionsBatchOutcome.Empty

        val pendingEntities = pairs.map { (entity, _) -> entity }
        val suggestionIds = pairs.map { (_, suggestion) -> suggestion.id }

        runInTransaction {
            pendingMovimientoDao.insertAll(pendingEntities)
            bankSuggestionDao.deleteByIds(suggestionIds)
        }
        onEnqueueSync()

        RegisterBankSuggestionsBatchOutcome.Registered(
            entries = pairs.map { (entity, suggestion) ->
                RegisteredSuggestionEntry(
                    pendingUuid = entity.idUuid,
                    suggestion = suggestion
                )
            }
        )
    }

    /**
     * Revierte únicamente los movimientos del lote que todavía siguen pendientes localmente en Room.
     * Los que ya fueron sincronizados a Google Sheets no se restauran como sugerencia para evitar
     * cobros duplicados.
     */
    suspend fun undoRegisterAll(
        entries: List<RegisteredSuggestionEntry>
    ): UndoBankSuggestionsBatchOutcome = batchMutex.withLock {
        if (entries.isEmpty()) return@withLock UndoBankSuggestionsBatchOutcome.AlreadySynced

        val allUuids = entries.map { it.pendingUuid }
        val syncingNow = isSyncing()
        val restoredCount = runInTransaction {
            val stillPendingUuids = pendingMovimientoDao.getExistingUuids(allUuids).toSet()
            if (stillPendingUuids.isEmpty()) {
                0
            } else {
                if (syncingNow) {
                    stillPendingUuids.forEach { uuid ->
                        pendingMovimientoDao.markDeletedPending(uuid)
                    }
                } else {
                    pendingMovimientoDao.deleteByUuids(stillPendingUuids.toList())
                }
                val toRestore = entries
                    .filter { it.pendingUuid in stillPendingUuids }
                    .map { it.suggestion.copy(id = 0L) }
                bankSuggestionDao.insertAllIgnore(toRestore)
                toRestore.size
            }
        }
        if (restoredCount > 0 && syncingNow) {
            onEnqueueSync()
        }

        if (restoredCount == 0) {
            UndoBankSuggestionsBatchOutcome.AlreadySynced
        } else {
            UndoBankSuggestionsBatchOutcome.Undone(
                restoredCount = restoredCount,
                alreadySyncedCount = entries.size - restoredCount
            )
        }
    }

    companion object {
        internal fun buildBatchSuggestionPairs(
            suggestions: List<BankSuggestionEntity>,
            pagadoPor: String,
            registradoPor: String,
            modoReparto: ModoReparto,
            detalleRepartoJson: String,
            usdRate: Double,
            categoryHistory: Map<String, String>,
            expenseCategories: List<String>
        ): List<Pair<PendingMovimientoEntity, BankSuggestionEntity>> =
            suggestions.mapNotNull { suggestion ->
                val moneda = Moneda.fromCode(suggestion.moneda)
                val montoOriginal = suggestion.montoOriginal
                if (!montoOriginal.isFinite() || montoOriginal <= 0.0) return@mapNotNull null
                val tipoCambio = if (moneda == Moneda.USD) usdRate else 1.0
                val montoClp = if (moneda == Moneda.USD) {
                    (montoOriginal * tipoCambio).roundToLong()
                } else {
                    montoOriginal.roundToLong()
                }
                if (montoClp <= 0L) return@mapNotNull null
                val cleanDesc = suggestion.descripcion.trim().ifBlank { suggestion.bankName }
                val categoria = CategoryHistoryMatcher.suggestCategory(
                    description = cleanDesc,
                    history = categoryHistory,
                    availableCategories = expenseCategories
                ) ?: StatementCategorizer.categorize(
                    description = cleanDesc,
                    tipo = TipoMovimiento.GASTO,
                    availableExpenseCategories = expenseCategories
                )
                val fechaIso = suggestion.fechaIso.ifBlank { DateTimeUtils.todayIsoSantiago() }
                val entity = PendingMovimientoEntity(
                    idUuid = UUID.randomUUID().toString(),
                    fecha = fechaIso,
                    mesAnio = DateTimeUtils.deriveMesAnio(fechaIso),
                    pagadoPor = pagadoPor,
                    categoria = categoria,
                    descripcion = cleanDesc,
                    moneda = moneda.code,
                    montoOriginal = montoOriginal,
                    tipoCambio = tipoCambio,
                    montoClp = montoClp,
                    modoReparto = modoReparto.sheetValue,
                    detalleRepartoJson = detalleRepartoJson,
                    registradoPor = registradoPor,
                    tipoMovimiento = TipoMovimiento.GASTO.sheetValue
                )
                entity to suggestion
            }
    }
}
