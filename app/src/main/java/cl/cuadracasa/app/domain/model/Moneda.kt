package cl.cuadracasa.app.domain.model

enum class Moneda(val code: String) {
    CLP("CLP"),
    USD("USD");

    companion object {
        fun fromCode(code: String): Moneda =
            entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: CLP
    }
}
