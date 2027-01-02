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
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.BillSplitCalculator
import cl.cuadracasa.app.domain.logic.LiquidacionCalculator
import cl.cuadracasa.app.domain.logic.RecurringExpensePlanner
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.statements.ParsedStatementMovement
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitParticipant
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.balances.SaldosMovimientosContent
import cl.cuadracasa.app.ui.balances.SaldosMovimientosUiState
import cl.cuadracasa.app.ui.budget.PresupuestoContent
import cl.cuadracasa.app.ui.budget.PresupuestoUiState
import cl.cuadracasa.app.ui.components.MainTopBarSection
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.data.DailyMovimientoEntry
import cl.cuadracasa.app.ui.data.DailyMovimientosGroup
import cl.cuadracasa.app.ui.data.DatosContentList
import cl.cuadracasa.app.ui.data.DatosUiState
import cl.cuadracasa.app.ui.expense.NuevoGastoContent
import cl.cuadracasa.app.ui.expense.NuevoGastoUiState
import cl.cuadracasa.app.ui.expense.RecurringExpensesSheetContent
import cl.cuadracasa.app.ui.imports.ImportarCartolaContent
import cl.cuadracasa.app.ui.imports.ImportarCartolaUiState
import cl.cuadracasa.app.ui.navigation.MainTopBarUiState
import cl.cuadracasa.app.ui.navigation.Routes
import cl.cuadracasa.app.ui.navigation.TopBarLiveMetrics
import cl.cuadracasa.app.ui.settings.AppearanceAndThemeCard
import cl.cuadracasa.app.ui.split.DividirCuentaContent
import cl.cuadracasa.app.ui.split.DividirCuentaStep
import cl.cuadracasa.app.ui.split.DividirCuentaUiState
import cl.cuadracasa.app.ui.summary.ResumenContent
import cl.cuadracasa.app.ui.summary.ResumenUiState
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

