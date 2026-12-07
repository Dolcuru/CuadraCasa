package cl.cuadracasa.app.domain.model

import cl.cuadracasa.app.core.Constants

/**
 * Representa un origen de datos (una casa / hogar) asociado a una planilla de Google Sheets.
 */
data class HogarOrigen(val spreadsheetId: String, val nombre: String) {
    companion object {
        const val DEFAULT_NAME = "Casa principal"
        const val MAX_SAVED_HOUSEHOLDS = 20

        /**
         * Garantiza que la planilla activa aparezca en la lista de casas guardadas
         * (migración transparente para usuarios con una sola planilla vinculada).
         */
        fun ensureActiveIncluded(
            current: List<HogarOrigen>,
            activeSpreadsheetId: String?
        ): List<HogarOrigen> {
            val cleaned = current
                .mapNotNull { item ->
                    val id = item.spreadsheetId.trim()
                    if (id.isBlank()) return@mapNotNull null
                    val name = item.nombre.trim().ifBlank { DEFAULT_NAME }
                    HogarOrigen(spreadsheetId = id, nombre = name)
                }
                .distinctBy { it.spreadsheetId }
                .take(MAX_SAVED_HOUSEHOLDS)

            val cleanActive = activeSpreadsheetId?.trim().orEmpty()
            if (cleanActive.isBlank() || cleaned.any { it.spreadsheetId == cleanActive }) {
                return cleaned
            }
            return (
                listOf(HogarOrigen(spreadsheetId = cleanActive, nombre = DEFAULT_NAME)) +
                    cleaned
                )
                .take(MAX_SAVED_HOUSEHOLDS)
        }

        /**
         * Agrega o actualiza una casa por [spreadsheetId]. Si ya existe y [nombre] es nulo o
         * vacío, conserva el nombre que el usuario le asignó previamente.
         */
        fun upsert(
            current: List<HogarOrigen>,
            spreadsheetId: String,
            nombre: String?
        ): List<HogarOrigen> {
            val cleanId = spreadsheetId.trim()
            if (cleanId.isBlank()) return current
            val explicitName = nombre?.trim().orEmpty()
            val existingIndex = current.indexOfFirst { it.spreadsheetId == cleanId }
            if (existingIndex >= 0) {
                if (explicitName.isBlank()) return current
                return current.mapIndexed { index, item ->
                    if (index == existingIndex) item.copy(nombre = explicitName) else item
                }
            }
            val newItem = HogarOrigen(
                spreadsheetId = cleanId,
                nombre = explicitName.ifBlank { DEFAULT_NAME }
            )
            return (current + newItem).takeLast(MAX_SAVED_HOUSEHOLDS)
        }

        fun rename(
            current: List<HogarOrigen>,
            spreadsheetId: String,
            newName: String
        ): List<HogarOrigen> {
            val cleanId = spreadsheetId.trim()
            val cleanName = newName.trim()
            if (cleanId.isBlank() || cleanName.isBlank()) return current
            return current.map { item ->
                if (item.spreadsheetId == cleanId) item.copy(nombre = cleanName) else item
            }
        }

        /**
         * Quita una casa de la lista local siempre que no sea la casa activa actualmente.
         */
        fun remove(
            current: List<HogarOrigen>,
            spreadsheetId: String,
            activeSpreadsheetId: String?
        ): List<HogarOrigen> {
            val cleanId = spreadsheetId.trim()
            val cleanActive = activeSpreadsheetId?.trim().orEmpty()
            if (cleanId.isBlank() || cleanId == cleanActive) return current
            return current.filterNot { it.spreadsheetId == cleanId }
        }

        /**
         * Genera el título de Google Sheets para una casa nueva.
         */
        fun buildSpreadsheetTitle(houseName: String?): String {
            val clean = houseName?.trim().orEmpty()
            return when {
                clean.isBlank() -> Constants.SPREADSHEET_TITLE
                clean.startsWith(Constants.APP_NAME, ignoreCase = true) -> clean
                else -> "${Constants.APP_NAME} - $clean"
            }
        }

        /**
         * Acorta un ID largo de Google Sheets para mostrarlo en la interfaz sin saturar la fila.
         */
        fun shortSpreadsheetId(spreadsheetId: String): String {
            val clean = spreadsheetId.trim()
            if (clean.length <= 14) return clean
            return "${clean.take(6)}…${clean.takeLast(4)}"
        }
    }
}
