package cl.cuadracasa.app.ui.settings

import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.notifications.BankNotificationAccessHelper
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.SupportedBank
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.SignOutConfirmDialog
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import kotlinx.coroutines.launch

@Composable
fun ConfiguracionScreen(
    pendingCount: Int,
    spreadsheetId: String? = null,
    onOpenSpreadsheet: (String) -> Unit = {},
    onShowSnackbar: (String) -> Unit,
    onPickDriveSpreadsheet: (
        preselectedFileId: String?,
        onPicked: (spreadsheetId: String) -> Unit
    ) -> Unit = { _, _ -> },
    onSignOut: () -> Unit,
    onResetAllDataCompleted: () -> Unit,
    viewModel: ConfiguracionViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val isBankNotificationsAvailable = remember(context) {
        BankNotificationAccessHelper.isListenerServiceRegistered(context)
    }
    var hasNotificationAccess by remember {
        mutableStateOf(
            isBankNotificationsAvailable &&
                BankNotificationAccessHelper.isNotificationAccessEnabled(context)
        )
    }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingMemberEmail by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingMemberEmail by rememberSaveable { mutableStateOf<String?>(null) }
    var showLinkHouseholdDialog by rememberSaveable { mutableStateOf(false) }
    var showCreateHouseholdDialog by rememberSaveable { mutableStateOf(false) }
    var renamingHouseholdId by rememberSaveable { mutableStateOf<String?>(null) }
    var removingHouseholdId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingMember = editingMemberEmail?.let { email ->
        uiState.integrantes.firstOrNull { it.email.equals(email, ignoreCase = true) }
    }
    val deletingMember = deletingMemberEmail?.let { email ->
        uiState.integrantes.firstOrNull { it.email.equals(email, ignoreCase = true) }
    }
    val renamingHousehold = renamingHouseholdId?.let { id ->
        uiState.savedHouseholds.firstOrNull { it.spreadsheetId == id }
    }
    val removingHousehold = removingHouseholdId?.let { id ->
        uiState.savedHouseholds.firstOrNull { it.spreadsheetId == id }
    }
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }
    var showNotificationDisclosureDialog by rememberSaveable { mutableStateOf(false) }
    var showTabsCustomizationSheet by rememberSaveable { mutableStateOf(false) }
    var showSectionsCustomizationSheet by rememberSaveable { mutableStateOf(false) }
    var resetConfirmationStep by rememberSaveable { mutableIntStateOf(0) }

    val openPrivacyErrorMsg = stringResource(R.string.settings_open_privacy_error)
    val openNotifErrorMsg = stringResource(R.string.settings_open_notifications_error)
    val clipLabelLink = stringResource(R.string.settings_clip_label_link)
    val linkCopiedMsg = stringResource(R.string.settings_link_copied)
    val savingConfigA11y = stringResource(R.string.settings_saving_config_a11y)
    val savingMemberA11y = stringResource(R.string.expense_saving_member_a11y)

    val openPrivacyPolicy: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Constants.PRIVACY_POLICY_URL.toUri())
            )
        }.onFailure {
            onShowSnackbar(openPrivacyErrorMsg)
        }
    }
    val openNotificationAccessSettings: () -> Unit = {
        runCatching {
            context.startActivity(
                BankNotificationAccessHelper.createNotificationAccessSettingsIntent()
            )
        }.onFailure {
            onShowSnackbar(openNotifErrorMsg)
        }
    }

    if (isBankNotificationsAvailable) {
        DisposableEffect(lifecycleOwner, context) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val nowEnabled =
                        BankNotificationAccessHelper.isNotificationAccessEnabled(context)
                    if (!hasNotificationAccess && nowEnabled) {
                        viewModel.onNotificationsOptInEnabled()
                    }
                    hasNotificationAccess = nowEnabled
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadMembers(force = false)
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
    }

    if (showAddDialog) {
        MemberEditorDialog(
            title = stringResource(R.string.settings_add_member),
            initialName = "",
            initialEmail = "",
            existingEmails = uiState.integrantes.map { it.email },
            isEditing = false,
            onDismiss = { showAddDialog = false },
            onConfirm = { nombre, email ->
                viewModel.addMember(
                    email = email,
                    nombre = nombre
                )
                showAddDialog = false
            }
        )
    }

    editingMember?.let { member ->
        MemberEditorDialog(
            title = stringResource(R.string.settings_edit_member),
            initialName = member.nombre,
            initialEmail = member.email,
            existingEmails = uiState.integrantes
                .filterNot { it.email.equals(member.email, ignoreCase = true) }
                .map { it.email },
            isEditing = true,
            onDismiss = { editingMemberEmail = null },
            onConfirm = { newNombre, newEmail ->
                viewModel.updateMember(
                    originalEmail = member.email,
                    newEmail = newEmail,
                    newNombre = newNombre
                )
                editingMemberEmail = null
            }
        )
    }

    deletingMember?.let { member ->
        AlertDialog(
            onDismissRequest = { deletingMemberEmail = null },
            title = { Text(stringResource(R.string.settings_delete_member_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(
                            R.string.settings_delete_member_message,
                            member.displayName,
                            member.email
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeMember(member.email)
                        deletingMemberEmail = null
                    }
                ) {
                    Text(
                        stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMemberEmail = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    if (showLinkHouseholdDialog) {
        LinkHouseholdDialog(
            onDismiss = { showLinkHouseholdDialog = false },
            onPickDriveSpreadsheet = onPickDriveSpreadsheet,
            onConfirm = { nombre, pickedSpreadsheetId ->
                showLinkHouseholdDialog = false
                viewModel.linkNewHousehold(
                    name = nombre,
                    spreadsheetId = pickedSpreadsheetId
                )
            }
        )
    }

    if (showCreateHouseholdDialog) {
        CreateHouseholdDialog(
            onDismiss = { showCreateHouseholdDialog = false },
            onConfirm = { nombre ->
                showCreateHouseholdDialog = false
                viewModel.createNewHousehold(name = nombre)
            }
        )
    }

    renamingHousehold?.let { house ->
        RenameHouseholdDialog(
            initialName = house.nombre,
            onDismiss = { renamingHouseholdId = null },
            onConfirm = { newName ->
                viewModel.renameHousehold(house.spreadsheetId, newName)
                renamingHouseholdId = null
            }
        )
    }

    removingHousehold?.let { house ->
        AlertDialog(
            onDismissRequest = { removingHouseholdId = null },
            title = { Text(stringResource(R.string.settings_remove_household_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(R.string.settings_remove_household_message, house.nombre)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeSavedHousehold(house.spreadsheetId)
                        removingHouseholdId = null
                    }
                ) {
                    Text(
                        stringResource(R.string.settings_remove_action),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { removingHouseholdId = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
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

    if (showTabsCustomizationSheet) {
        TabsCustomizationSheet(
            layoutConfig = uiState.layoutConfig,
            onStartTabSelected = viewModel::onStartTabSelected,
            onToggleTabInBar = viewModel::onToggleTabInBar,
            onMoveTab = viewModel::onMoveTab,
            onDismiss = { showTabsCustomizationSheet = false }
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
            onDismiss = { showSectionsCustomizationSheet = false }
        )
    }

    if (uiState.archiveState.isOpen) {
        ArchiveHistorySheet(
            state = uiState.archiveState,
            onSelectCutoffYear = viewModel::onSelectArchiveCutoffYear,
            onConfirmArchive = {
                viewModel.confirmArchiveHistory(
                    onCompleted = { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
                )
            },
            onRetryAnalyze = viewModel::openArchiveHistory,
            onDismiss = viewModel::dismissArchiveHistory
        )
    }

    if (showNotificationDisclosureDialog) {
        val supportedBankNames = remember {
            SupportedBank.entries.joinToString(", ") { it.displayName }
        }
        AlertDialog(
            onDismissRequest = { showNotificationDisclosureDialog = false },
            title = { Text(stringResource(R.string.settings_notif_disclosure_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_notif_disclosure_bullet_local),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_notif_disclosure_bullet_banks,
                            supportedBankNames
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.settings_notif_disclosure_bullet_off),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.settings_notif_disclosure_retention),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = openPrivacyPolicy,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.settings_notif_disclosure_privacy))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNotificationDisclosureDialog = false
                        openNotificationAccessSettings()
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.settings_notif_disclosure_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showNotificationDisclosureDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.settings_notif_disclosure_later))
                }
            }
        )
    }

    if (resetConfirmationStep == 1) {
        AlertDialog(
            onDismissRequest = { resetConfirmationStep = 0 },
            title = { Text(stringResource(R.string.settings_reset_step1_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.settings_reset_step1_message))
                }
            },
            confirmButton = {
                TextButton(onClick = { resetConfirmationStep = 2 }) {
                    Text(
                        stringResource(R.string.settings_reset_continue),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { resetConfirmationStep = 0 }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    if (resetConfirmationStep == 2) {
        AlertDialog(
            onDismissRequest = { resetConfirmationStep = 0 },
            title = { Text(stringResource(R.string.settings_reset_step2_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.settings_reset_step2_message))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        resetConfirmationStep = 0
                        viewModel.resetAllData(onResetCompleted = onResetAllDataCompleted)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.settings_reset_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { resetConfirmationStep = 0 }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.loadMembers() },
        modifier = Modifier.fillMaxSize()
    ) {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Sección 0: Casas y origen de datos (Google Sheets)
                item {
                    HouseholdSourcesCard(
                        households = uiState.savedHouseholds,
                        activeSpreadsheetId = uiState.activeSpreadsheetId
                            .ifBlank { spreadsheetId.orEmpty() },
                        pendingCount = pendingCount,
                        isBusy = uiState.isSaving,
                        onSelectHousehold = viewModel::switchHousehold,
                        onRenameHousehold = { renamingHouseholdId = it.spreadsheetId },
                        onRemoveHousehold = { removingHouseholdId = it.spreadsheetId },
                        onLinkHouseholdClick = { showLinkHouseholdDialog = true },
                        onCreateHouseholdClick = { showCreateHouseholdDialog = true }
                    )
                }

                // Sección 1: Tema (Claro / Oscuro / Sistema) + Dynamic Color en Android 12+
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_appearance_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = stringResource(R.string.settings_appearance_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                ThemeMode.entries.forEachIndexed { index, mode ->
                                    val icon = when (mode) {
                                        ThemeMode.SYSTEM -> CuadraCasaIcons.BrightnessAuto
                                        ThemeMode.LIGHT -> CuadraCasaIcons.LightMode
                                        ThemeMode.DARK -> CuadraCasaIcons.DarkMode
                                    }
                                    SegmentedButton(
                                        selected = uiState.themeMode == mode,
                                        onClick = { viewModel.onThemeModeSelected(mode) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = ThemeMode.entries.size
                                        ),
                                        icon = {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    ) {
                                        Text(
                                            text = mode.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                HorizontalDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.small)
                                        .toggleable(
                                            value = uiState.dynamicColor,
                                            role = Role.Switch,
                                            onValueChange = viewModel::onDynamicColorChanged
                                        )
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.settings_dynamic_color_title
                                            ),
                                            style = MaterialTheme.typography.bodyLarge
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.settings_dynamic_color_subtitle
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = uiState.dynamicColor,
                                        onCheckedChange = null,
                                        modifier = Modifier.clearAndSetSemantics {}
                                    )
                                }
                            }
                        }
                    }
                }

                // Sección 1a: Personalización de pestañas, pantalla inicial y orden de bloques
                item {
                    LayoutCustomizationCard(
                        layoutConfig = uiState.layoutConfig,
                        onCustomizeTabsClick = { showTabsCustomizationSheet = true },
                        onCustomizeSectionsClick = { showSectionsCustomizationSheet = true },
                        onResetClick = viewModel::onResetLayoutConfig
                    )
                }

                // Sección 1b: Detección local de compras bancarias (visible solo si el servicio
                // está declarado en AndroidManifest.xml)
                if (isBankNotificationsAvailable) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.bank_notification_listener_label
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Text(
                                    text = stringResource(R.string.settings_bank_notif_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val stackNotifStatus = LocalDensity.current.fontScale >= 1.35f
                                val notifStatusText = if (hasNotificationAccess) {
                                    stringResource(R.string.settings_bank_notif_status_active)
                                } else {
                                    stringResource(R.string.settings_bank_notif_status_disabled)
                                }
                                val notifStatusColor = if (hasNotificationAccess) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                if (stackNotifStatus) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.settings_bank_notif_permission_label
                                            ),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = notifStatusText,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = notifStatusColor
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.settings_bank_notif_permission_label
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = notifStatusText,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = notifStatusColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (hasNotificationAccess) {
                                            openNotificationAccessSettings()
                                        } else {
                                            showNotificationDisclosureDialog = true
                                        }
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Notifications,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text(
                                        text = if (hasNotificationAccess) {
                                            stringResource(R.string.settings_bank_notif_manage)
                                        } else {
                                            stringResource(R.string.settings_bank_notif_enable)
                                        },
                                        textAlign = TextAlign.Center
                                    )
                                }
                                HorizontalDivider()
                                Text(
                                    text = stringResource(
                                        R.string.settings_bank_notif_banks_label
                                    ),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SupportedBank.entries.forEach { bank ->
                                        val selected = bank.id in uiState.enabledBankIds
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                viewModel.onBankNotificationToggled(bank.id)
                                            },
                                            leadingIcon = if (selected) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            label = { Text(bank.displayName) }
                                        )
                                    }
                                }
                                if (uiState.enabledBankIds.isNotEmpty() &&
                                    !hasNotificationAccess
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.settings_bank_notif_hint_permission
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else if (hasNotificationAccess &&
                                    uiState.enabledBankIds.isEmpty()
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.settings_bank_notif_hint_banks
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                // Sección 2: Integrantes del hogar (agrupados en una sola superficie tonal)
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.settings_members_title),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_members_count,
                                uiState.integrantes.size,
                                Constants.MAX_HOUSEHOLD_MEMBERS
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uiState.isSaving) {
                    item {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = savingConfigA11y
                                }
                        )
                    }
                }

                uiState.errorMessage?.let { error ->
                    item { ErrorBannerCard(message = error) }
                }

                if (uiState.integrantes.isEmpty() && !uiState.isLoading) {
                    item {
                        Text(
                            text = stringResource(R.string.settings_members_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (uiState.integrantes.isNotEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                uiState.integrantes.forEachIndexed { index, member ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                    }
                                    val isCurrentUser = member.email.equals(
                                        uiState.currentUserEmail,
                                        ignoreCase = true
                                    )
                                    MemberRow(
                                        member = member,
                                        isCurrentUser = isCurrentUser,
                                        canDelete = uiState.canRemoveMembers,
                                        enabled = !uiState.isSaving,
                                        onEditClick = { editingMemberEmail = member.email },
                                        onDeleteClick = { deletingMemberEmail = member.email }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = { showAddDialog = true },
                        enabled = uiState.canAddMoreMembers &&
                            !uiState.isLoading &&
                            !uiState.isSaving,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(18.dp)
                                    .semantics {
                                        contentDescription = savingMemberA11y
                                    },
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = CuadraCasaIcons.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                if (uiState.canAddMoreMembers) {
                                    stringResource(R.string.settings_add_member)
                                } else {
                                    stringResource(
                                        R.string.settings_members_limit_reached,
                                        Constants.MAX_HOUSEHOLD_MEMBERS
                                    )
                                }
                            )
                        }
                    }
                }

                // Sección 3: Cuenta y cierre de sesión
                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_account_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            if (uiState.currentUserEmail.isNotBlank()) {
                                Text(
                                    text = stringResource(
                                        R.string.settings_active_session,
                                        uiState.currentUserEmail
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!spreadsheetId.isNullOrBlank()) {
                                val stackSheetButtons = LocalDensity.current.fontScale >= 1.35f
                                val openSheetsBtn: @Composable (Modifier) -> Unit = { mod ->
                                    OutlinedButton(
                                        onClick = { onOpenSpreadsheet(spreadsheetId) },
                                        shape = MaterialTheme.shapes.medium,
                                        contentPadding = PaddingValues(
                                            horizontal = 10.dp,
                                            vertical = 8.dp
                                        ),
                                        modifier = mod.heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = CuadraCasaIcons.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            text = stringResource(
                                                R.string.settings_open_sheets_short
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                val copyLinkBtn: @Composable (Modifier) -> Unit = { mod ->
                                    OutlinedButton(
                                        onClick = {
                                            val url = ValidationUtils.canonicalSpreadsheetUrl(
                                                spreadsheetId
                                            )
                                            coroutineScope.launch {
                                                clipboard.setClipEntry(
                                                    ClipEntry(
                                                        ClipData.newPlainText(
                                                            clipLabelLink,
                                                            url
                                                        )
                                                    )
                                                )
                                                onShowSnackbar(linkCopiedMsg)
                                            }
                                        },
                                        shape = MaterialTheme.shapes.medium,
                                        contentPadding = PaddingValues(
                                            horizontal = 10.dp,
                                            vertical = 8.dp
                                        ),
                                        modifier = mod.heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = CuadraCasaIcons.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            text = stringResource(R.string.settings_copy_link),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (stackSheetButtons) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        openSheetsBtn(Modifier.fillMaxWidth())
                                        copyLinkBtn(Modifier.fillMaxWidth())
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        openSheetsBtn(Modifier.weight(1f))
                                        copyLinkBtn(Modifier.weight(1f))
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .toggleable(
                                        value = uiState.analyticsEnabled,
                                        role = Role.Switch,
                                        onValueChange = viewModel::onAnalyticsEnabledChanged
                                    )
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_analytics_title),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_analytics_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = uiState.analyticsEnabled,
                                    onCheckedChange = null,
                                    modifier = Modifier.clearAndSetSemantics {}
                                )
                            }
                            OutlinedButton(
                                onClick = openPrivacyPolicy,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = CuadraCasaIcons.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.onboarding_login_privacy_policy))
                            }
                            OutlinedButton(
                                onClick = { showSignOutDialog = true },
                                enabled = !uiState.isSaving,
                                shape = MaterialTheme.shapes.medium,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.common_sign_out))
                            }
                        }
                    }
                }

                // Mantenimiento e historial (solo con planilla vinculada)
                if (!spreadsheetId.isNullOrBlank()) {
                    item(
                        key = "archive_maintenance",
                        contentType = "archive_maintenance"
                    ) {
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

                // Sección 4: Borrar todos los datos y partir de 0
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_reset_card_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = stringResource(R.string.settings_reset_card_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Button(
                                onClick = { resetConfirmationStep = 1 },
                                enabled = !uiState.isLoading && !uiState.isSaving,
                                shape = MaterialTheme.shapes.medium,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = CuadraCasaIcons.DeleteForever,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.settings_reset_card_button))
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun MemberRow(
    member: Integrante,
    isCurrentUser: Boolean,
    canDelete: Boolean,
    enabled: Boolean,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (isCurrentUser) {
                    stringResource(R.string.settings_member_you, member.displayName)
                } else {
                    member.displayName
                },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = member.email,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onEditClick, enabled = enabled) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = stringResource(
                    R.string.movimiento_card_action_edit,
                    member.displayName
                )
            )
        }
        if (canDelete) {
            IconButton(onClick = onDeleteClick, enabled = enabled) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(
                        R.string.movimiento_card_action_delete,
                        member.displayName
                    ),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