@Preview(name = "Teléfono", device = Devices.PHONE)
@Preview(name = "Plegable", device = Devices.FOLDABLE)
@Preview(name = "Tablet", device = Devices.TABLET)
@Preview(name = "Escritorio", device = Devices.DESKTOP)
internal annotation class FormFactorPreviews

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
internal fun AppearanceThemeCardMatrixPreview() {
    CuadraCasaTheme(themeOption = AppThemeOption.PACIFIC_OCEAN, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AdaptiveContentContainer {
                AppearanceAndThemeCard(
                    themeMode = ThemeMode.LIGHT,
                    selectedTheme = AppThemeOption.PACIFIC_OCEAN,
                    onThemeModeSelected = {},
                    onThemeSelected = {},
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@CuadraCasaResponsiveAndFontPreviews
@Composable
internal fun RecurringExpensesSheetMatrixPreview() {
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

private fun sampleFormFactorMembers(): List<Integrante> = listOf(
    Integrante("ana@hogar.cl", "Ana"),
    Integrante("beto@hogar.cl", "Beto")
)

private fun sampleFormFactorMovimientos(): List<Movimiento> = listOf(
    samplePreviewMovimiento(),
    Movimiento(
        idUuid = "preview-matrix-2",
        fecha = "2026-12-12",
        mesAnio = "2026-12",
        pagadoPor = "beto@hogar.cl",
        categoria = "Cuentas y Servicios",
        descripcion = "Cuenta luz Enel",
        moneda = Moneda.CLP,
        montoOriginal = 42_500.0,
        tipoCambio = 1.0,
        montoClp = 42_500L,
        modoReparto = ModoReparto.IGUALES,
        detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
        registradoPor = "beto@hogar.cl",
        tipoMovimiento = TipoMovimiento.GASTO
    ),
    Movimiento(
        idUuid = "preview-matrix-3",
        fecha = "2026-12-01",
        mesAnio = "2026-12",
        pagadoPor = "ana@hogar.cl",
        categoria = "Sueldo",
        descripcion = "Sueldo mensual",
        moneda = Moneda.CLP,
        montoOriginal = 1_450_000.0,
        tipoCambio = 1.0,
        montoClp = 1_450_000L,
        modoReparto = ModoReparto.PERSONAL,
        detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
        registradoPor = "ana@hogar.cl",
        tipoMovimiento = TipoMovimiento.INGRESO
    )
)

private fun sampleFormFactorPresupuesto(): List<PresupuestoItem> = listOf(
    PresupuestoItem(
        rowNumber = 2,
        categoria = "Supermercado",
        presupuestoMensualClp = 350_000L,
        mesReferencia = "2026-12",
        gastadoMesClp = 245_000L,
        disponibleClp = 105_000L,
        porcentajeUso = 70.0,
        updatedAt = "2026-12-15T12:00:00Z"
    ),
    PresupuestoItem(
        rowNumber = 3,
        categoria = "Cuentas y Servicios",
        presupuestoMensualClp = 180_000L,
        mesReferencia = "2026-12",
        gastadoMesClp = 152_000L,
        disponibleClp = 28_000L,
        porcentajeUso = 84.4,
        updatedAt = "2026-12-15T12:00:00Z"
    )
)

@FormFactorPreviews
@Composable
internal fun ResumenFormFactorPreview() {
    val members = remember { sampleFormFactorMembers() }
    val movs = remember { sampleFormFactorMovimientos() }
    val budget = remember { sampleFormFactorPresupuesto() }
    val data = remember {
        ResumenCalculator.calcular(
            movimientos = movs,
            presupuestoMesActual = budget,
            integrantes = members
        )
    }
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ResumenContent(
                uiState = ResumenUiState(
                    hasLoadedOnce = true,
                    data = data,
                    selectedMonth = "2026-12"
                )
            )
        }
    }
}

@FormFactorPreviews
@Composable
internal fun PresupuestoFormFactorPreview() {
    val items = remember { sampleFormFactorPresupuesto() }
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            PresupuestoContent(
                uiState = PresupuestoUiState(
                    currentMonth = "2026-12",
                    selectedMonth = "2026-12",
                    itemsByMonth = mapOf("2026-12" to items),
                    items = items
                ),
                selectedMonthLabel = "Diciembre 2026"
            )
        }
    }
}

@FormFactorPreviews
@Composable
internal fun SaldosFormFactorPreview() {
    val members = remember { sampleFormFactorMembers() }
    val movs = remember { sampleFormFactorMovimientos() }
    val liquidacion = remember { LiquidacionCalculator.calcular(members, movs) }
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            SaldosMovimientosContent(
                uiState = SaldosMovimientosUiState(
                    liquidacion = liquidacion,
                    movimientos = movs,
                    memberNamesByEmail = mapOf(
                        "ana@hogar.cl" to "Ana",
                        "beto@hogar.cl" to "Beto"
                    ),
                    activeMembersCount = 2,
                    filteredMovimientos = movs,
                    filteredMovimientoKeys = movs.map { it.idUuid },
                    actionableTransfers = liquidacion.transferencias
                )
            )
        }
    }
}

@FormFactorPreviews
@Composable
internal fun RegistrarFormFactorPreview() {
    val members = remember { sampleFormFactorMembers() }
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            NuevoGastoContent(
                uiState = NuevoGastoUiState(
                    fechaIso = "2026-12-15",
                    integrantes = members,
                    pagadoPorEmail = "ana@hogar.cl",
                    categoria = "Supermercado",
                    descripcion = "Jumbo compras",
                    montoInput = "45990",
                    modoReparto = ModoReparto.IGUALES,
                    userEmail = "ana@hogar.cl",
                    userName = "Ana"
                )
            )
        }
    }
}

@FormFactorPreviews
@Composable
internal fun DatosFormFactorPreview() {
    val members = remember { sampleFormFactorMembers() }
    val movs = remember { sampleFormFactorMovimientos() }
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            DatosContentList(
                uiState = DatosUiState(
                    hasLoadedOnce = true,
                    syncedMovimientos = movs,
                    integrantes = members,
                    memberNamesByEmail = mapOf(
                        "ana@hogar.cl" to "Ana",
                        "beto@hogar.cl" to "Beto"
                    ),
                    availableYears = listOf(2026),
                    availableMonths = listOf("2026-12"),
                    filteredSynced = movs,
                    filteredSyncedKeys = movs.map { it.idUuid },
                    groupedSyncedByDay = listOf(
                        DailyMovimientosGroup(
                            fechaIso = "2026-12-15",
                            label = "15 dic",
                            gastosClp = 127_490L,
                            ingresosClp = 1_450_000L,
                            transferenciasClp = 0L,
                            entries = movs.map { DailyMovimientoEntry(it.idUuid, it) }
                        )
                    ),
                    filteredCount = movs.size,
                    filteredGastosClp = 127_490L,
                    filteredIngresosClp = 1_450_000L
                )
            )
        }
    }
}

