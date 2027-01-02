package cl.cuadracasa.app.ui.split

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitPrefillScope
import cl.cuadracasa.app.domain.model.BillSplitRecord
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors

@Composable
internal fun CobroStepContent(
    uiState: DividirCuentaUiState,
    onTogglePaid: (participantId: String) -> Unit,
    onIncludeItemsChanged: (Boolean) -> Unit,
    onAttachReceiptImageChanged: (Boolean) -> Unit,
    onIncludeTransferChanged: (Boolean) -> Unit,
    onTransferInfoChanged: (String) -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onLoadInRegistrar: () -> Unit
) {
    val semantic = MaterialTheme.semanticColors
    val calc = uiState.calculation
    val payer = uiState.draft.participants.firstOrNull { it.id == uiState.draft.payerId }
        ?: uiState.draft.participants.firstOrNull()

    // Hero de resumen
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = uiState.draft.titulo.ifBlank {
                    stringResource(R.string.split_summary_hero_title)
                },
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = ValidationUtils.formatClp(calc.finalTotalClp),
                style = MaterialTheme.typography.headlineMedium
            )
            if (payer != null) {
                Text(
                    text = stringResource(R.string.split_summary_paid_by, payer.nombre),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (calc.transfers.isNotEmpty()) {
                Text(
                    text = if (calc.pendingReceiveClp == 0L) {
                        stringResource(R.string.split_summary_all_settled)
                    } else {
                        stringResource(
                            R.string.split_summary_pending_receive,
                            ValidationUtils.formatClp(calc.pendingReceiveClp)
                        )
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }

    Text(
        text = stringResource(R.string.split_summary_transfers_heading),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() }
    )

    val stackRow = rememberShouldStackCompact()
    calc.shares.forEach { share ->
        val isPayer = payer?.id == share.participant.id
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val participantInfoRow: @Composable (Modifier) -> Unit = { mod ->
                    Row(
                        modifier = mod,
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = share.participant.nombre,
                                style = MaterialTheme.typography.titleSmall
                            )
                            val statusLabel = when {
                                isPayer -> stringResource(R.string.split_summary_payer_badge)

                                share.participant.isPagado ->
                                    stringResource(R.string.split_summary_paid_badge)

                                else -> stringResource(R.string.split_summary_pending_badge)
                            }
                            val statusColor = when {
                                isPayer -> MaterialTheme.colorScheme.primary
                                share.participant.isPagado -> semantic.positive
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColor
                            )
                        }

                        Text(
                            text = ValidationUtils.formatClp(share.totalClp),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
                val paidChip: @Composable () -> Unit = {
                    val paid = share.participant.isPagado
                    val togglePaidA11y = stringResource(
                        if (paid) {
                            R.string.split_summary_mark_unpaid_a11y
                        } else {
                            R.string.split_summary_mark_paid_a11y
                        },
                        share.participant.nombre
                    )
                    FilterChip(
                        selected = paid,
                        onClick = { onTogglePaid(share.participant.id) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (paid) {
                                    Icons.Default.Check
                                } else {
                                    CuadraCasaIcons.RadioButtonUnchecked
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(stringResource(R.string.split_summary_paid_badge))
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { onClick(label = togglePaidA11y, action = null) }
                    )
                }
                if (stackRow) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        participantInfoRow(Modifier.fillMaxWidth())
                        if (!isPayer && share.totalClp > 0L) {
                            paidChip()
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        participantInfoRow(Modifier.weight(1f))
                        if (!isPayer && share.totalClp > 0L) {
                            paidChip()
                        }
                    }
                }

                // Desglose de ítems + propina/ajuste cuando aporta claridad
                if (share.assignedItems.isNotEmpty() ||
                    share.tipClp > 0L ||
                    share.adjustmentClp != 0L
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    share.assignedItems.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (item.sharedWithCount > 1) {
                                    "${item.nombre} (1/${item.sharedWithCount})"
                                } else {
                                    item.nombre
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = ValidationUtils.formatClp(item.shareClp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (share.tipClp > 0L) {
                        Text(
                            text = stringResource(
                                R.string.split_summary_breakdown_tip,
                                ValidationUtils.formatClp(share.tipClp)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (share.adjustmentClp < 0L) {
                        Text(
                            text = stringResource(
                                R.string.split_summary_breakdown_discount,
                                ValidationUtils.formatClp(-share.adjustmentClp)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = semantic.positive
                        )
                    } else if (share.adjustmentClp > 0L) {
                        Text(
                            text = stringResource(
                                R.string.split_summary_breakdown_charge,
                                ValidationUtils.formatClp(share.adjustmentClp)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // Opciones de mensaje para compartir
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
            Text(
                text = stringResource(R.string.split_share_options_heading),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            if (uiState.draft.mode == BillSplitMode.POR_ITEM) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .toggleable(
                            value = uiState.includeItemBreakdown,
                            role = Role.Switch,
                            onValueChange = onIncludeItemsChanged
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.split_share_include_items),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    )
                    Switch(
                        checked = uiState.includeItemBreakdown,
                        onCheckedChange = null,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            }
            if (uiState.receiptShareUri != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .toggleable(
                            value = uiState.attachReceiptImage,
                            role = Role.Switch,
                            onValueChange = onAttachReceiptImageChanged
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.split_share_attach_receipt),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    )
                    Switch(
                        checked = uiState.attachReceiptImage,
                        onCheckedChange = null,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .toggleable(
                        value = uiState.includeTransferInfo,
                        role = Role.Switch,
                        onValueChange = onIncludeTransferChanged
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.split_share_include_transfer),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                Switch(
                    checked = uiState.includeTransferInfo,
                    onCheckedChange = null,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
            if (uiState.includeTransferInfo) {
                OutlinedTextField(
                    value = uiState.transferInfo,
                    onValueChange = onTransferInfoChanged,
                    label = { Text(stringResource(R.string.split_transfer_info_label)) },
                    placeholder = {
                        Text(stringResource(R.string.split_transfer_info_placeholder))
                    },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    // Acciones finales claras (verbo + objeto)
    val stackShareButtons = rememberShouldStackCompact(
        fontScaleThreshold = 1.25f,
        minWidthDp = 380.dp
    )
    if (stackShareButtons) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onShare,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.split_share_cta))
            }
            OutlinedButton(
                onClick = onCopy,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.split_copy_cta))
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCopy,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(R.string.split_copy_cta),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = onShare,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(R.string.split_share_cta),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    OutlinedButton(
        onClick = onLoadInRegistrar,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        Icon(
            imageVector = CuadraCasaIcons.AddCard,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(stringResource(R.string.split_load_registrar_cta))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BillSplitPrefillScopeSheet(
    myShareClp: Long,
    householdShareClp: Long,
    householdCount: Int,
    onSelectScope: (BillSplitPrefillScope) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.split_prefill_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.split_prefill_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedCard(
                onClick = { onSelectScope(BillSplitPrefillScope.MY_SHARE) },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.split_prefill_my_share_title,
                            ValidationUtils.formatClp(myShareClp)
                        ),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(R.string.split_prefill_my_share_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedCard(
                onClick = { onSelectScope(BillSplitPrefillScope.HOUSEHOLD_SHARE) },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.split_prefill_household_title,
                            ValidationUtils.formatClp(householdShareClp)
                        ),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(
                            R.string.split_prefill_household_subtitle,
                            householdCount
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BillSplitHistorySheet(
    history: List<BillSplitRecord>,
    onSelectRecord: (BillSplitRecord) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingDelete = pendingDeleteId?.let { id -> history.firstOrNull { it.id == id } }
    val semantic = MaterialTheme.semanticColors

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(stringResource(R.string.split_history_delete_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.split_history_delete_message, target.titulo))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteRecord(target.id)
                        pendingDeleteId = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.split_history_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.split_history_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (history.isEmpty()) {
                Text(
                    text = stringResource(R.string.split_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 420.dp)
                ) {
                    items(
                        items = history,
                        key = { it.id },
                        contentType = { "bill_split_history" }
                    ) { record ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 60.dp)
                                    .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    onClick = { onSelectRecord(record) },
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = record.titulo,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = record.fechaIso,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = ValidationUtils.formatClp(record.totalClp),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = stringResource(
                                                    if (record.allPaid) {
                                                        R.string.split_summary_paid_badge
                                                    } else {
                                                        R.string.split_summary_pending_badge
                                                    }
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (record.allPaid) {
                                                    semantic.positive
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }
                                val deleteHistoryLabel = stringResource(
                                    R.string.split_history_delete_a11y,
                                    record.titulo
                                )
                                PlainTooltipBox(tooltip = deleteHistoryLabel) {
                                    IconButton(
                                        onClick = { pendingDeleteId = record.id },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = deleteHistoryLabel,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
