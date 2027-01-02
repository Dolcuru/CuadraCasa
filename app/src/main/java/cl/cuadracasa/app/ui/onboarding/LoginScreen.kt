package cl.cuadracasa.app.ui.onboarding

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.ReportDrawn
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import java.util.Locale

@Composable
fun LoginScreen(
    uiState: AuthOnboardingUiState,
    onSignInClick: () -> Unit,
    onExploreDemoClick: () -> Unit,
    onCarouselCompleted: () -> Unit,
    onRetryUserInfo: () -> Unit,
    onSaveManualName: (String) -> Unit,
    onOpenManualEmail: () -> Unit,
    onDismissManualEmail: () -> Unit,
    onSaveManualEmailAndName: (String, String) -> Unit,
    onCreateSpreadsheetClick: () -> Unit,
    onLinkSpreadsheetClick: () -> Unit,
    onContinueToApp: () -> Unit,
    modifier: Modifier = Modifier,
    onAnalyticsEnabledChanged: (Boolean) -> Unit = {}
) {
    var manualNameInput by rememberSaveable(uiState.userName) { mutableStateOf(uiState.userName) }
    val showWelcomePreview = !uiState.isAuthorized && uiState.spreadsheetId.isNullOrBlank()

    if (uiState.showManualEmailDialog) {
        ManualEmailDialog(
            message = uiState.manualEmailDialogMessage,
            initialEmail = uiState.userEmail,
            initialName = uiState.userName,
            onDismiss = onDismissManualEmail,
            onConfirm = onSaveManualEmailAndName
        )
    }

    val loadingSessionA11y = stringResource(R.string.onboarding_login_loading_a11y)
    if (!uiState.isLoading) {
        ReportDrawn()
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
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_login_brand_mark),
                contentDescription = stringResource(R.string.onboarding_login_brand_a11y),
                modifier = Modifier.size(if (showWelcomePreview) 72.dp else 88.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.onboarding_login_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (showWelcomePreview) {
                Spacer(modifier = Modifier.height(20.dp))
                WelcomePreviewCarousel(onCarouselCompleted = onCarouselCompleted)
                Spacer(modifier = Modifier.height(20.dp))
            } else {
                Spacer(modifier = Modifier.height(32.dp))
            }

            if (uiState.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.semantics {
                        contentDescription = loadingSessionA11y
                    }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (!uiState.isAuthorized) {
                LoginUnauthorizedActions(
                    uiState = uiState,
                    showWelcomePreview = showWelcomePreview,
                    onSignInClick = onSignInClick,
                    onExploreDemoClick = onExploreDemoClick,
                    onAnalyticsEnabledChanged = onAnalyticsEnabledChanged
                )
            } else {
                LoginAuthorizedSection(
                    uiState = uiState,
                    manualNameInput = manualNameInput,
                    onManualNameChange = { manualNameInput = it },
                    onRetryUserInfo = onRetryUserInfo,
                    onSaveManualName = onSaveManualName,
                    onOpenManualEmail = onOpenManualEmail,
                    onCreateSpreadsheetClick = onCreateSpreadsheetClick,
                    onLinkSpreadsheetClick = onLinkSpreadsheetClick,
                    onContinueToApp = onContinueToApp
                )
            }
        }
    }
}

