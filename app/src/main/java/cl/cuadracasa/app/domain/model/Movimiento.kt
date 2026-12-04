package cl.cuadracasa.app.domain.model

data class Movimiento(
    val idUuid: String,
    val fecha: String,
    val mesAnio: String,
    val pagadoPor: String,
    val categoria: String,
    val descripcion: String,
    val moneda: Moneda,
    val montoOriginal: Double,
    val tipoCambio: Double,
    val montoClp: Long,
    val modoReparto: ModoReparto,
    val detalleRepartoJson: String,
    val registradoPor: String,
    val tipoMovimiento: TipoMovimiento = TipoMovimiento.GASTO
)
