package cl.cuadracasa.app.ui.navigation

import android.net.Uri
import androidx.activity.compose.ReportDrawn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import cl.cuadracasa.app.R
import cl.cuadracasa.app.data.analytics.ConnectSheetsSource
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.ui.balances.SaldosMovimientosScreen
import cl.cuadracasa.app.ui.budget.PresupuestoScreen
import cl.cuadracasa.app.ui.categories.CategoriasScreen
import cl.cuadracasa.app.ui.components.MainTopBarSection
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.components.SignOutConfirmDialog
import cl.cuadracasa.app.ui.data.DatosScreen
import cl.cuadracasa.app.ui.expense.NuevoGastoScreen
import cl.cuadracasa.app.ui.imports.ImportarCartolaScreen
import cl.cuadracasa.app.ui.onboarding.AuthOnboardingViewModel
import cl.cuadracasa.app.ui.onboarding.CreateSpreadsheetScreen
import cl.cuadracasa.app.ui.onboarding.DemoModeScreen
import cl.cuadracasa.app.ui.onboarding.DrivePickerResult
import cl.cuadracasa.app.ui.onboarding.LinkSpreadsheetScreen
import cl.cuadracasa.app.ui.onboarding.LoginScreen
import cl.cuadracasa.app.ui.onboarding.MissingScopesDialog
import cl.cuadracasa.app.ui.onboarding.OnboardingEvent
import cl.cuadracasa.app.ui.personal.BalancePersonalScreen
import cl.cuadracasa.app.ui.settings.ConfiguracionScreen
import cl.cuadracasa.app.ui.split.DividirCuentaScreen
import cl.cuadracasa.app.ui.summary.ResumenScreen
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberIsCompactHeight
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberReducedMotionEnabled
import cl.cuadracasa.app.ui.theme.rememberTouchExplorationEnabled
import cl.cuadracasa.app.ui.theme.rememberUseNavigationRail
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

internal fun AppNavTab.icon(): ImageVector = when (this) {
    AppNavTab.RESUMEN -> CuadraCasaIcons.Insights
    AppNavTab.REGISTRAR -> CuadraCasaIcons.AddCard
    AppNavTab.PRESUPUESTO -> CuadraCasaIcons.PieChart
    AppNavTab.SALDOS -> CuadraCasaIcons.AccountBalanceWallet
    AppNavTab.BALANCE_PERSONAL -> Icons.Default.Person
    AppNavTab.CATEGORIAS -> CuadraCasaIcons.Category
    AppNavTab.DATOS -> CuadraCasaIcons.TableRows
    AppNavTab.IMPORTAR -> CuadraCasaIcons.UploadFile
    AppNavTab.DIVIDIR_CUENTA -> CuadraCasaIcons.ReceiptLong
    AppNavTab.CONFIGURACION -> Icons.Default.Settings
}

