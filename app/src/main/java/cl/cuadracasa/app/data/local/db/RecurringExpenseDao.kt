package cl.cuadracasa.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RecurringExpenseDao {
    @Query(
        """
        SELECT * FROM recurring_expenses
        WHERE spreadsheetId = :spreadsheetId
        ORDER BY isActive DESC, dayOfMonth ASC, descripcion ASC
        """
    )
    fun observeByHousehold(spreadsheetId: String): Flow<List<RecurringExpenseEntity>>

    @Query(
        """
        SELECT * FROM recurring_expenses
        WHERE spreadsheetId = :spreadsheetId
        ORDER BY isActive DESC, dayOfMonth ASC, descripcion ASC
        """
    )
    suspend fun getByHousehold(spreadsheetId: String): List<RecurringExpenseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecurringExpenseEntity)

    @Query("UPDATE recurring_expenses SET isActive = :isActive WHERE id = :id")
    suspend fun setActive(id: String, isActive: Boolean)

    @Query("UPDATE recurring_expenses SET lastAppliedMesAnio = :mesAnio WHERE id = :id")
    suspend fun markApplied(id: String, mesAnio: String?)

    @Query("UPDATE recurring_expenses SET lastAppliedMesAnio = :mesAnio WHERE id IN (:ids)")
    suspend fun markAppliedBatch(ids: List<String>, mesAnio: String)

    @Query("UPDATE recurring_expenses SET lastSkippedMesAnio = :mesAnio WHERE id = :id")
    suspend fun markSkipped(id: String, mesAnio: String?)

    @Query("DELETE FROM recurring_expenses WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM recurring_expenses WHERE spreadsheetId = :spreadsheetId")
    suspend fun deleteByHousehold(spreadsheetId: String)

    @Query("DELETE FROM recurring_expenses")
    suspend fun deleteAll()
}
