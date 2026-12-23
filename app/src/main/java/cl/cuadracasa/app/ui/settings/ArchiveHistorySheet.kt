package cl.cuadracasa.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ArchiveBlocker
import cl.cuadracasa.app.domain.logic.ArchivePlan
import cl.cuadracasa.app.domain.logic.ArchiveYearSummary
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.SaldoIntegrante
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.semanticColors
import java.text.NumberFormat
import java.util.Locale

private val ARCHIVE_COUNT_FORMAT: ThreadLocal<NumberFormat> = ThreadLocal.withInitial {
    NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CL"))
}

internal fun formatArchiveCount(count: Int): String =
    requireNotNull(ARCHIVE_COUNT_FORMAT.get()).format(count)

@Composable
internal fun ArchiveMaintenanceCard(
    hasSpreadsheet: Boolean,
    pendingCount: Int,
    isBusy: Boolean,
    onOpenArchive: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!hasSpreadsheet) return
    Card(
        modifier = modifier.fillMaxWidth(),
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
                text = "Mantenimiento e historial",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "Mueve años cerrados a pestañas históricas (Historico_YYYY o " +
                    "Historico_YYYY_YYYY) cuando las cuentas estén en \$0, para mantener " +
                    "Movimientos ágil sin perder ningún registro.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (pendingCount > 0) {
                val pendingText = if (pendingCount == 1) {
                    "Tienes 1 movimiento pendiente por sincronizar antes de archivar."
                } else {
                    "Tienes ${formatArchiveCount(pendingCount)} movimientos pendientes por " +
                        "sincronizar antes de archivar."
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.semanticColors.warning,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(18.dp)
                    )
                    Text(
                        text = pendingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.semanticColors.warning,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenArchive,
                enabled = !isBusy,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.Archive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Revisar y archivar años cerrados")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchiveHistorySheet(
    state: ArchiveHistoryUiState,
    onSelectCutoffYear: (Int) -> Unit,
    onConfirmArchive: () -> Unit,
    onRetryAnalyze: () -> Unit,
    onDismiss: () -> Unit
) {
    val currentIsArchiving by rememberUpdatedState(state.isArchiving)
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { target -> !currentIsArchiving || target != SheetValue.Hidden }
    )
    var showConfirmDialog by rememberSaveable { mutableStateOf(false) }

    val activePlan = state.plan
    if (showConfirmDialog && activePlan != null && activePlan.canArchive && !state.isArchiving) {
        val moveCount = activePlan.movimientosToArchive.size
        val moveLabel = if (moveCount == 1) {
            "1 movimiento"
        } else {
            "${formatArchiveCount(moveCount)} movimientos"
        }
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text("Confirmar archivado histórico") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Se moverán $moveLabel a la pestaña " +
                            "\"${activePlan.targetSheetTitle}\". No se pierde información: " +
                            "cada fila se verifica antes de limpiarla de Movimientos.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Ten en cuenta que las filas de Presupuesto que consulten esos " +
                            "años dejarán de sumarlos, porque Presupuesto calcula sus totales " +
                            "directamente sobre Movimientos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "La pestaña Liquidación se actualizará automáticamente y " +
                            "mantendrá los saldos en \$0.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        onConfirmArchive()
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Sí, archivar")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = { if (!state.isArchiving) onDismiss() },
        sheetState = sheetState,
        sheetMaxWidth = 640.dp,
        sheetGesturesEnabled = !state.isArchiving,
        dragHandle = if (state.isArchiving) {
            null
        } else {
            { BottomSheetDefaults.DragHandle() }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !state.isArchiving,
            shouldDismissOnClickOutside = !state.isArchiving
        )
    ) {
        ArchiveHistorySheetContent(
            state = state,
            onSelectCutoffYear = onSelectCutoffYear,
            onRequestConfirm = { showConfirmDialog = true },
            onRetryAnalyze = onRetryAnalyze,
            onDismiss = onDismiss
        )
    }
}

