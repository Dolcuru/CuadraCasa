package cl.cuadracasa.app.ui.settings

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.notifications.BankNotificationAccessHelper
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.SignOutConfirmDialog
import cl.cuadracasa.app.ui.onboarding.DrivePickerResult
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ConfiguracionScreen(
    pendingCount: Int,
    spreadsheetId: String? = null,
    onOpenSpreadsheet: (String) -> Unit = {},
    onShowSnackbar: (String) -> Unit,
    onPickDriveSpreadsheet: (preselectedFileId: String?) -> Long? = { null },
    drivePickerResult: DrivePickerResult? = null,
    onConsumeDrivePickerResult: (Long) -> Unit = {},
    onSignOut: () -> Unit,
    onResetAllDataCompleted: () -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    viewModel: ConfiguracionViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val currentOnResetAllDataCompleted by rememberUpdatedState(onResetAllDataCompleted)
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val currentHaptics by rememberUpdatedState(haptics)
    val coroutineScope = rememberCoroutineScope()
    val appContext = context.applicationContext
    val isBankNotificationsAvailable by produceState(initialValue = false, key1 = appContext) {
        value = withContext(ioDispatcher) {
            BankNotificationAccessHelper.isListenerServiceRegistered(appContext)
        }
    }
    var hasNotificationAccess by rememberSaveable { mutableStateOf(false) }

    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingMemberEmail by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingMemberEmail by rememberSaveable { mutableStateOf<String?>(null) }
    var showLinkHouseholdDialog by rememberSaveable { mutableStateOf(false) }
    var showCreateHouseholdDialog by rememberSaveable { mutableStateOf(false) }
    var renamingHouseholdId by rememberSaveable { mutableStateOf<String?>(null) }
    var removingHouseholdId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }
    var showNotificationDisclosureDialog by rememberSaveable { mutableStateOf(false) }
    var showTabsCustomizationSheet by rememberSaveable { mutableStateOf(false) }
    var showSectionsCustomizationSheet by rememberSaveable { mutableStateOf(false) }
    var resetConfirmationStep by rememberSaveable { mutableIntStateOf(0) }

    val openPrivacyErrorMsg = stringResource(R.string.settings_open_privacy_error)
    val openNotifErrorMsg = stringResource(R.string.settings_open_notifications_error)
    val clipLabelLink = stringResource(R.string.settings_clip_label_link)
    val linkCopiedMsg = stringResource(R.string.settings_link_copied)

    val openPrivacyPolicy: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Constants.PRIVACY_POLICY_URL.toUri())
            )
        }.onFailure { onShowSnackbar(openPrivacyErrorMsg) }
    }
    val openNotificationAccessSettings: () -> Unit = {
        runCatching {
            context.startActivity(
                BankNotificationAccessHelper.createNotificationAccessSettingsIntent()
            )
        }.onFailure { onShowSnackbar(openNotifErrorMsg) }
    }
    val copySpreadsheetLink: (String) -> Unit = { id ->
        val url = ValidationUtils.canonicalSpreadsheetUrl(id)
        coroutineScope.launch {
            val copied = runCatching {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabelLink, url)))
            }.isSuccess
            if (copied) onShowSnackbar(linkCopiedMsg)
        }
    }

    NotificationAccessObserver(
        isAvailable = isBankNotificationsAvailable,
        hasAccess = hasNotificationAccess,
        onAccessChanged = { hasNotificationAccess = it },
        onOptInEnabled = viewModel::onNotificationsOptInEnabled
    )

    LaunchedEffect(Unit) {
        viewModel.loadMembers(force = false)
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
        launch {
            viewModel.events.collect { event ->
                when (event) {
                    ConfiguracionEvent.ResetAllDataCompleted ->
                        currentOnResetAllDataCompleted()

                    ConfiguracionEvent.ArchiveHistoryCompleted ->
                        currentHaptics.performHapticFeedback(HapticFeedbackType.Confirm)
                }
            }
        }
    }

    MemberAndHouseholdDialogs(
        uiState = uiState,
        showAddDialog = showAddDialog,
        editingMemberEmail = editingMemberEmail,
        deletingMemberEmail = deletingMemberEmail,
        showLinkHouseholdDialog = showLinkHouseholdDialog,
        showCreateHouseholdDialog = showCreateHouseholdDialog,
        renamingHouseholdId = renamingHouseholdId,
        removingHouseholdId = removingHouseholdId,
        onDismissAddDialog = { showAddDialog = false },
        onDismissEditMember = { editingMemberEmail = null },
        onDismissDeleteMember = { deletingMemberEmail = null },
        onDismissLinkHousehold = { showLinkHouseholdDialog = false },
        onDismissCreateHousehold = { showCreateHouseholdDialog = false },
        onDismissRenameHousehold = { renamingHouseholdId = null },
        onDismissRemoveHousehold = { removingHouseholdId = null },
        onPickDriveSpreadsheet = onPickDriveSpreadsheet,
        drivePickerResult = drivePickerResult,
        onConsumeDrivePickerResult = onConsumeDrivePickerResult,
        viewModel = viewModel
    )

    SettingsSheetsAndSystemDialogs(
        uiState = uiState,
        pendingCount = pendingCount,
        showSignOutDialog = showSignOutDialog,
        showTabsCustomizationSheet = showTabsCustomizationSheet,
        showSectionsCustomizationSheet = showSectionsCustomizationSheet,
        showNotificationDisclosureDialog = showNotificationDisclosureDialog,
        resetConfirmationStep = resetConfirmationStep,
        onDismissSignOut = { showSignOutDialog = false },
        onConfirmSignOut = {
            showSignOutDialog = false
            onSignOut()
        },
        onDismissTabsSheet = { showTabsCustomizationSheet = false },
        onDismissSectionsSheet = { showSectionsCustomizationSheet = false },
        onDismissNotificationDisclosure = { showNotificationDisclosureDialog = false },
        onOpenPrivacyPolicy = openPrivacyPolicy,
        onOpenNotificationAccessSettings = openNotificationAccessSettings,
        onResetStepChanged = { resetConfirmationStep = it },
        onConfirmReset = {
            resetConfirmationStep = 0
            viewModel.resetAllData()
        },
        viewModel = viewModel
    )

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.loadMembers() },
        modifier = Modifier.fillMaxSize()
    ) {
        ConfiguracionSettingsList(
            uiState = uiState,
            pendingCount = pendingCount,
            spreadsheetId = spreadsheetId,
            isBankNotificationsAvailable = isBankNotificationsAvailable,
            hasNotificationAccess = hasNotificationAccess,
            onRenameHousehold = { renamingHouseholdId = it },
            onRemoveHousehold = { removingHouseholdId = it },
            onLinkHouseholdClick = { showLinkHouseholdDialog = true },
            onCreateHouseholdClick = { showCreateHouseholdDialog = true },
            onCustomizeTabsClick = { showTabsCustomizationSheet = true },
            onCustomizeSectionsClick = { showSectionsCustomizationSheet = true },
            onManageOrEnableNotifClick = {
                if (hasNotificationAccess) {
                    openNotificationAccessSettings()
                } else {
                    showNotificationDisclosureDialog = true
                }
            },
            onEditMember = { editingMemberEmail = it },
            onDeleteMember = { deletingMemberEmail = it },
            onAddMemberClick = { showAddDialog = true },
            onOpenSpreadsheet = onOpenSpreadsheet,
            onCopyLink = copySpreadsheetLink,
            onOpenPrivacyPolicy = openPrivacyPolicy,
            onSignOutClick = { showSignOutDialog = true },
            onResetClick = { resetConfirmationStep = 1 },
            viewModel = viewModel
        )
    }
}

