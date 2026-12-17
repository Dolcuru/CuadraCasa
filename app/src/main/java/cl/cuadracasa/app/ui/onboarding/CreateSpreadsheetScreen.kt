package cl.cuadracasa.app.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateSpreadsheetScreen(
    uiState: AuthOnboardingUiState,
    onBack: () -> Unit,
    onUpdateHouseName: (String) -> Unit,
    onAddAdditionalMember: () -> Unit,
    onRemoveAdditionalMember: (Int) -> Unit,
    onUpdateAdditionalEmail: (Int, String) -> Unit,
    onOpenManualEmail: () -> Unit,
    onDismissManualEmail: () -> Unit,
    onSaveManualEmailAndName: (String, String) -> Unit,
    onCreateClick: () -> Unit
) {
    if (uiState.showManualEmailDialog) {
        ManualEmailDialog(
            message = uiState.manualEmailDialogMessage,
            initialEmail = uiState.userEmail,
            initialName = uiState.userName,
            onDismiss = onDismissManualEmail,
            onConfirm = onSaveManualEmailAndName
        )
    }

    val creatorEmailNormalized = uiState.userEmail.trim().lowercase()
    val additionalNormalized = uiState.additionalEmails.map { it.trim().lowercase() }
    val emailCounts = additionalNormalized.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
    val hasDuplicates = additionalNormalized.any { normalized ->
        normalized.isNotBlank() &&
            (normalized == creatorEmailNormalized || (emailCounts[normalized] ?: 0) > 1)
    }
    val allEnteredValid = !hasDuplicates && uiState.additionalEmails.all { email ->
        email.isBlank() || ValidationUtils.isValidEmail(email)
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Crear planilla del hogar") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Volver"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    ) { innerPadding ->
        AdaptiveContentContainer(
            maxWidth = 640.dp,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val cleanHouseName = uiState.houseName.trim()
                val sheetTitlePreview = HogarOrigen.buildSpreadsheetTitle(cleanHouseName)

                Text(
                    text = "Se creará \"$sheetTitlePreview\" en tu Google Drive con las " +
                        "4 hojas (Movimientos, Presupuesto, Liquidación y Configuración) y se " +
                        "compartirá como Editor con los correos ingresados.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = uiState.houseName,
                    onValueChange = onUpdateHouseName,
                    label = { Text("Nombre de la casa") },
                    placeholder = { Text("Ej: Casa Viña, Depto Santiago") },
                    singleLine = true,
                    supportingText = {
                        Text(
                            if (cleanHouseName.isNotEmpty()) {
                                "Archivo en Google Drive: \"$sheetTitlePreview\""
                            } else {
                                "Se usará para nombrar el archivo de Google Sheets."
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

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
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Integrante 1 (Creador)",
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (uiState.userEmail.isNotBlank()) {
                            Text(
                                text = "${uiState.userName.ifBlank {
                                    ValidationUtils.localPartOfEmail(uiState.userEmail)
                                }} (${uiState.userEmail})",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            Text(
                                text = "Debes ingresar tu correo electrónico antes de crear la " +
                                    "planilla.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(onClick = onOpenManualEmail) {
                                Text("Ingresar mi correo")
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Participantes (${1 + uiState.additionalEmails.size}/" +
                            "${Constants.MAX_HOUSEHOLD_MEMBERS})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() }
                    )
                    Text(
                        text = "Hasta ${Constants.MAX_ADDITIONAL_MEMBERS} adicionales",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                uiState.additionalEmails.forEachIndexed { index, email ->
                    val trimmed = email.trim()
                    val normalized = trimmed.lowercase()
                    val invalidFormat =
                        trimmed.isNotBlank() && !ValidationUtils.isValidEmail(trimmed)
                    val isDuplicate = normalized.isNotBlank() &&
                        (normalized == creatorEmailNormalized || (emailCounts[normalized] ?: 0) > 1)
                    val isError = invalidFormat || isDuplicate
                    OutlinedTextField(
                        value = email,
                        onValueChange = { onUpdateAdditionalEmail(index, it) },
                        label = { Text("Correo integrante ${index + 2}") },
                        placeholder = { Text("ejemplo@correo.cl") },
                        singleLine = true,
                        isError = isError,
                        trailingIcon = {
                            IconButton(onClick = { onRemoveAdditionalMember(index) }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Quitar integrante ${index + 2}"
                                )
                            }
                        },
                        supportingText = when {
                            invalidFormat -> {
                                { Text("Formato de correo inválido") }
                            }

                            isDuplicate -> {
                                { Text("Este correo ya está agregado") }
                            }

                            trimmed.isNotBlank() -> {
                                {
                                    Text(
                                        "Nombre inicial: ${ValidationUtils.localPartOfEmail(
                                            trimmed
                                        )}"
                                    )
                                }
                            }

                            else -> null
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = if (index <
                                uiState.additionalEmails.lastIndex
                            ) {
                                ImeAction.Next
                            } else {
                                ImeAction.Done
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (uiState.canAddMoreMembers) {
                    OutlinedButton(
                        onClick = onAddAdditionalMember,
                        enabled = !uiState.isLoading,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Agregar siguiente integrante")
                    }
                }

                uiState.errorMessage?.let { error ->
                    ErrorBannerCard(message = error)
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (uiState.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .semantics {
                                contentDescription = "Creando planilla"
                            }
                    )
                } else {
                    if (!uiState.hasDriveAccess) {
                        Text(
                            text = "Al crear la planilla, Google te pedirá permiso para guardar " +
                                "y actualizar solo los archivos de CuadraCasa en tu Drive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = onCreateClick,
                        enabled = allEnteredValid &&
                            uiState.userEmail.isNotBlank() &&
                            cleanHouseName.isNotBlank(),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text("Crear planilla")
                    }
                }
            }
        }
    }
}
