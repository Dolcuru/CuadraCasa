package cl.cuadracasa.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import java.util.Locale

@Composable
fun MovimientoCard(
    movimiento: Movimiento,
    payerDisplayName: String,
    modifier: Modifier = Modifier,
    recipientDisplayName: String? = null,
    isPending: Boolean = false,
    actionsEnabled: Boolean = true,
    onDuplicateClick: (() -> Unit)? = null,
    onEditClick: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null
) {
    val isIngreso = movimiento.tipoMovimiento == TipoMovimiento.INGRESO
    val isTransferencia = movimiento.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
    val amountText = if (isIngreso) {
        "+${ValidationUtils.formatClp(movimiento.montoClp)}"
    } else {
        ValidationUtils.formatClp(movimiento.montoClp)
    }
    val amountColor = when {
        isIngreso -> MaterialTheme.semanticColors.positive
        isTransferencia -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val actorLabel = when {
        isTransferencia && !recipientDisplayName.isNullOrBlank() ->
            stringResource(
                R.string.movimiento_card_actor_transfer_to,
                payerDisplayName,
                recipientDisplayName
            )

        isTransferencia ->
            stringResource(R.string.movimiento_card_actor_transfer_from, payerDisplayName)

        isIngreso ->
            stringResource(R.string.movimiento_card_actor_income, payerDisplayName)

        else ->
            stringResource(R.string.movimiento_card_actor_expense, payerDisplayName)
    }
    val modoLabel = when {
        isTransferencia -> stringResource(R.string.movimiento_card_mode_transfer)

        isIngreso && movimiento.modoReparto == ModoReparto.INGRESO ->
            stringResource(R.string.movimiento_card_mode_income)

        isIngreso ->
            stringResource(
                R.string.movimiento_card_mode_income_with_split,
                movimiento.modoReparto.sheetValue
            )

        else -> movimiento.modoReparto.sheetValue
    }
    val hasActions = onDuplicateClick != null || onEditClick != null || onDeleteClick != null
    val itemLabel = movimiento.descripcion.ifBlank { movimiento.categoria }
    val dateAndCurrency = if (movimiento.moneda == Moneda.USD) {
        val usdText = String.format(Locale.US, "%.2f", movimiento.montoOriginal)
        val tcText = String.format(Locale.US, "%.2f", movimiento.tipoCambio)
        stringResource(R.string.movimiento_card_date_usd, movimiento.fecha, usdText, tcText)
    } else {
        movimiento.fecha
    }

    val stackCompact = rememberShouldStackCompact()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (stackCompact) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = itemLabel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = amountText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = amountColor
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = itemLabel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = amountText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = amountColor
                    )
                }
            }

            if (stackCompact) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.movimiento_card_category_actor,
                            movimiento.categoria,
                            actorLabel
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = dateAndCurrency,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        if (isPending) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                shape = MaterialTheme.shapes.extraSmall,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            ) {
                                Text(
                                    text = stringResource(R.string.movimiento_card_pending_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = modoLabel,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (hasActions) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onDuplicateClick != null) {
                            IconButton(onClick = onDuplicateClick, enabled = actionsEnabled) {
                                Icon(
                                    imageVector = CuadraCasaIcons.ContentCopy,
                                    contentDescription = stringResource(
                                        R.string.movimiento_card_action_duplicate,
                                        itemLabel
                                    ),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (onEditClick != null) {
                            IconButton(onClick = onEditClick, enabled = actionsEnabled) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = stringResource(
                                        R.string.movimiento_card_action_edit,
                                        itemLabel
                                    ),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (onDeleteClick != null) {
                            IconButton(onClick = onDeleteClick, enabled = actionsEnabled) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(
                                        R.string.movimiento_card_action_delete,
                                        itemLabel
                                    ),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.movimiento_card_category_actor,
                                movimiento.categoria,
                                actorLabel
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = dateAndCurrency,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            if (isPending) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.movimiento_card_pending_badge
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(
                                            horizontal = 6.dp,
                                            vertical = 2.dp
                                        )
                                    )
                                }
                            }
                            if (hasActions) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    shape = MaterialTheme.shapes.extraSmall,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                ) {
                                    Text(
                                        text = modoLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(
                                            horizontal = 6.dp,
                                            vertical = 2.dp
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (hasActions) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (onDuplicateClick != null) {
                                IconButton(onClick = onDuplicateClick, enabled = actionsEnabled) {
                                    Icon(
                                        imageVector = CuadraCasaIcons.ContentCopy,
                                        contentDescription = stringResource(
                                            R.string.movimiento_card_action_duplicate,
                                            itemLabel
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            if (onEditClick != null) {
                                IconButton(onClick = onEditClick, enabled = actionsEnabled) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = stringResource(
                                            R.string.movimiento_card_action_edit,
                                            itemLabel
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            if (onDeleteClick != null) {
                                IconButton(onClick = onDeleteClick, enabled = actionsEnabled) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(
                                            R.string.movimiento_card_action_delete,
                                            itemLabel
                                        ),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = modoLabel,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Preview(showBackground = true, widthDp = 360, fontScale = 1.3f)
@Composable
private fun MovimientoCardActionsPreview() {
    CuadraCasaTheme(darkTheme = false, dynamicColor = false) {
        Surface(modifier = Modifier.padding(12.dp)) {
            MovimientoCard(
                movimiento = Movimiento(
                    idUuid = "preview-1",
                    fecha = "2026-12-06",
                    mesAnio = "2026-12",
                    pagadoPor = "daniel@hogar.cl",
                    categoria = "Supermercado",
                    descripcion = "Jumbo Bilbao compras de la semana",
                    moneda = Moneda.CLP,
                    montoOriginal = 84_990.0,
                    tipoCambio = 1.0,
                    montoClp = 84_990L,
                    modoReparto = ModoReparto.PERSONAL,
                    detalleRepartoJson = "{}",
                    registradoPor = "daniel@hogar.cl",
                    tipoMovimiento = TipoMovimiento.GASTO
                ),
                payerDisplayName = "Daniel",
                isPending = true,
                onDuplicateClick = {},
                onEditClick = {},
                onDeleteClick = {}
            )
        }
    }
}

/**
 * Genera claves estables basadas en `idUuid` para LazyColumn sin depender del índice de la lista,
 * evitando colisiones si una planilla editada manualmente repite un UUID.
 */
internal fun buildStableMovimientoKeys(items: List<Movimiento>, prefix: String = ""): List<String> {
    val seen = HashMap<String, Int>(items.size)
    return items.map { mov ->
        val base = "$prefix${mov.idUuid}"
        val count = (seen[base] ?: 0) + 1
        seen[base] = count
        if (count == 1) base else "$base#$count"
    }
}