@Composable
private fun NotificationAccessObserver(
    isAvailable: Boolean,
    hasAccess: Boolean,
    onAccessChanged: (Boolean) -> Unit,
    onOptInEnabled: () -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val currentHasAccess by rememberUpdatedState(hasAccess)
    val currentOnAccessChanged by rememberUpdatedState(onAccessChanged)
    val currentOnOptInEnabled by rememberUpdatedState(onOptInEnabled)

    LaunchedEffect(isAvailable, appContext) {
        currentOnAccessChanged(
            if (isAvailable) {
                withContext(ioDispatcher) {
                    BankNotificationAccessHelper.isNotificationAccessEnabled(appContext)
                }
            } else {
                false
            }
        )
    }

    if (isAvailable) {
        DisposableEffect(lifecycleOwner, appContext) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    coroutineScope.launch {
                        val nowEnabled = withContext(ioDispatcher) {
                            BankNotificationAccessHelper.isNotificationAccessEnabled(appContext)
                        }
                        if (!currentHasAccess && nowEnabled) {
                            currentOnOptInEnabled()
                        }
                        currentOnAccessChanged(nowEnabled)
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
}

@Composable
private fun MemberAndHouseholdDialogs(
    uiState: ConfiguracionUiState,
    showAddDialog: Boolean,
    editingMemberEmail: String?,
    deletingMemberEmail: String?,
    showLinkHouseholdDialog: Boolean,
    showCreateHouseholdDialog: Boolean,
    renamingHouseholdId: String?,
    removingHouseholdId: String?,
    onDismissAddDialog: () -> Unit,
    onDismissEditMember: () -> Unit,
    onDismissDeleteMember: () -> Unit,
    onDismissLinkHousehold: () -> Unit,
    onDismissCreateHousehold: () -> Unit,
    onDismissRenameHousehold: () -> Unit,
    onDismissRemoveHousehold: () -> Unit,
    onPickDriveSpreadsheet: (preselectedFileId: String?) -> Long?,
    drivePickerResult: DrivePickerResult?,
    onConsumeDrivePickerResult: (Long) -> Unit,
    viewModel: ConfiguracionViewModel
) {
    if (showAddDialog) {
        MemberEditorDialog(
            title = stringResource(R.string.settings_add_member),
            initialName = "",
            initialEmail = "",
            existingEmails = uiState.integrantes.map { it.email },
            isEditing = false,
            onDismiss = onDismissAddDialog,
            onConfirm = { nombre, email ->
                viewModel.addMember(email = email, nombre = nombre)
                onDismissAddDialog()
            }
        )
    }

    uiState.integrantes.firstOrNull { it.email.equals(editingMemberEmail, ignoreCase = true) }
        ?.let { member ->
            MemberEditorDialog(
                title = stringResource(R.string.settings_edit_member),
                initialName = member.nombre,
                initialEmail = member.email,
                existingEmails = uiState.integrantes
                    .filterNot { it.email.equals(member.email, ignoreCase = true) }
                    .map { it.email },
                isEditing = true,
                onDismiss = onDismissEditMember,
                onConfirm = { newNombre, newEmail ->
                    viewModel.updateMember(
                        originalEmail = member.email,
                        newEmail = newEmail,
                        newNombre = newNombre
                    )
                    onDismissEditMember()
                }
            )
        }

    uiState.integrantes.firstOrNull { it.email.equals(deletingMemberEmail, ignoreCase = true) }
        ?.let { member ->
            DeleteMemberConfirmDialog(
                member = member,
                onDismiss = onDismissDeleteMember,
                onConfirm = {
                    viewModel.removeMember(member.email)
                    onDismissDeleteMember()
                }
            )
        }

    if (showLinkHouseholdDialog) {
        LinkHouseholdDialog(
            onDismiss = onDismissLinkHousehold,
            onPickDriveSpreadsheet = onPickDriveSpreadsheet,
            drivePickerResult = drivePickerResult,
            onConsumeDrivePickerResult = onConsumeDrivePickerResult,
            onConfirm = { nombre, pickedSpreadsheetId ->
                onDismissLinkHousehold()
                viewModel.linkNewHousehold(name = nombre, spreadsheetId = pickedSpreadsheetId)
            }
        )
    }

    if (showCreateHouseholdDialog) {
        CreateHouseholdDialog(
            onDismiss = onDismissCreateHousehold,
            onConfirm = { nombre ->
                onDismissCreateHousehold()
                viewModel.createNewHousehold(name = nombre)
            }
        )
    }

    uiState.savedHouseholds.firstOrNull { it.spreadsheetId == renamingHouseholdId }?.let { house ->
        RenameHouseholdDialog(
            initialName = house.nombre,
            onDismiss = onDismissRenameHousehold,
            onConfirm = { newName ->
                viewModel.renameHousehold(house.spreadsheetId, newName)
                onDismissRenameHousehold()
            }
        )
    }

    uiState.savedHouseholds.firstOrNull { it.spreadsheetId == removingHouseholdId }?.let { house ->
        RemoveHouseholdConfirmDialog(
            householdName = house.nombre,
            onDismiss = onDismissRemoveHousehold,
            onConfirm = {
                viewModel.removeSavedHousehold(house.spreadsheetId)
                onDismissRemoveHousehold()
            }
        )
    }
}

@Composable
private fun SettingsSheetsAndSystemDialogs(
    uiState: ConfiguracionUiState,
    pendingCount: Int,
    showSignOutDialog: Boolean,
    showTabsCustomizationSheet: Boolean,
    showSectionsCustomizationSheet: Boolean,
    showNotificationDisclosureDialog: Boolean,
    resetConfirmationStep: Int,
    onDismissSignOut: () -> Unit,
    onConfirmSignOut: () -> Unit,
    onDismissTabsSheet: () -> Unit,
    onDismissSectionsSheet: () -> Unit,
    onDismissNotificationDisclosure: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onResetStepChanged: (Int) -> Unit,
    onConfirmReset: () -> Unit,
    viewModel: ConfiguracionViewModel
) {
    if (showSignOutDialog) {
        SignOutConfirmDialog(
            pendingCount = pendingCount,
            onDismiss = onDismissSignOut,
            onConfirm = onConfirmSignOut
        )
    }

    if (showTabsCustomizationSheet) {
        TabsCustomizationSheet(
            layoutConfig = uiState.layoutConfig,
            onStartTabSelected = viewModel::onStartTabSelected,
            onToggleTabInBar = viewModel::onToggleTabInBar,
            onMoveTab = viewModel::onMoveTab,
            onDismiss = onDismissTabsSheet
        )
    }

    if (showSectionsCustomizationSheet) {
        SectionsCustomizationSheet(
            layoutConfig = uiState.layoutConfig,
            onMoveResumen = viewModel::onMoveResumenSection,
            onToggleResumen = viewModel::onToggleResumenSection,
            onMoveSaldos = viewModel::onMoveSaldosSection,
            onToggleSaldos = viewModel::onToggleSaldosSection,
            onMovePresupuesto = viewModel::onMovePresupuestoSection,
            onTogglePresupuesto = viewModel::onTogglePresupuestoSection,
            onMoveBalancePersonal = viewModel::onMoveBalancePersonalSection,
            onToggleBalancePersonal = viewModel::onToggleBalancePersonalSection,
            onDismiss = onDismissSectionsSheet
        )
    }

    if (uiState.archiveState.isOpen) {
        ArchiveHistorySheet(
            state = uiState.archiveState,
            onSelectCutoffYear = viewModel::onSelectArchiveCutoffYear,
            onConfirmArchive = viewModel::confirmArchiveHistory,
            onRetryAnalyze = viewModel::openArchiveHistory,
            onDismiss = viewModel::dismissArchiveHistory
        )
    }

    if (showNotificationDisclosureDialog) {
        NotificationDisclosureDialog(
            onOpenPrivacyPolicy = onOpenPrivacyPolicy,
            onDismiss = onDismissNotificationDisclosure,
            onContinue = {
                onDismissNotificationDisclosure()
                onOpenNotificationAccessSettings()
            }
        )
    }

    if (resetConfirmationStep > 0) {
        ResetAllDataConfirmDialog(
            step = resetConfirmationStep,
            onAdvanceToStep2 = { onResetStepChanged(2) },
            onConfirmReset = onConfirmReset,
            onDismiss = { onResetStepChanged(0) }
        )
    }
}

@Composable
private fun ConfiguracionSettingsList(
    uiState: ConfiguracionUiState,
    pendingCount: Int,
    spreadsheetId: String?,
    isBankNotificationsAvailable: Boolean,
    hasNotificationAccess: Boolean,
    onRenameHousehold: (String) -> Unit,
    onRemoveHousehold: (String) -> Unit,
    onLinkHouseholdClick: () -> Unit,
    onCreateHouseholdClick: () -> Unit,
    onCustomizeTabsClick: () -> Unit,
    onCustomizeSectionsClick: () -> Unit,
    onManageOrEnableNotifClick: () -> Unit,
    onEditMember: (String) -> Unit,
    onDeleteMember: (String) -> Unit,
    onAddMemberClick: () -> Unit,
    onOpenSpreadsheet: (String) -> Unit,
    onCopyLink: (String) -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onSignOutClick: () -> Unit,
    onResetClick: () -> Unit,
    viewModel: ConfiguracionViewModel
) {
    val savingConfigA11y = stringResource(R.string.settings_saving_config_a11y)

    AdaptiveContentContainer(maxWidth = 840.dp) {
        val bottomNavInset = LocalBottomNavigationInsetPadding.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + bottomNavInset
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "settings_households", contentType = "settings_card") {
                HouseholdSourcesCard(
                    households = uiState.savedHouseholds,
                    activeSpreadsheetId = uiState.activeSpreadsheetId
                        .ifBlank { spreadsheetId.orEmpty() },
                    pendingCount = pendingCount,
                    isBusy = uiState.isSaving,
                    onSelectHousehold = viewModel::switchHousehold,
                    onRenameHousehold = { onRenameHousehold(it.spreadsheetId) },
                    onRemoveHousehold = { onRemoveHousehold(it.spreadsheetId) },
                    onLinkHouseholdClick = onLinkHouseholdClick,
                    onCreateHouseholdClick = onCreateHouseholdClick
                )
            }

            item(key = "settings_appearance", contentType = "settings_card") {
                AppearanceAndThemeCard(
                    themeMode = uiState.themeMode,
                    selectedTheme = uiState.appTheme,
                    onThemeModeSelected = viewModel::onThemeModeSelected,
                    onThemeSelected = viewModel::onAppThemeSelected
                )
            }

            item(key = "settings_layout", contentType = "settings_card") {
                LayoutCustomizationCard(
                    layoutConfig = uiState.layoutConfig,
                    onCustomizeTabsClick = onCustomizeTabsClick,
                    onCustomizeSectionsClick = onCustomizeSectionsClick,
                    onResetClick = viewModel::onResetLayoutConfig
                )
            }

            if (isBankNotificationsAvailable) {
                item(key = "settings_bank_notifications", contentType = "settings_card") {
                    BankNotificationsSettingsCard(
                        hasNotificationAccess = hasNotificationAccess,
                        enabledBankIds = uiState.enabledBankIds,
                        onManageOrEnableClick = onManageOrEnableNotifClick,
                        onBankToggled = viewModel::onBankNotificationToggled
                    )
                }
            }

            item(key = "settings_members_header", contentType = "settings_header") {
                HouseholdMembersHeader(memberCount = uiState.integrantes.size)
            }

            if (uiState.isSaving) {
                item(key = "settings_saving_progress", contentType = "settings_progress") {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = savingConfigA11y }
                    )
                }
            }

            uiState.errorMessage?.let { error ->
                item(key = "settings_error_banner", contentType = "settings_error") {
                    ErrorBannerCard(message = error)
                }
            }

            if (uiState.integrantes.isEmpty() && !uiState.isLoading) {
                item(key = "settings_members_empty", contentType = "settings_empty") {
                    Text(
                        text = stringResource(R.string.settings_members_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (uiState.integrantes.isNotEmpty()) {
                item(key = "settings_members_card", contentType = "settings_card") {
                    HouseholdMembersListCard(
                        integrantes = uiState.integrantes,
                        currentUserEmail = uiState.currentUserEmail,
                        canRemoveMembers = uiState.canRemoveMembers,
                        isSaving = uiState.isSaving,
                        onEditMember = onEditMember,
                        onDeleteMember = onDeleteMember
                    )
                }
            }

            item(key = "settings_add_member_button", contentType = "settings_action") {
                AddMemberActionButton(
                    canAddMoreMembers = uiState.canAddMoreMembers,
                    isLoading = uiState.isLoading,
                    isSaving = uiState.isSaving,
                    onAddClick = onAddMemberClick
                )
            }

            item(key = "settings_account_card", contentType = "settings_card") {
                AccountAndPrivacyCard(
                    currentUserEmail = uiState.currentUserEmail,
                    spreadsheetId = spreadsheetId,
                    analyticsEnabled = uiState.analyticsEnabled,
                    isSaving = uiState.isSaving,
                    onOpenSpreadsheet = onOpenSpreadsheet,
                    onCopyLink = onCopyLink,
                    onAnalyticsEnabledChanged = viewModel::onAnalyticsEnabledChanged,
                    onOpenPrivacyPolicy = onOpenPrivacyPolicy,
                    onSignOutClick = onSignOutClick
                )
            }

            if (!spreadsheetId.isNullOrBlank()) {
                item(key = "archive_maintenance", contentType = "archive_maintenance") {
                    ArchiveMaintenanceCard(
                        hasSpreadsheet = true,
                        pendingCount = pendingCount,
                        isBusy = uiState.isLoading ||
                            uiState.isSaving ||
                            uiState.archiveState.isAnalyzing ||
                            uiState.archiveState.isArchiving,
                        onOpenArchive = viewModel::openArchiveHistory
                    )
                }
            }

            item(key = "settings_reset_card", contentType = "settings_danger_card") {
                DangerResetDataCard(
                    enabled = !uiState.isLoading && !uiState.isSaving,
                    onResetClick = onResetClick
                )
            }

            item(key = "settings_bottom_spacer", contentType = "spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
