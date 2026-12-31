package cl.cuadracasa.app.ui.onboarding

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.NetworkChecker
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.analytics.ConnectSheetsSource
import cl.cuadracasa.app.data.analytics.SheetsLinkMethod
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.auth.SilentAuthResult
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.auth.UserInfoResult
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.CsvExportRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SharedPurchaseImageRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.local.StatementFileReader
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BillSplitDao
import cl.cuadracasa.app.data.local.db.CuadraCasaDatabase
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseDao
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.HouseholdFullException
import cl.cuadracasa.app.data.remote.MissingEmailException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import cl.cuadracasa.app.widget.CuadraCasaWidgetUpdater
import com.google.android.gms.auth.api.identity.AuthorizationResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthOnboardingUiState(
    val isLoading: Boolean = false,
    val isRestoringSession: Boolean = false,
    val allowOfflineMainEntry: Boolean = false,
    val isAuthorized: Boolean = false,
    val hasDriveAccess: Boolean = false,
    val spreadsheetId: String? = null,
    val initialStartTabRoute: String = AppNavTab.RESUMEN.route,
    val isPreferencesLoaded: Boolean = false,
    val userEmail: String = "",
    val userName: String = "",
    val needsManualName: Boolean = false,
    val showManualEmailDialog: Boolean = false,
    val manualEmailDialogMessage: String = DEFAULT_MANUAL_EMAIL_MESSAGE,
    val missingScopes: List<String> = emptyList(),
    val missingScopesMode: AuthScopeMode = AuthScopeMode.BASIC_SIGN_IN,
    val houseName: String = "",
    val additionalEmails: List<String> = emptyList(),
    val linkUrl: String = "",
    val analyticsEnabled: Boolean = false,
    val errorMessage: String? = null
) {
    val canAddMoreMembers: Boolean
        get() = additionalEmails.size < Constants.MAX_ADDITIONAL_MEMBERS

    companion object {
        const val USERINFO_403_MANUAL_EMAIL_MESSAGE =
            "No pudimos verificar tu cuenta con Google. Ingresa el correo con el que figuras en la planilla del hogar."
        const val DEFAULT_MANUAL_EMAIL_MESSAGE =
            "Ingresa el correo con el que figuras en la planilla del hogar para poder registrar gastos y vincularte."
    }
}

sealed interface OnboardingEvent {
    data class ShowSnackbar(val message: String) : OnboardingEvent
    data object NavigateToMain : OnboardingEvent
    data object NavigateToLogin : OnboardingEvent
}

data class DrivePickerResult(val requestId: Long, val spreadsheetId: String)

