package cl.cuadracasa.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "bank_suggestions",
    indices = [Index(value = ["dedupKey"], unique = true)]
)
data class BankSuggestionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bankId: String,
    val bankName: String,
    val descripcion: String,
    val moneda: String,
    val montoOriginal: Double,
    val fechaIso: String,
    val dedupKey: String,
    val detectedAt: Long = System.currentTimeMillis()
)
