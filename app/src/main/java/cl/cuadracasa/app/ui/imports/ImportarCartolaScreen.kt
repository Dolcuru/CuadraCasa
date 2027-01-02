package cl.cuadracasa.app.ui.imports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.domain.logic.statements.ParsedStatementMovement
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlinx.coroutines.launch

private val STATEMENT_MIME_TYPES = arrayOf(
    "application/pdf",
    "text/*",
    "application/csv",
    "application/vnd.ms-excel"
)

@Composable
fun ImportarCartolaScreen(
    onShowSnackbar: (String) -> Unit,
    viewModel: ImportarCartolaViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    var editingCategoryItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSkippedDialog by rememberSaveable { mutableStateOf(false) }
    var showCsvHelpSheet by rememberSaveable { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.processSelectedFiles(uris)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadContext()
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
    }

    ImportarCartolaOverlayDialogs(
        uiState = uiState,
        editingCategoryItemId = editingCategoryItemId,
        showSkippedDialog = showSkippedDialog,
        showCsvHelpSheet = showCsvHelpSheet,
        onDismissCategory = { editingCategoryItemId = null },
        onSelectCategory = { itemId, chosen ->
            viewModel.updateItemCategory(itemId, chosen)
            editingCategoryItemId = null
        },
        onDismissSkipped = { showSkippedDialog = false },
        onDismissCsvHelp = { showCsvHelpSheet = false }
    )

    ImportarCartolaContent(
        uiState = uiState,
        onSelectFiles = { filePicker.launch(STATEMENT_MIME_TYPES) },
        onClearLoadedFiles = viewModel::clearLoadedFiles,
        onOpenCsvGuide = {
            viewModel.onCsvGuideOpened()
            showCsvHelpSheet = true
        },
        onShowSkipped = { showSkippedDialog = true },
        onSelectPayer = viewModel::setSelectedPayer,
        onSelectModoReparto = viewModel::setModoReparto,
        onSelectFilter = viewModel::setFilter,
        onSetVisibleItemsSelected = viewModel::setVisibleItemsSelected,
        onToggleItemSelected = viewModel::toggleItemSelected,
        onEditItemCategory = { editingCategoryItemId = it },
        onImportSelected = viewModel::importSelected
    )
}

@Composable
internal fun ImportarCartolaContent(
    uiState: ImportarCartolaUiState,
    isExpanded: Boolean = rememberIsExpandedWidth(),
    onSelectFiles: () -> Unit = {},
    onClearLoadedFiles: () -> Unit = {},
    onOpenCsvGuide: () -> Unit = {},
    onShowSkipped: () -> Unit = {},
    onSelectPayer: (String) -> Unit = {},
    onSelectModoReparto: (ModoReparto) -> Unit = {},
    onSelectFilter: (ImportMovementFilter) -> Unit = {},
    onSetVisibleItemsSelected: (Boolean) -> Unit = {},
    onToggleItemSelected: (String) -> Unit = {},
    onEditItemCategory: (String) -> Unit = {},
    onImportSelected: () -> Unit = {}
) {
    val selectedCount = uiState.selectedItems.size
    val busy = uiState.isReadingFiles || uiState.isImporting
    val stackCompact = rememberShouldStackCompact()
    val bottomNavInset = LocalBottomNavigationInsetPadding.current

    if (isExpanded && uiState.items.isNotEmpty()) {
        AdaptiveContentContainer(maxWidth = 1200.dp) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(top = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        importSummaryAndPickerItems(
                            uiState = uiState,
                            busy = busy,
                            stackCompact = stackCompact,
                            actions = ImportSummaryActions(
                                onSelectFiles = onSelectFiles,
                                onClearLoadedFiles = onClearLoadedFiles,
                                onOpenCsvGuide = onOpenCsvGuide,
                                onShowSkipped = onShowSkipped,
                                onSelectPayer = onSelectPayer,
                                onSelectModoReparto = onSelectModoReparto,
                                onSelectFilter = onSelectFilter,
                                onSetVisibleItemsSelected = onSetVisibleItemsSelected
                            )
                        )
                    }
                    ImportConfirmBottomBar(
                        selectedCount = selectedCount,
                        busy = busy,
                        importProgressText = uiState.importProgressText,
                        bottomNavInset = bottomNavInset,
                        onImportSelected = onImportSelected
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(
                        top = 16.dp,
                        bottom = 16.dp + bottomNavInset
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    importMovementListItems(
                        filteredItems = uiState.filteredItems,
                        busy = busy,
                        stackCompact = stackCompact,
                        onToggleItemSelected = onToggleItemSelected,
                        onEditItemCategory = onEditItemCategory
                    )
                }
            }
        }
    } else {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            Column(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 16.dp,
                        end = 16.dp,
                        bottom = 16.dp + if (uiState.items.isEmpty()) bottomNavInset else 0.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    importSummaryAndPickerItems(
                        uiState = uiState,
                        busy = busy,
                        stackCompact = stackCompact,
                        actions = ImportSummaryActions(
                            onSelectFiles = onSelectFiles,
                            onClearLoadedFiles = onClearLoadedFiles,
                            onOpenCsvGuide = onOpenCsvGuide,
                            onShowSkipped = onShowSkipped,
                            onSelectPayer = onSelectPayer,
                            onSelectModoReparto = onSelectModoReparto,
                            onSelectFilter = onSelectFilter,
                            onSetVisibleItemsSelected = onSetVisibleItemsSelected
                        )
                    )

                    if (uiState.items.isNotEmpty()) {
                        importMovementListItems(
                            filteredItems = uiState.filteredItems,
                            busy = busy,
                            stackCompact = stackCompact,
                            onToggleItemSelected = onToggleItemSelected,
                            onEditItemCategory = onEditItemCategory
                        )
                    }
                }

                if (uiState.items.isNotEmpty()) {
                    ImportConfirmBottomBar(
                        selectedCount = selectedCount,
                        busy = busy,
                        importProgressText = uiState.importProgressText,
                        bottomNavInset = bottomNavInset,
                        onImportSelected = onImportSelected
                    )
                }
            }
        }
    }
}

