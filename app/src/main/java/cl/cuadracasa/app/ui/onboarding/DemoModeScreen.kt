package cl.cuadracasa.app.ui.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cl.cuadracasa.app.R
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberReducedMotionEnabled
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.rememberTouchExplorationEnabled
import cl.cuadracasa.app.ui.theme.rememberUseNavigationRail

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
    val reducedMotion = rememberReducedMotionEnabled()
    val touchExplorationEnabled = rememberTouchExplorationEnabled()
    val canCollapseTopBar = !isExpanded && !reducedMotion && !touchExplorationEnabled
    val topBarScrollBehavior = key(selectedTab) {
        TopAppBarDefaults.enterAlwaysScrollBehavior(
            state = rememberTopAppBarState(),
            canScroll = { canCollapseTopBar }
        )
    }
    if (!canCollapseTopBar) {
        SideEffect(topBarScrollBehavior) {
            topBarScrollBehavior.state.heightOffset = 0f
        }
    }

    Row(modifier = modifier.fillMaxSize()) {
        if (useNavigationRail) {
            DemoNavigationRail(
                selectedTab = selectedTab,
                onSelectTab = { selectedTabName = it.name }
            )
        }

        Scaffold(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .then(
                    if (canCollapseTopBar) {
                        Modifier.nestedScroll(topBarScrollBehavior.nestedScrollConnection)
                    } else {
                        Modifier
                    }
                ),
            topBar = {
                DemoTopBarSection(
                    selectedTab = selectedTab,
                    householdName = snapshot.householdName,
                    selectedMonth = selectedMonth,
                    compactTopBar = compactTopBar,
                    scrollBehavior = topBarScrollBehavior,
                    onBackToWelcome = onBackToWelcome,
                    onConnectGoogleSheets = onConnectGoogleSheets
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    DemoBottomNavigationBar(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTabName = it.name }
                    )
                }
            }
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            val railBottomInset = if (useNavigationRail) {
                innerPadding.calculateBottomPadding()
            } else {
                0.dp
            }
            val contentPadding = if (useNavigationRail) {
                PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    bottom = 0.dp
                )
            } else {
                innerPadding
            }
            CompositionLocalProvider(
                LocalBottomNavigationInsetPadding provides railBottomInset
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .consumeWindowInsets(contentPadding)
                        .windowInsetsPadding(
                            WindowInsets.displayCutout.only(
                                if (useNavigationRail) {
                                    WindowInsetsSides.End
                                } else {
                                    WindowInsetsSides.Horizontal
                                }
                            )
                        )
                ) {
                    DemoTabBody(
                        selectedTab = selectedTab,
                        snapshot = snapshot,
                        selectedMonth = selectedMonth,
                        isExpanded = isExpanded,
                        selectedFilter = selectedFilter,
                        onMonthSelected = { selectedMonth = it },
                        onSelectTab = { selectedTabName = it.name },
                        onSelectFilter = { selectedFilterName = it.name }
                    )
                }
            }
        }
    }
}

@Composable
private fun DemoTabBody(
    selectedTab: DemoTab,
    snapshot: DemoSnapshot,
    selectedMonth: String,
    isExpanded: Boolean,
    selectedFilter: MovimientoFilter,
    onMonthSelected: (String) -> Unit,
    onSelectTab: (DemoTab) -> Unit,
    onSelectFilter: (MovimientoFilter) -> Unit
) {
    when (selectedTab) {
        DemoTab.RESUMEN -> DemoResumenTab(
            snapshot = snapshot,
            selectedMonth = selectedMonth,
            isExpanded = isExpanded,
            onMonthSelected = onMonthSelected,
            onKpiClick = { filter ->
                onSelectFilter(filter)
                onSelectTab(DemoTab.MOVIMIENTOS)
            },
            onCategoryClick = {
                onSelectFilter(MovimientoFilter.GASTOS)
                onSelectTab(DemoTab.MOVIMIENTOS)
            },
            onMemberClick = { onSelectTab(DemoTab.SALDOS) }
        )

        DemoTab.SALDOS -> DemoSaldosTab(snapshot = snapshot)

        DemoTab.PRESUPUESTO -> DemoPresupuestoTab(
            snapshot = snapshot,
            onCategoryClick = {
                onSelectFilter(MovimientoFilter.GASTOS)
                onSelectTab(DemoTab.MOVIMIENTOS)
            }
        )

        DemoTab.MOVIMIENTOS -> DemoMovimientosTab(
            snapshot = snapshot,
            selectedMonth = selectedMonth,
            selectedFilter = selectedFilter,
            onSelectFilter = onSelectFilter
        )
    }
}

@Composable
private fun DemoNavigationRail(selectedTab: DemoTab, onSelectTab: (DemoTab) -> Unit) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface,
        windowInsets = NavigationRailDefaults.windowInsets.union(
            WindowInsets.displayCutout.only(WindowInsetsSides.Start)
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
                    onClick = { onSelectTab(tab) },
                    icon = { Icon(imageVector = demoTabIcon(tab), contentDescription = null) },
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

@Composable
private fun DemoTopBarSection(
    selectedTab: DemoTab,
    householdName: String,
    selectedMonth: String,
    compactTopBar: Boolean,
    scrollBehavior: TopAppBarScrollBehavior,
    onBackToWelcome: () -> Unit,
    onConnectGoogleSheets: () -> Unit
) {
    Column {
        TopAppBar(
            scrollBehavior = scrollBehavior,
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
                                householdName,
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
                val backLabel = stringResource(R.string.demo_back_to_welcome_a11y)
                PlainTooltipBox(
                    tooltip = backLabel,
                    placeBelow = true
                ) {
                    IconButton(onClick = onBackToWelcome) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = backLabel
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                scrolledContainerColor = MaterialTheme.colorScheme.background
            )
        )
        DemoModeBanner(onConnectGoogleSheets = onConnectGoogleSheets)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun DemoBottomNavigationBar(selectedTab: DemoTab, onSelectTab: (DemoTab) -> Unit) {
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
                    onClick = { onSelectTab(tab) },
                    icon = { Icon(imageVector = demoTabIcon(tab), contentDescription = null) },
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
