package cl.cuadracasa.app.ui.imports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.statements.ParsedStatementMovement
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors

@Composable
internal fun ImportFilePickerCard(
    activeHouseName: String,
    hasLoadedItems: Boolean,
    canClearLoadedFiles: Boolean,
    isReadingFiles: Boolean,
    busy: Boolean,
    onSelectFiles: () -> Unit,
    onClearLoadedFiles: () -> Unit,
    onOpenCsvGuide: () -> Unit
) {
    val readingA11y = stringResource(R.string.import_reading_a11y)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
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
                text = stringResource(R.string.import_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.import_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (activeHouseName.isNotBlank()) {
                Text(
                    text = stringResource(R.string.import_target_sheet, activeHouseName),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSelectFiles,
                    enabled = !busy,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = CuadraCasaIcons.UploadFile,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        stringResource(
                            if (hasLoadedItems) {
                                R.string.import_load_other_files
                            } else {
                                R.string.import_select_files
                            }
                        )
                    )
                }
                if (canClearLoadedFiles) {
                    val clearLabel = stringResource(R.string.import_clear_list_a11y)
                    PlainTooltipBox(tooltip = clearLabel) {
                        OutlinedButton(
                            onClick = onClearLoadedFiles,
                            enabled = !busy,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = clearLabel,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            TextButton(
                onClick = onOpenCsvGuide,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(stringResource(R.string.import_csv_help_cta))
            }
            if (isReadingFiles) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = readingA11y }
                )
                Text(
                    text = stringResource(R.string.import_reading_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun ImportBatchSummaryCard(
    uiState: ImportarCartolaUiState,
    busy: Boolean,
    stackCompact: Boolean,
    onShowSkipped: () -> Unit,
    onSelectPayer: (String) -> Unit,
    onSelectModoReparto: (ModoReparto) -> Unit,
    onSelectFilter: (ImportMovementFilter) -> Unit,
    onSetVisibleItemsSelected: (Boolean) -> Unit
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ImportBatchHeaderRow(
                filesCount = uiState.loadedFileNames.size,
                itemsCount = uiState.items.size,
                skippedCount = uiState.skippedLines.size,
                onShowSkipped = onShowSkipped
            )
            if (uiState.detectedSourcesSummary.isNotBlank()) {
                Text(
                    text = uiState.detectedSourcesSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ImportBatchTotals(
                expenseTotalClp = uiState.selectedExpenseTotalClp,
                incomeTotalClp = uiState.selectedIncomeTotalClp,
                stackCompact = stackCompact
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ImportBatchControls(
                uiState = uiState,
                busy = busy,
                onSelectPayer = onSelectPayer,
                onSelectModoReparto = onSelectModoReparto,
                onSelectFilter = onSelectFilter,
                onSetVisibleItemsSelected = onSetVisibleItemsSelected
            )
        }
    }
}

@Composable
private fun ImportBatchHeaderRow(
    filesCount: Int,
    itemsCount: Int,
    skippedCount: Int,
    onShowSkipped: () -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        val filesText = pluralStringResource(R.plurals.import_files_count, filesCount, filesCount)
        val movementsText = pluralStringResource(
            R.plurals.datos_filtered_count,
            itemsCount,
            itemsCount
        )
        Text(
            text = stringResource(R.string.import_batch_header, filesText, movementsText),
            style = MaterialTheme.typography.titleSmall
        )
        if (skippedCount > 0) {
            TextButton(onClick = onShowSkipped) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(stringResource(R.string.import_skipped_count, skippedCount))
            }
        }
    }
}

@Composable
private fun ImportBatchTotals(expenseTotalClp: Long, incomeTotalClp: Long, stackCompact: Boolean) {
    if (stackCompact) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BatchTotalMetric(
                label = stringResource(R.string.import_selected_expenses),
                amountClp = expenseTotalClp,
                amountColor = MaterialTheme.semanticColors.negative
            )
            BatchTotalMetric(
                label = stringResource(R.string.import_selected_incomes),
                amountClp = incomeTotalClp,
                amountColor = MaterialTheme.semanticColors.positive
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BatchTotalMetric(
                label = stringResource(R.string.import_selected_expenses),
                amountClp = expenseTotalClp,
                amountColor = MaterialTheme.semanticColors.negative,
                modifier = Modifier.weight(1f)
            )
            BatchTotalMetric(
                label = stringResource(R.string.import_selected_incomes),
                amountClp = incomeTotalClp,
                amountColor = MaterialTheme.semanticColors.positive,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BatchTotalMetric(
    label: String,
    amountClp: Long,
    amountColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = ValidationUtils.formatClp(amountClp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = amountColor
        )
    }
}

@Composable
private fun ImportBatchControls(
    uiState: ImportarCartolaUiState,
    busy: Boolean,
    onSelectPayer: (String) -> Unit,
    onSelectModoReparto: (ModoReparto) -> Unit,
    onSelectFilter: (ImportMovementFilter) -> Unit,
    onSetVisibleItemsSelected: (Boolean) -> Unit
) {
    if (uiState.integrantes.size > 1) {
        Text(
            text = stringResource(R.string.common_paid_by),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            uiState.integrantes.forEach { member ->
                val isSelected = member.email.equals(uiState.selectedPayerEmail, ignoreCase = true)
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectPayer(member.email) },
                    label = { Text(member.displayName) }
                )
            }
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.import_split_prefix),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterVertically)
        )
        listOf(ModoReparto.PERSONAL, ModoReparto.IGUALES).forEach { mode ->
            FilterChip(
                selected = uiState.selectedModoReparto == mode,
                onClick = { onSelectModoReparto(mode) },
                label = { Text(mode.sheetValue) }
            )
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ImportMovementFilter.entries.forEach { filter ->
            FilterChip(
                selected = uiState.filter == filter,
                onClick = { onSelectFilter(filter) },
                label = { Text(filter.label) }
            )
        }
        val anyUnselected = uiState.filteredItems.any { !it.selected && !it.alreadyInSheet }
        TextButton(
            onClick = { onSetVisibleItemsSelected(anyUnselected) },
            enabled = !busy
        ) {
            Text(
                stringResource(
                    if (anyUnselected) {
                        R.string.demo_mov_filter_all
                    } else {
                        R.string.import_select_none
                    }
                )
            )
        }
    }
}

@Composable
internal fun ImportConfirmBottomBar(
    selectedCount: Int,
    busy: Boolean,
    importProgressText: String?,
    bottomNavInset: Dp,
    onImportSelected: () -> Unit
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = bottomNavInset),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            importProgressText?.let { progress ->
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = progress }
                )
                Text(
                    text = progress,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = onImportSelected,
                enabled = selectedCount > 0 && !busy,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.CloudUpload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (selectedCount == 0) {
                        stringResource(R.string.import_button_none_selected)
                    } else {
                        pluralStringResource(
                            R.plurals.import_button_confirm,
                            selectedCount,
                            selectedCount
                        )
                    }
                )
            }
        }
    }
}

