package cl.cuadracasa.app.ui.budget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.BudgetMonthPace
import cl.cuadracasa.app.domain.logic.BudgetPaceCalculator
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.domain.model.PresupuestoSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField
import cl.cuadracasa.app.ui.components.CenteredLoadingState
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberHeroAmountTextStyle
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

@Composable
fun PresupuestoScreen(
    onShowSnackbar: (String) -> Unit,
    onCategoryClick: (category: String, month: String) -> Unit = { _, _ -> },
    copyPreviousMonthEvents: Flow<Unit> = emptyFlow(),
    sectionLayout: SectionLayout<PresupuestoSection> = SectionLayout(PresupuestoSection.entries),
    viewModel: PresupuestoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val isExpanded = rememberIsExpandedWidth()
    var editingItemRowNumber by rememberSaveable { mutableStateOf<Int?>(null) }
    val editingItem = editingItemRowNumber?.let { row ->
        uiState.items.firstOrNull { it.rowNumber == row }
    }

    LaunchedEffect(viewModel, copyPreviousMonthEvents) {
        viewModel.loadOrInitializeCurrentMonth(force = false)
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
        launch {
            copyPreviousMonthEvents.collect {
                viewModel.requestCopyPreviousMonth()
            }
        }
    }

    val currentMonthLabel = remember(uiState.currentMonth) {
        ResumenCalculator.formatMonthLabel(uiState.currentMonth)
    }
    val selectedMonthLabel = remember(uiState.selectedMonth) {
        ResumenCalculator.formatMonthLabel(uiState.selectedMonth)
    }

    // Diálogo para copiar presupuesto del mes anterior al cambiar de mes
    if (uiState.showCopyPreviousMonthDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissCopyPreviousMonthDialog,
            title = {
                Text(stringResource(R.string.budget_copy_dialog_title, currentMonthLabel))
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.budget_copy_dialog_message, currentMonthLabel))
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmCopyPreviousMonth) {
                    Text(stringResource(R.string.budget_copy_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCopyPreviousMonthDialog) {
                    Text(stringResource(R.string.budget_copy_dialog_dismiss))
                }
            }
        )
    }

    // Diálogo de conflicto por Updated_At remoto más reciente
    uiState.conflictState?.let { conflict ->
        AlertDialog(
            onDismissRequest = viewModel::dismissConflictDialog,
            title = { Text(stringResource(R.string.budget_conflict_dialog_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(
                            R.string.budget_conflict_dialog_message,
                            conflict.item.categoria
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::overwriteConflictedRowOnServer) {
                    Text(stringResource(R.string.budget_conflict_overwrite))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::reloadConflictedRowFromServer) {
                    Text(stringResource(R.string.budget_conflict_reload))
                }
            }
        )
    }

    // Diálogo de edición de monto
    editingItem?.let { item ->
        var amountText by rememberSaveable(item.rowNumber) {
            mutableStateOf(item.presupuestoMensualClp.toString())
        }
        val parsed = amountText.trim().toLongOrNull()

        AlertDialog(
            onDismissRequest = { editingItemRowNumber = null },
            title = { Text(stringResource(R.string.budget_edit_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(item.categoria, style = MaterialTheme.typography.titleMedium)
                    AmountOutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = stringResource(R.string.budget_edit_dialog_label),
                        formatClp = true,
                        inputFilter = { raw -> raw.filter { ch -> ch.isDigit() }.take(12) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsed != null && parsed >= 0L,
                    onClick = {
                        if (parsed != null) {
                            viewModel.saveBudgetAmount(item, parsed)
                            editingItemRowNumber = null
                        }
                    }
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingItemRowNumber = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    val isInitialLoading = uiState.isLoading && uiState.items.isEmpty()

    PullToRefreshBox(
        isRefreshing = uiState.isLoading && !isInitialLoading,
        onRefresh = { viewModel.loadOrInitializeCurrentMonth() },
        modifier = Modifier.fillMaxSize()
    ) {
        if (isInitialLoading) {
            CenteredLoadingState(
                message = stringResource(R.string.budget_loading_month, selectedMonthLabel)
            )
        } else {
            PresupuestoContent(
                uiState = uiState,
                selectedMonthLabel = selectedMonthLabel,
                isExpanded = isExpanded,
                sectionLayout = sectionLayout,
                onPreviousMonth = viewModel::selectPreviousMonth,
                onNextMonth = viewModel::selectNextMonth,
                onCategoryClick = onCategoryClick,
                onEditItem = { editingItemRowNumber = it.rowNumber }
            )
        }
    }
}

@Composable
internal fun PresupuestoContent(
    uiState: PresupuestoUiState,
    selectedMonthLabel: String,
    isExpanded: Boolean = rememberIsExpandedWidth(),
    sectionLayout: SectionLayout<PresupuestoSection> = SectionLayout(PresupuestoSection.entries),
    onPreviousMonth: () -> Unit = {},
    onNextMonth: () -> Unit = {},
    onCategoryClick: (category: String, month: String) -> Unit = { _, _ -> },
    onEditItem: (PresupuestoItem) -> Unit = {}
) {
    val visibleSections = sectionLayout.visibleSections
    if (isExpanded && visibleSections.size == 2) {
        PresupuestoExpandedColumns(
            uiState = uiState,
            selectedMonthLabel = selectedMonthLabel,
            categoriesFirst = visibleSections.first() == PresupuestoSection.CATEGORIAS,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth,
            onCategoryClick = onCategoryClick,
            onEditItem = onEditItem
        )
    } else {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            val bottomNavInset = LocalBottomNavigationInsetPadding.current
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp + bottomNavInset
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                presupuestoHeaderItems(
                    uiState = uiState,
                    selectedMonthLabel = selectedMonthLabel,
                    onPreviousMonth = onPreviousMonth,
                    onNextMonth = onNextMonth
                )
                visibleSections.forEach { section ->
                    when (section) {
                        PresupuestoSection.RESUMEN_MES -> presupuestoSummaryCardItem(
                            uiState = uiState,
                            selectedMonthLabel = selectedMonthLabel
                        )

                        PresupuestoSection.CATEGORIAS -> presupuestoCategoryItems(
                            uiState = uiState,
                            selectedMonthLabel = selectedMonthLabel,
                            onCategoryClick = onCategoryClick,
                            onEditItem = onEditItem
                        )
                    }
                }
                item(key = "presupuesto_bottom_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun PresupuestoExpandedColumns(
    uiState: PresupuestoUiState,
    selectedMonthLabel: String,
    categoriesFirst: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onCategoryClick: (category: String, month: String) -> Unit,
    onEditItem: (PresupuestoItem) -> Unit
) {
    AdaptiveContentContainer(maxWidth = 1200.dp) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val bottomNavInset = LocalBottomNavigationInsetPadding.current
            val paneContentPadding = PaddingValues(
                top = 16.dp,
                bottom = 16.dp + bottomNavInset
            )
            if (categoriesFirst) {
                LazyColumn(
                    modifier = Modifier.weight(0.58f),
                    contentPadding = paneContentPadding,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    presupuestoHeaderItems(
                        uiState = uiState,
                        selectedMonthLabel = selectedMonthLabel,
                        onPreviousMonth = onPreviousMonth,
                        onNextMonth = onNextMonth
                    )
                    presupuestoCategoryItems(
                        uiState = uiState,
                        selectedMonthLabel = selectedMonthLabel,
                        onCategoryClick = onCategoryClick,
                        onEditItem = onEditItem
                    )
                    item(key = "presupuesto_left_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(0.42f),
                    contentPadding = paneContentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    presupuestoSummaryCardItem(
                        uiState = uiState,
                        selectedMonthLabel = selectedMonthLabel
                    )
                    item(key = "presupuesto_right_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(0.42f),
                    contentPadding = paneContentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    presupuestoHeaderItems(
                        uiState = uiState,
                        selectedMonthLabel = selectedMonthLabel,
                        onPreviousMonth = onPreviousMonth,
                        onNextMonth = onNextMonth
                    )
                    presupuestoSummaryCardItem(
                        uiState = uiState,
                        selectedMonthLabel = selectedMonthLabel
                    )
                    item(key = "presupuesto_left_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(0.58f),
                    contentPadding = paneContentPadding,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    presupuestoCategoryItems(
                        uiState = uiState,
                        selectedMonthLabel = selectedMonthLabel,
                        onCategoryClick = onCategoryClick,
                        onEditItem = onEditItem
                    )
                    item(key = "presupuesto_right_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

private fun LazyListScope.presupuestoHeaderItems(
    uiState: PresupuestoUiState,
    selectedMonthLabel: String,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    item(key = "presupuesto_header", contentType = "header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.top_bar_title_presupuesto),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = selectedMonthLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (uiState.availableMonths.size > 1) {
                val prevMonthLabel = stringResource(R.string.budget_prev_month_a11y)
                val nextMonthLabel = stringResource(R.string.budget_next_month_a11y)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlainTooltipBox(tooltip = prevMonthLabel) {
                        IconButton(
                            onClick = onPreviousMonth,
                            enabled = uiState.canGoPreviousMonth
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = prevMonthLabel
                            )
                        }
                    }
                    PlainTooltipBox(tooltip = nextMonthLabel) {
                        IconButton(
                            onClick = onNextMonth,
                            enabled = uiState.canGoNextMonth
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = nextMonthLabel
                            )
                        }
                    }
                }
            }
        }
    }

    uiState.errorMessage?.let { error ->
        item(key = "presupuesto_error", contentType = "error_banner") {
            ErrorBannerCard(message = error)
        }
    }
}

private fun LazyListScope.presupuestoSummaryCardItem(
    uiState: PresupuestoUiState,
    selectedMonthLabel: String
) {
    item(key = "presupuesto_summary_card", contentType = "summary_card") {
        PresupuestoSummaryCard(
            uiState = uiState,
            selectedMonthLabel = selectedMonthLabel
        )
    }
}

@Composable
private fun PresupuestoSummaryCard(uiState: PresupuestoUiState, selectedMonthLabel: String) {
    val totalProgress = if (uiState.totalPresupuestado > 0L) {
        (uiState.totalGastado.toFloat() / uiState.totalPresupuestado.toFloat())
            .coerceIn(0f, 1f)
    } else {
        0f
    }
    val totalPercent = computeBudgetUsagePercent(
        spent = uiState.totalGastado,
        budgeted = uiState.totalPresupuestado
    )
    val semanticColors = MaterialTheme.semanticColors
    val isOverBudget = uiState.totalPresupuestado > 0L && uiState.totalDisponible < 0L
    val heroContainerColor = if (isOverBudget) {
        semanticColors.negativeContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val heroContentColor = if (isOverBudget) {
        semanticColors.onNegativeContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val heroProgressColor = when {
        isOverBudget -> semanticColors.negative
        totalPercent >= 80 -> semanticColors.warning
        else -> MaterialTheme.colorScheme.primary
    }
    val totalUsageA11y = stringResource(R.string.budget_total_usage_a11y, totalPercent)

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = heroContainerColor,
            contentColor = heroContentColor
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PresupuestoSummaryHeaderRow(
                isOverBudget = isOverBudget,
                isViewingCurrentMonth = uiState.isViewingCurrentMonth,
                selectedMonthLabel = selectedMonthLabel,
                hasBudget = uiState.totalPresupuestado > 0L,
                totalPercent = totalPercent
            )
            Text(
                text = ValidationUtils.formatClp(
                    if (isOverBudget) abs(uiState.totalDisponible) else uiState.totalDisponible
                ),
                style = rememberHeroAmountTextStyle(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            uiState.monthPace?.let { pace ->
                Text(
                    text = stringResource(
                        R.string.budget_month_pace,
                        pace.dayOfMonth,
                        pace.daysInMonth,
                        pace.elapsedPercent
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = heroContentColor
                )
            }
            if (uiState.totalPresupuestado > 0L) {
                LinearProgressIndicator(
                    progress = { totalProgress },
                    color = heroProgressColor,
                    trackColor = heroContentColor.copy(alpha = 0.2f),
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .semantics {
                            contentDescription = totalUsageA11y
                        }
                )
            }
            PresupuestoSummaryTotals(
                totalPresupuestado = uiState.totalPresupuestado,
                totalGastado = uiState.totalGastado
            )
        }
    }
}

private fun computeBudgetUsagePercent(spent: Long, budgeted: Long): Int {
    if (budgeted <= 0L) return 0
    val ratio = spent.toDouble() / budgeted.toDouble()
    return (ratio * 100.0).takeIf { it.isFinite() }
        ?.coerceIn(0.0, 9999.0)
        ?.roundToInt() ?: 0
}

@Composable
private fun PresupuestoSummaryHeaderRow(
    isOverBudget: Boolean,
    isViewingCurrentMonth: Boolean,
    selectedMonthLabel: String,
    hasBudget: Boolean,
    totalPercent: Int
) {
    val labelText = when {
        isOverBudget && isViewingCurrentMonth ->
            stringResource(R.string.budget_over_this_month)

        isOverBudget ->
            stringResource(R.string.budget_over_month, selectedMonthLabel)

        isViewingCurrentMonth ->
            stringResource(R.string.budget_available_this_month)

        else ->
            stringResource(R.string.budget_available_month, selectedMonthLabel)
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = labelText, style = MaterialTheme.typography.labelLarge)
        if (hasBudget) {
            Text(
                text = stringResource(R.string.budget_percent_used, totalPercent),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun PresupuestoSummaryTotals(totalPresupuestado: Long, totalGastado: Long) {
    val stackTotals = rememberShouldStackCompact(fontScaleThreshold = 1.25f)
    if (stackTotals) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column {
                Text(
                    stringResource(R.string.budget_budgeted_label),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    ValidationUtils.formatClp(totalPresupuestado),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Column {
                Text(
                    stringResource(R.string.budget_spent_label),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    ValidationUtils.formatClp(totalGastado),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.budget_budgeted_label),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    ValidationUtils.formatClp(totalPresupuestado),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    stringResource(R.string.budget_spent_label),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    ValidationUtils.formatClp(totalGastado),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun LazyListScope.presupuestoCategoryItems(
    uiState: PresupuestoUiState,
    selectedMonthLabel: String,
    onCategoryClick: (category: String, month: String) -> Unit,
    onEditItem: (PresupuestoItem) -> Unit
) {
    if (uiState.items.isEmpty() && !uiState.isLoading) {
        item(key = "empty_presupuesto", contentType = "empty_state") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = CuadraCasaIcons.PieChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = stringResource(R.string.budget_empty_month, selectedMonthLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    } else {
        items(
            items = uiState.items,
            key = { it.rowNumber },
            contentType = { "presupuesto_card" }
        ) { item ->
            PresupuestoCategoryCard(
                item = item,
                monthPace = uiState.monthPace,
                isSaving = uiState.isSavingRow == item.rowNumber,
                editEnabled = uiState.isSavingRow == null && !uiState.isLoading,
                onCardClick = { onCategoryClick(item.categoria, uiState.selectedMonth) },
                onEditClick = { onEditItem(item) }
            )
        }
    }
}

@Composable
private fun PresupuestoCategoryCard(
    item: PresupuestoItem,
    monthPace: BudgetMonthPace?,
    isSaving: Boolean,
    editEnabled: Boolean,
    onCardClick: () -> Unit,
    onEditClick: () -> Unit
) {
    val progress = item.porcentajeUso.toFloat().coerceIn(0f, 1f)
    val percentInt = (item.porcentajeUso * 100.0).takeIf { it.isFinite() }
        ?.coerceIn(0.0, 9999.0)
        ?.roundToInt() ?: 0
    val semanticColors = MaterialTheme.semanticColors
    val isOverBudget = item.presupuestoMensualClp > 0L &&
        item.gastadoMesClp > item.presupuestoMensualClp
    val isOverPace = !isOverBudget && BudgetPaceCalculator.isOverPace(
        spentClp = item.gastadoMesClp,
        budgetClp = item.presupuestoMensualClp,
        pace = monthPace
    )
    val progressColor = when {
        isOverBudget -> semanticColors.negative
        item.porcentajeUso >= 0.8 || isOverPace -> semanticColors.warning
        else -> semanticColors.positive
    }
    val cardClickLabel = stringResource(R.string.resumen_category_click_a11y, item.categoria)
    val savingCategoryA11y = stringResource(R.string.budget_saving_category_a11y, item.categoria)
    val categoryUsageA11y = stringResource(
        R.string.budget_category_usage_a11y,
        item.categoria,
        percentInt
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = cardClickLabel,
                        onClick = onCardClick
                    )
                    .semantics(mergeDescendants = true) {}
                    .padding(end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.categoria,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isOverBudget) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = stringResource(R.string.demo_budget_status_exceeded),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else if (isOverPace) {
                        Surface(
                            color = MaterialTheme.semanticColors.warningContainer,
                            contentColor = MaterialTheme.semanticColors.onWarningContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = stringResource(R.string.demo_budget_status_over_pace),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                LinearProgressIndicator(
                    progress = { progress },
                    color = progressColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .semantics {
                            contentDescription = categoryUsageA11y
                        }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.demo_budget_spent_value,
                            ValidationUtils.formatClp(item.gastadoMesClp)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(
                            R.string.budget_category_amount_value,
                            ValidationUtils.formatClp(item.presupuestoMensualClp)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.resumen_budget_available,
                            ValidationUtils.formatClp(item.disponibleClp)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.disponibleClp < 0) {
                            semanticColors.negative
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.budget_percent_value, percentInt),
                            style = MaterialTheme.typography.labelLarge,
                            color = progressColor
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(14.dp)
                        .size(20.dp)
                        .semantics {
                            contentDescription = savingCategoryA11y
                        },
                    strokeWidth = 2.dp
                )
            } else {
                val editCategoryLabel = stringResource(
                    R.string.budget_edit_category_a11y,
                    item.categoria
                )
                PlainTooltipBox(tooltip = editCategoryLabel) {
                    IconButton(onClick = onEditClick, enabled = editEnabled) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = editCategoryLabel
                        )
                    }
                }
            }
        }
    }
}
