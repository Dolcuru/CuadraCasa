package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants

class UnauthorizedException(
    message: String = "La sesión con Google expiró (401).",
    cause: Throwable? = null
) : Exception(message, cause)

class SheetAccessDeniedException(
    val statusCode: Int,
    message: String = "Sin acceso a la planilla ($statusCode).",
    cause: Throwable? = null
) : Exception(message, cause)

class RetryableApiException(
    val statusCode: Int,
    message: String = "Error temporal de Google Sheets ($statusCode).",
    cause: Throwable? = null
) : Exception(message, cause)

class ApiHttpException(
    val statusCode: Int,
    message: String = "Error HTTP $statusCode",
    cause: Throwable? = null
) : Exception(message, cause)

class HouseholdFullException(
    message: String = "La planilla ya tiene ${Constants.MAX_HOUSEHOLD_MEMBERS} integrantes. " +
        "Pide al creador que libere un lugar antes de vincularte."
) : Exception(message)

class MissingEmailException(message: String = "Necesitamos tu correo para continuar.") :
    Exception(message)
