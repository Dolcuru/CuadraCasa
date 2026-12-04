package cl.cuadracasa.app.ui.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
            else -> initial.modoReparto
        }
    }
    val initialPorcentajesMap = remember(initial.idUuid, effectiveMembers) {
        val parsed = RepartoCalculator.fromJson(initial.detalleRepartoJson)
        effectiveMembers.associate { member ->
            val pct = parsed.entries
                .firstOrNull { it.key.equals(member.email, ignoreCase = true) }
                ?.value
            member.email to (pct?.let { "%.2f".format(it).replace(",", ".") } ?: "")
        }
    }

    var tipo by remember(initial.idUuid) { mutableStateOf(initial.tipoMovimiento) }
    var fechaIso by remember(initial.idUuid) { mutableStateOf(initial.fecha) }
    var pagadoPor by remember(initial.idUuid) { mutableStateOf(initial.pagadoPor) }
    var categoria by remember(initial.idUuid) { mutableStateOf(initial.categoria) }
    var descripcion by remember(initial.idUuid) { mutableStateOf(initial.descripcion) }
    var moneda by remember(initial.idUuid) { mutableStateOf(initial.moneda) }
    var montoInput by remember(initial.idUuid) {
        val formatted = if (initial.moneda == Moneda.CLP) {
            initial.montoOriginal.roundToLong().toString()
        } else {
            initial.montoOriginal.toString()
        }
        mutableStateOf(formatted)
    }
    var tipoCambioInput by remember(initial.idUuid) {
        mutableStateOf(initial.tipoCambio.toString())
    }
    var modoReparto by remember(initial.idUuid) { mutableStateOf(initialNormalizedModo) }
    var porcentajesInput by remember(initial.idUuid) { mutableStateOf(initialPorcentajesMap) }
    var saveError by remember(initial.idUuid) { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }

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
    val parsedPorcentajes = effectiveMembers.associate { member ->
        member.email to
            (ValidationUtils.parseNumber(porcentajesInput[member.email].orEmpty()) ?: 0.0)
    }
    val hasNegativePorcentaje = parsedPorcentajes.values.any { it < 0.0 }
    val porcentajeSum = parsedPorcentajes.values.sum()
    val isPorcentajeValid = modoReparto != ModoReparto.PORCENTAJE ||
        (!hasNegativePorcentaje && abs(porcentajeSum - 100.0) <= 0.01)

    val canSave = montoParsed > 0.0 &&
        tipoCambioEffective > 0.0 &&
        isMontoClpValid &&
        montoClp > 0L &&
        pagadoPor.isNotBlank() &&
        categoria.isNotBlank() &&
        descripcion.isNotBlank() &&
        isPorcentajeValid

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
                ) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar registro") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val tipoOptions = listOf(
                    TipoMovimiento.GASTO to "Gasto",
                    TipoMovimiento.INGRESO to "Ingreso"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    tipoOptions.forEachIndexed { index, (option, label) ->
                        SegmentedButton(
                            selected = tipo == option,
                            onClick = {
                                if (tipo != option) {
                                    tipo = option
                                    val nextCats = if (option == TipoMovimiento.INGRESO) {
                                        incomeCategories
                                    } else {
                                        expenseCategories
                                    }
                                    if (nextCats.none { it.equals(categoria, ignoreCase = true) }) {
                                        categoria = nextCats.firstOrNull().orEmpty()
                                    }
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, tipoOptions.size),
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

                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Fecha: $fechaIso")
                }

                Text(
                    text = if (tipo == TipoMovimiento.INGRESO) "Aportado por" else "Pagado por",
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
                                saveError = null
                            },
                            label = { Text(member.displayName) }
                        )
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value = categoria,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Categoría") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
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

                OutlinedTextField(
                    value = descripcion,
                    onValueChange = { descripcion = it },
                    label = { Text("Descripción") },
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
                                if (option == Moneda.CLP) tipoCambioInput = "1.0"
                            },
                            label = { Text(option.code) }
                        )
                    }
                }

                OutlinedTextField(
                    value = montoInput,
                    onValueChange = { montoInput = it },
                    label = { Text("Monto (${moneda.code})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (moneda == Moneda.USD) {
                    OutlinedTextField(
                        value = tipoCambioInput,
                        onValueChange = { tipoCambioInput = it },
                        label = { Text("Tipo de cambio (CLP por USD)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text(
                    text = "Total CLP: ${ValidationUtils.formatClp(montoClp)}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.primary
                )

                Text("Modo de reparto", style = MaterialTheme.typography.labelLarge)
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
                                        "%.2f".format(v).replace(",", ".")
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
                            label = { Text("% ${member.displayName}") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!isPorcentajeValid) {
                        val errorText = if (hasNegativePorcentaje) {
                            "Los porcentajes no pueden ser negativos."
                        } else {
                            "Los porcentajes deben sumar 100% (actual: ${"%.2f".format(
                                porcentajeSum
                            )}%)."
                        }
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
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
                    val splitChanged = modoReparto != initialNormalizedModo ||
                        (
                            modoReparto == ModoReparto.PERSONAL &&
                                !pagadoPor.equals(initial.pagadoPor, ignoreCase = true)
                            ) ||
                        (
                            modoReparto == ModoReparto.PORCENTAJE &&
                                porcentajesInput != initialPorcentajesMap
                            )

                    val resolvedModo: ModoReparto
                    val resolvedDetalleJson: String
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
                            saveError = e.message ?: "Reparto inválido."
                            return@TextButton
                        }
                        resolvedDetalleJson = RepartoCalculator.toJson(detalle)
                    }

                    val mesAnio = runCatching { DateTimeUtils.deriveMesAnio(fechaIso) }
                        .getOrElse { fechaIso.take(7) }
                    onSave(
                        initial.copy(
                            fecha = fechaIso,
                            mesAnio = mesAnio,
                            pagadoPor = pagadoPor,
                            categoria = categoria,
                            descripcion = descripcion.trim(),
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
