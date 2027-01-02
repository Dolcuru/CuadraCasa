package cl.cuadracasa.app.ui.summary

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ResumenFamiliarData
import cl.cuadracasa.app.domain.model.ResumenSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.components.CenteredLoadingState
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberHeroAmountTextStyle
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors

@Composable
fun ResumenScreen(
    onNavigateToRegistrar: () -> Unit,
    onCategoryClick: (category: String, month: String) -> Unit = { _, _ -> },
    onKpiClick: (filter: MovimientoFilter, period: String) -> Unit = { _, _ -> },
    onMemberClick: (email: String) -> Unit = {},
    sectionLayout: SectionLayout<ResumenSection> = SectionLayout(ResumenSection.entries),
    viewModel: ResumenViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isExpanded = rememberIsExpandedWidth()

    SideEffect(Unit) {
        viewModel.refresh(force = false)
    }

    if (!uiState.hasLoadedOnce && (uiState.isLoading || uiState.errorMessage == null)) {
        CenteredLoadingState(message = stringResource(R.string.resumen_loading))
        return
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.refresh() },
        modifier = Modifier.fillMaxSize()
    ) {
        ResumenContent(
            uiState = uiState,
            isExpanded = isExpanded,
            sectionLayout = sectionLayout,
            onNavigateToRegistrar = onNavigateToRegistrar,
            onCategoryClick = onCategoryClick,
            onKpiClick = onKpiClick,
            onMemberClick = onMemberClick,
            onSelectLast12Months = viewModel::onSelectLast12Months,
            onSelectYear = viewModel::onSelectYear,
            onSelectWholeYear = viewModel::onSelectWholeYear,
            onMonthSelected = viewModel::onMonthSelected
        )
    }
}

@Composable
internal fun ResumenContent(
    uiState: ResumenUiState,
    isExpanded: Boolean = rememberIsExpandedWidth(),
    sectionLayout: SectionLayout<ResumenSection> = SectionLayout(ResumenSection.entries),
    onNavigateToRegistrar: () -> Unit = {},
    onCategoryClick: (category: String, month: String) -> Unit = { _, _ -> },
    onKpiClick: (filter: MovimientoFilter, period: String) -> Unit = { _, _ -> },
    onMemberClick: (email: String) -> Unit = {},
    onSelectLast12Months: () -> Unit = {},
    onSelectYear: (Int) -> Unit = {},
    onSelectWholeYear: () -> Unit = {},
    onMonthSelected: (String) -> Unit = {}
) {
    val data = uiState.data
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
            if (data.availableYears.isNotEmpty()) {
                item(key = "resumen_period_chips", contentType = "period_chips") {
                    ResumenPeriodChips(
                        availableYears = data.availableYears,
                        selectedYear = data.selectedYear,
                        onSelectLast12Months = onSelectLast12Months,
                        onSelectYear = onSelectYear
                    )
                }
            }

            uiState.errorMessage?.let { error ->
                item(key = "resumen_error", contentType = "error") {
                    ErrorBannerCard(message = error)
                }
            }

            if (data.totalMovimientosCount == 0 && !uiState.isLoading) {
                item(key = "resumen_empty", contentType = "empty") {
                    EmptyResumenCard(onNavigateToRegistrar = onNavigateToRegistrar)
                }
            } else {
                val renderSection: @Composable (ResumenSection) -> Unit = { section ->
                    ResumenSectionItem(
                        section = section,
                        uiState = uiState,
                        isExpanded = isExpanded,
                        onCategoryClick = onCategoryClick,
                        onKpiClick = onKpiClick,
                        onMemberClick = onMemberClick,
                        onSelectWholeYear = onSelectWholeYear,
                        onMonthSelected = onMonthSelected
                    )
                }
                val visibleSections = sectionLayout.visibleSections
                if (isExpanded && visibleSections.firstOrNull() == ResumenSection.KPI_MES) {
                    item(key = "resumen_KPI_MES", contentType = "section_kpi") {
                        renderSection(ResumenSection.KPI_MES)
                    }
                    val remaining = visibleSections.drop(1)
                    if (remaining.size == 1) {
                        item(
                            key = "resumen_${remaining.first().name}",
                            contentType = "section_${remaining.first().name}"
                        ) {
                            renderSection(remaining.first())
                        }
                    } else if (remaining.size >= 2) {
                        item(key = "resumen_expanded_columns", contentType = "expanded_columns") {
                            ResumenExpandedColumns(
                                remaining = remaining,
                                renderSection = renderSection
                            )
                        }
                    }
                } else {
                    visibleSections.forEach { section ->
                        item(
                            key = "resumen_${section.name}",
                            contentType = "section_${section.name}"
                        ) {
                            renderSection(section)
                        }
                    }
                }
            }

            item(key = "resumen_bottom_spacer", contentType = "spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ResumenSectionItem(
    section: ResumenSection,
    uiState: ResumenUiState,
    isExpanded: Boolean,
    onCategoryClick: (category: String, month: String) -> Unit,
    onKpiClick: (filter: MovimientoFilter, period: String) -> Unit,
    onMemberClick: (email: String) -> Unit,
    onSelectWholeYear: () -> Unit,
    onMonthSelected: (String) -> Unit
) {
    val data = uiState.data
    when (section) {
        ResumenSection.KPI_MES -> CurrentMonthKpiSection(
            data = data,
            isExpanded = isExpanded,
            onKpiClick = onKpiClick
        )

        ResumenSection.HISTORIAL_12M -> TwelveMonthHistoryCard(
            historial = data.historial12Meses,
            selectedYear = data.selectedYear,
            isWholeYear = data.isWholeYear,
            selectedMonth = uiState.selectedMonth,
            selectedMonthDetail = uiState.selectedMonthDetail,
            onSelectWholeYear = onSelectWholeYear,
            onMonthSelected = onMonthSelected
        )

        ResumenSection.PRESUPUESTO -> BudgetIndicatorsCard(
            data = data,
            onCategoryClick = onCategoryClick
        )

        ResumenSection.APORTES -> MemberIncomesCard(
            currentMonthLabel = data.currentMonthLabel,
            aportes = data.aportesPorIntegrante,
            onMemberClick = onMemberClick
        )
    }
}

@Composable
private fun ResumenExpandedColumns(
    remaining: List<ResumenSection>,
    renderSection: @Composable (ResumenSection) -> Unit
) {
    val left = remaining.filterIndexed { index, _ -> index % 2 == 0 }
    val right = remaining.filterIndexed { index, _ -> index % 2 == 1 }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier.weight(1.15f),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            left.forEach { renderSection(it) }
        }
        Column(
            modifier = Modifier.weight(0.85f),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            right.forEach { renderSection(it) }
        }
    }
}

