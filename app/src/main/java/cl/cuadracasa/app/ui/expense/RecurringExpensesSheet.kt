package cl.cuadracasa.app.ui.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.RecurringExpensePlanner
import cl.cuadracasa.app.domain.logic.RecurringMonthStatus
import cl.cuadracasa.app.domain.logic.RecurringMonthSummary
import cl.cuadracasa.app.domain.logic.RecurringPreset
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.semanticColors
import java.time.LocalDate
import kotlin.math.roundToLong

private val RECURRING_SPLIT_MODES = listOf(
    ModoReparto.IGUALES,
    ModoReparto.CIEN_COMUN,
    ModoReparto.PERSONAL
)

@Composable
internal fun DueRecurringBillsBanner(
    dueItems: List<EvaluatedRecurringExpense>,
    onRegisterNow: (EvaluatedRecurringExpense) -> Unit,
    onEditAndPrefill: (EvaluatedRecurringExpense) -> Unit,
    onSkipMonth: (EvaluatedRecurringExpense) -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (dueItems.isEmpty()) return
    val first = dueItems.first()
    val amountLabel = formatRecurringAmount(first.entity)
    val subtitle = if (dueItems.size == 1) {
        "${first.entity.descripcion} · $amountLabel (día ${first.entity.dayOfMonth})"
    } else {
        "${first.entity.descripcion} · $amountLabel y ${dueItems.size - 1} más este mes"
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.EventRepeat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (dueItems.size == 1) {
                            "Cuenta fija pendiente este mes"
                        } else {
                            "${dueItems.size} cuentas fijas pendientes este mes"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilledTonalButton(
                    onClick = { onRegisterNow(first) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Registrar")
                }
                TextButton(
                    onClick = { onEditAndPrefill(first) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Editar")
                }
                TextButton(
                    onClick = { onSkipMonth(first) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Omitir")
                }
                TextButton(
                    onClick = onOpenSheet,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Ver todas (${dueItems.size})")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecurringExpensesSheet(
    summary: RecurringMonthSummary?,
    expenseCategories: List<String>,
    integrantes: List<Integrante>,
    defaultPayerEmail: String,
    onSave: (
        existingId: String?,
        descripcion: String,
        categoria: String,
        montoClp: Long,
        dayOfMonth: Int,
        modoReparto: ModoReparto,
        pagadoPor: String
    ) -> Unit,
    onToggleActive: (id: String, active: Boolean) -> Unit,
    onDelete: (id: String) -> Unit,
    onRegisterNow: (EvaluatedRecurringExpense) -> Unit,
    onRegisterAllDue: () -> Unit,
    onEditAndPrefill: (EvaluatedRecurringExpense) -> Unit,
    onSkipMonth: (EvaluatedRecurringExpense) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 640.dp,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        RecurringExpensesSheetContent(
            summary = summary,
            expenseCategories = expenseCategories,
            integrantes = integrantes,
            defaultPayerEmail = defaultPayerEmail,
            onSave = onSave,
            onToggleActive = onToggleActive,
            onDelete = onDelete,
            onRegisterNow = onRegisterNow,
            onRegisterAllDue = onRegisterAllDue,
            onEditAndPrefill = { item ->
                onEditAndPrefill(item)
                onDismiss()
            },
            onSkipMonth = onSkipMonth,
            onDismiss = onDismiss
        )
    }
}

@Composable
internal fun RecurringExpensesSheetContent(
    summary: RecurringMonthSummary?,
    expenseCategories: List<String>,
    integrantes: List<Integrante>,
    defaultPayerEmail: String,
    onSave: (
        existingId: String?,
        descripcion: String,
        categoria: String,
        montoClp: Long,
        dayOfMonth: Int,
        modoReparto: ModoReparto,
        pagadoPor: String
    ) -> Unit,
    onToggleActive: (id: String, active: Boolean) -> Unit,
    onDelete: (id: String) -> Unit,
    onRegisterNow: (EvaluatedRecurringExpense) -> Unit,
    onRegisterAllDue: () -> Unit,
    onEditAndPrefill: (EvaluatedRecurringExpense) -> Unit,
    onSkipMonth: (EvaluatedRecurringExpense) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var editorVisible by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorInitialDesc by rememberSaveable { mutableStateOf("") }
    var editorInitialCat by rememberSaveable { mutableStateOf("") }
    var editorInitialMonto by rememberSaveable { mutableStateOf("") }
    var editorInitialDay by rememberSaveable { mutableStateOf("5") }
    var editorInitialModo by rememberSaveable { mutableStateOf(ModoReparto.IGUALES.name) }
    var editorInitialPayer by rememberSaveable { mutableStateOf(defaultPayerEmail) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }

    val items = summary?.items.orEmpty()
    val dueNow = summary?.dueNow.orEmpty()
    val activeCount = items.count { it.entity.isActive }
    val pendingDeleteItem = pendingDeleteId?.let { id ->
        items.firstOrNull { it.entity.id == id }
    }

    val openNewEditor: (RecurringPreset?) -> Unit = { preset ->
        editingId = null
        editorInitialDesc = preset?.descripcion.orEmpty()
        editorInitialCat = preset?.categoria?.let { cat ->
            expenseCategories.firstOrNull { it.equals(cat, ignoreCase = true) } ?: cat
        } ?: expenseCategories.firstOrNull().orEmpty()
        editorInitialMonto = ""
        editorInitialDay = (preset?.dayOfMonth ?: 5).toString()
        editorInitialModo = (preset?.modoReparto ?: ModoReparto.IGUALES).name
        editorInitialPayer = defaultPayerEmail
        editorVisible = true
    }

    val openEditEditor: (RecurringExpenseEntity) -> Unit = { entity ->
        editingId = entity.id
        editorInitialDesc = entity.descripcion
        editorInitialCat = entity.categoria
        editorInitialMonto = entity.montoOriginal.roundToLong().takeIf { it > 0L }?.toString()
            .orEmpty()
        editorInitialDay = entity.dayOfMonth.toString()
        editorInitialModo = ModoReparto.fromSheetValue(entity.modoReparto).name
        editorInitialPayer = entity.pagadoPor.ifBlank { defaultPayerEmail }
        editorVisible = true
    }

    if (editorVisible) {
        RecurringExpenseEditorDialog(
            isEditing = editingId != null,
            initialDescripcion = editorInitialDesc,
            initialCategoria = editorInitialCat,
            initialMonto = editorInitialMonto,
            initialDay = editorInitialDay,
            initialModo = ModoReparto.entries.firstOrNull { it.name == editorInitialModo }
                ?: ModoReparto.IGUALES,
            initialPayer = editorInitialPayer,
            expenseCategories = expenseCategories,
            integrantes = integrantes,
            onDismiss = { editorVisible = false },
            onSave = { desc, cat, montoClp, day, modo, payer ->
                onSave(editingId, desc, cat, montoClp, day, modo, payer)
                editorVisible = false
            }
        )
    }

    if (pendingDeleteItem != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Eliminar cuenta fija") },
            text = {
                Text(
                    "Se eliminará \"${pendingDeleteItem.entity.descripcion}\" de los " +
                        "recordatorios locales. Los movimientos ya registrados en Google " +
                        "Sheets no se modifican."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(pendingDeleteItem.entity.id)
                        pendingDeleteId = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Eliminar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = CuadraCasaIcons.EventRepeat,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = "Cuentas fijas mensuales",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (activeCount == 1) {
                            "1 cuenta fija activa"
                        } else {
                            "$activeCount cuentas fijas activas"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = ValidationUtils.formatClp(summary?.monthlyActiveClpTotal ?: 0L),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Button(
                    onClick = { openNewEditor(null) },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Nueva")
                }
            }
        }

        if (dueNow.size >= 2) {
            FilledTonalButton(
                onClick = onRegisterAllDue,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Registrar todas las pendientes (${dueNow.size})")
            }
        }

        if (items.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Guarda tus cuentas fijas para registrarlas en un toque cada mes.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "100% local en tu teléfono, sin alarmas intrusivas ni permisos " +
                            "extra.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RecurringExpensePlanner.defaultPresets.forEach { preset ->
                            AssistChip(
                                onClick = { openNewEditor(preset) },
                                label = { Text(preset.descripcion) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }
        } else {
            items.forEach { item ->
                RecurringExpenseCard(
                    item = item,
                    onRegisterNow = { onRegisterNow(item) },
                    onEditAndPrefill = { onEditAndPrefill(item) },
                    onSkipMonth = { onSkipMonth(item) },
                    onEditDefinition = { openEditEditor(item.entity) },
                    onToggleActive = { active -> onToggleActive(item.entity.id, active) },
                    onDelete = { pendingDeleteId = item.entity.id }
                )
            }
        }

        TextButton(
            onClick = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Text("Cerrar")
        }
    }
}

@Composable
private fun RecurringExpenseCard(
    item: EvaluatedRecurringExpense,
    onRegisterNow: () -> Unit,
    onEditAndPrefill: () -> Unit,
    onSkipMonth: () -> Unit,
    onEditDefinition: () -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val entity = item.entity
    val semantic = MaterialTheme.semanticColors
    val (statusLabel, badgeBg, badgeFg) = when (item.status) {
        RecurringMonthStatus.DUE_NOW -> Triple(
            "Pendiente",
            semantic.warningContainer,
            semantic.onWarningContainer
        )

        RecurringMonthStatus.UPCOMING -> Triple(
            "Próxima · día ${entity.dayOfMonth}",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )

        RecurringMonthStatus.APPLIED -> Triple(
            "Registrada",
            semantic.positiveContainer,
            semantic.onPositiveContainer
        )

        RecurringMonthStatus.SKIPPED -> Triple(
            "Omitida",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )

        RecurringMonthStatus.PAUSED -> Triple(
            "Pausada",
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entity.descripcion,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${entity.categoria} · Día ${entity.dayOfMonth} · " +
                            entity.modoReparto,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = formatRecurringAmount(entity),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = badgeBg,
                    contentColor = badgeFg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (item.status == RecurringMonthStatus.APPLIED) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            if (item.status == RecurringMonthStatus.DUE_NOW ||
                item.status == RecurringMonthStatus.UPCOMING
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilledTonalButton(
                        onClick = onRegisterNow,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Registrar")
                    }
                    OutlinedButton(
                        onClick = onEditAndPrefill,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Editar monto")
                    }
                    if (item.status == RecurringMonthStatus.DUE_NOW) {
                        TextButton(
                            onClick = onSkipMonth,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Omitir")
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Switch(
                        checked = entity.isActive,
                        onCheckedChange = onToggleActive,
                        modifier = Modifier.semantics {
                            contentDescription = "Activar ${entity.descripcion}"
                        }
                    )
                    Text(
                        text = if (entity.isActive) "Activa" else "Pausada",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEditDefinition) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Editar cuenta fija ${entity.descripcion}"
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Eliminar cuenta fija ${entity.descripcion}",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurringExpenseEditorDialog(
    isEditing: Boolean,
    initialDescripcion: String,
    initialCategoria: String,
    initialMonto: String,
    initialDay: String,
    initialModo: ModoReparto,
    initialPayer: String,
    expenseCategories: List<String>,
    integrantes: List<Integrante>,
    onDismiss: () -> Unit,
    onSave: (
        descripcion: String,
        categoria: String,
        montoClp: Long,
        dayOfMonth: Int,
        modoReparto: ModoReparto,
        pagadoPor: String
    ) -> Unit
) {
    var descripcion by rememberSaveable { mutableStateOf(initialDescripcion) }
    var categoria by rememberSaveable {
        mutableStateOf(
            initialCategoria.ifBlank { expenseCategories.firstOrNull() ?: "Hogar/Mantención" }
        )
    }
    var montoInput by rememberSaveable { mutableStateOf(initialMonto) }
    var dayInput by rememberSaveable { mutableStateOf(initialDay) }
    var modoName by rememberSaveable { mutableStateOf(initialModo.name) }
    var payerEmail by rememberSaveable { mutableStateOf(initialPayer) }
    var catExpanded by rememberSaveable { mutableStateOf(false) }
    var payerExpanded by rememberSaveable { mutableStateOf(false) }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedModo = ModoReparto.entries.firstOrNull { it.name == modoName }
        ?: ModoReparto.IGUALES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEditing) "Editar cuenta fija" else "Nueva cuenta fija") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = descripcion,
                    onValueChange = {
                        descripcion = it
                        errorText = null
                    },
                    label = { Text("Descripción") },
                    placeholder = { Text("Ej: Arriendo") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                AmountOutlinedTextField(
                    value = montoInput,
                    onValueChange = {
                        montoInput = it
                        errorText = null
                    },
                    label = "Monto mensual (CLP)",
                    formatClp = true,
                    inputFilter = { raw -> raw.filter { it.isDigit() }.take(12) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dayInput,
                    onValueChange = { raw ->
                        dayInput = raw.filter { it.isDigit() }.take(2)
                        errorText = null
                    },
                    label = { Text("Día del mes (1–31)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    supportingText = {
                        Text("Si un mes tiene menos días, se ajusta al último día.")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                ExposedDropdownMenuBox(
                    expanded = catExpanded,
                    onExpandedChange = { catExpanded = !catExpanded }
                ) {
                    OutlinedTextField(
                        value = categoria,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Categoría") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = catExpanded,
                        onDismissRequest = { catExpanded = false }
                    ) {
                        expenseCategories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    categoria = cat
                                    catExpanded = false
                                }
                            )
                        }
                    }
                }
                if (integrantes.size > 1) {
                    val selectedMemberLabel = integrantes
                        .firstOrNull { it.email.equals(payerEmail, ignoreCase = true) }
                        ?.displayName
                        ?: payerEmail
                    ExposedDropdownMenuBox(
                        expanded = payerExpanded,
                        onExpandedChange = { payerExpanded = !payerExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedMemberLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Pagado por") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = payerExpanded)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = payerExpanded,
                            onDismissRequest = { payerExpanded = false }
                        ) {
                            integrantes.forEach { member ->
                                DropdownMenuItem(
                                    text = { Text(member.displayName) },
                                    onClick = {
                                        payerEmail = member.email
                                        payerExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "Reparto",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RECURRING_SPLIT_MODES.forEach { mode ->
                        FilterChip(
                            selected = selectedModo == mode,
                            onClick = { modoName = mode.name },
                            label = { Text(mode.sheetValue) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val monto = montoInput.toLongOrNull() ?: 0L
                    val day = dayInput.toIntOrNull() ?: 0
                    when {
                        descripcion.isBlank() ->
                            errorText = "Ingresa una descripción."

                        monto <= 0L ->
                            errorText = "Ingresa un monto mayor a \$0."

                        day !in 1..31 ->
                            errorText = "El día debe estar entre 1 y 31."

                        else -> onSave(
                            descripcion.trim(),
                            categoria,
                            monto,
                            day,
                            selectedModo,
                            payerEmail
                        )
                    }
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancelar")
            }
        }
    )
}

private fun formatRecurringAmount(entity: RecurringExpenseEntity): String =
    if (Moneda.fromCode(entity.moneda) == Moneda.USD) {
        "USD %.2f".format(entity.montoOriginal)
    } else {
        ValidationUtils.formatClp(entity.montoOriginal.roundToLong())
    }

@Preview(name = "Cuentas fijas mensuales")
@Composable
private fun RecurringExpensesSheetPreview() {
    val sample = listOf(
        RecurringExpenseEntity(
            id = "1",
            spreadsheetId = "s1",
            descripcion = "Arriendo",
            categoria = "Arriendo/Dividendo",
            montoOriginal = 550_000.0,
            dayOfMonth = 5,
            modoReparto = ModoReparto.IGUALES.sheetValue
        ),
        RecurringExpenseEntity(
            id = "2",
            spreadsheetId = "s1",
            descripcion = "Internet",
            categoria = "Cuentas y Servicios",
            montoOriginal = 24_990.0,
            dayOfMonth = 20,
            modoReparto = ModoReparto.IGUALES.sheetValue
        )
    )
    val summary = remember {
        RecurringExpensePlanner.evaluateForMonth(sample, LocalDate.of(2026, 12, 10))
    }
    CuadraCasaTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            RecurringExpensesSheetContent(
                summary = summary,
                expenseCategories = listOf("Arriendo/Dividendo", "Cuentas y Servicios"),
                integrantes = listOf(Integrante("ana@hogar.cl", "Ana")),
                defaultPayerEmail = "ana@hogar.cl",
                onSave = { _, _, _, _, _, _, _ -> },
                onToggleActive = { _, _ -> },
                onDelete = {},
                onRegisterNow = {},
                onRegisterAllDue = {},
                onEditAndPrefill = {},
                onSkipMonth = {},
                onDismiss = {}
            )
        }
    }
}
