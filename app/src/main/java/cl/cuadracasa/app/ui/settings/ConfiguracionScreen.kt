package cl.cuadracasa.app.ui.settings

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.notifications.BankNotificationAccessHelper
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.SupportedBank
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.SignOutConfirmDialog
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ConfiguracionScreen(
    pendingCount: Int,
    spreadsheetId: String? = null,
    onOpenSpreadsheet: (String) -> Unit = {},
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    onSignOut: () -> Unit,
    onResetAllDataCompleted: () -> Unit,
    viewModel: ConfiguracionViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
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
    var showAddDialog by remember { mutableStateOf(false) }
    var editingMember by remember { mutableStateOf<Integrante?>(null) }
    var deletingMember by remember { mutableStateOf<Integrante?>(null) }
    var showLinkHouseholdDialog by remember { mutableStateOf(false) }
    var showCreateHouseholdDialog by remember { mutableStateOf(false) }
    var renamingHousehold by remember { mutableStateOf<HogarOrigen?>(null) }
    var removingHousehold by remember { mutableStateOf<HogarOrigen?>(null) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var resetConfirmationStep by remember { mutableIntStateOf(0) }

    if (isBankNotificationsAvailable) {
        DisposableEffect(lifecycleOwner, context) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    hasNotificationAccess =
                        BankNotificationAccessHelper.isNotificationAccessEnabled(context)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadMembers(onRequireReauth, force = false)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    if (showAddDialog) {
        MemberEditorDialog(
            title = "Agregar integrante",
            initialName = "",
            initialEmail = "",
            existingEmails = uiState.integrantes.map { it.email },
            isEditing = false,
            onDismiss = { showAddDialog = false },
            onConfirm = { nombre, email ->
                viewModel.addMember(
                    email = email,
                    nombre = nombre,
                    onRequireReauth = onRequireReauth
                )
                showAddDialog = false
            }
        )
    }

    editingMember?.let { member ->
        MemberEditorDialog(
            title = "Editar integrante",
            initialName = member.nombre,
            initialEmail = member.email,
            existingEmails = uiState.integrantes
                .filterNot { it.email.equals(member.email, ignoreCase = true) }
                .map { it.email },
            isEditing = true,
            onDismiss = { editingMember = null },
            onConfirm = { newNombre, newEmail ->
                viewModel.updateMember(
                    originalEmail = member.email,
                    newEmail = newEmail,
                    newNombre = newNombre,
                    onRequireReauth = onRequireReauth
                )
                editingMember = null
            }
        )
    }

    deletingMember?.let { member ->
        AlertDialog(
            onDismissRequest = { deletingMember = null },
            title = { Text("Eliminar integrante") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "¿Seguro que deseas quitar a ${member.displayName} (${member.email}) " +
                            "del hogar? Los movimientos anteriores se conservarán en la planilla."
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeMember(member.email, onRequireReauth)
                        deletingMember = null
                    }
                ) {
                    Text("Eliminar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMember = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showLinkHouseholdDialog) {
        LinkHouseholdDialog(
            onDismiss = { showLinkHouseholdDialog = false },
            onConfirm = { nombre, url ->
                showLinkHouseholdDialog = false
                viewModel.linkNewHousehold(
                    name = nombre,
                    url = url,
                    onRequireReauth = onRequireReauth
                )
            }
        )
    }

    if (showCreateHouseholdDialog) {
        CreateHouseholdDialog(
            onDismiss = { showCreateHouseholdDialog = false },
            onConfirm = { nombre ->
                showCreateHouseholdDialog = false
                viewModel.createNewHousehold(
                    name = nombre,
                    onRequireReauth = onRequireReauth
                )
            }
        )
    }

    renamingHousehold?.let { house ->
        RenameHouseholdDialog(
            initialName = house.nombre,
            onDismiss = { renamingHousehold = null },
            onConfirm = { newName ->
                viewModel.renameHousehold(house.spreadsheetId, newName)
                renamingHousehold = null
            }
        )
    }

    removingHousehold?.let { house ->
        AlertDialog(
            onDismissRequest = { removingHousehold = null },
            title = { Text("Quitar casa de la lista") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Solo se quitará \"${house.nombre}\" de la lista en esta app. " +
                            "Tu planilla en Google Drive no se eliminará y podrás volver a " +
                            "vincularla cuando quieras."
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeSavedHousehold(house.spreadsheetId)
                        removingHousehold = null
                    }
                ) {
                    Text("Quitar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { removingHousehold = null }) {
                    Text("Cancelar")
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

    if (resetConfirmationStep == 1) {
        AlertDialog(
            onDismissRequest = { resetConfirmationStep = 0 },
            title = { Text("¿Borrar todos los datos? (1 de 2)") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Esta acción eliminará permanentemente todos los movimientos, " +
                            "presupuestos, saldos, categorías personalizadas e integrantes de " +
                            "la planilla vinculada, además de todos los datos y preferencias " +
                            "locales.\n\nNo se puede deshacer."
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { resetConfirmationStep = 2 }) {
                    Text("Continuar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { resetConfirmationStep = 0 }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (resetConfirmationStep == 2) {
        AlertDialog(
            onDismissRequest = { resetConfirmationStep = 0 },
            title = { Text("Confirmación final (2 de 2)") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "¿Estás completamente seguro? Perderás todo el historial del hogar y la " +
                            "aplicación volverá a su estado inicial para partir desde cero."
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        resetConfirmationStep = 0
                        viewModel.resetAllData(
                            onRequireReauth = onRequireReauth,
                            onResetCompleted = onResetAllDataCompleted
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Sí, borrar todo")
                }
            },
            dismissButton = {
                TextButton(onClick = { resetConfirmationStep = 0 }) {
                    Text("Cancelar")
                }
            }
        )
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.loadMembers(onRequireReauth) },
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
                        onSelectHousehold = { target ->
                            viewModel.switchHousehold(target, onRequireReauth)
                        },
                        onRenameHousehold = { renamingHousehold = it },
                        onRemoveHousehold = { removingHousehold = it },
                        onLinkHouseholdClick = { showLinkHouseholdDialog = true },
                        onCreateHouseholdClick = { showCreateHouseholdDialog = true }
                    )
                }

                // Sección 1: Tema (Claro / Oscuro / Sistema) + Dynamic Color en Android 12+
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Apariencia",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = "Elige entre tema claro, oscuro o seguir la configuración " +
                                    "del dispositivo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                ThemeMode.entries.forEachIndexed { index, mode ->
                                    val icon = when (mode) {
                                        ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                                        ThemeMode.LIGHT -> Icons.Default.LightMode
                                        ThemeMode.DARK -> Icons.Default.DarkMode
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
                                            text = "Colores dinámicos",
                                            style = MaterialTheme.typography.bodyLarge
                                        )
                                        Text(
                                            text = "Adapta la paleta de la app a tu fondo de " +
                                                "pantalla (Material You).",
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

                // Sección 1b: Detección local de compras bancarias (visible solo si el servicio
                // está declarado en AndroidManifest.xml)
                if (isBankNotificationsAvailable) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Detección de compras bancarias",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Text(
                                    text = "Lee solo notificaciones de los bancos que elijas " +
                                        "para sugerirte rellenar un gasto al abrir la app. Todo " +
                                        "se procesa localmente y nada se envía sin tu " +
                                        "confirmación.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Permiso de notificaciones",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = if (hasNotificationAccess) {
                                            "Activo"
                                        } else {
                                            "Desactivado"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (hasNotificationAccess) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                BankNotificationAccessHelper
                                                    .createNotificationAccessSettingsIntent()
                                            )
                                        }.onFailure {
                                            onShowSnackbar(
                                                "No se pudo abrir la configuración de " +
                                                    "notificaciones."
                                            )
                                        }
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.NotificationsActive,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text(
                                        if (hasNotificationAccess) {
                                            "Administrar permiso en Android"
                                        } else {
                                            "Activar acceso a notificaciones"
                                        }
                                    )
                                }
                                if (!hasNotificationAccess &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                ) {
                                    Text(
                                        text = "Si Android bloquea el interruptor por " +
                                            "instalación APK: abre Info de la app → ⋮ → " +
                                            "Permitir configuración restringida.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                HorizontalDivider()
                                Text(
                                    text = "Bancos a escuchar",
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
                                        text = "Activa el permiso arriba para empezar a " +
                                            "detectar compras.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                // Sección 2: Integrantes del hogar
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Integrantes del hogar",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = "${uiState.integrantes.size} de " +
                                "${Constants.MAX_HOUSEHOLD_MEMBERS} integrantes activos",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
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
                                    contentDescription = "Guardando configuración"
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
                            text = "No se encontraron integrantes configurados en la planilla.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    itemsIndexed(
                        items = uiState.integrantes,
                        key = { index, member -> "${index}_${member.email.lowercase()}" }
                    ) { _, member ->
                        val isCurrentUser =
                            member.email.equals(uiState.currentUserEmail, ignoreCase = true)
                        MemberCard(
                            member = member,
                            isCurrentUser = isCurrentUser,
                            canDelete = uiState.canRemoveMembers,
                            enabled = !uiState.isSaving,
                            onEditClick = { editingMember = member },
                            onDeleteClick = { deletingMember = member }
                        )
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
                                        contentDescription = "Guardando integrante"
                                    },
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                if (uiState.canAddMoreMembers) {
                                    "Agregar integrante"
                                } else {
                                    "Límite de ${Constants.MAX_HOUSEHOLD_MEMBERS} " +
                                        "integrantes alcanzado"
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
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Cuenta",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            if (uiState.currentUserEmail.isNotBlank()) {
                                Text(
                                    text = "Sesión activa: ${uiState.currentUserEmail}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!spreadsheetId.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onOpenSpreadsheet(spreadsheetId) },
                                        shape = MaterialTheme.shapes.medium,
                                        contentPadding = PaddingValues(
                                            horizontal = 10.dp,
                                            vertical = 8.dp
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            text = "Abrir Sheets",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val url = ValidationUtils.canonicalSpreadsheetUrl(
                                                spreadsheetId
                                            )
                                            clipboardManager.setText(AnnotatedString(url))
                                            onShowSnackbar("Enlace de la planilla copiado.")
                                        },
                                        shape = MaterialTheme.shapes.medium,
                                        contentPadding = PaddingValues(
                                            horizontal = 10.dp,
                                            vertical = 8.dp
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            text = "Copiar enlace",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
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
                                    imageVector = Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Cerrar sesión")
                            }
                        }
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
                                text = "Reiniciar aplicación",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = "Borra todos los datos de la planilla y del dispositivo " +
                                    "para partir de 0 con la aplicación.",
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
                                    imageVector = Icons.Default.DeleteForever,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Borrar todos los datos y partir de 0")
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
private fun MemberCard(
    member: Integrante,
    isCurrentUser: Boolean,
    canDelete: Boolean,
    enabled: Boolean,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (isCurrentUser) "${member.displayName} (Tú)" else member.displayName,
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
                    contentDescription = "Editar ${member.displayName}"
                )
            }
            if (canDelete) {
                IconButton(onClick = onDeleteClick, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Eliminar ${member.displayName}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
internal fun MemberEditorDialog(
    title: String,
    initialName: String,
    initialEmail: String,
    existingEmails: List<String>,
    isEditing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (nombre: String, email: String) -> Unit
) {
    var nameText by remember(initialName) { mutableStateOf(initialName) }
    var emailText by remember(initialEmail) { mutableStateOf(initialEmail) }

    val trimmedEmail = emailText.trim()
    val emailValid = ValidationUtils.isValidEmail(trimmedEmail)
    val isDuplicate = existingEmails.any { it.equals(trimmedEmail, ignoreCase = true) }
    val showEmailError = trimmedEmail.isNotEmpty() && (!emailValid || isDuplicate)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre") },
                    placeholder = { Text("Ej: Camila") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = emailText,
                    onValueChange = { emailText = it },
                    label = { Text("Correo electrónico") },
                    placeholder = { Text("ejemplo@correo.cl") },
                    singleLine = true,
                    isError = showEmailError,
                    supportingText = when {
                        trimmedEmail.isNotEmpty() && !emailValid -> {
                            { Text("Formato de correo inválido") }
                        }

                        isDuplicate -> {
                            { Text("Ese correo ya pertenece a otro integrante") }
                        }

                        isEditing && !trimmedEmail.equals(initialEmail, ignoreCase = true) -> {
                            {
                                Text(
                                    "Los movimientos ya registrados conservarán el correo anterior."
                                )
                            }
                        }

                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = emailValid && !isDuplicate,
                onClick = { onConfirm(nameText.trim(), trimmedEmail) }
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
private fun HouseholdSourcesCard(
    households: List<HogarOrigen>,
    activeSpreadsheetId: String,
    pendingCount: Int,
    isBusy: Boolean,
    onSelectHousehold: (HogarOrigen) -> Unit,
    onRenameHousehold: (HogarOrigen) -> Unit,
    onRemoveHousehold: (HogarOrigen) -> Unit,
    onLinkHouseholdClick: () -> Unit,
    onCreateHouseholdClick: () -> Unit
) {
    val canSwitch = !isBusy && pendingCount == 0
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Casas y origen de datos",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Cambia entre planillas de Google Sheets para llevar los gastos de cada " +
                    "casa por separado.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (pendingCount > 0) {
                val pendingText = if (pendingCount == 1) {
                    "1 movimiento pendiente"
                } else {
                    "$pendingCount movimientos pendientes"
                }
                Text(
                    text = "Tienes $pendingText. Sincroniza antes " +
                        "de cambiar o agregar otra casa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "Cambiando de casa"
                        }
                )
            }

            households.forEachIndexed { index, house ->
                val isActive = house.spreadsheetId == activeSpreadsheetId
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(
                            enabled = !isActive && canSwitch,
                            onClickLabel = "Cambiar a ${house.nombre}",
                            onClick = { onSelectHousehold(house) }
                        )
                        .semantics {
                            stateDescription = if (isActive) "Casa activa" else "Inactiva"
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (isActive) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.RadioButtonUnchecked
                        },
                        contentDescription = null,
                        tint = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = house.nombre,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isActive) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isActive) {
                                Text(
                                    text = "Activa",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(
                            text = "Planilla ${HogarOrigen.shortSpreadsheetId(
                                house.spreadsheetId
                            )}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onRenameHousehold(house) },
                        enabled = !isBusy
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Renombrar ${house.nombre}"
                        )
                    }
                    if (!isActive) {
                        IconButton(
                            onClick = { onRemoveHousehold(house) },
                            enabled = !isBusy
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Quitar ${house.nombre} de la lista",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onLinkHouseholdClick,
                    enabled = canSwitch,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AddLink,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Vincular",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onCreateHouseholdClick,
                    enabled = canSwitch,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Nueva casa",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkHouseholdDialog(
    onDismiss: () -> Unit,
    onConfirm: (nombre: String, url: String) -> Unit
) {
    var nameText by remember { mutableStateOf("") }
    var urlText by remember { mutableStateOf("") }
    val trimmedName = nameText.trim()
    val extractedId = ValidationUtils.extractSpreadsheetId(urlText)
    val showUrlError = urlText.isNotBlank() && extractedId == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vincular otra planilla") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre de la casa") },
                    placeholder = { Text("Ej: Casa playa") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("Enlace de Google Sheets") },
                    placeholder = { Text("https://docs.google.com/spreadsheets/d/...") },
                    minLines = 2,
                    maxLines = 3,
                    isError = showUrlError,
                    supportingText = when {
                        showUrlError -> {
                            { Text("No se detectó un ID válido de Google Sheets.") }
                        }

                        extractedId != null -> {
                            { Text("Planilla ${HogarOrigen.shortSpreadsheetId(extractedId)}") }
                        }

                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmedName.isNotEmpty() && extractedId != null,
                onClick = { onConfirm(trimmedName, urlText.trim()) }
            ) {
                Text("Vincular y usar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
private fun CreateHouseholdDialog(onDismiss: () -> Unit, onConfirm: (nombre: String) -> Unit) {
    var nameText by remember { mutableStateOf("") }
    val trimmedName = nameText.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Crear nueva casa") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Se creará una nueva planilla de Google Sheets en tu Drive y " +
                        "pasarás a trabajar en ella.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre de la casa") },
                    placeholder = { Text("Ej: Depto Santiago") },
                    singleLine = true,
                    supportingText = if (trimmedName.isNotEmpty()) {
                        {
                            Text(
                                "Archivo en Drive: \"${HogarOrigen.buildSpreadsheetTitle(
                                    trimmedName
                                )}\""
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmedName.isNotEmpty(),
                onClick = { onConfirm(trimmedName) }
            ) {
                Text("Crear y activar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
private fun RenameHouseholdDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (newName: String) -> Unit
) {
    var nameText by remember(initialName) { mutableStateOf(initialName) }
    val trimmedName = nameText.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renombrar casa") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre") },
                    placeholder = { Text("Ej: Casa principal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmedName.isNotEmpty(),
                onClick = { onConfirm(trimmedName) }
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
