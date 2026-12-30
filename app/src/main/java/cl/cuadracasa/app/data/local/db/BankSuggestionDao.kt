package cl.cuadracasa.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BankSuggestionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: BankSuggestionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(entities: List<BankSuggestionEntity>)

    @Query("SELECT * FROM bank_suggestions ORDER BY detectedAt DESC, id DESC")
    fun observeAll(): Flow<List<BankSuggestionEntity>>

    @Query("DELETE FROM bank_suggestions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM bank_suggestions WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM bank_suggestions WHERE detectedAt < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM bank_suggestions")
    suspend fun deleteAll()
}
