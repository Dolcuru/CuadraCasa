package cl.cuadracasa.app.ui.data

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material.icons.filled.FileDownload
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.MovimientosCsvExporter
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EditingRecord(val movimiento: Movimiento, val isPending: Boolean)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DatosScreen(
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    onDuplicateMovimiento: (Movimiento) -> Unit = {},
    viewModel: DatosViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Datos y registros",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() }
                            )
                            val pendingSuffix = when (pendingList.size) {
                                0 -> ""
                                1 -> " · 1 pendiente"
                                else -> " · ${pendingList.size} pendientes"
                            }
                            Text(
                                text = "${syncedList.size} en planilla$pendingSuffix",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (uiState.filteredCount > 0) {
                            OutlinedButton(
                                onClick = {
                                    val snapshot = uiState
                                    coroutineScope.launch {
                                        exportFilteredCsv(
                                            context = context,
                                            uiState = snapshot,
                                            onError = onShowSnackbar
                                        )
                                    }
                                },
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics {
                                        contentDescription = "Exportar movimientos filtrados a CSV"
                                    }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FileDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("CSV")
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        placeholder = {
                            Text("Buscar por descripción, categoría, fecha o persona…")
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

                if (uiState.availableYears.size > 1) {
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item(key = "year_all") {
                                FilterChip(
                                    selected = uiState.selectedYear == null,
                                    onClick = { viewModel.onYearSelected(null) },
                                    label = { Text("Todos los años") }
                                )
                            }
                            items(uiState.availableYears, key = { "year_$it" }) { year ->
                                FilterChip(
                                    selected = uiState.selectedYear == year,
                                    onClick = { viewModel.onYearSelected(year) },
                                    label = { Text(year.toString()) }
                                )
                            }
                        }
                    }
                }

                if (uiState.availableMonths.isNotEmpty()) {
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item(key = "month_all") {
                                FilterChip(
                                    selected = uiState.selectedMonth == null,
                                    onClick = { viewModel.onMonthSelected(null) },
                                    label = { Text("Todos los meses") }
                                )
                            }
                            items(uiState.availableMonths, key = { "month_$it" }) { month ->
                                FilterChip(
                                    selected = uiState.selectedMonth == month,
                                    onClick = { viewModel.onMonthSelected(month) },
                                    label = { Text(ResumenCalculator.formatMonthLabel(month)) }
                                )
                            }
                        }
                    }
                }

                if (uiState.availablePayers.size > 1) {
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item(key = "payer_all") {
                                FilterChip(
                                    selected = uiState.selectedPayerEmail == null,
                                    onClick = { viewModel.onPayerSelected(null) },
                                    label = { Text("Todas las personas") }
                                )
                            }
                            items(
                                uiState.availablePayers,
                                key = { (email, _) -> "payer_${email.lowercase()}" }
                            ) { (email, displayName) ->
                                FilterChip(
                                    selected = uiState.selectedPayerEmail
                                        .equals(email, ignoreCase = true),
                                    onClick = { viewModel.onPayerSelected(email) },
                                    label = { Text(displayName) }
                                )
                            }
                        }
                    }
                }

                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(DatosSortOrder.entries, key = { "sort_${it.name}" }) { order ->
                            FilterChip(
                                selected = uiState.sortOrder == order,
                                onClick = { viewModel.onSortOrderSelected(order) },
                                label = { Text(order.label) }
                            )
                        }
                    }
                }

                if (uiState.filteredCount > 0 || uiState.hasActiveFilters) {
                    item {
                        DatosFilteredSubtotalStrip(
                            uiState = uiState,
                            onClearFilters = viewModel::clearFilters
                        )
                    }
                }

                if (uiState.isSaving) {
                    item {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription = "Guardando cambios"
                                }
                        )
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
                            onDuplicateClick = { onDuplicateMovimiento(mov) },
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
                        val hasFilters = uiState.hasActiveFilters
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
                                    imageVector = if (hasFilters) {
                                        Icons.Default.Search
                                    } else {
                                        Icons.Default.TableRows
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = if (hasFilters) {
                                        "No se encontraron registros con los filtros actuales."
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
                            onDuplicateClick = { onDuplicateMovimiento(mov) },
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

@Composable
private fun DatosFilteredSubtotalStrip(uiState: DatosUiState, onClearFilters: () -> Unit) {
    val countLabel = if (uiState.filteredCount == 1) {
        "1 movimiento"
    } else {
        "${uiState.filteredCount} movimientos"
    }
    val summaryText = when (uiState.selectedFilter) {
        MovimientoFilter.GASTOS ->
            "Total gastos: ${ValidationUtils.formatClp(uiState.filteredGastosClp)}"

        MovimientoFilter.INGRESOS ->
            "Total ingresos: ${ValidationUtils.formatClp(uiState.filteredIngresosClp)}"

        MovimientoFilter.TRANSFERENCIAS ->
            "Total transf.: ${ValidationUtils.formatClp(uiState.filteredTransferenciasClp)}"

        MovimientoFilter.TODOS -> {
            val parts = buildList {
                if (uiState.filteredGastosClp > 0L) {
                    add("Gastos ${ValidationUtils.formatClp(uiState.filteredGastosClp)}")
                }
                if (uiState.filteredIngresosClp > 0L) {
                    add("Ingresos ${ValidationUtils.formatClp(uiState.filteredIngresosClp)}")
                }
                if (uiState.filteredTransferenciasClp > 0L) {
                    add("Transf. ${ValidationUtils.formatClp(uiState.filteredTransferenciasClp)}")
                }
            }
            parts.joinToString(" · ").ifBlank { "Total: \$0" }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (uiState.hasActiveFilters) {
                TextButton(onClick = onClearFilters) {
                    Text("Limpiar")
                }
            }
        }
    }
}

private suspend fun exportFilteredCsv(
    context: Context,
    uiState: DatosUiState,
    onError: (String) -> Unit
) {
    try {
        val (fileName, csvFile) = withContext(Dispatchers.IO) {
            val csvContent = MovimientosCsvExporter.formatCsv(
                pendingMovimientos = uiState.filteredPending,
                syncedMovimientos = uiState.filteredSynced,
                displayNameFor = uiState::displayNameFor,
                recipientDisplayNameFor = uiState::recipientDisplayNameFor
            )
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            exportsDir.listFiles()?.forEach { oldFile ->
                if (oldFile.name.endsWith(".csv")) oldFile.delete()
            }
            val name = MovimientosCsvExporter.buildFileName(
                uiState.selectedMonth ?: uiState.selectedYear?.toString()
            )
            val file = File(exportsDir, name)
            file.writeText(csvContent, Charsets.UTF_8)
            name to file
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            csvFile
        )
        ShareCompat.IntentBuilder(context)
            .setType("text/csv")
            .setStream(uri)
            .setSubject("CuadraCasa - $fileName")
            .setChooserTitle("Exportar movimientos CSV")
            .startChooser()
    } catch (e: Exception) {
        onError("No se pudo exportar el CSV: ${e.message ?: "error desconocido"}")
    }
}