@Composable
fun CuadraCasaAppRoot(
    syncStatus: SyncStatus,
    pendingCount: Int,
    externalSnackbarMessages: Flow<String>,
    sharedPurchaseTextFlow: StateFlow<String?>,
    sharedPurchaseImageFlow: StateFlow<Uri?>,
    onRequestBasicSignIn: (onAuthorized: () -> Unit) -> Unit,
    onRequestGoogleAuth: (onAuthorized: () -> Unit) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit = onRequestGoogleAuth,
    onPickDriveSpreadsheet: (preselectedFileId: String?) -> Long?,
    onRetryManualSync: () -> Unit,
    onOpenSpreadsheet: (spreadsheetId: String) -> Unit,
    onShareSpreadsheet: (spreadsheetId: String) -> Unit,
    hardwareShortcuts: Flow<MainKeyboardShortcut> = emptyFlow(),
    onboardingViewModel: AuthOnboardingViewModel = hiltViewModel()
) {
    val uiState by onboardingViewModel.uiState.collectAsStateWithLifecycle()
    val drivePickerResult by onboardingViewModel.drivePickerResult.collectAsStateWithLifecycle()
    val rootBackStack = rememberNavBackStack(RootKey.Login)
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val showSnackbar: (String) -> Unit = { msg ->
        coroutineScope.launch {
            snackbarHostState.showSnackbar(msg)
        }
    }

    val showActionSnackbar: (String, String, () -> Unit) -> Unit = { msg, actionLabel, onAction ->
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = actionLabel,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                onAction()
            }
        }
    }

    // Mostrar Snackbar cuando el Worker pasa a SINCRONIZANDO (sin re-disparar al rotar)
    val syncingSnackbarMessage = stringResource(R.string.nav_syncing_snackbar)
    val currentSyncStatus by rememberUpdatedState(syncStatus)
    val currentSyncingMessage by rememberUpdatedState(syncingSnackbarMessage)
    var previousSyncStatusName by rememberSaveable { mutableStateOf(syncStatus.name) }

    LaunchedEffect(externalSnackbarMessages, onboardingViewModel) {
        launch {
            externalSnackbarMessages.collect { msg ->
                snackbarHostState.showSnackbar(msg)
            }
        }
        launch {
            snapshotFlow { currentSyncStatus }.collect { status ->
                val previous = previousSyncStatusName
                previousSyncStatusName = status.name
                if (
                    status == SyncStatus.SINCRONIZANDO &&
                    previous != SyncStatus.SINCRONIZANDO.name
                ) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(currentSyncingMessage)
                    }
                }
            }
        }
        launch {
            onboardingViewModel.events.collect { event ->
                when (event) {
                    is OnboardingEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.message)

                    OnboardingEvent.NavigateToMain -> {
                        rootBackStack.replaceAll(RootKey.Main)
                    }

                    OnboardingEvent.NavigateToLogin -> {
                        rootBackStack.replaceAll(RootKey.Login)
                    }
                }
            }
        }
    }

    val shouldAutoEnterMain = uiState.isPreferencesLoaded &&
        !uiState.isRestoringSession &&
        !uiState.spreadsheetId.isNullOrBlank() &&
        ((uiState.isAuthorized && uiState.hasDriveAccess) || uiState.allowOfflineMainEntry)

    // Si ya tiene token con acceso Drive (o entrada offline autorizada) y spreadsheetId persistido,
    // entra directo a Main sin mostrar LoginScreen.
    SideEffect(shouldAutoEnterMain, rootBackStack.lastOrNull()) {
        val currentKey = rootBackStack.lastOrNull()
        if (shouldAutoEnterMain && currentKey == RootKey.Login) {
            rootBackStack.replaceAll(RootKey.Main)
        }
    }

    val isAwaitingMainEntry = shouldAutoEnterMain && rootBackStack.lastOrNull() == RootKey.Login
    if (!uiState.isPreferencesLoaded || uiState.isRestoringSession || isAwaitingMainEntry) {
        val loadingDescription = stringResource(
            if (uiState.isRestoringSession || isAwaitingMainEntry) {
                R.string.nav_restoring_session
            } else {
                R.string.nav_loading_preferences
            }
        )
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.semantics {
                        contentDescription = loadingDescription
                    }
                )
            }
        }
        return
    }

    if (uiState.missingScopes.isNotEmpty()) {
        MissingScopesDialog(
            missingScopes = uiState.missingScopes,
            onRetry = {
                if (uiState.missingScopesMode == AuthScopeMode.DRIVE_FILE) {
                    onRequestGoogleAuth {}
                } else {
                    onRequestBasicSignIn {}
                }
            },
            onDismiss = onboardingViewModel::dismissMissingScopesDialog
        )
    }

    val isOnMainRoute = rootBackStack.lastOrNull() == RootKey.Main

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = {
            if (!isOnMainRoute) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .imePadding()
                )
            }
        }
    ) { outerPadding ->
        NavDisplay(
            backStack = rootBackStack,
            onBack = {
                if (rootBackStack.size > 1) {
                    rootBackStack.removeLastOrNull()
                }
            },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator()
            ),
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
                .consumeWindowInsets(outerPadding),
            entryProvider = entryProvider {
                entry<RootKey.Login> {
                    LoginScreen(
                        uiState = uiState,
                        onSignInClick = {
                            if (uiState.spreadsheetId.isNullOrBlank()) {
                                onboardingViewModel.onConnectSheetsClicked(
                                    ConnectSheetsSource.LOGIN_SCREEN
                                )
                                onRequestBasicSignIn {}
                            } else if (uiState.userEmail.isBlank()) {
                                onRequestBasicSignIn {}
                            } else {
                                onRequestGoogleAuth {}
                            }
                        },
                        onExploreDemoClick = {
                            onboardingViewModel.onDemoModeStarted()
                            if (rootBackStack.lastOrNull() != RootKey.Demo) {
                                rootBackStack.add(RootKey.Demo)
                            }
                        },
                        onCarouselCompleted = onboardingViewModel::onOnboardingCarouselCompleted,
                        onRetryUserInfo = onboardingViewModel::retryFetchUserInfo,
                        onSaveManualName = onboardingViewModel::saveManualName,
                        onOpenManualEmail = { onboardingViewModel.openManualEmailDialog() },
                        onDismissManualEmail = onboardingViewModel::dismissManualEmailDialog,
                        onSaveManualEmailAndName = onboardingViewModel::saveManualEmailAndName,
                        onCreateSpreadsheetClick = {
                            if (rootBackStack.lastOrNull() != RootKey.CreateSpreadsheet) {
                                rootBackStack.add(RootKey.CreateSpreadsheet)
                            }
                        },
                        onLinkSpreadsheetClick = {
                            if (rootBackStack.lastOrNull() != RootKey.LinkSpreadsheet) {
                                rootBackStack.add(RootKey.LinkSpreadsheet)
                            }
                        },
                        onContinueToApp = {
                            if (uiState.hasDriveAccess) {
                                rootBackStack.replaceAll(RootKey.Main)
                            } else {
                                // shouldAutoEnterMain redirige automáticamente al concederse Drive,
                                // evitando capturar rootBackStack en callbacks que sobrevivan rotación.
                                onRequestGoogleAuth {}
                            }
                        },
                        onAnalyticsEnabledChanged = onboardingViewModel::onAnalyticsEnabledChanged
                    )
                }

                entry<RootKey.Demo> {
                    DemoModeScreen(
                        onBackToWelcome = {
                            if (rootBackStack.size > 1) {
                                rootBackStack.removeLastOrNull()
                            }
                        },
                        onConnectGoogleSheets = {
                            onboardingViewModel.onConnectSheetsClicked(
                                ConnectSheetsSource.DEMO_BANNER
                            )
                            rootBackStack.replaceAll(RootKey.Login)
                            onRequestBasicSignIn {}
                        }
                    )
                }

                entry<RootKey.CreateSpreadsheet> {
                    CreateSpreadsheetScreen(
                        uiState = uiState,
                        onBack = {
                            if (rootBackStack.size > 1) {
                                rootBackStack.removeLastOrNull()
                            }
                        },
                        onUpdateHouseName = onboardingViewModel::updateHouseName,
                        onAddAdditionalMember = onboardingViewModel::addAdditionalMemberField,
                        onRemoveAdditionalMember = onboardingViewModel::removeAdditionalMemberField,
                        onUpdateAdditionalEmail = onboardingViewModel::updateAdditionalEmail,
                        onOpenManualEmail = { onboardingViewModel.openManualEmailDialog() },
                        onDismissManualEmail = onboardingViewModel::dismissManualEmailDialog,
                        onSaveManualEmailAndName = onboardingViewModel::saveManualEmailAndName,
                        onCreateClick = onboardingViewModel::createSpreadsheet
                    )
                }

                entry<RootKey.LinkSpreadsheet> {
                    var pendingLinkRequestId by rememberSaveable { mutableStateOf<Long?>(null) }
                    SideEffect(drivePickerResult, pendingLinkRequestId) {
                        val result = drivePickerResult ?: return@SideEffect
                        if (result.requestId == pendingLinkRequestId) {
                            pendingLinkRequestId = null
                            onboardingViewModel.consumeDrivePickerResultEvent(result.requestId)
                            onboardingViewModel.linkSpreadsheetById(
                                spreadsheetId = result.spreadsheetId
                            )
                        }
                    }
                    LinkSpreadsheetScreen(
                        uiState = uiState,
                        onBack = {
                            if (rootBackStack.size > 1) {
                                rootBackStack.removeLastOrNull()
                            }
                        },
                        onUpdateLinkUrl = onboardingViewModel::updateLinkUrl,
                        onDismissManualEmail = onboardingViewModel::dismissManualEmailDialog,
                        onSaveManualEmailAndName = onboardingViewModel::saveManualEmailAndName,
                        onPickFromDrive = { preselectedFileId ->
                            pendingLinkRequestId = onPickDriveSpreadsheet(preselectedFileId)
                        }
                    )
                }

                entry<RootKey.Main> {
                    MainTabsScaffold(
                        spreadsheetId = uiState.spreadsheetId,
                        initialStartTabRoute = uiState.initialStartTabRoute,
                        userName = uiState.userName,
                        userEmail = uiState.userEmail,
                        syncStatus = syncStatus,
                        pendingCount = pendingCount,
                        snackbarHostState = snackbarHostState,
                        driveAuthCompletedEvents = onboardingViewModel.driveAuthCompletedEvents,
                        sharedPurchaseTextFlow = sharedPurchaseTextFlow,
                        sharedPurchaseImageFlow = sharedPurchaseImageFlow,
                        onShowSnackbar = showSnackbar,
                        onShowActionSnackbar = showActionSnackbar,
                        onRequireReauth = onRequireReauth,
                        onPickDriveSpreadsheet = onPickDriveSpreadsheet,
                        drivePickerResult = drivePickerResult,
                        onConsumeDrivePickerResult =
                            onboardingViewModel::consumeDrivePickerResultEvent,
                        onRetryManualSync = onRetryManualSync,
                        onOpenSpreadsheet = onOpenSpreadsheet,
                        onShareSpreadsheet = onShareSpreadsheet,
                        onSignOut = onboardingViewModel::signOut,
                        onCompleteAppReset = onboardingViewModel::completeAppReset,
                        hardwareShortcuts = hardwareShortcuts
                    )
                }
            }
        )
    }
}