@Composable
internal fun ArchiveHistorySheetContent(
    state: ArchiveHistoryUiState,
    onSelectCutoffYear: (Int) -> Unit,
    onRequestConfirm: () -> Unit,
    onRetryAnalyze: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = CuadraCasaIcons.Archive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = "Archivar años cerrados",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
        }

        val plan = state.plan
        when {
            state.isAnalyzing -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp)
                        .semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Analizando movimientos y saldos…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            state.isArchiving -> {
                val step = state.progressStep
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp)
                        .semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        },
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (step != null) {
                        val fraction = (step.stepIndex.toFloat() / step.totalSteps).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Paso ${step.stepIndex} de ${step.totalSteps}: ${step.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Preparando y verificando la planilla…",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "No cierres la app mientras se verifican y mueven las filas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            state.errorMessage != null && plan == null -> {
                ErrorBannerCard(message = state.errorMessage)
                Button(
                    onClick = onRetryAnalyze,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Reintentar análisis")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Cerrar")
                }
            }

            plan != null && plan.archivableYears.isEmpty() -> {
                if (state.errorMessage != null) {
                    ErrorBannerCard(message = state.errorMessage)
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Aún no hay años cerrados disponibles para archivar.",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() }
                        )
                        val activeLabel = if (plan.totalActiveCount == 1) {
                            "1 movimiento activo"
                        } else {
                            "${formatArchiveCount(plan.totalActiveCount)} movimientos activos"
                        }
                        val thresholdLabel = formatArchiveCount(
                            Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD
                        )
                        val detail = if (plan.isRecommended) {
                            "Tienes $activeLabel (sobre la referencia de $thresholdLabel), " +
                                "pero todavía no hay años cerrados hasta " +
                                "${plan.maxEligibleClosedYear} para mover."
                        } else {
                            "Tienes $activeLabel. Solo se habilita el archivado para años " +
                                "cerrados hasta ${plan.maxEligibleClosedYear} (en enero se " +
                                "protege diciembre anterior)."
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Cerrar")
                }
            }

            plan != null -> {
                if (state.errorMessage != null) {
                    ErrorBannerCard(message = state.errorMessage)
                }

                if (plan.isRecommended) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {},
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.semanticColors.warningContainer,
                            contentColor = MaterialTheme.semanticColors.onWarningContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.semanticColors.onWarningContainer,
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(20.dp)
                            )
                            Text(
                                text = "Tu planilla alcanzó " +
                                    "${formatArchiveCount(
                                        Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD
                                    )} o más filas. Recomendamos archivar años cerrados para " +
                                    "mantener una carga rápida.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.semanticColors.onWarningContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Año de corte",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() }
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        plan.archivableYears.forEach { summary ->
                            FilterChip(
                                selected = summary.year == plan.selectedCutoffYear,
                                onClick = { onSelectCutoffYear(summary.year) },
                                label = { Text("Hasta ${summary.year}") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Text(
                        text = "Incluye años cerrados hasta el corte elegido (en enero se " +
                            "protege diciembre anterior).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                ArchivePlanSummaryCard(plan = plan)

                ArchiveChecklistCard(blockers = plan.blockers)

                val moveCount = plan.movimientosToArchive.size
                val ctaLabel = if (moveCount == 1) {
                    "Archivar 1 movimiento"
                } else {
                    "Archivar ${formatArchiveCount(moveCount)} movimientos"
                }
                Button(
                    onClick = onRequestConfirm,
                    enabled = plan.canArchive,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = CuadraCasaIcons.Archive,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(ctaLabel)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("Cancelar")
                }
            }
        }
    }
}

