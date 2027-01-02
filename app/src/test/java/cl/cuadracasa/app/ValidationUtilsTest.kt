package cl.cuadracasa.app

import android.app.Activity
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.remote.ApiHttpException
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.safeLogSummary
import cl.cuadracasa.app.domain.logic.MovimientosCsvExporter
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationUtilsTest {

    @Test
    fun `extrae spreadsheetId con guiones y guiones bajos`() {
        val url = "https://docs.google.com/spreadsheets/d/1AbC_dEf-1234567890_xyz/edit?usp=sharing"
        assertEquals("1AbC_dEf-1234567890_xyz", ValidationUtils.extractSpreadsheetId(url))
    }

    @Test
    fun `retorna null para enlaces invalidos`() {
        assertNull(ValidationUtils.extractSpreadsheetId("https://example.com/sheet/123"))
    }

    @Test
    fun `valida formato de correo`() {
        assertTrue(ValidationUtils.isValidEmail("familia.casa+1@gmail.com"))
        assertFalse(ValidationUtils.isValidEmail("correo-invalido"))
    }

    @Test
    fun `parseNumber interpreta miles chilenos, decimales y formatos mixtos`() {
        assertEquals(15000.0, ValidationUtils.parseNumber("15.000") ?: Double.NaN, 0.001)
        assertEquals(1500.0, ValidationUtils.parseNumber("1.500") ?: Double.NaN, 0.001)
        assertEquals(1250000.0, ValidationUtils.parseNumber("$1.250.000") ?: Double.NaN, 0.001)
        assertEquals(1250.5, ValidationUtils.parseNumber("1.250,50") ?: Double.NaN, 0.001)
        assertEquals(950.25, ValidationUtils.parseNumber("950,25") ?: Double.NaN, 0.001)
        assertEquals(950.25, ValidationUtils.parseNumber("950.25") ?: Double.NaN, 0.001)
        assertEquals(1250.5, ValidationUtils.parseNumber("1,250.50") ?: Double.NaN, 0.001)
        assertEquals(15000.0, ValidationUtils.parseNumber("15,000") ?: Double.NaN, 0.001)
        assertEquals(-4500.0, ValidationUtils.parseNumber("-$4.500") ?: Double.NaN, 0.001)
        assertEquals(0.5, ValidationUtils.parseNumber("0.500") ?: Double.NaN, 0.0001)
        assertEquals(0.5, ValidationUtils.parseNumber("0,500") ?: Double.NaN, 0.0001)
        assertEquals(-0.25, ValidationUtils.parseNumber("-0.250") ?: Double.NaN, 0.0001)
        assertEquals(0.001, ValidationUtils.parseNumber("0.001") ?: Double.NaN, 0.0001)
        assertNull(ValidationUtils.parseNumber(""))
        assertNull(ValidationUtils.parseNumber("abc"))
        assertNull(ValidationUtils.parseNumber("NaN"))
        assertNull(ValidationUtils.parseNumber("-NaN"))
        assertNull(ValidationUtils.parseNumber("Infinity"))
        assertNull(ValidationUtils.parseNumber("-Infinity"))
        assertNull(ValidationUtils.parseNumber("1e309"))
    }

    @Test
    fun `REQUIRED_SCOPES solo incluye scopes no sensibles y separa sign-in de drive`() {
        assertEquals(3, Constants.BASIC_SIGN_IN_SCOPES.size)
        assertTrue(Constants.SCOPE_DRIVE_FILE !in Constants.BASIC_SIGN_IN_SCOPES)
        assertEquals(listOf(Constants.SCOPE_DRIVE_FILE), Constants.DRIVE_FILE_SCOPES)
        assertEquals(4, Constants.REQUIRED_SCOPES.size)
        assertTrue(Constants.SCOPE_DRIVE_FILE in Constants.REQUIRED_SCOPES)
        assertTrue(Constants.REQUIRED_SCOPES.none { it.contains("spreadsheets") })
    }

    @Test
    fun `findMissingScopes valida autorizacion incremental por modo`() {
        val authManager = GoogleAuthManager(FakeHttpClientTransport())
        val basicOnlyAbbreviated = listOf(
            Constants.SCOPE_OPENID,
            "email",
            "profile"
        )
        assertTrue(
            authManager.findMissingScopes(basicOnlyAbbreviated, AuthScopeMode.BASIC_SIGN_IN)
                .isEmpty()
        )
        assertFalse(authManager.hasDriveFileScope(basicOnlyAbbreviated))
        assertEquals(
            listOf(Constants.SCOPE_DRIVE_FILE),
            authManager.findMissingScopes(basicOnlyAbbreviated, AuthScopeMode.DRIVE_FILE)
        )

        val withDrive = basicOnlyAbbreviated + Constants.SCOPE_DRIVE_FILE
        assertTrue(authManager.hasDriveFileScope(withDrive))
        assertTrue(
            authManager.findMissingScopes(withDrive, AuthScopeMode.DRIVE_FILE).isEmpty()
        )
    }

    @Test
    fun `TokenRepository separa sesion basica de acceso incremental a Drive`() {
        val repo = TokenRepository()
        assertFalse(repo.isAuthorized.value)
        assertFalse(repo.hasDriveAccess.value)

        repo.setAccessToken("basic-token", hasDriveAccess = false)
        assertTrue(repo.isAuthorized.value)
        assertFalse(repo.hasDriveAccess.value)

        repo.setAccessToken("drive-token", hasDriveAccess = true)
        assertTrue(repo.isAuthorized.value)
        assertTrue(repo.hasDriveAccess.value)

        repo.clearToken()
        assertFalse(repo.isAuthorized.value)
        assertFalse(repo.hasDriveAccess.value)
    }

    @Test
    fun `parseFirstPickedFileId extrae el primer id valido del Drive Picker`() {
        assertEquals(
            "1AbC_dEf-123",
            GoogleAuthManager.parseFirstPickedFileId("1AbC_dEf-123")
        )
        assertEquals(
            "1AbC_dEf-123",
            GoogleAuthManager.parseFirstPickedFileId(" , 1AbC_dEf-123 , 2XyZ ")
        )
        assertNull(GoogleAuthManager.parseFirstPickedFileId(null))
        assertNull(GoogleAuthManager.parseFirstPickedFileId("  ,  "))
    }

    @Test
    fun `describeNonOkResolution diferencia cancelacion de usuario vs error real OAuth`() {
        val plainCancel = GoogleAuthManager.describeNonOkResolution(
            resultCode = Activity.RESULT_CANCELED,
            extractedFailure = null
        )
        assertTrue(plainCancel.isUserCancellation)
        assertEquals("Autorización cancelada. Operación detenida.", plainCancel.message)

        val driveCancel = GoogleAuthManager.describeNonOkResolution(
            resultCode = Activity.RESULT_CANCELED,
            extractedFailure = ApiException(Status(CommonStatusCodes.CANCELED)),
            isDrivePicker = true
        )
        assertTrue(driveCancel.isUserCancellation)
        assertEquals("Selección de planilla cancelada.", driveCancel.message)

        val devError = GoogleAuthManager.describeNonOkResolution(
            resultCode = Activity.RESULT_CANCELED,
            extractedFailure = ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR))
        )
        assertFalse(devError.isUserCancellation)
        assertTrue(devError.message.contains("10"))
        assertTrue(devError.message.contains("SHA-1"))

        val consoleError = GoogleAuthManager.describeNonOkResolution(
            resultCode = Activity.RESULT_CANCELED,
            extractedFailure = ApiException(
                Status(
                    GoogleAuthManager.GMS_DEVELOPER_CONSOLE_ERROR,
                    "Developer console is not set up correctly."
                )
            )
        )
        assertFalse(consoleError.isUserCancellation)
        assertTrue(consoleError.message.contains("28444"))
        assertTrue(consoleError.message.contains("Developer console"))
        assertFalse(consoleError.message.contains("unknown status code"))

        val networkError = GoogleAuthManager.describeNonOkResolution(
            resultCode = Activity.RESULT_CANCELED,
            extractedFailure = ApiException(Status(CommonStatusCodes.NETWORK_ERROR))
        )
        assertFalse(networkError.isUserCancellation)
        assertTrue(networkError.message.contains("código 7"))

        val unexpectedResult = GoogleAuthManager.describeNonOkResolution(
            resultCode = 42,
            extractedFailure = null
        )
        assertFalse(unexpectedResult.isUserCancellation)
        assertTrue(unexpectedResult.message.contains("42"))
    }

    @Test
    fun `formatAuthorizationError maneja excepciones genericas y de Play Services`() {
        val gmsError = GoogleAuthManager.formatAuthorizationError(
            ApiException(Status(CommonStatusCodes.INTERNAL_ERROR, "Fallo interno"))
        )
        assertTrue(gmsError.contains("8"))
        assertTrue(gmsError.contains("INTERNAL_ERROR"))
        assertTrue(gmsError.contains("Fallo interno"))

        val genericDriveError = GoogleAuthManager.formatAuthorizationError(
            IllegalStateException("Sin conexión"),
            isDrivePicker = true
        )
        assertEquals("Error al usar Google Drive: Sin conexión", genericDriveError)
    }

    @Test
    fun `csv escapeCell protege formulas incluso con espacios o saltos de linea iniciales`() {
        assertEquals("' =SUM(A1:A2)", MovimientosCsvExporter.escapeCell(" =SUM(A1:A2)"))
        assertEquals(
            "\"' =HYPERLINK(\"\"x\"\")\"",
            MovimientosCsvExporter.escapeCell("\n=HYPERLINK(\"x\")")
        )
        assertEquals("'  +1+1", MovimientosCsvExporter.escapeCell("  +1+1"))
        assertEquals("Supermercado", MovimientosCsvExporter.escapeCell("Supermercado"))
    }

    @Test
    fun `safeLogSummary omite URLs, spreadsheetId y correos de mensajes de error`() {
        val retryable = RetryableApiException(
            statusCode = 503,
            message = "https://sheets.googleapis.com/v4/spreadsheets/secret_id_123"
        )
        assertEquals("RetryableApiException(status=503)", retryable.safeLogSummary())

        val http = ApiHttpException(statusCode = 400, message = "user@example.com")
        assertEquals("ApiHttpException(status=400)", http.safeLogSummary())

        val generic = IllegalStateException("token=abc123 user@example.com")
        assertEquals("IllegalStateException", generic.safeLogSummary())
    }

    @Test
    fun `isValidSpreadsheetId acepta IDs validos y rechaza caracteres invalidos`() {
        assertTrue(
            ValidationUtils.isValidSpreadsheetId("1BxiMVs0XRA5nFMdKvBdBZjgmUUqptlbs74OgvE2upms")
        )
        assertTrue(ValidationUtils.isValidSpreadsheetId("  sheet_id-123  "))
        assertFalse(ValidationUtils.isValidSpreadsheetId(""))
        assertFalse(ValidationUtils.isValidSpreadsheetId("   "))
        assertFalse(ValidationUtils.isValidSpreadsheetId("abc/def"))
        assertFalse(ValidationUtils.isValidSpreadsheetId("abc?foo=bar"))
        assertFalse(ValidationUtils.isValidSpreadsheetId("abc#frag"))
    }
}
