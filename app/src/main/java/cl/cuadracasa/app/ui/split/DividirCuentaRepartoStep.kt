package cl.cuadracasa.app.ui.split

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.semanticColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepartoStepContent(
    uiState: DividirCuentaUiState,
    onAddParticipant: (String) -> Unit,
    onToggleHouseholdMember: (Integrante) -> Unit,
    onRemoveParticipant: (String) -> Unit,
    onSelectPayer: (String) -> Unit,
    onToggleItemAssignee: (itemId: String, participantId: String) -> Unit,
    onToggleItemAssignAll: (itemId: String) -> Unit,
    onSplitItemIntoUnits: (itemId: String) -> Unit,
    onAssignRemainingToAll: () -> Unit
) {
    var participantInput by rememberSaveable { mutableStateOf("") }
    val semantic = MaterialTheme.semanticColors

    Text(
        text = stringResource(R.string.split_participants_heading),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = participantInput,
            onValueChange = { participantInput = it },
            label = { Text(stringResource(R.string.split_participant_input_label)) },
            placeholder = { Text(stringResource(R.string.split_participant_input_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (participantInput.isNotBlank()) {
                        onAddParticipant(participantInput)
                        participantInput = ""
                    }
                }
            ),
            modifier = Modifier.weight(1f)
        )
        val addParticipantLabel = stringResource(R.string.split_participant_add_a11y)
        PlainTooltipBox(tooltip = addParticipantLabel) {
            IconButton(
                onClick = {
                    if (participantInput.isNotBlank()) {
                        onAddParticipant(participantInput)
                        participantInput = ""
                    }
                },
                enabled = participantInput.isNotBlank(),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.PersonAdd,
                    contentDescription = addParticipantLabel,
                    tint = if (participantInput.isNotBlank()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }

    if (uiState.householdMembers.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.split_household_quick_add),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                uiState.householdMembers.forEach { member ->
                    val included = uiState.draft.participants.any {
                        it.householdEmail.equals(member.email, ignoreCase = true)
                    }
                    FilterChip(
                        selected = included,
                        onClick = { onToggleHouseholdMember(member) },
                        leadingIcon = if (included) {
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
                        label = { Text(member.displayName) }
                    )
                }
            }
        }
    }

    if (uiState.draft.participants.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            uiState.draft.participants.forEach { participant ->
                val removeA11y = stringResource(
                    R.string.split_participant_remove_a11y,
                    participant.nombre
                )
                InputChip(
                    selected = false,
                    onClick = { onRemoveParticipant(participant.id) },
                    label = { Text(participant.nombre) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.semantics { onClick(label = removeA11y, action = null) }
                )
            }
        }
    }

    if (uiState.draft.participants.size < 2) {
        Text(
            text = stringResource(R.string.split_participants_empty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (uiState.draft.participants.isNotEmpty()) {
        Text(
            text = stringResource(R.string.split_payer_heading),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() }
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            uiState.draft.participants.forEach { participant ->
                val isPayer = uiState.draft.payerId == participant.id
                FilterChip(
                    selected = isPayer,
                    onClick = { onSelectPayer(participant.id) },
                    label = { Text(participant.nombre) }
                )
            }
        }
    }

    if (uiState.draft.mode == BillSplitMode.IGUALES) {
        if (uiState.draft.participants.isNotEmpty() && uiState.calculation.finalTotalClp > 0L) {
            val perPerson = uiState.calculation.shares.firstOrNull()?.totalClp ?: 0L
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.split_equal_preview_heading),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = stringResource(
                            R.string.split_equal_preview_per_person,
                            ValidationUtils.formatClp(perPerson)
                        ),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = pluralStringResource(
                            R.plurals.split_participants_count,
                            uiState.draft.participants.size,
                            uiState.draft.participants.size
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    } else {
        // Modo Por ítem: asignación rápida con chips por ítem
        Text(
            text = stringResource(R.string.split_assign_items_heading),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = stringResource(R.string.split_assign_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (uiState.calculation.unassignedItemsCount > 0) {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = semantic.warningContainer,
                    contentColor = semantic.onWarningContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.split_unassigned_warning,
                            uiState.calculation.unassignedItemsCount,
                            uiState.calculation.unassignedItemsCount,
                            ValidationUtils.formatClp(uiState.calculation.unassignedAmountClp)
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (uiState.draft.participants.isNotEmpty()) {
                        AssistChip(
                            onClick = onAssignRemainingToAll,
                            label = {
                                Text(stringResource(R.string.split_assign_remaining_all))
                            }
                        )
                    }
                }
            }
        }

        val allIds = remember(uiState.draft.participants) {
            uiState.draft.participants.map { it.id }.toSet()
        }
        uiState.draft.items.forEach { item ->
            val activeAssignedCount = item.asignadosIds.count { it in allIds }
            val allSelected = allIds.isNotEmpty() && item.asignadosIds.containsAll(allIds)
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (item.cantidad > 1) {
                                    "${
                                        stringResource(
                                            R.string.split_item_qty_prefix,
                                            item.cantidad
                                        )
                                    } ${item.nombre}"
                                } else {
                                    item.nombre
                                },
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = when {
                                    activeAssignedCount == 0 ->
                                        stringResource(R.string.split_unassigned_label)

                                    activeAssignedCount > 1 ->
                                        stringResource(
                                            R.string.split_shared_between,
                                            activeAssignedCount,
                                            ValidationUtils.formatClp(
                                                item.precioTotalClp / activeAssignedCount
                                            )
                                        )

                                    else ->
                                        uiState.draft.participants
                                            .firstOrNull { it.id in item.asignadosIds }
                                            ?.nombre
                                            .orEmpty()
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (activeAssignedCount == 0) {
                                    semantic.warning
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = ValidationUtils.formatClp(item.precioTotalClp),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (item.cantidad > 1) {
                        AssistChip(
                            onClick = { onSplitItemIntoUnits(item.id) },
                            leadingIcon = {
                                Icon(
                                    imageVector = CuadraCasaIcons.CallSplit,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(stringResource(R.string.split_item_split_units, item.cantidad))
                            }
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (uiState.draft.participants.size >= 2) {
                            FilterChip(
                                selected = allSelected,
                                onClick = { onToggleItemAssignAll(item.id) },
                                label = { Text(stringResource(R.string.split_assign_all_chip)) }
                            )
                        }
                        uiState.draft.participants.forEach { participant ->
                            val selected = participant.id in item.asignadosIds
                            FilterChip(
                                selected = selected,
                                onClick = { onToggleItemAssignee(item.id, participant.id) },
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
                                label = { Text(participant.nombre) }
                            )
                        }
                    }
                }
            }
        }
    }
}
