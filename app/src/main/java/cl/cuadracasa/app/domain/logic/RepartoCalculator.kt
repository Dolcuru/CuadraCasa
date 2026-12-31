package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Movimiento
import java.math.BigInteger
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

object RepartoCalculator {
    private val jsonParser = Json { isLenient = true }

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
                var sumCentis = 0L
                for (email in activeMembers) {
                    val raw = porcentajesManuales.entries
                        .firstOrNull { it.key.equals(email, ignoreCase = true) }
                        ?.value ?: 0.0
                    require(raw.isFinite() && raw in 0.0..100.0) {
                        "Los porcentajes deben ser válidos y estar entre 0% y 100%."
                    }
                    val centis = (raw * 100.0).roundToInt().toLong()
                    result[email] = centis / 100.0
                    sumCentis += centis
                }
                require(abs(sumCentis - 10_000L) <= 1L) {
                    val formattedSum = String.format(Locale.US, "%.2f", sumCentis / 100.0)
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

    /**
     * Genera una semilla estable de 64 bits (FNV-1a + finalizador SplitMix64) a partir de [key]
     * para distribuir aleatoriamente restos de división manteniendo resultados reproducibles
     * entre recálculos y dispositivos.
     */
    internal fun stableSeed(key: String): Long {
        var h = -3750763034362895579L
        for (ch in key) {
            h = h xor ch.code.toLong()
            h *= 1099511628211L
        }
        h = (h xor (h ushr 30)) * -4658895280553007687L
        h = (h xor (h ushr 27)) * -7723592293110705685L
        return h xor (h ushr 31)
    }

    /**
     * Distribuye un monto entero [total] (positivo o negativo) proporcionalmente a [weights]
     * usando aritmética entera exacta (resto mayor / Hamilton) para que la suma cuadre
     * exactamente con [total]. Cuando hay empate en los restos (p. ej. partes iguales) y [seed]
     * es no nulo, los pesos sobrantes se asignan en forma aleatoria reproducible por [seed].
     */
    internal fun distribuirMontoEntero(
        total: Long,
        weights: List<Long>,
        seed: Long? = null
    ): List<Long> {
        if (weights.isEmpty()) return emptyList()
        if (total == 0L) return List(weights.size) { 0L }
        if (total < 0L) {
            val safeMagnitude = total.coerceAtLeast(-Long.MAX_VALUE)
            return distribuirMontoEntero(-safeMagnitude, weights, seed).map { -it }
        }

        val cleanWeights = weights.map { it.coerceAtLeast(0L) }
        val cleanSum = cleanWeights.fold(BigInteger.ZERO) { acc, w ->
            acc.add(BigInteger.valueOf(w))
        }
        val effectiveWeights = if (cleanSum > BigInteger.ZERO) {
            cleanWeights
        } else {
            List(weights.size) { 1L }
        }
        val effectiveSum = if (cleanSum > BigInteger.ZERO) {
            cleanSum
        } else {
            BigInteger.valueOf(effectiveWeights.size.toLong())
        }

        val totalBig = BigInteger.valueOf(total)
        val floors = LongArray(effectiveWeights.size)
        val remainders = Array(effectiveWeights.size) { BigInteger.ZERO }
        var allocated = 0L

        for (i in effectiveWeights.indices) {
            val numerator = totalBig.multiply(BigInteger.valueOf(effectiveWeights[i]))
            val qr = numerator.divideAndRemainder(effectiveSum)
            val floored = qr[0].longValueExact()
            floors[i] = floored
            remainders[i] = qr[1]
            allocated += floored
        }

        val left = (total - allocated).toInt()
        if (left > 0) {
            val order = if (seed != null) {
                val shuffled = effectiveWeights.indices.toMutableList()
                shuffled.shuffle(Random(seed))
                val tieBreakRank = IntArray(effectiveWeights.size)
                shuffled.forEachIndexed { rank, idx -> tieBreakRank[idx] = rank }
                effectiveWeights.indices.sortedWith(
                    compareByDescending<Int> { remainders[it] }
                        .thenBy { tieBreakRank[it] }
                )
            } else {
                effectiveWeights.indices.sortedWith(
                    compareByDescending<Int> { remainders[it] }
                        .thenByDescending { effectiveWeights[it] }
                        .thenBy { it }
                )
            }
            for (k in 0 until left) {
                floors[order[k]] += 1L
            }
        }
        return floors.toList()
    }

    /**
     * Reparte `mov.montoClp` en montos enteros CLP por integrante (clave = email en minúsculas)
     * cuya suma cuadra exactamente con el monto del movimiento.
     *
     * En gastos en partes iguales (`IGUALES` / `CIEN_COMUN`) con porcentajes homogéneos se divide
     * en partes exactamente iguales sin arrastrar el redondeo decimal del JSON (ej. 33.33/33.34),
     * asignando el resto en forma aleatoria reproducible por movimiento (`idUuid`).
     */
    fun distribuirMovimientoClp(
        mov: Movimiento,
        effectiveDetalle: Map<String, Double>
    ): Map<String, Long> {
        if (effectiveDetalle.isEmpty() || mov.montoClp == 0L) return emptyMap()

        val merged = LinkedHashMap<String, Double>(effectiveDetalle.size)
        for ((emailRaw, pct) in effectiveDetalle) {
            val key = emailRaw.trim().lowercase(Locale.ROOT)
            if (key.isBlank() || !pct.isFinite() || pct <= 0.0) continue
            merged[key] = (merged[key] ?: 0.0) + pct
        }
        if (merged.isEmpty()) return emptyMap()

        val orderedEntries = merged.entries
            .sortedBy { it.key }
            .map { it.key to it.value }

        val totalPct = orderedEntries.sumOf { it.second }
        if (totalPct <= 0.0) return emptyMap()

        val totalToDistribute = if (abs(totalPct - 100.0) <= 0.05) {
            mov.montoClp
        } else {
            (mov.montoClp.toDouble() * (totalPct / 100.0)).roundToLong()
        }
        if (totalToDistribute == 0L) return emptyMap()

        if (orderedEntries.size == 1) {
            return mapOf(orderedEntries[0].first to totalToDistribute)
        }

        val isEqualMode = mov.modoReparto == ModoReparto.IGUALES ||
            mov.modoReparto == ModoReparto.CIEN_COMUN
        val minPct = orderedEntries.minOf { it.second }
        val maxPct = orderedEntries.maxOf { it.second }
        val weights = if (isEqualMode && (maxPct - minPct) <= 0.02) {
            List(orderedEntries.size) { 1L }
        } else {
            orderedEntries.map { (_, pct) -> (pct * 10_000.0).roundToLong().coerceAtLeast(0L) }
        }

        val seedKey = mov.idUuid.trim().lowercase(Locale.ROOT).ifBlank {
            "${mov.fecha}|${mov.pagadoPor.trim().lowercase(Locale.ROOT)}|" +
                "${mov.montoClp}|${mov.descripcion.trim()}"
        }
        val shares = distribuirMontoEntero(
            total = totalToDistribute,
            weights = weights,
            seed = stableSeed(seedKey)
        )

        val result = LinkedHashMap<String, Long>(orderedEntries.size)
        orderedEntries.forEachIndexed { idx, (emailKey, _) ->
            result[emailKey] = shares[idx]
        }
        return result
    }

    fun toJson(detalle: Map<String, Double>): String = buildJsonObject {
        for ((key, value) in detalle) {
            put(key, value)
        }
    }.toString()

    fun fromJson(json: String): Map<String, Double> {
        if (json.isBlank()) return emptyMap()
        return try {
            val obj = jsonParser.parseToJsonElement(json) as? JsonObject ?: return emptyMap()
            buildMap(obj.size) {
                for ((key, element) in obj) {
                    val value = (element as? JsonPrimitive)
                        ?.takeIf { it !is JsonNull }
                        ?.doubleOrNull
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
