package cl.cuadracasa.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.app.ShareCompat
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SharedPurchaseImageRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.ui.navigation.CuadraCasaAppRoot
import cl.cuadracasa.app.ui.onboarding.AuthOnboardingViewModel
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var googleAuthManager: GoogleAuthManager

    @Inject
    lateinit var syncStatusRepository: SyncStatusRepository

    @Inject
    lateinit var pendingMovimientoDao: PendingMovimientoDao

    @Inject
    lateinit var syncScheduler: SyncScheduler

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    @Inject
    lateinit var sharedPurchaseTextRepository: SharedPurchaseTextRepository

    @Inject
    lateinit var sharedPurchaseImageRepository: SharedPurchaseImageRepository

    @Inject
    lateinit var receiptImageAnalyzer: ReceiptImageAnalyzer

    @Inject
    lateinit var crossTabNavigationRepository: CrossTabNavigationRepository

    @Inject
    lateinit var analyticsTracker: AnalyticsTracker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val themeMode by preferencesRepository.themeModeFlow
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val dynamicColor by preferencesRepository.dynamicColorFlow
                .collectAsStateWithLifecycle(initialValue = true)
            LaunchedEffect(Unit) {
                preferencesRepository.analyticsEnabledFlow.collect { enabled ->
                    analyticsTracker.setCollectionEnabled(enabled)
                }
            }
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            CuadraCasaTheme(darkTheme = darkTheme, dynamicColor = dynamicColor) {
                val onboardingViewModel: AuthOnboardingViewModel = hiltViewModel()
                val syncStatus by syncStatusRepository.syncStatus
                    .collectAsStateWithLifecycle(initialValue = SyncStatus.INACTIVO)
                val pendingCount by pendingMovimientoDao.observePendingCount()
                    .collectAsStateWithLifecycle(initialValue = 0)
                val coroutineScope = rememberCoroutineScope()
                val snackbarFlow =
                    remember { MutableSharedFlow<String>(extraBufferCapacity = 4) }

                val authResolutionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartIntentSenderForResult()
                ) { activityResult ->
                    if (activityResult.resultCode != RESULT_OK) {
                        onboardingViewModel.clearPendingAuthCallbacks()
                        val diagnostic = googleAuthManager.diagnoseNonOkResolution(
                            context = this@MainActivity,
                            resultCode = activityResult.resultCode,
                            data = activityResult.data,
                            isDrivePicker = false
                        )
                        if (!diagnostic.isUserCancellation) {
                            Log.w(
                                TAG,
                                "OAuth resolution failed " +
                                    "(resultCode=${activityResult.resultCode}): " +
                                    diagnostic.message
                            )
                        }
                        snackbarFlow.tryEmit(diagnostic.message)
                        return@rememberLauncherForActivityResult
                    }

                    try {
                        val mode = onboardingViewModel.activeAuthScopeMode
                        val authResult = googleAuthManager.getAuthorizationResultFromIntent(
                            this@MainActivity,
                            activityResult.data
                        )
                        onboardingViewModel.handleAuthorizationSuccess(authResult, mode)
                        if (googleAuthManager.findMissingScopes(
                                authResult.grantedScopes,
                                mode
                            ).isEmpty() &&
                            !authResult.accessToken.isNullOrBlank()
                        ) {
                            onboardingViewModel.consumeAndRunPendingAuthCallbacks()
                        } else {
                            onboardingViewModel.clearPendingAuthCallbacks()
                        }
                    } catch (e: Exception) {
                        onboardingViewModel.clearPendingAuthCallbacks()
                        val message = GoogleAuthManager.formatAuthorizationError(
                            error = e,
                            isDrivePicker = false
                        )
                        Log.w(TAG, "OAuth result processing error: $message", e)
                        snackbarFlow.tryEmit(message)
                    }
                }

                val requestGoogleAuth: (
                    mode: AuthScopeMode,
                    onAuthorized: () -> Unit
                ) -> Unit = { mode, onAuthorized ->
                    if (onboardingViewModel.isAuthResolutionInFlight) {
                        onboardingViewModel.enqueuePendingAuthCallback(onAuthorized)
                    } else {
                        coroutineScope.launch {
                            try {
                                val result = googleAuthManager.requestAuthorization(
                                    context = this@MainActivity,
                                    mode = mode
                                )
                                val pendingIntent = result.pendingIntent
                                if (result.hasResolution() && pendingIntent != null) {
                                    if (onboardingViewModel.beginAuthResolutionIfIdle(
                                            mode = mode,
                                            callback = onAuthorized
                                        )
                                    ) {
                                        val intentSenderRequest = IntentSenderRequest.Builder(
                                            pendingIntent.intentSender
                                        ).build()
                                        try {
                                            authResolutionLauncher.launch(intentSenderRequest)
                                        } catch (launchError: Exception) {
                                            onboardingViewModel.clearPendingAuthCallbacks()
                                            throw launchError
                                        }
                                    }
                                } else {
                                    onboardingViewModel.handleAuthorizationSuccess(result, mode)
                                    if (googleAuthManager.findMissingScopes(
                                            result.grantedScopes,
                                            mode
                                        ).isEmpty() &&
                                        !result.accessToken.isNullOrBlank()
                                    ) {
                                        onAuthorized()
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                val message = GoogleAuthManager.formatAuthorizationError(
                                    error = e,
                                    isDrivePicker = false
                                )
                                Log.w(TAG, "OAuth request error: $message", e)
                                snackbarFlow.tryEmit(message)
                            }
                        }
                    }
                }

                val drivePickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartIntentSenderForResult()
                ) { activityResult ->
                    if (activityResult.resultCode != RESULT_OK) {
                        onboardingViewModel.clearDrivePickerCallback()
                        val diagnostic = googleAuthManager.diagnoseNonOkResolution(
                            context = this@MainActivity,
                            resultCode = activityResult.resultCode,
                            data = activityResult.data,
                            isDrivePicker = true
                        )
                        if (!diagnostic.isUserCancellation) {
                            Log.w(
                                TAG,
                                "Drive picker resolution failed " +
                                    "(resultCode=${activityResult.resultCode}): " +
                                    diagnostic.message
                            )
                        }
                        snackbarFlow.tryEmit(diagnostic.message)
                        return@rememberLauncherForActivityResult
                    }

                    try {
                        val authResult = googleAuthManager.getAuthorizationResultFromIntent(
                            this@MainActivity,
                            activityResult.data
                        )
                        onboardingViewModel.applyDrivePickerToken(authResult.accessToken)
                        val pickedId = googleAuthManager.extractPickedFileId(authResult)
                        if (pickedId != null) {
                            onboardingViewModel.consumeDrivePickerResult(pickedId)
                        } else {
                            onboardingViewModel.clearDrivePickerCallback()
                            snackbarFlow.tryEmit(
                                "No se seleccionó ninguna planilla de Google Sheets."
                            )
                        }
                    } catch (e: Exception) {
                        onboardingViewModel.clearDrivePickerCallback()
                        val message = GoogleAuthManager.formatAuthorizationError(
                            error = e,
                            isDrivePicker = true
                        )
                        Log.w(TAG, "Drive picker result error: $message", e)
                        snackbarFlow.tryEmit(message)
                    }
                }

                val requestDriveFilePicker: (
                    preselectedFileId: String?,
                    onPicked: (spreadsheetId: String) -> Unit
                ) -> Unit = picker@{ preselectedFileId, onPicked ->
                    if (!onboardingViewModel.beginDrivePickerIfIdle(onPicked)) {
                        return@picker
                    }
                    coroutineScope.launch {
                        try {
                            val result = googleAuthManager.requestDriveFilePicker(
                                context = this@MainActivity,
                                preselectedFileId = preselectedFileId
                            )
                            val pendingIntent = result.pendingIntent
                            if (result.hasResolution() && pendingIntent != null) {
                                val intentSenderRequest = IntentSenderRequest.Builder(
                                    pendingIntent.intentSender
                                ).build()
                                try {
                                    drivePickerLauncher.launch(intentSenderRequest)
                                } catch (launchError: Exception) {
                                    onboardingViewModel.clearDrivePickerCallback()
                                    throw launchError
                                }
                            } else {
                                onboardingViewModel.applyDrivePickerToken(
                                    result.accessToken
                                )
                                val pickedId = googleAuthManager.extractPickedFileId(result)
                                if (pickedId != null) {
                                    onboardingViewModel.consumeDrivePickerResult(pickedId)
                                } else {
                                    onboardingViewModel.clearDrivePickerCallback()
                                    snackbarFlow.tryEmit(
                                        "No se pudo abrir el selector de Google Drive."
                                    )
                                }
                            }
                        } catch (e: CancellationException) {
                            onboardingViewModel.clearDrivePickerCallback()
                            throw e
                        } catch (e: Exception) {
                            onboardingViewModel.clearDrivePickerCallback()
                            val message = GoogleAuthManager.formatAuthorizationError(
                                error = e,
                                isDrivePicker = true
                            )
                            Log.w(TAG, "Drive picker request error: $message", e)
                            snackbarFlow.tryEmit(message)
                        }
                    }
                }

                CuadraCasaAppRoot(
                    syncStatus = syncStatus,
                    pendingCount = pendingCount,
                    externalSnackbarMessages = snackbarFlow,
                    sharedPurchaseTextFlow = sharedPurchaseTextRepository.pendingText,
                    sharedPurchaseImageFlow = sharedPurchaseImageRepository.pendingImageUri,
                    onboardingViewModel = onboardingViewModel,
                    onRequestBasicSignIn = { onAuthorized ->
                        requestGoogleAuth(AuthScopeMode.BASIC_SIGN_IN, onAuthorized)
                    },
                    onRequestGoogleAuth = { onAuthorized ->
                        requestGoogleAuth(AuthScopeMode.DRIVE_FILE, onAuthorized)
                    },
                    onPickDriveSpreadsheet = requestDriveFilePicker,
                    onRetryManualSync = { syncScheduler.enqueueSync() },
                    onOpenSpreadsheet = { spreadsheetId ->
                        val canonicalUrl = ValidationUtils.canonicalSpreadsheetUrl(
                            spreadsheetId
                        )
                        val intent = Intent(Intent.ACTION_VIEW, canonicalUrl.toUri())
                        try {
                            startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            snackbarFlow.tryEmit(
                                "No se encontró una app para abrir Google Sheets."
                            )
                        }
                    },
                    onShareSpreadsheet = { spreadsheetId ->
                        // URL canónica construida siempre desde el spreadsheetId persistido en DataStore
                        val canonicalUrl = ValidationUtils.canonicalSpreadsheetUrl(
                            spreadsheetId
                        )
                        ShareCompat.IntentBuilder(this@MainActivity)
                            .setType("text/plain")
                            .setSubject("CuadraCasa - Gastos del hogar")
                            .setText(canonicalUrl)
                            .startChooser()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == ACTION_SHORTCUT) {
            val target = AppShortcutAction.fromExtra(intent.getStringExtra(EXTRA_SHORTCUT_TARGET))
            if (target != null) {
                crossTabNavigationRepository.requestShortcutAction(target)
            }
            return
        }
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mimeType = intent.type.orEmpty()
        when {
            mimeType == "text/plain" -> {
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
                val body = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                val combined = listOf(subject, body).filter { it.isNotBlank() }.joinToString(" ")
                if (combined.isNotBlank()) {
                    sharedPurchaseTextRepository.submitSharedText(combined)
                }
            }

            mimeType.startsWith("image/") || mimeType == "application/pdf" -> {
                val sharedUri = IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    Uri::class.java
                ) ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (
                    sharedUri != null &&
                    sharedUri.scheme == android.content.ContentResolver.SCHEME_CONTENT &&
                    sharedUri.authority != "$packageName.fileprovider"
                ) {
                    lifecycleScope.launch {
                        val tempCopy = receiptImageAnalyzer.copySharedImageToTempFile(sharedUri)
                        if (tempCopy != null) {
                            sharedPurchaseImageRepository.submitSharedImage(tempCopy)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "MainActivity"
        internal const val ACTION_SHORTCUT = "cl.cuadracasa.app.ACTION_SHORTCUT"
        internal const val EXTRA_SHORTCUT_TARGET = "shortcut_target"
    }
}
