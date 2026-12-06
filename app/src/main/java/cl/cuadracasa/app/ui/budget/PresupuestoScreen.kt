package cl.cuadracasa.app.ui.budget

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.BudgetMonthPace
import cl.cuadracasa.app.domain.logic.BudgetPaceCalculator
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.model.PresupuestoItem
import cl.cuadracasa.app.ui.common.ClpAmountVisualTransformation
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresupuestoScreen(
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    onCategoryClick: (category: String, month: String) -> Unit = { _, _ -> },
    copyPreviousMonthEvents: Flow<Unit> = emptyFlow(),
    viewModel: PresupuestoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var editingItem by remember { mutableStateOf<PresupuestoItem?>(null) }

    LaunchedEffect(Unit) {
        viewModel.loadOrInitializeCurrentMonth(onRequireReauth, force = false)
    }

    LaunchedEffect(copyPreviousMonthEvents) {
        copyPreviousMonthEvents.collect {
            viewModel.requestCopyPreviousMonth()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    val currentMonthLabel = ResumenCalculator.formatMonthLabel(uiState.currentMonth)
    val selectedMonthLabel = ResumenCalculator.formatMonthLabel(uiState.selectedMonth)

    // Diálogo para copiar presupuesto del mes anterior al cambiar de mes
    if (uiState.showCopyPreviousMonthDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissCopyPreviousMonthDialog,
            title = { Text("Nuevo mes ($currentMonthLabel)") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Se crearon las categorías para $currentMonthLabel en \$0. " +
                            "¿Quieres copiar los montos presupuestados del mes anterior?"
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmCopyPreviousMonth(onRequireReauth) }) {
                    Text("Copiar montos")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCopyPreviousMonthDialog) {
                    Text("Dejar en \$0")
                }
            }
        )
    }

    // Diálogo de conflicto por Updated_At remoto más reciente
    uiState.conflictState?.let { conflict ->
        AlertDialog(
            onDismissRequest = viewModel::dismissConflictDialog,
            title = { Text("Cambio remoto detectado") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Otro integrante modificó el presupuesto de " +
                            "\"${conflict.item.categoria}\" más recientemente en Google Sheets. " +
                            "¿Qué deseas hacer?"
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.overwriteConflictedRowOnServer(onRequireReauth)
                }) {
                    Text("Sobrescribir servidor")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.reloadConflictedRowFromServer(onRequireReauth) }) {
                    Text("Recargar del servidor")
                }
            }
        )
    }

    // Diálogo de edición de monto
    editingItem?.let { item ->
        var amountText by remember(item.rowNumber) {
            mutableStateOf(item.presupuestoMensualClp.toString())
        }
        val parsed = amountText.trim().toLongOrNull()

        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Editar presupuesto") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(item.categoria, style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it.filter { ch -> ch.isDigit() }.take(12) },
                        label = { Text("Presupuesto mensual (CLP)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = ClpAmountVisualTransformation,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsed != null && parsed >= 0L,
                    onClick = {
                        if (parsed != null) {
                            viewModel.saveBudgetAmount(item, parsed, onRequireReauth)
                            editingItem = null
                        }
                    }
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = { viewModel.loadOrInitializeCurrentMonth(onRequireReauth) },
        modifier = Modifier.fillMaxSize()
    ) {
        AdaptiveContentContainer(maxWidth = 840.dp) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Presupuesto",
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = viewModel::selectPreviousMonth,
                                    enabled = uiState.canGoPreviousMonth
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ChevronLeft,
                                        contentDescription = "Mes anterior"
                                    )
                                }
                                IconButton(
                                    onClick = viewModel::selectNextMonth,
                                    enabled = uiState.canGoNextMonth
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = "Mes siguiente"
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    val totalProgress = if (uiState.totalPresupuestado > 0L) {
                        (uiState.totalGastado.toFloat() / uiState.totalPresupuestado.toFloat())
                            .coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val totalPercent = if (uiState.totalPresupuestado > 0L) {
                        val ratio =
                            uiState.totalGastado.toDouble() / uiState.totalPresupuestado.toDouble()
                        (ratio * 100.0).takeIf { it.isFinite() }
                            ?.coerceIn(0.0, 9999.0)
                            ?.roundToInt() ?: 0
                    } else {
                        0
                    }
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (uiState.isViewingCurrentMonth) {
                                        "Disponible este mes"
                                    } else {
                                        "Disponible ($selectedMonthLabel)"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                if (uiState.totalPresupuestado > 0L) {
                                    Text(
                                        text = "$totalPercent% usado",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                text = ValidationUtils.formatClp(uiState.totalDisponible),
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            uiState.monthPace?.let { pace ->
                                Text(
                                    text = "Día ${pace.dayOfMonth} de ${pace.daysInMonth} · " +
                                        "${pace.elapsedPercent}% del mes transcurrido",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                        .copy(alpha = 0.85f)
                                )
                            }
                            if (uiState.totalPresupuestado > 0L) {
                                LinearProgressIndicator(
                                    progress = { totalProgress },
                                    strokeCap = StrokeCap.Round,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .semantics {
                                            contentDescription =
                                                "Uso total del presupuesto: $totalPercent%"
                                        }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Presupuestado",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        ValidationUtils.formatClp(uiState.totalPresupuestado),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Text("Gastado", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        ValidationUtils.formatClp(uiState.totalGastado),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                uiState.errorMessage?.let { error ->
                    item { ErrorBannerCard(message = error) }
                }

                items(uiState.items, key = { it.rowNumber }) { item ->
                    PresupuestoCategoryCard(
                        item = item,
                        monthPace = uiState.monthPace,
                        isSaving = uiState.isSavingRow == item.rowNumber,
                        editEnabled = uiState.isSavingRow == null && !uiState.isLoading,
                        onCardClick = { onCategoryClick(item.categoria, uiState.selectedMonth) },
                        onEditClick = { editingItem = item }
                    )
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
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

    Card(
        onClick = onCardClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.categoria,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isOverBudget) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = "Excedido",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else if (isOverPace) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = "Sobre ritmo",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onEditClick, enabled = editEnabled) {
                        Icon(Icons.Default.Edit, contentDescription = "Editar ${item.categoria}")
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
                        contentDescription =
                            "Uso de presupuesto de ${item.categoria}: $percentInt%"
                    }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Gastado: ${ValidationUtils.formatClp(item.gastadoMesClp)}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Presupuesto: ${ValidationUtils.formatClp(item.presupuestoMensualClp)}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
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
                    text = "Disponible: ${ValidationUtils.formatClp(item.disponibleClp)}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (item.disponibleClp < 0) {
                        semanticColors.negative
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$percentInt%",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = progressColor
                )
            }
        }
    }
}
