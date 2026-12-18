package cl.cuadracasa.app.ui.balances

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.ResumenCalculator
import cl.cuadracasa.app.domain.logic.SettlementShareFormatter
import cl.cuadracasa.app.domain.model.SaldosSection
import cl.cuadracasa.app.domain.model.SectionLayout
import cl.cuadracasa.app.domain.model.TransferenciaSugerida
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.MovimientoCard
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.rememberIsExpandedWidth
import cl.cuadracasa.app.ui.theme.semanticColors

private sealed interface SettlementConfirmation {
    data class Single(val transferencia: TransferenciaSugerida) : SettlementConfirmation
    data class All(val transferencias: List<TransferenciaSugerida>) : SettlementConfirmation
}

@Composable
fun SaldosMovimientosScreen(
    onShowSnackbar: (String) -> Unit,
    onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
    onNavigateToRegistrar: () -> Unit = {},
    onMemberClick: (String) -> Unit = {},
    sectionLayout: SectionLayout<SaldosSection> = SectionLayout(SaldosSection.entries),
    viewModel: SaldosMovimientosViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isExpanded = rememberIsExpandedWidth()
    var pendingConfirm by remember { mutableStateOf<SettlementConfirmation?>(null) }
    var showEqualSplitConfirm by rememberSaveable { mutableStateOf(false) }

    val shareSettlement: () -> Unit = {
        val monthLabel = ResumenCalculator.formatMonthLabel(DateTimeUtils.currentMonthSantiago())
        val text = SettlementShareFormatter.format(
            liquidacion = uiState.liquidacion,
            monthLabel = monthLabel,
            displayNameFor = uiState::displayNameFor
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "CuadraCasa · Liquidación")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent, "Compartir liquidación"))
        }.onFailure {
            onShowSnackbar("No se encontró una app para compartir.")
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refresh(onRequireReauth, force = false)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    pendingConfirm?.let { confirm ->
        when (confirm) {
            is SettlementConfirmation.Single -> {
                val t = confirm.transferencia
                val remitente = uiState.displayNameFor(t.deudor)
                val receptor = uiState.displayNameFor(t.acreedor)
                AlertDialog(
                    onDismissRequest = { pendingConfirm = null },
                    title = { Text("Saldar transferencia") },
                    text = {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            Text(
                                text = "¿Registrar transferencia de $remitente a $receptor por " +
                                    "${ValidationUtils.formatClp(t.montoClp)}? Se guardará en " +
                                    "Movimientos con categoría Transferencia y se actualizarán " +
                                    "los saldos del hogar."
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                viewModel.settleTransfer(t)
                                pendingConfirm = null
                            }
                        ) {
                            Text("Registrar pago")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingConfirm = null }) {
                            Text("Cancelar")
                        }
                    }
                )
            }

            is SettlementConfirmation.All -> {
                val totalClp = confirm.transferencias.sumOf { it.montoClp }
                AlertDialog(
                    onDismissRequest = { pendingConfirm = null },
                    title = { Text("Saldar todas las deudas") },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val transferCountText = if (confirm.transferencias.size == 1) {
                                "1 transferencia"
                            } else {
                                "${confirm.transferencias.size} transferencias"
                            }
                            Text(
                                text = "Se registrarán $transferCountText " +
                                    "por un total de " +
                                    "${ValidationUtils.formatClp(totalClp)}:",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            confirm.transferencias.forEach { t ->
                                Text(
                                    text = "• ${uiState.displayNameFor(t.deudor)} → " +
                                        "${uiState.displayNameFor(t.acreedor)}: " +
                                        ValidationUtils.formatClp(t.montoClp),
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
                                pendingConfirm = null
                            }
                        ) {
                            Text("Saldar todas")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingConfirm = null }) {
                            Text("Cancelar")
                        }
                    }
                )
            }
        }
    }

    if (showEqualSplitConfirm && uiState.missingEqualSplitCount > 0) {
        val countLabel = if (uiState.missingEqualSplitCount == 1) {
            "1 gasto antiguo"
        } else {
            "${uiState.missingEqualSplitCount} gastos antiguos"
        }
        val membersLabel = if (uiState.activeMembersCount == 1) {
            "1 integrante"
        } else {
            "${uiState.activeMembersCount} integrantes actuales"
        }
        AlertDialog(
            onDismissRequest = { showEqualSplitConfirm = false },
            title = { Text("¿Repartir en partes iguales?") },
            text = {
                Text(
                    text = "Se completará el detalle de reparto en partes iguales entre los " +
                        "$membersLabel para $countLabel que no tenían detalle guardado, se " +
                        "guardará en tu planilla de Google Sheets y se recalcularán los saldos."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEqualSplitConfirm = false
                        viewModel.applyEqualSplitFallback(onRequireReauth)
                    }
                ) {
                    Text("Repartir y guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEqualSplitConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    val isInitialLoading = uiState.isLoading &&
        uiState.movimientos.isEmpty() &&
        uiState.liquidacion.saldos.isEmpty()

    PullToRefreshBox(
        isRefreshing = uiState.isLoading && !isInitialLoading,
        onRefresh = { viewModel.refresh(onRequireReauth) },
        modifier = Modifier.fillMaxSize()
    ) {
        val visibleSections = sectionLayout.visibleSections
        val settlementVisible = visibleSections.filter { it != SaldosSection.MOVIMIENTOS }
        val showMovements = SaldosSection.MOVIMIENTOS in visibleSections

        if (isInitialLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Cargando saldos y movimientos…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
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
                                            pendingConfirm = SettlementConfirmation.Single(it)
                                        },
                                        onSettleAll = {
                                            pendingConfirm = SettlementConfirmation.All(
                                                uiState.actionableTransfers
                                            )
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
                            item { Spacer(modifier = Modifier.height(16.dp)) }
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
                            item { Spacer(modifier = Modifier.height(16.dp)) }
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
                                    pendingConfirm = SettlementConfirmation.Single(it)
                                },
                                onSettleAll = {
                                    pendingConfirm = SettlementConfirmation.All(
                                        uiState.actionableTransfers
                                    )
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
                    item { Spacer(modifier = Modifier.height(16.dp)) }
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
    item {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Liquidación del hogar",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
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
                    Text("Compartir")
                }
            }
        }
    }

    uiState.errorMessage?.let { error ->
        item { ErrorBannerCard(message = error) }
    }

    if (uiState.missingEqualSplitCount > 0) {
        item {
            val titleText = if (uiState.missingEqualSplitCount == 1) {
                "1 gasto en partes iguales sin detalle"
            } else {
                "${uiState.missingEqualSplitCount} gastos en partes iguales sin detalle"
            }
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
                        text = "Estos gastos antiguos no tienen detalle de reparto y no están " +
                            "incluidos en los saldos hasta que confirmes repartirlos.",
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
                            Text("Repartiendo…")
                        } else {
                            Text("Repartir en partes iguales")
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
    item(key = "saldos_transferencias") {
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
                        val isPending = uiState.isPendingSettlement(t)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics(mergeDescendants = true) {},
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
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            FilledTonalButton(
                                onClick = { onSettleSingle(t) },
                                enabled = !uiState.isSettling && !isPending,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    contentColor = MaterialTheme.colorScheme.primary
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(if (isPending) "Pendiente" else "Saldar")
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
                                text = "Saldar todas ($actionableCount)",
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
        item(key = "saldos_integrantes_header") {
            Text(
                text = "Saldos por integrante",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
        }
        item(key = "saldos_integrantes_card") {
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
                            saldo.saldoNetoClp > 1L -> semanticColors.positive
                            saldo.saldoNetoClp < -1L -> semanticColors.negative
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val memberName = uiState.displayNameFor(saldo.integrante)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(
                                    onClickLabel = "Ver balance personal de $memberName",
                                    onClick = { onMemberClick(saldo.integrante) }
                                )
                                .semantics(mergeDescendants = true) {}
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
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
                                    text = ValidationUtils.formatClp(saldo.saldoNetoClp),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = saldoColor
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
                                    text = "Pagado: ${ValidationUtils.formatClp(saldo.pagadoClp)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Corresponde: ${ValidationUtils.formatClp(
                                        saldo.correspondeClp
                                    )}",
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

private fun LazyListScope.movementsSectionItems(
    uiState: SaldosMovimientosUiState,
    showLeadingDivider: Boolean,
    onFilterSelected: (MovimientoFilter) -> Unit,
    onNavigateToRegistrar: () -> Unit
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
        item(key = "empty_movimientos", contentType = "empty_state") {
            val isFiltered = uiState.selectedFilter != MovimientoFilter.TODOS
            val emptyText = when (uiState.selectedFilter) {
                MovimientoFilter.TODOS -> "Aún no hay movimientos sincronizados en la planilla."

                MovimientoFilter.GASTOS -> "No hay gastos registrados en la planilla."

                MovimientoFilter.INGRESOS -> "No hay ingresos registrados en la planilla."

                MovimientoFilter.TRANSFERENCIAS ->
                    "No hay transferencias registradas en la planilla."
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
                            Text("Ver todos")
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onNavigateToRegistrar,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Registrar movimiento")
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
