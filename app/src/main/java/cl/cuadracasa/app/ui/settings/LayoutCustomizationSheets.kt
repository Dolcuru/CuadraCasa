package cl.cuadracasa.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.domain.model.BalancePersonalSection
import cl.cuadracasa.app.domain.model.PresupuestoSection
import cl.cuadracasa.app.domain.model.ResumenSection
import cl.cuadracasa.app.domain.model.SaldosSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.navigation.icon
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact

private enum class CustomizableScreenTab(@param:StringRes val labelRes: Int) {
    RESUMEN(R.string.top_bar_title_resumen),
    SALDOS(R.string.top_bar_title_saldos),
    PRESUPUESTO(R.string.top_bar_title_presupuesto),
    BALANCE_PERSONAL(R.string.top_bar_title_balance_personal)
}

@Composable
internal fun LayoutCustomizationCard(
    layoutConfig: AppLayoutConfig,
    onCustomizeTabsClick: () -> Unit,
    onCustomizeSectionsClick: () -> Unit,
    onResetClick: () -> Unit
) {
    val isCustomized = layoutConfig != AppLayoutConfig.Default
    val hiddenSectionsCount = layoutConfig.resumenSections.hidden.size +
        layoutConfig.saldosSections.hidden.size +
        layoutConfig.presupuestoSections.hidden.size +
        layoutConfig.balancePersonalSections.hidden.size
    val sectionsSubtitle = if (hiddenSectionsCount > 0) {
        val label = pluralStringResource(
            R.plurals.layout_hidden_blocks_count,
            hiddenSectionsCount,
            hiddenSectionsCount
        )
        stringResource(R.string.layout_sections_subtitle_hidden, label)
    } else {
        stringResource(R.string.layout_sections_subtitle_all)
    }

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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.layout_card_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.layout_card_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(2.dp))

            CustomizationActionRow(
                title = stringResource(R.string.layout_tabs_row_title),
                subtitle = stringResource(
                    R.string.layout_tabs_row_subtitle,
                    layoutConfig.startTab.label,
                    layoutConfig.barTabs.size
                ),
                onClick = onCustomizeTabsClick
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            CustomizationActionRow(
                title = stringResource(R.string.layout_sections_row_title),
                subtitle = sectionsSubtitle,
                onClick = onCustomizeSectionsClick
            )

            if (isCustomized) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onResetClick,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp)
                        )
                        Text(stringResource(R.string.layout_reset_default))
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomizationActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabsCustomizationSheet(
    layoutConfig: AppLayoutConfig,
    onStartTabSelected: (AppNavTab) -> Unit,
    onToggleTabInBar: (AppNavTab) -> Unit,
    onMoveTab: (AppNavTab, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    val barTabs = layoutConfig.barTabs
    val drawerTabs = layoutConfig.drawerTabs

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.layout_tabs_row_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.layout_done))
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.layout_start_screen_heading),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppNavTab.entries.forEach { tab ->
                        val selected = layoutConfig.startTab == tab
                        FilterChip(
                            selected = selected,
                            onClick = { onStartTabSelected(tab) },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.layout_bottom_bar_heading,
                        barTabs.size,
                        AppLayoutConfig.MAX_BAR_TABS
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = stringResource(R.string.layout_bottom_bar_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        barTabs.forEachIndexed { index, tab ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }
                            TabOrderRow(
                                tab = tab,
                                inBar = true,
                                canMoveUp = index > 0,
                                canMoveDown = index < barTabs.lastIndex,
                                canToggle = layoutConfig.canToggleTabInBar(tab),
                                onMoveUp = { onMoveTab(tab, -1) },
                                onMoveDown = { onMoveTab(tab, 1) },
                                onToggle = { onToggleTabInBar(tab) }
                            )
                        }
                    }
                }
                if (barTabs.size <= AppLayoutConfig.MIN_BAR_TABS) {
                    Text(
                        text = stringResource(
                            R.string.layout_bottom_bar_min_hint,
                            AppLayoutConfig.MIN_BAR_TABS
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.layout_drawer_heading, drawerTabs.size),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() }
                )
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        drawerTabs.forEachIndexed { index, tab ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }
                            TabOrderRow(
                                tab = tab,
                                inBar = false,
                                canMoveUp = index > 0,
                                canMoveDown = index < drawerTabs.lastIndex,
                                canToggle = layoutConfig.canToggleTabInBar(tab),
                                onMoveUp = { onMoveTab(tab, -1) },
                                onMoveDown = { onMoveTab(tab, 1) },
                                onToggle = { onToggleTabInBar(tab) }
                            )
                        }
                    }
                }
                if (barTabs.size >= AppLayoutConfig.MAX_BAR_TABS) {
                    Text(
                        text = stringResource(
                            R.string.layout_bottom_bar_max_hint,
                            AppLayoutConfig.MAX_BAR_TABS
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun TabOrderRow(
    tab: AppNavTab,
    inBar: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canToggle: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: () -> Unit
) {
    val toggleBarA11y = stringResource(
        if (inBar) {
            R.string.layout_remove_from_bar_a11y
        } else {
            R.string.layout_pin_to_bar_a11y
        },
        tab.label
    )
    val stackRow = rememberShouldStackCompact()
    if (stackRow) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = tab.icon(),
                    contentDescription = null,
                    tint = if (inBar) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                val moveUpLabel = stringResource(R.string.layout_move_up_a11y, tab.label)
                PlainTooltipBox(tooltip = moveUpLabel) {
                    IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = moveUpLabel
                        )
                    }
                }
                val moveDownLabel = stringResource(R.string.layout_move_down_a11y, tab.label)
                PlainTooltipBox(tooltip = moveDownLabel) {
                    IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = moveDownLabel
                        )
                    }
                }
                Switch(
                    checked = inBar,
                    enabled = canToggle,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.semantics {
                        contentDescription = toggleBarA11y
                    }
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = tab.icon(),
                contentDescription = null,
                tint = if (inBar) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(20.dp)
            )
            Text(
                text = tab.label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val moveUpLabel = stringResource(R.string.layout_move_up_a11y, tab.label)
            PlainTooltipBox(tooltip = moveUpLabel) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = moveUpLabel
                    )
                }
            }
            val moveDownLabel = stringResource(R.string.layout_move_down_a11y, tab.label)
            PlainTooltipBox(tooltip = moveDownLabel) {
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = moveDownLabel
                    )
                }
            }
            Switch(
                checked = inBar,
                enabled = canToggle,
                onCheckedChange = { onToggle() },
                modifier = Modifier.semantics {
                    contentDescription = toggleBarA11y
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SectionsCustomizationSheet(
    layoutConfig: AppLayoutConfig,
    onMoveResumen: (ResumenSection, Int) -> Unit,
    onToggleResumen: (ResumenSection) -> Unit,
    onMoveSaldos: (SaldosSection, Int) -> Unit,
    onToggleSaldos: (SaldosSection) -> Unit,
    onMovePresupuesto: (PresupuestoSection, Int) -> Unit,
    onTogglePresupuesto: (PresupuestoSection) -> Unit,
    onMoveBalancePersonal: (BalancePersonalSection, Int) -> Unit,
    onToggleBalancePersonal: (BalancePersonalSection) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    var selectedScreen by rememberSaveable { mutableStateOf(CustomizableScreenTab.RESUMEN) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.layout_sections_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.layout_done))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CustomizableScreenTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedScreen == tab,
                        onClick = { selectedScreen = tab },
                        label = {
                            Text(
                                text = stringResource(tab.labelRes),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    )
                }
            }

            Text(
                text = stringResource(R.string.layout_sections_sheet_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            when (selectedScreen) {
                CustomizableScreenTab.RESUMEN -> SectionOrderList(
                    layout = layoutConfig.resumenSections,
                    labelFor = { it.label },
                    onMove = onMoveResumen,
                    onToggle = onToggleResumen
                )

                CustomizableScreenTab.SALDOS -> SectionOrderList(
                    layout = layoutConfig.saldosSections,
                    labelFor = { it.label },
                    onMove = onMoveSaldos,
                    onToggle = onToggleSaldos
                )

                CustomizableScreenTab.PRESUPUESTO -> SectionOrderList(
                    layout = layoutConfig.presupuestoSections,
                    labelFor = { it.label },
                    onMove = onMovePresupuesto,
                    onToggle = onTogglePresupuesto
                )

                CustomizableScreenTab.BALANCE_PERSONAL -> SectionOrderList(
                    layout = layoutConfig.balancePersonalSections,
                    labelFor = { it.label },
                    onMove = onMoveBalancePersonal,
                    onToggle = onToggleBalancePersonal
                )
            }
        }
    }
}

