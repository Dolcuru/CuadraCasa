package cl.cuadracasa.app.domain.model

enum class TipoMovimiento(val sheetValue: String) {
    GASTO("GASTO"),
    INGRESO("INGRESO"),
    TRANSFERENCIA("TRANSFERENCIA");

    companion object {
        fun fromSheetValue(value: String?): TipoMovimiento {
            val clean = value?.trim().orEmpty()
            if (clean.isBlank()) return GASTO
            return entries.firstOrNull { it.sheetValue.equals(clean, ignoreCase = true) }
                ?: GASTO
        }
    }
}
