package cl.cuadracasa.app

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.app.ShareCompat
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.GoogleAuthManager
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.remote.safeLogSummary
import cl.cuadracasa.app.ui.navigation.CuadraCasaAppRoot
import cl.cuadracasa.app.ui.navigation.MainKeyboardShortcut
import cl.cuadracasa.app.ui.navigation.resolveAndroidKeyboardShortcut
import cl.cuadracasa.app.ui.onboarding.AuthOnboardingViewModel
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var googleAuthManager: GoogleAuthManager

    private val mainViewModel: MainViewModel by viewModels()
    private val hardwareShortcutFlow = MutableSharedFlow<MainKeyboardShortcut>(
        extraBufferCapacity = 1
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val mainState by mainViewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (mainState.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            SideEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
            }

            CuadraCasaTheme(darkTheme = darkTheme, themeOption = mainState.appTheme) {
                val onboardingViewModel: AuthOnboardingViewModel = hiltViewModel()
                val benchmarkSeedSession = remember { isBenchmarkSeedIntent(intent) }
                if (benchmarkSeedSession) {
                    SideEffect(onboardingViewModel) {
                        onboardingViewModel.enableBenchmarkOfflineSession()
                    }
                }
                val coroutineScope = rememberCoroutineScope()
                val snackbarChannel = remember {
                    Channel<String>(capacity = Channel.BUFFERED)
                }
                val snackbarFlow = remember(snackbarChannel) {
                    snackbarChannel.receiveAsFlow()
                }

                var triggerFollowUpDriveAuth by rememberSaveable { mutableStateOf(false) }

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
                                "OAuth resolution failed (resultCode=${activityResult.resultCode})"
                            )
                        }
                        snackbarChannel.trySend(diagnostic.message)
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
                            val needsFollowUpDriveAuth =
                                onboardingViewModel.consumeAndRunPendingAuthCallbacks(mode)
                            if (needsFollowUpDriveAuth) {
                                triggerFollowUpDriveAuth = true
                            }
                        } else {
                            onboardingViewModel.clearPendingAuthCallbacks()
                        }
                    } catch (e: Exception) {
                        onboardingViewModel.clearPendingAuthCallbacks()
                        val message = GoogleAuthManager.formatAuthorizationError(
                            error = e,
                            isDrivePicker = false
                        )
                        Log.w(TAG, "OAuth result processing error (${e.safeLogSummary()})")
                        snackbarChannel.trySend(message)
                    }
                }

                val requestGoogleAuth: (
                    mode: AuthScopeMode,
                    useSavedAccountHint: Boolean,
                    clearStaleToken: Boolean,
                    onResult: (Boolean) -> Unit
                ) -> Unit = auth@{ mode, useSavedAccountHint, clearStaleToken, onResult ->
                    if (!onboardingViewModel.beginAuthResolutionIfIdle(
                            mode = mode,
                            callback = onResult
                        )
                    ) {
                        return@auth
                    }
                    coroutineScope.launch {
                        try {
                            if (clearStaleToken) {
                                googleAuthManager.clearCachedToken(
                                    context = this@MainActivity,
                                    token = onboardingViewModel.currentAccessToken
                                )
                            }
                            val accountEmail = if (useSavedAccountHint) {
                                onboardingViewModel.uiState.value.userEmail.takeIf {
                                    it.isNotBlank()
                                }
                            } else {
                                null
                            }
                            val result = googleAuthManager.requestAuthorization(
                                context = this@MainActivity,
                                mode = mode,
                                accountEmail = accountEmail
                            )
                            val pendingIntent = result.pendingIntent
                            if (result.hasResolution() && pendingIntent != null) {
                                val intentSenderRequest = IntentSenderRequest.Builder(
                                    pendingIntent.intentSender
                                ).build()
                                authResolutionLauncher.launch(intentSenderRequest)
                            } else {
                                onboardingViewModel.handleAuthorizationSuccess(result, mode)
                                val granted = googleAuthManager.findMissingScopes(
                                    result.grantedScopes,
                                    mode
                                ).isEmpty() && !result.accessToken.isNullOrBlank()
                                if (granted) {
                                    val needsFollowUpDriveAuth =
                                        onboardingViewModel
                                            .consumeAndRunPendingAuthCallbacks(mode)
                                    if (needsFollowUpDriveAuth) {
                                        triggerFollowUpDriveAuth = true
                                    }
                                } else {
                                    onboardingViewModel.clearPendingAuthCallbacks()
                                }
                            }
                        } catch (e: CancellationException) {
                            onboardingViewModel.clearPendingAuthCallbacks()
                            throw e
                        } catch (e: Exception) {
                            onboardingViewModel.clearPendingAuthCallbacks()
                            val message = GoogleAuthManager.formatAuthorizationError(
                                error = e,
                                isDrivePicker = false
                            )
                            Log.w(TAG, "OAuth request error (${e.safeLogSummary()})")
                            snackbarChannel.trySend(message)
                        }
                    }
                }
                val currentRequestGoogleAuth by rememberUpdatedState(requestGoogleAuth)

                LaunchedEffect(triggerFollowUpDriveAuth) {
                    if (triggerFollowUpDriveAuth) {
                        triggerFollowUpDriveAuth = false
                        currentRequestGoogleAuth(AuthScopeMode.DRIVE_FILE, true, false) {}
                    }
                }

                LaunchedEffect(benchmarkSeedSession) {
                    mainViewModel.reauthRequests.collect { request ->
                        if (benchmarkSeedSession) {
                            request.complete(false)
                        } else {
                            currentRequestGoogleAuth(
                                AuthScopeMode.DRIVE_FILE,
                                true,
                                true
                            ) { authorized ->
                                request.complete(authorized)
                            }
                        }
                    }
                }

                val drivePickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartIntentSenderForResult()
                ) { activityResult ->
                    if (activityResult.resultCode != RESULT_OK) {
                        onboardingViewModel.clearDrivePickerRequest()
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
                                    "(resultCode=${activityResult.resultCode})"
                            )
                        }
                        snackbarChannel.trySend(diagnostic.message)
                        return@rememberLauncherForActivityResult
                    }

                    try {
                        val authResult = googleAuthManager.getAuthorizationResultFromIntent(
                            this@MainActivity,
                            activityResult.data
                        )
                        onboardingViewModel.applyDrivePickerToken(
                            accessToken = authResult.accessToken,
                            grantedScopes = authResult.grantedScopes
                        )
                        val pickedId = googleAuthManager.extractPickedFileId(authResult)
                        if (pickedId != null) {
                            onboardingViewModel.deliverDrivePickerResult(pickedId)
                        } else {
                            onboardingViewModel.clearDrivePickerRequest()
                            snackbarChannel.trySend(
                                "No se seleccionó ninguna planilla de Google Sheets."
                            )
                        }
                    } catch (e: Exception) {
                        onboardingViewModel.clearDrivePickerRequest()
                        val message = GoogleAuthManager.formatAuthorizationError(
                            error = e,
                            isDrivePicker = true
                        )
                        Log.w(TAG, "Drive picker result error (${e.safeLogSummary()})")
                        snackbarChannel.trySend(message)
                    }
                }

                val requestDriveFilePicker: (preselectedFileId: String?) -> Long? =
                    picker@{ preselectedFileId ->
                        val requestId = onboardingViewModel.beginDrivePickerIfIdle()
                            ?: return@picker null
                        coroutineScope.launch {
                            try {
                                val accountEmail = onboardingViewModel.uiState.value.userEmail
                                    .takeIf { it.isNotBlank() }
                                val result = googleAuthManager.requestDriveFilePicker(
                                    context = this@MainActivity,
                                    preselectedFileId = preselectedFileId,
                                    accountEmail = accountEmail
                                )
                                val pendingIntent = result.pendingIntent
                                if (result.hasResolution() && pendingIntent != null) {
                                    val intentSenderRequest = IntentSenderRequest.Builder(
                                        pendingIntent.intentSender
                                    ).build()
                                    try {
                                        drivePickerLauncher.launch(intentSenderRequest)
                                    } catch (launchError: Exception) {
                                        onboardingViewModel.clearDrivePickerRequest()
                                        throw launchError
                                    }
                                } else {
                                    onboardingViewModel.applyDrivePickerToken(
                                        accessToken = result.accessToken,
                                        grantedScopes = result.grantedScopes
                                    )
                                    val pickedId = googleAuthManager.extractPickedFileId(result)
                                    if (pickedId != null) {
                                        onboardingViewModel.deliverDrivePickerResult(pickedId)
                                    } else {
                                        onboardingViewModel.clearDrivePickerRequest()
                                        snackbarChannel.trySend(
                                            "No se pudo abrir el selector de Google Drive."
                                        )
                                    }
                                }
                            } catch (e: CancellationException) {
                                onboardingViewModel.clearDrivePickerRequest()
                                throw e
                            } catch (e: Exception) {
                                onboardingViewModel.clearDrivePickerRequest()
                                val message = GoogleAuthManager.formatAuthorizationError(
                                    error = e,
                                    isDrivePicker = true
                                )
                                Log.w(TAG, "Drive picker request error (${e.safeLogSummary()})")
                                snackbarChannel.trySend(message)
                            }
                        }
                        requestId
                    }

                CuadraCasaAppRoot(
                    syncStatus = mainState.syncStatus,
                    pendingCount = mainState.pendingCount,
                    externalSnackbarMessages = snackbarFlow,
                    sharedPurchaseTextFlow = mainViewModel.sharedPurchaseTextFlow,
                    sharedPurchaseImageFlow = mainViewModel.sharedPurchaseImageFlow,
                    hardwareShortcuts = hardwareShortcutFlow,
                    onRequestBasicSignIn = { onAuthorized ->
                        requestGoogleAuth(AuthScopeMode.BASIC_SIGN_IN, false, false) { granted ->
                            if (granted) onAuthorized()
                        }
                    },
                    onRequestGoogleAuth = { onAuthorized ->
                        val state = onboardingViewModel.uiState.value
                        val useSavedHint = state.userEmail.isNotBlank()
                        val clearStale = !state.isAuthorized
                        requestGoogleAuth(
                            AuthScopeMode.DRIVE_FILE,
                            useSavedHint,
                            clearStale
                        ) { granted ->
                            if (granted) onAuthorized()
                        }
                    },
                    onRequireReauth = { onAuthorized ->
                        val useSavedHint = onboardingViewModel.uiState.value.userEmail.isNotBlank()
                        requestGoogleAuth(
                            AuthScopeMode.DRIVE_FILE,
                            useSavedHint,
                            true
                        ) { granted ->
                            if (granted) onAuthorized()
                        }
                    },
                    onPickDriveSpreadsheet = requestDriveFilePicker,
                    onRetryManualSync = mainViewModel::retryManualSync,
                    onOpenSpreadsheet = { spreadsheetId ->
                        if (!ValidationUtils.isValidSpreadsheetId(spreadsheetId)) {
                            snackbarChannel.trySend("El enlace de la planilla no es válido.")
                        } else {
                            val canonicalUrl = ValidationUtils.canonicalSpreadsheetUrl(
                                spreadsheetId
                            )
                            val intent = Intent(Intent.ACTION_VIEW, canonicalUrl.toUri())
                            try {
                                startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                snackbarChannel.trySend(
                                    "No se encontró una app para abrir Google Sheets."
                                )
                            }
                        }
                    },
                    onShareSpreadsheet = { spreadsheetId ->
                        // URL canónica construida siempre desde el spreadsheetId persistido en DataStore
                        val canonicalUrl = ValidationUtils.canonicalSpreadsheetUrl(
                            spreadsheetId
                        )
                        runCatching {
                            ShareCompat.IntentBuilder(this@MainActivity)
                                .setType("text/plain")
                                .setSubject("CuadraCasa - Gastos del hogar")
                                .setText(canonicalUrl)
                                .startChooser()
                        }.onFailure {
                            snackbarChannel.trySend(
                                "No se pudo abrir el menú para compartir el enlace."
                            )
                        }
                    },
                    onboardingViewModel = onboardingViewModel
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
            val rawTarget = runCatching {
                intent.getStringExtra(EXTRA_SHORTCUT_TARGET)
            }.getOrNull()
            val target = AppShortcutAction.fromExtra(rawTarget)
            if (target != null) {
                mainViewModel.onShortcutAction(target)
            }
            return
        }
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mimeType = intent.type.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        when {
            mimeType == "text/plain" -> {
                val combined = runCatching {
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
                    val body = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                    listOf(subject, body)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .take(MAX_SHARED_TEXT_LENGTH)
                }.getOrNull().orEmpty()
                if (combined.isNotBlank()) {
                    mainViewModel.onSharedText(combined)
                }
            }

            mimeType.startsWith("image/") || mimeType == "application/pdf" -> {
                val sharedUri = runCatching {
                    IntentCompat.getParcelableExtra(
                        intent,
                        Intent.EXTRA_STREAM,
                        Uri::class.java
                    ) ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                }.getOrNull()
                if (
                    sharedUri != null &&
                    sharedUri.scheme == ContentResolver.SCHEME_CONTENT &&
                    !isSelfFileProviderUri(sharedUri)
                ) {
                    mainViewModel.onSharedMediaUri(sharedUri)
                }
            }
        }
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (event.repeatCount == 0 && hardwareShortcutFlow.subscriptionCount.value > 0) {
            val shortcut = resolveAndroidKeyboardShortcut(
                keyCode = keyCode,
                isCtrlPressed = event.isCtrlPressed,
                isAltPressed = event.isAltPressed,
                isShiftPressed = event.isShiftPressed,
                isMetaPressed = event.isMetaPressed
            )
            if (shortcut != null) {
                hardwareShortcutFlow.tryEmit(shortcut)
                return true
            }
        }
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onProvideKeyboardShortcuts(
        data: MutableList<KeyboardShortcutGroup>?,
        menu: Menu?,
        deviceId: Int
    ) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data?.add(
            KeyboardShortcutGroup(
                getString(R.string.app_name),
                listOf(
                    KeyboardShortcutInfo(
                        getString(R.string.keyboard_shortcut_register),
                        KeyEvent.KEYCODE_N,
                        KeyEvent.META_CTRL_ON
                    ),
                    KeyboardShortcutInfo(
                        getString(R.string.keyboard_shortcut_search_datos),
                        KeyEvent.KEYCODE_F,
                        KeyEvent.META_CTRL_ON
                    ),
                    KeyboardShortcutInfo(
                        getString(R.string.keyboard_shortcut_sync),
                        KeyEvent.KEYCODE_R,
                        KeyEvent.META_CTRL_ON
                    ),
                    KeyboardShortcutInfo(
                        getString(R.string.keyboard_shortcut_clear_datos_search),
                        KeyEvent.KEYCODE_ESCAPE,
                        0
                    )
                )
            )
        )
    }

    private fun isSelfFileProviderUri(uri: Uri): Boolean {
        if (uri.userInfo != null) return true
        val authority = uri.authority?.substringAfter('@').orEmpty()
        val host = uri.host.orEmpty()
        return isSelfAuthority(authority) || isSelfAuthority(host)
    }

    private fun isSelfAuthority(value: String): Boolean {
        if (value.isBlank()) return false
        return value.equals(packageName, ignoreCase = true) ||
            value.startsWith("$packageName.", ignoreCase = true)
    }

    private fun isBenchmarkSeedIntent(intent: Intent?): Boolean =
        BuildConfig.ALLOW_BENCHMARK_SEED &&
            runCatching {
                intent?.getBooleanExtra(EXTRA_BENCHMARK_SEED_MAIN, false) == true
            }.getOrDefault(false)

    companion object {
        private const val TAG = "MainActivity"
        private const val MAX_SHARED_TEXT_LENGTH = 4_000
        internal const val ACTION_SHORTCUT = "cl.cuadracasa.app.ACTION_SHORTCUT"
        internal const val EXTRA_SHORTCUT_TARGET = "shortcut_target"
        internal const val EXTRA_BENCHMARK_SEED_MAIN =
            "cl.cuadracasa.app.extra.BENCHMARK_SEED_MAIN"
    }
}