@Composable
private fun <T : Enum<T>> SectionOrderList(
    layout: SectionLayout<T>,
    labelFor: (T) -> String,
    onMove: (T, Int) -> Unit,
    onToggle: (T) -> Unit
) {
    val visibleCount = layout.visibleSections.size
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            layout.order.forEachIndexed { index, section ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                val isVisible = layout.isVisible(section)
                val canToggle = !isVisible || visibleCount > 1
                val sectionLabel = labelFor(section)
                val visibilityA11y = stringResource(
                    if (isVisible) {
                        R.string.layout_hide_section_a11y
                    } else {
                        R.string.layout_show_section_a11y
                    },
                    sectionLabel
                )
                val stackSectionRow = rememberShouldStackCompact()
                if (stackSectionRow) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = sectionLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isVisible) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End
                        ) {
                            val moveUpLabel = stringResource(
                                R.string.layout_move_up_a11y,
                                sectionLabel
                            )
                            PlainTooltipBox(tooltip = moveUpLabel) {
                                IconButton(
                                    onClick = { onMove(section, -1) },
                                    enabled = index > 0
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = moveUpLabel
                                    )
                                }
                            }
                            val moveDownLabel = stringResource(
                                R.string.layout_move_down_a11y,
                                sectionLabel
                            )
                            PlainTooltipBox(tooltip = moveDownLabel) {
                                IconButton(
                                    onClick = { onMove(section, 1) },
                                    enabled = index < layout.order.lastIndex
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = moveDownLabel
                                    )
                                }
                            }
                            Switch(
                                checked = isVisible,
                                enabled = canToggle,
                                onCheckedChange = { onToggle(section) },
                                modifier = Modifier.semantics {
                                    contentDescription = visibilityA11y
                                }
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .padding(start = 14.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = sectionLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isVisible) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val moveUpLabel = stringResource(
                            R.string.layout_move_up_a11y,
                            sectionLabel
                        )
                        PlainTooltipBox(tooltip = moveUpLabel) {
                            IconButton(onClick = { onMove(section, -1) }, enabled = index > 0) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowUp,
                                    contentDescription = moveUpLabel
                                )
                            }
                        }
                        val moveDownLabel = stringResource(
                            R.string.layout_move_down_a11y,
                            sectionLabel
                        )
                        PlainTooltipBox(tooltip = moveDownLabel) {
                            IconButton(
                                onClick = { onMove(section, 1) },
                                enabled = index < layout.order.lastIndex
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = moveDownLabel
                                )
                            }
                        }
                        Switch(
                            checked = isVisible,
                            enabled = canToggle,
                            onCheckedChange = { onToggle(section) },
                            modifier = Modifier.semantics {
                                contentDescription = visibilityA11y
                            }
                        )
                    }
                }
            }
        }
    }
    if (visibleCount <= 1) {
        Text(
            text = stringResource(R.string.layout_sections_min_visible_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
