package cl.cuadracasa.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda

@Entity(
    tableName = "recurring_expenses",
    indices = [Index(value = ["spreadsheetId", "isActive", "dayOfMonth"])]
)
data class RecurringExpenseEntity(
    @PrimaryKey val id: String,
    val spreadsheetId: String,
    val descripcion: String,
    val categoria: String,
    val moneda: String = Moneda.CLP.code,
    val montoOriginal: Double,
    val modoReparto: String = ModoReparto.IGUALES.sheetValue,
    val dayOfMonth: Int,
    val pagadoPor: String = "",
    val lastAppliedMesAnio: String? = null,
    val lastSkippedMesAnio: String? = null,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)
