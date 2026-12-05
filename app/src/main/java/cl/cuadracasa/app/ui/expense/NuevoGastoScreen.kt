package cl.cuadracasa.app.ui.expense

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.categories.CategoryEditorDialog
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.settings.MemberEditorDialog
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.semanticColors
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NuevoGastoScreen(
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    viewModel: NuevoGastoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showDatePicker by remember { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showAddMemberDialog by remember { mutableStateOf(false) }

    val isIngreso = uiState.tipoMovimiento == TipoMovimiento.INGRESO
    val isTransferencia = uiState.tipoMovimiento == TipoMovimiento.TRANSFERENCIA

    LaunchedEffect(Unit) {
        viewModel.loadMembers(onRequireReauth, force = false)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    if (uiState.showManualEmailDialog) {
        ManualEmailDialog(
            message = "Necesitamos tu correo electrónico para registrar gastos en la " +
                "planilla del hogar.",
            initialEmail = uiState.userEmail,
            initialName = uiState.userName,
            onDismiss = viewModel::dismissManualEmailDialog,
            onConfirm = viewModel::saveManualEmailAndName
        )
    }

    if (showAddCategoryDialog) {
        CategoryEditorDialog(
            title = if (isIngreso) "Nueva categoría de ingreso" else "Nueva categoría de gasto",
            initialName = "",
            existingNames = uiState.availableCategories,
            isEditing = false,
            placeholder = if (isIngreso) "Ej: Freelance" else "Ej: Mascotas",
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { newName ->
                viewModel.addCategory(newName, onRequireReauth)
                showAddCategoryDialog = false
            }
        )
    }

    if (showAddMemberDialog) {
        MemberEditorDialog(
            title = "Agregar persona",
            initialName = "",
            initialEmail = "",
            existingEmails = uiState.integrantes.map { it.email },
            isEditing = false,
            onDismiss = { showAddMemberDialog = false },
            onConfirm = { nombre, email ->
                viewModel.addMember(
                    email = email,
                    nombre = nombre,
                    onRequireReauth = onRequireReauth
                )
                showAddMemberDialog = false
            }
        )
    }

    if (showDatePicker) {
        val currentLocalDate = runCatching { LocalDate.parse(uiState.fechaIso) }
            .getOrDefault(DateTimeUtils.todaySantiago())
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeUtils.utcMillisFromLocalDate(currentLocalDate)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val selected = DateTimeUtils.localDateFromUtcMillis(millis)
                            viewModel.onDateSelected(DateTimeUtils.formatLocalDate(selected))
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Aceptar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancelar")
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    AdaptiveContentContainer(maxWidth = 640.dp) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.userEmail.isBlank()) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Configura tu correo para poder guardar movimientos.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::openManualEmailDialog) {
                            Text("Ingresar")
                        }
                    }
                }
            }

            // Selector Gasto / Ingreso / Transferencia
            val tipoOptions = listOf(
                TipoMovimiento.GASTO to "Gasto",
                TipoMovimiento.INGRESO to "Ingreso",
                TipoMovimiento.TRANSFERENCIA to "Transferencia"
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                tipoOptions.forEachIndexed { index, (tipo, label) ->
                    SegmentedButton(
                        selected = uiState.tipoMovimiento == tipo,
                        onClick = { viewModel.onTipoMovimientoSelected(tipo) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = tipoOptions.size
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

            // Fecha
            OutlinedButton(
                onClick = { showDatePicker = true },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text("Fecha: ${uiState.fechaIso}")
            }

            // Pagado por / Aportado por / Remitente (chips de integrantes)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = when {
                        isTransferencia -> "Remitente (quien paga)"
                        isIngreso -> "Aportado por"
                        else -> "Pagado por"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                if (uiState.isLoadingMembers) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else if (uiState.membersError != null || uiState.integrantes.isEmpty()) {
                    TextButton(onClick = { viewModel.loadMembers(onRequireReauth) }) {
                        Text("Reintentar")
                    }
                }
            }

            uiState.membersError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                uiState.integrantes.forEach { member ->
                    FilterChip(
                        selected = uiState.pagadoPorEmail.equals(member.email, ignoreCase = true),
                        onClick = { viewModel.onPayerSelected(member.email) },
                        label = { Text(member.displayName) }
                    )
                }
                if (uiState.canAddMoreMembers) {
                    AssistChip(
                        onClick = { showAddMemberDialog = true },
                        enabled = !uiState.isSavingMember && !uiState.isLoadingMembers,
                        leadingIcon = {
                            if (uiState.isSavingMember) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PersonAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        label = { Text("Agregar persona") }
                    )
                }
            }

            // Receptor(es) (solo Transferencia, permite seleccionar 1, 2 o más personas)
            if (isTransferencia) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Receptor (quien recibe)",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    if (uiState.availableTransferRecipients.size >= 2) {
                        Text(
                            text = "Puedes seleccionar una o más personas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uiState.availableTransferRecipients.isEmpty()) {
                    Text(
                        text = "Agrega al menos otra persona al hogar para registrar " +
                            "una transferencia.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        uiState.availableTransferRecipients.forEach { member ->
                            val selected = uiState.transferRecipientEmails.any {
                                it.equals(member.email, ignoreCase = true)
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.onTransferRecipientToggled(member.email) },
                                label = { Text(member.displayName) }
                            )
                        }
                    }
                }
            }

            // Categoría (fija en Transferencia; desplegable en Gasto e Ingreso)
            if (isTransferencia) {
                OutlinedTextField(
                    value = uiState.categoria,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Categoría") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value = uiState.categoria,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Categoría") },
                        trailingIcon = {
                            if (uiState.isSavingCategory) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                ExposedDropdownMenuDefaults.TrailingIcon(
                                    expanded = categoryExpanded
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            text = {
                                Text(
                                    text = "Agregar nueva categoría",
                                    color = MaterialTheme.colorScheme.primary
                                )
                            },
                            enabled = uiState.canAddCategory && !uiState.isSavingCategory,
                            onClick = {
                                categoryExpanded = false
                                showAddCategoryDialog = true
                            }
                        )
                        HorizontalDivider()
                        uiState.availableCategories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    viewModel.onCategorySelected(cat)
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            // Descripción
            OutlinedTextField(
                value = uiState.descripcion,
                onValueChange = viewModel::onDescriptionChanged,
                label = { Text(if (isTransferencia) "Descripción (opcional)" else "Descripción") },
                placeholder = {
                    Text(
                        when {
                            isTransferencia -> "Ej: Pago cuentas del mes"
                            isIngreso -> "Ej: Sueldo mensual"
                            else -> "Ej: Compras semanales"
                        }
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Moneda (CLP / USD)
            Text(
                text = "Moneda",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Moneda.entries.forEach { moneda ->
                    FilterChip(
                        selected = uiState.moneda == moneda,
                        onClick = { viewModel.onMonedaSelected(moneda) },
                        label = { Text(moneda.code) }
                    )
                }
            }

            // Monto original (único, o uno por receptor si se transfieren a 2+ personas)
            if (uiState.isMultiRecipientTransfer) {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Monto por receptor (${uiState.moneda.code})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        uiState.selectedTransferRecipients.forEachIndexed { index, recipient ->
                            val isLast = index == uiState.selectedTransferRecipients.lastIndex
                            OutlinedTextField(
                                value = uiState.transferRecipientAmounts[recipient.email].orEmpty(),
                                onValueChange = {
                                    viewModel.onTransferRecipientAmountChanged(recipient.email, it)
                                },
                                label = {
                                    Text("Para ${recipient.displayName} (${uiState.moneda.code})")
                                },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = if (isLast && uiState.moneda == Moneda.CLP) {
                                        ImeAction.Done
                                    } else {
                                        ImeAction.Next
                                    }
                                ),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = uiState.montoInput,
                    onValueChange = viewModel::onAmountChanged,
                    label = { Text("Monto (${uiState.moneda.code})") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = if (uiState.moneda == Moneda.USD) {
                            ImeAction.Next
                        } else {
                            ImeAction.Done
                        }
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Tipo de cambio (solo visible si USD)
            if (uiState.moneda == Moneda.USD) {
                OutlinedTextField(
                    value = uiState.tipoCambioInput,
                    onValueChange = viewModel::onTipoCambioChanged,
                    label = { Text("Tipo de cambio (CLP por USD)") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    singleLine = true,
                    trailingIcon = if (uiState.isLoadingUsdRate) {
                        {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    } else {
                        null
                    },
                    supportingText = uiState.usdRateStatusText?.let { msg -> { Text(msg) } },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Vista previa del total en CLP
            val semanticColors = MaterialTheme.semanticColors
            val usePositiveTotal = isIngreso && uiState.montoClpPreview > 0L
            val totalContainerColor = if (usePositiveTotal) {
                semanticColors.positiveContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
            val totalContentColor = if (usePositiveTotal) {
                semanticColors.onPositiveContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            }
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = totalContainerColor,
                    contentColor = totalContentColor
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Total en CLP",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (usePositiveTotal) {
                            "+${ValidationUtils.formatClp(uiState.montoClpPreview)}"
                        } else {
                            ValidationUtils.formatClp(uiState.montoClpPreview)
                        },
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = totalContentColor
                    )
                }
            }

            // Modo de reparto (solo Gasto; oculto en Transferencia e Ingreso)
            if (!isTransferencia &&
                (!isIngreso || NuevoGastoViewModel.ALLOW_INCOME_SPLIT_SELECTION)
            ) {
                Text(
                    text = "Modo de reparto",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModoReparto.selectableModes.forEach { modo ->
                        FilterChip(
                            selected = uiState.modoReparto == modo,
                            onClick = { viewModel.onModoRepartoSelected(modo) },
                            label = { Text(modo.sheetValue) }
                        )
                    }
                }

                if (uiState.modoReparto == ModoReparto.PORCENTAJE) {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (uiState.hasNegativePorcentaje) {
                                    "Los porcentajes no pueden ser negativos (suma: ${"%.2f".format(
                                        uiState.porcentajeSum
                                    )}%)"
                                } else {
                                    "Porcentaje por integrante (suma actual: ${"%.2f".format(
                                        uiState.porcentajeSum
                                    )}%)"
                                },
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (uiState.isPorcentajeSumValid) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                            uiState.integrantes.forEach { member ->
                                OutlinedTextField(
                                    value = uiState.porcentajesInput[member.email].orEmpty(),
                                    onValueChange = {
                                        viewModel.onPorcentajeChanged(member.email, it)
                                    },
                                    label = { Text("${member.displayName} (%)") },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal
                                    ),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            uiState.validationError?.let { error ->
                ErrorBannerCard(message = error)
            }

            Button(
                onClick = viewModel::guardarGasto,
                enabled = !uiState.isSaving && uiState.userEmail.isNotBlank(),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
            ) {
                if (uiState.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    val ctaLabel = when {
                        isTransferencia && uiState.selectedTransferRecipients.size >= 2 ->
                            "Guardar ${uiState.selectedTransferRecipients.size} transferencias"

                        isTransferencia -> "Guardar transferencia"

                        isIngreso -> "Guardar ingreso"

                        else -> "Guardar gasto"
                    }
                    Text(ctaLabel)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
