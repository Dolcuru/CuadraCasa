package cl.cuadracasa.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.ui.navigation.MainTopBarUiState
import cl.cuadracasa.app.ui.navigation.Routes
import cl.cuadracasa.app.ui.navigation.TopBarLiveMetrics
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.roundToLong

@Composable
fun MainTopBarSection(
    currentRoute: String,
    spreadsheetId: String?,
    syncStatus: SyncStatus,
    pendingCount: Int,
    topBarState: MainTopBarUiState,
    onOpenDrawer: () -> Unit,
    onSyncNow: () -> Unit,
    onReauthorizeAndSync: () -> Unit,
    onOpenSpreadsheet: (String) -> Unit,
    onShareSpreadsheet: (String) -> Unit,
    onRefreshUsdRate: () -> Unit,
    onCopyPreviousBudget: () -> Unit,
    onNavigateToRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
    showNavigationIcon: Boolean = true,
    showUtilityStrip: Boolean = true,
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    val screenTitle = when (currentRoute) {
        Routes.TAB_RESUMEN -> stringResource(R.string.top_bar_title_resumen)
        Routes.TAB_REGISTRAR -> stringResource(R.string.top_bar_title_registrar)
        Routes.TAB_PRESUPUESTO -> stringResource(R.string.top_bar_title_presupuesto)
        Routes.TAB_SALDOS -> stringResource(R.string.top_bar_title_saldos)
        Routes.TAB_BALANCE_PERSONAL -> stringResource(R.string.top_bar_title_balance_personal)
        Routes.TAB_CATEGORIAS -> stringResource(R.string.top_bar_title_categorias)
        Routes.TAB_DATOS -> stringResource(R.string.top_bar_title_datos)
        Routes.TAB_IMPORTAR -> stringResource(R.string.top_bar_title_importar)
        Routes.TAB_DIVIDIR_CUENTA -> stringResource(R.string.top_bar_title_dividir_cuenta)
        Routes.TAB_CONFIGURACION -> stringResource(R.string.top_bar_title_ajustes)
        else -> stringResource(R.string.app_name)
    }
    val metrics = topBarState.metrics
    val activeHouse = topBarState.activeHouseholdName?.takeIf { it.isNotBlank() }
    val showMonthInSubtitle = currentRoute == Routes.TAB_RESUMEN
    val monthTag = metrics.currentMonthLabel.ifBlank {
        stringResource(R.string.top_bar_current_month_fallback)
    }
    val subtitleText = when {
        showMonthInSubtitle && topBarState.hasMultipleHouseholds && activeHouse != null ->
            stringResource(R.string.top_bar_subtitle_house_month, activeHouse, monthTag)

        showMonthInSubtitle -> monthTag

        topBarState.hasMultipleHouseholds && activeHouse != null -> activeHouse

        else -> null
    }
    val syncingA11y = stringResource(R.string.top_bar_syncing_a11y)
    val hideSubtitleInBar = LocalDensity.current.fontScale >= 1.35f
    val collapseSecondaryActions = rememberShouldStackCompact()
    var showOverflowMenu by rememberSaveable { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    if (showNavigationIcon) {
                        val openMenuLabel = stringResource(R.string.common_open_menu)
                        PlainTooltipBox(
                            tooltip = openMenuLabel,
                            placeBelow = true
                        ) {
                            IconButton(onClick = onOpenDrawer) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = openMenuLabel
                                )
                            }
                        }
                    }
                },
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = screenTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitleText != null && !hideSubtitleInBar) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    val isSyncing = syncStatus == SyncStatus.SINCRONIZANDO
                    val needsReauth = syncStatus == SyncStatus.REQUIERE_REAUTORIZACION
                    val syncTooltipLabel = when {
                        isSyncing -> syncingA11y

                        needsReauth -> stringResource(R.string.top_bar_reauthorize_and_sync)

                        else -> stringResource(
                            R.string.keyboard_shortcut_sync_tooltip,
                            stringResource(R.string.top_bar_sync_now)
                        )
                    }
                    PlainTooltipBox(
                        tooltip = syncTooltipLabel,
                        placeBelow = true
                    ) {
                        IconButton(
                            onClick = if (needsReauth) onReauthorizeAndSync else onSyncNow,
                            enabled = !isSyncing,
                            modifier = if (isSyncing) {
                                Modifier.semantics {
                                    contentDescription = syncingA11y
                                }
                            } else {
                                Modifier
                            }
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else if (needsReauth) {
                                val reauthIcon: @Composable () -> Unit = {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = if (pendingCount > 0) {
                                            pluralStringResource(
                                                R.plurals.top_bar_reauthorize_and_sync_pending,
                                                pendingCount,
                                                pendingCount
                                            )
                                        } else {
                                            stringResource(R.string.top_bar_reauthorize_and_sync)
                                        },
                                        tint = MaterialTheme.semanticColors.warning
                                    )
                                }
                                if (pendingCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge(modifier = Modifier.clearAndSetSemantics {}) {
                                                Text(pendingCount.toString())
                                            }
                                        }
                                    ) {
                                        reauthIcon()
                                    }
                                } else {
                                    reauthIcon()
                                }
                            } else if (pendingCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge(modifier = Modifier.clearAndSetSemantics {}) {
                                            Text(pendingCount.toString())
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = pluralStringResource(
                                            R.plurals.top_bar_sync_now_pending,
                                            pendingCount,
                                            pendingCount
                                        )
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.top_bar_sync_now)
                                )
                            }
                        }
                    }

                    if (!spreadsheetId.isNullOrBlank()) {
                        if (collapseSecondaryActions) {
                            val moreOptionsLabel = stringResource(R.string.top_bar_more_options)
                            Box {
                                PlainTooltipBox(
                                    tooltip = moreOptionsLabel,
                                    placeBelow = true
                                ) {
                                    IconButton(onClick = { showOverflowMenu = true }) {
                                        Icon(
                                            imageVector = Icons.Default.MoreVert,
                                            contentDescription = moreOptionsLabel
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(stringResource(R.string.top_bar_open_sheets))
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = CuadraCasaIcons.OpenInNew,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            onOpenSpreadsheet(spreadsheetId)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(
                                                    R.string.top_bar_share_spreadsheet
                                                )
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Share,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            onShareSpreadsheet(spreadsheetId)
                                        }
                                    )
                                }
                            }
                        } else {
                            val openSheetsLabel = stringResource(R.string.top_bar_open_sheets)
                            val shareSheetLabel = stringResource(
                                R.string.top_bar_share_spreadsheet
                            )
                            PlainTooltipBox(
                                tooltip = openSheetsLabel,
                                placeBelow = true
                            ) {
                                IconButton(onClick = { onOpenSpreadsheet(spreadsheetId) }) {
                                    Icon(
                                        imageVector = CuadraCasaIcons.OpenInNew,
                                        contentDescription = openSheetsLabel
                                    )
                                }
                            }
                            PlainTooltipBox(
                                tooltip = shareSheetLabel,
                                placeBelow = true
                            ) {
                                IconButton(onClick = { onShareSpreadsheet(spreadsheetId) }) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = shareSheetLabel
                                    )
                                }
                            }
                        }
                    }
                }
            )

            if (showUtilityStrip) {
                SmartUtilityStrip(
                    currentRoute = currentRoute,
                    syncStatus = syncStatus,
                    pendingCount = pendingCount,
                    topBarState = topBarState,
                    onSyncNow = onSyncNow,
                    onReauthorizeAndSync = onReauthorizeAndSync,
                    onRefreshUsdRate = onRefreshUsdRate,
                    onCopyPreviousBudget = onCopyPreviousBudget,
                    onNavigateToRoute = onNavigateToRoute
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun SmartUtilityStrip(
    currentRoute: String,
    syncStatus: SyncStatus,
    pendingCount: Int,
    topBarState: MainTopBarUiState,
    onSyncNow: () -> Unit,
    onReauthorizeAndSync: () -> Unit,
    onRefreshUsdRate: () -> Unit,
    onCopyPreviousBudget: () -> Unit,
    onNavigateToRoute: (String) -> Unit
) {
    val metrics = topBarState.metrics
    val semantic = MaterialTheme.semanticColors
    val activeHouseName = topBarState.activeHouseholdName?.takeIf { it.isNotBlank() }
    val showHouseChip = topBarState.hasMultipleHouseholds && activeHouseName != null
    val layoutConfig = topBarState.layoutConfig
    val isDrawerRoute = layoutConfig.barTabs.none { it.route == currentRoute }
    val showCopyBudgetChip = currentRoute == Routes.TAB_PRESUPUESTO &&
        metrics.canCopyPreviousBudget
    val showSyncChip = syncStatus != SyncStatus.INACTIVO || pendingCount > 0
    val showBalanceChip = metrics.userNetBalanceClp != null && currentRoute != Routes.TAB_SALDOS
    val showUsdChip = currentRoute == Routes.TAB_REGISTRAR || topBarState.usdRate != null

    val hasAnyUtilityChip = listOf(
        showHouseChip,
        isDrawerRoute,
        showCopyBudgetChip,
        showSyncChip,
        showBalanceChip,
        showUsdChip
    ).any { it }
    if (!hasAnyUtilityChip) {
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 0. Indicador rápido de la casa activa cuando hay 2 o más casas guardadas
        if (showHouseChip) {
            UtilityChip(
                text = activeHouseName,
                contentDescription = stringResource(
                    R.string.top_bar_active_house_a11y,
                    activeHouseName
                ),
                icon = Icons.Default.Home,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                outlined = true,
                onClick = {
                    if (currentRoute != Routes.TAB_CONFIGURACION) {
                        onNavigateToRoute(Routes.TAB_CONFIGURACION)
                    }
                }
            )
        }

        // 1. Acción contextual mínima (sin duplicar controles ya presentes en la pantalla)
        if (isDrawerRoute) {
            val backTarget = layoutConfig.startTab.takeIf { it.route != currentRoute }
                ?: layoutConfig.barTabs.first()
            UtilityChip(
                text = backTarget.label,
                contentDescription = stringResource(
                    R.string.top_bar_back_to_tab_a11y,
                    backTarget.label
                ),
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                outlined = true,
                onClick = { onNavigateToRoute(backTarget.route) }
            )
        } else if (showCopyBudgetChip) {
            UtilityChip(
                text = stringResource(R.string.top_bar_copy_prev_budget),
                contentDescription = stringResource(R.string.top_bar_copy_prev_budget_a11y),
                icon = CuadraCasaIcons.ContentCopy,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = onCopyPreviousBudget
            )
        }

        // 2. Estado de sincronización con Google Sheets (solo cuando requiere atención o está activo)
        val syncChipSpec = when {
            syncStatus == SyncStatus.SINCRONIZANDO -> ChipSpec(
                label = stringResource(R.string.top_bar_chip_syncing),
                a11yDescription = stringResource(R.string.top_bar_chip_syncing_a11y),
                icon = Icons.Default.Refresh,
                bg = MaterialTheme.colorScheme.secondaryContainer,
                fg = MaterialTheme.colorScheme.onSecondaryContainer,
                enabled = false,
                onClick = {}
            )

            syncStatus == SyncStatus.REQUIERE_REAUTORIZACION -> ChipSpec(
                label = stringResource(R.string.top_bar_chip_reauthorize),
                a11yDescription = stringResource(R.string.top_bar_chip_reauthorize_a11y),
                icon = Icons.Default.Warning,
                bg = MaterialTheme.colorScheme.tertiaryContainer,
                fg = MaterialTheme.colorScheme.onTertiaryContainer,
                enabled = true,
                onClick = onReauthorizeAndSync
            )

            syncStatus == SyncStatus.ERROR_REINTENTAR_MANUAL -> ChipSpec(
                label = stringResource(R.string.top_bar_chip_sync_error),
                a11yDescription = stringResource(R.string.top_bar_chip_sync_error_a11y),
                icon = CuadraCasaIcons.SyncProblem,
                bg = MaterialTheme.colorScheme.errorContainer,
                fg = MaterialTheme.colorScheme.onErrorContainer,
                enabled = true,
                onClick = onSyncNow
            )

            pendingCount > 0 -> ChipSpec(
                label = stringResource(R.string.top_bar_chip_pending_short, pendingCount),
                a11yDescription = pluralStringResource(
                    R.plurals.top_bar_chip_pending_a11y,
                    pendingCount,
                    pendingCount
                ),
                icon = CuadraCasaIcons.CloudUpload,
                bg = MaterialTheme.colorScheme.tertiaryContainer,
                fg = MaterialTheme.colorScheme.onTertiaryContainer,
                enabled = true,
                onClick = onSyncNow
            )

            else -> null
        }
        if (syncChipSpec != null) {
            UtilityChip(
                text = syncChipSpec.label,
                contentDescription = syncChipSpec.a11yDescription,
                icon = syncChipSpec.icon,
                containerColor = syncChipSpec.bg,
                contentColor = syncChipSpec.fg,
                enabled = syncChipSpec.enabled,
                onClick = syncChipSpec.onClick
            )
        }

        // 3. KPI financiero global: saldo neto personal (oculto en la propia pestaña Saldos)
        if (showBalanceChip) {
            val balance = metrics.userNetBalanceClp
            val formatted = when {
                balance > 0L -> "+${ValidationUtils.formatClp(balance)}"
                balance < 0L -> ValidationUtils.formatClp(balance)
                else -> "\$0"
            }
            val balanceContent = when {
                balance > 0L -> semantic.positive
                balance < 0L -> semantic.negative
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val balanceBorder = when {
                balance > 0L -> semantic.positive.copy(alpha = 0.35f)
                balance < 0L -> semantic.negative.copy(alpha = 0.35f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
            UtilityChip(
                text = stringResource(R.string.top_bar_chip_balance, formatted),
                contentDescription = stringResource(R.string.top_bar_chip_balance_a11y, formatted),
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = balanceContent,
                outlined = true,
                borderColor = balanceBorder,
                onClick = { onNavigateToRoute(Routes.TAB_SALDOS) }
            )
        }

        // 4. Dólar del día (MindicadorClient)
        if (showUsdChip) {
            val usdLabel = when {
                topBarState.isRefreshingUsd -> stringResource(R.string.top_bar_chip_usd_loading)

                topBarState.usdRate != null -> stringResource(
                    R.string.top_bar_chip_usd_value,
                    ValidationUtils.formatClp(topBarState.usdRate.roundToLong())
                )

                else -> stringResource(R.string.top_bar_chip_usd_empty)
            }
            UtilityChip(
                text = usdLabel,
                contentDescription = if (topBarState.isRefreshingUsd) {
                    stringResource(R.string.top_bar_chip_usd_refreshing_a11y)
                } else {
                    stringResource(R.string.top_bar_chip_usd_a11y, usdLabel)
                },
                icon = CuadraCasaIcons.CurrencyExchange,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                outlined = true,
                enabled = !topBarState.isRefreshingUsd,
                onClick = onRefreshUsdRate
            )
        }
    }
}

private data class ChipSpec(
    val label: String,
    val a11yDescription: String,
    val icon: ImageVector,
    val bg: Color,
    val fg: Color,
    val enabled: Boolean,
    val onClick: () -> Unit
)

@Composable
private fun UtilityChip(
    text: String,
    contentDescription: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    outlined: Boolean = false,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null
) {
    AssistChip(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics {
            this.contentDescription = contentDescription
        },
        shape = MaterialTheme.shapes.small,
        label = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {}
            )
        },
        leadingIcon = icon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    modifier = Modifier.size(AssistChipDefaults.IconSize)
                )
            }
        },
        trailingIcon = trailingIcon?.let {
            {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    modifier = Modifier.size(AssistChipDefaults.IconSize)
                )
            }
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = containerColor,
            labelColor = contentColor,
            leadingIconContentColor = contentColor,
            trailingIconContentColor = contentColor,
            disabledContainerColor = containerColor,
            disabledLabelColor = contentColor,
            disabledLeadingIconContentColor = contentColor,
            disabledTrailingIconContentColor = contentColor
        ),
        border = if (outlined) {
            AssistChipDefaults.assistChipBorder(
                enabled = enabled,
                borderColor = borderColor,
                disabledBorderColor = borderColor
            )
        } else {
            null
        }
    )
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun MainTopBarSectionLightPreview() {
    CuadraCasaTheme(darkTheme = false, dynamicColor = false) {
        Surface {
            MainTopBarSectionPreviewContent()
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Preview(showBackground = true, widthDp = 360, fontScale = 1.35f)
@Preview(showBackground = true, widthDp = 320, fontScale = 2.0f)
@Composable
private fun MainTopBarSectionDarkPreview() {
    CuadraCasaTheme(darkTheme = true, dynamicColor = false) {
        Surface {
            MainTopBarSectionPreviewContent()
        }
    }
}

@Composable
private fun MainTopBarSectionPreviewContent() {
    MainTopBarSection(
        currentRoute = Routes.TAB_RESUMEN,
        spreadsheetId = "sheet123",
        syncStatus = SyncStatus.INACTIVO,
        pendingCount = 2,
        topBarState = MainTopBarUiState(
            metrics = TopBarLiveMetrics(
                currentMonthLabel = "Diciembre 2026",
                monthlyExpenseClp = 420_000L,
                userNetBalanceClp = 35_000L,
                canCopyPreviousBudget = true
            ),
            usdRate = 952.4
        ),
        onOpenDrawer = {},
        onSyncNow = {},
        onReauthorizeAndSync = {},
        onOpenSpreadsheet = {},
        onShareSpreadsheet = {},
        onRefreshUsdRate = {},
        onCopyPreviousBudget = {},
        onNavigateToRoute = {}
    )
}
