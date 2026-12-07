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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTopBarSection(
    currentRoute: String,
    userName: String,
    userEmail: String,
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
    onSelectResumenMonth: (String) -> Unit,
    onCopyPreviousBudget: () -> Unit,
    onNavigateToRoute: (String) -> Unit
) {
    val drawerSectionTitle = when (currentRoute) {
        Routes.TAB_CATEGORIAS -> "Categorías"
        Routes.TAB_DATOS -> "Datos"
        Routes.TAB_IMPORTAR -> "Importar"
        Routes.TAB_CONFIGURACION -> "Ajustes"
        else -> null
    }
    val displayIdentity = remember(userName, userEmail) {
        val cleanName = userName.trim()
        when {
            cleanName.isNotBlank() -> "Hola, ${cleanName.substringBefore(' ')}"
            userEmail.isNotBlank() -> ValidationUtils.localPartOfEmail(userEmail)
            else -> "CuadraCasa"
        }
    }
    val metrics = topBarState.metrics
    val monthTag = metrics.currentMonthLabel.ifBlank { "Mes actual" }
    val isWholeYearSelected = metrics.selectedResumenMonth.length == 4 &&
        metrics.selectedResumenMonth.all { it.isDigit() }
    val subtitleText = when {
        metrics.monthlyExpenseClp != null -> {
            val label = if (isWholeYearSelected) "Año" else "Gasto"
            "$label: ${ValidationUtils.formatClp(metrics.monthlyExpenseClp)}"
        }

        else -> monthTag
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
                            text = drawerSectionTitle ?: displayIdentity,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                                    imageVector = Icons.Default.Sync,
                                    contentDescription =
                                        "Sincronizar ahora ($pendingCount pendientes)"
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.Sync,
                                contentDescription = "Sincronizar ahora"
                            )
                        }
                    }

                    if (!spreadsheetId.isNullOrBlank()) {
                        IconButton(onClick = { onOpenSpreadsheet(spreadsheetId) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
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
                    onSelectResumenMonth = onSelectResumenMonth,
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
    onSelectResumenMonth: (String) -> Unit,
    onCopyPreviousBudget: () -> Unit,
    onNavigateToRoute: (String) -> Unit
) {
    val metrics = topBarState.metrics
    val semantic = MaterialTheme.semanticColors
    var showMonthMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 0. Indicador rápido de la casa activa cuando hay 2 o más casas guardadas
        val activeHouseName = topBarState.activeHouseholdName
        if (topBarState.hasMultipleHouseholds && !activeHouseName.isNullOrBlank()) {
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

        // 1. Acción contextual según la pestaña activa
        when (currentRoute) {
            Routes.TAB_RESUMEN -> {
                val selectedOption = metrics.availableMonths.firstOrNull {
                    it.mesAnio == metrics.selectedResumenMonth
                }
                val label = selectedOption?.shortLabel
                    ?: if (metrics.selectedResumenMonth.length == 4) {
                        metrics.selectedResumenMonth
                    } else {
                        metrics.currentMonthLabel.take(3).ifBlank { metrics.selectedResumenMonth }
                    }
                val periodFullLabel = selectedOption?.fullLabel ?: label
                Box {
                    UtilityChip(
                        text = label,
                        contentDescription =
                            "Período del resumen: $periodFullLabel. Tocar para cambiar",
                        icon = Icons.Default.CalendarMonth,
                        trailingIcon = Icons.Default.ArrowDropDown,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        enabled = metrics.availableMonths.isNotEmpty(),
                        onClick = { showMonthMenu = true }
                    )
                    DropdownMenu(
                        expanded = showMonthMenu,
                        onDismissRequest = { showMonthMenu = false }
                    ) {
                        metrics.availableMonths.asReversed().forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.fullLabel,
                                        fontWeight = if (option.mesAnio ==
                                            metrics.selectedResumenMonth
                                        ) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        }
                                    )
                                },
                                onClick = {
                                    showMonthMenu = false
                                    onSelectResumenMonth(option.mesAnio)
                                }
                            )
                        }
                    }
                }
            }

            Routes.TAB_REGISTRAR -> {
                UtilityChip(
                    text = "Ver registros",
                    contentDescription = "Ver todos los registros en Datos",
                    icon = Icons.Default.CheckCircle,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    outlined = true,
                    onClick = { onNavigateToRoute(Routes.TAB_DATOS) }
                )
            }

            Routes.TAB_PRESUPUESTO -> {
                if (metrics.canCopyPreviousBudget) {
                    UtilityChip(
                        text = "Copiar mes ant.",
                        contentDescription = "Copiar presupuesto del mes anterior",
                        icon = Icons.Default.ContentCopy,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = onCopyPreviousBudget
                    )
                }
            }

            Routes.TAB_SALDOS -> Unit

            else -> {
                UtilityChip(
                    text = "Resumen",
                    contentDescription = "Volver al resumen familiar",
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    outlined = true,
                    onClick = { onNavigateToRoute(Routes.TAB_RESUMEN) }
                )
            }
        }

        // 2. Estado de sincronización con Google Sheets (solo cuando requiere atención o está activo)
        val syncChipSpec = when {
            syncStatus == SyncStatus.SINCRONIZANDO -> ChipSpec(
                label = "Sincronizando…",
                a11yDescription = "Sincronizando movimientos con Google Sheets",
                icon = Icons.Default.Sync,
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
                icon = Icons.Default.SyncProblem,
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
                icon = Icons.Default.CloudUpload,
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

        // 3. KPI financiero persistente: saldo neto personal (tono sobrio con valor semántico)
        metrics.userNetBalanceClp?.let { balance ->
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
            icon = Icons.Default.CurrencyExchange,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            outlined = true,
            enabled = !topBarState.isRefreshingUsd,
            onClick = onRefreshUsdRate
        )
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
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum"
                ),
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
        userName = "Daniel Olc",
        userEmail = "daniel@hogar.cl",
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
        onSelectResumenMonth = {},
        onCopyPreviousBudget = {},
        onNavigateToRoute = {}
    )
}
