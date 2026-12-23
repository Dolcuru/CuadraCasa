package cl.cuadracasa.app.ui.imports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.statements.ParsedStatementMovement
import cl.cuadracasa.app.domain.logic.statements.SkippedStatementLine
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.semanticColors

@Composable
fun ImportarCartolaScreen(
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    viewModel: ImportarCartolaViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var editingCategoryItem by remember { mutableStateOf<ParsedStatementMovement?>(null) }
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
        viewModel.loadContext(onRequireReauth)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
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
            onDismiss = { editingCategoryItem = null },
            onSelect = { chosen ->
                viewModel.updateItemCategory(item.idUuid, chosen)
                editingCategoryItem = null
            }
        )
    }

    if (showSkippedDialog) {
        SkippedLinesDialog(
            skipped = uiState.skippedLines,
            onDismiss = { showSkippedDialog = false }
        )
    }

    if (showCsvHelpSheet) {
        CsvExportHelpBottomSheet(
            onDismiss = { showCsvHelpSheet = false }
        )
    }

    val selectedCount = uiState.selectedItems.size
    val busy = uiState.isReadingFiles || uiState.isImporting

    AdaptiveContentContainer(maxWidth = 840.dp) {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Tarjeta 1: Selección de archivos PDF / CSV
                item {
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
                                text = "Importar cartolas y estados de cuenta",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = "PDF nativo disponible para Banco Itaú y BCI (el " +
                                    "soporte PDF para otros bancos está en desarrollo). Para " +
                                    "Santander, Banco de Chile, BancoEstado, Falabella, " +
                                    "Scotiabank y más, exporta tu cartola en CSV y súbela aquí. " +
                                    "Los pagos de tarjeta, traspasos propios y duplicados se " +
                                    "omiten automáticamente.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (uiState.activeHouseName.isNotBlank()) {
                                Text(
                                    text = "Planilla destino: ${uiState.activeHouseName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        filePicker.launch(
                                            arrayOf(
                                                "application/pdf",
                                                "text/*",
                                                "application/csv",
                                                "application/vnd.ms-excel"
                                            )
                                        )
                                    },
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
                                        if (uiState.items.isEmpty()) {
                                            "Seleccionar PDF o CSV"
                                        } else {
                                            "Cargar otros archivos"
                                        }
                                    )
                                }
                                if (uiState.items.isNotEmpty() || uiState.warnings.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = viewModel::clearLoadedFiles,
                                        enabled = !busy,
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Limpiar lista",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    viewModel.onCsvGuideOpened()
                                    showCsvHelpSheet = true
                                },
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
                                Text("¿Cómo exportar mi cartola en CSV?")
                            }
                            if (uiState.isReadingFiles) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics {
                                            contentDescription =
                                                "Leyendo y clasificando movimientos"
                                        }
                                )
                                Text(
                                    text = "Leyendo y clasificando movimientos…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                uiState.errorMessage?.let { err ->
                    item { ErrorBannerCard(message = err) }
                }

                if (uiState.warnings.isNotEmpty()) {
                    item {
                        ErrorBannerCard(
                            message = uiState.warnings.joinToString("\n")
                        )
                    }
                }

                uiState.lastImportSummary?.let { summary ->
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.semanticColors.positive.copy(alpha = 0.4f)
                            ),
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
                }

                // Tarjeta 2: Resumen del lote y configuración por defecto
                if (uiState.items.isNotEmpty()) {
                    item {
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val filesText = if (uiState.loadedFileNames.size == 1) {
                                        "1 archivo"
                                    } else {
                                        "${uiState.loadedFileNames.size} archivos"
                                    }
                                    val movementsText = if (uiState.items.size == 1) {
                                        "1 movimiento"
                                    } else {
                                        "${uiState.items.size} movimientos"
                                    }
                                    Text(
                                        text = "$filesText · $movementsText",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (uiState.skippedLines.isNotEmpty()) {
                                        TextButton(onClick = { showSkippedDialog = true }) {
                                            Icon(
                                                imageVector = Icons.Default.Info,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text("${uiState.skippedLines.size} omitidos")
                                        }
                                    }
                                }
                                if (uiState.detectedSourcesSummary.isNotBlank()) {
                                    Text(
                                        text = uiState.detectedSourcesSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Gastos seleccionados",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = ValidationUtils.formatClp(
                                                uiState.selectedExpenseTotalClp
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.semanticColors.negative
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Ingresos seleccionados",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = ValidationUtils.formatClp(
                                                uiState.selectedIncomeTotalClp
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.semanticColors.positive
                                        )
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                if (uiState.integrantes.size > 1) {
                                    Text(
                                        text = "Pagado por",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        uiState.integrantes.forEach { member ->
                                            val isSelected = member.email.equals(
                                                uiState.selectedPayerEmail,
                                                ignoreCase = true
                                            )
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    viewModel.setSelectedPayer(member.email)
                                                },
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
                                        text = "Reparto:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )
                                    listOf(ModoReparto.PERSONAL, ModoReparto.IGUALES).forEach { m ->
                                        val isSelected = uiState.selectedModoReparto == m
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = { viewModel.setModoReparto(m) },
                                            label = { Text(m.sheetValue) }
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
                                            onClick = { viewModel.setFilter(filter) },
                                            label = { Text(filter.label) }
                                        )
                                    }
                                    val anyUnselected = uiState.filteredItems.any {
                                        !it.selected && !it.alreadyInSheet
                                    }
                                    TextButton(
                                        onClick = {
                                            viewModel.setVisibleItemsSelected(anyUnselected)
                                        },
                                        enabled = !busy
                                    ) {
                                        Text(if (anyUnselected) "Todos" else "Ninguno")
                                    }
                                }
                            }
                        }
                    }

                    // Lista plana de movimientos detectados
                    itemsIndexed(
                        items = uiState.filteredItems,
                        key = { _, item -> item.idUuid },
                        contentType = { _, _ -> "import_row" }
                    ) { index, item ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        ImportMovementRow(
                            item = item,
                            enabled = !busy,
                            onToggle = { viewModel.toggleItemSelected(item.idUuid) },
                            onEditCategory = { editingCategoryItem = item }
                        )
                    }

                    item(key = "bottom_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }

            // Barra inferior fija para confirmar importación
            if (uiState.items.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        uiState.importProgressText?.let { progress ->
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = progress
                                    }
                            )
                            Text(
                                text = progress,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { viewModel.importSelected(onRequireReauth) },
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
                                text = when (selectedCount) {
                                    0 -> "Sin movimientos nuevos seleccionados"
                                    1 -> "Importar 1 movimiento a Sheets"
                                    else -> "Importar $selectedCount movimientos a Sheets"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportMovementRow(
    item: ParsedStatementMovement,
    enabled: Boolean,
    onToggle: () -> Unit,
    onEditCategory: () -> Unit
) {
    val isIncome = item.tipoMovimiento == TipoMovimiento.INGRESO
    val amountColor = if (isIncome) {
        MaterialTheme.semanticColors.positive
    } else {
        MaterialTheme.semanticColors.negative
    }
    val prefix = if (isIncome) "+" else "-"

    val canInteract = enabled && !item.alreadyInSheet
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
            modifier = Modifier.semantics {
                contentDescription = if (item.selected) {
                    "Quitar ${item.descripcion} de la importación"
                } else {
                    "Incluir ${item.descripcion} en la importación"
                }
            }
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(
                        enabled = canInteract,
                        onClickLabel = "Alternar selección"
                    ) { onToggle() }
                    .padding(vertical = 2.dp),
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
                        text = "${item.fechaIso} · ${item.sourceLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "$prefix${ValidationUtils.formatClp(item.montoClp)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (item.alreadyInSheet) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        amountColor
                    }
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            onClickLabel = "Cambiar categoría"
                        ) {
                            onEditCategory()
                        }
                        .semantics {
                            contentDescription = "Categoría: ${item.categoria}"
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = item.categoria,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        text = "Ya en planilla",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryPickerDialog(
    itemDescription: String,
    currentCategory: String,
    categories: List<String>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cambiar categoría") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = itemDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                categories.forEach { cat ->
                    val isCurrent = cat.equals(currentCategory, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .selectable(
                                selected = isCurrent,
                                role = Role.RadioButton,
                                onClick = { onSelect(cat) }
                            )
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = cat,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (isCurrent) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}

@Composable
private fun SkippedLinesDialog(skipped: List<SkippedStatementLine>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Registros omitidos (${skipped.size})") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Se excluyeron automáticamente para evitar duplicar pagos de " +
                        "tarjeta o inflar gastos con traspasos internos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                skipped.take(40).forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = entry.detail,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${entry.reason} (${entry.fileName})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (skipped.size > 40) {
                    val remaining = skipped.size - 40
                    val label = if (remaining == 1) "1 registro más" else "$remaining registros más"
                    Text(
                        text = "… y $label.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Entendido")
            }
        }
    )
}

internal data class CsvBankExportGuide(val bankName: String, val steps: String)

internal object CsvBankExportGuides {
    val all: List<CsvBankExportGuide> = listOf(
        CsvBankExportGuide(
            bankName = "BCI",
            steps = "También soporta PDF directo (Tarjeta de Crédito y Cuenta Corriente). " +
                "Si prefieres CSV: ingresa a bci.cl → Cuentas o Tarjetas → Movimientos → " +
                "Descargar (CSV o Excel y guarda como .csv)."
        ),
        CsvBankExportGuide(
            bankName = "Santander",
            steps = "Ingresa a santander.cl → Cuenta o Tarjeta de Crédito → Movimientos → " +
                "Exportar a Excel/CSV (si baja .xlsx, guárdalo como .csv)."
        ),
        CsvBankExportGuide(
            bankName = "Banco de Chile",
            steps = "Ingresa a bancochile.cl → Mi Cuenta / Tarjetas → Saldos y Movimientos → " +
                "Descargar cartola en Excel y guárdala como .csv."
        ),
        CsvBankExportGuide(
            bankName = "BancoEstado",
            steps = "Ingresa a bancoestado.cl → CuentaRUT o Cuenta Corriente → Cartola de " +
                "movimientos → Descargar en Excel/CSV."
        ),
        CsvBankExportGuide(
            bankName = "Falabella",
            steps = "Ingresa a bancofalabella.cl → Cuenta o CMR → Últimos movimientos → " +
                "Exportar planilla y guárdala como .csv."
        ),
        CsvBankExportGuide(
            bankName = "Scotiabank",
            steps = "Ingresa a scotiabankchile.cl → Cuentas o Tarjetas → Movimientos → " +
                "Descargar en formato CSV o Excel (.csv)."
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CsvExportHelpBottomSheet(onDismiss: () -> Unit) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Cómo exportar tu cartola en CSV",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "El archivo se lee 100% en tu teléfono (nunca se sube a servidores " +
                    "externos). Si tu banco descarga Excel (.xlsx), ábrelo en Google Sheets o " +
                    "Excel y usa Archivo → Descargar / Guardar como CSV (.csv).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Banco Itaú y BCI: puedes subir directamente el PDF sin convertir a " +
                        "CSV. El soporte de PDF nativo para otros bancos está en desarrollo y se " +
                        "incluirá próximamente.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
            CsvBankExportGuides.all.forEachIndexed { index, guide ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = guide.bankName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = guide.steps,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onDismiss,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Entendido")
            }
        }
    }
}
