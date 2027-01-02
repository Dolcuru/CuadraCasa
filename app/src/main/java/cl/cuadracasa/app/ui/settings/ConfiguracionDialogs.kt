package cl.cuadracasa.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.onboarding.DrivePickerResult
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact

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
    var nameText by rememberSaveable(initialName) { mutableStateOf(initialName) }
    var emailText by rememberSaveable(initialEmail) { mutableStateOf(initialEmail) }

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
                    label = { Text(stringResource(R.string.settings_member_name_label)) },
                    placeholder = {
                        Text(stringResource(R.string.settings_member_name_placeholder))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = emailText,
                    onValueChange = { emailText = it },
                    label = { Text(stringResource(R.string.dialog_manual_email_label)) },
                    placeholder = {
                        Text(stringResource(R.string.onboarding_create_member_email_placeholder))
                    },
                    singleLine = true,
                    isError = showEmailError,
                    supportingText = when {
                        trimmedEmail.isNotEmpty() && !emailValid -> {
                            {
                                Text(
                                    stringResource(R.string.onboarding_create_member_invalid_email)
                                )
                            }
                        }

                        isDuplicate -> {
                            { Text(stringResource(R.string.settings_member_duplicate_email)) }
                        }

                        isEditing && !trimmedEmail.equals(initialEmail, ignoreCase = true) -> {
                            { Text(stringResource(R.string.settings_member_email_change_note)) }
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
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
internal fun HouseholdSourcesCard(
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
    val switchingHouseA11y = stringResource(R.string.settings_households_switching_a11y)
    val stateActiveText = stringResource(R.string.settings_households_state_active)
    val stateInactiveText = stringResource(R.string.settings_households_state_inactive)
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_households_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.settings_households_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (pendingCount > 0) {
                val pendingText = pluralStringResource(
                    R.plurals.sign_out_pending_movements,
                    pendingCount,
                    pendingCount
                )
                Text(
                    text = stringResource(
                        R.string.settings_households_pending_warning,
                        pendingText
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = switchingHouseA11y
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
                        .defaultMinSize(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(
                                enabled = !isActive && canSwitch,
                                onClickLabel = stringResource(
                                    R.string.settings_households_switch_a11y,
                                    house.nombre
                                ),
                                onClick = { onSelectHousehold(house) }
                            )
                            .semantics {
                                stateDescription = if (isActive) {
                                    stateActiveText
                                } else {
                                    stateInactiveText
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isActive) {
                                Icons.Default.CheckCircle
                            } else {
                                CuadraCasaIcons.RadioButtonUnchecked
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
                                        text = stringResource(R.string.recurring_status_active),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Text(
                                text = stringResource(
                                    R.string.settings_households_sheet_id,
                                    HogarOrigen.shortSpreadsheetId(house.spreadsheetId)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val renameLabel = stringResource(
                        R.string.settings_households_rename_a11y,
                        house.nombre
                    )
                    PlainTooltipBox(tooltip = renameLabel) {
                        IconButton(
                            onClick = { onRenameHousehold(house) },
                            enabled = !isBusy
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = renameLabel
                            )
                        }
                    }
                    if (!isActive) {
                        val removeLabel = stringResource(
                            R.string.settings_households_remove_a11y,
                            house.nombre
                        )
                        PlainTooltipBox(tooltip = removeLabel) {
                            IconButton(
                                onClick = { onRemoveHousehold(house) },
                                enabled = !isBusy
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = removeLabel,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            val stackHouseholdButtons = rememberShouldStackCompact(
                fontScaleThreshold = 1.25f,
                minWidthDp = 380.dp
            )
            val linkBtn: @Composable (Modifier) -> Unit = { mod ->
                OutlinedButton(
                    onClick = onLinkHouseholdClick,
                    enabled = canSwitch,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = mod.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = CuadraCasaIcons.AddLink,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.settings_households_link_short),
                        maxLines = if (stackHouseholdButtons) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            val createBtn: @Composable (Modifier) -> Unit = { mod ->
                OutlinedButton(
                    onClick = onCreateHouseholdClick,
                    enabled = canSwitch,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = mod.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.settings_households_new_short),
                        maxLines = if (stackHouseholdButtons) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (stackHouseholdButtons) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    linkBtn(Modifier.fillMaxWidth())
                    createBtn(Modifier.fillMaxWidth())
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    linkBtn(Modifier.weight(1f))
                    createBtn(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun LinkHouseholdDialog(
    onDismiss: () -> Unit,
    onPickDriveSpreadsheet: (preselectedFileId: String?) -> Long?,
    drivePickerResult: DrivePickerResult?,
    onConsumeDrivePickerResult: (Long) -> Unit,
    onConfirm: (nombre: String, spreadsheetId: String) -> Unit
) {
    var nameText by rememberSaveable { mutableStateOf("") }
    var urlText by rememberSaveable { mutableStateOf("") }
    var authorizedSpreadsheetId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingPickerRequestId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingPickerConfirm by rememberSaveable { mutableStateOf(false) }
    val trimmedName = nameText.trim()
    val extractedId = ValidationUtils.extractSpreadsheetId(urlText)
    val isAuthorizedFromPicker = extractedId != null && extractedId == authorizedSpreadsheetId
    val showUrlError = urlText.isNotBlank() && extractedId == null

    SideEffect(drivePickerResult, pendingPickerRequestId) {
        val result = drivePickerResult ?: return@SideEffect
        if (result.requestId == pendingPickerRequestId) {
            val shouldConfirm = pendingPickerConfirm
            pendingPickerRequestId = null
            pendingPickerConfirm = false
            onConsumeDrivePickerResult(result.requestId)
            authorizedSpreadsheetId = result.spreadsheetId
            urlText = ValidationUtils.canonicalSpreadsheetUrl(result.spreadsheetId)
            if (shouldConfirm && trimmedName.isNotEmpty()) {
                onConfirm(trimmedName, result.spreadsheetId)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_link_household_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text(stringResource(R.string.onboarding_create_house_name_label)) },
                    placeholder = {
                        Text(stringResource(R.string.settings_link_household_placeholder))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        pendingPickerConfirm = false
                        pendingPickerRequestId = onPickDriveSpreadsheet(null)
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = CuadraCasaIcons.Link,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(
                            if (isAuthorizedFromPicker) {
                                R.string.settings_link_household_change
                            } else {
                                R.string.settings_link_household_pick
                            }
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = {
                        Text(stringResource(R.string.settings_link_household_url_optional))
                    },
                    placeholder = {
                        Text(stringResource(R.string.onboarding_link_url_placeholder))
                    },
                    minLines = 2,
                    maxLines = 3,
                    isError = showUrlError,
                    supportingText = when {
                        showUrlError -> {
                            { Text(stringResource(R.string.settings_link_household_invalid_id)) }
                        }

                        isAuthorizedFromPicker -> {
                            {
                                Text(
                                    stringResource(
                                        R.string.settings_link_household_authorized,
                                        HogarOrigen.shortSpreadsheetId(extractedId)
                                    )
                                )
                            }
                        }

                        extractedId != null -> {
                            {
                                Text(
                                    stringResource(
                                        R.string.settings_link_household_pending_auth,
                                        HogarOrigen.shortSpreadsheetId(extractedId)
                                    )
                                )
                            }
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
                onClick = {
                    val targetId = extractedId ?: return@TextButton
                    if (isAuthorizedFromPicker) {
                        onConfirm(trimmedName, targetId)
                    } else {
                        pendingPickerConfirm = true
                        pendingPickerRequestId = onPickDriveSpreadsheet(targetId)
                    }
                }
            ) {
                Text(
                    stringResource(
                        if (isAuthorizedFromPicker) {
                            R.string.settings_link_household_confirm_ready
                        } else {
                            R.string.settings_link_household_confirm_auth
                        }
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
internal fun CreateHouseholdDialog(onDismiss: () -> Unit, onConfirm: (nombre: String) -> Unit) {
    var nameText by rememberSaveable { mutableStateOf("") }
    val trimmedName = nameText.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_create_household_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_create_household_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text(stringResource(R.string.onboarding_create_house_name_label)) },
                    placeholder = {
                        Text(stringResource(R.string.settings_create_household_placeholder))
                    },
                    singleLine = true,
                    supportingText = if (trimmedName.isNotEmpty()) {
                        {
                            Text(
                                stringResource(
                                    R.string.settings_create_household_file_preview,
                                    HogarOrigen.buildSpreadsheetTitle(trimmedName)
                                )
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
                Text(stringResource(R.string.settings_create_household_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
internal fun RenameHouseholdDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (newName: String) -> Unit
) {
    var nameText by rememberSaveable(initialName) { mutableStateOf(initialName) }
    val trimmedName = nameText.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_rename_household_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text(stringResource(R.string.settings_member_name_label)) },
                    placeholder = {
                        Text(stringResource(R.string.settings_rename_household_placeholder))
                    },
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
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
