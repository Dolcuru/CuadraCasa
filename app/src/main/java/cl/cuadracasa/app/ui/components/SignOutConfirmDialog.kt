package cl.cuadracasa.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import cl.cuadracasa.app.R

@Composable
fun SignOutConfirmDialog(pendingCount: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_sign_out)) },
        text = {
            val baseMessage = stringResource(R.string.dialog_sign_out_base_message)
            val dialogMessage = if (pendingCount > 0) {
                val pendingLabel = pluralStringResource(
                    R.plurals.sign_out_pending_movements,
                    pendingCount,
                    pendingCount
                )
                stringResource(
                    R.string.dialog_sign_out_pending_warning,
                    pendingLabel,
                    baseMessage
                )
            } else {
                baseMessage
            }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(dialogMessage)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.common_sign_out),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
