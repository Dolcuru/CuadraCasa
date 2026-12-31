package cl.cuadracasa.app.ui.theme

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.RecurringExpensePlanner
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.components.MainTopBarSection
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.expense.RecurringExpensesSheetContent
import cl.cuadracasa.app.ui.navigation.MainTopBarUiState
import cl.cuadracasa.app.ui.navigation.Routes
import cl.cuadracasa.app.ui.navigation.TopBarLiveMetrics
import cl.cuadracasa.app.ui.settings.AppearanceAndThemeCard
import java.time.LocalDate

/**
 * Proveedor de las 10 paletas oficiales de CuadraCasa para inspección visual en Compose Previews.
 */
internal class AppThemeOptionPreviewProvider : PreviewParameterProvider<AppThemeOption> {
    override val values: Sequence<AppThemeOption> = AppThemeOption.entries.asSequence()
}

@Preview(name = "Claro", uiMode = Configuration.UI_MODE_NIGHT_NO, widthDp = 380)
@Preview(name = "Oscuro", uiMode = Configuration.UI_MODE_NIGHT_YES, widthDp = 380)
internal annotation class CuadraCasaThemeModePreviews

@Preview(name = "Teléfono 360dp 1.0x", widthDp = 360, fontScale = 1.0f)
@Preview(name = "Teléfono 360dp 1.35x", widthDp = 360, fontScale = 1.35f)
@Preview(name = "Teléfono 360dp 2.0x", widthDp = 360, fontScale = 2.0f)
@Preview(name = "Zoom 320dp 2.0x", widthDp = 320, fontScale = 2.0f)
@Preview(name = "Tablet 840dp Claro", widthDp = 840, heightDp = 640, fontScale = 1.0f)
@Preview(
    name = "Tablet 840dp Oscuro",
    widthDp = 840,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
internal annotation class CuadraCasaResponsiveAndFontPreviews

@Composable
internal fun PreviewFinancialSnapshotCard(themeName: String, modifier: Modifier = Modifier) {
    val semantic = MaterialTheme.semanticColors
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = themeName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PreviewSemanticBadge(
                    label = "+$450.000",
                    container = semantic.positiveContainer,
                    content = semantic.onPositiveContainer,
                    modifier = Modifier.weight(1f)
                )
                PreviewSemanticBadge(
                    label = "85% uso",
                    container = semantic.warningContainer,
                    content = semantic.onWarningContainer,
                    modifier = Modifier.weight(1f)
                )
                PreviewSemanticBadge(
                    label = "-$84.990",
                    container = semantic.negativeContainer,
                    content = semantic.onNegativeContainer,
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MovimientoCard(
                movimiento = samplePreviewMovimiento(),
                payerDisplayName = "Ana",
                isPending = true,
                onDuplicateClick = {},
                onEditClick = {},
                onDeleteClick = {}
            )
        }
    }
}

@Composable
private fun PreviewSemanticBadge(
    label: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = container,
        contentColor = content,
        tonalElevation = 0.dp
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

internal fun samplePreviewMovimiento(): Movimiento = Movimiento(
    idUuid = "preview-matrix-1",
    fecha = "2026-12-15",
    mesAnio = "2026-12",
    pagadoPor = "ana@hogar.cl",
    categoria = "Supermercado",
    descripcion = "Jumbo Bilbao compras de la semana",
    moneda = Moneda.CLP,
    montoOriginal = 84_990.0,
    tipoCambio = 1.0,
    montoClp = 84_990L,
    modoReparto = ModoReparto.IGUALES,
    detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
    registradoPor = "ana@hogar.cl",
    tipoMovimiento = TipoMovimiento.GASTO
)

@CuadraCasaThemeModePreviews
@Composable
internal fun AllTenPalettesMatrixPreview(
    @PreviewParameter(AppThemeOptionPreviewProvider::class) option: AppThemeOption
) {
    CuadraCasaTheme(themeOption = option, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            PreviewFinancialSnapshotCard(
                themeName = option.displayName,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@CuadraCasaResponsiveAndFontPreviews
@Composable
internal fun TopBarAndCardResponsivePreview() {
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AdaptiveContentContainer {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    MainTopBarSection(
                        currentRoute = Routes.TAB_RESUMEN,
                        spreadsheetId = "sheet-preview",
                        syncStatus = SyncStatus.INACTIVO,
                        pendingCount = 2,
                        topBarState = MainTopBarUiState(
                            metrics = TopBarLiveMetrics(
                                currentMonthLabel = "Diciembre 2026",
                                monthlyExpenseClp = 420_000L,
                                userNetBalanceClp = 35_000L,
                                canCopyPreviousBudget = true
                            ),
                            usdRate = 965.0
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
                    PreviewFinancialSnapshotCard(
                        themeName = "Resumen adaptado",
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }
}

@CuadraCasaResponsiveAndFontPreviews
@Composable
internal fun AppearanceAndRecurringMatrixPreview() {
    val summary = remember {
        RecurringExpensePlanner.evaluateForMonth(
            listOf(
                RecurringExpenseEntity(
                    id = "prev-1",
                    spreadsheetId = "s-prev",
                    descripcion = "Arriendo",
                    categoria = "Arriendo/Dividendo",
                    montoOriginal = 550_000.0,
                    dayOfMonth = 5,
                    modoReparto = ModoReparto.IGUALES.sheetValue
                )
            ),
            LocalDate.of(2026, 12, 10)
        )
    }
    CuadraCasaTheme(themeOption = AppThemeOption.PACIFIC_OCEAN, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AdaptiveContentContainer {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppearanceAndThemeCard(
                        themeMode = ThemeMode.LIGHT,
                        selectedTheme = AppThemeOption.PACIFIC_OCEAN,
                        onThemeModeSelected = {},
                        onThemeSelected = {}
                    )
                    RecurringExpensesSheetContent(
                        summary = summary,
                        expenseCategories = listOf("Arriendo/Dividendo"),
                        integrantes = listOf(Integrante("ana@hogar.cl", "Ana")),
                        defaultPayerEmail = "ana@hogar.cl",
                        onSave = {},
                        onToggleActive = { _, _ -> },
                        onDelete = {},
                        onRegisterNow = {},
                        onRegisterAllDue = {},
                        onEditAndPrefill = {},
                        onSkipMonth = {},
                        onDismiss = {}
                    )
                }
            }
        }
    }
}