private data class ImportSummaryActions(
    val onSelectFiles: () -> Unit,
    val onClearLoadedFiles: () -> Unit,
    val onOpenCsvGuide: () -> Unit,
    val onShowSkipped: () -> Unit,
    val onSelectPayer: (String) -> Unit,
    val onSelectModoReparto: (ModoReparto) -> Unit,
    val onSelectFilter: (ImportMovementFilter) -> Unit,
    val onSetVisibleItemsSelected: (Boolean) -> Unit
)

private fun LazyListScope.importSummaryAndPickerItems(
    uiState: ImportarCartolaUiState,
    busy: Boolean,
    stackCompact: Boolean,
    actions: ImportSummaryActions
) {
    item(key = "import_file_picker", contentType = "file_picker_card") {
        ImportFilePickerCard(
            activeHouseName = uiState.activeHouseName,
            hasLoadedItems = uiState.items.isNotEmpty(),
            canClearLoadedFiles = uiState.items.isNotEmpty() || uiState.warnings.isNotEmpty(),
            isReadingFiles = uiState.isReadingFiles,
            busy = busy,
            onSelectFiles = actions.onSelectFiles,
            onClearLoadedFiles = actions.onClearLoadedFiles,
            onOpenCsvGuide = actions.onOpenCsvGuide
        )
    }

    uiState.errorMessage?.let { err ->
        item(key = "import_error", contentType = "error_banner") {
            ErrorBannerCard(message = err)
        }
    }

    if (uiState.warnings.isNotEmpty()) {
        item(key = "import_warnings", contentType = "warning_banner") {
            ErrorBannerCard(message = uiState.warnings.joinToString("\n"))
        }
    }

    uiState.lastImportSummary?.let { summary ->
        item(key = "import_last_summary", contentType = "summary_card") {
            ImportLastSummaryBanner(summary = summary)
        }
    }

    if (uiState.items.isNotEmpty()) {
        item(key = "import_batch_summary", contentType = "batch_summary_card") {
            ImportBatchSummaryCard(
                uiState = uiState,
                busy = busy,
                stackCompact = stackCompact,
                onShowSkipped = actions.onShowSkipped,
                onSelectPayer = actions.onSelectPayer,
                onSelectModoReparto = actions.onSelectModoReparto,
                onSelectFilter = actions.onSelectFilter,
                onSetVisibleItemsSelected = actions.onSetVisibleItemsSelected
            )
        }
    }
}

private fun LazyListScope.importMovementListItems(
    filteredItems: List<ParsedStatementMovement>,
    busy: Boolean,
    stackCompact: Boolean,
    onToggleItemSelected: (String) -> Unit,
    onEditItemCategory: (String) -> Unit
) {
    itemsIndexed(
        items = filteredItems,
        key = { _, item -> item.idUuid },
        contentType = { _, _ -> "import_row" }
    ) { index, item ->
        if (index > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        ImportMovementRow(
            item = item,
            enabled = !busy,
            stackCompact = stackCompact,
            onToggle = { onToggleItemSelected(item.idUuid) },
            onEditCategory = { onEditItemCategory(item.idUuid) }
        )
    }

    item(key = "bottom_spacer", contentType = "spacer") {
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun ImportarCartolaOverlayDialogs(
    uiState: ImportarCartolaUiState,
    editingCategoryItemId: String?,
    showSkippedDialog: Boolean,
    showCsvHelpSheet: Boolean,
    onDismissCategory: () -> Unit,
    onSelectCategory: (String, String) -> Unit,
    onDismissSkipped: () -> Unit,
    onDismissCsvHelp: () -> Unit
) {
    val editingCategoryItem = editingCategoryItemId?.let { id ->
        uiState.items.firstOrNull { it.idUuid == id }
    }
    editingCategoryItem?.let { item ->
        val categories = if (item.tipoMovimiento == TipoMovimiento.INGRESO) {
            uiState.incomeCategories
        } else {
            uiState.expenseCategories
        }
        CategoryPickerDialog(
            itemDescription = item.descripcion,
            currentCategory = item.categoria,
            categories = categories,
            onDismiss = onDismissCategory,
            onSelect = { chosen -> onSelectCategory(item.idUuid, chosen) }
        )
    }

    if (showSkippedDialog) {
        SkippedLinesDialog(
            skipped = uiState.skippedLines,
            onDismiss = onDismissSkipped
        )
    }

    if (showCsvHelpSheet) {
        CsvExportHelpBottomSheet(onDismiss = onDismissCsvHelp)
    }
}

@Composable
private fun ImportLastSummaryBanner(summary: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.semanticColors.positiveContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.semanticColors.onPositiveContainer
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.semanticColors.onPositiveContainer
            )
        }
    }
}
