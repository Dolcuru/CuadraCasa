package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import com.google.api.client.http.javanet.NetHttpTransport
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
    fun `REQUIRED_SCOPES solo incluye scopes no sensibles`() {
        assertEquals(4, Constants.REQUIRED_SCOPES.size)
        assertTrue(Constants.SCOPE_DRIVE_FILE in Constants.REQUIRED_SCOPES)
        assertTrue(Constants.REQUIRED_SCOPES.none { it.contains("spreadsheets") })
    }

    @Test
    fun `findMissingScopes acepta scopes abreviados y detecta faltantes`() {
        val authManager = GoogleAuthManager(NetHttpTransport())
        val grantedAbbreviated = listOf(
            Constants.SCOPE_DRIVE_FILE,
            Constants.SCOPE_OPENID,
            "email",
            "profile"
        )
        assertTrue(authManager.findMissingScopes(grantedAbbreviated).isEmpty())

        val missingDrive = listOf(
            Constants.SCOPE_OPENID,
            Constants.SCOPE_USERINFO_EMAIL,
            Constants.SCOPE_USERINFO_PROFILE
        )
        assertEquals(
            listOf(Constants.SCOPE_DRIVE_FILE),
            authManager.findMissingScopes(missingDrive)
        )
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
}
