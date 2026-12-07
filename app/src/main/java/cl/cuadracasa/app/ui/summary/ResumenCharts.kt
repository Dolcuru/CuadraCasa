package cl.cuadracasa.app.ui.summary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.AporteIntegranteResumen
import cl.cuadracasa.app.domain.logic.CategoriaGastoResumen
import cl.cuadracasa.app.domain.logic.ResumenFamiliarData
import cl.cuadracasa.app.domain.logic.ResumenMensual
import cl.cuadracasa.app.ui.theme.rememberReducedMotionEnabled
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.abs

private val ChartGridFractions = floatArrayOf(0f, 0.5f, 1f)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TwelveMonthHistoryCard(
    historial: List<ResumenMensual>,
    selectedYear: Int?,
    isWholeYear: Boolean,
    selectedMonth: String,
    selectedMonthDetail: ResumenMensual?,
    onSelectWholeYear: () -> Unit,
    onMonthSelected: (String) -> Unit,
    incomeLabel: String = "Ingresos",
    expenseLabel: String = "Gastos"
) {
    val semanticColors = MaterialTheme.semanticColors
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val highlightColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val monthRowState = rememberLazyListState()
    val reducedMotion = rememberReducedMotionEnabled()

    LaunchedEffect(selectedMonth, isWholeYear, historial, reducedMotion) {
        val targetIdx = if (isWholeYear) {
            0
        } else {
            val selectedIndex = historial.indexOfFirst { it.mesAnio == selectedMonth }
            if (selectedIndex >= 0) {
                if (selectedYear != null) selectedIndex + 1 else selectedIndex
            } else {
                -1
            }
        }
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
                    text = if (selectedYear != null) "Año $selectedYear" else "Últimos 12 meses",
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
                        text = "Escala máx.: ${ValidationUtils.formatClp(maxValue)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val chartScope = selectedYear?.let { "del año $it" }
                    ?: "de los últimos ${historial.size} meses"
                val selectedLabelPrefix = if (isWholeYear) {
                    "Período seleccionado"
                } else {
                    "Mes seleccionado"
                }
                val chartDescription = selectedMonthDetail?.let { detail ->
                    "Gráfico de ${incomeLabel.lowercase()} y ${expenseLabel.lowercase()} " +
                        "$chartScope. $selectedLabelPrefix: ${detail.fullLabel}, " +
                        "${incomeLabel.lowercase()} " +
                        "${ValidationUtils.formatClp(detail.ingresosClp)}, " +
                        "${expenseLabel.lowercase()} " +
                        "${ValidationUtils.formatClp(detail.gastosClp)}, balance " +
                        "${formatSignedClp(detail.balanceClp)}. " +
                        "Usa los botones debajo para cambiar la selección."
                } ?: (
                    "Gráfico de ${incomeLabel.lowercase()} y ${expenseLabel.lowercase()} " +
                        "$chartScope."
                    )

                // Gráfico de barras pareadas en Canvas nativo
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .semantics { contentDescription = chartDescription }
                        .pointerInput(historial) {
                            detectTapGestures { offset ->
                                val slotWidth = size.width.toFloat() / historial.size
                                val tappedIndex = (offset.x / slotWidth)
                                    .toInt()
                                    .coerceIn(0, historial.lastIndex)
                                onMonthSelected(historial[tappedIndex].mesAnio)
                            }
                        }
                ) {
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

                    historial.forEachIndexed { index, month ->
                        val slotLeft = index * slotWidth
                        if (month.mesAnio == selectedMonth) {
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

                        val incomeHeight = if (month.ingresosClp > 0L) {
                            ((month.ingresosClp.toFloat() / maxValue.toFloat()) * usableHeight)
                                .coerceAtLeast(3.dp.toPx())
                        } else {
                            0f
                        }
                        val expenseHeight = if (month.gastosClp > 0L) {
                            ((month.gastosClp.toFloat() / maxValue.toFloat()) * usableHeight)
                                .coerceAtLeast(3.dp.toPx())
                        } else {
                            0f
                        }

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

                // Selector accesible y desplazable de los 12 meses (y Todo <Año> si hay año activo)
                LazyRow(
                    state = monthRowState,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedYear != null) {
                        item(key = "whole_year_$selectedYear") {
                            FilterChip(
                                selected = isWholeYear,
                                onClick = onSelectWholeYear,
                                label = {
                                    Text(
                                        text = "Todo $selectedYear",
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }
                    items(items = historial, key = { it.mesAnio }) { month ->
                        val isSelected = !isWholeYear && month.mesAnio == selectedMonth
                        val chipDescription =
                            "${month.fullLabel}: ${incomeLabel.lowercase()} " +
                                "${ValidationUtils.formatClp(month.ingresosClp)}, " +
                                "${expenseLabel.lowercase()} " +
                                ValidationUtils.formatClp(month.gastosClp)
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
                                    softWrap = false
                                )
                            }
                        )
                    }
                }

                // Detalle tonal del mes seleccionado
                selectedMonthDetail?.let { detail ->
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = incomeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = ValidationUtils.formatClp(detail.ingresosClp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = semanticColors.positive
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = expenseLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = ValidationUtils.formatClp(detail.gastosClp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (detail.gastosClp > 0L) {
                                            semanticColors.negative
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Text(
                                        text = "Balance",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = formatSignedClp(detail.balanceClp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = when {
                                            detail.balanceClp > 0L -> semanticColors.positive
                                            detail.balanceClp < 0L -> semanticColors.negative
                                            else -> MaterialTheme.colorScheme.onSurface
                                        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BudgetIndicatorsCard(
    data: ResumenFamiliarData,
    onCategoryClick: (category: String, month: String) -> Unit
) {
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
            Text(
                text = if (data.isWholeYear) {
                    "Gastos por categoría y comparativa"
                } else {
                    "Indicadores del presupuesto"
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )

            val semanticColors = MaterialTheme.semanticColors
            if (!data.isWholeYear) {
                val execPct = data.porcentajeEjecutadoPresupuesto
                val timeProgressFraction = (data.monthTimeProgressPct / 100.0).toFloat().coerceIn(
                    0f,
                    1f
                )
                val execProgressFraction = ((execPct ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
                val barColor = when {
                    execPct == null -> MaterialTheme.colorScheme.primary
                    execPct > 100.0 -> semanticColors.negative
                    execPct >= 80.0 -> semanticColors.warning
                    else -> semanticColors.positive
                }
                val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                val markerColor = MaterialTheme.colorScheme.onSurface

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (execPct != null) {
                                "Ejecutado ${ValidationUtils.formatPercent(execPct)}%"
                            } else {
                                "Sin presupuesto definido este mes"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val dayText = if (execPct != null) {
                            "Día ${data.dayOfMonth}/${data.daysInMonth} " +
                                "(${ValidationUtils.formatPercent(data.monthTimeProgressPct)}%)"
                        } else {
                            "Día ${data.dayOfMonth} de ${data.daysInMonth}"
                        }
                        Text(
                            text = dayText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (execPct != null) {
                        val progressDescription =
                            "Ejecución del presupuesto: ${ValidationUtils.formatPercent(
                                execPct
                            )}%. " +
                                "Avance del mes: ${ValidationUtils.formatPercent(
                                    data.monthTimeProgressPct
                                )}%."
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                                .semantics {
                                    contentDescription = progressDescription
                                    progressBarRangeInfo = ProgressBarRangeInfo(
                                        current = execProgressFraction,
                                        range = 0f..1f
                                    )
                                }
                        ) {
                            val barTop = 3.dp.toPx()
                            val barHeight = size.height - 6.dp.toPx()
                            val radius = CornerRadius(barHeight / 2f, barHeight / 2f)

                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset(0f, barTop),
                                size = Size(size.width, barHeight),
                                cornerRadius = radius
                            )
                            if (execProgressFraction > 0f) {
                                drawRoundRect(
                                    color = barColor,
                                    topLeft = Offset(0f, barTop),
                                    size = Size(size.width * execProgressFraction, barHeight),
                                    cornerRadius = radius
                                )
                            }
                            val markerX = (size.width * timeProgressFraction)
                                .coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
                            drawLine(
                                color = markerColor,
                                start = Offset(markerX, 0f),
                                end = Offset(markerX, size.height),
                                strokeWidth = 2.5.dp.toPx()
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Presupuestado: ${ValidationUtils.formatClp(
                                    data.totalPresupuestadoClp
                                )}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (data.disponiblePresupuestoClp >= 0L) {
                                    "Disponible: ${ValidationUtils.formatClp(
                                        data.disponiblePresupuestoClp
                                    )}"
                                } else {
                                    "Excedido: ${ValidationUtils.formatClp(
                                        abs(data.disponiblePresupuestoClp)
                                    )}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End,
                                color = if (data.disponiblePresupuestoClp >= 0L) {
                                    semanticColors.positive
                                } else {
                                    semanticColors.negative
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            // Categorías con mayor gasto del período (Top 3 expandible a todas)
            var showAllCategories by rememberSaveable { mutableStateOf(false) }
            val allCategories = data.todasCategoriasGasto
            val visibleCategories = if (showAllCategories) {
                allCategories
            } else {
                data.topCategoriasGasto
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showAllCategories) {
                        "Todas las categorías (${allCategories.size})"
                    } else {
                        "Top 3 categorías de gasto"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
                if (allCategories.size > 3) {
                    TextButton(onClick = { showAllCategories = !showAllCategories }) {
                        Text(
                            text = if (showAllCategories) {
                                "Ver top 3"
                            } else {
                                "Ver todas (${allCategories.size})"
                            }
                        )
                    }
                }
            }
            if (visibleCategories.isEmpty()) {
                Text(
                    text = "Sin gastos registrados en este período.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    visibleCategories.forEachIndexed { index, cat ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                        }
                        TopCategoryRow(
                            item = cat,
                            isWholeYear = data.isWholeYear,
                            onClick = { onCategoryClick(cat.categoria, data.currentMonth) }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Comparación vs período anterior y promedio mensual
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (data.isWholeYear) "Vs. año anterior" else "Vs. mes anterior",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val diffColor = when {
                        data.variacionVsMesAnteriorClp > 0L -> semanticColors.negative
                        data.variacionVsMesAnteriorClp < 0L -> semanticColors.positive
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Text(
                        text = formatSignedClp(data.variacionVsMesAnteriorClp),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = diffColor
                    )
                    Text(
                        text = data.variacionVsMesAnteriorPct?.let { pct ->
                            val sign = if (pct > 0.0) "+" else ""
                            "$sign${ValidationUtils.formatPercent(pct)}% " +
                                "(ant: ${ValidationUtils.formatClp(data.gastosMesAnteriorClp)})"
                        } ?: if (data.isWholeYear) {
                            "Sin gastos el año anterior"
                        } else {
                            "Sin gastos el mes anterior"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = if (data.selectedYear != null) {
                            "Promedio mensual (${data.selectedYear})"
                        } else {
                            "Promedio mensual (12m)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End
                    )
                    Text(
                        text = ValidationUtils.formatClp(data.promedioMensualGastos12MesesClp),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when (data.mesesConActividadGastos) {
                            0 -> "Sin meses con gastos"
                            1 -> "1 mes con actividad"
                            else -> "${data.mesesConActividadGastos} meses con actividad"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End
                    )
                }
            }
        }
    }
}

@Composable
internal fun TopCategoryRow(
    item: CategoriaGastoResumen,
    isWholeYear: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(
                onClickLabel = "Ver movimientos de ${item.categoria}",
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.categoria,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.superaPresupuesto) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Excedido",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            Text(
                text = "${ValidationUtils.formatPercent(item.porcentajeDelGastoTotal)}% " +
                    if (isWholeYear) "del gasto del año" else "del gasto del mes",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = ValidationUtils.formatClp(item.gastadoClp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun MemberIncomesCard(
    currentMonthLabel: String,
    aportes: List<AporteIntegranteResumen>,
    onMemberClick: ((String) -> Unit)? = null
) {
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Aportes / Ingresos por integrante",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = currentMonthLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (aportes.isEmpty()) {
                Text(
                    text = "Aún no hay integrantes activos cargados desde Configuración.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                aportes.forEachIndexed { index, aporte ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    val rowModifier = if (onMemberClick != null) {
                        Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(
                                onClickLabel = "Ver balance personal de ${aporte.displayName}",
                                onClick = { onMemberClick(aporte.email) }
                            )
                            .semantics(mergeDescendants = true) {}
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    Row(
                        modifier = rowModifier,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = aporte.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = aporte.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (aporte.montoClp > 0L) {
                                "+${ValidationUtils.formatClp(aporte.montoClp)}"
                            } else {
                                ValidationUtils.formatClp(0L)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (aporte.montoClp > 0L) {
                                MaterialTheme.semanticColors.positive
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        if (onMemberClick != null) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun formatSignedClp(amount: Long): String = when {
    amount > 0L -> "+${ValidationUtils.formatClp(amount)}"
    else -> ValidationUtils.formatClp(amount)
}
