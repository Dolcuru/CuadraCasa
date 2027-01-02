package cl.cuadracasa.app.ui.expense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.theme.AdaptiveSegmentedSelector
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import java.util.Locale

private val NuevoGastoTipoOptions = listOf(
    TipoMovimiento.GASTO to R.string.expense_type_expense,
    TipoMovimiento.INGRESO to R.string.expense_type_income,
    TipoMovimiento.TRANSFERENCIA to R.string.expense_type_transfer
)

@Composable
internal fun MissingUserEmailBanner(onEnterEmail: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.expense_missing_email_banner),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onEnterEmail,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Text(stringResource(R.string.expense_enter_action))
            }
        }
    }
}

@Composable
internal fun MovementTypeSelector(selected: TipoMovimiento, onSelected: (TipoMovimiento) -> Unit) {
    AdaptiveSegmentedSelector(
        options = NuevoGastoTipoOptions,
        selectedOption = NuevoGastoTipoOptions.first { it.first == selected },
        onSelect = { (tipo, _) -> onSelected(tipo) },
        labelFor = { (_, labelRes) -> stringResource(labelRes) }
    )
}

@Composable
internal fun ExpenseQuickActionsSection(
    uiState: NuevoGastoUiState,
    onOpenRecurringSheet: () -> Unit,
    onOpenReceiptSheet: () -> Unit,
    onNavigateToDividirCuenta: () -> Unit,
    onPastePurchase: () -> Unit,
    onRegisterRecurringNow: (EvaluatedRecurringExpense) -> Unit,
    onPrefillRecurring: (EvaluatedRecurringExpense) -> Unit,
    onSkipRecurring: (EvaluatedRecurringExpense) -> Unit,
    onDismissReceiptBadge: () -> Unit,
    onApplyTemplate: (GastoPlantilla) -> Unit,
    onDeleteTemplate: (String) -> Unit
) {
    val dueRecurring = uiState.recurringSummary?.dueNow.orEmpty()
    if (dueRecurring.isNotEmpty()) {
        DueRecurringBillsBanner(
            dueItems = dueRecurring,
            onRegisterNow = onRegisterRecurringNow,
            onEditAndPrefill = onPrefillRecurring,
            onSkipMonth = onSkipRecurring,
            onOpenSheet = onOpenRecurringSheet
        )
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AssistChip(
            onClick = onOpenRecurringSheet,
            leadingIcon = {
                Icon(
                    imageVector = CuadraCasaIcons.EventRepeat,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            label = {
                Text(
                    if (dueRecurring.isEmpty()) {
                        stringResource(R.string.expense_recurring_chip)
                    } else {
                        stringResource(R.string.expense_recurring_chip_count, dueRecurring.size)
                    }
                )
            }
        )
        AssistChip(
            onClick = onOpenReceiptSheet,
            enabled = !uiState.isScanningReceipt,
            leadingIcon = {
                Icon(
                    imageVector = CuadraCasaIcons.PhotoCamera,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            label = { Text(stringResource(R.string.expense_scan_receipt)) }
        )
        AssistChip(
            onClick = onNavigateToDividirCuenta,
            leadingIcon = {
                Icon(
                    imageVector = CuadraCasaIcons.CallSplit,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            label = { Text(stringResource(R.string.expense_split_bill_chip)) }
        )
        AssistChip(
            onClick = onPastePurchase,
            leadingIcon = {
                Icon(
                    imageVector = CuadraCasaIcons.ContentPaste,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            label = { Text(stringResource(R.string.expense_paste_purchase)) }
        )
    }

    if (uiState.isScanningReceipt) {
        ReceiptScanningStatusCard()
    }

    uiState.receiptScanBadge?.let { badgeText ->
        ReceiptScanBadgeCard(badgeText = badgeText, onDismiss = onDismissReceiptBadge)
    }

    if (uiState.expenseTemplates.isNotEmpty()) {
        ExpenseTemplatesRow(
            templates = uiState.expenseTemplates,
            onApply = onApplyTemplate,
            onDelete = onDeleteTemplate
        )
    }
}

@Composable
private fun ReceiptScanningStatusCard() {
    val scanningReceiptA11y = stringResource(R.string.expense_scanning_receipt_a11y)
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(18.dp)
                    .semantics { contentDescription = scanningReceiptA11y },
                strokeWidth = 2.dp
            )
            Text(
                text = stringResource(R.string.expense_scanning_receipt_message),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun ReceiptScanBadgeCard(badgeText: String, onDismiss: () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = CuadraCasaIcons.ReceiptLong,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = badgeText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            val dismissBadgeLabel = stringResource(R.string.expense_dismiss_receipt_badge_a11y)
            PlainTooltipBox(tooltip = dismissBadgeLabel) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = dismissBadgeLabel,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun PayerAndDateSection(
    uiState: NuevoGastoUiState,
    isIngreso: Boolean,
    isTransferencia: Boolean,
    onRetryLoadMembers: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onPayerSelected: (String) -> Unit,
    onAddMemberClick: () -> Unit
) {
    val loadingMembersA11y = stringResource(R.string.expense_loading_members_a11y)
    val savingMemberA11y = stringResource(R.string.expense_saving_member_a11y)
    val stackPayerAndDate = rememberShouldStackCompact()
    val payerHeader: @Composable (Modifier) -> Unit = { mod ->
        Row(
            modifier = mod,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(
                    when {
                        isTransferencia -> R.string.expense_sender_label
                        isIngreso -> R.string.expense_contributed_by_label
                        else -> R.string.common_paid_by
                    }
                ),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics { heading() }
            )
            if (uiState.isLoadingMembers) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(18.dp)
                        .semantics { contentDescription = loadingMembersA11y },
                    strokeWidth = 2.dp
                )
            } else if (uiState.membersError != null || uiState.integrantes.isEmpty()) {
                TextButton(onClick = onRetryLoadMembers) {
                    Text(stringResource(R.string.common_retry))
                }
            }
        }
    }
    val datePillButton: @Composable (Modifier) -> Unit = { mod ->
        FilledTonalButton(
            onClick = onOpenDatePicker,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = mod.heightIn(min = 48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.DateRange,
                contentDescription = null,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(18.dp)
            )
            Text(text = uiState.fechaIso, style = MaterialTheme.typography.labelLarge)
        }
    }
    if (stackPayerAndDate) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            payerHeader(Modifier.fillMaxWidth())
            datePillButton(Modifier)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            payerHeader(Modifier.weight(1f))
            datePillButton(Modifier)
        }
    }

    uiState.membersError?.let { error ->
        Text(
            text = error,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        uiState.integrantes.forEach { member ->
            FilterChip(
                selected = uiState.pagadoPorEmail.equals(member.email, ignoreCase = true),
                onClick = { onPayerSelected(member.email) },
                label = { Text(member.displayName) }
            )
        }
        if (uiState.canAddMoreMembers) {
            AssistChip(
                onClick = onAddMemberClick,
                enabled = !uiState.isSavingMember && !uiState.isLoadingMembers,
                leadingIcon = {
                    if (uiState.isSavingMember) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(16.dp)
                                .semantics { contentDescription = savingMemberA11y },
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = CuadraCasaIcons.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                label = { Text(stringResource(R.string.expense_add_member)) }
            )
        }
    }
}

@Composable
internal fun TransferRecipientsSection(
    uiState: NuevoGastoUiState,
    onToggleRecipient: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.expense_recipient_heading),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        if (uiState.availableTransferRecipients.size >= 2) {
            Text(
                text = stringResource(R.string.expense_recipient_multi_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (uiState.availableTransferRecipients.isEmpty()) {
        Text(
            text = stringResource(R.string.expense_recipient_empty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            uiState.availableTransferRecipients.forEach { member ->
                val selected = uiState.transferRecipientEmails.any {
                    it.equals(member.email, ignoreCase = true)
                }
                FilterChip(
                    selected = selected,
                    onClick = { onToggleRecipient(member.email) },
                    label = { Text(member.displayName) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategorySelectorSection(
    uiState: NuevoGastoUiState,
    isTransferencia: Boolean,
    categoryExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onAddCategoryClick: () -> Unit,
    onCategorySelected: (String) -> Unit
) {
    val savingCategoryA11y = stringResource(R.string.expense_saving_category_a11y)
    if (isTransferencia) {
        OutlinedTextField(
            value = uiState.categoria,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.common_category)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        ExposedDropdownMenuBox(
            expanded = categoryExpanded,
            onExpandedChange = onExpandedChange
        ) {
            OutlinedTextField(
                value = uiState.categoria,
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.common_category)) },
                trailingIcon = {
                    if (uiState.isSavingCategory) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(18.dp)
                                .semantics { contentDescription = savingCategoryA11y },
                            strokeWidth = 2.dp
                        )
                    } else {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )
            ExposedDropdownMenu(
                expanded = categoryExpanded,
                onDismissRequest = { onExpandedChange(false) }
            ) {
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.expense_add_new_category),
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    enabled = uiState.canAddCategory && !uiState.isSavingCategory,
                    onClick = {
                        onExpandedChange(false)
                        onAddCategoryClick()
                    }
                )
                HorizontalDivider()
                uiState.availableCategories.forEach { cat ->
                    DropdownMenuItem(
                        text = { Text(cat) },
                        onClick = {
                            onCategorySelected(cat)
                            onExpandedChange(false)
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun DescriptionInputField(
    descripcion: String,
    isIngreso: Boolean,
    isTransferencia: Boolean,
    onDescriptionChanged: (String) -> Unit
) {
    OutlinedTextField(
        value = descripcion,
        onValueChange = onDescriptionChanged,
        label = {
            Text(
                stringResource(
                    if (isTransferencia) {
                        R.string.expense_description_optional
                    } else {
                        R.string.common_description
                    }
                )
            )
        },
        placeholder = {
            Text(
                stringResource(
                    when {
                        isTransferencia -> R.string.expense_description_placeholder_transfer
                        isIngreso -> R.string.expense_description_placeholder_income
                        else -> R.string.expense_description_placeholder_expense
                    }
                )
            )
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun AmountAndCurrencySection(
    uiState: NuevoGastoUiState,
    onAmountChanged: (String) -> Unit,
    onAppendPlus: () -> Unit,
    onMonedaSelected: (Moneda) -> Unit,
    onTransferRecipientAmountChanged: (String, String) -> Unit,
    onTipoCambioChanged: (String) -> Unit
) {
    val isClp = uiState.moneda == Moneda.CLP
    val amountKeyboardType = if (isClp) KeyboardType.Number else KeyboardType.Decimal

    if (uiState.isMultiRecipientTransfer) {
        MultiRecipientCurrencyHeader(
            selected = uiState.moneda,
            onMonedaSelected = onMonedaSelected
        )
        MultiRecipientTransferCard(
            moneda = uiState.moneda,
            recipients = uiState.selectedTransferRecipients,
            amountsByEmail = uiState.transferRecipientAmounts,
            keyboardType = amountKeyboardType,
            onAmountChanged = onTransferRecipientAmountChanged
        )
    } else {
        SingleAmountWithCurrencyRow(
            uiState = uiState,
            isClp = isClp,
            amountKeyboardType = amountKeyboardType,
            onAmountChanged = onAmountChanged,
            onAppendPlus = onAppendPlus,
            onMonedaSelected = onMonedaSelected
        )
    }

    if (uiState.moneda == Moneda.USD) {
        UsdExchangeRateField(
            tipoCambioInput = uiState.tipoCambioInput,
            isLoadingUsdRate = uiState.isLoadingUsdRate,
            usdRateStatusText = uiState.usdRateStatusText,
            onTipoCambioChanged = onTipoCambioChanged
        )
    }
}

@Composable
private fun MultiRecipientCurrencyHeader(selected: Moneda, onMonedaSelected: (Moneda) -> Unit) {
    if (rememberShouldStackCompact(fontScaleThreshold = 1.25f, minWidthDp = 380.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.common_currency),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            CurrencyToggleRow(selected = selected, onSelected = onMonedaSelected)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.common_currency),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            CurrencyToggleRow(selected = selected, onSelected = onMonedaSelected)
        }
    }
}

@Composable
private fun SingleAmountWithCurrencyRow(
    uiState: NuevoGastoUiState,
    isClp: Boolean,
    amountKeyboardType: KeyboardType,
    onAmountChanged: (String) -> Unit,
    onAppendPlus: () -> Unit,
    onMonedaSelected: (Moneda) -> Unit
) {
    val hasInlineSum = isClp && AmountExpressionEvaluator.hasAddition(uiState.montoInput)
    val amountField: @Composable (Modifier) -> Unit = { mod ->
        AmountOutlinedTextField(
            value = uiState.montoInput,
            onValueChange = onAmountChanged,
            label = stringResource(R.string.expense_amount_currency_label, uiState.moneda.code),
            formatClp = isClp,
            inputFilter = if (isClp) AmountExpressionEvaluator::sanitizeClpExpression else null,
            trailingIcon = if (isClp) {
                {
                    val addAmountLabel = stringResource(
                        R.string.expense_add_another_amount_a11y
                    )
                    PlainTooltipBox(tooltip = addAmountLabel) {
                        IconButton(
                            onClick = onAppendPlus,
                            enabled = uiState.montoInput.isNotEmpty() &&
                                !uiState.montoInput.endsWith("+")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = addAmountLabel
                            )
                        }
                    }
                }
            } else {
                null
            },
            supportingText = if (hasInlineSum) {
                {
                    Text(
                        text = stringResource(
                            R.string.expense_inline_sum_preview,
                            ValidationUtils.formatClp(uiState.montoClpPreview)
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = amountKeyboardType,
                imeAction = if (uiState.moneda == Moneda.USD) ImeAction.Next else ImeAction.Done
            ),
            modifier = mod
        )
    }
    if (rememberShouldStackCompact(fontScaleThreshold = 1.25f, minWidthDp = 380.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            amountField(Modifier.fillMaxWidth())
            CurrencyToggleRow(selected = uiState.moneda, onSelected = onMonedaSelected)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            amountField(Modifier.weight(1f))
            Column(
                modifier = Modifier.padding(top = 8.dp),
                horizontalAlignment = Alignment.End
            ) {
                CurrencyToggleRow(selected = uiState.moneda, onSelected = onMonedaSelected)
            }
        }
    }
}

@Composable
private fun UsdExchangeRateField(
    tipoCambioInput: String,
    isLoadingUsdRate: Boolean,
    usdRateStatusText: String?,
    onTipoCambioChanged: (String) -> Unit
) {
    val loadingRateA11y = stringResource(R.string.expense_loading_exchange_rate_a11y)
    OutlinedTextField(
        value = tipoCambioInput,
        onValueChange = onTipoCambioChanged,
        label = { Text(stringResource(R.string.expense_exchange_rate_label)) },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Done
        ),
        singleLine = true,
        trailingIcon = if (isLoadingUsdRate) {
            {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(18.dp)
                        .semantics { contentDescription = loadingRateA11y },
                    strokeWidth = 2.dp
                )
            }
        } else {
            null
        },
        supportingText = usdRateStatusText?.let { msg -> { Text(msg) } },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun SplitModeSection(
    uiState: NuevoGastoUiState,
    onModoRepartoSelected: (ModoReparto) -> Unit,
    onPorcentajeChanged: (String, String) -> Unit
) {
    Text(
        text = stringResource(R.string.common_split_mode),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() }
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ModoReparto.selectableModes.forEach { modo ->
            FilterChip(
                selected = uiState.modoReparto == modo,
                onClick = { onModoRepartoSelected(modo) },
                label = { Text(modo.sheetValue) }
            )
        }
    }

    if (uiState.modoReparto == ModoReparto.PORCENTAJE) {
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val formattedSum = String.format(Locale.US, "%.2f", uiState.porcentajeSum)
                Text(
                    text = if (uiState.hasNegativePorcentaje) {
                        stringResource(R.string.expense_percentage_negative_error, formattedSum)
                    } else {
                        stringResource(R.string.expense_percentage_sum_label, formattedSum)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (uiState.isPorcentajeSumValid) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
                uiState.integrantes.forEach { member ->
                    OutlinedTextField(
                        value = uiState.porcentajesInput[member.email].orEmpty(),
                        onValueChange = { onPorcentajeChanged(member.email, it) },
                        label = {
                            Text(
                                stringResource(
                                    R.string.expense_percentage_member_label,
                                    member.displayName
                                )
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun CurrencyToggleRow(selected: Moneda, onSelected: (Moneda) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Moneda.entries.forEach { moneda ->
            FilterChip(
                selected = selected == moneda,
                onClick = { onSelected(moneda) },
                label = { Text(moneda.code) }
            )
        }
    }
}
