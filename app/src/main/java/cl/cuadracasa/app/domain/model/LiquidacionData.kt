package cl.cuadracasa.app.domain.model

data class SaldoIntegrante(
    val integrante: String,
    val pagadoClp: Long,
    val correspondeClp: Long,
    val saldoNetoClp: Long
)

data class TransferenciaSugerida(val deudor: String, val acreedor: String, val montoClp: Long)

data class LiquidacionData(
    val saldos: List<SaldoIntegrante>,
    val transferencias: List<TransferenciaSugerida>
)
