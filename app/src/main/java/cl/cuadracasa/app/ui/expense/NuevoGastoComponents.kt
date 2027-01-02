package cl.cuadracasa.app.ui.expense

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import java.util.Locale
import kotlin.math.roundToLong

@Composable
internal fun ExpenseTemplatesRow(
    templates: List<GastoPlantilla>,
    onApply: (GastoPlantilla) -> Unit,
    onDelete: (String) -> Unit
) {
    var pendingDeleteTemplateId by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingDeleteTemplate = pendingDeleteTemplateId?.let { id ->
        templates.firstOrNull { it.id == id }
    }

    pendingDeleteTemplate?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTemplateId = null },
            title = { Text(stringResource(R.string.expense_template_delete_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(
                            R.string.expense_template_delete_message,
                            target.descripcion
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(target.id)
                        pendingDeleteTemplateId = null
                    }
                ) {
                    Text(
                        stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTemplateId = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.expense_templates_heading),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(
                items = templates,
                key = { it.id },
                contentType = { "expense_template" }
            ) { plantilla ->
                val amountLabel = if (Moneda.fromCode(plantilla.moneda) == Moneda.USD) {
                    stringResource(
                        R.string.common_usd_amount,
                        String.format(Locale.US, "%.2f", plantilla.montoOriginal)
                    )
                } else {
                    ValidationUtils.formatClp(plantilla.montoOriginal.roundToLong())
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.expense_template_chip_text,
                                plantilla.descripcion,
                                amountLabel
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = stringResource(
                                        R.string.expense_template_use_a11y,
                                        plantilla.descripcion
                                    ),
                                    onClick = { onApply(plantilla) }
                                )
                                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)
                        )
                        val deleteTemplateLabel = stringResource(
                            R.string.expense_template_delete_a11y,
                            plantilla.descripcion
                        )
                        PlainTooltipBox(tooltip = deleteTemplateLabel) {
                            IconButton(
                                onClick = { pendingDeleteTemplateId = plantilla.id },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = deleteTemplateLabel,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MultiRecipientTransferCard(
    moneda: Moneda,
    recipients: List<Integrante>,
    amountsByEmail: Map<String, String>,
    keyboardType: KeyboardType,
    onAmountChanged: (email: String, value: String) -> Unit
) {
    val isClp = moneda == Moneda.CLP
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.expense_transfer_amount_per_recipient,
                    moneda.code
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            recipients.forEachIndexed { index, recipient ->
                val isLast = index == recipients.lastIndex
                key(recipient.email) {
                    AmountOutlinedTextField(
                        value = amountsByEmail[recipient.email].orEmpty(),
                        onValueChange = { onAmountChanged(recipient.email, it) },
                        label = stringResource(
                            R.string.expense_transfer_for_recipient,
                            recipient.displayName,
                            moneda.code
                        ),
                        formatClp = isClp,
                        inputFilter = if (isClp) {
                            AmountExpressionEvaluator::sanitizeClpExpression
                        } else {
                            null
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = keyboardType,
                            imeAction = if (isLast && isClp) {
                                ImeAction.Done
                            } else {
                                ImeAction.Next
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
internal fun BankSuggestionBanner(
    suggestion: BankSuggestionEntity,
    position: Int,
    total: Int,
    isApplied: Boolean,
    isSaving: Boolean = false,
    onNext: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
    onRegisterAll: (() -> Unit)? = null
) {
    val formattedAmount = if (Moneda.fromCode(suggestion.moneda) == Moneda.USD) {
        stringResource(
            R.string.common_usd_amount,
            String.format(Locale.US, "%.2f", suggestion.montoOriginal)
        )
    } else {
        ValidationUtils.formatClp(suggestion.montoOriginal.roundToLong())
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(
                        R.string.expense_bank_suggestion_header,
                        suggestion.bankName
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (total > 1) {
                    Text(
                        text = stringResource(
                            R.string.expense_bank_suggestion_position,
                            position,
                            total
                        ),
                        style = MaterialTheme.typography.labelMedium
                    )
                    val nextSuggestionLabel = stringResource(
                        R.string.expense_bank_suggestion_next_a11y
                    )
                    PlainTooltipBox(tooltip = nextSuggestionLabel) {
                        IconButton(onClick = onNext) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = nextSuggestionLabel
                            )
                        }
                    }
                }
            }

            val stackActions = rememberShouldStackCompact()
            if (stackActions) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = suggestion.descripcion,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isApplied) {
                            stringResource(
                                R.string.expense_bank_suggestion_loaded,
                                suggestion.fechaIso
                            )
                        } else {
                            suggestion.fechaIso
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = formattedAmount,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = suggestion.descripcion,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isApplied) {
                                stringResource(
                                    R.string.expense_bank_suggestion_loaded,
                                    suggestion.fechaIso
                                )
                            } else {
                                suggestion.fechaIso
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = formattedAmount,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (stackActions) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onApply,
                        enabled = !isSaving,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.expense_bank_suggestion_apply))
                    }
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.expense_bank_suggestion_dismiss))
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onApply,
                        enabled = !isSaving,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.expense_bank_suggestion_apply))
                    }
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.expense_bank_suggestion_dismiss))
                    }
                }
            }

            if (total >= 2 && onRegisterAll != null) {
                FilledTonalButton(
                    onClick = onRegisterAll,
                    enabled = !isSaving,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.expense_bank_suggestion_register_all, total))
                }
            }
        }
    }
}
