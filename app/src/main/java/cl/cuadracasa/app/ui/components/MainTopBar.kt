package cl.cuadracasa.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.ui.navigation.MainTopBarUiState
import cl.cuadracasa.app.ui.navigation.Routes
import cl.cuadracasa.app.ui.navigation.TopBarLiveMetrics
import cl.cuadracasa.app.ui.navigation.TopBarMonthOption
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTopBarSection(
    currentRoute: String,
    spreadsheetId: String?,
    syncStatus: SyncStatus,
    pendingCount: Int,
    topBarState: MainTopBarUiState,
    showNavigationIcon: Boolean = true,
    showUtilityStrip: Boolean = true,
    onOpenDrawer: () -> Unit,
    onSyncNow: () -> Unit,
    onReauthorizeAndSync: () -> Unit,
    onOpenSpreadsheet: (String) -> Unit,
    onShareSpreadsheet: (String) -> Unit,
    onRefreshUsdRate: () -> Unit,
    onCopyPreviousBudget: () -> Unit,
    onNavigateToRoute: (String) -> Unit
) {
    val screenTitle = when (currentRoute) {
        Routes.TAB_RESUMEN -> "Resumen"
        Routes.TAB_REGISTRAR -> "Registrar"
        Routes.TAB_PRESUPUESTO -> "Presupuesto"
        Routes.TAB_SALDOS -> "Saldos"
        Routes.TAB_BALANCE_PERSONAL -> "Balance personal"
        Routes.TAB_CATEGORIAS -> "Categorías"
        Routes.TAB_DATOS -> "Datos"
        Routes.TAB_IMPORTAR -> "Importar"
        Routes.TAB_CONFIGURACION -> "Ajustes"
        else -> "CuadraCasa"
    }
    val metrics = topBarState.metrics
    val activeHouse = topBarState.activeHouseholdName?.takeIf { it.isNotBlank() }
    val showMonthInSubtitle = currentRoute == Routes.TAB_RESUMEN
    val monthTag = metrics.currentMonthLabel.ifBlank { "Mes actual" }
    val subtitleText = when {
        showMonthInSubtitle && topBarState.hasMultipleHouseholds && activeHouse != null ->
            "$activeHouse · $monthTag"

        showMonthInSubtitle -> monthTag

        topBarState.hasMultipleHouseholds && activeHouse != null -> activeHouse

        else -> null
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    if (showNavigationIcon) {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "Abrir menú"
                            )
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
                        if (subtitleText != null) {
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
                    IconButton(
                        onClick = if (needsReauth) onReauthorizeAndSync else onSyncNow,
                        enabled = !isSyncing,
                        modifier = if (isSyncing) {
                            Modifier.semantics {
                                contentDescription = "Sincronizando con Google Sheets"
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
                                        "Reautorizar y sincronizar ($pendingCount pendientes)"
                                    } else {
                                        "Reautorizar y sincronizar"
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
                                    contentDescription =
                                        "Sincronizar ahora ($pendingCount pendientes)"
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Sincronizar ahora"
                            )
                        }
                    }

                    if (!spreadsheetId.isNullOrBlank()) {
                        IconButton(onClick = { onOpenSpreadsheet(spreadsheetId) }) {
                            Icon(
                                imageVector = CuadraCasaIcons.OpenInNew,
                                contentDescription = "Abrir en Google Sheets"
                            )
                        }
                        IconButton(onClick = { onShareSpreadsheet(spreadsheetId) }) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Compartir planilla"
                            )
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

    if (!showHouseChip &&
        !isDrawerRoute &&
        !showCopyBudgetChip &&
        !showSyncChip &&
        !showBalanceChip &&
        !showUsdChip
    ) {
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
                contentDescription = "Casa activa: $activeHouseName. Cambiar en Ajustes",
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
                contentDescription = "Volver a ${backTarget.label}",
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                outlined = true,
                onClick = { onNavigateToRoute(backTarget.route) }
            )
        } else if (showCopyBudgetChip) {
            UtilityChip(
                text = "Copiar mes ant.",
                contentDescription = "Copiar presupuesto del mes anterior",
                icon = CuadraCasaIcons.ContentCopy,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = onCopyPreviousBudget
            )
        }

        // 2. Estado de sincronización con Google Sheets (solo cuando requiere atención o está activo)
        val syncChipSpec = when {
            syncStatus == SyncStatus.SINCRONIZANDO -> ChipSpec(
                label = "Sincronizando…",
                a11yDescription = "Sincronizando movimientos con Google Sheets",
                icon = Icons.Default.Refresh,
                bg = MaterialTheme.colorScheme.secondaryContainer,
                fg = MaterialTheme.colorScheme.onSecondaryContainer,
                enabled = false,
                onClick = {}
            )

            syncStatus == SyncStatus.REQUIERE_REAUTORIZACION -> ChipSpec(
                label = "Reautorizar",
                a11yDescription = "Requiere reautorizar cuenta de Google para sincronizar",
                icon = Icons.Default.Warning,
                bg = MaterialTheme.colorScheme.tertiaryContainer,
                fg = MaterialTheme.colorScheme.onTertiaryContainer,
                enabled = true,
                onClick = onReauthorizeAndSync
            )

            syncStatus == SyncStatus.ERROR_REINTENTAR_MANUAL -> ChipSpec(
                label = "Error sync",
                a11yDescription = "Error de sincronización. Tocar para reintentar",
                icon = CuadraCasaIcons.SyncProblem,
                bg = MaterialTheme.colorScheme.errorContainer,
                fg = MaterialTheme.colorScheme.onErrorContainer,
                enabled = true,
                onClick = onSyncNow
            )

            pendingCount > 0 -> ChipSpec(
                label = "$pendingCount pend.",
                a11yDescription = if (pendingCount == 1) {
                    "1 movimiento pendiente por sincronizar. Tocar para sincronizar"
                } else {
                    "$pendingCount movimientos pendientes por sincronizar. Tocar para sincronizar"
                },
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
                text = "Saldo $formatted",
                contentDescription = "Tu saldo personal es $formatted. Tocar para ver liquidación",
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
                topBarState.isRefreshingUsd -> "USD …"

                topBarState.usdRate != null -> "USD ${ValidationUtils.formatClp(
                    topBarState.usdRate.roundToLong()
                )}"

                else -> "USD --"
            }
            UtilityChip(
                text = usdLabel,
                contentDescription = if (topBarState.isRefreshingUsd) {
                    "Actualizando valor del dólar"
                } else {
                    "Dólar observado: $usdLabel. Tocar para actualizar"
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
                overflow = TextOverflow.Ellipsis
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
    CuadraCasaTheme(darkTheme = false) {
        Surface {
            MainTopBarSectionPreviewContent()
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Preview(showBackground = true, widthDp = 360, fontScale = 1.3f)
@Composable
private fun MainTopBarSectionDarkPreview() {
    CuadraCasaTheme(darkTheme = true) {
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
                availableMonths = listOf(
                    TopBarMonthOption("2026-11", "Nov", "Noviembre 2026"),
                    TopBarMonthOption("2026-12", "Dic", "Diciembre 2026")
                ),
                selectedResumenMonth = "2026-12",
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
