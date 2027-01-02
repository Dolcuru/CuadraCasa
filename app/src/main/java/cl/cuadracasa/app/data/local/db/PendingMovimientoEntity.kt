package cl.cuadracasa.app.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento

@Entity(tableName = "pending_movimientos")
data class PendingMovimientoEntity(
    @PrimaryKey val idUuid: String,
    val fecha: String,
    val mesAnio: String,
    val pagadoPor: String,
    val categoria: String,
    val descripcion: String,
    val moneda: String,
    val montoOriginal: Double,
    val tipoCambio: Double,
    val montoClp: Long,
    val modoReparto: String,
    val detalleRepartoJson: String,
    val registradoPor: String,
    val tipoMovimiento: String = TipoMovimiento.GASTO.sheetValue,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0")
    val isDeletedPending: Boolean = false
) {
    fun toDomain(): Movimiento = Movimiento(
        idUuid = idUuid,
        fecha = fecha,
        mesAnio = mesAnio,
        pagadoPor = pagadoPor,
        categoria = categoria,
        descripcion = descripcion,
        moneda = Moneda.fromCode(moneda),
        montoOriginal = montoOriginal,
        tipoCambio = tipoCambio,
        montoClp = montoClp,
        modoReparto = ModoReparto.fromSheetValue(modoReparto),
        detalleRepartoJson = detalleRepartoJson,
        registradoPor = registradoPor,
        tipoMovimiento = TipoMovimiento.fromSheetValue(tipoMovimiento)
    )

    companion object {
        fun fromDomain(movimiento: Movimiento): PendingMovimientoEntity = PendingMovimientoEntity(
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
            registradoPor = movimiento.registradoPor,
            tipoMovimiento = movimiento.tipoMovimiento.sheetValue
        )
    }
}
