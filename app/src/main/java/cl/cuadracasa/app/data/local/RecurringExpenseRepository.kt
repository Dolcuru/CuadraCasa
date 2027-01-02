package cl.cuadracasa.app.data.local

import androidx.room.withTransaction
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.db.CuadraCasaDatabase
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.di.DefaultDispatcher
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.RecurringExpensePlanner
import cl.cuadracasa.app.domain.logic.RecurringMonthSummary
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SaveRecurringOutcome {
    data class ValidationError(val message: String) : SaveRecurringOutcome
    data class Saved(val descripcion: String, val isUpdate: Boolean) : SaveRecurringOutcome
}

sealed interface RegisterRecurringOutcome {
    data object AlreadyApplied : RegisterRecurringOutcome
    data object RequiresUsdConfirmation : RegisterRecurringOutcome
    data class ValidationError(val message: String) : RegisterRecurringOutcome
    data class Registered(
        val entityId: String,
        val descripcion: String,
        val previousAppliedMesAnio: String?,
        val pendingUuid: String
    ) : RegisterRecurringOutcome
}

sealed interface RegisterAllDueOutcome {
    data object NothingToRegister : RegisterAllDueOutcome
    data class RequiresUsdConfirmation(val firstItem: EvaluatedRecurringExpense) :
        RegisterAllDueOutcome

    data class Registered(val count: Int) : RegisterAllDueOutcome
}

data class SkipRecurringOutcome(
    val entityId: String,
    val descripcion: String,
    val previousSkippedMesAnio: String?
)

/**
 * Repositorio local de cuentas fijas mensuales (Room) que centraliza observación por hogar,
 * validaciones CRUD, registro rápido con encolado de sincronización y acciones de deshacer.
 */
