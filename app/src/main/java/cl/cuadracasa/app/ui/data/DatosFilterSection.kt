package cl.cuadracasa.app.ui.data

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberReducedMotionEnabled
import java.util.Locale

@Composable
internal fun DatosFilterControls(
    uiState: DatosUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onYearSelected: (Int?) -> Unit,
    onMonthSelected: (String?) -> Unit,
    onPayerSelected: (String?) -> Unit,
    onSortOrderSelected: (DatosSortOrder) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DatosActiveFilterBar(
            uiState = uiState,
            expanded = expanded,
            onToggleExpanded = onToggleExpanded,
            onFilterSelected = onFilterSelected,
            onYearSelected = onYearSelected,
            onMonthSelected = onMonthSelected,
            onPayerSelected = onPayerSelected,
            onSortOrderSelected = onSortOrderSelected
        )

        val reducedMotion = rememberReducedMotionEnabled()
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) EnterTransition.None else fadeIn() + expandVertically(),
            exit = if (reducedMotion) ExitTransition.None else fadeOut() + shrinkVertically()
        ) {
            DatosExpandedFilterPanel(
                uiState = uiState,
                onFilterSelected = onFilterSelected,
                onYearSelected = onYearSelected,
                onMonthSelected = onMonthSelected,
                onPayerSelected = onPayerSelected,
                onSortOrderSelected = onSortOrderSelected
            )
        }
    }
}

@Composable
private fun DatosActiveFilterBar(
    uiState: DatosUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onYearSelected: (Int?) -> Unit,
    onMonthSelected: (String?) -> Unit,
    onPayerSelected: (String?) -> Unit,
    onSortOrderSelected: (DatosSortOrder) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val activeCount = uiState.activeFilterCount
        val filterLabel = if (activeCount > 0) {
            stringResource(R.string.datos_filters_count_label, activeCount)
        } else {
            stringResource(R.string.datos_filters_label)
        }
        FilterChip(
            selected = expanded || activeCount > 0,
            onClick = onToggleExpanded,
            leadingIcon = {
                Icon(
                    imageVector = CuadraCasaIcons.FilterList,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            label = { Text(filterLabel) }
        )
        if (!expanded) {
            if (uiState.selectedFilter != MovimientoFilter.TODOS) {
                FilterChip(
                    selected = true,
                    onClick = { onFilterSelected(MovimientoFilter.TODOS) },
                    label = { Text(uiState.selectedFilter.label) }
                )
            }
            uiState.selectedYear?.let { year ->
                FilterChip(
                    selected = true,
                    onClick = { onYearSelected(null) },
                    label = { Text(year.toString()) }
                )
            }
            uiState.selectedMonth?.let { month ->
                FilterChip(
                    selected = true,
                    onClick = { onMonthSelected(null) },
                    label = { Text(ResumenCalculator.formatMonthLabel(month)) }
                )
            }
            uiState.selectedPayerEmail?.let { email ->
                FilterChip(
                    selected = true,
                    onClick = { onPayerSelected(null) },
                    label = { Text(uiState.displayNameFor(email)) }
                )
            }
            if (uiState.sortOrder != DatosSortOrder.RECIENTES) {
                FilterChip(
                    selected = true,
                    onClick = { onSortOrderSelected(DatosSortOrder.RECIENTES) },
                    label = { Text(uiState.sortOrder.label) }
                )
            }
        }
    }
}

@Composable
private fun DatosExpandedFilterPanel(
    uiState: DatosUiState,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onYearSelected: (Int?) -> Unit,
    onMonthSelected: (String?) -> Unit,
    onPayerSelected: (String?) -> Unit,
    onSortOrderSelected: (DatosSortOrder) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DatosTypeFilterSection(uiState.selectedFilter, onFilterSelected)
            if (uiState.availableYears.size > 1) {
                DatosYearFilterSection(uiState, onYearSelected)
            }
            if (uiState.availableMonths.isNotEmpty()) {
                DatosMonthFilterSection(uiState, onMonthSelected)
            }
            if (uiState.availablePayers.size > 1) {
                DatosPayerFilterSection(uiState, onPayerSelected)
            }
            DatosSortFilterSection(uiState.sortOrder, onSortOrderSelected)
        }
    }
}

@Composable
private fun DatosTypeFilterSection(
    selectedFilter: MovimientoFilter,
    onFilterSelected: (MovimientoFilter) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.datos_filter_type),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MovimientoFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { onFilterSelected(filter) },
                    label = { Text(filter.label) }
                )
            }
        }
    }
}