@Composable
private fun ArchivePlanSummaryCard(plan: ArchivePlan) {
    val moveCount = plan.movimientosToArchive.size
    val remainingCount = plan.remainingMovimientos.size
    val moveText = if (moveCount == 1) {
        "Se moverá 1 movimiento"
    } else {
        "Se moverán ${formatArchiveCount(moveCount)} movimientos"
    }
    val remainingText = if (remainingCount == 1) {
        "Quedará 1 movimiento en Movimientos"
    } else {
        "Quedarán ${formatArchiveCount(remainingCount)} movimientos en Movimientos"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Resumen del corte",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Pestaña destino",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = plan.targetSheetTitle ?: "Sin selección",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = moveText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Gastos: ${formatArchiveCount(plan.archivedGastosCount)} · " +
                    "Ingresos: ${formatArchiveCount(plan.archivedIngresosCount)} · " +
                    "Transferencias: ${formatArchiveCount(plan.archivedTransferenciasCount)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = remainingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ArchiveChecklistCard(blockers: List<ArchiveBlocker>) {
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
                text = "Validaciones previas",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            if (blockers.isEmpty()) {
                ChecklistItemRow(
                    icon = Icons.Default.CheckCircle,
                    tint = MaterialTheme.semanticColors.positive,
                    text = "Pendientes sincronizados"
                )
                ChecklistItemRow(
                    icon = Icons.Default.CheckCircle,
                    tint = MaterialTheme.semanticColors.positive,
                    text = "Saldos globales y post-corte en \$0 (tolerancia ±\$1)"
                )
                ChecklistItemRow(
                    icon = Icons.Default.CheckCircle,
                    tint = MaterialTheme.semanticColors.positive,
                    text = "Repartos completos"
                )
            } else {
                blockers.forEach { blocker ->
                    val (icon, tint, message) = when (blocker) {
                        is ArchiveBlocker.PendingLocalMovimientos -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            if (blocker.count == 1) {
                                "Hay 1 movimiento pendiente por sincronizar antes de archivar."
                            } else {
                                "Hay ${formatArchiveCount(blocker.count)} movimientos pendientes " +
                                    "por sincronizar antes de archivar."
                            }
                        )

                        ArchiveBlocker.SyncInProgress -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            "Hay una sincronización en curso. Espera a que termine."
                        )

                        is ArchiveBlocker.MissingEqualSplitDetails -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            if (blocker.count == 1) {
                                "Falta confirmar el reparto en 1 gasto en partes iguales o " +
                                    "100% común."
                            } else {
                                "Falta confirmar el reparto en " +
                                    "${formatArchiveCount(blocker.count)} gastos en partes " +
                                    "iguales o 100% común."
                            }
                        )

                        is ArchiveBlocker.DuplicateUuids -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            if (blocker.count == 1) {
                                "Hay 1 ID_UUID repetido en Movimientos. Corrige la fila " +
                                    "duplicada en Google Sheets antes de archivar."
                            } else {
                                "Hay ${formatArchiveCount(blocker.count)} ID_UUID repetidos en " +
                                    "Movimientos. Corrige las filas duplicadas en Google Sheets " +
                                    "antes de archivar."
                            }
                        )

                        is ArchiveBlocker.UnsettledGlobalBalance -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            "Hay saldos abiertos (hasta " +
                                "${ValidationUtils.formatClp(blocker.maxAbsBalanceClp)}). " +
                                "Salda las cuentas antes de archivar."
                        )

                        is ArchiveBlocker.CrossYearSettlementBalance -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            "Hay deudas cruzadas entre años (saldo restante hasta " +
                                "${ValidationUtils.formatClp(blocker.maxAbsBalanceClp)}). " +
                                "Incluye el año donde se saldaron o deja la cuenta en \$0."
                        )

                        ArchiveBlocker.NoArchivableYears -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            "No hay años cerrados elegibles para archivar."
                        )

                        ArchiveBlocker.NoMovimientosInSelection -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            "No hay movimientos en el rango seleccionado."
                        )
                    }
                    ChecklistItemRow(icon = icon, tint = tint, text = message)
                }
            }
        }
    }
}

