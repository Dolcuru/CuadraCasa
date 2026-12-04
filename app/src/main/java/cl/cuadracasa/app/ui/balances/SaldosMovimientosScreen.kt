package cl.cuadracasa.app.ui.balances

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalWindowSizeClass
import cl.cuadracasa.app.ui.theme.semanticColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaldosMovimientosScreen(
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    viewModel: SaldosMovimientosViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val windowSizeClass = LocalWindowSizeClass.current
    val isExpanded = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded

    LaunchedEffect(Unit) {
        viewModel.refresh(onRequireReauth, force = false)
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.refresh(onRequireReauth) },
        modifier = Modifier.fillMaxSize()
    ) {
        if (isExpanded) {
            AdaptiveContentContainer(maxWidth = 1200.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier.weight(0.45f),
                        contentPadding = PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        settlementSectionItems(uiState = uiState)
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(0.55f),
                        contentPadding = PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        movementsSectionItems(
                            uiState = uiState,
                            showLeadingDivider = false,
                            onFilterSelected = viewModel::onFilterSelected
                        )
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }
            }
        } else {
            AdaptiveContentContainer(maxWidth = 840.dp) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    settlementSectionItems(uiState = uiState)
                    movementsSectionItems(
                        uiState = uiState,
                        showLeadingDivider = true,
                        onFilterSelected = viewModel::onFilterSelected
                    )
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }
    }
}

private fun LazyListScope.settlementSectionItems(uiState: SaldosMovimientosUiState) {
    item {
        Text(
            text = "Liquidación del hogar",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
    }

    uiState.errorMessage?.let { error ->
        item { ErrorBannerCard(message = error) }
    }

    // Sección 1: Transferencias sugeridas (quién le debe cuánto a quién)
    item {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Transferencias sugeridas",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
                if (uiState.liquidacion.transferencias.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Todo está cuadrado. No hay transferencias pendientes.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    uiState.liquidacion.transferencias.forEach { t ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = uiState.displayNameFor(t.deudor),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "paga a",
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = uiState.displayNameFor(t.acreedor),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            Text(
                                text = ValidationUtils.formatClp(t.montoClp),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    // Sección 2: Saldos por integrante
    if (uiState.liquidacion.saldos.isNotEmpty()) {
        item {
            Text(
                text = "Saldos por integrante",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
        }
        itemsIndexed(
            items = uiState.liquidacion.saldos,
            key = { index, saldo -> "${index}_${saldo.integrante.lowercase()}" }
        ) { _, saldo ->
            val semanticColors = MaterialTheme.semanticColors
            val saldoColor = when {
                saldo.saldoNetoClp > 1L -> semanticColors.positive
                saldo.saldoNetoClp < -1L -> semanticColors.negative
                else -> MaterialTheme.colorScheme.onSurface
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.displayNameFor(saldo.integrante),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = ValidationUtils.formatClp(saldo.saldoNetoClp),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = saldoColor
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Pagado: ${ValidationUtils.formatClp(saldo.pagadoClp)}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Corresponde: ${ValidationUtils.formatClp(
                                saldo.correspondeClp
                            )}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.movementsSectionItems(
    uiState: SaldosMovimientosUiState,
    showLeadingDivider: Boolean,
    onFilterSelected: (MovimientoFilter) -> Unit
) {
    item {
        if (showLeadingDivider) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        }
        Text(
            text = "Movimientos recientes (${uiState.filteredMovimientos.size})",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MovimientoFilter.entries.forEach { filter ->
                FilterChip(
                    selected = uiState.selectedFilter == filter,
                    onClick = { onFilterSelected(filter) },
                    label = { Text(filter.label) }
                )
            }
        }
    }

    val displayedMovimientos = uiState.filteredMovimientos
    if (displayedMovimientos.isEmpty() && !uiState.isLoading) {
        item {
            val emptyText = when (uiState.selectedFilter) {
                MovimientoFilter.TODOS -> "Aún no hay movimientos sincronizados en la planilla."
                MovimientoFilter.GASTOS -> "No hay gastos registrados en la planilla."
                MovimientoFilter.INGRESOS -> "No hay ingresos registrados en la planilla."
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    } else {
        itemsIndexed(
            items = displayedMovimientos,
            key = { index, mov -> "${index}_${mov.idUuid}" }
        ) { _, mov ->
            MovimientoCard(
                movimiento = mov,
                payerDisplayName = uiState.displayNameFor(mov.pagadoPor)
            )
        }
    }
}
