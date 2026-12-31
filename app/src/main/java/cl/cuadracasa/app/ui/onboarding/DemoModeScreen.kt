package cl.cuadracasa.app.ui.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.BudgetPaceCalculator
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.ResumenMensual
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.summary.BudgetIndicatorsCard
import cl.cuadracasa.app.ui.summary.CurrentMonthKpiSection
import cl.cuadracasa.app.ui.summary.MemberIncomesCard
import cl.cuadracasa.app.ui.summary.TwelveMonthHistoryCard
import cl.cuadracasa.app.ui.summary.formatSignedClp
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberHeroAmountTextStyle
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.rememberUseNavigationRail
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.roundToInt

private enum class DemoTab(@param:StringRes val labelRes: Int) {
    RESUMEN(R.string.top_bar_title_resumen),
    SALDOS(R.string.top_bar_title_saldos),
    PRESUPUESTO(R.string.top_bar_title_presupuesto),
    MOVIMIENTOS(R.string.top_bar_title_datos)
}

private fun demoTabIcon(tab: DemoTab): ImageVector = when (tab) {
    DemoTab.RESUMEN -> CuadraCasaIcons.Insights
    DemoTab.SALDOS -> CuadraCasaIcons.AccountBalanceWallet
    DemoTab.PRESUPUESTO -> CuadraCasaIcons.PieChart
    DemoTab.MOVIMIENTOS -> CuadraCasaIcons.TableRows
}