@Composable
internal fun ImportMovementRow(
    item: ParsedStatementMovement,
    enabled: Boolean,
    stackCompact: Boolean = rememberShouldStackCompact(),
    onToggle: () -> Unit,
    onEditCategory: () -> Unit
) {
    val isIncome = item.tipoMovimiento == TipoMovimiento.INGRESO
    val amountColor = if (isIncome) {
        MaterialTheme.semanticColors.positive
    } else {
        MaterialTheme.semanticColors.negative
    }
    val formattedAmount = "${if (isIncome) "+" else "-"}${ValidationUtils.formatClp(item.montoClp)}"
    val effectiveAmountColor = if (item.alreadyInSheet) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        amountColor
    }
    val canInteract = enabled && !item.alreadyInSheet
    val checkboxA11y = stringResource(
        if (item.selected) R.string.import_row_remove_a11y else R.string.import_row_include_a11y,
        item.descripcion
    )
    val categoryA11y = stringResource(R.string.import_row_category_a11y, item.categoria)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Checkbox(
            checked = item.selected,
            onCheckedChange = { onToggle() },
            enabled = canInteract,
            modifier = Modifier.semantics { contentDescription = checkboxA11y }
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ImportMovementRowHeader(
                item = item,
                formattedAmount = formattedAmount,
                amountColor = effectiveAmountColor,
                canInteract = canInteract,
                stackCompact = stackCompact,
                onToggle = onToggle
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(
                            enabled = canInteract,
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.import_change_category)
                        ) { onEditCategory() }
                        .semantics { contentDescription = categoryA11y }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = item.categoria,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                        if (canInteract) {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                if (item.alreadyInSheet) {
                    Text(
                        text = stringResource(R.string.import_already_in_sheet),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportMovementRowHeader(
    item: ParsedStatementMovement,
    formattedAmount: String,
    amountColor: Color,
    canInteract: Boolean,
    stackCompact: Boolean,
    onToggle: () -> Unit
) {
    val toggleModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .clip(MaterialTheme.shapes.small)
        .clickable(
            enabled = canInteract,
            onClickLabel = stringResource(R.string.import_row_toggle_a11y)
        ) { onToggle() }
        .padding(vertical = 2.dp)
    val dateSourceText = stringResource(
        R.string.import_row_date_source,
        item.fechaIso,
        item.sourceLabel
    )

    if (stackCompact) {
        Column(
            modifier = toggleModifier,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.descripcion,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formattedAmount,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = amountColor
            )
            Text(
                text = dateSourceText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Row(
            modifier = toggleModifier,
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.descripcion,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = dateSourceText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = formattedAmount,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = amountColor
            )
        }
    }
}
