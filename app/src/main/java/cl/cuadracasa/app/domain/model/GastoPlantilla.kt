package cl.cuadracasa.app.domain.model

/**
 * Plantilla local de un gasto frecuente del hogar (ej. arriendo, luz, internet)
 * para rellenar el formulario de registro en un toque.
 */
data class GastoPlantilla(
    val id: String,
    val descripcion: String,
    val categoria: String,
    val moneda: String = Moneda.CLP.code,
    val montoOriginal: Double,
    val modoReparto: String = ModoReparto.PERSONAL.sheetValue
)
