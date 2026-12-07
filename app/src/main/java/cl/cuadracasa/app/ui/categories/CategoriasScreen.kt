package cl.cuadracasa.app.ui.categories

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer

private val CategoriasTipoOptions = listOf(
    TipoMovimiento.GASTO to "Gastos",
    TipoMovimiento.INGRESO to "Ingresos"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriasScreen(
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    viewModel: CategoriasViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<String?>(null) }
    var deletingCategory by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.loadCategories(onRequireReauth, force = false)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    if (showAddDialog) {
        val typeLabel = if (uiState.selectedTipo == TipoMovimiento.INGRESO) "ingreso" else "gasto"
        CategoryEditorDialog(
            title = "Nueva categoría de $typeLabel",
            initialName = "",
            existingNames = uiState.activeCategories,
            isEditing = false,
            onDismiss = { showAddDialog = false },
            onConfirm = { newName ->
                viewModel.addCategory(newName, onRequireReauth)
                showAddDialog = false
            }
        )
    }

    editingCategory?.let { original ->
        CategoryEditorDialog(
            title = "Editar categoría",
            initialName = original,
            existingNames = uiState.activeCategories.filterNot {
                it.equals(original, ignoreCase = true)
            },
            isEditing = true,
            onDismiss = { editingCategory = null },
            onConfirm = { newName ->
                viewModel.renameCategory(original, newName, onRequireReauth)
                editingCategory = null
            }
        )
    }

    deletingCategory?.let { category ->
        AlertDialog(
            onDismissRequest = { deletingCategory = null },
            title = { Text("Eliminar categoría") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "¿Seguro que deseas eliminar \"$category\"? " +
                            "Los movimientos ya registrados mantendrán su categoría anterior."
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteCategory(category, onRequireReauth)
                        deletingCategory = null
                    }
                ) {
                    Text("Eliminar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingCategory = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.loadCategories(onRequireReauth) },
        modifier = Modifier.fillMaxSize()
    ) {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 16.dp,
                        end = 16.dp,
                        bottom = 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Categorías del hogar",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = "${uiState.activeCategories.size} de " +
                                    "${Constants.MAX_CATEGORIES_PER_TYPE} categorías",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    item {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            CategoriasTipoOptions.forEachIndexed { index, (tipo, label) ->
                                SegmentedButton(
                                    selected = uiState.selectedTipo == tipo,
                                    onClick = { viewModel.onTipoSelected(tipo) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = CategoriasTipoOptions.size
                                    ),
                                    label = {
                                        Text(
                                            text = label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (uiState.isSaving) {
                        item {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = "Guardando categorías"
                                    }
                            )
                        }
                    }

                    uiState.errorMessage?.let { error ->
                        item { ErrorBannerCard(message = error) }
                    }

                    if (uiState.activeCategories.isEmpty() && !uiState.isLoading) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant
                                ),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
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
                                        imageVector = Icons.Default.Category,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = "Aún no hay categorías registradas en este tipo.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.activeCategories.isNotEmpty()) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant
                                ),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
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
                                            IconButton(
                                                onClick = { editingCategory = category },
                                                enabled = !uiState.isSaving
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "Editar $category"
                                                )
                                            }
                                            if (uiState.canRemove) {
                                                IconButton(
                                                    onClick = { deletingCategory = category },
                                                    enabled = !uiState.isSaving
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Delete,
                                                        contentDescription = "Eliminar $category",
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

                    if (!uiState.canAddMore) {
                        item {
                            Text(
                                text = "Se alcanzó el límite de " +
                                    "${Constants.MAX_CATEGORIES_PER_TYPE} categorías.",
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
                            Text(if (uiState.isSaving) "Guardando…" else "Agregar categoría")
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(16.dp)
                            .let { mod ->
                                if (uiState.isSaving) {
                                    mod.semantics { contentDescription = "Guardando categoría" }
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
    placeholder: String = "Ej: Mascotas"
) {
    var nameText by remember(initialName) { mutableStateOf(initialName) }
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
                    label = { Text("Nombre de categoría") },
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    isError = trimmed.isNotEmpty() && isDuplicate,
                    supportingText = when {
                        isDuplicate -> {
                            { Text("Ya existe una categoría con ese nombre") }
                        }

                        isEditing -> {
                            {
                                Text(
                                    "Se actualizará en los movimientos y en el presupuesto del mes."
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
                enabled = trimmed.isNotEmpty() && !isDuplicate,
                onClick = { onConfirm(trimmed) }
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
