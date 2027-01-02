package cl.cuadracasa.app.ui.categories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.AdaptiveSegmentedSelector
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import kotlinx.coroutines.launch

private val CategoriasTipoOptions = listOf(
    TipoMovimiento.GASTO to R.string.demo_mov_filter_expenses,
    TipoMovimiento.INGRESO to R.string.demo_mov_filter_incomes
)

@Composable
fun CategoriasScreen(
    onShowSnackbar: (String) -> Unit,
    viewModel: CategoriasViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingCategory by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.loadCategories(force = false)
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
    }

    if (showAddDialog) {
        CategoryEditorDialog(
            title = stringResource(
                if (uiState.selectedTipo == TipoMovimiento.INGRESO) {
                    R.string.expense_new_income_category_title
                } else {
                    R.string.expense_new_expense_category_title
                }
            ),
            initialName = "",
            existingNames = uiState.activeCategories,
            isEditing = false,
            onDismiss = { showAddDialog = false },
            onConfirm = { newName ->
                viewModel.addCategory(newName)
                showAddDialog = false
            }
        )
    }

    editingCategory?.let { original ->
        CategoryEditorDialog(
            title = stringResource(R.string.categories_edit_title),
            initialName = original,
            existingNames = uiState.activeCategories.filterNot {
                it.equals(original, ignoreCase = true)
            },
            isEditing = true,
            onDismiss = { editingCategory = null },
            onConfirm = { newName ->
                viewModel.renameCategory(original, newName)
                editingCategory = null
            }
        )
    }

    deletingCategory?.let { category ->
        AlertDialog(
            onDismissRequest = { deletingCategory = null },
            title = { Text(stringResource(R.string.categories_delete_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.categories_delete_message, category))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCategory(category)
                        deletingCategory = null
                    }
                ) {
                    Text(
                        stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingCategory = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    val savingCategoriesA11y = stringResource(R.string.categories_saving_a11y)
    val savingCategoryA11y = stringResource(R.string.expense_saving_category_a11y)

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.loadCategories() },
        modifier = Modifier.fillMaxSize()
    ) {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            val bottomNavInset = LocalBottomNavigationInsetPadding.current
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 16.dp,
                        end = 16.dp,
                        bottom = 88.dp + bottomNavInset
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "categories_header", contentType = "header") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.categories_header_title),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = stringResource(
                                    R.string.categories_count_of_max,
                                    uiState.activeCategories.size,
                                    Constants.MAX_CATEGORIES_PER_TYPE
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    item(key = "categories_tipo_selector", contentType = "selector") {
                        AdaptiveSegmentedSelector(
                            options = CategoriasTipoOptions,
                            selectedOption = CategoriasTipoOptions.first {
                                it.first == uiState.selectedTipo
                            },
                            onSelect = { (tipo, _) -> viewModel.onTipoSelected(tipo) },
                            labelFor = { (_, labelRes) -> stringResource(labelRes) }
                        )
                    }

                    if (uiState.isSaving) {
                        item(key = "categories_saving", contentType = "progress") {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = savingCategoriesA11y
                                    }
                            )
                        }
                    }

                    uiState.errorMessage?.let { error ->
                        item(key = "categories_error", contentType = "error") {
                            ErrorBannerCard(message = error)
                        }
                    }

                    if (uiState.activeCategories.isEmpty() && !uiState.isLoading) {
                        item(key = "categories_empty", contentType = "empty") {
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
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = CuadraCasaIcons.Category,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.categories_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.activeCategories.isNotEmpty()) {
                        item(key = "categories_list_card", contentType = "card") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    uiState.activeCategories.forEachIndexed { index, category ->
                                        if (index > 0) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    start = 16.dp,
                                                    end = 4.dp,
                                                    top = 6.dp,
                                                    bottom = 6.dp
                                                ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = category,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            val editLabel = stringResource(
                                                R.string.movimiento_card_action_edit,
                                                category
                                            )
                                            PlainTooltipBox(tooltip = editLabel) {
                                                IconButton(
                                                    onClick = { editingCategory = category },
                                                    enabled = !uiState.isSaving
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Edit,
                                                        contentDescription = editLabel
                                                    )
                                                }
                                            }
                                            if (uiState.canRemove) {
                                                val deleteLabel = stringResource(
                                                    R.string.movimiento_card_action_delete,
                                                    category
                                                )
                                                PlainTooltipBox(tooltip = deleteLabel) {
                                                    IconButton(
                                                        onClick = { deletingCategory = category },
                                                        enabled = !uiState.isSaving
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Delete,
                                                            contentDescription = deleteLabel,
                                                            tint = MaterialTheme.colorScheme.error
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!uiState.canAddMore) {
                        item(key = "categories_limit_hint", contentType = "hint") {
                            Text(
                                text = stringResource(
                                    R.string.categories_limit_reached,
                                    Constants.MAX_CATEGORIES_PER_TYPE
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (uiState.canAddMore) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            if (!uiState.isLoading && !uiState.isSaving) {
                                showAddDialog = true
                            }
                        },
                        icon = {
                            if (uiState.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null
                                )
                            }
                        },
                        text = {
                            Text(
                                stringResource(
                                    if (uiState.isSaving) {
                                        R.string.categories_fab_saving
                                    } else {
                                        R.string.categories_fab_add
                                    }
                                )
                            )
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(
                                start = 16.dp,
                                top = 16.dp,
                                end = 16.dp,
                                bottom = 16.dp + bottomNavInset
                            )
                            .let { mod ->
                                if (uiState.isSaving) {
                                    mod.semantics { contentDescription = savingCategoryA11y }
                                } else {
                                    mod
                                }
                            }
                    )
                }
            }
        }
    }
}

@Composable
internal fun CategoryEditorDialog(
    title: String,
    initialName: String,
    existingNames: List<String>,
    isEditing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    placeholder: String = stringResource(R.string.expense_new_expense_category_placeholder)
) {
    var nameText by rememberSaveable(initialName) { mutableStateOf(initialName) }
    val trimmed = nameText.trim()
    val isDuplicate = existingNames.any { it.equals(trimmed, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text(stringResource(R.string.categories_editor_name_label)) },
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    isError = trimmed.isNotEmpty() && isDuplicate,
                    supportingText = when {
                        isDuplicate -> {
                            { Text(stringResource(R.string.categories_editor_duplicate)) }
                        }

                        isEditing -> {
                            { Text(stringResource(R.string.categories_editor_rename_hint)) }
                        }

                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmed.isNotEmpty() && !isDuplicate,
                onClick = { onConfirm(trimmed) }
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
