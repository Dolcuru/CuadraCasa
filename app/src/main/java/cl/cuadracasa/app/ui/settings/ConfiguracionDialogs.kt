package cl.cuadracasa.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons

@Composable
internal fun MemberEditorDialog(
    title: String,
    initialName: String,
    initialEmail: String,
    existingEmails: List<String>,
    isEditing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (nombre: String, email: String) -> Unit
) {
    var nameText by rememberSaveable(initialName) { mutableStateOf(initialName) }
    var emailText by rememberSaveable(initialEmail) { mutableStateOf(initialEmail) }

    val trimmedEmail = emailText.trim()
    val emailValid = ValidationUtils.isValidEmail(trimmedEmail)
    val isDuplicate = existingEmails.any { it.equals(trimmedEmail, ignoreCase = true) }
    val showEmailError = trimmedEmail.isNotEmpty() && (!emailValid || isDuplicate)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre") },
                    placeholder = { Text("Ej: Camila") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = emailText,
                    onValueChange = { emailText = it },
                    label = { Text("Correo electrónico") },
                    placeholder = { Text("ejemplo@correo.cl") },
                    singleLine = true,
                    isError = showEmailError,
                    supportingText = when {
                        trimmedEmail.isNotEmpty() && !emailValid -> {
                            { Text("Formato de correo inválido") }
                        }

                        isDuplicate -> {
                            { Text("Ese correo ya pertenece a otro integrante") }
                        }

                        isEditing && !trimmedEmail.equals(initialEmail, ignoreCase = true) -> {
                            {
                                Text(
                                    "Los movimientos ya registrados conservarán el correo anterior."
                                )
                            }
                        }

                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = emailValid && !isDuplicate,
                onClick = { onConfirm(nameText.trim(), trimmedEmail) }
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

@Composable
internal fun HouseholdSourcesCard(
    households: List<HogarOrigen>,
    activeSpreadsheetId: String,
    pendingCount: Int,
    isBusy: Boolean,
    onSelectHousehold: (HogarOrigen) -> Unit,
    onRenameHousehold: (HogarOrigen) -> Unit,
    onRemoveHousehold: (HogarOrigen) -> Unit,
    onLinkHouseholdClick: () -> Unit,
    onCreateHouseholdClick: () -> Unit
) {
    val canSwitch = !isBusy && pendingCount == 0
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
            Text(
                text = "Casas y origen de datos",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Cambia entre planillas de Google Sheets para llevar los gastos de cada " +
                    "casa por separado.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (pendingCount > 0) {
                val pendingText = if (pendingCount == 1) {
                    "1 movimiento pendiente"
                } else {
                    "$pendingCount movimientos pendientes"
                }
                Text(
                    text = "Tienes $pendingText. Sincroniza antes " +
                        "de cambiar o agregar otra casa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "Cambiando de casa"
                        }
                )
            }

            households.forEachIndexed { index, house ->
                val isActive = house.spreadsheetId == activeSpreadsheetId
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(
                            enabled = !isActive && canSwitch,
                            onClickLabel = "Cambiar a ${house.nombre}",
                            onClick = { onSelectHousehold(house) }
                        )
                        .semantics {
                            stateDescription = if (isActive) "Casa activa" else "Inactiva"
                        }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (isActive) {
                            Icons.Default.CheckCircle
                        } else {
                            CuadraCasaIcons.RadioButtonUnchecked
                        },
                        contentDescription = null,
                        tint = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = house.nombre,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isActive) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isActive) {
                                Text(
                                    text = "Activa",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(
                            text = "Planilla ${HogarOrigen.shortSpreadsheetId(
                                house.spreadsheetId
                            )}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onRenameHousehold(house) },
                        enabled = !isBusy
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Renombrar ${house.nombre}"
                        )
                    }
                    if (!isActive) {
                        IconButton(
                            onClick = { onRemoveHousehold(house) },
                            enabled = !isBusy
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Quitar ${house.nombre} de la lista",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onLinkHouseholdClick,
                    enabled = canSwitch,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = CuadraCasaIcons.AddLink,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Vincular",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onCreateHouseholdClick,
                    enabled = canSwitch,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Nueva casa",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun LinkHouseholdDialog(
    onDismiss: () -> Unit,
    onPickDriveSpreadsheet: (
        preselectedFileId: String?,
        onPicked: (spreadsheetId: String) -> Unit
    ) -> Unit,
    onConfirm: (nombre: String, spreadsheetId: String) -> Unit
) {
    var nameText by rememberSaveable { mutableStateOf("") }
    var urlText by rememberSaveable { mutableStateOf("") }
    var authorizedSpreadsheetId by rememberSaveable { mutableStateOf<String?>(null) }
    val trimmedName = nameText.trim()
    val extractedId = ValidationUtils.extractSpreadsheetId(urlText)
    val isAuthorizedFromPicker = extractedId != null && extractedId == authorizedSpreadsheetId
    val showUrlError = urlText.isNotBlank() && extractedId == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vincular otra planilla") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre de la casa") },
                    placeholder = { Text("Ej: Casa playa") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        onPickDriveSpreadsheet(null) { pickedId ->
                            authorizedSpreadsheetId = pickedId
                            urlText = ValidationUtils.canonicalSpreadsheetUrl(pickedId)
                        }
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = CuadraCasaIcons.Link,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = if (isAuthorizedFromPicker) {
                            "Cambiar planilla"
                        } else {
                            "Elegir en Google Drive"
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("Enlace de Google Sheets (opcional)") },
                    placeholder = { Text("https://docs.google.com/spreadsheets/d/...") },
                    minLines = 2,
                    maxLines = 3,
                    isError = showUrlError,
                    supportingText = when {
                        showUrlError -> {
                            { Text("No se detectó un ID válido de Google Sheets.") }
                        }

                        isAuthorizedFromPicker -> {
                            {
                                Text(
                                    "Planilla autorizada (${
                                        HogarOrigen.shortSpreadsheetId(extractedId)
                                    })"
                                )
                            }
                        }

                        extractedId != null -> {
                            {
                                Text(
                                    "Planilla ${
                                        HogarOrigen.shortSpreadsheetId(extractedId)
                                    } · se autorizará en Google Drive"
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
                enabled = trimmedName.isNotEmpty() && extractedId != null,
                onClick = {
                    val targetId = extractedId ?: return@TextButton
                    if (isAuthorizedFromPicker) {
                        onConfirm(trimmedName, targetId)
                    } else {
                        onPickDriveSpreadsheet(targetId) { pickedId ->
                            onConfirm(trimmedName, pickedId)
                        }
                    }
                }
            ) {
                Text(if (isAuthorizedFromPicker) "Vincular y usar" else "Autorizar y vincular")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
internal fun CreateHouseholdDialog(onDismiss: () -> Unit, onConfirm: (nombre: String) -> Unit) {
    var nameText by rememberSaveable { mutableStateOf("") }
    val trimmedName = nameText.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Crear nueva casa") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Se creará una nueva planilla de Google Sheets en tu Drive y " +
                        "pasarás a trabajar en ella.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre de la casa") },
                    placeholder = { Text("Ej: Depto Santiago") },
                    singleLine = true,
                    supportingText = if (trimmedName.isNotEmpty()) {
                        {
                            Text(
                                "Archivo en Drive: \"${HogarOrigen.buildSpreadsheetTitle(
                                    trimmedName
                                )}\""
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmedName.isNotEmpty(),
                onClick = { onConfirm(trimmedName) }
            ) {
                Text("Crear y activar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
internal fun RenameHouseholdDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (newName: String) -> Unit
) {
    var nameText by rememberSaveable(initialName) { mutableStateOf(initialName) }
    val trimmedName = nameText.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renombrar casa") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nombre") },
                    placeholder = { Text("Ej: Casa principal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = trimmedName.isNotEmpty(),
                onClick = { onConfirm(trimmedName) }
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