@Singleton
class RecurringExpenseRepository internal constructor(
    private val recurringExpenseDao: RecurringExpenseDao,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val preferencesRepository: PreferencesRepository,
    private val onEnqueueSync: () -> Unit,
    private val isSyncing: suspend () -> Boolean = { false },
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private var database: CuadraCasaDatabase? = null

    @Inject
    constructor(
        database: CuadraCasaDatabase,
        preferencesRepository: PreferencesRepository,
        syncScheduler: SyncScheduler,
        syncStatusRepository: SyncStatusRepository,
        @DefaultDispatcher defaultDispatcher: CoroutineDispatcher
    ) : this(
        recurringExpenseDao = database.recurringExpenseDao(),
        pendingMovimientoDao = database.pendingMovimientoDao(),
        preferencesRepository = preferencesRepository,
        onEnqueueSync = syncScheduler::enqueueSync,
        isSyncing = { syncStatusRepository.syncStatus.first() == SyncStatus.SINCRONIZANDO },
        defaultDispatcher = defaultDispatcher
    ) {
        this.database = database
    }

    private val registerMutex = Mutex()

    private suspend fun <T> runInTransaction(block: suspend () -> T): T =
        database?.withTransaction { block() } ?: block()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeSummaryForActiveHousehold(
        todayProvider: () -> LocalDate = DateTimeUtils::todaySantiago
    ): Flow<RecurringMonthSummary> = preferencesRepository.spreadsheetIdFlow
        .map { resolveScopeKey(it) }
        .distinctUntilChanged()
        .flatMapLatest { scopeKey ->
            recurringExpenseDao.observeByHousehold(scopeKey).map { items ->
                RecurringExpensePlanner.evaluateForMonth(items, today = todayProvider())
            }
        }
        .flowOn(defaultDispatcher)

    suspend fun save(
        existingId: String?,
        descripcion: String,
        categoria: String,
        fallbackCategory: String,
        montoClp: Long,
        dayOfMonth: Int,
        modoReparto: ModoReparto,
        pagadoPor: String
    ): SaveRecurringOutcome {
        val cleanDesc = descripcion.trim()
        if (cleanDesc.isBlank()) {
            return SaveRecurringOutcome.ValidationError(
                "Ingresa una descripción para la cuenta fija."
            )
        }
        if (montoClp <= 0L) {
            return SaveRecurringOutcome.ValidationError("Ingresa un monto válido mayor a \$0.")
        }
        val clampedDay = dayOfMonth.coerceIn(1, 31)
        val safeModo = when (modoReparto) {
            ModoReparto.IGUALES, ModoReparto.CIEN_COMUN, ModoReparto.PERSONAL -> modoReparto
            else -> ModoReparto.IGUALES
        }
        val cleanCat = categoria.trim().ifBlank { fallbackCategory }
        val scopeKey = resolveScopeKey(preferencesRepository.getSpreadsheetId())
        val existing = existingId?.let { id ->
            recurringExpenseDao.getByHousehold(scopeKey).firstOrNull { it.id == id }
        }
        val entity = RecurringExpenseEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            spreadsheetId = scopeKey,
            descripcion = cleanDesc,
            categoria = cleanCat,
            moneda = Moneda.CLP.code,
            montoOriginal = montoClp.toDouble(),
            modoReparto = safeModo.sheetValue,
            dayOfMonth = clampedDay,
            pagadoPor = pagadoPor.trim(),
            lastAppliedMesAnio = existing?.lastAppliedMesAnio,
            lastSkippedMesAnio = existing?.lastSkippedMesAnio,
            isActive = existing?.isActive ?: true,
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        recurringExpenseDao.upsert(entity)
        return SaveRecurringOutcome.Saved(descripcion = cleanDesc, isUpdate = existing != null)
    }

    suspend fun setActive(id: String, active: Boolean) {
        recurringExpenseDao.setActive(id, active)
    }

    suspend fun delete(id: String) {
        recurringExpenseDao.deleteById(id)
    }

    suspend fun deleteByHousehold(spreadsheetId: String) {
        recurringExpenseDao.deleteByHousehold(spreadsheetId)
    }

    suspend fun markApplied(id: String, mesAnio: String?) {
        recurringExpenseDao.markApplied(id, mesAnio)
    }

    suspend fun registerNow(
        item: EvaluatedRecurringExpense,
        integrantes: List<Integrante>,
        userEmail: String,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): RegisterRecurringOutcome = registerMutex.withLock {
        if (Moneda.fromCode(item.entity.moneda) != Moneda.CLP) {
            return@withLock RegisterRecurringOutcome.RequiresUsdConfirmation
        }
        val yearMonth = YearMonth.from(today)
        val mesAnio = yearMonth.toString()
        val liveEntity = recurringExpenseDao.getByHousehold(item.entity.spreadsheetId)
            .firstOrNull { it.id == item.entity.id }
            ?: item.entity
        if (liveEntity.lastAppliedMesAnio == mesAnio) {
            return@withLock RegisterRecurringOutcome.AlreadyApplied
        }
        val pendingEntity = try {
            RecurringExpensePlanner.buildPendingMovimiento(
                entity = liveEntity,
                yearMonth = yearMonth,
                integrantes = integrantes,
                currentUserEmail = userEmail
            )
        } catch (e: IllegalArgumentException) {
            return@withLock RegisterRecurringOutcome.ValidationError(
                e.message ?: "No se pudo registrar la cuenta fija."
            )
        }
        runInTransaction {
            pendingMovimientoDao.insert(pendingEntity)
            recurringExpenseDao.markApplied(liveEntity.id, mesAnio)
        }
        onEnqueueSync()
        RegisterRecurringOutcome.Registered(
            entityId = liveEntity.id,
            descripcion = liveEntity.descripcion,
            previousAppliedMesAnio = liveEntity.lastAppliedMesAnio,
            pendingUuid = pendingEntity.idUuid
        )
    }

    /**
     * Revierte el registro rápido solo si el movimiento aún sigue pendiente localmente.
     * Devuelve `false` si ya fue sincronizado a Google Sheets para evitar duplicar cobros.
     */
    suspend fun undoRegister(
        entityId: String,
        previousAppliedMesAnio: String?,
        pendingUuid: String
    ): Boolean = registerMutex.withLock {
        val syncingNow = isSyncing()
        val undone = runInTransaction {
            val existing = pendingMovimientoDao.getByUuid(pendingUuid)
            if (existing == null || existing.isDeletedPending) {
                false
            } else {
                val affected = if (syncingNow) {
                    pendingMovimientoDao.markDeletedPending(pendingUuid)
                } else {
                    pendingMovimientoDao.deleteByUuid(pendingUuid)
                }
                if (affected > 0) {
                    recurringExpenseDao.markApplied(entityId, previousAppliedMesAnio)
                    true
                } else {
                    false
                }
            }
        }
        if (undone && syncingNow) {
            onEnqueueSync()
        }
        undone
    }

    suspend fun registerAllDue(
        dueItems: List<EvaluatedRecurringExpense>,
        integrantes: List<Integrante>,
        userEmail: String,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): RegisterAllDueOutcome = registerMutex.withLock {
        if (dueItems.isEmpty()) return@withLock RegisterAllDueOutcome.NothingToRegister
        val clpItems = dueItems.filter { Moneda.fromCode(it.entity.moneda) == Moneda.CLP }
        if (clpItems.isEmpty()) {
            return@withLock RegisterAllDueOutcome.RequiresUsdConfirmation(dueItems.first())
        }
        val yearMonth = YearMonth.from(today)
        val mesAnio = yearMonth.toString()
        val liveById = clpItems
            .map { it.entity.spreadsheetId }
            .distinct()
            .flatMap { scopeKey -> recurringExpenseDao.getByHousehold(scopeKey) }
            .associateBy { it.id }
        val builtPairs = clpItems.mapNotNull { item ->
            val liveEntity = liveById[item.entity.id] ?: item.entity
            if (liveEntity.lastAppliedMesAnio == mesAnio) return@mapNotNull null
            runCatching {
                liveEntity to RecurringExpensePlanner.buildPendingMovimiento(
                    entity = liveEntity,
                    yearMonth = yearMonth,
                    integrantes = integrantes,
                    currentUserEmail = userEmail
                )
            }.getOrNull()
        }
        if (builtPairs.isEmpty()) return@withLock RegisterAllDueOutcome.NothingToRegister
        runInTransaction {
            pendingMovimientoDao.insertAll(builtPairs.map { it.second })
            recurringExpenseDao.markAppliedBatch(
                ids = builtPairs.map { it.first.id },
                mesAnio = mesAnio
            )
        }
        onEnqueueSync()
        RegisterAllDueOutcome.Registered(count = builtPairs.size)
    }

    suspend fun skipForMonth(
        item: EvaluatedRecurringExpense,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): SkipRecurringOutcome {
        val mesAnio = YearMonth.from(today).toString()
        recurringExpenseDao.markSkipped(item.entity.id, mesAnio)
        return SkipRecurringOutcome(
            entityId = item.entity.id,
            descripcion = item.entity.descripcion,
            previousSkippedMesAnio = item.entity.lastSkippedMesAnio
        )
    }

    suspend fun undoSkip(entityId: String, previousSkippedMesAnio: String?) {
        recurringExpenseDao.markSkipped(entityId, previousSkippedMesAnio)
    }

    companion object {
        internal fun resolveScopeKey(spreadsheetId: String?): String =
            spreadsheetId?.trim().orEmpty().ifBlank { PreferencesRepository.LOCAL_SCOPE_KEY }
    }
}
