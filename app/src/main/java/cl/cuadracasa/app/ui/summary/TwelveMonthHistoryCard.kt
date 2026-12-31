package cl.cuadracasa.app.ui.summary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ResumenMensual
import cl.cuadracasa.app.ui.theme.rememberReducedMotionEnabled
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors

private val ChartGridFractions = floatArrayOf(0f, 0.5f, 1f)

@Composable
internal fun TwelveMonthHistoryCard(
    historial: List<ResumenMensual>,
    selectedYear: Int?,
    isWholeYear: Boolean,
    selectedMonth: String,
    selectedMonthDetail: ResumenMensual?,
    onSelectWholeYear: () -> Unit,
    onMonthSelected: (String) -> Unit,
    incomeLabel: String = stringResource(R.string.demo_mov_filter_incomes),
    expenseLabel: String = stringResource(R.string.demo_mov_filter_expenses)
) {
    val semanticColors = MaterialTheme.semanticColors
    val monthRowState = rememberLazyListState()
    val reducedMotion = rememberReducedMotionEnabled()

    LaunchedEffect(selectedMonth, isWholeYear, historial.size, selectedYear, reducedMotion) {
        val targetIdx = resolveSelectedChipIndex(
            historial = historial,
            selectedYear = selectedYear,
            isWholeYear = isWholeYear,
            selectedMonth = selectedMonth
        )
        if (targetIdx >= 0) {
            if (reducedMotion) {
                monthRowState.scrollToItem(targetIdx)
            } else {
                monthRowState.animateScrollToItem(targetIdx)
            }
        }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (selectedYear != null) {
                        stringResource(R.string.resumen_chart_year_title, selectedYear)
                    } else {
                        stringResource(R.string.resumen_last_12_months)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .semantics { heading() }
                )
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot(color = semanticColors.positive, label = incomeLabel)
                    LegendDot(color = semanticColors.negative, label = expenseLabel)
                }
            }

            if (historial.isNotEmpty()) {
                val maxValue = historial.maxOf {
                    maxOf(it.ingresosClp, it.gastosClp)
                }.coerceAtLeast(1L)

                if (historial.any { it.ingresosClp > 0L || it.gastosClp > 0L }) {
                    Text(
                        text = stringResource(
                            R.string.resumen_chart_max_scale,
                            ValidationUtils.formatClp(maxValue)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val chartDescription = buildHistoryChartDescription(
                    historialSize = historial.size,
                    selectedYear = selectedYear,
                    isWholeYear = isWholeYear,
                    selectedMonthDetail = selectedMonthDetail,
                    incomeLabel = incomeLabel,
                    expenseLabel = expenseLabel
                )

                PairedBarChartCanvas(
                    historial = historial,
                    maxValue = maxValue,
                    isWholeYear = isWholeYear,
                    selectedMonth = selectedMonth,
                    chartDescription = chartDescription,
                    onMonthSelected = onMonthSelected
                )

                MonthSelectorChipRow(
                    monthRowState = monthRowState,
                    historial = historial,
                    selectedYear = selectedYear,
                    isWholeYear = isWholeYear,
                    selectedMonth = selectedMonth,
                    incomeLabel = incomeLabel,
                    expenseLabel = expenseLabel,
                    onSelectWholeYear = onSelectWholeYear,
                    onMonthSelected = onMonthSelected
                )

                selectedMonthDetail?.let { detail ->
                    SelectedMonthDetailCard(
                        detail = detail,
                        incomeLabel = incomeLabel,
                        expenseLabel = expenseLabel
                    )
                }
            }
        }
    }
}

private fun resolveSelectedChipIndex(
    historial: List<ResumenMensual>,
    selectedYear: Int?,
    isWholeYear: Boolean,
    selectedMonth: String
): Int {
    if (isWholeYear) return 0
    val selectedIndex = historial.indexOfFirst { it.mesAnio == selectedMonth }
    if (selectedIndex < 0) return -1
    return if (selectedYear != null) selectedIndex + 1 else selectedIndex
}