@HiltViewModel
class AuthOnboardingViewModel @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    private val googleAuthManager: GoogleAuthManager,
    private val tokenRepository: TokenRepository,
    private val preferencesRepository: PreferencesRepository,
    private val householdConfigRepository: HouseholdConfigRepository,
    private val sheetsRepository: SheetsRepository,
    private val database: CuadraCasaDatabase,
    private val pendingMovimientoDao: PendingMovimientoDao,
    private val bankSuggestionDao: BankSuggestionDao,
    private val recurringExpenseDao: RecurringExpenseDao,
    private val billSplitDao: BillSplitDao,
    private val sharedPurchaseTextRepository: SharedPurchaseTextRepository,
    private val sharedPurchaseImageRepository: SharedPurchaseImageRepository,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val syncScheduler: SyncScheduler,
    private val syncStatusRepository: SyncStatusRepository,
    private val networkChecker: NetworkChecker,
    private val topBarStateRepository: TopBarStateRepository,
    private val analyticsTracker: AnalyticsTracker,
    private val reauthCoordinator: ReauthCoordinator,
    private val widgetUpdater: CuadraCasaWidgetUpdater,
    private val csvExportRepository: CsvExportRepository,
    private val receiptImageAnalyzer: ReceiptImageAnalyzer,
    private val statementFileReader: StatementFileReader
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthOnboardingUiState())
    val uiState: StateFlow<AuthOnboardingUiState> = _uiState.asStateFlow()

    private val _events = Channel<OnboardingEvent>(capacity = Channel.BUFFERED)
    val events: Flow<OnboardingEvent> = _events.receiveAsFlow()

    private val _driveAuthCompletedEvents = Channel<Unit>(capacity = Channel.BUFFERED)
    val driveAuthCompletedEvents: Flow<Unit> = _driveAuthCompletedEvents.receiveAsFlow()

    private val authQueue = AuthResolutionQueue()
    private val _drivePickerResult = MutableStateFlow<DrivePickerResult?>(null)
    val drivePickerResult: StateFlow<DrivePickerResult?> = _drivePickerResult.asStateFlow()
    private var nextDrivePickerRequestId = 1L
    private var activeDrivePickerRequestId: Long? = null
    private var consecutiveUserInfo403Count = 0
    private var hasAttemptedSilentRestore = false
    private var silentRestoreJob: Job? = null

    var activeAuthScopeMode: AuthScopeMode = AuthScopeMode.BASIC_SIGN_IN
        private set

    val currentAccessToken: String?
        get() = tokenRepository.accessToken

    init {
        viewModelScope.launch {
            val baseFlow = combine(
                preferencesRepository.spreadsheetIdFlow,
                preferencesRepository.userEmailFlow,
                preferencesRepository.userNameFlow,
                tokenRepository.isAuthorized,
                tokenRepository.hasDriveAccess
            ) { spreadsheetId, email, name, isAuthorized, hasDriveAccess ->
                AuthPrefsSnapshot(
                    spreadsheetId = spreadsheetId,
                    email = email.orEmpty(),
                    name = name.orEmpty(),
                    isAuthorized = isAuthorized,
                    hasDriveAccess = hasDriveAccess
                )
            }
            combine(
                baseFlow,
                preferencesRepository.layoutConfigFlow,
                preferencesRepository.analyticsEnabledFlow
            ) { snap, layoutConfig, analyticsEnabled ->
                Triple(snap, layoutConfig.startTab.route, analyticsEnabled)
            }.collect { (snap, startTabRoute, analyticsEnabled) ->
                val shouldStartSilentRestore = !hasAttemptedSilentRestore &&
                    !snap.spreadsheetId.isNullOrBlank() &&
                    (!snap.isAuthorized || !snap.hasDriveAccess)
                if (shouldStartSilentRestore) {
                    hasAttemptedSilentRestore = true
                }
                val isCurrentlyRestoring = shouldStartSilentRestore ||
                    silentRestoreJob?.isActive == true
                _uiState.update { state ->
                    state.copy(
                        spreadsheetId = snap.spreadsheetId,
                        initialStartTabRoute = startTabRoute,
                        userEmail = snap.email,
                        userName = snap.name,
                        isAuthorized = snap.isAuthorized,
                        hasDriveAccess = snap.hasDriveAccess,
                        analyticsEnabled = analyticsEnabled,
                        isPreferencesLoaded = true,
                        isRestoringSession = isCurrentlyRestoring,
                        allowOfflineMainEntry = when {
                            snap.spreadsheetId.isNullOrBlank() -> false
                            snap.isAuthorized && snap.hasDriveAccess -> false
                            else -> state.allowOfflineMainEntry
                        }
                    )
                }
                if (shouldStartSilentRestore) {
                    silentRestoreJob = viewModelScope.launch {
                        restorePersistedSessionSilently(snap.email)
                    }
                }
            }
        }
    }

    private suspend fun restorePersistedSessionSilently(accountEmail: String) {
        val outcome = googleAuthManager.requestSilentAuthorization(
            context = appContext,
            mode = AuthScopeMode.DRIVE_FILE,
            accountEmail = accountEmail
        )
        when (val decision = resolveSilentRestoreOutcome(outcome, networkChecker.isOnline())) {
            is SilentRestoreDecision.Authorized -> {
                handleAuthorizationSuccess(decision.result, AuthScopeMode.DRIVE_FILE)
                _uiState.update {
                    it.copy(
                        isAuthorized = true,
                        hasDriveAccess = true,
                        isRestoringSession = false,
                        allowOfflineMainEntry = false
                    )
                }
            }

            SilentRestoreDecision.EnterOfflineMain -> {
                _uiState.update {
                    it.copy(
                        isRestoringSession = false,
                        allowOfflineMainEntry = true
                    )
                }
            }

            SilentRestoreDecision.RequireInteractiveSignIn -> {
                _uiState.update {
                    it.copy(
                        isRestoringSession = false,
                        allowOfflineMainEntry = false
                    )
                }
            }
        }
    }

    private data class AuthPrefsSnapshot(
        val spreadsheetId: String?,
        val email: String,
        val name: String,
        val isAuthorized: Boolean,
        val hasDriveAccess: Boolean
    )

    fun handleAuthorizationSuccess(
        result: AuthorizationResult,
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE
    ) {
        val missing = googleAuthManager.findMissingScopes(result.grantedScopes, mode)
        if (missing.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    missingScopes = missing,
                    missingScopesMode = mode,
                    isLoading = false
                )
            }
            return
        }

        val token = result.accessToken
        if (token.isNullOrBlank()) {
            _events.trySend(
                OnboardingEvent.ShowSnackbar("No se obtuvo un token de acceso válido.")
            )
            return
        }

        val hadDriveAccessBefore = tokenRepository.hasDriveAccess.value
        val isOnboardingNewUser = _uiState.value.spreadsheetId.isNullOrBlank()
        val grantedDrive = mode == AuthScopeMode.DRIVE_FILE ||
            googleAuthManager.hasDriveFileScope(result.grantedScopes)
        tokenRepository.setAccessToken(token, hasDriveAccess = grantedDrive)
        if (grantedDrive && !hadDriveAccessBefore && isOnboardingNewUser) {
            analyticsTracker.logGoogleOauthCompleted()
        }
        _uiState.update { it.copy(missingScopes = emptyList(), errorMessage = null) }

        viewModelScope.launch {
            if (grantedDrive) {
                val currentSyncStatus = syncStatusRepository.syncStatus.first()
                if (pendingMovimientoDao.countPending() > 0 ||
                    currentSyncStatus != SyncStatus.INACTIVO
                ) {
                    syncScheduler.enqueueSync()
                }
            }
            if (mode == AuthScopeMode.BASIC_SIGN_IN || _uiState.value.userEmail.isBlank()) {
                fetchUserProfile(token)
            }
        }
    }

    /**
     * Registra [callback] y devuelve `true` solo si no hay ya una resolución OAuth en curso
     * (evitando lanzar dos diálogos superpuestos cuando varias pantallas reciben 401 a la vez).
     */
    fun beginAuthResolutionIfIdle(mode: AuthScopeMode, callback: (Boolean) -> Unit): Boolean {
        val started = authQueue.beginIfIdle(callback = callback, mode = mode)
        if (started) {
            activeAuthScopeMode = mode
        }
        return started
    }

    /**
     * Resuelve los callbacks satisfechos por [grantedMode] y devuelve `true` si quedaron
     * solicitudes pendientes de [AuthScopeMode.DRIVE_FILE] que requieren un segundo paso OAuth.
     */
    fun consumeAndRunPendingAuthCallbacks(grantedMode: AuthScopeMode): Boolean {
        if (grantedMode == AuthScopeMode.DRIVE_FILE) {
            _driveAuthCompletedEvents.trySend(Unit)
        }
        return authQueue.consumeForGrantedMode(grantedMode)
    }

    fun clearPendingAuthCallbacks() {
        authQueue.clear()
    }

    fun applyDrivePickerToken(accessToken: String?, grantedScopes: List<String> = emptyList()) {
        val clean = accessToken?.takeIf { it.isNotBlank() } ?: return
        val hasDriveScope = googleAuthManager.hasDriveFileScope(grantedScopes)
        val hadDriveAccessBefore = tokenRepository.hasDriveAccess.value
        val isOnboardingNewUser = _uiState.value.spreadsheetId.isNullOrBlank()
        tokenRepository.setAccessToken(clean, hasDriveAccess = hasDriveScope)
        if (hasDriveScope && !hadDriveAccessBefore && isOnboardingNewUser) {
            analyticsTracker.logGoogleOauthCompleted()
        }
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun onOnboardingCarouselCompleted() {
        analyticsTracker.logOnboardingCarouselCompleted()
    }

    fun onDemoModeStarted() {
        analyticsTracker.logDemoModeStarted()
    }

    fun onConnectSheetsClicked(source: ConnectSheetsSource) {
        analyticsTracker.logConnectSheetsClicked(source)
    }

    fun onAnalyticsEnabledChanged(enabled: Boolean) {
        analyticsTracker.setCollectionEnabled(enabled)
        viewModelScope.launch {
            preferencesRepository.saveAnalyticsEnabled(enabled)
        }
    }

    fun beginDrivePickerIfIdle(): Long? {
        if (activeDrivePickerRequestId != null) return null
        val requestId = nextDrivePickerRequestId++
        activeDrivePickerRequestId = requestId
        return requestId
    }

    fun deliverDrivePickerResult(spreadsheetId: String) {
        val requestId = activeDrivePickerRequestId ?: return
        activeDrivePickerRequestId = null
        _drivePickerResult.value = DrivePickerResult(
            requestId = requestId,
            spreadsheetId = spreadsheetId
        )
    }

    fun consumeDrivePickerResultEvent(requestId: Long) {
        _drivePickerResult.update { current ->
            if (current?.requestId == requestId) null else current
        }
    }

    fun clearDrivePickerRequest() {
        activeDrivePickerRequestId = null
    }

    fun retryFetchUserInfo() {
        val token = tokenRepository.accessToken ?: return
        viewModelScope.launch {
            fetchUserProfile(token)
        }
    }

    private suspend fun fetchUserProfile(accessToken: String) {
        _uiState.update { it.copy(isLoading = true) }
        val result = googleAuthManager.fetchUserInfo(accessToken)
        val outcome = resolveUserInfoOutcome(consecutiveUserInfo403Count, result)
        consecutiveUserInfo403Count = outcome.nextConsecutive403Count
        if (result is UserInfoResult.Success) {
            preferencesRepository.saveUserProfile(
                email = result.email,
                name = result.name
            )
        }
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                needsManualName = outcome.needsManualName,
                showManualEmailDialog = outcome.openManualEmailDialog ||
                    state.showManualEmailDialog,
                manualEmailDialogMessage = outcome.manualEmailDialogMessage
                    ?: state.manualEmailDialogMessage
            )
        }
        outcome.snackbarMessage?.let { message ->
            _events.trySend(OnboardingEvent.ShowSnackbar(message))
        }
    }

    fun dismissMissingScopesDialog() {
        _uiState.update { it.copy(missingScopes = emptyList()) }
    }

    fun openManualEmailDialog(
        message: String = AuthOnboardingUiState.DEFAULT_MANUAL_EMAIL_MESSAGE
    ) {
        _uiState.update {
            it.copy(
                showManualEmailDialog = true,
                manualEmailDialogMessage = message
            )
        }
    }

    fun dismissManualEmailDialog() {
        _uiState.update { it.copy(showManualEmailDialog = false) }
    }

    fun saveManualEmailAndName(email: String, name: String) {
        if (!ValidationUtils.isValidEmail(email)) return
        viewModelScope.launch {
            val cleanName = name.trim().ifBlank { ValidationUtils.localPartOfEmail(email) }
            preferencesRepository.saveUserProfile(email = email.trim(), name = cleanName)
            _uiState.update {
                it.copy(
                    showManualEmailDialog = false,
                    needsManualName = false,
                    errorMessage = null
                )
            }
            _events.trySend(OnboardingEvent.ShowSnackbar("Correo guardado correctamente."))
        }
    }

    fun saveManualName(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            preferencesRepository.saveUserName(name.trim())
            _events.trySend(OnboardingEvent.ShowSnackbar("Nombre guardado."))
        }
    }

    fun addAdditionalMemberField() {
        _uiState.update { state ->
            if (!state.canAddMoreMembers) return@update state
            state.copy(
                additionalEmails = state.additionalEmails + "",
                errorMessage = null
            )
        }
    }

    fun removeAdditionalMemberField(index: Int) {
        _uiState.update { state ->
            if (index !in state.additionalEmails.indices) return@update state
            val updated = state.additionalEmails.toMutableList().apply { removeAt(index) }
            state.copy(additionalEmails = updated, errorMessage = null)
        }
    }

    fun updateAdditionalEmail(index: Int, value: String) {
        _uiState.update { state ->
            val updated = state.additionalEmails.toMutableList()
            if (index in updated.indices) {
                updated[index] = value
            }
            state.copy(additionalEmails = updated, errorMessage = null)
        }
    }

    fun updateHouseName(value: String) {
        _uiState.update { it.copy(houseName = value, errorMessage = null) }
    }

    fun updateLinkUrl(value: String) {
        _uiState.update { it.copy(linkUrl = value, errorMessage = null) }
    }

    fun createSpreadsheet() {
        val state = _uiState.value
        if (state.isLoading) return
        if (state.userEmail.isBlank()) {
            openManualEmailDialog(
                "Necesitamos tu correo para crear la planilla del hogar y registrarte como integrante."
            )
            return
        }
        val cleanHouseName = state.houseName.trim()
        if (cleanHouseName.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Ingresa un nombre para la casa antes de crear la planilla.")
            }
            return
        }

        val nonBlankAdditional = state.additionalEmails.map { it.trim() }.filter { it.isNotBlank() }
        val invalid = nonBlankAdditional.firstOrNull { !ValidationUtils.isValidEmail(it) }
        if (invalid != null) {
            _uiState.update { it.copy(errorMessage = "Correo inválido: $invalid") }
            return
        }

        if (!networkChecker.isOnline()) {
            _events.trySend(
                OnboardingEvent.ShowSnackbar(
                    "Necesitas conexión a internet para crear la planilla del hogar. Inténtalo cuando vuelvas a estar en línea."
                )
            )
            return
        }

        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                _events.trySend(
                    OnboardingEvent.ShowSnackbar("Sesión expirada. No se pudo crear la planilla.")
                )
            }
        ) {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val result = householdConfigRepository.createHouseholdSpreadsheet(
                    creatorEmail = state.userEmail,
                    creatorName = state.userName,
                    additionalEmails = nonBlankAdditional,
                    houseName = cleanHouseName
                )
                analyticsTracker.logSheetsLinkedSuccess(SheetsLinkMethod.CREATE)
                _uiState.update { it.copy(isLoading = false) }
                if (result.unsharedEmails.isNotEmpty()) {
                    _events.trySend(
                        OnboardingEvent.ShowSnackbar(
                            "Planilla creada. Comparte el enlace manualmente con " +
                                "${result.unsharedEmails.joinToString()}."
                        )
                    )
                }
                _events.trySend(OnboardingEvent.NavigateToMain)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "Error al crear la planilla en Google Drive."
                        )
                    )
                }
            }
        }
    }

    fun linkSpreadsheetById(spreadsheetId: String) {
        val state = _uiState.value
        if (state.isLoading) return
        val cleanId = spreadsheetId.trim()
        if (cleanId.isBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "No se pudo identificar la planilla seleccionada."
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isLoading = true,
                linkUrl = ValidationUtils.canonicalSpreadsheetUrl(cleanId),
                errorMessage = null
            )
        }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                _events.trySend(
                    OnboardingEvent.ShowSnackbar(
                        "Sesión expirada. No se pudo vincular la planilla."
                    )
                )
            }
        ) {
            val latestState = _uiState.value
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                householdConfigRepository.linkExistingSpreadsheet(
                    spreadsheetId = cleanId,
                    userEmail = latestState.userEmail,
                    userName = latestState.userName
                )
                analyticsTracker.logSheetsLinkedSuccess(SheetsLinkMethod.LINK)
                _uiState.update { it.copy(isLoading = false) }
                _events.trySend(OnboardingEvent.NavigateToMain)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (_: SheetAccessDeniedException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "No tienes acceso a esa planilla. Pide al creador que " +
                            "la comparta contigo como Editor y vuelve a elegirla desde " +
                            "Google Drive."
                    )
                }
            } catch (_: MissingEmailException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Necesitamos tu correo para agregarte al hogar. " +
                            "Ingrésalo para continuar."
                    )
                }
                openManualEmailDialog(
                    "Necesitamos tu correo para agregarte al hogar. Ingrésalo para continuar."
                )
            } catch (e: HouseholdFullException) {
                val defaultMsg = "La planilla ya tiene ${Constants.MAX_HOUSEHOLD_MEMBERS} " +
                    "integrantes. Pide al creador que libere un lugar antes de vincularte."
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: defaultMsg
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "Error al vincular la planilla."
                        )
                    )
                }
            }
        }
    }

    fun signOut() {
        resetLocalSession(
            clearAllPreferences = false,
            snackbarMessage = "Sesión cerrada."
        )
    }

    fun completeAppReset() {
        resetLocalSession(
            clearAllPreferences = true,
            snackbarMessage = "Todos los datos fueron borrados. La aplicación inició desde cero."
        )
    }

    private fun resetLocalSession(clearAllPreferences: Boolean, snackbarMessage: String) {
        silentRestoreJob?.cancel()
        silentRestoreJob = null
        hasAttemptedSilentRestore = true
        val previousToken = tokenRepository.accessToken
        tokenRepository.clearToken()
        syncScheduler.cancelSync()
        topBarStateRepository.clear()
        sheetsRepository.notifyDataSourceChanged()
        sharedPurchaseTextRepository.clear()
        sharedPurchaseImageRepository.clear()
        crossTabNavigationRepository.clear()
        authQueue.clear()
        clearDrivePickerRequest()
        _drivePickerResult.value = null
        activeAuthScopeMode = AuthScopeMode.BASIC_SIGN_IN
        consecutiveUserInfo403Count = 0
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                isRestoringSession = false,
                allowOfflineMainEntry = false,
                isAuthorized = false,
                hasDriveAccess = false,
                spreadsheetId = null,
                userEmail = "",
                userName = "",
                needsManualName = false,
                showManualEmailDialog = false,
                missingScopes = emptyList(),
                missingScopesMode = AuthScopeMode.BASIC_SIGN_IN,
                houseName = "",
                additionalEmails = emptyList(),
                linkUrl = "",
                errorMessage = null
            )
        }
        viewModelScope.launch {
            googleAuthManager.clearCachedToken(appContext, previousToken)
            database.withTransaction {
                pendingMovimientoDao.deleteAll()
                bankSuggestionDao.deleteAll()
                billSplitDao.deleteAll()
                if (clearAllPreferences) {
                    recurringExpenseDao.deleteAll()
                }
            }
            if (clearAllPreferences) {
                preferencesRepository.clearAll()
            } else {
                preferencesRepository.clearSession()
            }
            widgetUpdater.clearSnapshot()
            csvExportRepository.clearExportsCache()
            receiptImageAnalyzer.clearReceiptsCache()
            statementFileReader.clearStatementsCache()
            syncStatusRepository.setSyncStatus(SyncStatus.INACTIVO)
            _events.trySend(OnboardingEvent.NavigateToLogin)
            _events.trySend(OnboardingEvent.ShowSnackbar(snackbarMessage))
        }
    }

    companion object {
        internal fun resolveSilentRestoreOutcome(
            outcome: SilentAuthResult,
            isOnline: Boolean
        ): SilentRestoreDecision = when (outcome) {
            is SilentAuthResult.Authorized -> SilentRestoreDecision.Authorized(outcome.result)

            SilentAuthResult.ResolutionRequired -> SilentRestoreDecision.RequireInteractiveSignIn

            is SilentAuthResult.TransientError -> if (
                !isOnline || GoogleAuthManager.isTransientNetworkOrServiceError(outcome.error)
            ) {
                SilentRestoreDecision.EnterOfflineMain
            } else {
                SilentRestoreDecision.RequireInteractiveSignIn
            }
        }

        internal fun resolveUserInfoOutcome(
            consecutive403Count: Int,
            result: UserInfoResult
        ): UserInfoOutcome = when (result) {
            is UserInfoResult.Success -> UserInfoOutcome(
                nextConsecutive403Count = 0,
                needsManualName = false,
                openManualEmailDialog = false,
                manualEmailDialogMessage = null,
                snackbarMessage = null
            )

            is UserInfoResult.HttpError -> if (result.statusCode == 403) {
                val nextCount = consecutive403Count + 1
                if (nextCount >= 2) {
                    UserInfoOutcome(
                        nextConsecutive403Count = nextCount,
                        needsManualName = true,
                        openManualEmailDialog = true,
                        manualEmailDialogMessage =
                            AuthOnboardingUiState.USERINFO_403_MANUAL_EMAIL_MESSAGE,
                        snackbarMessage = null
                    )
                } else {
                    UserInfoOutcome(
                        nextConsecutive403Count = nextCount,
                        needsManualName = true,
                        openManualEmailDialog = false,
                        manualEmailDialogMessage = null,
                        snackbarMessage = "No pudimos obtener tu perfil de Google (403). " +
                            "Puedes ingresar tu nombre o reintentar."
                    )
                }
            } else {
                UserInfoOutcome(
                    nextConsecutive403Count = 0,
                    needsManualName = true,
                    openManualEmailDialog = false,
                    manualEmailDialogMessage = null,
                    snackbarMessage = "No pudimos consultar tu perfil (${result.statusCode}). " +
                        "Puedes continuar ingresando tu nombre."
                )
            }

            is UserInfoResult.NetworkError -> UserInfoOutcome(
                nextConsecutive403Count = 0,
                needsManualName = true,
                openManualEmailDialog = false,
                manualEmailDialogMessage = null,
                snackbarMessage = "Error de red al consultar tu perfil. " +
                    "Puedes continuar ingresando tu nombre."
            )
        }
    }
}

