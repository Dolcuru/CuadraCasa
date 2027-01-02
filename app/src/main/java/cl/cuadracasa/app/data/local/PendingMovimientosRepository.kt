package cl.cuadracasa.app.data.local

import androidx.room.withTransaction
import cl.cuadracasa.app.data.local.db.CuadraCasaDatabase
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Frontera de acceso local a la cola de movimientos pendientes (Room), exponiendo modelos de
 * dominio [Movimiento] y encapsulando transacciones y tombstones fuera de `ui/`.
 */
@Singleton
class PendingMovimientosRepository internal constructor(
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val transactionRunner: suspend (suspend () -> Unit) -> Unit = { block -> block() }
) {
    @Inject
    constructor(
        database: CuadraCasaDatabase,
        pendingMovimientoDao: PendingMovimientoDao
    ) : this(
        pendingMovimientoDao = pendingMovimientoDao,
        transactionRunner = { block -> database.withTransaction { block() } }
    )

    fun observePending(): Flow<List<Movimiento>> = pendingMovimientoDao
        .observePending()
        .map { entities -> entities.map(PendingMovimientoEntity::toDomain) }

    fun observePendingCount(): Flow<Int> = pendingMovimientoDao.observePendingCount()

    suspend fun getPendingBatch(limit: Int = DEFAULT_BATCH_LIMIT): List<Movimiento> =
        pendingMovimientoDao.getPendingBatch(limit).map(PendingMovimientoEntity::toDomain)

    suspend fun countPending(includeTombstones: Boolean = false): Int = if (includeTombstones) {
        pendingMovimientoDao.countPendingForSync()
    } else {
        pendingMovimientoDao.countPending()
    }

    suspend fun hasMatchingRecent(
        fecha: String,
        montoClp: Long,
        descripcion: String,
        tipoMovimiento: TipoMovimiento
    ): Boolean = pendingMovimientoDao.countMatchingRecent(
        fecha = fecha,
        montoClp = montoClp,
        descripcion = descripcion,
        tipoMovimiento = tipoMovimiento.sheetValue
    ) > 0

    suspend fun insert(
        movimiento: Movimiento,
        afterInsertInTransaction: (suspend () -> Unit)? = null
    ) {
        val entity = PendingMovimientoEntity.fromDomain(movimiento)
        if (afterInsertInTransaction == null) {
            pendingMovimientoDao.insert(entity)
        } else {
            transactionRunner {
                pendingMovimientoDao.insert(entity)
                afterInsertInTransaction()
            }
        }
    }

    suspend fun insertAll(movimientos: List<Movimiento>) {
        if (movimientos.isEmpty()) return
        pendingMovimientoDao.insertAll(movimientos.map(PendingMovimientoEntity::fromDomain))
    }

    suspend fun updatePendingIfUnsynced(movimiento: Movimiento): Boolean =
        pendingMovimientoDao.updatePendingIfUnsynced(
            idUuid = movimiento.idUuid,
            fecha = movimiento.fecha,
            mesAnio = movimiento.mesAnio,
            pagadoPor = movimiento.pagadoPor,
            categoria = movimiento.categoria,
            descripcion = movimiento.descripcion,
            moneda = movimiento.moneda.code,
            montoOriginal = movimiento.montoOriginal,
            tipoCambio = movimiento.tipoCambio,
            montoClp = movimiento.montoClp,
            modoReparto = movimiento.modoReparto.sheetValue,
            detalleRepartoJson = movimiento.detalleRepartoJson,
            tipoMovimiento = movimiento.tipoMovimiento.sheetValue
        ) > 0

    suspend fun deletePending(idUuid: String, markAsTombstone: Boolean): Boolean {
        val affectedRows = if (markAsTombstone) {
            pendingMovimientoDao.markDeletedPending(idUuid)
        } else {
            pendingMovimientoDao.deleteByUuid(idUuid)
        }
        return affectedRows > 0
    }

    suspend fun renameCategory(
        oldName: String,
        newName: String,
        tipoMovimiento: TipoMovimiento
    ): Int = pendingMovimientoDao.renameCategory(
        oldName = oldName,
        newName = newName,
        tipoMovimiento = tipoMovimiento.sheetValue
    )

    companion object {
        const val DEFAULT_BATCH_LIMIT = 100
    }
}
