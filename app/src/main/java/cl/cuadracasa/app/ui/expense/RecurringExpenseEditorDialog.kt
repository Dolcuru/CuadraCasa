package cl.cuadracasa.app.ui.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField

private val RECURRING_SPLIT_MODES = listOf(
    ModoReparto.IGUALES,
    ModoReparto.CIEN_COMUN,
    ModoReparto.PERSONAL
)

@Composable
internal fun RecurringExpenseEditorDialog(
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
    var errorResId by rememberSaveable { mutableStateOf<Int?>(null) }

    val selectedModo = ModoReparto.entries.firstOrNull { it.name == modoName }
        ?: ModoReparto.IGUALES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            val titleRes = if (isEditing) {
                R.string.recurring_editor_title_edit
            } else {
                R.string.recurring_editor_title_new
            }
            Text(stringResource(titleRes))
        },
        text = {
            RecurringEditorFormFields(
                descripcion = descripcion,
                onDescripcionChange = {
                    descripcion = it
                    errorResId = null
                },
                montoInput = montoInput,
                onMontoChange = {
                    montoInput = it
                    errorResId = null
                },
                dayInput = dayInput,
                onDayChange = { raw ->
                    dayInput = raw.filter { it.isDigit() }.take(2)
                    errorResId = null
                },
                categoria = categoria,
                expenseCategories = expenseCategories,
                onCategoriaSelect = { categoria = it },
                payerEmail = payerEmail,
                integrantes = integrantes,
                onPayerSelect = { payerEmail = it },
                selectedModo = selectedModo,
                onModoSelect = { modoName = it.name },
                errorText = errorResId?.let { stringResource(it) }
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val monto = montoInput.toLongOrNull() ?: 0L
                    val day = dayInput.toIntOrNull() ?: 0
                    val validationErrorRes = validateRecurringInput(descripcion, monto, day)
                    if (validationErrorRes != null) {
                        errorResId = validationErrorRes
                    } else {
                        onSave(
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
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
private fun RecurringEditorFormFields(
    descripcion: String,
    onDescripcionChange: (String) -> Unit,
    montoInput: String,
    onMontoChange: (String) -> Unit,
    dayInput: String,
    onDayChange: (String) -> Unit,
    categoria: String,
    expenseCategories: List<String>,
    onCategoriaSelect: (String) -> Unit,
    payerEmail: String,
    integrantes: List<Integrante>,
    onPayerSelect: (String) -> Unit,
    selectedModo: ModoReparto,
    onModoSelect: (ModoReparto) -> Unit,
    errorText: String?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = descripcion,
            onValueChange = onDescripcionChange,
            label = { Text(stringResource(R.string.common_description)) },
            placeholder = { Text(stringResource(R.string.recurring_editor_desc_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth()
        )
        AmountOutlinedTextField(
            value = montoInput,
            onValueChange = onMontoChange,
            label = stringResource(R.string.recurring_editor_amount_label),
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
            onValueChange = onDayChange,
            label = { Text(stringResource(R.string.recurring_editor_day_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            supportingText = { Text(stringResource(R.string.recurring_editor_day_hint)) },
            modifier = Modifier.fillMaxWidth()
        )
        RecurringDropdownField(
            label = stringResource(R.string.common_category),
            selectedLabel = categoria,
            options = expenseCategories.map { it to it },
            onSelect = onCategoriaSelect
        )
        if (integrantes.size > 1) {
            val selectedMemberLabel = integrantes
                .firstOrNull { it.email.equals(payerEmail, ignoreCase = true) }
                ?.displayName
                ?: payerEmail
            RecurringDropdownField(
                label = stringResource(R.string.common_paid_by),
                selectedLabel = selectedMemberLabel,
                options = integrantes.map { it.email to it.displayName },
                onSelect = onPayerSelect
            )
        }
        Text(
            text = stringResource(R.string.recurring_editor_split_heading),
            style = MaterialTheme.typography.labelLarge
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RECURRING_SPLIT_MODES.forEach { mode ->
                FilterChip(
                    selected = selectedModo == mode,
                    onClick = { onModoSelect(mode) },
                    label = { Text(mode.sheetValue) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        if (errorText != null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurringDropdownField(
    label: String,
    selectedLabel: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (value, displayLabel) ->
                DropdownMenuItem(
                    text = { Text(displayLabel) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    }
                )
            }
        }
    }
}

private fun validateRecurringInput(descripcion: String, monto: Long, day: Int): Int? = when {
    descripcion.isBlank() -> R.string.recurring_editor_error_desc
    monto <= 0L -> R.string.recurring_editor_error_amount
    day !in 1..31 -> R.string.recurring_editor_error_day
    else -> null
}