@Composable
private fun buildHistoryChartDescription(
    historialSize: Int,
    selectedYear: Int?,
    isWholeYear: Boolean,
    selectedMonthDetail: ResumenMensual?,
    incomeLabel: String,
    expenseLabel: String
): String {
    val chartScope = selectedYear?.let {
        stringResource(R.string.resumen_chart_scope_year, it)
    } ?: stringResource(R.string.resumen_chart_scope_months, historialSize)
    val selectedLabelPrefix = stringResource(
        if (isWholeYear) {
            R.string.resumen_chart_selected_period
        } else {
            R.string.resumen_chart_selected_month
        }
    )
    return selectedMonthDetail?.let { detail ->
        stringResource(
            R.string.resumen_chart_a11y_with_detail,
            incomeLabel.lowercase(),
            expenseLabel.lowercase(),
            chartScope,
            selectedLabelPrefix,
            detail.fullLabel,
            ValidationUtils.formatClp(detail.ingresosClp),
            ValidationUtils.formatClp(detail.gastosClp),
            formatSignedClp(detail.balanceClp)
        )
    } ?: stringResource(
        R.string.resumen_chart_a11y_empty,
        incomeLabel.lowercase(),
        expenseLabel.lowercase(),
        chartScope
    )
}

@Composable
private fun PairedBarChartCanvas(
    historial: List<ResumenMensual>,
    maxValue: Long,
    isWholeYear: Boolean,
    selectedMonth: String,
    chartDescription: String,
    onMonthSelected: (String) -> Unit
) {
    val semanticColors = MaterialTheme.semanticColors
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val highlightColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val currentOnMonthSelected by rememberUpdatedState(onMonthSelected)

    // Gráfico de barras pareadas en Canvas nativo
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
            .semantics { contentDescription = chartDescription }
            .pointerInput(historial) {
                if (historial.isEmpty()) return@pointerInput
                detectTapGestures { offset ->
                    val slotWidth = size.width.toFloat() / historial.size
                    val tappedIndex = (offset.x / slotWidth)
                        .toInt()
                        .coerceIn(0, historial.lastIndex)
                    currentOnMonthSelected(historial[tappedIndex].mesAnio)
                }
            }
    ) {
        if (historial.isEmpty()) return@Canvas
        val chartHeight = size.height - 8.dp.toPx()
        val topPadding = 6.dp.toPx()
        val usableHeight = (chartHeight - topPadding).coerceAtLeast(1f)
        val slotWidth = size.width / historial.size

        ChartGridFractions.forEach { fraction ->
            val y = topPadding + usableHeight * (1f - fraction)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx()
            )
        }

        val cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        val innerPadding = (slotWidth * 0.14f).coerceAtLeast(2f)
        val barGap = (slotWidth * 0.08f).coerceAtLeast(1.5f)
        val barWidth = ((slotWidth - innerPadding * 2f - barGap) / 2f).coerceAtLeast(3f)
        val baselineY = topPadding + usableHeight
        val minBarHeightPx = 3.dp.toPx()

        for (index in historial.indices) {
            val month = historial[index]
            val slotLeft = index * slotWidth
            if (!isWholeYear && month.mesAnio == selectedMonth) {
                drawRoundRect(
                    color = highlightColor,
                    topLeft = Offset(slotLeft + 1.dp.toPx(), 0f),
                    size = Size(
                        (slotWidth - 2.dp.toPx()).coerceAtLeast(1f),
                        size.height
                    ),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }

            val incomeHeight = barHeightPx(
                amountClp = month.ingresosClp,
                maxValue = maxValue,
                usableHeight = usableHeight,
                minBarHeightPx = minBarHeightPx
            )
            val expenseHeight = barHeightPx(
                amountClp = month.gastosClp,
                maxValue = maxValue,
                usableHeight = usableHeight,
                minBarHeightPx = minBarHeightPx
            )

            if (incomeHeight > 0f) {
                drawRoundRect(
                    color = semanticColors.positive,
                    topLeft = Offset(slotLeft + innerPadding, baselineY - incomeHeight),
                    size = Size(barWidth, incomeHeight),
                    cornerRadius = cornerRadius
                )
            }
            if (expenseHeight > 0f) {
                drawRoundRect(
                    color = semanticColors.negative,
                    topLeft = Offset(
                        slotLeft + innerPadding + barWidth + barGap,
                        baselineY - expenseHeight
                    ),
                    size = Size(barWidth, expenseHeight),
                    cornerRadius = cornerRadius
                )
            }
        }
    }
}

