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

@Composable
fun SignOutConfirmDialog(pendingCount: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cerrar sesión") },
        text = {
            val warning = if (pendingCount > 0) {
                val movementWord = if (pendingCount == 1) {
                    "1 movimiento pendiente"
                } else {
                    "$pendingCount movimientos pendientes"
                }
                "Tienes $movementWord por sincronizar; " +
                    "se eliminarán de este dispositivo si cierras sesión antes de " +
                    "sincronizar.\n\n"
            } else {
                ""
            }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "${warning}Se desvinculará tu cuenta y planilla en este dispositivo. " +
                        "Podrás volver a iniciar sesión cuando quieras."
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Cerrar sesión", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
