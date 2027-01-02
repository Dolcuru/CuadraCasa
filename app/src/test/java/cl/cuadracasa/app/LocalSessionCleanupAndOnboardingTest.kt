package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.BenchmarkSeedConfig
import cl.cuadracasa.app.data.local.LocalSessionCleanupOps
import cl.cuadracasa.app.data.local.LocalSessionCleanupRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.ui.onboarding.OnboardingSessionCoordinator
import cl.cuadracasa.app.ui.onboarding.OnboardingSessionOps
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalSessionCleanupAndOnboardingTest {

    @Test
    fun `clearLocalSession signOut mantiene gastos recurrentes y ejecuta limpieza en orden`() =
        runTest {
            val steps = mutableListOf<String>()
            val repo = LocalSessionCleanupRepository(
                LocalSessionCleanupOps(
                    countPendingMovimientos = { 0 },
                    clearDatabase = { clearRecurring -> steps.add("db:$clearRecurring") },
                    clearPreferences = { clearAll -> steps.add("prefs:$clearAll") },
                    clearWidgetSnapshot = { steps.add("widget") },
                    clearTempCaches = { steps.add("caches") },
                    seedBenchmark = { _, _ -> }
                )
            )

            repo.clearLocalSession(clearAllPreferences = false)

            assertEquals(listOf("db:false", "prefs:false", "widget", "caches"), steps)
        }

    @Test
    fun `clearLocalSession reset completo limpia recurrentes y todas las preferencias`() = runTest {
        val steps = mutableListOf<String>()
        val repo = LocalSessionCleanupRepository(
            LocalSessionCleanupOps(
                countPendingMovimientos = { 2 },
                clearDatabase = { clearRecurring -> steps.add("db:$clearRecurring") },
                clearPreferences = { clearAll -> steps.add("prefs:$clearAll") },
                clearWidgetSnapshot = { steps.add("widget") },
                clearTempCaches = { steps.add("caches") },
                seedBenchmark = { _, _ -> }
            )
        )

        assertTrue(repo.hasPendingMovimientos())
        repo.clearLocalSession(clearAllPreferences = true)

        assertEquals(listOf("db:true", "prefs:true", "widget", "caches"), steps)
    }

    @Test
    fun `seedBenchmarkOfflineData construye 3 movimientos de ejemplo con reparto 50 50`() =
        runTest {
            var seededConfig: BenchmarkSeedConfig? = null
            var seededMovimientos: List<PendingMovimientoEntity> = emptyList()
            val repo = LocalSessionCleanupRepository(
                LocalSessionCleanupOps(
                    countPendingMovimientos = { 0 },
                    clearDatabase = {},
                    clearPreferences = {},
                    clearWidgetSnapshot = {},
                    clearTempCaches = {},
                    seedBenchmark = { config, list ->
                        seededConfig = config
                        seededMovimientos = list
                    }
                )
            )
            val config = BenchmarkSeedConfig(
                spreadsheetId = "sheet_bench",
                householdName = "Casa Benchmark",
                userEmail = "sofia@demo.cl",
                partnerEmail = "diego@demo.cl",
                userName = "Sofía"
            )

            repo.seedBenchmarkOfflineData(config)

            assertEquals(config, seededConfig)
            assertEquals(3, seededMovimientos.size)
            assertEquals(
                listOf("Supermercado", "Cuentas básicas", "Sueldo"),
                seededMovimientos.map { it.categoria }
            )
            assertTrue(seededMovimientos.first().detalleRepartoJson.contains("sofia@demo.cl"))
            assertTrue(seededMovimientos.first().detalleRepartoJson.contains("diego@demo.cl"))
        }

    @Test
    fun `OnboardingSessionCoordinator gestiona tokens y encola sync si hay pendientes`() = runTest {
        val tokenRepo = TokenRepository()
        val syncStatusRepo = SyncStatusRepository(VmTestDataStore())
        var enqueuedCount = 0
        val cleanupRepo = LocalSessionCleanupRepository(
            LocalSessionCleanupOps(
                countPendingMovimientos = { 1 },
                clearDatabase = {},
                clearPreferences = {},
                clearWidgetSnapshot = {},
                clearTempCaches = {},
                seedBenchmark = { _, _ -> }
            )
        )
        val coordinator = OnboardingSessionCoordinator(
            googleAuthManager = GoogleAuthManager(
                httpTransport = FakeHttpClientTransport(),
                ioDispatcher = UnconfinedTestDispatcher(testScheduler)
            ),
            tokenRepository = tokenRepo,
            localSessionCleanupRepository = cleanupRepo,
            syncStatusRepository = syncStatusRepo,
            ops = OnboardingSessionOps(
                onClearTransientState = {},
                onCancelSync = {},
                onEnqueueSync = { enqueuedCount++ }
            )
        )

        val basicGrant = coordinator.applyAccessToken(
            token = "basic-tok",
            grantedScopes = listOf("openid", "email", "profile"),
            mode = AuthScopeMode.BASIC_SIGN_IN
        )
        assertFalse(basicGrant.grantedDrive)
        assertFalse(basicGrant.newlyGrantedDrive)
        assertEquals("basic-tok", coordinator.currentAccessToken)

        val driveGrant = coordinator.applyAccessToken(
            token = "drive-tok",
            grantedScopes = listOf(Constants.SCOPE_DRIVE_FILE),
            mode = AuthScopeMode.DRIVE_FILE
        )
        assertTrue(driveGrant.grantedDrive)
        assertTrue(driveGrant.newlyGrantedDrive)

        val repeatedDriveGrant = coordinator.applyAccessToken(
            token = "drive-tok-2",
            grantedScopes = listOf(Constants.SCOPE_DRIVE_FILE)
        )
        assertTrue(repeatedDriveGrant.grantedDrive)
        assertFalse(repeatedDriveGrant.newlyGrantedDrive)

        coordinator.enqueueSyncIfPendingOrActive()
        assertEquals(1, enqueuedCount)
    }

    @Test
    fun `OnboardingSessionCoordinator begin y finish reset limpian token buffers y estado sync`() =
        runTest {
            val tokenRepo = TokenRepository().apply {
                setAccessToken("tok-123", hasDriveAccess = true)
            }
            val syncStatusRepo = SyncStatusRepository(VmTestDataStore()).apply {
                setSyncStatus(SyncStatus.SINCRONIZANDO)
            }
            var clearedTransient = false
            var cancelledSync = false
            var clearedPersistedAll: Boolean? = null
            val cleanupRepo = LocalSessionCleanupRepository(
                LocalSessionCleanupOps(
                    countPendingMovimientos = { 0 },
                    clearDatabase = { clearedPersistedAll = it },
                    clearPreferences = {},
                    clearWidgetSnapshot = {},
                    clearTempCaches = {},
                    seedBenchmark = { _, _ -> }
                )
            )
            val coordinator = OnboardingSessionCoordinator(
                googleAuthManager = GoogleAuthManager(
                    httpTransport = FakeHttpClientTransport(),
                    ioDispatcher = UnconfinedTestDispatcher(testScheduler)
                ),
                tokenRepository = tokenRepo,
                localSessionCleanupRepository = cleanupRepo,
                syncStatusRepository = syncStatusRepo,
                ops = OnboardingSessionOps(
                    onClearTransientState = { clearedTransient = true },
                    onCancelSync = { cancelledSync = true },
                    onEnqueueSync = {}
                )
            )

            val previousToken = coordinator.beginLocalSessionReset()
            assertEquals("tok-123", previousToken)
            assertNull(coordinator.currentAccessToken)
            assertFalse(coordinator.isAuthorizedFlow.value)
            assertTrue(clearedTransient)
            assertTrue(cancelledSync)

            coordinator.finishLocalSessionReset(previousToken = null, clearAllPreferences = true)
            assertEquals(true, clearedPersistedAll)
            assertEquals(SyncStatus.INACTIVO, syncStatusRepo.syncStatus.first())
        }

    @Test
    fun `GoogleAuthManager clearCachedToken ignora tokens nulos o vacios sin requerir Context`() =
        runTest {
            val authManager = GoogleAuthManager(
                httpTransport = FakeHttpClientTransport(),
                ioDispatcher = UnconfinedTestDispatcher(testScheduler)
            )
            authManager.clearCachedToken(token = null)
            authManager.clearCachedToken(token = "   ")
        }
}
