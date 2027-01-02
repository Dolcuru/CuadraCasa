package cl.cuadracasa.app.ui.balances

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.SettlementShareFormatter
import cl.cuadracasa.app.domain.model.SaldosSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.components.CenteredLoadingState
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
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
            is SettlementConfirmation.Single -> SingleSettlementConfirmDialog(
                transferencia = confirm.transferencia,
                displayNameFor = uiState::displayNameFor,
                onConfirm = {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    viewModel.settleTransfer(confirm.transferencia)
                    pendingConfirmToken = null
                },
                onDismiss = { pendingConfirmToken = null }
            )

            is SettlementConfirmation.All -> AllSettlementsConfirmDialog(
                transferencias = confirm.transferencias,
                displayNameFor = uiState::displayNameFor,
                onConfirm = {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    viewModel.settleAllTransfers()
                    pendingConfirmToken = null
                },
                onDismiss = { pendingConfirmToken = null }
            )
        }
    }

    if (showEqualSplitConfirm && uiState.missingEqualSplitCount > 0) {
        EqualSplitConfirmDialog(
            missingEqualSplitCount = uiState.missingEqualSplitCount,
            activeMembersCount = uiState.activeMembersCount,
            onConfirm = {
                showEqualSplitConfirm = false
                viewModel.applyEqualSplitFallback()
            },
            onDismiss = { showEqualSplitConfirm = false }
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
        if (isInitialLoading) {
            CenteredLoadingState(message = stringResource(R.string.saldos_loading))
        } else {
            SaldosMovimientosContent(
                uiState = uiState,
                isExpanded = isExpanded,
                sectionLayout = sectionLayout,
                onShareSettlement = shareSettlement,
                onRequestEqualSplitConfirm = { showEqualSplitConfirm = true },
                onSettleSingle = {
                    pendingConfirmToken = settlementKey(it.deudor, it.acreedor, it.montoClp)
                },
                onSettleAll = { pendingConfirmToken = CONFIRM_ALL_TOKEN },
                onMemberClick = onMemberClick,
                onFilterSelected = viewModel::onFilterSelected,
                onNavigateToRegistrar = onNavigateToRegistrar
            )
        }
    }
}

@Composable
internal fun SaldosMovimientosContent(
    uiState: SaldosMovimientosUiState,
    isExpanded: Boolean = rememberIsExpandedWidth(),
    sectionLayout: SectionLayout<SaldosSection> = SectionLayout(SaldosSection.entries),
    onShareSettlement: () -> Unit = {},
    onRequestEqualSplitConfirm: () -> Unit = {},
    onSettleSingle: (TransferenciaSugerida) -> Unit = {},
    onSettleAll: () -> Unit = {},
    onMemberClick: (email: String) -> Unit = {},
    onFilterSelected: (MovimientoFilter) -> Unit = {},
    onNavigateToRegistrar: () -> Unit = {}
) {
    val visibleSections = sectionLayout.visibleSections
    val settlementVisible = visibleSections.filter { it != SaldosSection.MOVIMIENTOS }
    val showMovements = SaldosSection.MOVIMIENTOS in visibleSections

    if (isExpanded && showMovements && settlementVisible.isNotEmpty()) {
        SaldosExpandedColumns(
            uiState = uiState,
            settlementVisible = settlementVisible,
            movementsFirst = visibleSections.first() == SaldosSection.MOVIMIENTOS,
            onShareSettlement = onShareSettlement,
            onRequestEqualSplitConfirm = onRequestEqualSplitConfirm,
            onSettleSingle = onSettleSingle,
            onSettleAll = onSettleAll,
            onMemberClick = onMemberClick,
            onFilterSelected = onFilterSelected,
            onNavigateToRegistrar = onNavigateToRegistrar
        )
    } else {
        val stackCompact = rememberShouldStackCompact()
        AdaptiveContentContainer(maxWidth = 840.dp) {
            val bottomNavInset = LocalBottomNavigationInsetPadding.current
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp + bottomNavInset
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                saldosHeaderItems(
                    uiState = uiState,
                    onShareSettlement = onShareSettlement,
                    onRequestEqualSplitConfirm = onRequestEqualSplitConfirm
                )
                visibleSections.forEachIndexed { index, section ->
                    when (section) {
                        SaldosSection.TRANSFERENCIAS -> transferenciasSectionItems(
                            uiState = uiState,
                            onSettleSingle = onSettleSingle,
                            onSettleAll = onSettleAll
                        )

                        SaldosSection.SALDOS_INTEGRANTES -> saldosIntegrantesSectionItems(
                            uiState = uiState,
                            onMemberClick = onMemberClick
                        )

                        SaldosSection.MOVIMIENTOS -> movementsSectionItems(
                            uiState = uiState,
                            showLeadingDivider = index > 0,
                            stackCompact = stackCompact,
                            onFilterSelected = onFilterSelected,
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

@Composable
private fun SaldosExpandedColumns(
    uiState: SaldosMovimientosUiState,
    settlementVisible: List<SaldosSection>,
    movementsFirst: Boolean,
    onShareSettlement: () -> Unit,
    onRequestEqualSplitConfirm: () -> Unit,
    onSettleSingle: (TransferenciaSugerida) -> Unit,
    onSettleAll: () -> Unit,
    onMemberClick: (email: String) -> Unit,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onNavigateToRegistrar: () -> Unit
) {
    AdaptiveContentContainer(maxWidth = 1200.dp) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val bottomNavInset = LocalBottomNavigationInsetPadding.current
            val paneContentPadding = PaddingValues(
                top = 16.dp,
                bottom = 16.dp + bottomNavInset
            )
            val settlementPane: @Composable (Modifier) -> Unit = { mod ->
                LazyColumn(
                    modifier = mod,
                    contentPadding = paneContentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    saldosHeaderItems(
                        uiState = uiState,
                        onShareSettlement = onShareSettlement,
                        onRequestEqualSplitConfirm = onRequestEqualSplitConfirm
                    )
                    settlementVisible.forEach { section ->
                        when (section) {
                            SaldosSection.TRANSFERENCIAS -> transferenciasSectionItems(
                                uiState = uiState,
                                onSettleSingle = onSettleSingle,
                                onSettleAll = onSettleAll
                            )

                            SaldosSection.SALDOS_INTEGRANTES -> saldosIntegrantesSectionItems(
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
                val stackCompact = rememberShouldStackCompact()
                LazyColumn(
                    modifier = mod,
                    contentPadding = paneContentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    movementsSectionItems(
                        uiState = uiState,
                        showLeadingDivider = false,
                        stackCompact = stackCompact,
                        onFilterSelected = onFilterSelected,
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
}
