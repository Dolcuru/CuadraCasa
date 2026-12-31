package cl.cuadracasa.app.ui.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val StringMapSaver = mapSaver<Map<String, String>>(
    save = { it },
    restore = { restored ->
        restored.mapNotNull { (key, value) ->
            (value as? String)?.let { key to it }
        }.toMap()
    }
)

private val EditorTipoOptions = listOf(
    TipoMovimiento.GASTO to R.string.expense_type_expense,
    TipoMovimiento.INGRESO to R.string.expense_type_income,
    TipoMovimiento.TRANSFERENCIA to R.string.expense_type_transfer
)

@Composable
internal fun MovimientoEditorDialog(
    initial: Movimiento,
    integrantes: List<Integrante>,
    expenseCategories: List<String>,
    incomeCategories: List<String>,
    onDismiss: () -> Unit,
    onSave: (Movimiento) -> Unit
) {
    val effectiveMembers = remember(integrantes, initial.pagadoPor, initial.detalleRepartoJson) {
        val base = integrantes.toMutableList()
        if (initial.pagadoPor.isNotBlank() &&
            base.none { it.email.equals(initial.pagadoPor, ignoreCase = true) }
        ) {
            base.add(
                Integrante(initial.pagadoPor, ValidationUtils.localPartOfEmail(initial.pagadoPor))
            )
        }
        val parsedDetalle = RepartoCalculator.fromJson(initial.detalleRepartoJson)
        parsedDetalle.keys.forEach { email ->
            if (email.isNotBlank() && base.none { it.email.equals(email, ignoreCase = true) }) {
                base.add(Integrante(email, ValidationUtils.localPartOfEmail(email)))
            }
        }
        base
    }

    val initialNormalizedModo = remember(initial.idUuid) {
        when (initial.modoReparto) {
            ModoReparto.INGRESO -> ModoReparto.PERSONAL
            ModoReparto.CIEN_COMUN -> ModoReparto.IGUALES
            ModoReparto.TRANSFERENCIA -> ModoReparto.IGUALES
            else -> initial.modoReparto
        }
    }
    val initialPorcentajesMap = remember(initial.idUuid, effectiveMembers) {
        val parsed = RepartoCalculator.fromJson(initial.detalleRepartoJson)
        effectiveMembers.associate { member ->
            val pct = parsed.entries
                .firstOrNull { it.key.equals(member.email, ignoreCase = true) }
                ?.value
            member.email to pct?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        }
    }
    val initialReceptorEmail = remember(initial.idUuid, effectiveMembers) {
        RepartoCalculator.fromJson(initial.detalleRepartoJson)
            .keys
            .firstOrNull { !it.equals(initial.pagadoPor, ignoreCase = true) }
            ?: effectiveMembers.firstOrNull {
                !it.email.equals(initial.pagadoPor, ignoreCase = true)
            }?.email.orEmpty()
    }

    var tipo by rememberSaveable(initial.idUuid) { mutableStateOf(initial.tipoMovimiento) }
    var fechaIso by rememberSaveable(initial.idUuid) { mutableStateOf(initial.fecha) }
    var pagadoPor by rememberSaveable(initial.idUuid) { mutableStateOf(initial.pagadoPor) }
    var receptorEmail by rememberSaveable(initial.idUuid) { mutableStateOf(initialReceptorEmail) }
    var categoria by rememberSaveable(initial.idUuid) { mutableStateOf(initial.categoria) }
    var descripcion by rememberSaveable(initial.idUuid) { mutableStateOf(initial.descripcion) }
    var moneda by rememberSaveable(initial.idUuid) { mutableStateOf(initial.moneda) }
    var montoInput by rememberSaveable(initial.idUuid) {
        val formatted = if (initial.moneda == Moneda.CLP) {
            initial.montoOriginal.roundToLong().toString()
        } else {
            initial.montoOriginal.toString()
        }
        mutableStateOf(formatted)
    }
    var tipoCambioInput by rememberSaveable(initial.idUuid) {
        mutableStateOf(initial.tipoCambio.toString())
    }
    var modoReparto by rememberSaveable(initial.idUuid) { mutableStateOf(initialNormalizedModo) }
    var porcentajesInput by rememberSaveable(
        initial.idUuid,
        stateSaver = StringMapSaver
    ) {
        mutableStateOf(initialPorcentajesMap)
    }
    var saveError by rememberSaveable(initial.idUuid) { mutableStateOf<String?>(null) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var categoryExpanded by rememberSaveable { mutableStateOf(false) }

    val isTransferencia = tipo == TipoMovimiento.TRANSFERENCIA
    val isIngreso = tipo == TipoMovimiento.INGRESO
    val availableReceptores = remember(effectiveMembers, pagadoPor) {
        effectiveMembers.filterNot { it.email.equals(pagadoPor, ignoreCase = true) }
    }
    val availableCategories = remember(tipo, categoria, expenseCategories, incomeCategories) {
        val base = if (tipo == TipoMovimiento.INGRESO) incomeCategories else expenseCategories
        if (categoria.isNotBlank() && base.none { it.equals(categoria, ignoreCase = true) }) {
            listOf(categoria) + base
        } else {
            base
        }
    }

    val montoParsed = ValidationUtils.parseNumber(montoInput) ?: 0.0
    val tipoCambioEffective = if (moneda == Moneda.CLP) {
        1.0
    } else {
        ValidationUtils.parseNumber(tipoCambioInput) ?: 0.0
    }
    val montoClpRaw = montoParsed * tipoCambioEffective
    val isMontoClpValid = montoClpRaw.isFinite() && montoClpRaw <= Long.MAX_VALUE.toDouble()
    val montoClp = if (isMontoClpValid) montoClpRaw.roundToLong().coerceAtLeast(0L) else 0L
    val parsedPorcentajes = remember(effectiveMembers, porcentajesInput) {
        effectiveMembers.associate { member ->
            member.email to
                (ValidationUtils.parseNumber(porcentajesInput[member.email].orEmpty()) ?: 0.0)
        }
    }
    val hasNegativePorcentaje = parsedPorcentajes.values.any { it < 0.0 }
    val porcentajeSum = parsedPorcentajes.values.sum()
    val isPorcentajeValid = isTransferencia ||
        isIngreso ||
        modoReparto != ModoReparto.PORCENTAJE ||
        (!hasNegativePorcentaje && abs(porcentajeSum - 100.0) <= 0.01)
    val isReceptorValid = !isTransferencia ||
        (receptorEmail.isNotBlank() && !receptorEmail.equals(pagadoPor, ignoreCase = true))

    val canSave = montoParsed > 0.0 &&
        tipoCambioEffective > 0.0 &&
        isMontoClpValid &&
        montoClp > 0L &&
        pagadoPor.isNotBlank() &&
        isReceptorValid &&
        (isTransferencia || (categoria.isNotBlank() && descripcion.isNotBlank())) &&
        isPorcentajeValid

    val resources = LocalResources.current

    if (showDatePicker) {
        val initialDate = runCatching {
            LocalDate.parse(fechaIso)
        }.getOrElse { DateTimeUtils.todaySantiago() }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeUtils.utcMillisFromLocalDate(initialDate)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            fechaIso = DateTimeUtils.formatLocalDate(
                                DateTimeUtils.localDateFromUtcMillis(millis)
                            )
                        }
                        showDatePicker = false
                    }
                ) { Text(stringResource(R.string.common_accept)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    EditorTipoOptions.forEachIndexed { index, (option, labelRes) ->
                        SegmentedButton(
                            selected = tipo == option,
                            onClick = {
                                if (tipo != option) {
                                    tipo = option
                                    when (option) {
                                        TipoMovimiento.TRANSFERENCIA -> {
                                            categoria = Constants.CATEGORY_TRANSFERENCIA
                                            if (receptorEmail.isBlank() ||
                                                receptorEmail.equals(pagadoPor, ignoreCase = true)
                                            ) {
                                                receptorEmail = effectiveMembers.firstOrNull {
                                                    !it.email.equals(pagadoPor, ignoreCase = true)
                                                }?.email.orEmpty()
                                            }
                                        }

                                        TipoMovimiento.INGRESO -> {
                                            if (incomeCategories.none {
                                                    it.equals(categoria, ignoreCase = true)
                                                }
                                            ) {
                                                categoria = incomeCategories.firstOrNull().orEmpty()
                                            }
                                        }

                                        TipoMovimiento.GASTO -> {
                                            if (expenseCategories.none {
                                                    it.equals(categoria, ignoreCase = true)
                                                }
                                            ) {
                                                categoria =
                                                    expenseCategories.firstOrNull().orEmpty()
                                            }
                                        }
                                    }
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index,
                                EditorTipoOptions.size
                            ),
                            label = {
                                Text(
                                    text = stringResource(labelRes),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }

                OutlinedButton(
                    onClick = { showDatePicker = true },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        Icons.Default.DateRange,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.editor_date_value, fechaIso),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Text(
                    text = stringResource(
                        when (tipo) {
                            TipoMovimiento.TRANSFERENCIA -> R.string.editor_sender_payer
                            TipoMovimiento.INGRESO -> R.string.expense_contributed_by_label
                            TipoMovimiento.GASTO -> R.string.common_paid_by
                        }
                    ),
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    effectiveMembers.forEach { member ->
                        FilterChip(
                            selected = pagadoPor.equals(member.email, ignoreCase = true),
                            onClick = {
                                pagadoPor = member.email
                                if (receptorEmail.equals(member.email, ignoreCase = true)) {
                                    receptorEmail = effectiveMembers.firstOrNull {
                                        !it.email.equals(member.email, ignoreCase = true)
                                    }?.email.orEmpty()
                                }
                                saveError = null
                            },
                            label = { Text(member.displayName) }
                        )
                    }
                }

                if (isTransferencia) {
                    Text(
                        text = stringResource(R.string.expense_recipient_heading),
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        availableReceptores.forEach { member ->
                            FilterChip(
                                selected = receptorEmail.equals(member.email, ignoreCase = true),
                                onClick = {
                                    receptorEmail = member.email
                                    saveError = null
                                },
                                label = { Text(member.displayName) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = Constants.CATEGORY_TRANSFERENCIA,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.common_category)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    ExposedDropdownMenuBox(
                        expanded = categoryExpanded,
                        onExpandedChange = { categoryExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = categoria,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.common_category)) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(
                                    expanded = categoryExpanded
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = categoryExpanded,
                            onDismissRequest = { categoryExpanded = false }
                        ) {
                            availableCategories.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        categoria = option
                                        categoryExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = descripcion,
                    onValueChange = { descripcion = it },
                    label = {
                        Text(
                            stringResource(
                                if (isTransferencia) {
                                    R.string.expense_description_optional
                                } else {
                                    R.string.common_description
                                }
                            )
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Moneda.entries.forEach { option ->
                        FilterChip(
                            selected = moneda == option,
                            onClick = {
                                moneda = option
                                if (option == Moneda.CLP) {
                                    tipoCambioInput = "1.0"
                                    val parsedCurrent = ValidationUtils.parseNumber(montoInput)
                                    montoInput = if (parsedCurrent != null && parsedCurrent > 0.0) {
                                        parsedCurrent.roundToLong().toString().take(12)
                                    } else {
                                        montoInput.filter { it.isDigit() }.take(12)
                                    }
                                } else if ((ValidationUtils.parseNumber(tipoCambioInput) ?: 0.0) <=
                                    1.0
                                ) {
                                    tipoCambioInput = ""
                                }
                            },
                            label = { Text(option.code) }
                        )
                    }
                }

                AmountOutlinedTextField(
                    value = montoInput,
                    onValueChange = { montoInput = it },
                    label = stringResource(R.string.expense_amount_currency_label, moneda.code),
                    formatClp = moneda == Moneda.CLP,
                    inputFilter = if (moneda == Moneda.CLP) {
                        { raw -> raw.filter { it.isDigit() }.take(12) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (moneda == Moneda.CLP) {
                            KeyboardType.Number
                        } else {
                            KeyboardType.Decimal
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (moneda == Moneda.USD) {
                    OutlinedTextField(
                        value = tipoCambioInput,
                        onValueChange = { tipoCambioInput = it },
                        label = { Text(stringResource(R.string.expense_exchange_rate_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = stringResource(
                        R.string.editor_total_clp,
                        ValidationUtils.formatClp(montoClp)
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                if (!isTransferencia && !isIngreso) {
                    Text(
                        stringResource(R.string.common_split_mode),
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ModoReparto.selectableModes.forEach { modo ->
                            FilterChip(
                                selected = modoReparto == modo,
                                onClick = {
                                    modoReparto = modo
                                    saveError = null
                                    if (modo == ModoReparto.PORCENTAJE &&
                                        effectiveMembers.isNotEmpty() &&
                                        porcentajesInput.values.all { it.isBlank() }
                                    ) {
                                        val eq = RepartoCalculator.calcularDetalleReparto(
                                            modo = ModoReparto.IGUALES,
                                            integrantes = effectiveMembers,
                                            pagadoPorEmail = pagadoPor
                                        )
                                        porcentajesInput = eq.mapValues { (_, v) ->
                                            String.format(Locale.US, "%.2f", v)
                                        }
                                    }
                                },
                                label = { Text(modo.sheetValue) }
                            )
                        }
                    }

                    if (modoReparto == ModoReparto.PORCENTAJE) {
                        effectiveMembers.forEach { member ->
                            OutlinedTextField(
                                value = porcentajesInput[member.email].orEmpty(),
                                onValueChange = { v ->
                                    porcentajesInput = porcentajesInput + (member.email to v)
                                    saveError = null
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            R.string.editor_member_percent_label,
                                            member.displayName
                                        )
                                    )
                                },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal
                                ),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (!isPorcentajeValid) {
                            val errorText = if (hasNegativePorcentaje) {
                                stringResource(R.string.editor_percentage_negative_error)
                            } else {
                                val formattedSum = String.format(Locale.US, "%.2f", porcentajeSum)
                                stringResource(R.string.editor_percentage_sum_error, formattedSum)
                            }
                            Text(
                                text = errorText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                saveError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    val resolvedModo: ModoReparto
                    val resolvedDetalleJson: String
                    val resolvedCategoria: String
                    val resolvedDescripcion: String

                    if (isTransferencia) {
                        val receptorName = effectiveMembers.firstOrNull {
                            it.email.equals(receptorEmail, ignoreCase = true)
                        }?.displayName ?: receptorEmail
                        resolvedModo = ModoReparto.TRANSFERENCIA
                        resolvedDetalleJson = RepartoCalculator.toJson(
                            linkedMapOf(receptorEmail.trim() to 100.0)
                        )
                        resolvedCategoria = Constants.CATEGORY_TRANSFERENCIA
                        resolvedDescripcion = descripcion.trim()
                            .ifBlank {
                                resources.getString(
                                    R.string.editor_default_transfer_desc,
                                    receptorName
                                )
                            }
                    } else if (isIngreso) {
                        resolvedModo = ModoReparto.INGRESO
                        resolvedDetalleJson = "{}"
                        resolvedCategoria = categoria
                        resolvedDescripcion = descripcion.trim()
                    } else {
                        val existingDetalleEmpty =
                            RepartoCalculator.fromJson(initial.detalleRepartoJson).isEmpty()
                        val splitChanged = tipo != initial.tipoMovimiento ||
                            modoReparto != initialNormalizedModo ||
                            existingDetalleEmpty ||
                            (
                                modoReparto == ModoReparto.PERSONAL &&
                                    !pagadoPor.equals(initial.pagadoPor, ignoreCase = true)
                                ) ||
                            (
                                modoReparto == ModoReparto.PORCENTAJE &&
                                    porcentajesInput != initialPorcentajesMap
                                )

                        if (!splitChanged && initial.detalleRepartoJson.isNotBlank()) {
                            resolvedModo = initial.modoReparto
                            resolvedDetalleJson = initial.detalleRepartoJson
                        } else {
                            resolvedModo = modoReparto
                            val detalle = try {
                                RepartoCalculator.calcularDetalleReparto(
                                    modo = modoReparto,
                                    integrantes = effectiveMembers,
                                    pagadoPorEmail = pagadoPor,
                                    porcentajesManuales = parsedPorcentajes
                                )
                            } catch (e: IllegalArgumentException) {
                                saveError = e.message ?: resources.getString(
                                    R.string.editor_invalid_split
                                )
                                return@TextButton
                            }
                            resolvedDetalleJson = RepartoCalculator.toJson(detalle)
                        }
                        resolvedCategoria = categoria
                        resolvedDescripcion = descripcion.trim()
                    }

                    val mesAnio = runCatching { DateTimeUtils.deriveMesAnio(fechaIso) }
                        .getOrElse { fechaIso.take(7) }
                    onSave(
                        initial.copy(
                            fecha = fechaIso,
                            mesAnio = mesAnio,
                            pagadoPor = pagadoPor,
                            categoria = resolvedCategoria,
                            descripcion = resolvedDescripcion,
                            moneda = moneda,
                            montoOriginal = montoParsed,
                            tipoCambio = tipoCambioEffective,
                            montoClp = montoClp,
                            modoReparto = resolvedModo,
                            detalleRepartoJson = resolvedDetalleJson,
                            tipoMovimiento = tipo
                        )
                    )
                }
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
