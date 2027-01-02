package cl.cuadracasa.app.ui.onboarding

import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.auth.SilentAuthResult
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.auth.UserInfoResult
import cl.cuadracasa.app.data.local.BenchmarkSeedConfig
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.LocalSessionCleanupRepository
import cl.cuadracasa.app.data.local.SharedPurchaseImageRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

data class TokenGrantResult(val grantedDrive: Boolean, val newlyGrantedDrive: Boolean)

class SessionTransientStateCleaner @Inject constructor(
    private val sheetsRepository: SheetsRepository,
    private val topBarStateRepository: TopBarStateRepository,
    private val sharedPurchaseTextRepository: SharedPurchaseTextRepository,
    private val sharedPurchaseImageRepository: SharedPurchaseImageRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository
) {
    fun clearAll() {
        topBarStateRepository.clear()
        sheetsRepository.notifyDataSourceChanged()
        sharedPurchaseTextRepository.clear()
        sharedPurchaseImageRepository.clear()
        crossTabNavigationRepository.clear()
    }
}

internal data class OnboardingSessionOps(
    val onClearTransientState: () -> Unit,
    val onCancelSync: () -> Unit,
    val onEnqueueSync: () -> Unit
)

class OnboardingSessionCoordinator internal constructor(
    private val googleAuthManager: GoogleAuthManager,
    private val tokenRepository: TokenRepository,
    private val localSessionCleanupRepository: LocalSessionCleanupRepository,
    private val syncStatusRepository: SyncStatusRepository,
    private val ops: OnboardingSessionOps
) {
    @Inject
    constructor(
        googleAuthManager: GoogleAuthManager,
        tokenRepository: TokenRepository,
        localSessionCleanupRepository: LocalSessionCleanupRepository,
        transientStateCleaner: SessionTransientStateCleaner,
        syncScheduler: SyncScheduler,
        syncStatusRepository: SyncStatusRepository
    ) : this(
        googleAuthManager = googleAuthManager,
        tokenRepository = tokenRepository,
        localSessionCleanupRepository = localSessionCleanupRepository,
        syncStatusRepository = syncStatusRepository,
        ops = OnboardingSessionOps(
            onClearTransientState = transientStateCleaner::clearAll,
            onCancelSync = syncScheduler::cancelSync,
            onEnqueueSync = syncScheduler::enqueueSync
        )
    )

    val currentAccessToken: String?
        get() = tokenRepository.accessToken

    val isAuthorizedFlow: StateFlow<Boolean>
        get() = tokenRepository.isAuthorized

    val hasDriveAccessFlow: StateFlow<Boolean>
        get() = tokenRepository.hasDriveAccess

    suspend fun requestSilentDriveAuthorization(accountEmail: String): SilentAuthResult =
        googleAuthManager.requestSilentAuthorization(
            mode = AuthScopeMode.DRIVE_FILE,
            accountEmail = accountEmail
        )

    fun findMissingScopes(grantedScopes: List<String>, mode: AuthScopeMode): List<String> =
        googleAuthManager.findMissingScopes(grantedScopes, mode)

    fun applyAccessToken(
        token: String,
        grantedScopes: List<String>,
        mode: AuthScopeMode? = null
    ): TokenGrantResult {
        val hadDriveAccessBefore = tokenRepository.hasDriveAccess.value
        val grantedDrive = mode == AuthScopeMode.DRIVE_FILE ||
            googleAuthManager.hasDriveFileScope(grantedScopes)
        tokenRepository.setAccessToken(token, hasDriveAccess = grantedDrive)
        return TokenGrantResult(
            grantedDrive = grantedDrive,
            newlyGrantedDrive = grantedDrive && !hadDriveAccessBefore
        )
    }

    suspend fun enqueueSyncIfPendingOrActive() {
        val currentSyncStatus = syncStatusRepository.syncStatus.first()
        if (localSessionCleanupRepository.hasPendingMovimientos() ||
            currentSyncStatus != SyncStatus.INACTIVO
        ) {
            ops.onEnqueueSync()
        }
    }

    suspend fun fetchUserInfo(accessToken: String): UserInfoResult =
        googleAuthManager.fetchUserInfo(accessToken)

    fun beginLocalSessionReset(): String? {
        val previousToken = tokenRepository.accessToken
        tokenRepository.clearToken()
        ops.onCancelSync()
        ops.onClearTransientState()
        return previousToken
    }

    suspend fun finishLocalSessionReset(previousToken: String?, clearAllPreferences: Boolean) {
        googleAuthManager.clearCachedToken(token = previousToken)
        localSessionCleanupRepository.clearLocalSession(clearAllPreferences)
        syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
    }

    suspend fun seedBenchmarkOfflineData(config: BenchmarkSeedConfig) {
        localSessionCleanupRepository.seedBenchmarkOfflineData(config)
    }
}
