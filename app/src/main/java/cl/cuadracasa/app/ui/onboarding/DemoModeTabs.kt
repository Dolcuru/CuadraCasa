package cl.cuadracasa.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.BudgetPaceCalculator
import cl.cuadracasa.app.domain.logic.ResumenMensual
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.summary.BudgetIndicatorsCard
import cl.cuadracasa.app.ui.summary.CurrentMonthKpiSection
import cl.cuadracasa.app.ui.summary.MemberIncomesCard
import cl.cuadracasa.app.ui.summary.TwelveMonthHistoryCard
import cl.cuadracasa.app.ui.summary.formatSignedClp
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberHeroAmountTextStyle
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.roundToInt

@Composable
internal fun DemoResumenTab(
    snapshot: DemoSnapshot,
    selectedMonth: String,
    isExpanded: Boolean,
    onMonthSelected: (String) -> Unit,
    onKpiClick: (MovimientoFilter) -> Unit,
    onCategoryClick: () -> Unit,
    onMemberClick: () -> Unit
) {
    val data = remember(snapshot, selectedMonth) {
        snapshot.resumenForMonth(selectedMonth)
    }
    val selectedMonthDetail = remember(data, selectedMonth) {
        data.historial12Meses.firstOrNull { it.mesAnio == selectedMonth }
            ?: ResumenMensual(
                mesAnio = data.currentMonth,
                shortLabel = "",
                fullLabel = data.currentMonthLabel,
                ingresosClp = data.ingresosMesClp,
                gastosClp = data.gastosMesClp
            )
    }

    AdaptiveContentContainer(maxWidth = if (isExpanded) 1200.dp else 840.dp) {
        val bottomNavInset = LocalBottomNavigationInsetPadding.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + bottomNavInset
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "demo_kpi", contentType = "kpi_section") {
                CurrentMonthKpiSection(
                    data = data,
                    isExpanded = isExpanded,
                    onKpiClick = { filter, _ -> onKpiClick(filter) }
                )
            }
            item(key = "demo_12m", contentType = "history_card") {
                TwelveMonthHistoryCard(
                    historial = data.historial12Meses,
                    selectedYear = null,
                    isWholeYear = false,
                    selectedMonth = selectedMonth,
                    selectedMonthDetail = selectedMonthDetail,
                    onSelectWholeYear = {},
                    onMonthSelected = onMonthSelected
                )
            }
            item(key = "demo_budget", contentType = "budget_card") {
                BudgetIndicatorsCard(
                    data = data,
                    onCategoryClick = { _, _ -> onCategoryClick() }
                )
            }
            item(key = "demo_members", contentType = "members_card") {
                MemberIncomesCard(
                    currentMonthLabel = data.currentMonthLabel,
                    aportes = data.aportesPorIntegrante,
                    onMemberClick = { onMemberClick() }
                )
            }
            item(key = "demo_bottom_spacer", contentType = "spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
internal fun DemoSaldosTab(snapshot: DemoSnapshot) {
    val liquidacion = snapshot.liquidacion
    AdaptiveContentContainer(maxWidth = 840.dp) {
        val bottomNavInset = LocalBottomNavigationInsetPadding.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + bottomNavInset
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "demo_transfers", contentType = "transfers_card") {
                DemoTransfersCard(snapshot = snapshot)
            }

            item(key = "demo_saldos_heading", contentType = "header") {
                Text(
                    text = stringResource(R.string.demo_saldos_balance_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
            }

            if (liquidacion.saldos.isNotEmpty()) {
                item(key = "demo_saldos_card", contentType = "demo_saldo_card") {
                    DemoSaldosMembersCard(snapshot = snapshot)
                }
            }
        }
    }
}

@Composable
private fun DemoTransfersCard(snapshot: DemoSnapshot) {
    val transferencias = snapshot.liquidacion.transferencias
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.demo_saldos_transfers_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            if (transferencias.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null)
                    Text(
                        text = stringResource(R.string.demo_saldos_all_settled),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                val stackTransferRow = rememberShouldStackCompact()
                transferencias.forEach { tx ->
                    DemoTransferRow(
                        transfer = tx,
                        debtorName = snapshot.displayNameFor(tx.deudor),
                        creditorName = snapshot.displayNameFor(tx.acreedor),
                        stackTransferRow = stackTransferRow
                    )
                }
            }
            Text(
                text = stringResource(R.string.demo_saldos_calculated_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun DemoTransferRow(
    transfer: TransferenciaSugerida,
    debtorName: String,
    creditorName: String,
    stackTransferRow: Boolean
) {
    if (stackTransferRow) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = debtorName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = stringResource(R.string.demo_saldos_pays_to_a11y),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = creditorName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = ValidationUtils.formatClp(transfer.montoClp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = debtorName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = stringResource(R.string.demo_saldos_pays_to_a11y),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = creditorName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = ValidationUtils.formatClp(transfer.montoClp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun DemoSaldosMembersCard(snapshot: DemoSnapshot) {
    val semanticColors = MaterialTheme.semanticColors
    val stackBalanceRow = rememberShouldStackCompact()
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            snapshot.liquidacion.saldos.forEachIndexed { index, saldo ->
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
                val saldoText = stringResource(
                    R.string.demo_saldos_tag_amount,
                    saldoTag,
                    formatSignedClp(saldo.saldoNetoClp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (stackBalanceRow) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = snapshot.displayNameFor(saldo.integrante),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = saldoText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = saldoColor
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = snapshot.displayNameFor(saldo.integrante),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = saldoText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = saldoColor,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(
                                R.string.demo_saldos_paid,
                                ValidationUtils.formatClp(saldo.pagadoClp)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(
                                R.string.demo_saldos_share,
                                ValidationUtils.formatClp(saldo.correspondeClp)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DemoPresupuestoTab(snapshot: DemoSnapshot, onCategoryClick: () -> Unit) {
    val pace = remember(snapshot.referenceMonth) {
        BudgetPaceCalculator.paceForMonth(snapshot.referenceMonth)
    }
    val totalBudget = snapshot.presupuestosMesActual.sumOf { it.presupuestoMensualClp }
    val totalSpent = snapshot.presupuestosMesActual.sumOf { it.gastadoMesClp }
    val totalAvailable = totalBudget - totalSpent

    AdaptiveContentContainer(maxWidth = 840.dp) {
        val bottomNavInset = LocalBottomNavigationInsetPadding.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + bottomNavInset
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "demo_budget_header", contentType = "budget_header") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.demo_budget_available_label),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = ValidationUtils.formatClp(totalAvailable),
                            style = rememberHeroAmountTextStyle()
                        )
                        Text(
                            text = stringResource(
                                R.string.demo_budget_spent_of,
                                ValidationUtils.formatClp(totalSpent),
                                ValidationUtils.formatClp(totalBudget)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            items(
                items = snapshot.presupuestosMesActual,
                key = { it.categoria },
                contentType = { "demo_budget_card" }
            ) { item ->
                val semanticColors = MaterialTheme.semanticColors
                val isExceeded = item.gastadoMesClp > item.presupuestoMensualClp
                val isOverPace = BudgetPaceCalculator.isOverPace(
                    spentClp = item.gastadoMesClp,
                    budgetClp = item.presupuestoMensualClp,
                    pace = pace
                )
                val barColor = when {
                    isExceeded -> semanticColors.negative
                    item.porcentajeUso >= 80.0 || isOverPace -> semanticColors.warning
                    else -> MaterialTheme.colorScheme.primary
                }
                val statusLabel = when {
                    isExceeded -> stringResource(R.string.demo_budget_status_exceeded)

                    isOverPace -> stringResource(R.string.demo_budget_status_over_pace)

                    item.porcentajeUso >= 80.0 ->
                        stringResource(R.string.demo_budget_status_near_limit)

                    else -> stringResource(R.string.demo_budget_status_in_range)
                }
                Card(
                    onClick = onCategoryClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {},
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
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.categoria,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.demo_budget_status_percent,
                                    statusLabel,
                                    item.porcentajeUso.roundToInt()
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = barColor
                            )
                        }
                        val progressA11y = stringResource(
                            R.string.budget_category_usage_a11y,
                            item.categoria,
                            item.porcentajeUso.roundToInt()
                        )
                        LinearProgressIndicator(
                            progress = {
                                (item.porcentajeUso / 100.0).toFloat().coerceIn(0f, 1f)
                            },
                            color = barColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .semantics { contentDescription = progressA11y }
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.demo_budget_spent_value,
                                    ValidationUtils.formatClp(item.gastadoMesClp)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(
                                    R.string.demo_budget_cap_value,
                                    ValidationUtils.formatClp(item.presupuestoMensualClp)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DemoMovimientosTab(
    snapshot: DemoSnapshot,
    selectedMonth: String,
    selectedFilter: MovimientoFilter,
    onSelectFilter: (MovimientoFilter) -> Unit
) {
    val filteredMovimientos = remember(snapshot, selectedMonth, selectedFilter) {
        snapshot.movimientos
            .filter { it.mesAnio == selectedMonth }
            .filter { mov ->
                when (selectedFilter) {
                    MovimientoFilter.TODOS -> true

                    MovimientoFilter.GASTOS -> mov.tipoMovimiento == TipoMovimiento.GASTO

                    MovimientoFilter.INGRESOS -> mov.tipoMovimiento == TipoMovimiento.INGRESO

                    MovimientoFilter.TRANSFERENCIAS ->
                        mov.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
                }
            }
            .sortedByDescending { it.fecha }
    }

    val stackCompact = rememberShouldStackCompact()

    AdaptiveContentContainer(maxWidth = 840.dp) {
        val bottomNavInset = LocalBottomNavigationInsetPadding.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp + bottomNavInset
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "demo_mov_filters", contentType = "filter_chips") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        MovimientoFilter.TODOS to R.string.demo_mov_filter_all,
                        MovimientoFilter.GASTOS to R.string.demo_mov_filter_expenses,
                        MovimientoFilter.INGRESOS to R.string.demo_mov_filter_incomes
                    ).forEach { (filter, labelRes) ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
            }

            item(key = "demo_mov_note", contentType = "note_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Text(
                        text = stringResource(R.string.demo_mov_real_sheet_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            items(
                items = filteredMovimientos,
                key = { it.idUuid },
                contentType = { "movimiento_card" }
            ) { mov ->
                MovimientoCard(
                    movimiento = mov,
                    payerDisplayName = snapshot.displayNameFor(mov.pagadoPor),
                    stackCompact = stackCompact
                )
            }
        }
    }
}
