package cl.cuadracasa.app.ui.data

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ArchiveHistoryPlanner
import cl.cuadracasa.app.domain.logic.MovimientosCsvExporter
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.settings.formatArchiveCount
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.semanticColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EditingRecord(val movimiento: Movimiento, val isPending: Boolean)

@Composable
fun DatosScreen(
    onShowSnackbar: (String) -> Unit,
    onShowActionSnackbar: (String, String, () -> Unit) -> Unit = { msg, _, _ ->
        onShowSnackbar(msg)
    },
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    onDuplicateMovimiento: (Movimiento) -> Unit = {},
    onNavigateToRegistrar: () -> Unit = {},
    onNavigateToConfiguracion: () -> Unit = {},
    viewModel: DatosViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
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
        viewModel.refresh(onRequireReauth, force = false)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.undoableDeletes.collect { deleted ->
            val label = deleted.descripcion.ifBlank { deleted.categoria }
            onShowActionSnackbar("Eliminado: $label", "Deshacer") {
                viewModel.restoreDeletedMovimiento(deleted)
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
                    viewModel.updateSynced(updated, onRequireReauth)
                }
                editingRecordUuid = null
            }
        )
    }

    deletingRecord?.let { target ->
        val mov = target.movimiento
        val titleText = mov.descripcion.ifBlank { mov.categoria }
        AlertDialog(
            onDismissRequest = { deletingRecordUuid = null },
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
                            viewModel.deletePending(mov)
                        } else {
                            viewModel.deleteSynced(mov, onRequireReauth)
                        }
                        deletingRecordUuid = null
                    }
                ) {
                    Text("Eliminar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingRecordUuid = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    val pendingList = uiState.filteredPending
    val syncedList = uiState.filteredSynced
    val isInitialLoading = uiState.isLoading &&
        uiState.syncedMovimientos.isEmpty() &&
        uiState.pendingMovimientos.isEmpty()

    PullToRefreshBox(
        isRefreshing = uiState.isLoading && !isInitialLoading,
        onRefresh = { viewModel.refresh(onRequireReauth) },
        modifier = Modifier.fillMaxSize()
    ) {
        if (isInitialLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Cargando registros de la planilla…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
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
                                    style = MaterialTheme.typography.bodySmall,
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
                                            contentDescription =
                                                "Exportar movimientos filtrados a CSV"
                                        }
                                ) {
                                    Icon(
                                        imageVector = CuadraCasaIcons.FileDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("CSV")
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
                                            text = "Tu planilla alcanzó " +
                                                "${formatArchiveCount(
                                                    Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD
                                                )} o más movimientos. Puedes archivar años " +
                                                "cerrados en Ajustes.",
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
                                                    contentDescription =
                                                        "Ocultar sugerencia de archivado"
                                                }
                                        ) {
                                            Text("Ocultar")
                                        }
                                        TextButton(
                                            onClick = onNavigateToConfiguracion,
                                            colors = ButtonDefaults.textButtonColors(
                                                contentColor = MaterialTheme.semanticColors
                                                    .onWarningContainer
                                            ),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text("Ir a Ajustes")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = viewModel::onSearchQueryChanged,
                            placeholder = {
                                Text(
                                    text = "Buscar movimientos…",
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
                                            contentDescription = "Limpiar búsqueda"
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    contentDescription =
                                        "Buscar por descripción, categoría, fecha o persona"
                                }
                        )
                    }

                    // Barra compacta de toggle para filtros + resumen rápido de filtros activos
                    item {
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
                        item(key = "pending_header", contentType = "section_header") {
                            Text(
                                text = "Pendientes locales (${pendingList.size})",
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
                                        text = if (hasFilters) {
                                            "No se encontraron registros con los filtros actuales."
                                        } else {
                                            "Aún no hay registros en la planilla."
                                        },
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
                                            Text("Limpiar filtros")
                                        }
                                    } else {
                                        FilledTonalButton(
                                            onClick = onNavigateToRegistrar,
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text("Registrar movimiento")
                                        }
                                    }
                                }
                            }
                        }
                    } else if (uiState.sortOrder == DatosSortOrder.RECIENTES) {
                        uiState.groupedSyncedByDay.forEachIndexed { groupIndex, group ->
                            item(
                                key = "day_header_${group.fechaIso}_$groupIndex",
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

                    item { Spacer(modifier = Modifier.height(16.dp)) }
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
            val filterLabel = if (activeCount > 0) "Filtros ($activeCount)" else "Filtros"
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

        AnimatedVisibility(visible = expanded) {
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
                            text = "Tipo",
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
                                text = "Año",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "year_all") {
                                    FilterChip(
                                        selected = uiState.selectedYear == null,
                                        onClick = { onYearSelected(null) },
                                        label = { Text("Todos") }
                                    )
                                }
                                items(uiState.availableYears, key = { "year_$it" }) { year ->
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
                                text = "Mes",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "month_all") {
                                    FilterChip(
                                        selected = uiState.selectedMonth == null,
                                        onClick = { onMonthSelected(null) },
                                        label = { Text("Todos") }
                                    )
                                }
                                items(uiState.availableMonths, key = { "month_$it" }) { month ->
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
                                text = "Persona",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "payer_all") {
                                    FilterChip(
                                        selected = uiState.selectedPayerEmail == null,
                                        onClick = { onPayerSelected(null) },
                                        label = { Text("Todas") }
                                    )
                                }
                                items(
                                    uiState.availablePayers,
                                    key = { (email, _) -> "payer_${email.lowercase()}" }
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
                            text = "Orden",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(DatosSortOrder.entries, key = { "sort_${it.name}" }) { order ->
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
                modifier = Modifier.weight(1f),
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
                    Text("Limpiar")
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
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = subtotal,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
