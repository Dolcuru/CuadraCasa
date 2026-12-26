package cl.cuadracasa.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "bill_splits",
    indices = [
        Index(value = ["updatedAt"])
    ]
)
data class BillSplitEntity(
    @PrimaryKey val id: String,
    val titulo: String,
    val fechaIso: String,
    val totalClp: Long,
    val mode: String,
    val payloadJson: String,
    val allPaid: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)
