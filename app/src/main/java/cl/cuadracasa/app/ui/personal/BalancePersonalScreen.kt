package cl.cuadracasa.app.ui.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.CategoriaGastoResumen
import cl.cuadracasa.app.domain.logic.PersonalBalanceData
import cl.cuadracasa.app.domain.model.BalancePersonalSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.summary.TopCategoryRow
import cl.cuadracasa.app.ui.summary.TwelveMonthHistoryCard
import cl.cuadracasa.app.ui.summary.formatSignedClp
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalWindowSizeClass
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalancePersonalScreen(
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    onNavigateToRegistrar: () -> Unit,
    onCategoryClick: (category: String, period: String, payerEmail: String) -> Unit,
    sectionLayout: SectionLayout<BalancePersonalSection> =
        SectionLayout(BalancePersonalSection.entries),
    viewModel: BalancePersonalViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val windowSizeClass = LocalWindowSizeClass.current
    val isExpanded = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded

    LaunchedEffect(Unit) {
        viewModel.refresh(onRequireReauth, force = false)
    }

    val data = uiState.data
    val listState = rememberLazyListState()

    LaunchedEffect(data.personEmail) {
        if (data.personEmail.isNotBlank()) {
            listState.scrollToItem(0)
        }
    }

    if (uiState.isLoading && !uiState.hasLoadedOnce) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator()
                Text(
                    text = "Cargando balance personal…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.refresh(onRequireReauth) },
        modifier = Modifier.fillMaxSize()
    ) {
        AdaptiveContentContainer(maxWidth = if (isExpanded) 1200.dp else 840.dp) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = data.personDisplayName.ifBlank { "Balance personal" },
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
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    items = uiState.members,
                                    key = { "member_${it.email.lowercase()}" }
                                ) { member ->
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
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    items = data.availableYears,
                                    key = { "year_$it" }
                                ) { year ->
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
                    item { ErrorBannerCard(message = error) }
                }

                if (uiState.members.isEmpty() && !uiState.isLoading) {
                    item {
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
                                incomeLabel = "Entradas",
                                expenseLabel = "Salidas"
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
                        item(key = "personal_FLUJO_BANCO") {
                            renderSection(BalancePersonalSection.FLUJO_BANCO)
                        }
                        val remaining = visibleSections.drop(1)
                        val isDefaultRemaining = remaining == listOf(
                            BalancePersonalSection.GASTO_REAL,
                            BalancePersonalSection.HISTORIAL,
                            BalancePersonalSection.CATEGORIAS
                        )
                        if (remaining.size == 1) {
                            item(key = "personal_${remaining.first().name}") {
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
                            item(key = "personal_expanded_columns") {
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
                            item(key = "personal_${section.name}") {
                                renderSection(section)
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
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
                text = "Sin movimientos para mostrar",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Registra ingresos o gastos para verificar tu flujo de cuenta y gasto real.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onNavigateToRegistrar,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Registrar movimiento")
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (data.isWholeYear) {
                            "Flujo de cuenta del año"
                        } else {
                            "Flujo de cuenta del mes"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f)
                    )
                    val savingsText = data.tasaAhorroFlujoPct?.let { pct ->
                        "${ValidationUtils.formatPercent(pct)}% saldo"
                    } ?: "Sin entradas"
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
                    style = MaterialTheme.typography.displaySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = heroContentColor
                )
                Text(
                    text = "Entradas menos salidas reales de cuenta (para cuadrar con tu banco).",
                    style = MaterialTheme.typography.bodySmall,
                    color = heroContentColor.copy(alpha = 0.85f)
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
                    text = "Entró a cuenta",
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
                        text = "Incl. ${ValidationUtils.formatClp(
                            data.transferenciasRecibidasClp
                        )} en transf.",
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
                    text = "Pagó desde cuenta",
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
                        text = "Incl. ${ValidationUtils.formatClp(
                            data.transferenciasEnviadasClp
                        )} en transf.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    val stackKpis = LocalDensity.current.fontScale >= 1.5f
    if (isExpanded) {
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tu gasto real",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Lo que te corresponde en ${data.periodLabel.lowercase()}",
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

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Individuales",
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
                        text = "Tu parte en compartidos",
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

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                val diff = data.diferenciaPagadoVsRealClp
                val diffText = when {
                    diff > 0L -> "Pagaste ${ValidationUtils.formatClp(diff)} de más " +
                        "en gastos compartidos frente a tu gasto real."

                    diff < 0L -> "Otros integrantes cubrieron ${ValidationUtils.formatClp(
                        abs(diff)
                    )} de tu gasto compartido en este período."

                    else -> "Lo pagado en gastos coincide exactamente con tu gasto real."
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
                        val mesesLabel = if (data.mesesConActividadSalidas == 1) {
                            "1 mes activo"
                        } else {
                            "${data.mesesConActividadSalidas} meses activos"
                        }
                        Text(
                            text = "Promedio mensual pagado (${data.selectedYear}): " +
                                "${ValidationUtils.formatClp(data.promedioMensualSalidasClp)} " +
                                "($mesesLabel)",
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Gastos por categoría",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
                if (categories.size > 5) {
                    TextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "Ver top 5" else "Ver todas (${categories.size})")
                    }
                }
            }

            if (hasDifference) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                    text = "Sin gastos registrados en ${data.periodLabel.lowercase()}.",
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
