package cl.cuadracasa.app.ui.balances

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.TransferenciaSugerida

@Composable
internal fun SingleSettlementConfirmDialog(
    transferencia: TransferenciaSugerida,
    displayNameFor: (String) -> String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.saldos_settle_single_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(
                        R.string.saldos_settle_single_message,
                        displayNameFor(transferencia.deudor),
                        displayNameFor(transferencia.acreedor),
                        ValidationUtils.formatClp(transferencia.montoClp)
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.saldos_settle_single_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
internal fun AllSettlementsConfirmDialog(
    transferencias: List<TransferenciaSugerida>,
    displayNameFor: (String) -> String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val totalClp = transferencias.sumOf { it.montoClp }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.saldos_settle_all_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val transferCountText = pluralStringResource(
                    R.plurals.saldos_settle_all_transfer_count,
                    transferencias.size,
                    transferencias.size
                )
                Text(
                    text = stringResource(
                        R.string.saldos_settle_all_intro,
                        transferCountText,
                        ValidationUtils.formatClp(totalClp)
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                transferencias.forEach { t ->
                    Text(
                        text = stringResource(
                            R.string.saldos_settle_all_item,
                            displayNameFor(t.deudor),
                            displayNameFor(t.acreedor),
                            ValidationUtils.formatClp(t.montoClp)
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.saldos_settle_all_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
internal fun EqualSplitConfirmDialog(
    missingEqualSplitCount: Int,
    activeMembersCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val countLabel = pluralStringResource(
        R.plurals.saldos_equal_split_old_expenses,
        missingEqualSplitCount,
        missingEqualSplitCount
    )
    val membersLabel = pluralStringResource(
        R.plurals.saldos_equal_split_members,
        activeMembersCount,
        activeMembersCount
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.saldos_equal_split_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(
                        R.string.saldos_equal_split_message,
                        membersLabel,
                        countLabel
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.saldos_equal_split_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
