package cl.cuadracasa.app.data.local

enum class SyncStatus {
    INACTIVO,
    SINCRONIZANDO,
    REQUIERE_REAUTORIZACION,
    ERROR_REINTENTAR_MANUAL;

    companion object {
        fun fromStoredValue(value: String?): SyncStatus =
            entries.firstOrNull { it.name == value } ?: INACTIVO
    }
}
