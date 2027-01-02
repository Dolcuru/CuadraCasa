package cl.cuadracasa.app.ui.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.ShareCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.domain.logic.ArchiveHistoryPlanner
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.components.CenteredLoadingState
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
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
    focusSearchEvents: Flow<Unit> = emptyFlow(),
    viewModel: DatosViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchFocusRequester = remember { FocusRequester() }
    var pendingFocusSearch by remember { mutableStateOf(false) }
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
    val editingRecord = resolveRecord(uiState, editingRecordUuid, editingRecordIsPending)
    val deletingRecord = resolveRecord(uiState, deletingRecordUuid, deletingRecordIsPending)

    DatosScreenEffects(
        viewModel = viewModel,
        onShowSnackbar = onShowSnackbar,
        onShowActionSnackbar = onShowActionSnackbar
    )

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
        DatosDeleteConfirmDialog(
            movimiento = target.movimiento,
            isPending = target.isPending,
            onDismiss = { deletingRecordUuid = null },
            onConfirm = {
                if (target.isPending) {
                    viewModel.deletePending(target.movimiento)
                } else {
                    viewModel.deleteSynced(target.movimiento)
                }
                deletingRecordUuid = null
            }
        )
    }

    val isInitialLoading = !uiState.hasLoadedOnce &&
        (uiState.isLoading || uiState.errorMessage == null) &&
        uiState.syncedMovimientos.isEmpty() &&
        uiState.pendingMovimientos.isEmpty()

    LaunchedEffect(focusSearchEvents) {
        focusSearchEvents.collect {
            pendingFocusSearch = true
        }
    }

    LaunchedEffect(pendingFocusSearch, isInitialLoading) {
        if (pendingFocusSearch && !isInitialLoading) {
            pendingFocusSearch = false
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading && !isInitialLoading,
        onRefresh = { viewModel.refresh() },
        modifier = Modifier.fillMaxSize()
    ) {
        if (isInitialLoading) {
            CenteredLoadingState(message = stringResource(R.string.datos_loading_records))
        } else {
            DatosContentList(
                uiState = uiState,
                showArchiveHint = showArchiveHint,
                filtersExpanded = filtersExpanded,
                searchFocusRequester = searchFocusRequester,
                onDismissArchiveHint = { dismissArchiveHint = true },
                onToggleFilters = { filtersExpanded = !filtersExpanded },
                onEditRecord = { uuid, isPending ->
                    editingRecordUuid = uuid
                    editingRecordIsPending = isPending
                },
                onDeleteRecord = { uuid, isPending ->
                    deletingRecordUuid = uuid
                    deletingRecordIsPending = isPending
                },
                onDuplicateMovimiento = onDuplicateMovimiento,
                onNavigateToRegistrar = onNavigateToRegistrar,
                onNavigateToConfiguracion = onNavigateToConfiguracion,
                onExportCsv = viewModel::exportFilteredCsv,
                onSearchQueryChanged = viewModel::onSearchQueryChanged,
                onFilterSelected = viewModel::onFilterSelected,
                onYearSelected = viewModel::onYearSelected,
                onMonthSelected = viewModel::onMonthSelected,
                onPayerSelected = viewModel::onPayerSelected,
                onSortOrderSelected = viewModel::onSortOrderSelected,
                onClearFilters = viewModel::clearFilters
            )
        }
    }
}

