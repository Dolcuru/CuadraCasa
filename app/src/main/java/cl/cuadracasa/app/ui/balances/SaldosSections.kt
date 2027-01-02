package cl.cuadracasa.app.ui.balances

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.summary.formatSignedClp
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors

internal fun LazyListScope.saldosHeaderItems(
    uiState: SaldosMovimientosUiState,
    onShareSettlement: () -> Unit,
    onRequestEqualSplitConfirm: () -> Unit
) {
    item(key = "saldos_header", contentType = "header") {
        SaldosHeaderRow(uiState = uiState, onShareSettlement = onShareSettlement)
    }

    uiState.errorMessage?.let { error ->
        item(key = "saldos_error", contentType = "error_banner") {
            ErrorBannerCard(message = error)
        }
    }

    if (uiState.missingEqualSplitCount > 0) {
        item(key = "saldos_missing_equal_split", contentType = "warning_card") {
            MissingEqualSplitWarningCard(
                missingEqualSplitCount = uiState.missingEqualSplitCount,
                isApplyingEqualSplitFallback = uiState.isApplyingEqualSplitFallback,
                onRequestEqualSplitConfirm = onRequestEqualSplitConfirm
            )
        }
    }
}

@Composable
private fun SaldosHeaderRow(uiState: SaldosMovimientosUiState, onShareSettlement: () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.saldos_header_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
        if (uiState.liquidacion.saldos.isNotEmpty() ||
            uiState.liquidacion.transferencias.isNotEmpty()
        ) {
            TextButton(
                onClick = onShareSettlement,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.saldos_share_action))
            }
        }
    }
}

@Composable
private fun MissingEqualSplitWarningCard(
    missingEqualSplitCount: Int,
    isApplyingEqualSplitFallback: Boolean,
    onRequestEqualSplitConfirm: () -> Unit
) {
    val titleText = pluralStringResource(
        R.plurals.saldos_missing_equal_split_title,
        missingEqualSplitCount,
        missingEqualSplitCount
    )
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.semanticColors.warningContainer,
            contentColor = MaterialTheme.semanticColors.onWarningContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Text(text = titleText, style = MaterialTheme.typography.titleSmall)
            }
            Text(
                text = stringResource(R.string.saldos_missing_equal_split_body),
                style = MaterialTheme.typography.bodySmall
            )
            FilledTonalButton(
                onClick = onRequestEqualSplitConfirm,
                enabled = !isApplyingEqualSplitFallback,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.semanticColors.warning
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (isApplyingEqualSplitFallback) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.saldos_missing_equal_split_applying))
                } else {
                    Text(stringResource(R.string.saldos_missing_equal_split_action))
                }
            }
        }
    }
}

internal fun LazyListScope.transferenciasSectionItems(
    uiState: SaldosMovimientosUiState,
    onSettleSingle: (TransferenciaSugerida) -> Unit,
    onSettleAll: () -> Unit
) {
    item(key = "saldos_transferencias", contentType = "transfers_card") {
        TransferenciasCard(
            uiState = uiState,
            onSettleSingle = onSettleSingle,
            onSettleAll = onSettleAll
        )
    }
}

