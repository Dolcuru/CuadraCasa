package cl.cuadracasa.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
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
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.semanticColors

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
                text = stringResource(R.string.archive_card_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.archive_card_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (pendingCount > 0) {
                val pendingText = pluralStringResource(
                    R.plurals.archive_card_pending_warning,
                    pendingCount,
                    formatArchiveCount(pendingCount)
                )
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
                Text(stringResource(R.string.archive_card_cta))
            }
        }
    }
}

@Composable
internal fun ArchivePlanSummaryCard(plan: ArchivePlan) {
    val moveCount = plan.movimientosToArchive.size
    val remainingCount = plan.remainingMovimientos.size
    val moveText = pluralStringResource(
        R.plurals.archive_summary_will_move,
        moveCount,
        formatArchiveCount(moveCount)
    )
    val remainingText = pluralStringResource(
        R.plurals.archive_summary_will_remain,
        remainingCount,
        formatArchiveCount(remainingCount)
    )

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
                text = stringResource(R.string.archive_summary_heading),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.archive_summary_target_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = plan.targetSheetTitle
                        ?: stringResource(R.string.archive_summary_no_selection),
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
                text = stringResource(
                    R.string.archive_summary_breakdown,
                    formatArchiveCount(plan.archivedGastosCount),
                    formatArchiveCount(plan.archivedIngresosCount),
                    formatArchiveCount(plan.archivedTransferenciasCount)
                ),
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
internal fun ArchiveChecklistCard(blockers: List<ArchiveBlocker>) {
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
                text = stringResource(R.string.archive_checklist_heading),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            if (blockers.isEmpty()) {
                ChecklistItemRow(
                    icon = Icons.Default.CheckCircle,
                    tint = MaterialTheme.semanticColors.positive,
                    text = stringResource(R.string.archive_check_pending_ok)
                )
                ChecklistItemRow(
                    icon = Icons.Default.CheckCircle,
                    tint = MaterialTheme.semanticColors.positive,
                    text = stringResource(R.string.archive_check_balances_ok)
                )
                ChecklistItemRow(
                    icon = Icons.Default.CheckCircle,
                    tint = MaterialTheme.semanticColors.positive,
                    text = stringResource(R.string.archive_check_splits_ok)
                )
            } else {
                blockers.forEach { blocker ->
                    val (icon, tint, message) = when (blocker) {
                        is ArchiveBlocker.PendingLocalMovimientos -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            pluralStringResource(
                                R.plurals.archive_blocker_pending,
                                blocker.count,
                                formatArchiveCount(blocker.count)
                            )
                        )

                        ArchiveBlocker.SyncInProgress -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            stringResource(R.string.archive_blocker_sync_in_progress)
                        )

                        is ArchiveBlocker.MissingEqualSplitDetails -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            pluralStringResource(
                                R.plurals.archive_blocker_missing_splits,
                                blocker.count,
                                formatArchiveCount(blocker.count)
                            )
                        )

                        is ArchiveBlocker.DuplicateUuids -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            pluralStringResource(
                                R.plurals.archive_blocker_duplicate_uuids,
                                blocker.count,
                                formatArchiveCount(blocker.count)
                            )
                        )

                        is ArchiveBlocker.UnsettledGlobalBalance -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            stringResource(
                                R.string.archive_blocker_unsettled_global,
                                ValidationUtils.formatClp(blocker.maxAbsBalanceClp)
                            )
                        )

                        is ArchiveBlocker.CrossYearSettlementBalance -> Triple(
                            CuadraCasaIcons.ErrorOutline,
                            MaterialTheme.semanticColors.negative,
                            stringResource(
                                R.string.archive_blocker_cross_year,
                                ValidationUtils.formatClp(blocker.maxAbsBalanceClp)
                            )
                        )

                        ArchiveBlocker.NoArchivableYears -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            stringResource(R.string.archive_blocker_no_years)
                        )

                        ArchiveBlocker.NoMovimientosInSelection -> Triple(
                            Icons.Default.Warning,
                            MaterialTheme.semanticColors.warning,
                            stringResource(R.string.archive_blocker_no_selection)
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