@Composable
private fun DatosScreenEffects(
    viewModel: DatosViewModel,
    onShowSnackbar: (String) -> Unit,
    onShowActionSnackbar: (String, String, () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val currentOnShowActionSnackbar by rememberUpdatedState(onShowActionSnackbar)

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
}

@Composable
internal fun DatosContentList(
    uiState: DatosUiState,
    isExpanded: Boolean = rememberIsExpandedWidth(),
    showArchiveHint: Boolean = false,
    filtersExpanded: Boolean = false,
    searchFocusRequester: FocusRequester? = null,
    onDismissArchiveHint: () -> Unit = {},
    onToggleFilters: () -> Unit = {},
    onEditRecord: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteRecord: (String, Boolean) -> Unit = { _, _ -> },
    onDuplicateMovimiento: (Movimiento) -> Unit = {},
    onNavigateToRegistrar: () -> Unit = {},
    onNavigateToConfiguracion: () -> Unit = {},
    onExportCsv: () -> Unit = {},
    onSearchQueryChanged: (String) -> Unit = {},
    onFilterSelected: (MovimientoFilter) -> Unit = {},
    onYearSelected: (Int?) -> Unit = {},
    onMonthSelected: (String?) -> Unit = {},
    onPayerSelected: (String?) -> Unit = {},
    onSortOrderSelected: (DatosSortOrder) -> Unit = {},
    onClearFilters: () -> Unit = {}
) {
    val stackCompact = rememberShouldStackCompact()
    val savingChangesA11y = stringResource(R.string.datos_saving_changes_a11y)
    val bottomNavInset = LocalBottomNavigationInsetPadding.current

    if (isExpanded) {
        AdaptiveContentContainer(maxWidth = 1200.dp) {
            val panePadding = PaddingValues(top = 16.dp, bottom = 16.dp + bottomNavInset)
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                DatosControlsColumn(
                    uiState = uiState,
                    showArchiveHint = showArchiveHint,
                    filtersExpanded = filtersExpanded,
                    savingChangesA11y = savingChangesA11y,
                    contentPadding = panePadding,
                    searchFocusRequester = searchFocusRequester,
                    onDismissArchiveHint = onDismissArchiveHint,
                    onToggleFilters = onToggleFilters,
                    onNavigateToConfiguracion = onNavigateToConfiguracion,
                    onExportCsv = onExportCsv,
                    onSearchQueryChanged = onSearchQueryChanged,
                    onFilterSelected = onFilterSelected,
                    onYearSelected = onYearSelected,
                    onMonthSelected = onMonthSelected,
                    onPayerSelected = onPayerSelected,
                    onSortOrderSelected = onSortOrderSelected,
                    onClearFilters = onClearFilters,
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                )
                DatosMovementsColumn(
                    uiState = uiState,
                    stackCompact = stackCompact,
                    contentPadding = panePadding,
                    onEditRecord = onEditRecord,
                    onDeleteRecord = onDeleteRecord,
                    onDuplicateMovimiento = onDuplicateMovimiento,
                    onNavigateToRegistrar = onNavigateToRegistrar,
                    onClearFilters = onClearFilters,
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                )
            }
        }
    } else {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp + bottomNavInset
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                datosControlItems(
                    uiState = uiState,
                    showArchiveHint = showArchiveHint,
                    filtersExpanded = filtersExpanded,
                    savingChangesA11y = savingChangesA11y,
                    actions = DatosControlActions(
                        searchFocusRequester = searchFocusRequester,
                        onDismissArchiveHint = onDismissArchiveHint,
                        onToggleFilters = onToggleFilters,
                        onNavigateToConfiguracion = onNavigateToConfiguracion,
                        onExportCsv = onExportCsv,
                        onSearchQueryChanged = onSearchQueryChanged,
                        onFilterSelected = onFilterSelected,
                        onYearSelected = onYearSelected,
                        onMonthSelected = onMonthSelected,
                        onPayerSelected = onPayerSelected,
                        onSortOrderSelected = onSortOrderSelected,
                        onClearFilters = onClearFilters
                    )
                )
                datosMovementItems(
                    uiState = uiState,
                    stackCompact = stackCompact,
                    actions = DatosMovementActions(
                        onEditRecord = onEditRecord,
                        onDeleteRecord = onDeleteRecord,
                        onDuplicateMovimiento = onDuplicateMovimiento,
                        onNavigateToRegistrar = onNavigateToRegistrar,
                        onClearFilters = onClearFilters
                    )
                )
                item(key = "datos_bottom_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

private data class DatosControlActions(
    val searchFocusRequester: FocusRequester?,
    val onDismissArchiveHint: () -> Unit,
    val onToggleFilters: () -> Unit,
    val onNavigateToConfiguracion: () -> Unit,
    val onExportCsv: () -> Unit,
    val onSearchQueryChanged: (String) -> Unit,
    val onFilterSelected: (MovimientoFilter) -> Unit,
    val onYearSelected: (Int?) -> Unit,
    val onMonthSelected: (String?) -> Unit,
    val onPayerSelected: (String?) -> Unit,
    val onSortOrderSelected: (DatosSortOrder) -> Unit,
    val onClearFilters: () -> Unit
)

private data class DatosMovementActions(
    val onEditRecord: (String, Boolean) -> Unit,
    val onDeleteRecord: (String, Boolean) -> Unit,
    val onDuplicateMovimiento: (Movimiento) -> Unit,
    val onNavigateToRegistrar: () -> Unit,
    val onClearFilters: () -> Unit
)

@Composable
private fun DatosControlsColumn(
    uiState: DatosUiState,
    showArchiveHint: Boolean,
    filtersExpanded: Boolean,
    savingChangesA11y: String,
    contentPadding: PaddingValues,
    searchFocusRequester: FocusRequester?,
    onDismissArchiveHint: () -> Unit,
    onToggleFilters: () -> Unit,
    onNavigateToConfiguracion: () -> Unit,
    onExportCsv: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onYearSelected: (Int?) -> Unit,
    onMonthSelected: (String?) -> Unit,
    onPayerSelected: (String?) -> Unit,
    onSortOrderSelected: (DatosSortOrder) -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.imePadding(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        datosControlItems(
            uiState = uiState,
            showArchiveHint = showArchiveHint,
            filtersExpanded = filtersExpanded,
            savingChangesA11y = savingChangesA11y,
            actions = DatosControlActions(
                searchFocusRequester = searchFocusRequester,
                onDismissArchiveHint = onDismissArchiveHint,
                onToggleFilters = onToggleFilters,
                onNavigateToConfiguracion = onNavigateToConfiguracion,
                onExportCsv = onExportCsv,
                onSearchQueryChanged = onSearchQueryChanged,
                onFilterSelected = onFilterSelected,
                onYearSelected = onYearSelected,
                onMonthSelected = onMonthSelected,
                onPayerSelected = onPayerSelected,
                onSortOrderSelected = onSortOrderSelected,
                onClearFilters = onClearFilters
            )
        )
        item(key = "datos_controls_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DatosMovementsColumn(
    uiState: DatosUiState,
    stackCompact: Boolean,
    contentPadding: PaddingValues,
    onEditRecord: (String, Boolean) -> Unit,
    onDeleteRecord: (String, Boolean) -> Unit,
    onDuplicateMovimiento: (Movimiento) -> Unit,
    onNavigateToRegistrar: () -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        datosMovementItems(
            uiState = uiState,
            stackCompact = stackCompact,
            actions = DatosMovementActions(
                onEditRecord = onEditRecord,
                onDeleteRecord = onDeleteRecord,
                onDuplicateMovimiento = onDuplicateMovimiento,
                onNavigateToRegistrar = onNavigateToRegistrar,
                onClearFilters = onClearFilters
            )
        )
        item(key = "datos_movements_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private fun LazyListScope.datosControlItems(
    uiState: DatosUiState,
    showArchiveHint: Boolean,
    filtersExpanded: Boolean,
    savingChangesA11y: String,
    actions: DatosControlActions
) {
    item(key = "datos_header", contentType = "header") {
        DatosHeaderRow(
            syncedCount = uiState.filteredSynced.size,
            pendingCount = uiState.filteredPending.size,
            showExportCsv = uiState.filteredCount > 0,
            onExportCsv = actions.onExportCsv
        )
    }

    if (showArchiveHint) {
        item(key = "archive_hint_banner", contentType = "archive_hint_banner") {
            DatosArchiveHintBanner(
                onHide = actions.onDismissArchiveHint,
                onGoToSettings = actions.onNavigateToConfiguracion
            )
        }
    }

    item(key = "datos_search", contentType = "search_field") {
        DatosSearchField(
            searchQuery = uiState.searchQuery,
            onSearchQueryChanged = actions.onSearchQueryChanged,
            focusRequester = actions.searchFocusRequester
        )
    }

    item(key = "datos_filters", contentType = "filter_controls") {
        DatosFilterControls(
            uiState = uiState,
            expanded = filtersExpanded,
            onToggleExpanded = actions.onToggleFilters,
            onFilterSelected = actions.onFilterSelected,
            onYearSelected = actions.onYearSelected,
            onMonthSelected = actions.onMonthSelected,
            onPayerSelected = actions.onPayerSelected,
            onSortOrderSelected = actions.onSortOrderSelected
        )
    }

    if (uiState.filteredCount > 0 || uiState.hasActiveFilters) {
        item(key = "datos_subtotal", contentType = "subtotal_strip") {
            DatosFilteredSubtotalStrip(
                uiState = uiState,
                onClearFilters = actions.onClearFilters
            )
        }
    }

    if (uiState.isSaving) {
        item(key = "datos_saving", contentType = "saving_indicator") {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = savingChangesA11y }
            )
        }
    }

    uiState.errorMessage?.let { error ->
        item(key = "datos_error", contentType = "error_banner") {
            ErrorBannerCard(message = error)
        }
    }
}

private fun LazyListScope.datosMovementItems(
    uiState: DatosUiState,
    stackCompact: Boolean,
    actions: DatosMovementActions
) {
    val pendingList = uiState.filteredPending
    val syncedList = uiState.filteredSynced

    if (pendingList.isNotEmpty()) {
        datosPendingSection(
            uiState = uiState,
            stackCompact = stackCompact,
            onDuplicateMovimiento = actions.onDuplicateMovimiento,
            onEditRecord = { actions.onEditRecord(it, true) },
            onDeleteRecord = { actions.onDeleteRecord(it, true) }
        )
    }

    if (syncedList.isEmpty() && pendingList.isEmpty() && !uiState.isLoading) {
        item(key = "empty_state", contentType = "empty_state") {
            DatosEmptyStateCard(
                hasFilters = uiState.hasActiveFilters,
                onClearFilters = actions.onClearFilters,
                onNavigateToRegistrar = actions.onNavigateToRegistrar
            )
        }
    } else {
        datosSyncedSection(
            uiState = uiState,
            stackCompact = stackCompact,
            onDuplicateMovimiento = actions.onDuplicateMovimiento,
            onEditRecord = { actions.onEditRecord(it, false) },
            onDeleteRecord = { actions.onDeleteRecord(it, false) }
        )
    }
}

private fun LazyListScope.datosPendingSection(
    uiState: DatosUiState,
    stackCompact: Boolean,
    onDuplicateMovimiento: (Movimiento) -> Unit,
    onEditRecord: (String) -> Unit,
    onDeleteRecord: (String) -> Unit
) {
    val pendingList = uiState.filteredPending
    item(key = "pending_header", contentType = "section_header") {
        Text(
            text = stringResource(R.string.datos_local_pending_header, pendingList.size),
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
            stackCompact = stackCompact,
            onDuplicateClick = { onDuplicateMovimiento(mov) },
            onEditClick = { onEditRecord(mov.idUuid) },
            onDeleteClick = { onDeleteRecord(mov.idUuid) }
        )
    }
    item(key = "pending_divider", contentType = "divider") {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    }
}

private fun LazyListScope.datosSyncedSection(
    uiState: DatosUiState,
    stackCompact: Boolean,
    onDuplicateMovimiento: (Movimiento) -> Unit,
    onEditRecord: (String) -> Unit,
    onDeleteRecord: (String) -> Unit
) {
    if (uiState.sortOrder == DatosSortOrder.RECIENTES) {
        uiState.groupedSyncedByDay.forEachIndexed { groupIndex, group ->
            item(key = "day_header_${group.fechaIso}", contentType = "day_header") {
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
                    stackCompact = stackCompact,
                    onDuplicateClick = { onDuplicateMovimiento(mov) },
                    onEditClick = { onEditRecord(mov.idUuid) },
                    onDeleteClick = { onDeleteRecord(mov.idUuid) }
                )
            }
        }
    } else {
        val syncedKeys = uiState.filteredSyncedKeys
        itemsIndexed(
            items = uiState.filteredSynced,
            key = { index, _ -> syncedKeys[index] },
            contentType = { _, _ -> "movimiento_card" }
        ) { _, mov ->
            MovimientoCard(
                movimiento = mov,
                payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                recipientDisplayName = uiState.recipientDisplayNameFor(mov),
                isPending = false,
                actionsEnabled = !uiState.isSaving,
                stackCompact = stackCompact,
                onDuplicateClick = { onDuplicateMovimiento(mov) },
                onEditClick = { onEditRecord(mov.idUuid) },
                onDeleteClick = { onDeleteRecord(mov.idUuid) }
            )
        }
    }
}

private fun resolveRecord(
    uiState: DatosUiState,
    recordUuid: String?,
    isPending: Boolean
): EditingRecord? {
    val uuid = recordUuid ?: return null
    val source = if (isPending) uiState.pendingMovimientos else uiState.syncedMovimientos
    return source.firstOrNull { it.idUuid == uuid }?.let { EditingRecord(it, isPending) }
}
