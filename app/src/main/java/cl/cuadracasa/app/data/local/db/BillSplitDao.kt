package cl.cuadracasa.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BillSplitDao {
    @Query("SELECT * FROM bill_splits ORDER BY updatedAt DESC LIMIT 50")
    fun observeAll(): Flow<List<BillSplitEntity>>

    @Query("SELECT * FROM bill_splits WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): BillSplitEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BillSplitEntity)

    @Query("DELETE FROM bill_splits WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM bill_splits")
    suspend fun deleteAll()
}
