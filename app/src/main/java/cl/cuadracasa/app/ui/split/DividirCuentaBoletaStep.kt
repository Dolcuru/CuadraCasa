package cl.cuadracasa.app.ui.split

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.ExtraDistributionMode
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoletaStepContent(
    uiState: DividirCuentaUiState,
    onOpenReceiptScanner: () -> Unit,
    onDismissScanBadge: () -> Unit,
    onTitleChanged: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onModeSelected: (BillSplitMode) -> Unit,
    onManualTotalChanged: (String) -> Unit,
    onOpenAddItem: () -> Unit,
    onEditItem: (BillSplitItem) -> Unit,
    onDeleteItem: (String) -> Unit,
    onSplitItemIntoUnits: (String) -> Unit,
    onAddScannedDiff: () -> Unit,
    onDismissScannedDiff: () -> Unit,
    onTipPresetSelected: (Int?) -> Unit,
    onCustomTipChanged: (String) -> Unit,
    onAdjustmentTypeSelected: (BillSplitAdjustmentType) -> Unit,
    onAdjustmentAmountChanged: (String) -> Unit,
    onExtraDistributionSelected: (ExtraDistributionMode) -> Unit
) {
    val semantic = MaterialTheme.semanticColors
    val scanningA11y = stringResource(R.string.split_scanning_a11y)

    // Tarjeta principal de escaneo de boleta (100% local)
    OutlinedCard(
        onClick = onOpenReceiptScanner,
        enabled = !uiState.isScanningReceipt,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.isScanningReceipt) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(22.dp)
                        .semantics { contentDescription = scanningA11y },
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = CuadraCasaIcons.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (uiState.isScanningReceipt) {
                        stringResource(R.string.split_scanning_message)
                    } else {
                        stringResource(R.string.split_scan_receipt_cta)
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = stringResource(R.string.split_scan_receipt_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    uiState.scanBadge?.let { badge ->
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (badge.itemsCount > 0) {
                        stringResource(
                            R.string.split_scan_badge_items,
                            badge.engineLabel,
                            badge.itemsCount
                        )
                    } else {
                        stringResource(R.string.split_scan_badge_total_only, badge.engineLabel)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismissScanBadge,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.common_close)
                    )
                }
            }
        }
    }

    // Comercio / título + fecha
    val stackTitleAndDate = LocalDensity.current.fontScale >= 1.35f
    val titleField: @Composable (Modifier) -> Unit = { fieldModifier ->
        OutlinedTextField(
            value = uiState.draft.titulo,
            onValueChange = onTitleChanged,
            label = { Text(stringResource(R.string.split_title_label)) },
            placeholder = { Text(stringResource(R.string.split_title_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Done
            ),
            modifier = fieldModifier
        )
    }
    val dateChip: @Composable () -> Unit = {
        AssistChip(
            onClick = onOpenDatePicker,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.DateRange,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            label = { Text(uiState.draft.fechaIso) },
            modifier = Modifier.heightIn(min = 48.dp)
        )
    }
    if (stackTitleAndDate) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            titleField(Modifier.fillMaxWidth())
            dateChip()
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            titleField(Modifier.weight(1f))
            dateChip()
        }
    }

    // Selector de modo: Partes iguales vs Por ítem
    Text(
        text = stringResource(R.string.split_mode_heading),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() }
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        val modes = listOf(
            BillSplitMode.IGUALES to R.string.split_mode_equal,
            BillSplitMode.POR_ITEM to R.string.split_mode_by_item
        )
        modes.forEachIndexed { index, (mode, labelRes) ->
            SegmentedButton(
                selected = uiState.draft.mode == mode,
                onClick = { onModeSelected(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                label = {
                    Text(
                        text = stringResource(labelRes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }

    if (uiState.draft.mode == BillSplitMode.IGUALES) {
        AmountOutlinedTextField(
            value = uiState.manualTotalInput,
            onValueChange = onManualTotalChanged,
            label = stringResource(R.string.split_total_amount_label),
            formatClp = true,
            inputFilter = DividirCuentaViewModel::sanitizeDigits,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        // Lista de ítems de la boleta
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.split_items_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            TextButton(
                onClick = onOpenAddItem,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                    text = stringResource(R.string.split_add_item_action),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (uiState.draft.items.isEmpty()) {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.split_items_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onOpenAddItem,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(stringResource(R.string.split_add_item_action))
                    }
                }
            }
        } else {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    uiState.draft.items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                        ReceiptItemEditRow(
                            item = item,
                            onEdit = { onEditItem(item) },
                            onDelete = { onDeleteItem(item.id) },
                            onSplitUnits = { onSplitItemIntoUnits(item.id) }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.split_items_subtotal_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = ValidationUtils.formatClp(uiState.calculation.itemsSubtotalClp),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        uiState.calculation.scannedTotalDiffClp?.let { diff ->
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (diff > 0L) {
                            stringResource(
                                R.string.split_scanned_diff_positive,
                                ValidationUtils.formatClp(diff)
                            )
                        } else {
                            stringResource(
                                R.string.split_scanned_diff_negative,
                                ValidationUtils.formatClp(abs(diff))
                            )
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (diff > 0L) {
                            AssistChip(
                                onClick = onAddScannedDiff,
                                label = {
                                    Text(stringResource(R.string.split_scanned_diff_add_item))
                                }
                            )
                        }
                        TextButton(
                            onClick = onDismissScannedDiff,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = semantic.onWarningContainer
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.split_scanned_diff_ignore))
                        }
                    }
                }
            }
        }
    }

    // Propina, descuentos y cargos extra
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.split_extras_heading),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )

            Text(
                text = stringResource(R.string.split_tip_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = uiState.draft.tipPercent == 0,
                    onClick = { onTipPresetSelected(0) },
                    label = { Text(stringResource(R.string.split_tip_none)) }
                )
                FilterChip(
                    selected = uiState.draft.tipPercent == 10,
                    onClick = { onTipPresetSelected(10) },
                    label = { Text(stringResource(R.string.split_tip_10)) }
                )
                FilterChip(
                    selected = uiState.draft.tipPercent == null,
                    onClick = { onTipPresetSelected(null) },
                    label = { Text(stringResource(R.string.split_tip_custom)) }
                )
            }
            if (uiState.draft.tipPercent == null) {
                AmountOutlinedTextField(
                    value = uiState.customTipInput,
                    onValueChange = onCustomTipChanged,
                    label = stringResource(R.string.split_tip_custom_amount_label),
                    formatClp = true,
                    inputFilter = DividirCuentaViewModel::sanitizeDigits,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = uiState.adjustmentType == BillSplitAdjustmentType.DESCUENTO,
                    onClick = { onAdjustmentTypeSelected(BillSplitAdjustmentType.DESCUENTO) },
                    label = { Text(stringResource(R.string.split_adjustment_type_discount)) }
                )
                FilterChip(
                    selected = uiState.adjustmentType == BillSplitAdjustmentType.CARGO,
                    onClick = { onAdjustmentTypeSelected(BillSplitAdjustmentType.CARGO) },
                    label = { Text(stringResource(R.string.split_adjustment_type_charge)) }
                )
            }
            AmountOutlinedTextField(
                value = uiState.adjustmentInput,
                onValueChange = onAdjustmentAmountChanged,
                label = stringResource(R.string.split_adjustment_amount_label),
                formatClp = true,
                inputFilter = DividirCuentaViewModel::sanitizeDigits,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                modifier = Modifier.fillMaxWidth()
            )

            if (uiState.draft.mode == BillSplitMode.POR_ITEM &&
                (uiState.calculation.tipClp > 0L || uiState.calculation.adjustmentClp != 0L)
            ) {
                Text(
                    text = stringResource(R.string.split_extra_dist_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = uiState.draft.extraDistributionMode ==
                            ExtraDistributionMode.PROPORCIONAL,
                        onClick = {
                            onExtraDistributionSelected(ExtraDistributionMode.PROPORCIONAL)
                        },
                        label = { Text(stringResource(R.string.split_extra_dist_proportional)) }
                    )
                    FilterChip(
                        selected = uiState.draft.extraDistributionMode ==
                            ExtraDistributionMode.IGUALES,
                        onClick = {
                            onExtraDistributionSelected(ExtraDistributionMode.IGUALES)
                        },
                        label = { Text(stringResource(R.string.split_extra_dist_equal)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiptItemEditRow(
    item: BillSplitItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSplitUnits: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (item.cantidad > 1) {
                        "${stringResource(
                            R.string.split_item_qty_prefix,
                            item.cantidad
                        )} ${item.nombre}"
                    } else {
                        item.nombre
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ValidationUtils.formatClp(item.precioTotalClp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (item.descuentoAplicadoClp > 0L) {
                        Text(
                            text = stringResource(
                                R.string.split_item_discount_applied,
                                ValidationUtils.formatClp(item.descuentoAplicadoClp)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.semanticColors.positive
                        )
                    }
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.split_item_edit_a11y, item.nombre),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(
                        R.string.split_item_delete_a11y,
                        item.nombre
                    ),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (item.cantidad > 1) {
            AssistChip(
                onClick = onSplitUnits,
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
    }
}

@Composable
internal fun BillSplitItemEditorDialog(
    initialItem: BillSplitItem?,
    onDismiss: () -> Unit,
    onConfirm: (nombre: String, cantidad: Int, precioTotalClp: Long) -> Unit
) {
    var nombre by rememberSaveable(initialItem?.id) {
        mutableStateOf(initialItem?.nombre.orEmpty())
    }
    var qtyText by rememberSaveable(initialItem?.id) {
        mutableStateOf((initialItem?.cantidad ?: 1).toString())
    }
    var priceText by rememberSaveable(initialItem?.id) {
        mutableStateOf(initialItem?.precioTotalClp?.takeIf { it > 0L }?.toString().orEmpty())
    }

    val parsedQty = qtyText.toIntOrNull()?.coerceIn(1, 30) ?: 1
    val parsedPrice = priceText.toLongOrNull() ?: 0L
    val canSave = nombre.trim().isNotBlank() && parsedPrice > 0L
    val stackQtyAndPrice = LocalDensity.current.fontScale >= 1.35f

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initialItem == null) {
                        R.string.split_item_dialog_add_title
                    } else {
                        R.string.split_item_dialog_edit_title
                    }
                )
            )
        },
        text = {
            val qtyField: @Composable (Modifier) -> Unit = { fieldModifier ->
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { raw -> qtyText = raw.filter { it.isDigit() }.take(2) },
                    label = { Text(stringResource(R.string.split_item_qty_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    modifier = fieldModifier
                )
            }
            val priceField: @Composable (Modifier) -> Unit = { fieldModifier ->
                AmountOutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = DividirCuentaViewModel.sanitizeDigits(it) },
                    label = stringResource(R.string.split_item_price_label),
                    formatClp = true,
                    inputFilter = DividirCuentaViewModel::sanitizeDigits,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    modifier = fieldModifier
                )
            }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    label = { Text(stringResource(R.string.split_item_name_label)) },
                    placeholder = { Text(stringResource(R.string.split_item_name_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (stackQtyAndPrice) {
                    qtyField(Modifier.fillMaxWidth())
                    priceField(Modifier.fillMaxWidth())
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        qtyField(Modifier.weight(0.35f))
                        priceField(Modifier.weight(0.65f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(nombre, parsedQty, parsedPrice) },
                enabled = canSave
            ) {
                Text(stringResource(R.string.common_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
