package cl.cuadracasa.app.ui.onboarding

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkSpreadsheetScreen(
    uiState: AuthOnboardingUiState,
    onBack: () -> Unit,
    onUpdateLinkUrl: (String) -> Unit,
    onDismissManualEmail: () -> Unit,
    onSaveManualEmailAndName: (String, String) -> Unit,
    onPickFromDrive: (preselectedFileId: String?) -> Unit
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

    val extractedId = ValidationUtils.extractSpreadsheetId(uiState.linkUrl)

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Vincular planilla existente") },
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
                Text(
                    text = "Elige la planilla compartida de tu hogar desde Google Drive para " +
                        "autorizar el acceso solo a ese archivo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (uiState.isLoading) {
                    Spacer(modifier = Modifier.height(8.dp))
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .semantics {
                                contentDescription = "Verificando y vinculando planilla"
                            }
                    )
                } else {
                    Button(
                        onClick = { onPickFromDrive(null) },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Icon(
                            imageVector = CuadraCasaIcons.Link,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Elegir planilla en Google Drive")
                    }
                }

                uiState.errorMessage?.let { error ->
                    ErrorBannerCard(message = error)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Text(
                        text = "o pega el enlace compartido",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }

                OutlinedTextField(
                    value = uiState.linkUrl,
                    onValueChange = onUpdateLinkUrl,
                    label = { Text("Enlace de Google Sheets") },
                    placeholder = { Text("https://docs.google.com/spreadsheets/d/...") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !uiState.isLoading,
                    isError = uiState.linkUrl.isNotBlank() && extractedId == null,
                    supportingText = when {
                        uiState.linkUrl.isNotBlank() && extractedId == null -> {
                            { Text("No se detectó un ID válido de Google Sheets en el enlace.") }
                        }

                        extractedId != null -> {
                            { Text("ID detectado: $extractedId") }
                        }

                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = { onPickFromDrive(extractedId) },
                    enabled = !uiState.isLoading && extractedId != null,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Text("Autorizar y vincular enlace")
                }
            }
        }
    }
}