@FormFactorPreviews
@Composable
internal fun DividirCuentaFormFactorPreview() {
    val draft = remember {
        BillSplitDraft(
            titulo = "Cena con amigos",
            fechaIso = "2026-12-15",
            mode = BillSplitMode.POR_ITEM,
            items = listOf(
                BillSplitItem(
                    id = "item-1",
                    nombre = "Pizza napolitana",
                    precioTotalClp = 18_000L,
                    asignadosIds = setOf("p1", "p2")
                ),
                BillSplitItem(
                    id = "item-2",
                    nombre = "Bebidas",
                    precioTotalClp = 6_000L,
                    asignadosIds = setOf("p1", "p2")
                )
            ),
            participants = listOf(
                BillSplitParticipant(id = "p1", nombre = "Ana", householdEmail = "ana@hogar.cl"),
                BillSplitParticipant(id = "p2", nombre = "Beto", householdEmail = "beto@hogar.cl")
            ),
            payerId = "p1",
            tipPercent = 10
        )
    }
    val calc = remember(draft) { BillSplitCalculator.calculate(draft) }
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            DividirCuentaContent(
                uiState = DividirCuentaUiState(
                    currentStep = DividirCuentaStep.BOLETA,
                    draft = draft,
                    calculation = calc,
                    householdMembers = sampleFormFactorMembers(),
                    currentUserEmail = "ana@hogar.cl",
                    currentUserName = "Ana"
                ),
                onSelectStep = {},
                onStartNew = {},
                onOpenHistory = {},
                onOpenReceiptScanner = {},
                onDismissScanBadge = {},
                onTitleChanged = {},
                onOpenDatePicker = {},
                onModeSelected = {},
                onManualTotalChanged = {},
                onOpenAddItem = {},
                onEditItem = {},
                onDeleteItem = {},
                onSplitItemIntoUnits = {},
                onAddScannedDiff = {},
                onDismissScannedDiff = {},
                onTipPresetSelected = {},
                onCustomTipChanged = {},
                onAdjustmentTypeSelected = {},
                onAdjustmentAmountChanged = {},
                onExtraDistributionSelected = {},
                onAddParticipant = {},
                onToggleHouseholdMember = {},
                onRemoveParticipant = {},
                onSelectPayer = {},
                onToggleItemAssignee = { _, _ -> },
                onToggleItemAssignAll = {},
                onAssignRemainingToAll = {},
                onTogglePaid = {},
                onIncludeItemsChanged = {},
                onAttachReceiptImageChanged = {},
                onIncludeTransferChanged = {},
                onTransferInfoChanged = {},
                onShare = {},
                onCopy = {},
                onLoadInRegistrar = {}
            )
        }
    }
}

@FormFactorPreviews
@Composable
internal fun ImportarCartolaFormFactorPreview() {
    val members = remember { sampleFormFactorMembers() }
    val sampleItems = remember {
        listOf(
            ParsedStatementMovement(
                idUuid = "imp-1",
                fechaIso = "2026-12-15",
                descripcion = "SUPERMERCADO JUMBO BILBAO",
                montoClp = 45_990L,
                tipoMovimiento = TipoMovimiento.GASTO,
                categoria = "Supermercado",
                sourceLabel = "Banco Itaú TC",
                sourceFileName = "cartola_diciembre.pdf"
            ),
            ParsedStatementMovement(
                idUuid = "imp-2",
                fechaIso = "2026-12-14",
                descripcion = "TRANSFERENCIA SUELDO",
                montoClp = 1_450_000L,
                tipoMovimiento = TipoMovimiento.INGRESO,
                categoria = "Sueldo",
                sourceLabel = "Banco BCI CC",
                sourceFileName = "cartola_diciembre.pdf"
            )
        )
    }
    CuadraCasaTheme(themeOption = AppThemeOption.FINTECH_NEOBANK, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ImportarCartolaContent(
                uiState = ImportarCartolaUiState(
                    activeHouseName = "Casa Central",
                    integrantes = members,
                    selectedPayerEmail = "ana@hogar.cl",
                    loadedFileNames = listOf("cartola_diciembre.pdf"),
                    detectedSourcesSummary = "Banco Itaú TC · Banco BCI CC",
                    items = sampleItems
                )
            )
        }
    }
}
