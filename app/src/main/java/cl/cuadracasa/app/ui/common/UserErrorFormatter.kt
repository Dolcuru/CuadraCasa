package cl.cuadracasa.app.ui.common

import cl.cuadracasa.app.data.remote.ApiHttpException
import cl.cuadracasa.app.data.remote.HouseholdFullException
import cl.cuadracasa.app.data.remote.MissingEmailException
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.io.IOException

/**
 * Convierte excepciones técnicas de red, API o almacenamiento en mensajes humanos y accionables
 * sin exponer stacktraces, URLs ni códigos HTTP crudos al usuario (DESIGN.md §7.3).
 */
internal fun formatUserFacingError(error: Throwable, fallback: String): String = when (error) {
    is SheetAccessDeniedException ->
        "No tienes permisos de edición o no se encontró la planilla en Google Drive."

    is HouseholdFullException, is MissingEmailException ->
        error.message?.takeIf { it.isNotBlank() } ?: fallback

    is RetryableApiException, is IOException ->
        "No se pudo conectar con Google Sheets. Revisa tu internet e intenta nuevamente."

    is ApiHttpException -> fallback

    is IllegalArgumentException, is IllegalStateException ->
        error.message
            ?.takeIf { it.isNotBlank() && !it.contains("://") && it.length <= 180 }
            ?: fallback

    else -> fallback
}

/**
 * Precalcula los nombres visibles de destinatarios para movimientos de tipo transferencia
 * una sola vez por estado, evitando re-parsear JSON durante el scroll en Compose.
 */
internal fun buildTransferRecipientNamesMap(
    movimientos: List<Movimiento>,
    displayNameFor: (String) -> String
): Map<String, String> {
    val result = HashMap<String, String>()
    movimientos
        .asSequence()
        .filter { it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA }
        .forEach { mov ->
            val key = mov.idUuid.ifBlank { mov.detalleRepartoJson }
            if (key !in result) {
                val emails = RepartoCalculator.fromJson(mov.detalleRepartoJson).keys
                if (emails.isNotEmpty()) {
                    result[key] = emails.joinToString(", ") { displayNameFor(it) }
                }
            }
        }
    return result
}
