package cl.cuadracasa.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.SupportedBank
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact

@Composable
internal fun BankNotificationsSettingsCard(
    hasNotificationAccess: Boolean,
    enabledBankIds: Set<String>,
    onManageOrEnableClick: () -> Unit,
    onBankToggled: (String) -> Unit
) {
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
                text = stringResource(R.string.bank_notification_listener_label),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.settings_bank_notif_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            BankNotificationStatusRow(hasNotificationAccess = hasNotificationAccess)
            OutlinedButton(
                onClick = onManageOrEnableClick,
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
                text = stringResource(R.string.settings_bank_notif_banks_label),
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SupportedBank.entries.forEach { bank ->
                    val selected = bank.id in enabledBankIds
                    FilterChip(
                        selected = selected,
                        onClick = { onBankToggled(bank.id) },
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
            val hintRes = when {
                enabledBankIds.isNotEmpty() && !hasNotificationAccess ->
                    R.string.settings_bank_notif_hint_permission

                hasNotificationAccess && enabledBankIds.isEmpty() ->
                    R.string.settings_bank_notif_hint_banks

                else -> null
            }
            if (hintRes != null) {
                Text(
                    text = stringResource(hintRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun BankNotificationStatusRow(hasNotificationAccess: Boolean) {
    val stackNotifStatus = rememberShouldStackCompact()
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
                text = stringResource(R.string.settings_bank_notif_permission_label),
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
                text = stringResource(R.string.settings_bank_notif_permission_label),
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
}

@Composable
internal fun HouseholdMembersHeader(memberCount: Int) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_members_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = stringResource(
                R.string.settings_members_count,
                memberCount,
                Constants.MAX_HOUSEHOLD_MEMBERS
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun HouseholdMembersListCard(
    integrantes: List<Integrante>,
    currentUserEmail: String,
    canRemoveMembers: Boolean,
    isSaving: Boolean,
    onEditMember: (String) -> Unit,
    onDeleteMember: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            integrantes.forEachIndexed { index, member ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                MemberRow(
                    member = member,
                    isCurrentUser = member.email.equals(currentUserEmail, ignoreCase = true),
                    canDelete = canRemoveMembers,
                    enabled = !isSaving,
                    onEditClick = { onEditMember(member.email) },
                    onDeleteClick = { onDeleteMember(member.email) }
                )
            }
        }
    }
}

@Composable
internal fun AddMemberActionButton(
    canAddMoreMembers: Boolean,
    isLoading: Boolean,
    isSaving: Boolean,
    onAddClick: () -> Unit
) {
    val savingMemberA11y = stringResource(R.string.expense_saving_member_a11y)
    Button(
        onClick = onAddClick,
        enabled = canAddMoreMembers && !isLoading && !isSaving,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        if (isSaving) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(18.dp)
                    .semantics { contentDescription = savingMemberA11y },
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
                if (canAddMoreMembers) {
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

@Composable
internal fun AccountAndPrivacyCard(
    currentUserEmail: String,
    spreadsheetId: String?,
    analyticsEnabled: Boolean,
    isSaving: Boolean,
    onOpenSpreadsheet: (String) -> Unit,
    onCopyLink: (String) -> Unit,
    onAnalyticsEnabledChanged: (Boolean) -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onSignOutClick: () -> Unit
) {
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
            if (currentUserEmail.isNotBlank()) {
                Text(
                    text = stringResource(R.string.settings_active_session, currentUserEmail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!spreadsheetId.isNullOrBlank()) {
                SpreadsheetActionButtons(
                    spreadsheetId = spreadsheetId,
                    onOpenSpreadsheet = onOpenSpreadsheet,
                    onCopyLink = onCopyLink
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .toggleable(
                        value = analyticsEnabled,
                        role = Role.Switch,
                        onValueChange = onAnalyticsEnabledChanged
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
                    checked = analyticsEnabled,
                    onCheckedChange = null,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
            OutlinedButton(
                onClick = onOpenPrivacyPolicy,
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
                onClick = onSignOutClick,
                enabled = !isSaving,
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

@Composable
private fun SpreadsheetActionButtons(
    spreadsheetId: String,
    onOpenSpreadsheet: (String) -> Unit,
    onCopyLink: (String) -> Unit
) {
    val stackSheetButtons = rememberShouldStackCompact(
        fontScaleThreshold = 1.25f,
        minWidthDp = 380.dp
    )
    val openSheetsBtn: @Composable (Modifier) -> Unit = { mod ->
        OutlinedButton(
            onClick = { onOpenSpreadsheet(spreadsheetId) },
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = mod.heightIn(min = 48.dp)
        ) {
            Icon(
                imageVector = CuadraCasaIcons.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.settings_open_sheets_short),
                maxLines = if (stackSheetButtons) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    val copyLinkBtn: @Composable (Modifier) -> Unit = { mod ->
        OutlinedButton(
            onClick = { onCopyLink(spreadsheetId) },
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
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
                maxLines = if (stackSheetButtons) 2 else 1,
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

@Composable
internal fun DangerResetDataCard(enabled: Boolean, onResetClick: () -> Unit) {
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
                onClick = onResetClick,
                enabled = enabled,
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
        val editMemberLabel = stringResource(
            R.string.movimiento_card_action_edit,
            member.displayName
        )
        PlainTooltipBox(tooltip = editMemberLabel) {
            IconButton(onClick = onEditClick, enabled = enabled) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = editMemberLabel
                )
            }
        }
        if (canDelete) {
            val deleteMemberLabel = stringResource(
                R.string.movimiento_card_action_delete,
                member.displayName
            )
            PlainTooltipBox(tooltip = deleteMemberLabel) {
                IconButton(onClick = onDeleteClick, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = deleteMemberLabel,
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
