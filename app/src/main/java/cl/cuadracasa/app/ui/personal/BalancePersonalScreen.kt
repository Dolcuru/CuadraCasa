package cl.cuadracasa.app.ui.personal

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.CategoriaGastoResumen
import cl.cuadracasa.app.domain.logic.PersonalBalanceData
import cl.cuadracasa.app.domain.model.BalancePersonalSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.ui.components.CenteredLoadingState
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.summary.TopCategoryRow
import cl.cuadracasa.app.ui.summary.TwelveMonthHistoryCard
import cl.cuadracasa.app.ui.summary.formatSignedClp
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberHeroAmountTextStyle
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.abs

@Composable
fun BalancePersonalScreen(
    onNavigateToRegistrar: () -> Unit,
    onCategoryClick: (category: String, period: String, payerEmail: String) -> Unit,
    sectionLayout: SectionLayout<BalancePersonalSection> =
        SectionLayout(BalancePersonalSection.entries),
    viewModel: BalancePersonalViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isExpanded = rememberIsExpandedWidth()

    SideEffect(Unit) {
        viewModel.refresh(force = false)
    }

    val data = uiState.data
    val listState = rememberLazyListState()

    LaunchedEffect(data.personEmail) {
        if (data.personEmail.isNotBlank()) {
            listState.scrollToItem(0)
        }
    }

    if (!uiState.hasLoadedOnce && (uiState.isLoading || uiState.errorMessage == null)) {
        CenteredLoadingState(message = stringResource(R.string.personal_loading))
        return
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.refresh() },
        modifier = Modifier.fillMaxSize()
    ) {
        AdaptiveContentContainer(maxWidth = if (isExpanded) 1200.dp else 840.dp) {
            val bottomNavInset = LocalBottomNavigationInsetPadding.current
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp + bottomNavInset
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "personal_header", contentType = "header") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = data.personDisplayName.ifBlank {
                                    stringResource(R.string.top_bar_title_balance_personal)
                                },
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = data.periodLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (uiState.members.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                uiState.members.forEach { member ->
                                    val selected = member.email.equals(
                                        data.personEmail,
                                        ignoreCase = true
                                    )
                                    FilterChip(
                                        selected = selected,
                                        onClick = { viewModel.onSelectPerson(member.email) },
                                        label = {
                                            Text(
                                                text = member.displayName,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        if (data.availableYears.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                data.availableYears.forEach { year ->
                                    FilterChip(
                                        selected = data.selectedYear == year,
                                        onClick = { viewModel.onSelectYear(year) },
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
                    }
                }

                uiState.errorMessage?.let { error ->
                    item(key = "personal_error", contentType = "error_banner") {
                        ErrorBannerCard(message = error)
                    }
                }

                if (uiState.members.isEmpty() && !uiState.isLoading) {
                    item(key = "personal_empty", contentType = "empty_card") {
                        EmptyPersonalBalanceCard(onNavigateToRegistrar = onNavigateToRegistrar)
                    }
                } else {
                    val renderSection: @Composable (BalancePersonalSection) -> Unit = { section ->
                        when (section) {
                            BalancePersonalSection.FLUJO_BANCO -> BankFlowKpiSection(
                                data = data,
                                isExpanded = isExpanded
                            )

                            BalancePersonalSection.GASTO_REAL -> RealSpendCard(data = data)

                            BalancePersonalSection.HISTORIAL -> TwelveMonthHistoryCard(
                                historial = data.historialAnual,
                                selectedYear = data.selectedYear,
                                isWholeYear = data.isWholeYear,
                                selectedMonth = data.selectedMonth.orEmpty(),
                                selectedMonthDetail = uiState.selectedMonthDetail,
                                onSelectWholeYear = viewModel::onSelectWholeYear,
                                onMonthSelected = viewModel::onSelectMonth,
                                incomeLabel = stringResource(R.string.personal_inflows_label),
                                expenseLabel = stringResource(R.string.personal_outflows_label)
                            )

                            BalancePersonalSection.CATEGORIAS -> PersonalCategoriesCard(
                                data = data,
                                categoryMode = uiState.categoryMode,
                                onSelectCategoryMode = viewModel::onSelectCategoryMode,
                                onCategoryClick = { category ->
                                    onCategoryClick(
                                        category,
                                        data.periodKey,
                                        data.personEmail
                                    )
                                }
                            )
                        }
                    }

                    val visibleSections = sectionLayout.visibleSections
                    if (isExpanded &&
                        visibleSections.firstOrNull() == BalancePersonalSection.FLUJO_BANCO
                    ) {
                        item(key = "personal_FLUJO_BANCO", contentType = "section_card") {
                            renderSection(BalancePersonalSection.FLUJO_BANCO)
                        }
                        val remaining = visibleSections.drop(1)
                        val isDefaultRemaining = remaining == listOf(
                            BalancePersonalSection.GASTO_REAL,
                            BalancePersonalSection.HISTORIAL,
                            BalancePersonalSection.CATEGORIAS
                        )
                        if (remaining.size == 1) {
                            item(
                                key = "personal_${remaining.first().name}",
                                contentType = "section_card"
                            ) {
                                renderSection(remaining.first())
                            }
                        } else if (remaining.size >= 2) {
                            val left = if (isDefaultRemaining) {
                                listOf(BalancePersonalSection.HISTORIAL)
                            } else {
                                remaining.filterIndexed { index, _ -> index % 2 == 0 }
                            }
                            val right = if (isDefaultRemaining) {
                                listOf(
                                    BalancePersonalSection.GASTO_REAL,
                                    BalancePersonalSection.CATEGORIAS
                                )
                            } else {
                                remaining.filterIndexed { index, _ -> index % 2 == 1 }
                            }
                            item(
                                key = "personal_expanded_columns",
                                contentType = "expanded_columns"
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(
                                            if (isDefaultRemaining) 1.15f else 1f
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        left.forEach { renderSection(it) }
                                    }
                                    Column(
                                        modifier = Modifier.weight(
                                            if (isDefaultRemaining) 0.85f else 1f
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        right.forEach { renderSection(it) }
                                    }
                                }
                            }
                        }
                    } else {
                        visibleSections.forEach { section ->
                            item(key = "personal_${section.name}", contentType = "section_card") {
                                renderSection(section)
                            }
                        }
                    }
                }

                item(key = "personal_bottom_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyPersonalBalanceCard(onNavigateToRegistrar: () -> Unit) {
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
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = stringResource(R.string.personal_empty_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.personal_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onNavigateToRegistrar,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.datos_register_movement))
            }
        }
    }
}

@Composable
private fun BankFlowKpiSection(data: PersonalBalanceData, isExpanded: Boolean) {
    val semanticColors = MaterialTheme.semanticColors

    val heroContainerColor = when {
        data.flujoNetoClp > 0L -> semanticColors.positiveContainer
        data.flujoNetoClp < 0L -> semanticColors.negativeContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val heroContentColor = when {
        data.flujoNetoClp > 0L -> semanticColors.onPositiveContainer
        data.flujoNetoClp < 0L -> semanticColors.onNegativeContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    val heroCard: @Composable (Modifier) -> Unit = { mod ->
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = heroContainerColor,
                contentColor = heroContentColor
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = mod.semantics(mergeDescendants = true) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                R.string.personal_bank_flow_year
                            } else {
                                R.string.personal_bank_flow_month
                            }
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                    val savingsText = data.tasaAhorroFlujoPct?.let { pct ->
                        stringResource(
                            R.string.personal_flow_balance_pct,
                            ValidationUtils.formatPercent(pct)
                        )
                    } ?: stringResource(R.string.personal_no_inflows)
                    Text(
                        text = savingsText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (data.tasaAhorroFlujoPct != null) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        color = heroContentColor,
                        textAlign = TextAlign.End
                    )
                }
                Text(
                    text = formatSignedClp(data.flujoNetoClp),
                    style = rememberHeroAmountTextStyle(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = heroContentColor
                )
                Text(
                    text = stringResource(R.string.personal_bank_flow_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = heroContentColor
                )
            }
        }
    }

    val inflowsCard: @Composable (Modifier) -> Unit = { mod ->
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = mod.semantics(mergeDescendants = true) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.personal_inflows_card_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = ValidationUtils.formatClp(data.totalEntradasClp),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = semanticColors.positive
                )
                if (data.transferenciasRecibidasClp > 0L) {
                    Text(
                        text = stringResource(
                            R.string.personal_incl_transfers,
                            ValidationUtils.formatClp(data.transferenciasRecibidasClp)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    val outflowsCard: @Composable (Modifier) -> Unit = { mod ->
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = mod.semantics(mergeDescendants = true) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.personal_outflows_card_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = ValidationUtils.formatClp(data.totalSalidasClp),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = semanticColors.negative
                )
                if (data.transferenciasEnviadasClp > 0L) {
                    Text(
                        text = stringResource(
                            R.string.personal_incl_transfers,
                            ValidationUtils.formatClp(data.transferenciasEnviadasClp)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
            heroCard(Modifier.weight(1.5f))
            inflowsCard(Modifier.weight(1f))
            outflowsCard(Modifier.weight(1f))
        }
    } else if (stackKpis) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            heroCard(Modifier.fillMaxWidth())
            inflowsCard(Modifier.fillMaxWidth())
            outflowsCard(Modifier.fillMaxWidth())
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            heroCard(Modifier.fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                inflowsCard(Modifier.weight(1f))
                outflowsCard(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RealSpendCard(data: PersonalBalanceData) {
    val semanticColors = MaterialTheme.semanticColors
    val stackCompact = rememberShouldStackCompact()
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (stackCompact) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.personal_real_spend_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = stringResource(
                            R.string.personal_real_spend_subtitle,
                            data.periodLabel.lowercase()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = ValidationUtils.formatClp(data.gastoRealTotalClp),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.personal_real_spend_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = stringResource(
                                R.string.personal_real_spend_subtitle,
                                data.periodLabel.lowercase()
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = ValidationUtils.formatClp(data.gastoRealTotalClp),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (stackCompact) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.personal_real_spend_individual),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = ValidationUtils.formatClp(data.gastoRealIndividualClp),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.personal_real_spend_shared),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = ValidationUtils.formatClp(data.gastoRealCompartidoClp),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.personal_real_spend_individual),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = ValidationUtils.formatClp(data.gastoRealIndividualClp),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = stringResource(R.string.personal_real_spend_shared),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End
                        )
                        Text(
                            text = ValidationUtils.formatClp(data.gastoRealCompartidoClp),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                val diff = data.diferenciaPagadoVsRealClp
                val diffText = when {
                    diff > 0L -> stringResource(
                        R.string.personal_diff_overpaid,
                        ValidationUtils.formatClp(diff)
                    )

                    diff < 0L -> stringResource(
                        R.string.personal_diff_underpaid,
                        ValidationUtils.formatClp(abs(diff))
                    )

                    else -> stringResource(R.string.personal_diff_exact)
                }
                val diffColor = when {
                    diff > 0L -> semanticColors.positive
                    diff < 0L -> semanticColors.negative
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = diffText,
                        style = MaterialTheme.typography.bodySmall,
                        color = diffColor
                    )
                    if (data.promedioMensualSalidasClp > 0L) {
                        val mesesLabel = pluralStringResource(
                            R.plurals.personal_active_months,
                            data.mesesConActividadSalidas,
                            data.mesesConActividadSalidas
                        )
                        Text(
                            text = stringResource(
                                R.string.personal_monthly_avg_paid,
                                data.selectedYear,
                                ValidationUtils.formatClp(data.promedioMensualSalidasClp),
                                mesesLabel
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
private fun PersonalCategoriesCard(
    data: PersonalBalanceData,
    categoryMode: CategoryMetricMode,
    onSelectCategoryMode: (CategoryMetricMode) -> Unit,
    onCategoryClick: (String) -> Unit
) {
    val hasDifference = data.diferenciaPagadoVsRealClp != 0L ||
        data.categoriasPagado != data.categoriasGastoReal
    val effectiveMode = if (hasDifference) categoryMode else CategoryMetricMode.PAGADO
    val categories: List<CategoriaGastoResumen> = when (effectiveMode) {
        CategoryMetricMode.PAGADO -> data.categoriasPagado
        CategoryMetricMode.GASTO_REAL -> data.categoriasGastoReal
    }
    var showAll by rememberSaveable(data.personEmail, data.periodKey, effectiveMode) {
        mutableStateOf(false)
    }
    val visibleCategories = if (showAll) categories else categories.take(5)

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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.personal_categories_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                if (categories.size > 5) {
                    TextButton(onClick = { showAll = !showAll }) {
                        Text(
                            text = if (showAll) {
                                stringResource(R.string.personal_categories_view_top5)
                            } else {
                                stringResource(
                                    R.string.resumen_categories_view_all,
                                    categories.size
                                )
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (hasDifference) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CategoryMetricMode.entries.forEach { mode ->
                        FilterChip(
                            selected = effectiveMode == mode,
                            onClick = { onSelectCategoryMode(mode) },
                            label = {
                                Text(
                                    text = mode.label,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
            }

            if (visibleCategories.isEmpty()) {
                Text(
                    text = stringResource(
                        R.string.personal_categories_empty,
                        data.periodLabel.lowercase()
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    visibleCategories.forEachIndexed { index, cat ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                        }
                        TopCategoryRow(
                            item = cat,
                            isWholeYear = data.isWholeYear,
                            onClick = { onCategoryClick(cat.categoria) }
                        )
                    }
                }
            }
        }
    }
}