@Composable
private fun LoginUnauthorizedActions(
    uiState: AuthOnboardingUiState,
    showWelcomePreview: Boolean,
    onSignInClick: () -> Unit,
    onExploreDemoClick: () -> Unit,
    onAnalyticsEnabledChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    Button(
        onClick = onSignInClick,
        enabled = !uiState.isLoading,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
    ) {
        Text(stringResource(R.string.onboarding_login_sign_in_google))
    }
    if (showWelcomePreview) {
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onExploreDemoClick,
            enabled = !uiState.isLoading,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
        ) {
            Text(stringResource(R.string.onboarding_login_explore_demo))
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = stringResource(R.string.onboarding_drive_picker_privacy_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    if (showWelcomePreview) {
        Spacer(modifier = Modifier.height(12.dp))
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .toggleable(
                        value = uiState.analyticsEnabled,
                        enabled = !uiState.isLoading,
                        role = Role.Checkbox,
                        onValueChange = onAnalyticsEnabledChanged
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Checkbox(
                    checked = uiState.analyticsEnabled,
                    onCheckedChange = null,
                    enabled = !uiState.isLoading,
                    modifier = Modifier.clearAndSetSemantics {}
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_analytics_optin_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(R.string.onboarding_analytics_optin_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(4.dp))
    TextButton(
        onClick = {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Constants.PRIVACY_POLICY_URL.toUri())
                )
            }.onFailure {
                Toast.makeText(
                    context,
                    context.getString(R.string.onboarding_privacy_browser_unavailable),
                    Toast.LENGTH_SHORT
                ).show()
            }
        },
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Text(stringResource(R.string.onboarding_login_privacy_policy))
    }
}

@Composable
private fun LoginAuthorizedSection(
    uiState: AuthOnboardingUiState,
    manualNameInput: String,
    onManualNameChange: (String) -> Unit,
    onRetryUserInfo: () -> Unit,
    onSaveManualName: (String) -> Unit,
    onOpenManualEmail: () -> Unit,
    onCreateSpreadsheetClick: () -> Unit,
    onLinkSpreadsheetClick: () -> Unit,
    onContinueToApp: () -> Unit
) {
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
                    text = uiState.userName.ifBlank {
                        stringResource(R.string.onboarding_login_connected_member_fallback)
                    },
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
                    text = stringResource(R.string.onboarding_login_missing_email_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = onRetryUserInfo) {
                        Text(stringResource(R.string.onboarding_login_retry_profile))
                    }
                    TextButton(onClick = onOpenManualEmail) {
                        Text(stringResource(R.string.onboarding_login_enter_email))
                    }
                }
            }

            if (uiState.needsManualName) {
                OutlinedTextField(
                    value = manualNameInput,
                    onValueChange = onManualNameChange,
                    label = {
                        Text(stringResource(R.string.onboarding_login_display_name_label))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = { onSaveManualName(manualNameInput) },
                    enabled = manualNameInput.isNotBlank()
                ) {
                    Text(stringResource(R.string.onboarding_login_save_name))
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
                    stringResource(R.string.onboarding_login_enter_household)
                } else {
                    stringResource(R.string.onboarding_login_authorize_drive_and_enter)
                }
            )
        }
        if (!uiState.hasDriveAccess) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.onboarding_drive_picker_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    } else {
        Text(
            text = stringResource(R.string.onboarding_login_link_household_heading),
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
            Text(stringResource(R.string.onboarding_create_spreadsheet_title))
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
            Text(stringResource(R.string.onboarding_link_spreadsheet_title))
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = stringResource(R.string.onboarding_drive_picker_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun MissingScopesDialog(
    missingScopes: List<String>,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.onboarding_missing_scopes_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_missing_scopes_intro),
                    style = MaterialTheme.typography.bodyMedium
                )
                missingScopes.forEach { scope ->
                    val scopeDescription = googleScopeDescriptionRes(scope)?.let { resId ->
                        stringResource(resId)
                    } ?: stringResource(R.string.onboarding_scope_other, scope)
                    Text(
                        text = stringResource(
                            R.string.onboarding_missing_scopes_bullet,
                            scopeDescription
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onRetry()
                }
            ) {
                Text(stringResource(R.string.onboarding_missing_scopes_retry))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        }
    )
}

@StringRes
internal fun googleScopeDescriptionRes(scope: String): Int? {
    val clean = scope.trim().lowercase(Locale.ROOT)
    return when {
        clean.contains("drive.file") -> R.string.onboarding_scope_drive_file

        clean.contains("userinfo.email") || clean == "email" -> R.string.onboarding_scope_email

        clean.contains(
            "userinfo.profile"
        ) || clean == "profile" -> R.string.onboarding_scope_profile

        else -> null
    }
}