@Composable
private fun DatosYearFilterSection(uiState: DatosUiState, onYearSelected: (Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.datos_filter_year),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item(key = "year_all", contentType = "filter_chip") {
                FilterChip(
                    selected = uiState.selectedYear == null,
                    onClick = { onYearSelected(null) },
                    label = { Text(stringResource(R.string.demo_mov_filter_all)) }
                )
            }
            items(
                items = uiState.availableYears,
                key = { "year_$it" },
                contentType = { "filter_chip" }
            ) { year ->
                FilterChip(
                    selected = uiState.selectedYear == year,
                    onClick = { onYearSelected(year) },
                    label = { Text(year.toString()) }
                )
            }
        }
    }
}

@Composable
private fun DatosMonthFilterSection(uiState: DatosUiState, onMonthSelected: (String?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.datos_filter_month),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item(key = "month_all", contentType = "filter_chip") {
                FilterChip(
                    selected = uiState.selectedMonth == null,
                    onClick = { onMonthSelected(null) },
                    label = { Text(stringResource(R.string.demo_mov_filter_all)) }
                )
            }
            items(
                items = uiState.availableMonths,
                key = { "month_$it" },
                contentType = { "filter_chip" }
            ) { month ->
                FilterChip(
                    selected = uiState.selectedMonth == month,
                    onClick = { onMonthSelected(month) },
                    label = { Text(ResumenCalculator.formatMonthLabel(month)) }
                )
            }
        }
    }
}

@Composable
private fun DatosPayerFilterSection(uiState: DatosUiState, onPayerSelected: (String?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.datos_filter_person),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item(key = "payer_all", contentType = "filter_chip") {
                FilterChip(
                    selected = uiState.selectedPayerEmail == null,
                    onClick = { onPayerSelected(null) },
                    label = { Text(stringResource(R.string.datos_filter_all_feminine)) }
                )
            }
            items(
                items = uiState.availablePayers,
                key = { (email, _) -> "payer_${email.lowercase(Locale.ROOT)}" },
                contentType = { "filter_chip" }
            ) { (email, displayName) ->
                FilterChip(
                    selected = uiState.selectedPayerEmail.equals(email, ignoreCase = true),
                    onClick = { onPayerSelected(email) },
                    label = { Text(displayName) }
                )
            }
        }
    }
}

@Composable
private fun DatosSortFilterSection(
    sortOrder: DatosSortOrder,
    onSortOrderSelected: (DatosSortOrder) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.datos_filter_sort),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            DatosSortOrder.entries.forEach { order ->
                FilterChip(
                    selected = sortOrder == order,
                    onClick = { onSortOrderSelected(order) },
                    label = { Text(order.label) }
                )
            }
        }
    }
}

@Composable
internal fun DatosFilteredSubtotalStrip(uiState: DatosUiState, onClearFilters: () -> Unit) {
    val countLabel = pluralStringResource(
        R.plurals.datos_filtered_count,
        uiState.filteredCount,
        uiState.filteredCount
    )
    val summaryText = when (uiState.selectedFilter) {
        MovimientoFilter.GASTOS -> stringResource(
            R.string.datos_subtotal_expenses,
            ValidationUtils.formatClp(uiState.filteredGastosClp)
        )

        MovimientoFilter.INGRESOS -> stringResource(
            R.string.datos_subtotal_incomes,
            ValidationUtils.formatClp(uiState.filteredIngresosClp)
        )

        MovimientoFilter.TRANSFERENCIAS -> stringResource(
            R.string.datos_subtotal_transfers,
            ValidationUtils.formatClp(uiState.filteredTransferenciasClp)
        )

        MovimientoFilter.TODOS -> buildAllTypesSubtotalText(uiState)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (uiState.hasActiveFilters) {
                TextButton(onClick = onClearFilters) {
                    Text(stringResource(R.string.datos_clear_short))
                }
            }
        }
    }
}

@Composable
private fun buildAllTypesSubtotalText(uiState: DatosUiState): String {
    val parts = buildList {
        if (uiState.filteredGastosClp > 0L) {
            add(
                stringResource(
                    R.string.datos_subtotal_part_expenses,
                    ValidationUtils.formatClp(uiState.filteredGastosClp)
                )
            )
        }
        if (uiState.filteredIngresosClp > 0L) {
            add(
                stringResource(
                    R.string.datos_subtotal_part_incomes,
                    ValidationUtils.formatClp(uiState.filteredIngresosClp)
                )
            )
        }
        if (uiState.filteredTransferenciasClp > 0L) {
            add(
                stringResource(
                    R.string.datos_subtotal_part_transfers,
                    ValidationUtils.formatClp(uiState.filteredTransferenciasClp)
                )
            )
        }
    }
    return parts.joinToString(" · ").ifBlank { stringResource(R.string.datos_subtotal_zero) }
}

@Composable
internal fun DailyGroupHeader(label: String, subtotal: String, isFirst: Boolean) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirst) 2.dp else 8.dp, bottom = 0.dp)
            .semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = subtotal,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
