package cl.cuadracasa.app.ui.balances

import android.content.Intent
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.SettlementShareFormatter
import cl.cuadracasa.app.domain.model.SaldosSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.components.CenteredLoadingState
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.summary.formatSignedClp
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlinx.coroutines.launch

private sealed interface SettlementConfirmation {
    data class Single(val transferencia: TransferenciaSugerida) : SettlementConfirmation
    data class All(val transferencias: List<TransferenciaSugerida>) : SettlementConfirmation
}

private const val CONFIRM_ALL_TOKEN = "ALL"

@Composable
fun SaldosMovimientosScreen(
    onShowSnackbar: (String) -> Unit,
    onNavigateToRegistrar: () -> Unit = {},
    onMemberClick: (String) -> Unit = {},
    sectionLayout: SectionLayout<SaldosSection> = SectionLayout(SaldosSection.entries),
    viewModel: SaldosMovimientosViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isExpanded = rememberIsExpandedWidth()
    var pendingConfirmToken by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingConfirm: SettlementConfirmation? = when (val token = pendingConfirmToken) {
        null -> null

        CONFIRM_ALL_TOKEN ->
            uiState.actionableTransfers
                .takeIf { it.isNotEmpty() }
                ?.let(SettlementConfirmation::All)

        else ->
            uiState.actionableTransfers
                .firstOrNull { settlementKey(it.deudor, it.acreedor, it.montoClp) == token }
                ?.let(SettlementConfirmation::Single)
    }
    var showEqualSplitConfirm by rememberSaveable { mutableStateOf(false) }

    val shareSubject = stringResource(R.string.saldos_share_subject)
    val shareChooserTitle = stringResource(R.string.saldos_share_chooser_title)
    val shareNoAppMsg = stringResource(R.string.saldos_share_no_app)

    val shareSettlement: () -> Unit = {
        val monthLabel = ResumenCalculator.formatMonthLabel(DateTimeUtils.currentMonthSantiago())
        val text = SettlementShareFormatter.format(
            liquidacion = uiState.liquidacion,
            monthLabel = monthLabel,
            displayNameFor = uiState::displayNameFor
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, shareSubject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent, shareChooserTitle))
        }.onFailure {
            onShowSnackbar(shareNoAppMsg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refresh(force = false)
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
    }

    pendingConfirm?.let { confirm ->
        when (confirm) {
            is SettlementConfirmation.Single -> {
                val t = confirm.transferencia
                val remitente = uiState.displayNameFor(t.deudor)
                val receptor = uiState.displayNameFor(t.acreedor)
                AlertDialog(
                    onDismissRequest = { pendingConfirmToken = null },
                    title = { Text(stringResource(R.string.saldos_settle_single_title)) },
                    text = {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            Text(
                                text = stringResource(
                                    R.string.saldos_settle_single_message,
                                    remitente,
                                    receptor,
                                    ValidationUtils.formatClp(t.montoClp)
                                )
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                viewModel.settleTransfer(t)
                                pendingConfirmToken = null
                            }
                        ) {
                            Text(stringResource(R.string.saldos_settle_single_confirm))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingConfirmToken = null }) {
                            Text(stringResource(R.string.common_cancel))
                        }
                    }
                )
            }

            is SettlementConfirmation.All -> {
                val totalClp = confirm.transferencias.sumOf { it.montoClp }
                AlertDialog(
                    onDismissRequest = { pendingConfirmToken = null },
                    title = { Text(stringResource(R.string.saldos_settle_all_title)) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val transferCountText = pluralStringResource(
                                R.plurals.saldos_settle_all_transfer_count,
                                confirm.transferencias.size,
                                confirm.transferencias.size
                            )
                            Text(
                                text = stringResource(
                                    R.string.saldos_settle_all_intro,
                                    transferCountText,
                                    ValidationUtils.formatClp(totalClp)
                                ),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            confirm.transferencias.forEach { t ->
                                Text(
                                    text = stringResource(
                                        R.string.saldos_settle_all_item,
                                        uiState.displayNameFor(t.deudor),
                                        uiState.displayNameFor(t.acreedor),
                                        ValidationUtils.formatClp(t.montoClp)
                                    ),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                viewModel.settleAllTransfers()
                                pendingConfirmToken = null
                            }
                        ) {
                            Text(stringResource(R.string.saldos_settle_all_confirm))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingConfirmToken = null }) {
                            Text(stringResource(R.string.common_cancel))
                        }
                    }
                )
            }
        }
    }

    if (showEqualSplitConfirm && uiState.missingEqualSplitCount > 0) {
        val countLabel = pluralStringResource(
            R.plurals.saldos_equal_split_old_expenses,
            uiState.missingEqualSplitCount,
            uiState.missingEqualSplitCount
        )
        val membersLabel = pluralStringResource(
            R.plurals.saldos_equal_split_members,
            uiState.activeMembersCount,
            uiState.activeMembersCount
        )
        AlertDialog(
            onDismissRequest = { showEqualSplitConfirm = false },
            title = { Text(stringResource(R.string.saldos_equal_split_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = stringResource(
                            R.string.saldos_equal_split_message,
                            membersLabel,
                            countLabel
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEqualSplitConfirm = false
                        viewModel.applyEqualSplitFallback()
                    }
                ) {
                    Text(stringResource(R.string.saldos_equal_split_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEqualSplitConfirm = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    val isInitialLoading = uiState.isLoading &&
        uiState.movimientos.isEmpty() &&
        uiState.liquidacion.saldos.isEmpty()

    PullToRefreshBox(
        isRefreshing = uiState.isLoading && !isInitialLoading,
        onRefresh = { viewModel.refresh() },
        modifier = Modifier.fillMaxSize()
    ) {
        val visibleSections = sectionLayout.visibleSections
        val settlementVisible = visibleSections.filter { it != SaldosSection.MOVIMIENTOS }
        val showMovements = SaldosSection.MOVIMIENTOS in visibleSections

        if (isInitialLoading) {
            CenteredLoadingState(message = stringResource(R.string.saldos_loading))
        } else if (isExpanded && showMovements && settlementVisible.isNotEmpty()) {
            val movementsFirst = visibleSections.first() == SaldosSection.MOVIMIENTOS
            AdaptiveContentContainer(maxWidth = 1200.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val settlementPane: @Composable (Modifier) -> Unit = { mod ->
                        LazyColumn(
                            modifier = mod,
                            contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            saldosHeaderItems(
                                uiState = uiState,
                                onShareSettlement = shareSettlement,
                                onRequestEqualSplitConfirm = { showEqualSplitConfirm = true }
                            )
                            settlementVisible.forEach { section ->
                                when (section) {
                                    SaldosSection.TRANSFERENCIAS -> transferenciasSectionItems(
                                        uiState = uiState,
                                        onSettleSingle = {
                                            pendingConfirmToken = settlementKey(
                                                it.deudor,
                                                it.acreedor,
                                                it.montoClp
                                            )
                                        },
                                        onSettleAll = {
                                            pendingConfirmToken = CONFIRM_ALL_TOKEN
                                        }
                                    )

                                    SaldosSection.SALDOS_INTEGRANTES ->
                                        saldosIntegrantesSectionItems(
                                            uiState = uiState,
                                            onMemberClick = onMemberClick
                                        )

                                    SaldosSection.MOVIMIENTOS -> Unit
                                }
                            }
                            item(key = "saldos_settlement_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                    val movementsPane: @Composable (Modifier) -> Unit = { mod ->
                        LazyColumn(
                            modifier = mod,
                            contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            movementsSectionItems(
                                uiState = uiState,
                                showLeadingDivider = false,
                                onFilterSelected = viewModel::onFilterSelected,
                                onNavigateToRegistrar = onNavigateToRegistrar
                            )
                            item(key = "saldos_movements_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }

                    if (movementsFirst) {
                        movementsPane(Modifier.weight(0.55f))
                        settlementPane(Modifier.weight(0.45f))
                    } else {
                        settlementPane(Modifier.weight(0.45f))
                        movementsPane(Modifier.weight(0.55f))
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
                    saldosHeaderItems(
                        uiState = uiState,
                        onShareSettlement = shareSettlement,
                        onRequestEqualSplitConfirm = { showEqualSplitConfirm = true }
                    )
                    visibleSections.forEachIndexed { index, section ->
                        when (section) {
                            SaldosSection.TRANSFERENCIAS -> transferenciasSectionItems(
                                uiState = uiState,
                                onSettleSingle = {
                                    pendingConfirmToken = settlementKey(
                                        it.deudor,
                                        it.acreedor,
                                        it.montoClp
                                    )
                                },
                                onSettleAll = {
                                    pendingConfirmToken = CONFIRM_ALL_TOKEN
                                }
                            )

                            SaldosSection.SALDOS_INTEGRANTES -> saldosIntegrantesSectionItems(
                                uiState = uiState,
                                onMemberClick = onMemberClick
                            )

                            SaldosSection.MOVIMIENTOS -> movementsSectionItems(
                                uiState = uiState,
                                showLeadingDivider = index > 0,
                                onFilterSelected = viewModel::onFilterSelected,
                                onNavigateToRegistrar = onNavigateToRegistrar
                            )
                        }
                    }
                    item(key = "saldos_bottom_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

private fun LazyListScope.saldosHeaderItems(
    uiState: SaldosMovimientosUiState,
    onShareSettlement: () -> Unit,
    onRequestEqualSplitConfirm: () -> Unit
) {
    item(key = "saldos_header", contentType = "header") {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.saldos_header_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            if (uiState.liquidacion.saldos.isNotEmpty() ||
                uiState.liquidacion.transferencias.isNotEmpty()
            ) {
                TextButton(
                    onClick = onShareSettlement,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.saldos_share_action))
                }
            }
        }
    }

    uiState.errorMessage?.let { error ->
        item(key = "saldos_error", contentType = "error_banner") {
            ErrorBannerCard(message = error)
        }
    }

    if (uiState.missingEqualSplitCount > 0) {
        item(key = "saldos_missing_equal_split", contentType = "warning_card") {
            val titleText = pluralStringResource(
                R.plurals.saldos_missing_equal_split_title,
                uiState.missingEqualSplitCount,
                uiState.missingEqualSplitCount
            )
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.semanticColors.warningContainer,
                    contentColor = MaterialTheme.semanticColors.onWarningContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Text(
                        text = stringResource(R.string.saldos_missing_equal_split_body),
                        style = MaterialTheme.typography.bodySmall
                    )
                    FilledTonalButton(
                        onClick = onRequestEqualSplitConfirm,
                        enabled = !uiState.isApplyingEqualSplitFallback,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.semanticColors.warning
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        if (uiState.isApplyingEqualSplitFallback) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(stringResource(R.string.saldos_missing_equal_split_applying))
                        } else {
                            Text(stringResource(R.string.saldos_missing_equal_split_action))
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.transferenciasSectionItems(
    uiState: SaldosMovimientosUiState,
    onSettleSingle: (TransferenciaSugerida) -> Unit,
    onSettleAll: () -> Unit
) {
    // Sección 1: Transferencias sugeridas (quién le debe cuánto a quién)
    item(key = "saldos_transferencias", contentType = "transfers_card") {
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.demo_saldos_transfers_title),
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
                            text = stringResource(R.string.saldos_all_settled),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    val stackTransfers = LocalDensity.current.fontScale >= 1.35f
                    uiState.liquidacion.transferencias.forEach { t ->
                        val isPending = uiState.isPendingSettlement(t)
                        val transferInfo: @Composable (Modifier) -> Unit = { mod ->
                            Column(
                                modifier = mod.semantics(mergeDescendants = true) {},
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                                        contentDescription = stringResource(
                                            R.string.demo_saldos_pays_to_a11y
                                        ),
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
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                        val settleButton: @Composable (Modifier) -> Unit = { mod ->
                            FilledTonalButton(
                                onClick = { onSettleSingle(t) },
                                enabled = !uiState.isSettling && !isPending,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    contentColor = MaterialTheme.colorScheme.primary
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                shape = MaterialTheme.shapes.medium,
                                modifier = mod.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    stringResource(
                                        if (isPending) {
                                            R.string.movimiento_card_pending_badge
                                        } else {
                                            R.string.saldos_settle_action
                                        }
                                    )
                                )
                            }
                        }
                        if (stackTransfers) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                transferInfo(Modifier.fillMaxWidth())
                                settleButton(Modifier.fillMaxWidth())
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                transferInfo(Modifier.weight(1f))
                                settleButton(Modifier)
                            }
                        }
                    }

                    val actionableCount = uiState.actionableTransfers.size
                    if (uiState.liquidacion.transferencias.size >= 2 && actionableCount >= 2) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)
                        )
                        Button(
                            onClick = onSettleAll,
                            enabled = !uiState.isSettling,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.saldos_settle_all_count,
                                    actionableCount
                                ),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.saldosIntegrantesSectionItems(
    uiState: SaldosMovimientosUiState,
    onMemberClick: (String) -> Unit
) {
    // Sección 2: Saldos por integrante agrupados en una sola superficie tonal
    if (uiState.liquidacion.saldos.isNotEmpty()) {
        item(key = "saldos_integrantes_header", contentType = "members_header") {
            Text(
                text = stringResource(R.string.saldos_by_member_heading),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
        }
        item(key = "saldos_integrantes_card", contentType = "members_card") {
            val semanticColors = MaterialTheme.semanticColors
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    uiState.liquidacion.saldos.forEachIndexed { index, saldo ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        val saldoColor = when {
                            saldo.saldoNetoClp > 0L -> semanticColors.positive
                            saldo.saldoNetoClp < 0L -> semanticColors.negative
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val saldoTag = when {
                            saldo.saldoNetoClp > 0L ->
                                stringResource(R.string.demo_saldos_tag_positive)

                            saldo.saldoNetoClp < 0L ->
                                stringResource(R.string.demo_saldos_tag_negative)

                            else -> stringResource(R.string.demo_saldos_tag_even)
                        }
                        val stackMemberRow = rememberShouldStackCompact()
                        val memberName = uiState.displayNameFor(saldo.integrante)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(
                                    onClickLabel = stringResource(
                                        R.string.saldos_member_click_a11y,
                                        memberName
                                    ),
                                    onClick = { onMemberClick(saldo.integrante) }
                                )
                                .semantics(mergeDescendants = true) {}
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (stackMemberRow) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = memberName,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.demo_saldos_tag_amount,
                                        saldoTag,
                                        formatSignedClp(saldo.saldoNetoClp)
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = saldoColor
                                )
                                Text(
                                    text = stringResource(
                                        R.string.demo_saldos_paid,
                                        ValidationUtils.formatClp(saldo.pagadoClp)
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(
                                        R.string.demo_saldos_share,
                                        ValidationUtils.formatClp(saldo.correspondeClp)
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = memberName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.demo_saldos_tag_amount,
                                            saldoTag,
                                            formatSignedClp(saldo.saldoNetoClp)
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = saldoColor,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.demo_saldos_paid,
                                            ValidationUtils.formatClp(saldo.pagadoClp)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.demo_saldos_share,
                                            ValidationUtils.formatClp(saldo.correspondeClp)
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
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
        }
    }
}

private fun LazyListScope.movementsSectionItems(
    uiState: SaldosMovimientosUiState,
    showLeadingDivider: Boolean,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onNavigateToRegistrar: () -> Unit
) {
    item(key = "saldos_movements_header", contentType = "movements_header") {
        if (showLeadingDivider) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        }
        Text(
            text = stringResource(
                R.string.saldos_recent_movements_heading,
                uiState.filteredMovimientos.size
            ),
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
        item(key = "empty_movimientos", contentType = "empty_state") {
            val isFiltered = uiState.selectedFilter != MovimientoFilter.TODOS
            val emptyText = stringResource(
                when (uiState.selectedFilter) {
                    MovimientoFilter.TODOS -> R.string.saldos_empty_all
                    MovimientoFilter.GASTOS -> R.string.saldos_empty_expenses
                    MovimientoFilter.INGRESOS -> R.string.saldos_empty_incomes
                    MovimientoFilter.TRANSFERENCIAS -> R.string.saldos_empty_transfers
                }
            )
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
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = emptyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (isFiltered) {
                        FilledTonalButton(
                            onClick = { onFilterSelected(MovimientoFilter.TODOS) },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.saldos_view_all))
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onNavigateToRegistrar,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.datos_register_movement))
                        }
                    }
                }
            }
        }
    } else {
        val movimientoKeys = uiState.filteredMovimientoKeys
        itemsIndexed(
            items = displayedMovimientos,
            key = { index, _ -> movimientoKeys[index] },
            contentType = { _, _ -> "movimiento_card" }
        ) { _, mov ->
            MovimientoCard(
                movimiento = mov,
                payerDisplayName = uiState.displayNameFor(mov.pagadoPor),
                recipientDisplayName = uiState.recipientDisplayNameFor(mov)
            )
        }
    }
}
