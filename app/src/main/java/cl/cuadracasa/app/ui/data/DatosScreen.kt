package cl.cuadracasa.app.ui.data

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ShareCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ArchiveHistoryPlanner
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.components.CenteredLoadingState
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.settings.formatArchiveCount
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberReducedMotionEnabled
import cl.cuadracasa.app.ui.theme.semanticColors
import java.util.Locale
import kotlinx.coroutines.launch

private data class EditingRecord(val movimiento: Movimiento, val isPending: Boolean)

@Composable
fun DatosScreen(
    onShowSnackbar: (String) -> Unit,
    onShowActionSnackbar: (String, String, () -> Unit) -> Unit = { msg, _, _ ->
        onShowSnackbar(msg)
    },
    onDuplicateMovimiento: (Movimiento) -> Unit = {},
    onNavigateToRegistrar: () -> Unit = {},
    onNavigateToConfiguracion: () -> Unit = {},
    viewModel: DatosViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val currentOnShowActionSnackbar by rememberUpdatedState(onShowActionSnackbar)
    var editingRecordUuid by rememberSaveable { mutableStateOf<String?>(null) }
    var editingRecordIsPending by rememberSaveable { mutableStateOf(false) }
    var deletingRecordUuid by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingRecordIsPending by rememberSaveable { mutableStateOf(false) }
    var filtersExpanded by rememberSaveable { mutableStateOf(false) }
    var dismissArchiveHint by rememberSaveable { mutableStateOf(false) }

    val hasArchivableYears = remember(uiState.syncedMovimientos) {
        uiState.syncedMovimientos.size >= Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD &&
            ArchiveHistoryPlanner.hasArchivableClosedYears(uiState.syncedMovimientos)
    }
    val showArchiveHint = !dismissArchiveHint && hasArchivableYears

    val editingRecord = editingRecordUuid?.let { uuid ->
        val source = if (editingRecordIsPending) {
            uiState.pendingMovimientos
        } else {
            uiState.syncedMovimientos
        }
        source.firstOrNull { it.idUuid == uuid }
            ?.let { EditingRecord(it, editingRecordIsPending) }
    }
    val deletingRecord = deletingRecordUuid?.let { uuid ->
        val source = if (deletingRecordIsPending) {
            uiState.pendingMovimientos
        } else {
            uiState.syncedMovimientos
        }
        source.firstOrNull { it.idUuid == uuid }
            ?.let { EditingRecord(it, deletingRecordIsPending) }
    }

    LaunchedEffect(Unit) {
        viewModel.refresh(force = false)
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
        launch {
            viewModel.undoableDeletes.collect { deleted ->
                val label = deleted.descripcion.ifBlank { deleted.categoria }
                currentOnShowActionSnackbar(
                    resources.getString(R.string.datos_deleted_snackbar, label),
                    resources.getString(R.string.common_undo)
                ) {
                    viewModel.restoreDeletedMovimiento(deleted)
                }
            }
        }
        launch {
            viewModel.exportedCsvFiles.collect { exported ->
                runCatching {
                    ShareCompat.IntentBuilder(context)
                        .setType("text/csv")
                        .setStream(exported.uri)
                        .setSubject(
                            resources.getString(R.string.datos_csv_subject, exported.fileName)
                        )
                        .setChooserTitle(resources.getString(R.string.datos_csv_chooser_title))
                        .startChooser()
                }.onFailure { error ->
                    val detail = formatUserFacingError(
                        error = error,
                        fallback = resources.getString(R.string.datos_unknown_error)
                    )
                    currentOnShowSnackbar(
                        resources.getString(R.string.datos_csv_share_error, detail)
                    )
                }
            }
        }
    }

    editingRecord?.let { target ->
        MovimientoEditorDialog(
            initial = target.movimiento,
            integrantes = uiState.integrantes,
            expenseCategories = uiState.expenseCategories,
            incomeCategories = uiState.incomeCategories,
            onDismiss = { editingRecordUuid = null },
            onSave = { updated ->
                if (target.isPending) {
                    viewModel.updatePending(updated)
                } else {
                    viewModel.updateSynced(updated)
                }
                editingRecordUuid = null
            }
        )
    }

    deletingRecord?.let { target ->
        val mov = target.movimiento
        val titleText = mov.descripcion.ifBlank { mov.categoria }
        val suffix = stringResource(
            if (target.isPending) {
                R.string.datos_delete_dialog_pending_suffix
            } else {
                R.string.datos_delete_dialog_synced_suffix
            }
        )
        AlertDialog(
            onDismissRequest = { deletingRecordUuid = null },
            title = { Text(stringResource(R.string.datos_delete_dialog_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(
                            R.string.datos_delete_dialog_message,
                            titleText,
                            ValidationUtils.formatClp(mov.montoClp),
                            mov.fecha,
                            suffix
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (target.isPending) {
                            viewModel.deletePending(mov)
                        } else {
                            viewModel.deleteSynced(mov)
                        }
                        deletingRecordUuid = null
                    }
                ) {
                    Text(
                        stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingRecordUuid = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    val pendingList = uiState.filteredPending
    val syncedList = uiState.filteredSynced
    val isInitialLoading = !uiState.hasLoadedOnce &&
        (uiState.isLoading || uiState.errorMessage == null) &&
        uiState.syncedMovimientos.isEmpty() &&
        uiState.pendingMovimientos.isEmpty()
    val exportCsvA11y = stringResource(R.string.datos_export_csv_a11y)
    val hideArchiveHintA11y = stringResource(R.string.datos_archive_hint_hide_a11y)
    val searchA11y = stringResource(R.string.datos_search_a11y)
    val savingChangesA11y = stringResource(R.string.datos_saving_changes_a11y)

    PullToRefreshBox(
        isRefreshing = uiState.isLoading && !isInitialLoading,
        onRefresh = { viewModel.refresh() },
        modifier = Modifier.fillMaxSize()
    ) {
        if (isInitialLoading) {
            CenteredLoadingState(message = stringResource(R.string.datos_loading_records))
        } else {
            AdaptiveContentContainer(maxWidth = 840.dp) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "datos_header", contentType = "header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.datos_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Text(
                                    text = if (pendingList.isEmpty()) {
                                        stringResource(
                                            R.string.datos_in_sheet_count,
                                            syncedList.size
                                        )
                                    } else {
                                        pluralStringResource(
                                            R.plurals.datos_in_sheet_with_pending,
                                            pendingList.size,
                                            syncedList.size,
                                            pendingList.size
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (uiState.filteredCount > 0) {
                                OutlinedButton(
                                    onClick = viewModel::exportFilteredCsv,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .semantics {
                                            contentDescription = exportCsvA11y
                                        }
                                ) {
                                    Icon(
                                        imageVector = CuadraCasaIcons.FileDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.datos_export_csv_label),
                                        modifier = Modifier.clearAndSetSemantics {}
                                    )
                                }
                            }
                        }
                    }

                    if (showArchiveHint) {
                        item(
                            key = "archive_hint_banner",
                            contentType = "archive_hint_banner"
                        ) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.semanticColors
                                        .warningContainer,
                                    contentColor = MaterialTheme.semanticColors
                                        .onWarningContainer
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(
                                        start = 14.dp,
                                        end = 14.dp,
                                        top = 14.dp,
                                        bottom = 6.dp
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = CuadraCasaIcons.Archive,
                                            contentDescription = null,
                                            tint = MaterialTheme.semanticColors.onWarningContainer,
                                            modifier = Modifier
                                                .padding(top = 1.dp)
                                                .size(20.dp)
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.datos_archive_hint_message,
                                                formatArchiveCount(
                                                    Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD
                                                )
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.semanticColors.onWarningContainer,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(
                                            8.dp,
                                            Alignment.End
                                        )
                                    ) {
                                        TextButton(
                                            onClick = { dismissArchiveHint = true },
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = MaterialTheme.semanticColors
                                                    .onWarningContainer
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .semantics {
                                                    contentDescription = hideArchiveHintA11y
                                                }
                                        ) {
                                            Text(stringResource(R.string.datos_archive_hint_hide))
                                        }
                                        TextButton(
                                            onClick = onNavigateToConfiguracion,
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = MaterialTheme.semanticColors
                                                    .onWarningContainer
                                            ),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(
                                                stringResource(
                                                    R.string.datos_archive_hint_go_settings
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "datos_search", contentType = "search_field") {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = viewModel::onSearchQueryChanged,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.datos_search_placeholder),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null)
                            },
                            trailingIcon = {
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                        Icon(
                                            Icons.Default.Clear,
                                            contentDescription = stringResource(
                                                R.string.datos_search_clear_a11y
                                            )
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = searchA11y
                                }
                        )
                    }

                    // Barra compacta de toggle para filtros + resumen rápido de filtros activos
                    item(key = "datos_filters", contentType = "filter_controls") {
                        DatosFilterControls(
                            uiState = uiState,
                            expanded = filtersExpanded,
                            onToggleExpanded = { filtersExpanded = !filtersExpanded },
                            onFilterSelected = viewModel::onFilterSelected,
                            onYearSelected = viewModel::onYearSelected,
                            onMonthSelected = viewModel::onMonthSelected,
                            onPayerSelected = viewModel::onPayerSelected,
                            onSortOrderSelected = viewModel::onSortOrderSelected
                        )
                    }

                    if (uiState.filteredCount > 0 || uiState.hasActiveFilters) {
                        item(key = "datos_subtotal", contentType = "subtotal_strip") {
                            DatosFilteredSubtotalStrip(
                                uiState = uiState,
                                onClearFilters = viewModel::clearFilters
                            )
                        }
                    }

                    if (uiState.isSaving) {
                        item(key = "datos_saving", contentType = "saving_indicator") {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = savingChangesA11y
                                    }
                            )
                        }
                    }

                    uiState.errorMessage?.let { error ->
                        item(key = "datos_error", contentType = "error_banner") {
                            ErrorBannerCard(message = error)
                        }
                    }

                    if (pendingList.isNotEmpty()) {
                        item(key = "pending_header", contentType = "section_header") {
                            Text(
                                text = stringResource(
                                    R.string.datos_local_pending_header,
                                    pendingList.size
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                        }
                        items(
                            items = pendingList,
                            key = { mov -> "pending_${mov.idUuid}" },
                            contentType = { "movimiento_card" }
                        ) { mov ->
                            MovimientoCard(
                                movimiento = mov,
                                payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                                recipientDisplayName = uiState.recipientDisplayNameFor(mov),
                                isPending = true,
                                actionsEnabled = !uiState.isSaving,
                                onDuplicateClick = { onDuplicateMovimiento(mov) },
                                onEditClick = {
                                    editingRecordUuid = mov.idUuid
                                    editingRecordIsPending = true
                                },
                                onDeleteClick = {
                                    deletingRecordUuid = mov.idUuid
                                    deletingRecordIsPending = true
                                }
                            )
                        }
                        item(key = "pending_divider", contentType = "divider") {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }

                    if (syncedList.isEmpty() && pendingList.isEmpty() && !uiState.isLoading) {
                        item(key = "empty_state", contentType = "empty_state") {
                            val hasFilters = uiState.hasActiveFilters
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (hasFilters) {
                                            Icons.Default.Search
                                        } else {
                                            CuadraCasaIcons.TableRows
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = stringResource(
                                            if (hasFilters) {
                                                R.string.datos_empty_filtered
                                            } else {
                                                R.string.datos_empty_none
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    if (hasFilters) {
                                        FilledTonalButton(
                                            onClick = viewModel::clearFilters,
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(stringResource(R.string.datos_clear_filters))
                                        }
                                    } else {
                                        FilledTonalButton(
                                            onClick = onNavigateToRegistrar,
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(stringResource(R.string.datos_register_movement))
                                        }
                                    }
                                }
                            }
                        }
                    } else if (uiState.sortOrder == DatosSortOrder.RECIENTES) {
                        uiState.groupedSyncedByDay.forEachIndexed { groupIndex, group ->
                            item(
                                key = "day_header_${group.fechaIso}",
                                contentType = "day_header"
                            ) {
                                DailyGroupHeader(
                                    label = group.label,
                                    subtotal = formatDailySubtotal(group),
                                    isFirst = groupIndex == 0
                                )
                            }
                            items(
                                items = group.entries,
                                key = { entry -> entry.key },
                                contentType = { "movimiento_card" }
                            ) { entry ->
                                val mov = entry.movimiento
                                MovimientoCard(
                                    movimiento = mov,
                                    payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                                    recipientDisplayName = uiState.recipientDisplayNameFor(mov),
                                    isPending = false,
                                    actionsEnabled = !uiState.isSaving,
                                    onDuplicateClick = { onDuplicateMovimiento(mov) },
                                    onEditClick = {
                                        editingRecordUuid = mov.idUuid
                                        editingRecordIsPending = false
                                    },
                                    onDeleteClick = {
                                        deletingRecordUuid = mov.idUuid
                                        deletingRecordIsPending = false
                                    }
                                )
                            }
                        }
                    } else {
                        val syncedKeys = uiState.filteredSyncedKeys
                        itemsIndexed(
                            items = syncedList,
                            key = { index, _ -> syncedKeys[index] },
                            contentType = { _, _ -> "movimiento_card" }
                        ) { _, mov ->
                            MovimientoCard(
                                movimiento = mov,
                                payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                                recipientDisplayName = uiState.recipientDisplayNameFor(mov),
                                isPending = false,
                                actionsEnabled = !uiState.isSaving,
                                onDuplicateClick = { onDuplicateMovimiento(mov) },
                                onEditClick = {
                                    editingRecordUuid = mov.idUuid
                                    editingRecordIsPending = false
                                },
                                onDeleteClick = {
                                    deletingRecordUuid = mov.idUuid
                                    deletingRecordIsPending = false
                                }
                            )
                        }
                    }

                    item(key = "datos_bottom_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DatosFilterControls(
    uiState: DatosUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onYearSelected: (Int?) -> Unit,
    onMonthSelected: (String?) -> Unit,
    onPayerSelected: (String?) -> Unit,
    onSortOrderSelected: (DatosSortOrder) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val activeCount = uiState.activeFilterCount
            val filterLabel = if (activeCount > 0) {
                stringResource(R.string.datos_filters_count_label, activeCount)
            } else {
                stringResource(R.string.datos_filters_label)
            }
            FilterChip(
                selected = expanded || activeCount > 0,
                onClick = onToggleExpanded,
                leadingIcon = {
                    Icon(
                        imageVector = CuadraCasaIcons.FilterList,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                label = { Text(filterLabel) }
            )
            if (!expanded) {
                if (uiState.selectedFilter != MovimientoFilter.TODOS) {
                    FilterChip(
                        selected = true,
                        onClick = { onFilterSelected(MovimientoFilter.TODOS) },
                        label = { Text(uiState.selectedFilter.label) }
                    )
                }
                uiState.selectedYear?.let { year ->
                    FilterChip(
                        selected = true,
                        onClick = { onYearSelected(null) },
                        label = { Text(year.toString()) }
                    )
                }
                uiState.selectedMonth?.let { month ->
                    FilterChip(
                        selected = true,
                        onClick = { onMonthSelected(null) },
                        label = { Text(ResumenCalculator.formatMonthLabel(month)) }
                    )
                }
                uiState.selectedPayerEmail?.let { email ->
                    FilterChip(
                        selected = true,
                        onClick = { onPayerSelected(null) },
                        label = { Text(uiState.displayNameFor(email)) }
                    )
                }
                if (uiState.sortOrder != DatosSortOrder.RECIENTES) {
                    FilterChip(
                        selected = true,
                        onClick = { onSortOrderSelected(DatosSortOrder.RECIENTES) },
                        label = { Text(uiState.sortOrder.label) }
                    )
                }
            }
        }

        val reducedMotion = rememberReducedMotionEnabled()
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) EnterTransition.None else fadeIn() + expandVertically(),
            exit = if (reducedMotion) ExitTransition.None else fadeOut() + shrinkVertically()
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.datos_filter_type),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MovimientoFilter.entries.forEach { filter ->
                                FilterChip(
                                    selected = uiState.selectedFilter == filter,
                                    onClick = { onFilterSelected(filter) },
                                    label = { Text(filter.label) }
                                )
                            }
                        }
                    }

                    if (uiState.availableYears.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.datos_filter_year),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "year_all", contentType = "filter_chip") {
                                    FilterChip(
                                        selected = uiState.selectedYear == null,
                                        onClick = { onYearSelected(null) },
                                        label = {
                                            Text(stringResource(R.string.demo_mov_filter_all))
                                        }
                                    )
                                }
                                items(
                                    items = uiState.availableYears,
                                    key = { "year_$it" },
                                    contentType = { "filter_chip" }
                                ) { year ->
                                    FilterChip(
                                        selected = uiState.selectedYear == year,
                                        onClick = { onYearSelected(year) },
                                        label = { Text(year.toString()) }
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.availableMonths.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.datos_filter_month),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "month_all", contentType = "filter_chip") {
                                    FilterChip(
                                        selected = uiState.selectedMonth == null,
                                        onClick = { onMonthSelected(null) },
                                        label = {
                                            Text(stringResource(R.string.demo_mov_filter_all))
                                        }
                                    )
                                }
                                items(
                                    items = uiState.availableMonths,
                                    key = { "month_$it" },
                                    contentType = { "filter_chip" }
                                ) { month ->
                                    FilterChip(
                                        selected = uiState.selectedMonth == month,
                                        onClick = { onMonthSelected(month) },
                                        label = { Text(ResumenCalculator.formatMonthLabel(month)) }
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.availablePayers.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.datos_filter_person),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "payer_all", contentType = "filter_chip") {
                                    FilterChip(
                                        selected = uiState.selectedPayerEmail == null,
                                        onClick = { onPayerSelected(null) },
                                        label = {
                                            Text(stringResource(R.string.datos_filter_all_feminine))
                                        }
                                    )
                                }
                                items(
                                    items = uiState.availablePayers,
                                    key = { (email, _) -> "payer_${email.lowercase(Locale.ROOT)}" },
                                    contentType = { "filter_chip" }
                                ) { (email, displayName) ->
                                    FilterChip(
                                        selected = uiState.selectedPayerEmail
                                            .equals(email, ignoreCase = true),
                                        onClick = { onPayerSelected(email) },
                                        label = { Text(displayName) }
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.datos_filter_sort),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            DatosSortOrder.entries.forEach { order ->
                                FilterChip(
                                    selected = uiState.sortOrder == order,
                                    onClick = { onSortOrderSelected(order) },
                                    label = { Text(order.label) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DatosFilteredSubtotalStrip(uiState: DatosUiState, onClearFilters: () -> Unit) {
    val countLabel = pluralStringResource(
        R.plurals.datos_filtered_count,
        uiState.filteredCount,
        uiState.filteredCount
    )
    val summaryText = when (uiState.selectedFilter) {
        MovimientoFilter.GASTOS -> stringResource(
            R.string.datos_subtotal_expenses,
            ValidationUtils.formatClp(uiState.filteredGastosClp)
        )

        MovimientoFilter.INGRESOS -> stringResource(
            R.string.datos_subtotal_incomes,
            ValidationUtils.formatClp(uiState.filteredIngresosClp)
        )

        MovimientoFilter.TRANSFERENCIAS -> stringResource(
            R.string.datos_subtotal_transfers,
            ValidationUtils.formatClp(uiState.filteredTransferenciasClp)
        )

        MovimientoFilter.TODOS -> {
            val parts = buildList {
                if (uiState.filteredGastosClp > 0L) {
                    add(
                        stringResource(
                            R.string.datos_subtotal_part_expenses,
                            ValidationUtils.formatClp(uiState.filteredGastosClp)
                        )
                    )
                }
                if (uiState.filteredIngresosClp > 0L) {
                    add(
                        stringResource(
                            R.string.datos_subtotal_part_incomes,
                            ValidationUtils.formatClp(uiState.filteredIngresosClp)
                        )
                    )
                }
                if (uiState.filteredTransferenciasClp > 0L) {
                    add(
                        stringResource(
                            R.string.datos_subtotal_part_transfers,
                            ValidationUtils.formatClp(uiState.filteredTransferenciasClp)
                        )
                    )
                }
            }
            parts.joinToString(" · ").ifBlank { stringResource(R.string.datos_subtotal_zero) }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (uiState.hasActiveFilters) {
                TextButton(onClick = onClearFilters) {
                    Text(stringResource(R.string.datos_clear_short))
                }
            }
        }
    }
}

@Composable
private fun DailyGroupHeader(label: String, subtotal: String, isFirst: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirst) 2.dp else 8.dp, bottom = 0.dp)
            .semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = subtotal,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