private val SCROLL_COLLAPSIBLE_ROUTES: Set<String> = setOf(
    Routes.TAB_RESUMEN,
    Routes.TAB_SALDOS,
    Routes.TAB_PRESUPUESTO,
    Routes.TAB_BALANCE_PERSONAL,
    Routes.TAB_CATEGORIAS,
    Routes.TAB_DATOS,
    Routes.TAB_IMPORTAR,
    Routes.TAB_CONFIGURACION
)

/**
 * Habilita el colapso de la barra superior (`enterAlwaysScrollBehavior`) únicamente en pantallas
 * de listado/tablero cuando no interfiera con accesibilidad (TalkBack o movimiento reducido) ni
 * con layouts de 2 columnas en pantallas `Expanded`.
 */
enum class MainKeyboardShortcut {
    OPEN_REGISTRAR,
    FOCUS_DATOS_SEARCH,
    SYNC_NOW
}

internal fun resolveMainKeyboardShortcut(
    key: Key,
    isCtrlPressed: Boolean,
    isAltPressed: Boolean,
    isShiftPressed: Boolean,
    isMetaPressed: Boolean
): MainKeyboardShortcut? {
    val hasOtherModifiers = isAltPressed || isShiftPressed || isMetaPressed
    if (!isCtrlPressed || hasOtherModifiers) return null
    return when (key) {
        Key.N -> MainKeyboardShortcut.OPEN_REGISTRAR
        Key.F -> MainKeyboardShortcut.FOCUS_DATOS_SEARCH
        Key.R -> MainKeyboardShortcut.SYNC_NOW
        else -> null
    }
}