@Composable
private fun ResumenPeriodChips(
    availableYears: List<Int>,
    selectedYear: Int?,
    onSelectLast12Months: () -> Unit,
    onSelectYear: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selectedYear == null,
            onClick = onSelectLast12Months,
            label = {
                Text(
                    text = stringResource(R.string.resumen_last_12_months),
                    maxLines = 1,
                    softWrap = false
                )
            }
        )
        availableYears.forEach { year ->
            FilterChip(
                selected = selectedYear == year,
                onClick = { onSelectYear(year) },
                label = {
                    Text(
                        text = year.toString(),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            )
        }
    }
}

@Composable
private fun EmptyResumenCard(onNavigateToRegistrar: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = CuadraCasaIcons.Insights,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = stringResource(R.string.resumen_empty_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.resumen_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onNavigateToRegistrar,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.AddCard,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text(stringResource(R.string.datos_register_movement))
            }
        }
    }
}

@Composable
internal fun CurrentMonthKpiSection(
    data: ResumenFamiliarData,
    isExpanded: Boolean,
    onKpiClick: (MovimientoFilter, String) -> Unit
) {
    val activePeriod = if (data.isWholeYear && data.selectedYear != null) {
        data.selectedYear.toString()
    } else {
        data.currentMonth
    }
    val incomeCard: @Composable (Modifier) -> Unit = { mod ->
        Card(
            onClick = { onKpiClick(MovimientoFilter.INGRESOS, activePeriod) },
            modifier = mod
                .heightIn(min = 48.dp)
                .semantics(mergeDescendants = true) {},
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.demo_mov_filter_incomes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = ValidationUtils.formatClp(data.ingresosMesClp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.semanticColors.positive,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val expenseCard: @Composable (Modifier) -> Unit = { mod ->
        Card(
            onClick = { onKpiClick(MovimientoFilter.GASTOS, activePeriod) },
            modifier = mod
                .heightIn(min = 48.dp)
                .semantics(mergeDescendants = true) {},
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.demo_mov_filter_expenses),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = ValidationUtils.formatClp(data.gastosMesClp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (data.gastosMesClp > 0L) {
                        MaterialTheme.semanticColors.negative
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val semanticColors = MaterialTheme.semanticColors
    val balanceContainerColor = when {
        data.balanceNetoMesClp > 0L -> semanticColors.positiveContainer
        data.balanceNetoMesClp < 0L -> semanticColors.negativeContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val balanceContentColor = when {
        data.balanceNetoMesClp > 0L -> semanticColors.onPositiveContainer
        data.balanceNetoMesClp < 0L -> semanticColors.onNegativeContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val balanceCard: @Composable (Modifier) -> Unit = { mod ->
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = balanceContainerColor,
                contentColor = balanceContentColor
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = mod.semantics(mergeDescendants = true) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            if (data.isWholeYear) {
                                R.string.resumen_net_balance_year
                            } else {
                                R.string.resumen_net_balance_month
                            }
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                    val savingsText = data.tasaAhorroPct?.let { pct ->
                        stringResource(
                            R.string.resumen_savings_rate,
                            ValidationUtils.formatPercent(pct)
                        )
                    } ?: stringResource(R.string.resumen_no_incomes)
                    Text(
                        text = savingsText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (data.tasaAhorroPct != null) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        color = balanceContentColor,
                        textAlign = TextAlign.End
                    )
                }
                Text(
                    text = formatSignedClp(data.balanceNetoMesClp),
                    style = rememberHeroAmountTextStyle(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = balanceContentColor
                )
            }
        }
    }

    val stackKpis = rememberShouldStackCompact(fontScaleThreshold = 1.25f)
    if (isExpanded && !stackKpis) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            balanceCard(Modifier.weight(1.5f))
            incomeCard(Modifier.weight(1f))
            expenseCard(Modifier.weight(1f))
        }
    } else if (stackKpis) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            balanceCard(Modifier.fillMaxWidth())
            incomeCard(Modifier.fillMaxWidth())
            expenseCard(Modifier.fillMaxWidth())
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            balanceCard(Modifier.fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                incomeCard(Modifier.weight(1f))
                expenseCard(Modifier.weight(1f))
            }
        }
    }
}