internal sealed interface SilentRestoreDecision {
    data class Authorized(val result: AuthorizationResult) : SilentRestoreDecision
    data object EnterOfflineMain : SilentRestoreDecision
    data object RequireInteractiveSignIn : SilentRestoreDecision
}

internal data class UserInfoOutcome(
    val nextConsecutive403Count: Int,
    val needsManualName: Boolean,
    val openManualEmailDialog: Boolean,
    val manualEmailDialogMessage: String?,
    val snackbarMessage: String?
)

internal class AuthResolutionQueue {
    private data class QueuedAuthCallback(val mode: AuthScopeMode, val callback: (Boolean) -> Unit)

    private val callbacks = mutableListOf<QueuedAuthCallback>()
    var isInFlight: Boolean = false
        private set

    fun enqueue(mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE, callback: (Boolean) -> Unit) {
        callbacks.add(QueuedAuthCallback(mode = mode, callback = callback))
    }

    fun beginIfIdle(
        mode: AuthScopeMode = AuthScopeMode.DRIVE_FILE,
        callback: (Boolean) -> Unit
    ): Boolean {
        callbacks.add(QueuedAuthCallback(mode = mode, callback = callback))
        if (isInFlight) return false
        isInFlight = true
        return true
    }

    fun consumeAndRun(authorized: Boolean = true) {
        isInFlight = false
        val snapshot = callbacks.toList()
        callbacks.clear()
        snapshot.forEach { it.callback(authorized) }
    }

    /**
     * Ejecuta con `true` solo los callbacks cuyos scopes fueron cubiertos por [grantedMode].
     * Si quedaron solicitudes pendientes de [AuthScopeMode.DRIVE_FILE] tras un `BASIC_SIGN_IN`,
     * las conserva en cola y devuelve `true` para que el host dispare su autorización.
     */
    fun consumeForGrantedMode(grantedMode: AuthScopeMode): Boolean {
        isInFlight = false
        val (satisfied, remaining) = callbacks.partition { entry ->
            grantedMode == AuthScopeMode.DRIVE_FILE || entry.mode == AuthScopeMode.BASIC_SIGN_IN
        }
        callbacks.clear()
        callbacks.addAll(remaining)
        satisfied.forEach { it.callback(true) }
        return remaining.isNotEmpty()
    }

    fun clear() {
        isInFlight = false
        val snapshot = callbacks.toList()
        callbacks.clear()
        snapshot.forEach { it.callback(false) }
    }
}
