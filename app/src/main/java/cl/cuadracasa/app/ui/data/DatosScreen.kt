package cl.cuadracasa.app.ui.data

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TableRows
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer

private data class EditingRecord(val movimiento: Movimiento, val isPending: Boolean)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DatosScreen(
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    viewModel: DatosViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var editingRecord by remember { mutableStateOf<EditingRecord?>(null) }
    var deletingRecord by remember { mutableStateOf<EditingRecord?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refresh(onRequireReauth, force = false)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    editingRecord?.let { target ->
        MovimientoEditorDialog(
            initial = target.movimiento,
            integrantes = uiState.integrantes,
            expenseCategories = uiState.expenseCategories,
            incomeCategories = uiState.incomeCategories,
            onDismiss = { editingRecord = null },
            onSave = { updated ->
                if (target.isPending) {
                    viewModel.updatePending(updated)
                } else {
                    viewModel.updateSynced(updated, onRequireReauth)
                }
                editingRecord = null
            }
        )
    }

    deletingRecord?.let { target ->
        val mov = target.movimiento
        val titleText = mov.descripcion.ifBlank { mov.categoria }
        AlertDialog(
            onDismissRequest = { deletingRecord = null },
            title = { Text("Eliminar registro") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "¿Seguro que deseas eliminar \"$titleText\" (${ValidationUtils.formatClp(
                            mov.montoClp
                        )}) del ${mov.fecha}? " +
                            if (target.isPending) {
                                "Se eliminará de los pendientes locales."
                            } else {
                                "Se eliminará permanentemente de Google Sheets y se recalcularán " +
                                    "los saldos."
                            }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (target.isPending) {
                            viewModel.deletePending(mov.idUuid)
                        } else {
                            viewModel.deleteSynced(mov, onRequireReauth)
                        }
                        deletingRecord = null
                    }
                ) {
                    Text("Eliminar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingRecord = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    val pendingList = uiState.filteredPending
    val syncedList = uiState.filteredSynced

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.refresh(onRequireReauth) },
        modifier = Modifier.fillMaxSize()
    ) {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Datos y registros",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() }
                        )
                        val pendingSuffix = if (pendingList.isNotEmpty()) {
                            ", ${pendingList.size} pendiente(s)"
                        } else {
                            ""
                        }
                        Text(
                            text = "${syncedList.size} en planilla$pendingSuffix",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        placeholder = {
                            Text("Buscar por descripción, categoría, fecha o persona...")
                        },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                    Icon(
                                        Icons.Default.Clear,
                                        contentDescription = "Limpiar búsqueda"
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MovimientoFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = uiState.selectedFilter == filter,
                                onClick = { viewModel.onFilterSelected(filter) },
                                label = { Text(filter.label) }
                            )
                        }
                    }
                }

                if (uiState.isSaving) {
                    item {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                uiState.errorMessage?.let { error ->
                    item { ErrorBannerCard(message = error) }
                }

                if (pendingList.isNotEmpty()) {
                    item {
                        Text(
                            text = "Pendientes locales (${pendingList.size})",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    itemsIndexed(
                        items = pendingList,
                        key = { index, mov -> "pending_${index}_${mov.idUuid}" }
                    ) { _, mov ->
                        MovimientoCard(
                            movimiento = mov,
                            payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                            recipientDisplayName = uiState.recipientDisplayNameFor(mov),
                            isPending = true,
                            actionsEnabled = !uiState.isSaving,
                            onEditClick = { editingRecord = EditingRecord(mov, isPending = true) },
                            onDeleteClick = {
                                deletingRecord = EditingRecord(mov, isPending = true)
                            }
                        )
                    }
                    item { HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp)) }
                }

                if (syncedList.isEmpty() && pendingList.isEmpty() && !uiState.isLoading) {
                    item {
                        val isSearching = uiState.searchQuery.isNotBlank()
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                    imageVector = if (isSearching) {
                                        Icons.Default.Search
                                    } else {
                                        Icons.Default.TableRows
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = if (isSearching) {
                                        "No se encontraron registros que coincidan con tu búsqueda."
                                    } else {
                                        "Aún no hay registros en la planilla."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = syncedList,
                        key = { index, mov -> "synced_${index}_${mov.idUuid}" }
                    ) { _, mov ->
                        MovimientoCard(
                            movimiento = mov,
                            payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                            recipientDisplayName = uiState.recipientDisplayNameFor(mov),
                            isPending = false,
                            actionsEnabled = !uiState.isSaving,
                            onEditClick = { editingRecord = EditingRecord(mov, isPending = false) },
                            onDeleteClick = {
                                deletingRecord = EditingRecord(mov, isPending = false)
                            }
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}