@Composable
private fun TransferenciasCard(
    uiState: SaldosMovimientosUiState,
    onSettleSingle: (TransferenciaSugerida) -> Unit,
    onSettleAll: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.demo_saldos_transfers_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            if (uiState.liquidacion.transferencias.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.saldos_all_settled),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                val stackTransfers = rememberShouldStackCompact()
                uiState.liquidacion.transferencias.forEach { t ->
                    TransferenciaActionRow(
                        transfer = t,
                        debtorName = uiState.displayNameFor(t.deudor),
                        creditorName = uiState.displayNameFor(t.acreedor),
                        isPending = uiState.isPendingSettlement(t),
                        isSettling = uiState.isSettling,
                        stackTransfers = stackTransfers,
                        onSettleSingle = { onSettleSingle(t) }
                    )
                }

                val actionableCount = uiState.actionableTransfers.size
                if (uiState.liquidacion.transferencias.size >= 2 && actionableCount >= 2) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)
                    )
                    Button(
                        onClick = onSettleAll,
                        enabled = !uiState.isSettling,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.saldos_settle_all_count,
                                actionableCount
                            ),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferenciaActionRow(
    transfer: TransferenciaSugerida,
    debtorName: String,
    creditorName: String,
    isPending: Boolean,
    isSettling: Boolean,
    stackTransfers: Boolean,
    onSettleSingle: () -> Unit
) {
    val transferInfo: @Composable (Modifier) -> Unit = { mod ->
        Column(
            modifier = mod.semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = debtorName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = stringResource(R.string.demo_saldos_pays_to_a11y),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = creditorName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Text(
                text = ValidationUtils.formatClp(transfer.montoClp),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
    val settleButton: @Composable (Modifier) -> Unit = { mod ->
        FilledTonalButton(
            onClick = onSettleSingle,
            enabled = !isSettling && !isPending,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            shape = MaterialTheme.shapes.medium,
            modifier = mod.heightIn(min = 48.dp)
        ) {
            Text(
                stringResource(
                    if (isPending) {
                        R.string.movimiento_card_pending_badge
                    } else {
                        R.string.saldos_settle_action
                    }
                )
            )
        }
    }
    if (stackTransfers) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            transferInfo(Modifier.fillMaxWidth())
            settleButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            transferInfo(Modifier.weight(1f))
            settleButton(Modifier)
        }
    }
}

internal fun LazyListScope.saldosIntegrantesSectionItems(
    uiState: SaldosMovimientosUiState,
    onMemberClick: (String) -> Unit
) {
    if (uiState.liquidacion.saldos.isNotEmpty()) {
        item(key = "saldos_integrantes_header", contentType = "members_header") {
            Text(
                text = stringResource(R.string.saldos_by_member_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
        }
        item(key = "saldos_integrantes_card", contentType = "members_card") {
            SaldosIntegrantesCard(uiState = uiState, onMemberClick = onMemberClick)
        }
    }
}

@Composable
private fun SaldosIntegrantesCard(
    uiState: SaldosMovimientosUiState,
    onMemberClick: (String) -> Unit
) {
    val semanticColors = MaterialTheme.semanticColors
    val stackMemberRow = rememberShouldStackCompact()
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            uiState.liquidacion.saldos.forEachIndexed { index, saldo ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                val saldoColor = when {
                    saldo.saldoNetoClp > 0L -> semanticColors.positive
                    saldo.saldoNetoClp < 0L -> semanticColors.negative
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val saldoTag = when {
                    saldo.saldoNetoClp > 0L -> stringResource(R.string.demo_saldos_tag_positive)
                    saldo.saldoNetoClp < 0L -> stringResource(R.string.demo_saldos_tag_negative)
                    else -> stringResource(R.string.demo_saldos_tag_even)
                }
                SaldoIntegranteRow(
                    memberName = uiState.displayNameFor(saldo.integrante),
                    saldoTag = saldoTag,
                    saldoNetoClp = saldo.saldoNetoClp,
                    pagadoClp = saldo.pagadoClp,
                    correspondeClp = saldo.correspondeClp,
                    saldoColor = saldoColor,
                    stackMemberRow = stackMemberRow,
                    onClick = { onMemberClick(saldo.integrante) }
                )
            }
        }
    }
}

@Composable
private fun SaldoIntegranteRow(
    memberName: String,
    saldoTag: String,
    saldoNetoClp: Long,
    pagadoClp: Long,
    correspondeClp: Long,
    saldoColor: Color,
    stackMemberRow: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(
                onClickLabel = stringResource(R.string.saldos_member_click_a11y, memberName),
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val saldoText = stringResource(
            R.string.demo_saldos_tag_amount,
            saldoTag,
            formatSignedClp(saldoNetoClp)
        )
        val paidText = stringResource(
            R.string.demo_saldos_paid,
            ValidationUtils.formatClp(pagadoClp)
        )
        val shareText = stringResource(
            R.string.demo_saldos_share,
            ValidationUtils.formatClp(correspondeClp)
        )
        if (stackMemberRow) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = memberName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(text = saldoText, style = MaterialTheme.typography.titleSmall, color = saldoColor)
            Text(
                text = paidText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = shareText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = memberName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = saldoText,
                    style = MaterialTheme.typography.titleSmall,
                    color = saldoColor,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = paidText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = shareText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

internal fun LazyListScope.movementsSectionItems(
    uiState: SaldosMovimientosUiState,
    showLeadingDivider: Boolean,
    stackCompact: Boolean,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onNavigateToRegistrar: () -> Unit
) {
    item(key = "saldos_movements_header", contentType = "movements_header") {
        MovimientosSectionHeader(
            count = uiState.filteredMovimientos.size,
            selectedFilter = uiState.selectedFilter,
            showLeadingDivider = showLeadingDivider,
            onFilterSelected = onFilterSelected
        )
    }

    val displayedMovimientos = uiState.filteredMovimientos
    if (displayedMovimientos.isEmpty() && !uiState.isLoading) {
        item(key = "empty_movimientos", contentType = "empty_state") {
            MovimientosEmptyCard(
                selectedFilter = uiState.selectedFilter,
                onFilterSelected = onFilterSelected,
                onNavigateToRegistrar = onNavigateToRegistrar
            )
        }
    } else {
        val movimientoKeys = uiState.filteredMovimientoKeys
        itemsIndexed(
            items = displayedMovimientos,
            key = { index, _ -> movimientoKeys[index] },
            contentType = { _, _ -> "movimiento_card" }
        ) { _, mov ->
            MovimientoCard(
                movimiento = mov,
                payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                recipientDisplayName = uiState.recipientDisplayNameFor(mov),
                stackCompact = stackCompact
            )
        }
    }
}

@Composable
private fun MovimientosSectionHeader(
    count: Int,
    selectedFilter: MovimientoFilter,
    showLeadingDivider: Boolean,
    onFilterSelected: (MovimientoFilter) -> Unit
) {
    if (showLeadingDivider) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    }
    Text(
        text = stringResource(R.string.saldos_recent_movements_heading, count),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() }
    )
    Spacer(modifier = Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MovimientoFilter.entries.forEach { filter ->
            FilterChip(
                selected = selectedFilter == filter,
                onClick = { onFilterSelected(filter) },
                label = { Text(filter.label) }
            )
        }
    }
}

@Composable
private fun MovimientosEmptyCard(
    selectedFilter: MovimientoFilter,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onNavigateToRegistrar: () -> Unit
) {
    val isFiltered = selectedFilter != MovimientoFilter.TODOS
    val emptyText = stringResource(
        when (selectedFilter) {
            MovimientoFilter.TODOS -> R.string.saldos_empty_all
            MovimientoFilter.GASTOS -> R.string.saldos_empty_expenses
            MovimientoFilter.INGRESOS -> R.string.saldos_empty_incomes
            MovimientoFilter.TRANSFERENCIAS -> R.string.saldos_empty_transfers
        }
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (isFiltered) {
                FilledTonalButton(
                    onClick = { onFilterSelected(MovimientoFilter.TODOS) },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.saldos_view_all))
                }
            } else {
                FilledTonalButton(
                    onClick = onNavigateToRegistrar,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.datos_register_movement))
                }
            }
        }
    }
}