@Composable
fun DemoModeScreen(
    onBackToWelcome: () -> Unit,
    onConnectGoogleSheets: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snapshot = remember { DemoHouseholdData.create() }
    val useNavigationRail = rememberUseNavigationRail()
    val isExpanded = rememberIsExpandedWidth()

    var selectedTabName by rememberSaveable { mutableStateOf(DemoTab.RESUMEN.name) }
    val selectedTab = DemoTab.entries.firstOrNull { it.name == selectedTabName } ?: DemoTab.RESUMEN
    var selectedMonth by rememberSaveable { mutableStateOf(snapshot.referenceMonth) }
    var selectedFilterName by rememberSaveable { mutableStateOf(MovimientoFilter.TODOS.name) }
    val selectedFilter = MovimientoFilter.entries.firstOrNull { it.name == selectedFilterName }
        ?: MovimientoFilter.TODOS

    val backState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
    NavigationBackHandler(
        state = backState,
        isBackEnabled = selectedTab != DemoTab.RESUMEN,
        onBackCompleted = { selectedTabName = DemoTab.RESUMEN.name }
    )

    val compactTopBar = LocalDensity.current.fontScale >= 1.35f

    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = stringResource(selectedTab.labelRes),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!compactTopBar) {
                                Text(
                                    text = stringResource(
                                        R.string.top_bar_subtitle_house_month,
                                        snapshot.householdName,
                                        ResumenCalculator.formatMonthLabel(selectedMonth)
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBackToWelcome) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(
                                    R.string.demo_back_to_welcome_a11y
                                )
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
                DemoModeBanner(onConnectGoogleSheets = onConnectGoogleSheets)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
        bottomBar = {
            if (!useNavigationRail) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        DemoTab.entries.forEach { tab ->
                            val tabLabel = stringResource(tab.labelRes)
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTabName = tab.name },
                                icon = {
                                    Icon(
                                        imageVector = demoTabIcon(tab),
                                        contentDescription = null
                                    )
                                },
                                label = {
                                    Text(
                                        text = tabLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        ) {
            if (useNavigationRail) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    windowInsets = NavigationRailDefaults.windowInsets.only(
                        WindowInsetsSides.Start + WindowInsetsSides.Vertical
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        DemoTab.entries.forEach { tab ->
                            val tabLabel = stringResource(tab.labelRes)
                            NavigationRailItem(
                                selected = selectedTab == tab,
                                onClick = { selectedTabName = tab.name },
                                icon = {
                                    Icon(
                                        imageVector = demoTabIcon(tab),
                                        contentDescription = null
                                    )
                                },
                                label = {
                                    Text(
                                        text = tabLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    DemoTab.RESUMEN -> DemoResumenTab(
                        snapshot = snapshot,
                        selectedMonth = selectedMonth,
                        isExpanded = isExpanded,
                        onMonthSelected = { selectedMonth = it },
                        onKpiClick = { filter ->
                            selectedFilterName = filter.name
                            selectedTabName = DemoTab.MOVIMIENTOS.name
                        },
                        onCategoryClick = {
                            selectedFilterName = MovimientoFilter.GASTOS.name
                            selectedTabName = DemoTab.MOVIMIENTOS.name
                        },
                        onMemberClick = { selectedTabName = DemoTab.SALDOS.name }
                    )

                    DemoTab.SALDOS -> DemoSaldosTab(snapshot = snapshot)

                    DemoTab.PRESUPUESTO -> DemoPresupuestoTab(
                        snapshot = snapshot,
                        onCategoryClick = {
                            selectedFilterName = MovimientoFilter.GASTOS.name
                            selectedTabName = DemoTab.MOVIMIENTOS.name
                        }
                    )

                    DemoTab.MOVIMIENTOS -> DemoMovimientosTab(
                        snapshot = snapshot,
                        selectedMonth = selectedMonth,
                        selectedFilter = selectedFilter,
                        onSelectFilter = { selectedFilterName = it.name }
                    )
                }
            }
        }
    }
}

@Composable
private fun DemoModeBanner(onConnectGoogleSheets: () -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    val stackVertically = rememberShouldStackCompact(fontScaleThreshold = 1.2f)
    val hideSubtitleForSpace = fontScale >= 1.5f
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        if (stackVertically) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = 16.dp,
                        vertical = if (hideSubtitleForSpace) 6.dp else 10.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(if (hideSubtitleForSpace) 4.dp else 8.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = stringResource(R.string.demo_banner_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!hideSubtitleForSpace) {
                        Text(
                            text = stringResource(R.string.demo_banner_subtitle_stacked),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onConnectGoogleSheets,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.demo_banner_connect_sheets),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = stringResource(R.string.demo_banner_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.demo_banner_subtitle_compact),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    onClick = onConnectGoogleSheets,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.demo_banner_connect_sheets),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DemoResumenTab(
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
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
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
private fun DemoSaldosTab(snapshot: DemoSnapshot) {
    val liquidacion = snapshot.liquidacion
    AdaptiveContentContainer(maxWidth = 840.dp) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "demo_transfers", contentType = "transfers_card") {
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
                        if (liquidacion.transferencias.isEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null
                                )
                                Text(
                                    text = stringResource(R.string.demo_saldos_all_settled),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        } else {
                            val stackTransferRow = rememberShouldStackCompact()
                            liquidacion.transferencias.forEach { tx ->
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
                                                text = snapshot.displayNameFor(tx.deudor),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Icon(
                                                imageVector =
                                                    Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = stringResource(
                                                    R.string.demo_saldos_pays_to_a11y
                                                ),
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = snapshot.displayNameFor(tx.acreedor),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Text(
                                            text = ValidationUtils.formatClp(tx.montoClp),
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
                                                text = snapshot.displayNameFor(tx.deudor),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Icon(
                                                imageVector =
                                                    Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = stringResource(
                                                    R.string.demo_saldos_pays_to_a11y
                                                ),
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = snapshot.displayNameFor(tx.acreedor),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Text(
                                            text = ValidationUtils.formatClp(tx.montoClp),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = stringResource(R.string.demo_saldos_calculated_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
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
                    val semanticColors = MaterialTheme.semanticColors
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            liquidacion.saldos.forEachIndexed { index, saldo ->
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
                                    saldo.saldoNetoClp > 0L ->
                                        stringResource(R.string.demo_saldos_tag_positive)

                                    saldo.saldoNetoClp < 0L ->
                                        stringResource(R.string.demo_saldos_tag_negative)

                                    else -> stringResource(R.string.demo_saldos_tag_even)
                                }
                                val stackBalanceRow = rememberShouldStackCompact()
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
                                                text = stringResource(
                                                    R.string.demo_saldos_tag_amount,
                                                    saldoTag,
                                                    formatSignedClp(saldo.saldoNetoClp)
                                                ),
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
                                                text = stringResource(
                                                    R.string.demo_saldos_tag_amount,
                                                    saldoTag,
                                                    formatSignedClp(saldo.saldoNetoClp)
                                                ),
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
            }
        }
    }
}

@Composable
private fun DemoPresupuestoTab(snapshot: DemoSnapshot, onCategoryClick: () -> Unit) {
    val pace = remember(snapshot.referenceMonth) {
        BudgetPaceCalculator.paceForMonth(snapshot.referenceMonth)
    }
    val totalBudget = snapshot.presupuestosMesActual.sumOf { it.presupuestoMensualClp }
    val totalSpent = snapshot.presupuestosMesActual.sumOf { it.gastadoMesClp }
    val totalAvailable = totalBudget - totalSpent

    AdaptiveContentContainer(maxWidth = 840.dp) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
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
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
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
private fun DemoMovimientosTab(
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

    AdaptiveContentContainer(maxWidth = 840.dp) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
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
                    payerDisplayName = snapshot.displayNameFor(mov.pagadoPor)
                )
            }
        }
    }
}