@Composable
private fun ChecklistItemRow(icon: ImageVector, tint: Color, text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(20.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun samplePreviewMovimiento(id: String, fecha: String, mesAnio: String) = Movimiento(
    idUuid = id,
    fecha = fecha,
    mesAnio = mesAnio,
    pagadoPor = "ana@example.com",
    categoria = "Supermercado",
    descripcion = "Compra ejemplo",
    moneda = Moneda.CLP,
    montoOriginal = 25000.0,
    tipoCambio = 1.0,
    montoClp = 25000L,
    modoReparto = ModoReparto.IGUALES,
    detalleRepartoJson = """{"ana@example.com":50,"luis@example.com":50}""",
    registradoPor = "ana@example.com",
    tipoMovimiento = TipoMovimiento.GASTO
)

@Preview(name = "Archivado listo")
@Composable
private fun ArchiveHistoryReadyPreview() {
    val plan = ArchivePlan(
        totalActiveCount = 8_420,
        isRecommended = true,
        maxEligibleClosedYear = 2024,
        archivableYears = listOf(
            ArchiveYearSummary(
                year = 2023,
                count = 1_950,
                gastosCount = 1_620,
                ingresosCount = 190,
                transferenciasCount = 140
            ),
            ArchiveYearSummary(
                year = 2024,
                count = 2_260,
                gastosCount = 1_900,
                ingresosCount = 210,
                transferenciasCount = 150
            )
        ),
        selectedCutoffYear = 2024,
        targetSheetTitle = "Historico_2023_2024",
        movimientosToArchive = listOf(
            samplePreviewMovimiento("m-1", "2023-05-12", "2023-05"),
            samplePreviewMovimiento("m-2", "2024-08-03", "2024-08")
        ),
        remainingMovimientos = listOf(
            samplePreviewMovimiento("m-3", "2025-02-10", "2025-02")
        ),
        remainingLiquidacion = LiquidacionData(
            saldos = listOf(
                SaldoIntegrante("ana@example.com", 0L, 0L, 0L),
                SaldoIntegrante("luis@example.com", 0L, 0L, 0L)
            ),
            transferencias = emptyList()
        ),
        blockers = emptyList(),
        archivedGastosCount = 3_520,
        archivedIngresosCount = 400,
        archivedTransferenciasCount = 290
    )
    CuadraCasaTheme(dynamicColor = false) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.extraLarge
        ) {
            ArchiveHistorySheetContent(
                state = ArchiveHistoryUiState(isOpen = true, plan = plan),
                onSelectCutoffYear = {},
                onRequestConfirm = {},
                onRetryAnalyze = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(name = "Archivado bloqueado")
@Composable
private fun ArchiveHistoryBlockedPreview() {
    val unsettled = listOf(
        SaldoIntegrante("ana@example.com", 120_000L, 60_000L, 60_000L),
        SaldoIntegrante("luis@example.com", 0L, 60_000L, -60_000L)
    )
    val plan = ArchivePlan(
        totalActiveCount = 4_120,
        isRecommended = false,
        maxEligibleClosedYear = 2024,
        archivableYears = listOf(
            ArchiveYearSummary(
                year = 2023,
                count = 1_450,
                gastosCount = 1_200,
                ingresosCount = 150,
                transferenciasCount = 100
            ),
            ArchiveYearSummary(
                year = 2024,
                count = 1_670,
                gastosCount = 1_400,
                ingresosCount = 170,
                transferenciasCount = 100
            )
        ),
        selectedCutoffYear = 2023,
        targetSheetTitle = "Historico_2023",
        movimientosToArchive = listOf(
            samplePreviewMovimiento("m-1", "2023-12-28", "2023-12")
        ),
        remainingMovimientos = listOf(
            samplePreviewMovimiento("m-2", "2024-01-05", "2024-01")
        ),
        remainingLiquidacion = LiquidacionData(
            saldos = unsettled,
            transferencias = emptyList()
        ),
        blockers = listOf(
            ArchiveBlocker.CrossYearSettlementBalance(
                maxAbsBalanceClp = 60_000L,
                remainingUnsettledMembers = unsettled
            )
        ),
        archivedGastosCount = 1_200,
        archivedIngresosCount = 150,
        archivedTransferenciasCount = 100
    )
    CuadraCasaTheme(dynamicColor = false) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.extraLarge
        ) {
            ArchiveHistorySheetContent(
                state = ArchiveHistoryUiState(isOpen = true, plan = plan),
                onSelectCutoffYear = {},
                onRequestConfirm = {},
                onRetryAnalyze = {},
                onDismiss = {}
            )
        }
    }
}
