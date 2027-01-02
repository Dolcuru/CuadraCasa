package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.domain.model.Movimiento

/**
 * Serializa una lista de movimientos a CSV UTF-8 (con BOM para compatibilidad directa con Excel)
 * protegiendo celdas contra inyección de fórmulas.
 */
object MovimientosCsvExporter {
    private val formulaPrefixes = charArrayOf('=', '+', '-', '@', '\t')
    private val periodPattern = Regex("""^\d{4}(-\d{2})?$""")

    fun buildFileName(selectedPeriod: String?): String {
        val cleanPeriod = selectedPeriod?.trim().orEmpty()
        return if (periodPattern.matches(cleanPeriod)) {
            "cuadracasa_$cleanPeriod.csv"
        } else {
            "cuadracasa_movimientos.csv"
        }
    }

    fun formatCsv(
        pendingMovimientos: List<Movimiento>,
        syncedMovimientos: List<Movimiento>,
        displayNameFor: (String) -> String,
        recipientDisplayNameFor: (Movimiento) -> String?
    ): String = buildString {
        append('\uFEFF')
        appendLine(
            "Fecha,Mes,Tipo,Categoría,Descripción,Pagado por,Receptor," +
                "Moneda,Monto original,Tipo cambio,Monto CLP,Modo reparto,Estado"
        )
        pendingMovimientos.forEach { mov ->
            appendRow(
                mov = mov,
                estado = "Pendiente",
                displayNameFor = displayNameFor,
                recipientDisplayNameFor = recipientDisplayNameFor
            )
        }
        syncedMovimientos.forEach { mov ->
            appendRow(
                mov = mov,
                estado = "Sincronizado",
                displayNameFor = displayNameFor,
                recipientDisplayNameFor = recipientDisplayNameFor
            )
        }
    }

    private fun StringBuilder.appendRow(
        mov: Movimiento,
        estado: String,
        displayNameFor: (String) -> String,
        recipientDisplayNameFor: (Movimiento) -> String?
    ) {
        val cells = listOf(
            mov.fecha,
            mov.mesAnio,
            mov.tipoMovimiento.sheetValue,
            mov.categoria,
            mov.descripcion,
            displayNameFor(mov.pagadoPor),
            recipientDisplayNameFor(mov).orEmpty(),
            mov.moneda.code,
            mov.montoOriginal.toString(),
            mov.tipoCambio.toString(),
            mov.montoClp.toString(),
            mov.modoReparto.sheetValue,
            estado
        )
        appendLine(cells.joinToString(",") { escapeCell(it) })
    }

    internal fun escapeCell(raw: String): String {
        val cleaned = raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
        val firstNonWhitespace = cleaned.trimStart().firstOrNull()
        val needsFormulaEscape = cleaned.isNotEmpty() && (
            cleaned[0] in formulaPrefixes ||
                (firstNonWhitespace != null && firstNonWhitespace in formulaPrefixes)
            )
        val safe = if (needsFormulaEscape) {
            "'$cleaned"
        } else {
            cleaned
        }
        return if (safe.contains(',') || safe.contains('"')) {
            val escaped = safe.replace("\"", "\"\"")
            '"' + escaped + '"'
        } else {
            safe
        }
    }
}
