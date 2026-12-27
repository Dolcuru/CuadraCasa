package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object RepartoCalculator {
    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, Double?>>() {}.type

    /**
     * Genera el mapa email -> porcentaje materializado al momento de insertar el gasto.
     * - Iguales y 100% Común: cuota = 100.0 / N, redondeada a 2 decimales sumando exactamente 100.
     * - Porcentaje: porcentajes ingresados por el usuario, validando suma == 100.
     * - Personal: { pagadoPorEmail: 100.0 }.
     */
    fun calcularDetalleReparto(
        modo: ModoReparto,
        integrantes: List<Integrante>,
        pagadoPorEmail: String,
        porcentajesManuales: Map<String, Double> = emptyMap()
    ): Map<String, Double> {
        val activeMembers = integrantes
            .map { it.email.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        return when (modo) {
            ModoReparto.IGUALES, ModoReparto.CIEN_COMUN -> {
                require(activeMembers.isNotEmpty()) {
                    "Debe haber al menos un integrante con correo en Configuración."
                }
                val n = activeMembers.size
                val baseCentis = 10_000 / n
                val remainder = 10_000 - (baseCentis * n)
                val result = LinkedHashMap<String, Double>(n)
                activeMembers.forEachIndexed { index, email ->
                    val centis = if (index >= n - remainder) baseCentis + 1 else baseCentis
                    result[email] = centis / 100.0
                }
                result
            }

            ModoReparto.PORCENTAJE -> {
                require(activeMembers.isNotEmpty()) {
                    "Debe haber al menos un integrante con correo en Configuración."
                }
                val result = LinkedHashMap<String, Double>(activeMembers.size)
                var sum = 0.0
                for (email in activeMembers) {
                    val raw = porcentajesManuales.entries
                        .firstOrNull { it.key.equals(email, ignoreCase = true) }
                        ?.value ?: 0.0
                    require(raw.isFinite() && raw >= 0.0) {
                        "Los porcentajes deben ser válidos y no negativos."
                    }
                    val rounded = (raw * 100.0).roundToInt() / 100.0
                    result[email] = rounded
                    sum += rounded
                }
                require(abs(sum - 100.0) <= 0.01) {
                    val formattedSum = String.format(Locale.US, "%.2f", sum)
                    "Los porcentajes deben sumar exactamente 100% (actual: $formattedSum%)."
                }
                result
            }

            ModoReparto.PERSONAL, ModoReparto.INGRESO, ModoReparto.TRANSFERENCIA -> {
                val payer = pagadoPorEmail.trim()
                require(payer.isNotBlank()) { "El integrante debe tener un correo válido." }
                linkedMapOf(payer to 100.0)
            }
        }
    }

    fun toJson(detalle: Map<String, Double>): String = gson.toJson(detalle)

    fun fromJson(json: String): Map<String, Double> {
        if (json.isBlank()) return emptyMap()
        return try {
            val raw = gson.fromJson<Map<String, Double?>>(json, mapType) ?: return emptyMap()
            buildMap(raw.size) {
                for ((key, value) in raw) {
                    if (value != null && value.isFinite() && value >= 0.0) {
                        put(key, value)
                    }
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
