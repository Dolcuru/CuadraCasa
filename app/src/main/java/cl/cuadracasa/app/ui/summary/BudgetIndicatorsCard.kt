package cl.cuadracasa.app.ui.summary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.CategoriaGastoResumen
import cl.cuadracasa.app.domain.logic.ResumenFamiliarData
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.abs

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
                text = stringResource(
                    if (data.isWholeYear) {
                        R.string.resumen_budget_card_title_year
                    } else {
                        R.string.resumen_budget_card_title_month
                    }
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )

            if (!data.isWholeYear) {
                MonthlyBudgetProgressSection(data = data)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            TopCategoriesSection(data = data, onCategoryClick = onCategoryClick)

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            PeriodComparisonRow(data = data)
        }
    }
}

@Composable
private fun MonthlyBudgetProgressSection(data: ResumenFamiliarData) {
    val semanticColors = MaterialTheme.semanticColors
    val execPct = data.porcentajeEjecutadoPresupuesto
    val timeProgressFraction = (data.monthTimeProgressPct / 100.0).toFloat().coerceIn(0f, 1f)
    val execProgressFraction = ((execPct ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
    val barColor = when {
        execPct == null -> MaterialTheme.colorScheme.primary
        execPct > 100.0 -> semanticColors.negative
        execPct >= 80.0 -> semanticColors.warning
        else -> semanticColors.positive
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (execPct != null) {
                    stringResource(
                        R.string.resumen_budget_executed,
                        ValidationUtils.formatPercent(execPct)
                    )
                } else {
                    stringResource(R.string.resumen_budget_none_defined)
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            val dayText = if (execPct != null) {
                stringResource(
                    R.string.resumen_budget_day_with_pct,
                    data.dayOfMonth,
                    data.daysInMonth,
                    ValidationUtils.formatPercent(data.monthTimeProgressPct)
                )
            } else {
                stringResource(
                    R.string.resumen_budget_day_plain,
                    data.dayOfMonth,
                    data.daysInMonth
                )
            }
            Text(
                text = dayText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (execPct != null) {
            val progressDescription = stringResource(
                R.string.resumen_budget_progress_a11y,
                ValidationUtils.formatPercent(execPct),
                ValidationUtils.formatPercent(data.monthTimeProgressPct)
            )
            BudgetProgressBarCanvas(
                execProgressFraction = execProgressFraction,
                timeProgressFraction = timeProgressFraction,
                barColor = barColor,
                progressDescription = progressDescription
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.resumen_budget_budgeted,
                        ValidationUtils.formatClp(data.totalPresupuestadoClp)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (data.disponiblePresupuestoClp >= 0L) {
                        stringResource(
                            R.string.resumen_budget_available,
                            ValidationUtils.formatClp(data.disponiblePresupuestoClp)
                        )
                    } else {
                        stringResource(
                            R.string.resumen_budget_exceeded,
                            ValidationUtils.formatClp(abs(data.disponiblePresupuestoClp))
                        )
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
}

@Composable
private fun BudgetProgressBarCanvas(
    execProgressFraction: Float,
    timeProgressFraction: Float,
    barColor: Color,
    progressDescription: String
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val markerColor = MaterialTheme.colorScheme.onSurface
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
}

@Composable
private fun TopCategoriesSection(
    data: ResumenFamiliarData,
    onCategoryClick: (category: String, month: String) -> Unit
) {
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
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (showAllCategories) {
                stringResource(R.string.resumen_categories_all_title, allCategories.size)
            } else {
                stringResource(R.string.resumen_categories_top3_title)
            },
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f)
        )
        if (allCategories.size > 3) {
            TextButton(onClick = { showAllCategories = !showAllCategories }) {
                Text(
                    text = if (showAllCategories) {
                        stringResource(R.string.resumen_categories_view_top3)
                    } else {
                        stringResource(R.string.resumen_categories_view_all, allCategories.size)
                    },
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
    if (visibleCategories.isEmpty()) {
        Text(
            text = stringResource(R.string.resumen_categories_empty_period),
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
}

@Composable
private fun PeriodComparisonRow(data: ResumenFamiliarData) {
    val semanticColors = MaterialTheme.semanticColors
    val stackComparison = rememberShouldStackCompact()
    val diffColor = when {
        data.variacionVsMesAnteriorClp > 0L -> semanticColors.negative
        data.variacionVsMesAnteriorClp < 0L -> semanticColors.positive
        else -> MaterialTheme.colorScheme.onSurface
    }
    val vsPrevTitle = stringResource(
        if (data.isWholeYear) {
            R.string.resumen_vs_prev_year
        } else {
            R.string.resumen_vs_prev_month
        }
    )
    val vsPrevSubtitle = data.variacionVsMesAnteriorPct?.let { pct ->
        val sign = if (pct > 0.0) "+" else ""
        stringResource(
            R.string.resumen_vs_prev_pct,
            sign,
            ValidationUtils.formatPercent(pct),
            ValidationUtils.formatClp(data.gastosMesAnteriorClp)
        )
    } ?: stringResource(
        if (data.isWholeYear) {
            R.string.resumen_no_expenses_prev_year
        } else {
            R.string.resumen_no_expenses_prev_month
        }
    )
    val avgTitle = if (data.selectedYear != null) {
        stringResource(R.string.resumen_monthly_avg_year, data.selectedYear)
    } else {
        stringResource(R.string.resumen_monthly_avg_12m)
    }
    val avgSubtitle = if (data.mesesConActividadGastos == 0) {
        stringResource(R.string.resumen_no_active_expense_months)
    } else {
        pluralStringResource(
            R.plurals.resumen_active_expense_months,
            data.mesesConActividadGastos,
            data.mesesConActividadGastos
        )
    }

    // Comparación vs período anterior y promedio mensual
    if (stackComparison) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = vsPrevTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatSignedClp(data.variacionVsMesAnteriorClp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = diffColor
                )
                Text(
                    text = vsPrevSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = avgTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = ValidationUtils.formatClp(data.promedioMensualGastos12MesesClp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = avgSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = vsPrevTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatSignedClp(data.variacionVsMesAnteriorClp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = diffColor
                )
                Text(
                    text = vsPrevSubtitle,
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
                    text = avgTitle,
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
                    text = avgSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End
                )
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
    val stackCompact = rememberShouldStackCompact()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(
                onClickLabel = stringResource(R.string.resumen_category_click_a11y, item.categoria),
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.categoria,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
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
                                text = stringResource(R.string.demo_budget_status_exceeded),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            Text(
                text = stringResource(
                    if (isWholeYear) {
                        R.string.resumen_category_share_year
                    } else {
                        R.string.resumen_category_share_month
                    },
                    ValidationUtils.formatPercent(item.porcentajeDelGastoTotal)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (stackCompact) {
                Text(
                    text = ValidationUtils.formatClp(item.gastadoClp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (!stackCompact) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = ValidationUtils.formatClp(item.gastadoClp),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}