private fun barHeightPx(
    amountClp: Long,
    maxValue: Long,
    usableHeight: Float,
    minBarHeightPx: Float
): Float = if (amountClp > 0L) {
    ((amountClp.toFloat() / maxValue.toFloat()) * usableHeight).coerceAtLeast(minBarHeightPx)
} else {
    0f
}

@Composable
private fun MonthSelectorChipRow(
    monthRowState: LazyListState,
    historial: List<ResumenMensual>,
    selectedYear: Int?,
    isWholeYear: Boolean,
    selectedMonth: String,
    incomeLabel: String,
    expenseLabel: String,
    onSelectWholeYear: () -> Unit,
    onMonthSelected: (String) -> Unit
) {
    // Selector accesible y desplazable de los 12 meses (y Todo <Año> si hay año activo)
    LazyRow(
        state = monthRowState,
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (selectedYear != null) {
            item(key = "whole_year_$selectedYear", contentType = "month_chip") {
                FilterChip(
                    selected = isWholeYear,
                    onClick = onSelectWholeYear,
                    label = {
                        Text(
                            text = stringResource(
                                R.string.resumen_chart_whole_year_chip,
                                selectedYear
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }
        }
        items(
            items = historial,
            key = { it.mesAnio },
            contentType = { "month_chip" }
        ) { month ->
            val isSelected = !isWholeYear && month.mesAnio == selectedMonth
            val chipDescription = stringResource(
                R.string.resumen_chart_month_chip_a11y,
                month.fullLabel,
                incomeLabel.lowercase(),
                ValidationUtils.formatClp(month.ingresosClp),
                expenseLabel.lowercase(),
                ValidationUtils.formatClp(month.gastosClp)
            )
            FilterChip(
                selected = isSelected,
                onClick = { onMonthSelected(month.mesAnio) },
                modifier = Modifier.semantics {
                    contentDescription = chipDescription
                },
                label = {
                    Text(
                        text = month.shortLabel,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            )
        }
    }
}

@Composable
private fun SelectedMonthDetailCard(
    detail: ResumenMensual,
    incomeLabel: String,
    expenseLabel: String
) {
    val semanticColors = MaterialTheme.semanticColors
    val stackMonthDetail = rememberShouldStackCompact(
        fontScaleThreshold = 1.2f,
        minWidthDp = 380.dp
    )
    val expenseColor = if (detail.gastosClp > 0L) {
        semanticColors.negative
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val balanceColor = when {
        detail.balanceClp > 0L -> semanticColors.positive
        detail.balanceClp < 0L -> semanticColors.negative
        else -> MaterialTheme.colorScheme.onSurface
    }
    val balanceLabel = stringResource(R.string.resumen_chart_balance_label)

    // Detalle tonal del mes seleccionado
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = detail.fullLabel,
                style = MaterialTheme.typography.labelLarge
            )
            if (stackMonthDetail) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MonthDetailRow(
                        label = incomeLabel,
                        value = ValidationUtils.formatClp(detail.ingresosClp),
                        valueColor = semanticColors.positive
                    )
                    MonthDetailRow(
                        label = expenseLabel,
                        value = ValidationUtils.formatClp(detail.gastosClp),
                        valueColor = expenseColor
                    )
                    MonthDetailRow(
                        label = balanceLabel,
                        value = formatSignedClp(detail.balanceClp),
                        valueColor = balanceColor,
                        bold = true
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MonthDetailColumn(
                        label = incomeLabel,
                        value = ValidationUtils.formatClp(detail.ingresosClp),
                        valueColor = semanticColors.positive,
                        modifier = Modifier.weight(1f)
                    )
                    MonthDetailColumn(
                        label = expenseLabel,
                        value = ValidationUtils.formatClp(detail.gastosClp),
                        valueColor = expenseColor,
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    )
                    MonthDetailColumn(
                        label = balanceLabel,
                        value = formatSignedClp(detail.balanceClp),
                        valueColor = balanceColor,
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End,
                        bold = true
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthDetailColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    bold: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = horizontalAlignment
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = valueColor
        )
    }
}

@Composable
private fun MonthDetailRow(label: String, value: String, valueColor: Color, bold: Boolean = false) {
    val stackValue = LocalDensity.current.fontScale >= 1.6f
    if (stackValue) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
                color = valueColor
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
                color = valueColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal fun formatSignedClp(amount: Long): String = when {
    amount > 0L -> "+${ValidationUtils.formatClp(amount)}"
    else -> ValidationUtils.formatClp(amount)
}
