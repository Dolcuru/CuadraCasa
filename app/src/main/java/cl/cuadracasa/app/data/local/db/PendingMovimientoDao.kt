package cl.cuadracasa.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingMovimientoDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: PendingMovimientoEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<PendingMovimientoEntity>)

    @Query(
        """
        SELECT * FROM pending_movimientos
        WHERE isDeletedPending = 0
        ORDER BY createdAt ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingBatch(limit: Int): List<PendingMovimientoEntity>

    @Query("SELECT * FROM pending_movimientos ORDER BY createdAt ASC LIMIT :limit")
    suspend fun getSyncBatch(limit: Int): List<PendingMovimientoEntity>

    @Query(
        """
        UPDATE pending_movimientos
        SET fecha = :fecha,
            mesAnio = :mesAnio,
            pagadoPor = :pagadoPor,
            categoria = :categoria,
            descripcion = :descripcion,
            moneda = :moneda,
            montoOriginal = :montoOriginal,
            tipoCambio = :tipoCambio,
            montoClp = :montoClp,
            modoReparto = :modoReparto,
            detalleRepartoJson = :detalleRepartoJson,
            tipoMovimiento = :tipoMovimiento
        WHERE idUuid = :idUuid
          AND isDeletedPending = 0
        """
    )
    suspend fun updatePendingIfUnsynced(
        idUuid: String,
        fecha: String,
        mesAnio: String,
        pagadoPor: String,
        categoria: String,
        descripcion: String,
        moneda: String,
        montoOriginal: Double,
        tipoCambio: Double,
        montoClp: Long,
        modoReparto: String,
        detalleRepartoJson: String,
        tipoMovimiento: String
    ): Int

    @Query("SELECT * FROM pending_movimientos WHERE idUuid = :idUuid LIMIT 1")
    suspend fun getByUuid(idUuid: String): PendingMovimientoEntity?

    @Query(
        """
        DELETE FROM pending_movimientos
        WHERE idUuid = :idUuid
          AND fecha = :fecha
          AND mesAnio = :mesAnio
          AND pagadoPor = :pagadoPor
          AND categoria = :categoria
          AND descripcion = :descripcion
          AND moneda = :moneda
          AND montoOriginal = :montoOriginal
          AND tipoCambio = :tipoCambio
          AND montoClp = :montoClp
          AND modoReparto = :modoReparto
          AND detalleRepartoJson = :detalleRepartoJson
          AND tipoMovimiento = :tipoMovimiento
          AND isDeletedPending = 0
        """
    )
    suspend fun deleteIfUnchanged(
        idUuid: String,
        fecha: String,
        mesAnio: String,
        pagadoPor: String,
        categoria: String,
        descripcion: String,
        moneda: String,
        montoOriginal: Double,
        tipoCambio: Double,
        montoClp: Long,
        modoReparto: String,
        detalleRepartoJson: String,
        tipoMovimiento: String
    ): Int

    @Query(
        """
        SELECT idUuid FROM pending_movimientos
        WHERE idUuid IN (:uuids)
          AND isDeletedPending = 0
        """
    )
    suspend fun getExistingUuids(uuids: List<String>): List<String>

    @Query("DELETE FROM pending_movimientos WHERE idUuid IN (:uuids)")
    suspend fun deleteByUuids(uuids: List<String>): Int

    @Query("SELECT COUNT(*) FROM pending_movimientos WHERE isDeletedPending = 0")
    suspend fun countPending(): Int

    @Query("SELECT COUNT(*) FROM pending_movimientos")
    suspend fun countPendingForSync(): Int

    @Query("SELECT COUNT(*) FROM pending_movimientos WHERE isDeletedPending = 0")
    fun observePendingCount(): Flow<Int>

    @Query(
        """
        SELECT * FROM pending_movimientos
        WHERE isDeletedPending = 0
        ORDER BY createdAt DESC
        """
    )
    fun observePending(): Flow<List<PendingMovimientoEntity>>

    @Query(
        """
        UPDATE pending_movimientos
        SET categoria = :newName
        WHERE LOWER(categoria) = LOWER(:oldName)
          AND UPPER(tipoMovimiento) = UPPER(:tipoMovimiento)
          AND isDeletedPending = 0
        """
    )
    suspend fun renameCategory(oldName: String, newName: String, tipoMovimiento: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM pending_movimientos
        WHERE fecha = :fecha
          AND montoClp = :montoClp
          AND LOWER(TRIM(descripcion)) = LOWER(TRIM(:descripcion))
          AND UPPER(tipoMovimiento) = UPPER(:tipoMovimiento)
          AND isDeletedPending = 0
        """
    )
    suspend fun countMatchingRecent(
        fecha: String,
        montoClp: Long,
        descripcion: String,
        tipoMovimiento: String
    ): Int

    @Query(
        """
        UPDATE pending_movimientos
        SET isDeletedPending = 1
        WHERE idUuid = :idUuid
          AND isDeletedPending = 0
        """
    )
    suspend fun markDeletedPending(idUuid: String): Int

    @Query(
        """
        DELETE FROM pending_movimientos
        WHERE idUuid = :idUuid
          AND isDeletedPending = 1
        """
    )
    suspend fun deleteTombstoneByUuid(idUuid: String): Int

    @Query("DELETE FROM pending_movimientos WHERE idUuid = :idUuid")
    suspend fun deleteByUuid(idUuid: String): Int

    @Query("DELETE FROM pending_movimientos")
    suspend fun deleteAll()
}
