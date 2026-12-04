package cl.cuadracasa.app.domain.model

data class PresupuestoItem(
    val rowNumber: Int,
    val categoria: String,
    val presupuestoMensualClp: Long,
    val mesReferencia: String,
    val gastadoMesClp: Long,
    val disponibleClp: Long,
    val porcentajeUso: Double,
    val updatedAt: String
)
