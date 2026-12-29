package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.auth.SilentAuthResult
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.auth.UserInfoResult
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.remote.GoogleApiProvider
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsApiExecutor
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.budget.PresupuestoViewModel
import cl.cuadracasa.app.ui.onboarding.AuthOnboardingUiState
import cl.cuadracasa.app.ui.onboarding.AuthOnboardingViewModel
import cl.cuadracasa.app.ui.onboarding.AuthResolutionQueue
import cl.cuadracasa.app.ui.onboarding.SilentRestoreDecision
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import com.google.api.client.http.LowLevelHttpRequest
import com.google.api.client.http.LowLevelHttpResponse
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpRequest
import com.google.api.client.testing.http.MockLowLevelHttpResponse
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OAuthShortcutsAndBudgetTest {

    @Test
    fun authResolutionQueue_coalescesConcurrentRequestsAndNotifiesAllOnSuccess() {
        val queue = AuthResolutionQueue()
        val outcomes = mutableListOf<Boolean>()

        assertTrue(queue.beginIfIdle { outcomes += it })
        assertTrue(queue.isInFlight)
        assertFalse(queue.beginIfIdle { outcomes += it })
        queue.enqueue { outcomes += it }

        queue.consumeAndRun(authorized = true)

        assertFalse(queue.isInFlight)
        assertEquals(listOf(true, true, true), outcomes)
    }

    @Test
    fun authResolutionQueue_notifiesFalseAndResetsOnCancel() {
        val queue = AuthResolutionQueue()
        val outcomes = mutableListOf<Boolean>()

        assertTrue(queue.beginIfIdle { outcomes += it })
        queue.enqueue { outcomes += it }

        queue.clear()

        assertFalse(queue.isInFlight)
        assertEquals(listOf(false, false), outcomes)
        assertTrue(queue.beginIfIdle { })
    }

    @Test
    fun findMissingScopes_detectsPartialScopeDenialAndShortAliases() {
        val authManager = GoogleAuthManager(
            httpTransport = NetHttpTransport(),
            ioDispatcher = UnconfinedTestDispatcher()
        )

        // Denegación parcial en DRIVE_FILE (falta drive.file)
        assertEquals(
            listOf(Constants.SCOPE_DRIVE_FILE),
            authManager.findMissingScopes(
                grantedScopes = listOf("openid", "email", "profile"),
                mode = AuthScopeMode.DRIVE_FILE
            )
        )

        // Alias abreviados "email" y "profile" aceptados en BASIC_SIGN_IN
        assertTrue(
            authManager.findMissingScopes(
                grantedScopes = listOf("openid", "email", "profile"),
                mode = AuthScopeMode.BASIC_SIGN_IN
            ).isEmpty()
        )

        // Denegación parcial en BASIC_SIGN_IN (solo concedió openid)
        assertEquals(
            listOf(Constants.SCOPE_USERINFO_EMAIL, Constants.SCOPE_USERINFO_PROFILE),
            authManager.findMissingScopes(
                grantedScopes = listOf("openid"),
                mode = AuthScopeMode.BASIC_SIGN_IN
            )
        )

        // DRIVE_FILE concedido por completo
        assertTrue(
            authManager.findMissingScopes(
                grantedScopes = listOf(Constants.SCOPE_DRIVE_FILE),
                mode = AuthScopeMode.DRIVE_FILE
            ).isEmpty()
        )
    }

    @Test
    fun fetchUserInfo_parsesSuccessHttp403AndNetworkErrors() = runTest {
        val authManager = GoogleAuthManager(
            httpTransport = NetHttpTransport(),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        val okTransport = mockTransport(
            statusCode = 200,
            content = """{"email":"  ana@hogar.cl ","name":" Ana "}"""
        )
        assertEquals(
            UserInfoResult.Success(email = "ana@hogar.cl", name = "Ana"),
            authManager.fetchUserInfo("tok", okTransport)
        )

        val forbiddenTransport = mockTransport(statusCode = 403, content = """{"error":"denied"}""")
        val forbidden = authManager.fetchUserInfo("tok", forbiddenTransport)
        assertTrue(forbidden is UserInfoResult.HttpError)
        assertEquals(403, (forbidden as UserInfoResult.HttpError).statusCode)

        val networkTransport = object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): LowLevelHttpRequest =
                object : MockLowLevelHttpRequest() {
                    override fun execute(): LowLevelHttpResponse = throw IOException("Sin conexión")
                }
        }
        assertTrue(
            authManager.fetchUserInfo("tok", networkTransport) is UserInfoResult.NetworkError
        )
    }

    @Test
    fun resolveUserInfoOutcome_opensManualEmailDialogOnSecondConsecutive403AndResets() {
        val first403 = AuthOnboardingViewModel.resolveUserInfoOutcome(
            consecutive403Count = 0,
            result = UserInfoResult.HttpError(403, "Forbidden")
        )
        assertEquals(1, first403.nextConsecutive403Count)
        assertTrue(first403.needsManualName)
        assertFalse(first403.openManualEmailDialog)
        assertTrue(first403.snackbarMessage.orEmpty().contains("403"))

        val second403 = AuthOnboardingViewModel.resolveUserInfoOutcome(
            consecutive403Count = first403.nextConsecutive403Count,
            result = UserInfoResult.HttpError(403, "Forbidden")
        )
        assertEquals(2, second403.nextConsecutive403Count)
        assertTrue(second403.needsManualName)
        assertTrue(second403.openManualEmailDialog)
        assertEquals(
            AuthOnboardingUiState.USERINFO_403_MANUAL_EMAIL_MESSAGE,
            second403.manualEmailDialogMessage
        )
        assertNull(second403.snackbarMessage)

        // Error distinto de 403 o éxito reinicia el contador de 403 consecutivos
        val after500 = AuthOnboardingViewModel.resolveUserInfoOutcome(
            consecutive403Count = 1,
            result = UserInfoResult.HttpError(500, "Server error")
        )
        assertEquals(0, after500.nextConsecutive403Count)
        assertFalse(after500.openManualEmailDialog)

        val afterSuccess = AuthOnboardingViewModel.resolveUserInfoOutcome(
            consecutive403Count = 2,
            result = UserInfoResult.Success("ana@hogar.cl", "Ana")
        )
        assertEquals(0, afterSuccess.nextConsecutive403Count)
        assertFalse(afterSuccess.needsManualName)
        assertFalse(afterSuccess.openManualEmailDialog)
    }

    @Test
    fun resolveSelectedMonthAfterLoad_switchesToNewMonthOnRolloverAndPreservesOtherwise() {
        // Cambio de mes en caliente: ofrece copiar y cambia a 2027-01 aunque 2026-12 exista
        assertEquals(
            "2027-01",
            PresupuestoViewModel.resolveSelectedMonthAfterLoad(
                previousCurrentMonth = "2026-12",
                previousSelectedMonth = "2026-12",
                loadedCurrentMonth = "2027-01",
                availableMonths = setOf("2026-12", "2027-01"),
                offerCopyPrevious = true
            )
        )

        // Cambio de mes en caliente sin montos previos para copiar también cambia al mes actual
        assertEquals(
            "2027-02",
            PresupuestoViewModel.resolveSelectedMonthAfterLoad(
                previousCurrentMonth = "2027-01",
                previousSelectedMonth = "2027-01",
                loadedCurrentMonth = "2027-02",
                availableMonths = setOf("2026-12", "2027-01", "2027-02"),
                offerCopyPrevious = false
            )
        )

        // Sin cambio de mes: conserva el mes histórico que el usuario estaba consultando
        assertEquals(
            "2026-11",
            PresupuestoViewModel.resolveSelectedMonthAfterLoad(
                previousCurrentMonth = "2026-12",
                previousSelectedMonth = "2026-11",
                loadedCurrentMonth = "2026-12",
                availableMonths = setOf("2026-11", "2026-12"),
                offerCopyPrevious = false
            )
        )

        // Primera carga (previousCurrentMonth vacío): selecciona loadedCurrentMonth
        assertEquals(
            "2026-12",
            PresupuestoViewModel.resolveSelectedMonthAfterLoad(
                previousCurrentMonth = "",
                previousSelectedMonth = "",
                loadedCurrentMonth = "2026-12",
                availableMonths = setOf("2026-12"),
                offerCopyPrevious = false
            )
        )
    }

    @Test
    fun mapHttpException_403And404ReturnClearSpanishMessages() {
        val executor = SheetsApiExecutor(
            googleApiProvider = GoogleApiProvider(
                NetHttpTransport(),
                GsonFactory.getDefaultInstance()
            ),
            tokenRepository = TokenRepository()
        )
        val cause = IllegalStateException("raw")

        val ex403 = executor.mapHttpException(403, "The caller does not have permission", cause)
        assertTrue(ex403 is SheetAccessDeniedException)
        assertTrue(ex403.message.orEmpty().contains("Editor"))

        val ex404 = executor.mapHttpException(404, "Requested entity was not found.", cause)
        assertTrue(ex404 is SheetAccessDeniedException)
        assertTrue(ex404.message.orEmpty().contains("Google Drive"))
    }

    @Test
    fun isRemoteNewer_handlesBudgetUpdatedAtConflictCases() {
        assertTrue(
            DateTimeUtils.isRemoteNewer(
                remoteIso = "2026-12-24T12:00:05Z",
                localIso = "2026-12-24T12:00:00Z"
            )
        )
        assertFalse(
            DateTimeUtils.isRemoteNewer(
                remoteIso = "2026-12-24T12:00:00Z",
                localIso = "2026-12-24T12:00:00Z"
            )
        )
        assertFalse(
            DateTimeUtils.isRemoteNewer(
                remoteIso = "2026-12-24T11:59:59Z",
                localIso = "2026-12-24T12:00:00Z"
            )
        )
        assertFalse(DateTimeUtils.isRemoteNewer(remoteIso = "", localIso = "2026-12-24T12:00:00Z"))
        assertFalse(DateTimeUtils.isRemoteNewer(remoteIso = null, localIso = null))
        assertTrue(DateTimeUtils.isRemoteNewer(remoteIso = "2026-12-24T12:00:00Z", localIso = ""))
        assertTrue(DateTimeUtils.isRemoteNewer(remoteIso = "2026-12-25", localIso = "2026-12-24"))
    }

    @Test
    fun appShortcutAction_parsesKnownExtrasAndRejectsUnknown() {
        assertEquals(AppShortcutAction.REGISTRAR, AppShortcutAction.fromExtra("registrar"))
        assertEquals(AppShortcutAction.PEGAR_COMPRA, AppShortcutAction.fromExtra(" PEGAR_COMPRA "))
        assertEquals(AppShortcutAction.SALDOS, AppShortcutAction.fromExtra("saldos"))
        assertEquals(
            AppShortcutAction.ESCANEAR_BOLETA,
            AppShortcutAction.fromExtra("escanear_boleta")
        )
        assertNull(AppShortcutAction.fromExtra("malicious_action"))
        assertNull(AppShortcutAction.fromExtra(null))
    }

    @Test
    fun crossTabNavigation_consumesShortcutAutoPasteAndFilterOnce() {
        val repo = CrossTabNavigationRepository()

        repo.requestShortcutAction(AppShortcutAction.PEGAR_COMPRA)
        assertEquals(AppShortcutAction.PEGAR_COMPRA, repo.consumeShortcutAction())
        assertNull(repo.consumeShortcutAction())

        repo.requestAutoPasteFromClipboard()
        assertTrue(repo.consumeAutoPasteFromClipboard())
        assertFalse(repo.consumeAutoPasteFromClipboard())

        repo.requestOpenReceiptScanner()
        assertTrue(repo.consumeOpenReceiptScanner())
        assertFalse(repo.consumeOpenReceiptScanner())

        repo.requestDatosFilter(
            searchQuery = "Supermercado",
            month = "2026-12",
            filter = MovimientoFilter.GASTOS,
            payerEmail = "ana@hogar.cl"
        )
        val filter = repo.consumeDatosFilter()
        assertEquals("Supermercado", filter?.searchQuery)
        assertEquals("2026-12", filter?.month)
        assertNull(repo.consumeDatosFilter())
    }

    @Test
    fun silentAuthHelpers_validateAccountHintUsabilityAndTransientErrors() {
        val authManager = GoogleAuthManager(
            httpTransport = NetHttpTransport(),
            ioDispatcher = UnconfinedTestDispatcher()
        )

        assertEquals("ana@hogar.cl", GoogleAuthManager.normalizeAccountEmail("  ana@hogar.cl "))
        assertNull(GoogleAuthManager.normalizeAccountEmail(""))
        assertNull(GoogleAuthManager.normalizeAccountEmail("correo-invalido"))

        assertTrue(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                error = ApiException(Status(CommonStatusCodes.INVALID_ACCOUNT)),
                hadAccountHint = true
            )
        )
        assertTrue(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                error = ApiException(Status(CommonStatusCodes.SIGN_IN_REQUIRED)),
                hadAccountHint = true
            )
        )
        assertFalse(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                error = ApiException(Status(CommonStatusCodes.INVALID_ACCOUNT)),
                hadAccountHint = false
            )
        )
        assertFalse(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                error = ApiException(Status(CommonStatusCodes.NETWORK_ERROR)),
                hadAccountHint = true
            )
        )

        assertTrue(
            authManager.isSilentResultUsable(
                hasResolution = false,
                accessToken = "ya29.valid",
                grantedScopes = listOf(Constants.SCOPE_DRIVE_FILE),
                mode = AuthScopeMode.DRIVE_FILE
            )
        )
        assertFalse(
            authManager.isSilentResultUsable(
                hasResolution = true,
                accessToken = "ya29.valid",
                grantedScopes = listOf(Constants.SCOPE_DRIVE_FILE),
                mode = AuthScopeMode.DRIVE_FILE
            )
        )
        assertFalse(
            authManager.isSilentResultUsable(
                hasResolution = false,
                accessToken = "  ",
                grantedScopes = listOf(Constants.SCOPE_DRIVE_FILE),
                mode = AuthScopeMode.DRIVE_FILE
            )
        )
        assertFalse(
            authManager.isSilentResultUsable(
                hasResolution = false,
                accessToken = "ya29.valid",
                grantedScopes = listOf("openid", "email", "profile"),
                mode = AuthScopeMode.DRIVE_FILE
            )
        )

        assertTrue(GoogleAuthManager.isTransientNetworkOrServiceError(IOException("offline")))
        assertTrue(
            GoogleAuthManager.isTransientNetworkOrServiceError(
                ApiException(Status(CommonStatusCodes.NETWORK_ERROR))
            )
        )
        assertTrue(
            GoogleAuthManager.isTransientNetworkOrServiceError(
                ApiException(Status(CommonStatusCodes.TIMEOUT))
            )
        )
        assertFalse(
            GoogleAuthManager.isTransientNetworkOrServiceError(
                ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR))
            )
        )
    }

    @Test
    fun resolveSilentRestoreOutcome_routesOfflineAndInteractiveFallbackSafely() {
        assertEquals(
            SilentRestoreDecision.RequireInteractiveSignIn,
            AuthOnboardingViewModel.resolveSilentRestoreOutcome(
                outcome = SilentAuthResult.ResolutionRequired,
                isOnline = true
            )
        )
        assertEquals(
            SilentRestoreDecision.EnterOfflineMain,
            AuthOnboardingViewModel.resolveSilentRestoreOutcome(
                outcome = SilentAuthResult.TransientError(
                    ApiException(Status(CommonStatusCodes.NETWORK_ERROR))
                ),
                isOnline = true
            )
        )
        assertEquals(
            SilentRestoreDecision.EnterOfflineMain,
            AuthOnboardingViewModel.resolveSilentRestoreOutcome(
                outcome = SilentAuthResult.TransientError(IllegalStateException("sin red")),
                isOnline = false
            )
        )
        assertEquals(
            SilentRestoreDecision.RequireInteractiveSignIn,
            AuthOnboardingViewModel.resolveSilentRestoreOutcome(
                outcome = SilentAuthResult.TransientError(
                    ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR))
                ),
                isOnline = true
            )
        )
    }

    @Test
    fun formatAuthorizationError_redactsSensitiveUrlsEmailsAndTokens() {
        val leakedUrl = GoogleAuthManager.formatAuthorizationError(
            IllegalStateException("Failed https://accounts.google.com/o/oauth2/token"),
            isDrivePicker = false
        )
        assertFalse(leakedUrl.contains("https://"))

        val leakedEmail = GoogleAuthManager.formatAuthorizationError(
            ApiException(Status(CommonStatusCodes.INTERNAL_ERROR, "user@example.com failed")),
            isDrivePicker = false
        )
        assertFalse(leakedEmail.contains("user@example.com"))
        assertTrue(leakedEmail.contains("INTERNAL_ERROR"))

        val leakedBearer = GoogleAuthManager.formatAuthorizationError(
            IllegalStateException("Bearer ya29.secret_token"),
            isDrivePicker = true
        )
        assertFalse(leakedBearer.contains("ya29"))
    }

    @Test
    fun normalizeAccountEmail_andFallbackCheck_workForSavedAccountHints() {
        assertEquals("Ana@Hogar.cl", GoogleAuthManager.normalizeAccountEmail("  Ana@Hogar.cl "))
        assertEquals(null, GoogleAuthManager.normalizeAccountEmail("no-es-correo"))
        assertEquals(null, GoogleAuthManager.normalizeAccountEmail("   "))
        assertEquals(null, GoogleAuthManager.normalizeAccountEmail(null))

        assertTrue(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                ApiException(Status(CommonStatusCodes.INVALID_ACCOUNT)),
                hadAccountHint = true
            )
        )
        assertTrue(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                ApiException(Status(CommonStatusCodes.SIGN_IN_REQUIRED)),
                hadAccountHint = true
            )
        )
        assertFalse(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                ApiException(Status(CommonStatusCodes.INVALID_ACCOUNT)),
                hadAccountHint = false
            )
        )
        assertFalse(
            GoogleAuthManager.shouldRetryWithoutAccountHint(
                ApiException(Status(CommonStatusCodes.NETWORK_ERROR)),
                hadAccountHint = true
            )
        )
    }

    private fun mockTransport(statusCode: Int, content: String): MockHttpTransport =
        object : MockHttpTransport() {
            override fun buildRequest(method: String, url: String): LowLevelHttpRequest =
                object : MockLowLevelHttpRequest() {
                    override fun execute(): LowLevelHttpResponse = MockLowLevelHttpResponse()
                        .setStatusCode(statusCode)
                        .setContentType("application/json")
                        .setContent(content)
                }
        }
}
