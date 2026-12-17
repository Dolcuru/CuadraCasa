package cl.cuadracasa.app.ui.onboarding

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons

@Composable
fun LoginScreen(
    uiState: AuthOnboardingUiState,
    onSignInClick: () -> Unit,
    onRetryMissingScopes: () -> Unit,
    onRetryUserInfo: () -> Unit,
    onSaveManualName: (String) -> Unit,
    onOpenManualEmail: () -> Unit,
    onDismissManualEmail: () -> Unit,
    onSaveManualEmailAndName: (String, String) -> Unit,
    onDismissMissingScopes: () -> Unit,
    onCreateSpreadsheetClick: () -> Unit,
    onLinkSpreadsheetClick: () -> Unit,
    onContinueToApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var manualNameInput by rememberSaveable(uiState.userName) { mutableStateOf(uiState.userName) }

    if (uiState.showManualEmailDialog) {
        ManualEmailDialog(
            message = uiState.manualEmailDialogMessage,
            initialEmail = uiState.userEmail,
            initialName = uiState.userName,
            onDismiss = onDismissManualEmail,
            onConfirm = onSaveManualEmailAndName
        )
    }

    if (uiState.missingScopes.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onDismissMissingScopes,
            title = { Text("Permisos incompletos") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "CuadraCasa necesita los siguientes permisos de Google para " +
                            "funcionar:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    uiState.missingScopes.forEach { scope ->
                        Text(
                            text = "• ${describeGoogleScope(scope)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDismissMissingScopes()
                        onRetryMissingScopes()
                    }
                ) {
                    Text("Reintentar autorización")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissMissingScopes) {
                    Text("Cerrar")
                }
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_login_brand_mark),
                contentDescription = "Emblema de CuadraCasa",
                modifier = Modifier.size(88.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "CuadraCasa",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Gastos, presupuesto y saldos del hogar sincronizados en Google Sheets.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            if (uiState.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.semantics {
                        contentDescription = "Cargando sesión"
                    }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (!uiState.isAuthorized) {
                Button(
                    onClick = onSignInClick,
                    enabled = !uiState.isLoading,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Text("Iniciar sesión con Google")
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Inicia sesión con tu cuenta de Google. El permiso de Google Drive " +
                        "se solicitará solo al crear o vincular una planilla.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Constants.PRIVACY_POLICY_URL.toUri())
                            )
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Política de Privacidad")
                }
            } else {
                // Perfil del usuario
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
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null)
                            Text(
                                text = uiState.userName.ifBlank { "Integrante conectado" },
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        if (uiState.userEmail.isNotBlank()) {
                            Text(
                                text = uiState.userEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "Sin correo verificado. Es obligatorio para registrar " +
                                    "gastos o vincularte.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onRetryUserInfo) {
                                    Text("Reintentar perfil")
                                }
                                TextButton(onClick = onOpenManualEmail) {
                                    Text("Ingresar correo")
                                }
                            }
                        }

                        if (uiState.needsManualName) {
                            OutlinedTextField(
                                value = manualNameInput,
                                onValueChange = { manualNameInput = it },
                                label = { Text("Tu nombre para mostrar") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            TextButton(
                                onClick = { onSaveManualName(manualNameInput) },
                                enabled = manualNameInput.isNotBlank()
                            ) {
                                Text("Guardar nombre")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                if (!uiState.spreadsheetId.isNullOrBlank()) {
                    Button(
                        onClick = onContinueToApp,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text(
                            if (uiState.hasDriveAccess) {
                                "Entrar al hogar"
                            } else {
                                "Autorizar Google Drive y entrar"
                            }
                        )
                    }
                    if (!uiState.hasDriveAccess) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Solo se pedirá acceso a las planillas de CuadraCasa en tu " +
                                "Google Drive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    Text(
                        text = "Vincula tu hogar",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { heading() }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = onCreateSpreadsheetClick,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Icon(
                            imageVector = CuadraCasaIcons.AddCircleOutline,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text("Crear planilla del hogar")
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = onLinkSpreadsheetClick,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Icon(
                            imageVector = CuadraCasaIcons.Link,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text("Vincular planilla existente")
                    }
                }
            }
        }
    }
}

internal fun describeGoogleScope(scope: String): String {
    val clean = scope.trim().lowercase()
    return when {
        clean.contains("drive.file") ->
            "Crear, leer y actualizar únicamente las planillas de CuadraCasa en tu Google Drive"

        clean.contains("userinfo.email") || clean == "email" ->
            "Leer tu correo electrónico para identificarte en el hogar"

        clean.contains("userinfo.profile") || clean == "profile" ->
            "Leer tu nombre de perfil para mostrarlo a los integrantes"

        else -> "Permiso de Google requerido ($scope)"
    }
}
