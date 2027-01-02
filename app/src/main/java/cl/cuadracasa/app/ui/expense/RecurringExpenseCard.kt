package cl.cuadracasa.app.ui.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.RecurringMonthStatus
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.semanticColors
import java.util.Locale
import kotlin.math.roundToLong

@Composable
internal fun RecurringExpenseCard(
    item: EvaluatedRecurringExpense,
    onRegisterNow: () -> Unit,
    onEditAndPrefill: () -> Unit,
    onSkipMonth: () -> Unit,
    onEditDefinition: () -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val entity = item.entity
    val activateA11y = stringResource(R.string.recurring_switch_activate_a11y, entity.descripcion)
    val (statusLabel, badgeBg, badgeFg) = recurringStatusStyle(item.status, entity.dayOfMonth)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entity.descripcion,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(
                            R.string.recurring_card_meta,
                            entity.categoria,
                            entity.dayOfMonth,
                            entity.modoReparto
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = formatRecurringAmount(entity),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = badgeBg,
                    contentColor = badgeFg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (item.status == RecurringMonthStatus.APPLIED) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            if (item.status == RecurringMonthStatus.DUE_NOW ||
                item.status == RecurringMonthStatus.UPCOMING
            ) {
                RecurringCardMonthActions(
                    descripcion = entity.descripcion,
                    showSkip = item.status == RecurringMonthStatus.DUE_NOW,
                    onRegisterNow = onRegisterNow,
                    onEditAndPrefill = onEditAndPrefill,
                    onSkipMonth = onSkipMonth
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Switch(
                        checked = entity.isActive,
                        onCheckedChange = onToggleActive,
                        modifier = Modifier.semantics {
                            contentDescription = activateA11y
                        }
                    )
                    Text(
                        text = if (entity.isActive) {
                            stringResource(R.string.recurring_status_active)
                        } else {
                            stringResource(R.string.recurring_status_paused)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val editLabel = stringResource(
                        R.string.recurring_edit_a11y,
                        entity.descripcion
                    )
                    PlainTooltipBox(tooltip = editLabel) {
                        IconButton(onClick = onEditDefinition) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = editLabel
                            )
                        }
                    }
                    val deleteLabel = stringResource(
                        R.string.recurring_delete_a11y,
                        entity.descripcion
                    )
                    PlainTooltipBox(tooltip = deleteLabel) {
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = deleteLabel,
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun recurringStatusStyle(
    status: RecurringMonthStatus,
    dayOfMonth: Int
): Triple<String, Color, Color> {
    val semantic = MaterialTheme.semanticColors
    return when (status) {
        RecurringMonthStatus.DUE_NOW -> Triple(
            stringResource(R.string.recurring_status_due),
            semantic.warningContainer,
            semantic.onWarningContainer
        )

        RecurringMonthStatus.UPCOMING -> Triple(
            stringResource(R.string.recurring_status_upcoming, dayOfMonth),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )

        RecurringMonthStatus.APPLIED -> Triple(
            stringResource(R.string.recurring_status_applied),
            semantic.positiveContainer,
            semantic.onPositiveContainer
        )

        RecurringMonthStatus.SKIPPED -> Triple(
            stringResource(R.string.recurring_status_skipped),
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )

        RecurringMonthStatus.PAUSED -> Triple(
            stringResource(R.string.recurring_status_paused),
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RecurringCardMonthActions(
    descripcion: String,
    showSkip: Boolean,
    onRegisterNow: () -> Unit,
    onEditAndPrefill: () -> Unit,
    onSkipMonth: () -> Unit
) {
    val registerA11y = stringResource(R.string.recurring_register_a11y, descripcion)
    val editAmountA11y = stringResource(R.string.recurring_edit_amount_a11y, descripcion)
    val skipA11y = stringResource(R.string.recurring_skip_a11y, descripcion)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FilledTonalButton(
            onClick = onRegisterNow,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = registerA11y }
        ) {
            Text(stringResource(R.string.recurring_action_register))
        }
        OutlinedButton(
            onClick = onEditAndPrefill,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = editAmountA11y }
        ) {
            Text(stringResource(R.string.recurring_action_edit_amount))
        }
        if (showSkip) {
            TextButton(
                onClick = onSkipMonth,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = skipA11y }
            ) {
                Text(stringResource(R.string.recurring_action_skip))
            }
        }
    }
}

internal fun formatRecurringAmount(entity: RecurringExpenseEntity): String =
    if (Moneda.fromCode(entity.moneda) == Moneda.USD) {
        String.format(Locale.US, "US\$%.2f", entity.montoOriginal)
    } else {
        ValidationUtils.formatClp(entity.montoOriginal.roundToLong())
    }
