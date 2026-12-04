package cl.cuadracasa.app.domain.model

data class Integrante(val email: String, val nombre: String) {
    val displayName: String
        get() = nombre.ifBlank { email.substringBefore("@") }
}
