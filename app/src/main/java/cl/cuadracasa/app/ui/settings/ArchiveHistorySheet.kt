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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.domain.logic.ArchivePlan
import cl.cuadracasa.app.domain.logic.ArchiveProgressStep
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.semanticColors
import java.text.NumberFormat
import java.util.Locale

private val ARCHIVE_COUNT_FORMAT: ThreadLocal<NumberFormat> = ThreadLocal.withInitial {
    NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CL"))
}

internal fun formatArchiveCount(count: Int): String =
    requireNotNull(ARCHIVE_COUNT_FORMAT.get()).format(count)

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
    val canConfirmArchive = activePlan != null && activePlan.canArchive && !state.isArchiving
    if (showConfirmDialog && canConfirmArchive) {
        ArchiveConfirmDialog(
            activePlan = activePlan,
            onConfirm = {
                showConfirmDialog = false
                onConfirmArchive()
            },
            onDismiss = { showConfirmDialog = false }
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
private fun ArchiveConfirmDialog(
    activePlan: ArchivePlan,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val moveCount = activePlan.movimientosToArchive.size
    val moveLabel = pluralStringResource(
        R.plurals.archive_movement_count,
        moveCount,
        formatArchiveCount(moveCount)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.archive_confirm_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.archive_confirm_body_main,
                        moveLabel,
                        activePlan.targetSheetTitle.orEmpty()
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.archive_confirm_body_budget),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.archive_confirm_body_settlement),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.archive_confirm_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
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
                text = stringResource(R.string.archive_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
        }

        val plan = state.plan
        when {
            state.isAnalyzing -> ArchiveAnalyzingState()

            state.isArchiving -> ArchiveProgressState(step = state.progressStep)

            state.errorMessage != null && plan == null -> {
                ErrorBannerCard(message = state.errorMessage)
                Button(
                    onClick = onRetryAnalyze,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.archive_retry_analyze))
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.common_close))
                }
            }

            plan != null && plan.archivableYears.isEmpty() -> {
                if (state.errorMessage != null) {
                    ErrorBannerCard(message = state.errorMessage)
                }
                ArchiveNoYearsCard(plan = plan)
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.common_close))
                }
            }

            plan != null -> {
                ArchivePlanReadyBody(
                    plan = plan,
                    errorMessage = state.errorMessage,
                    onSelectCutoffYear = onSelectCutoffYear,
                    onRequestConfirm = onRequestConfirm,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

@Composable
private fun ArchiveAnalyzingState() {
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
            text = stringResource(R.string.archive_analyzing),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ArchiveProgressState(step: ArchiveProgressStep?) {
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
                text = stringResource(
                    R.string.archive_progress_step,
                    step.stepIndex,
                    step.totalSteps,
                    step.label
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = stringResource(R.string.archive_progress_preparing),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = stringResource(R.string.archive_progress_do_not_close),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ArchiveNoYearsCard(plan: ArchivePlan) {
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
                text = stringResource(R.string.archive_no_years_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() }
            )
            val activeLabel = pluralStringResource(
                R.plurals.archive_active_movements,
                plan.totalActiveCount,
                formatArchiveCount(plan.totalActiveCount)
            )
            val thresholdLabel = formatArchiveCount(Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD)
            val detail = if (plan.isRecommended) {
                stringResource(
                    R.string.archive_no_years_recommended,
                    activeLabel,
                    thresholdLabel,
                    plan.maxEligibleClosedYear
                )
            } else {
                stringResource(
                    R.string.archive_no_years_normal,
                    activeLabel,
                    plan.maxEligibleClosedYear
                )
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ArchivePlanReadyBody(
    plan: ArchivePlan,
    errorMessage: String?,
    onSelectCutoffYear: (Int) -> Unit,
    onRequestConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (errorMessage != null) {
        ErrorBannerCard(message = errorMessage)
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
                    text = stringResource(
                        R.string.archive_recommended_banner,
                        formatArchiveCount(Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.semanticColors.onWarningContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.archive_cutoff_heading),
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
                    label = { Text(stringResource(R.string.archive_cutoff_chip, summary.year)) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        Text(
            text = stringResource(R.string.archive_cutoff_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    ArchivePlanSummaryCard(plan = plan)

    ArchiveChecklistCard(blockers = plan.blockers)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val moveCount = plan.movimientosToArchive.size
        val ctaLabel = pluralStringResource(
            R.plurals.archive_cta_button,
            moveCount,
            formatArchiveCount(moveCount)
        )
        Button(
            onClick = onRequestConfirm,
            enabled = plan.canArchive,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .widthIn(max = 320.dp)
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
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Text(stringResource(R.string.common_cancel))
        }
    }
}