internal fun resolveAndroidKeyboardShortcut(
    keyCode: Int,
    isCtrlPressed: Boolean,
    isAltPressed: Boolean,
    isShiftPressed: Boolean,
    isMetaPressed: Boolean
): MainKeyboardShortcut? {
    val hasOtherModifiers = isAltPressed || isShiftPressed || isMetaPressed
    if (!isCtrlPressed || hasOtherModifiers) return null
    return when (keyCode) {
        android.view.KeyEvent.KEYCODE_N -> MainKeyboardShortcut.OPEN_REGISTRAR
        android.view.KeyEvent.KEYCODE_F -> MainKeyboardShortcut.FOCUS_DATOS_SEARCH
        android.view.KeyEvent.KEYCODE_R -> MainKeyboardShortcut.SYNC_NOW
        else -> null
    }
}

internal fun shouldCollapseTopBarOnScroll(
    route: String,
    isExpanded: Boolean,
    reducedMotion: Boolean,
    touchExplorationEnabled: Boolean
): Boolean = !isExpanded &&
    !reducedMotion &&
    !touchExplorationEnabled &&
    route in SCROLL_COLLAPSIBLE_ROUTES

@Composable
private fun MainTabsScaffold(
    spreadsheetId: String?,
    initialStartTabRoute: String,
    userName: String,
    userEmail: String,
    syncStatus: SyncStatus,
    pendingCount: Int,
    snackbarHostState: SnackbarHostState,
    driveAuthCompletedEvents: Flow<Unit>,
    sharedPurchaseTextFlow: StateFlow<String?>,
    sharedPurchaseImageFlow: StateFlow<Uri?>,
    onShowSnackbar: (String) -> Unit,
    onShowActionSnackbar: (String, String, () -> Unit) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    onPickDriveSpreadsheet: (preselectedFileId: String?) -> Long?,
    drivePickerResult: DrivePickerResult?,
    onConsumeDrivePickerResult: (Long) -> Unit,
    onRetryManualSync: () -> Unit,
    onOpenSpreadsheet: (spreadsheetId: String) -> Unit,
    onShareSpreadsheet: (spreadsheetId: String) -> Unit,
    onSignOut: () -> Unit,
    onCompleteAppReset: () -> Unit,
    hardwareShortcuts: Flow<MainKeyboardShortcut> = emptyFlow(),
    topBarViewModel: MainTopBarViewModel = hiltViewModel()
) {
    val useNavigationRail = rememberUseNavigationRail()
    val isExpanded = rememberIsExpandedWidth()
    val isCompactHeight = rememberIsCompactHeight()
    val reducedMotion = rememberReducedMotionEnabled()
    val touchExplorationEnabled = rememberTouchExplorationEnabled()
    ReportDrawn()

    // Fija el destino inicial al entrar a Main para que cambiar la pantalla inicial en Ajustes
    // no reinicie el estado de navegación mientras el usuario sigue editando preferencias.
    val fixedStartDestination = rememberSaveable { initialStartTabRoute }
    val startTabKey = remember(fixedStartDestination) {
        MainTabKey.fromRoute(fixedStartDestination)
    }
    val navigationState = rememberNavigationState(
        startRoute = startTabKey,
        topLevelRoutes = MainTabKey.allKeys
    )
    val navigator = remember(navigationState) { Navigator(navigationState) }
    val currentRoute = (navigationState.topLevelRoute as? MainTabKey)?.route
        ?: fixedStartDestination
    val canCollapseTopBar = shouldCollapseTopBarOnScroll(
        route = currentRoute,
        isExpanded = isExpanded,
        reducedMotion = reducedMotion,
        touchExplorationEnabled = touchExplorationEnabled
    )
    val topBarScrollBehavior = key(currentRoute) {
        TopAppBarDefaults.enterAlwaysScrollBehavior(
            state = rememberTopAppBarState(),
            canScroll = { canCollapseTopBar }
        )
    }
    if (!canCollapseTopBar) {
        SideEffect(topBarScrollBehavior) {
            topBarScrollBehavior.state.heightOffset = 0f
        }
    }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val topBarState by topBarViewModel.uiState.collectAsStateWithLifecycle()
    val layoutConfig = topBarState.layoutConfig
    val primaryTabs = layoutConfig.barTabs
    val drawerTabs = layoutConfig.drawerTabs
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }

    val copyPreviousBudgetChannel = remember { Channel<Unit>(Channel.BUFFERED) }
    val copyPreviousBudgetEvents = remember(copyPreviousBudgetChannel) {
        copyPreviousBudgetChannel.receiveAsFlow()
    }
    val focusDatosSearchChannel = remember { Channel<Unit>(Channel.CONFLATED) }
    val focusDatosSearchEvents = remember(focusDatosSearchChannel) {
        focusDatosSearchChannel.receiveAsFlow()
    }

    if (showSignOutDialog) {
        SignOutConfirmDialog(
            pendingCount = pendingCount,
            onDismiss = { showSignOutDialog = false },
            onConfirm = {
                showSignOutDialog = false
                onSignOut()
            }
        )
    }

    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)

    val navigateToTab: (String) -> Unit = remember(navigator) {
        { route -> navigator.navigate(MainTabKey.fromRoute(route)) }
    }
    val currentNavigateToTab by rememberUpdatedState(navigateToTab)

    LaunchedEffect(
        topBarViewModel,
        sharedPurchaseTextFlow,
        sharedPurchaseImageFlow,
        driveAuthCompletedEvents
    ) {
        launch {
            driveAuthCompletedEvents.collect {
                onRetryManualSync()
                topBarViewModel.refreshUserBalanceSilently()
            }
        }
        launch {
            topBarViewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
        launch {
            sharedPurchaseTextFlow.collect { sharedText ->
                if (!sharedText.isNullOrBlank()) {
                    currentNavigateToTab(Routes.TAB_REGISTRAR)
                }
            }
        }
        launch {
            sharedPurchaseImageFlow.collect { sharedImage ->
                if (sharedImage != null) {
                    currentNavigateToTab(Routes.TAB_REGISTRAR)
                }
            }
        }
        launch {
            topBarViewModel.shortcutAction.collect { pending ->
                if (pending != null) {
                    when (topBarViewModel.consumeShortcutAction()) {
                        AppShortcutAction.REGISTRAR -> currentNavigateToTab(Routes.TAB_REGISTRAR)

                        AppShortcutAction.PEGAR_COMPRA -> {
                            topBarViewModel.requestAutoPasteFromClipboard()
                            currentNavigateToTab(Routes.TAB_REGISTRAR)
                        }

                        AppShortcutAction.ESCANEAR_BOLETA -> {
                            topBarViewModel.requestOpenReceiptScanner()
                            currentNavigateToTab(Routes.TAB_REGISTRAR)
                        }

                        AppShortcutAction.SALDOS -> currentNavigateToTab(Routes.TAB_SALDOS)

                        null -> Unit
                    }
                }
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerState = drawerState,
                drawerContainerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val subtitle = userName.ifBlank { userEmail }
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (userName.isNotBlank() && userEmail.isNotBlank()) {
                                Text(
                                    text = userEmail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            topBarState.activeHouseholdName?.takeIf {
                                it.isNotBlank()
                            }?.let { house ->
                                Row(
                                    modifier = Modifier.padding(top = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Home,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = house,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        drawerTabs.forEach { tab ->
                            NavigationDrawerItem(
                                label = { Text(tab.label) },
                                selected = currentRoute == tab.route,
                                onClick = {
                                    coroutineScope.launch { drawerState.close() }
                                    navigateToTab(tab.route)
                                },
                                icon = { Icon(tab.icon(), contentDescription = null) },
                                modifier = Modifier.padding(
                                    NavigationDrawerItemDefaults.ItemPadding
                                )
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    NavigationDrawerItem(
                        label = {
                            Text(
                                text = stringResource(R.string.common_sign_out),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        selected = false,
                        onClick = {
                            coroutineScope.launch { drawerState.close() }
                            showSignOutDialog = true
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }
        }
    ) {
        val dispatchKeyboardShortcut: (MainKeyboardShortcut) -> Unit = { shortcut ->
            when (shortcut) {
                MainKeyboardShortcut.OPEN_REGISTRAR -> {
                    navigateToTab(Routes.TAB_REGISTRAR)
                }

                MainKeyboardShortcut.FOCUS_DATOS_SEARCH -> {
                    if (currentRoute != Routes.TAB_DATOS) {
                        navigateToTab(Routes.TAB_DATOS)
                    }
                    focusDatosSearchChannel.trySend(Unit)
                }

                MainKeyboardShortcut.SYNC_NOW -> {
                    onRetryManualSync()
                    topBarViewModel.refreshUserBalanceSilently()
                }
            }
        }
        val latestDispatchKeyboardShortcut by rememberUpdatedState(dispatchKeyboardShortcut)
        LaunchedEffect(hardwareShortcuts) {
            hardwareShortcuts.collect { shortcut ->
                latestDispatchKeyboardShortcut(shortcut)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown ||
                        event.nativeKeyEvent.repeatCount > 0
                    ) {
                        return@onPreviewKeyEvent false
                    }
                    val shortcut = resolveMainKeyboardShortcut(
                        key = event.key,
                        isCtrlPressed = event.isCtrlPressed,
                        isAltPressed = event.isAltPressed,
                        isShiftPressed = event.isShiftPressed,
                        isMetaPressed = event.isMetaPressed
                    ) ?: return@onPreviewKeyEvent false
                    dispatchKeyboardShortcut(shortcut)
                    true
                }
        ) {
            if (useNavigationRail) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    windowInsets = NavigationRailDefaults.windowInsets.union(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Start)
                    ),
                    header = {
                        val openMenuLabel = stringResource(R.string.common_open_menu)
                        PlainTooltipBox(tooltip = openMenuLabel, placeBelow = true) {
                            IconButton(
                                onClick = { coroutineScope.launch { drawerState.open() } }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = openMenuLabel
                                )
                            }
                        }
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        primaryTabs.forEach { tab ->
                            val isSelected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon(),
                                        contentDescription = null
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (canCollapseTopBar) {
                            Modifier.nestedScroll(topBarScrollBehavior.nestedScrollConnection)
                        } else {
                            Modifier
                        }
                    ),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.imePadding()
                    )
                },
                topBar = {
                    MainTopBarSection(
                        currentRoute = currentRoute,
                        spreadsheetId = spreadsheetId,
                        syncStatus = syncStatus,
                        pendingCount = pendingCount,
                        topBarState = topBarState,
                        showNavigationIcon = !useNavigationRail,
                        showUtilityStrip = !isCompactHeight,
                        scrollBehavior = topBarScrollBehavior,
                        onOpenDrawer = { coroutineScope.launch { drawerState.open() } },
                        onSyncNow = {
                            onRetryManualSync()
                            topBarViewModel.refreshUserBalanceSilently()
                        },
                        onReauthorizeAndSync = {
                            // La continuación se dispara vía driveAuthCompletedEvents sin retener
                            // lambdas de UI/ViewModel dentro del AuthOnboardingViewModel.
                            onRequireReauth {}
                        },
                        onOpenSpreadsheet = onOpenSpreadsheet,
                        onShareSpreadsheet = onShareSpreadsheet,
                        onRefreshUsdRate = { topBarViewModel.refreshUsdRate(forceRefresh = true) },
                        onCopyPreviousBudget = { copyPreviousBudgetChannel.trySend(Unit) },
                        onNavigateToRoute = navigateToTab
                    )
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp
                            ) {
                                primaryTabs.forEach { tab ->
                                    val isSelected = currentRoute == tab.route
                                    NavigationBarItem(
                                        selected = isSelected,
                                        onClick = { navigateToTab(tab.route) },
                                        icon = {
                                            Icon(
                                                imageVector = tab.icon(),
                                                contentDescription = null
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = tab.label,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                val cutoutSides = if (useNavigationRail) {
                    WindowInsetsSides.End
                } else {
                    WindowInsetsSides.Horizontal
                }
                val latestLayoutConfig by rememberUpdatedState(layoutConfig)
                val latestPendingCount by rememberUpdatedState(pendingCount)
                val latestSpreadsheetId by rememberUpdatedState(spreadsheetId)
                val latestDrivePickerResult by rememberUpdatedState(drivePickerResult)
                val latestOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
                val latestOnShowActionSnackbar by rememberUpdatedState(onShowActionSnackbar)
                val latestOnOpenSpreadsheet by rememberUpdatedState(onOpenSpreadsheet)
                val latestOnPickDriveSpreadsheet by rememberUpdatedState(onPickDriveSpreadsheet)
                val latestOnConsumeDrivePickerResult by rememberUpdatedState(
                    onConsumeDrivePickerResult
                )
                val latestOnSignOut by rememberUpdatedState(onSignOut)
                val latestOnCompleteAppReset by rememberUpdatedState(onCompleteAppReset)
                val tabEntryProvider = remember(
                    navigateToTab,
                    topBarViewModel,
                    copyPreviousBudgetEvents,
                    focusDatosSearchEvents
                ) {
                    entryProvider<NavKey> {
                        entry<MainTabKey.Resumen> {
                            ResumenScreen(
                                onNavigateToRegistrar = { navigateToTab(Routes.TAB_REGISTRAR) },
                                onCategoryClick = { category, month ->
                                    topBarViewModel.requestDatosCategoryFilter(category, month)
                                    navigateToTab(Routes.TAB_DATOS)
                                },
                                onKpiClick = { filter, period ->
                                    topBarViewModel.requestDatosTypeFilter(filter, period)
                                    navigateToTab(Routes.TAB_DATOS)
                                },
                                onMemberClick = { memberEmail ->
                                    topBarViewModel.requestPersonalBalanceMember(memberEmail)
                                    navigateToTab(Routes.TAB_BALANCE_PERSONAL)
                                },
                                sectionLayout = latestLayoutConfig.resumenSections
                            )
                        }
                        entry<MainTabKey.Registrar> {
                            NuevoGastoScreen(
                                onShowSnackbar = latestOnShowSnackbar,
                                onShowActionSnackbar = latestOnShowActionSnackbar,
                                onNavigateToDividirCuenta = {
                                    navigateToTab(Routes.TAB_DIVIDIR_CUENTA)
                                }
                            )
                        }
                        entry<MainTabKey.Presupuesto> {
                            PresupuestoScreen(
                                onShowSnackbar = latestOnShowSnackbar,
                                onCategoryClick = { category, month ->
                                    topBarViewModel.requestDatosCategoryFilter(category, month)
                                    navigateToTab(Routes.TAB_DATOS)
                                },
                                copyPreviousMonthEvents = copyPreviousBudgetEvents,
                                sectionLayout = latestLayoutConfig.presupuestoSections
                            )
                        }
                        entry<MainTabKey.Saldos> {
                            SaldosMovimientosScreen(
                                onShowSnackbar = latestOnShowSnackbar,
                                onNavigateToRegistrar = { navigateToTab(Routes.TAB_REGISTRAR) },
                                onMemberClick = { memberEmail ->
                                    topBarViewModel.requestPersonalBalanceMember(memberEmail)
                                    navigateToTab(Routes.TAB_BALANCE_PERSONAL)
                                },
                                sectionLayout = latestLayoutConfig.saldosSections
                            )
                        }
                        entry<MainTabKey.BalancePersonal> {
                            BalancePersonalScreen(
                                onNavigateToRegistrar = { navigateToTab(Routes.TAB_REGISTRAR) },
                                onCategoryClick = { category, period, payerEmail ->
                                    topBarViewModel.requestDatosCategoryFilter(
                                        category = category,
                                        month = period,
                                        payerEmail = payerEmail
                                    )
                                    navigateToTab(Routes.TAB_DATOS)
                                },
                                sectionLayout = latestLayoutConfig.balancePersonalSections
                            )
                        }
                        entry<MainTabKey.Categorias> {
                            CategoriasScreen(onShowSnackbar = latestOnShowSnackbar)
                        }
                        entry<MainTabKey.Datos> {
                            DatosScreen(
                                onShowSnackbar = latestOnShowSnackbar,
                                onShowActionSnackbar = latestOnShowActionSnackbar,
                                onNavigateToRegistrar = { navigateToTab(Routes.TAB_REGISTRAR) },
                                onNavigateToConfiguracion = {
                                    navigateToTab(Routes.TAB_CONFIGURACION)
                                },
                                onDuplicateMovimiento = { mov ->
                                    topBarViewModel.requestDuplicateMovimiento(mov)
                                    navigateToTab(Routes.TAB_REGISTRAR)
                                },
                                focusSearchEvents = focusDatosSearchEvents
                            )
                        }
                        entry<MainTabKey.Importar> {
                            ImportarCartolaScreen(onShowSnackbar = latestOnShowSnackbar)
                        }
                        entry<MainTabKey.DividirCuenta> {
                            DividirCuentaScreen(
                                onShowSnackbar = latestOnShowSnackbar,
                                onNavigateToRegistrar = { navigateToTab(Routes.TAB_REGISTRAR) }
                            )
                        }
                        entry<MainTabKey.Configuracion> {
                            ConfiguracionScreen(
                                pendingCount = latestPendingCount,
                                spreadsheetId = latestSpreadsheetId,
                                onOpenSpreadsheet = latestOnOpenSpreadsheet,
                                onShowSnackbar = latestOnShowSnackbar,
                                onPickDriveSpreadsheet = latestOnPickDriveSpreadsheet,
                                drivePickerResult = latestDrivePickerResult,
                                onConsumeDrivePickerResult = latestOnConsumeDrivePickerResult,
                                onSignOut = latestOnSignOut,
                                onResetAllDataCompleted = latestOnCompleteAppReset
                            )
                        }
                    }
                }
                val layoutDirection = LocalLayoutDirection.current
                val railBottomInset = if (useNavigationRail) {
                    innerPadding.calculateBottomPadding()
                } else {
                    0.dp
                }
                val contentPadding = if (useNavigationRail) {
                    PaddingValues(
                        start = innerPadding.calculateStartPadding(layoutDirection),
                        top = innerPadding.calculateTopPadding(),
                        end = innerPadding.calculateEndPadding(layoutDirection),
                        bottom = 0.dp
                    )
                } else {
                    innerPadding
                }
                CompositionLocalProvider(
                    LocalBottomNavigationInsetPadding provides railBottomInset
                ) {
                    NavDisplay(
                        entries = navigationState.toEntries(tabEntryProvider),
                        onBack = { navigator.goBack() },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding)
                            .consumeWindowInsets(contentPadding)
                            .windowInsetsPadding(WindowInsets.displayCutout.only(cutoutSides))
                    )
                }
            }
        }
    }
}
