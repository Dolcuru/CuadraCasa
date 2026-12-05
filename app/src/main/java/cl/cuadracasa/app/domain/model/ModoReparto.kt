package cl.cuadracasa.app.domain.model

enum class ModoReparto(val sheetValue: String) {
    IGUALES("Partes iguales"),
    PORCENTAJE("Porcentaje"),
    CIEN_COMUN("100% Común"),
    PERSONAL("Individual"),
    INGRESO("Ingreso"),
    TRANSFERENCIA("Transferencia");

    companion object {
        val selectableModes: List<ModoReparto> = listOf(IGUALES, PORCENTAJE, PERSONAL)

        fun fromSheetValue(value: String): ModoReparto {
            val clean = value.trim()
            return when {
                // Compatibilidad con filas históricas guardadas antes de renombrar etiquetas
                clean.equals("Iguales", ignoreCase = true) -> IGUALES

                clean.equals("Personal", ignoreCase = true) -> PERSONAL

                else -> entries.firstOrNull { it.sheetValue.equals(clean, ignoreCase = true) }
                    ?: IGUALES
            }
        }
    }
}
