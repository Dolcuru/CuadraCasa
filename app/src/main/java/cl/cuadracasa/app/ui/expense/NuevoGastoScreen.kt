package cl.cuadracasa.app.ui.expense

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.categories.CategoryEditorDialog
import cl.cuadracasa.app.ui.common.AmountOutlinedTextField
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.settings.MemberEditorDialog
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.semanticColors
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val NuevoGastoTipoOptions = listOf(
    TipoMovimiento.GASTO to R.string.expense_type_expense,
    TipoMovimiento.INGRESO to R.string.expense_type_income,
    TipoMovimiento.TRANSFERENCIA to R.string.expense_type_transfer
)

@Composable
fun NuevoGastoScreen(
    onShowSnackbar: (String) -> Unit,
    onShowActionSnackbar: (String, String, () -> Unit) -> Unit = { msg, _, _ ->
        onShowSnackbar(msg)
    },
    onNavigateToDividirCuenta: () -> Unit = {},
    viewModel: NuevoGastoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val currentOnShowActionSnackbar by rememberUpdatedState(onShowActionSnackbar)
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val windowInfo = LocalWindowInfo.current
    val coroutineScope = rememberCoroutineScope()

    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var categoryExpanded by rememberSaveable { mutableStateOf(false) }
    var showAddCategoryDialog by rememberSaveable { mutableStateOf(false) }
    var showAddMemberDialog by rememberSaveable { mutableStateOf(false) }
    var showReceiptSourceSheet by rememberSaveable { mutableStateOf(false) }
    var showRecurringSheet by rememberSaveable { mutableStateOf(false) }
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uriString = pendingCameraUriString
        pendingCameraUriString = null
        if (success && !uriString.isNullOrBlank()) {
            viewModel.scanReceiptImage(uriString.toUri())
        } else if (!uriString.isNullOrBlank()) {
            coroutineScope.launch(Dispatchers.IO) {
                deleteTempReceiptUri(context, uriString.toUri())
            }
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.scanReceiptImage(uri)
        }
    }

    val pickPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.scanReceiptImage(uri)
        }
    }

    val cameraUnavailableMsg = stringResource(R.string.expense_camera_unavailable)
    val tempPhotoErrorMsg = stringResource(R.string.expense_temp_photo_error)
    val galleryUnavailableMsg = stringResource(R.string.expense_gallery_unavailable)
    val filePickerUnavailableMsg = stringResource(R.string.expense_file_picker_unavailable)

    val launchReceiptCamera: () -> Unit = {
        coroutineScope.launch {
            val photoUri = withContext(Dispatchers.IO) {
                createTempReceiptUri(context)
            }
            if (photoUri != null) {
                pendingCameraUriString = photoUri.toString()
                try {
                    takePictureLauncher.launch(photoUri)
                } catch (_: ActivityNotFoundException) {
                    pendingCameraUriString = null
                    withContext(Dispatchers.IO) { deleteTempReceiptUri(context, photoUri) }
                    currentOnShowSnackbar(cameraUnavailableMsg)
                } catch (_: SecurityException) {
                    pendingCameraUriString = null
                    withContext(Dispatchers.IO) { deleteTempReceiptUri(context, photoUri) }
                    currentOnShowSnackbar(cameraUnavailableMsg)
                }
            } else {
                currentOnShowSnackbar(tempPhotoErrorMsg)
            }
        }
    }

    val launchReceiptGallery: () -> Unit = {
        try {
            pickPhotoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            onShowSnackbar(galleryUnavailableMsg)
        }
    }

    val launchReceiptPdf: () -> Unit = {
        try {
            pickPdfLauncher.launch(arrayOf(ReceiptImageAnalyzer.PDF_MIME_TYPE))
        } catch (_: ActivityNotFoundException) {
            onShowSnackbar(filePickerUnavailableMsg)
        }
    }

    val isIngreso = uiState.tipoMovimiento == TipoMovimiento.INGRESO
    val isTransferencia = uiState.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
    val currentTipoMovimiento by rememberUpdatedState(uiState.tipoMovimiento)
    val undoLabel = stringResource(R.string.common_undo)
    val currentUndoLabel by rememberUpdatedState(undoLabel)

    LaunchedEffect(viewModel) {
        viewModel.loadMembers(force = false)
        launch {
            viewModel.snackbarMessages.collect { message ->
                currentOnShowSnackbar(message)
            }
        }
        launch {
            viewModel.saveCompletedEvents.collect {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            }
        }
        launch {
            viewModel.recurringUndoEvents.collect { action ->
                when (action) {
                    is RecurringUndoAction.UndoRegister -> {
                        currentOnShowActionSnackbar(action.message, currentUndoLabel) {
                            viewModel.undoRegisterRecurringExpense(action)
                        }
                    }

                    is RecurringUndoAction.UndoSkip -> {
                        currentOnShowActionSnackbar(action.message, currentUndoLabel) {
                            viewModel.undoSkipRecurringExpense(action)
                        }
                    }
                }
            }
        }
        launch {
            viewModel.bankSuggestionsUndoEvents.collect { action ->
                currentOnShowActionSnackbar(action.message, currentUndoLabel) {
                    viewModel.undoRegisterAllBankSuggestions(action)
                }
            }
        }
        launch {
            viewModel.openReceiptScannerRequest.collect { shouldOpen ->
                if (shouldOpen && viewModel.consumeOpenReceiptScannerRequest()) {
                    if (currentTipoMovimiento != TipoMovimiento.GASTO) {
                        viewModel.onTipoMovimientoSelected(TipoMovimiento.GASTO)
                    }
                    showReceiptSourceSheet = true
                }
            }
        }
    }

    LaunchedEffect(viewModel, windowInfo) {
        combine(
            viewModel.autoPasteRequest,
            snapshotFlow { windowInfo.isWindowFocused }
        ) { shouldPaste, isFocused ->
            shouldPaste && isFocused
        }.collect { readyToPaste ->
            if (readyToPaste && viewModel.consumeAutoPasteRequest()) {
                val clip = runCatching {
                    clipboard.getClipEntry()
                        ?.clipData
                        ?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)
                        ?.coerceToText(context)
                        ?.toString()
                }.getOrNull().orEmpty()
                viewModel.importPurchaseText(clip)
            }
        }
    }

    uiState.pendingDuplicateWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDuplicateWarning,
            title = { Text(stringResource(R.string.expense_duplicate_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.expense_duplicate_message,
                        warning.descripcion,
                        ValidationUtils.formatClp(warning.montoClp),
                        warning.fechaIso
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDuplicateSave) {
                    Text(stringResource(R.string.expense_duplicate_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDuplicateWarning) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    if (uiState.showManualEmailDialog) {
        ManualEmailDialog(
            message = stringResource(R.string.expense_manual_email_message),
            initialEmail = uiState.userEmail,
            initialName = uiState.userName,
            onDismiss = viewModel::dismissManualEmailDialog,
            onConfirm = viewModel::saveManualEmailAndName
        )
    }

    if (showAddCategoryDialog) {
        CategoryEditorDialog(
            title = stringResource(
                if (isIngreso) {
                    R.string.expense_new_income_category_title
                } else {
                    R.string.expense_new_expense_category_title
                }
            ),
            initialName = "",
            existingNames = uiState.availableCategories,
            isEditing = false,
            placeholder = stringResource(
                if (isIngreso) {
                    R.string.expense_new_income_category_placeholder
                } else {
                    R.string.expense_new_expense_category_placeholder
                }
            ),
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { newName ->
                viewModel.addCategory(newName)
                showAddCategoryDialog = false
            }
        )
    }

    if (showAddMemberDialog) {
        MemberEditorDialog(
            title = stringResource(R.string.expense_add_member),
            initialName = "",
            initialEmail = "",
            existingEmails = uiState.integrantes.map { it.email },
            isEditing = false,
            onDismiss = { showAddMemberDialog = false },
            onConfirm = { nombre, email ->
                viewModel.addMember(
                    email = email,
                    nombre = nombre
                )
                showAddMemberDialog = false
            }
        )
    }

    if (showReceiptSourceSheet) {
        ReceiptSourceBottomSheet(
            onDismiss = { showReceiptSourceSheet = false },
            onTakePhoto = {
                showReceiptSourceSheet = false
                launchReceiptCamera()
            },
            onPickFromGallery = {
                showReceiptSourceSheet = false
                launchReceiptGallery()
            },
            onPickPdf = {
                showReceiptSourceSheet = false
                launchReceiptPdf()
            }
        )
    }

    if (showRecurringSheet) {
        RecurringExpensesSheet(
            summary = uiState.recurringSummary,
            expenseCategories = uiState.expenseCategories,
            integrantes = uiState.integrantes,
            defaultPayerEmail = uiState.pagadoPorEmail.ifBlank { uiState.userEmail },
            onSave = viewModel::saveRecurringExpense,
            onToggleActive = viewModel::toggleRecurringExpenseActive,
            onDelete = viewModel::deleteRecurringExpense,
            onRegisterNow = viewModel::registerRecurringExpenseNow,
            onRegisterAllDue = viewModel::registerAllDueRecurringExpenses,
            onEditAndPrefill = viewModel::prefillFromRecurringExpense,
            onSkipMonth = viewModel::skipRecurringExpenseForMonth,
            onDismiss = { showRecurringSheet = false }
        )
    }

    if (showDatePicker) {
        val currentLocalDate = runCatching { LocalDate.parse(uiState.fechaIso) }
            .getOrDefault(DateTimeUtils.todaySantiago())
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeUtils.utcMillisFromLocalDate(currentLocalDate)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val selected = DateTimeUtils.localDateFromUtcMillis(millis)
                            viewModel.onDateSelected(DateTimeUtils.formatLocalDate(selected))
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.common_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    val scanningReceiptA11y = stringResource(R.string.expense_scanning_receipt_a11y)
    val loadingMembersA11y = stringResource(R.string.expense_loading_members_a11y)
    val savingMemberA11y = stringResource(R.string.expense_saving_member_a11y)
    val savingCategoryA11y = stringResource(R.string.expense_saving_category_a11y)
    val loadingRateA11y = stringResource(R.string.expense_loading_exchange_rate_a11y)
    val savingMovementA11y = stringResource(R.string.expense_saving_movement_a11y)

    AdaptiveContentContainer(maxWidth = 640.dp) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (uiState.userEmail.isBlank()) {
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
                                onClick = viewModel::openManualEmailDialog,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            ) {
                                Text(stringResource(R.string.expense_enter_action))
                            }
                        }
                    }
                }

                // Sugerencias de compras detectadas desde notificaciones bancarias
                if (uiState.bankSuggestions.isNotEmpty()) {
                    var activeIndex by rememberSaveable(uiState.bankSuggestions.size) {
                        mutableIntStateOf(0)
                    }
                    val safeIndex = activeIndex.coerceIn(0, uiState.bankSuggestions.lastIndex)
                    val suggestion = uiState.bankSuggestions[safeIndex]
                    val dismissedMsg = stringResource(R.string.expense_suggestion_dismissed)
                    BankSuggestionBanner(
                        suggestion = suggestion,
                        position = safeIndex + 1,
                        total = uiState.bankSuggestions.size,
                        isApplied = uiState.appliedSuggestionId == suggestion.id,
                        isSaving = uiState.isSaving,
                        onNext = {
                            activeIndex = (safeIndex + 1) % uiState.bankSuggestions.size
                        },
                        onApply = { viewModel.applyBankSuggestion(suggestion) },
                        onDismiss = {
                            viewModel.dismissBankSuggestion(suggestion.id)
                            onShowActionSnackbar(dismissedMsg, undoLabel) {
                                viewModel.restoreBankSuggestion(suggestion)
                            }
                        },
                        onRegisterAll = viewModel::registerAllBankSuggestions
                    )
                }

                // Selector Gasto / Ingreso / Transferencia
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    NuevoGastoTipoOptions.forEachIndexed { index, (tipo, labelRes) ->
                        SegmentedButton(
                            selected = uiState.tipoMovimiento == tipo,
                            onClick = { viewModel.onTipoMovimientoSelected(tipo) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = NuevoGastoTipoOptions.size
                            ),
                            label = {
                                Text(
                                    text = stringResource(labelRes),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }

                // Atajos rápidos en Gasto: cuentas fijas, escanear boleta y pegar compra
                if (!isIngreso && !isTransferencia) {
                    val dueRecurring = uiState.recurringSummary?.dueNow.orEmpty()
                    if (dueRecurring.isNotEmpty()) {
                        DueRecurringBillsBanner(
                            dueItems = dueRecurring,
                            onRegisterNow = viewModel::registerRecurringExpenseNow,
                            onEditAndPrefill = viewModel::prefillFromRecurringExpense,
                            onSkipMonth = viewModel::skipRecurringExpenseForMonth,
                            onOpenSheet = { showRecurringSheet = true }
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(
                            onClick = { showRecurringSheet = true },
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
                                        stringResource(
                                            R.string.expense_recurring_chip_count,
                                            dueRecurring.size
                                        )
                                    }
                                )
                            }
                        )
                        AssistChip(
                            onClick = { showReceiptSourceSheet = true },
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
                            onClick = {
                                coroutineScope.launch {
                                    val pasted = runCatching {
                                        clipboard.getClipEntry()
                                            ?.clipData
                                            ?.takeIf { it.itemCount > 0 }
                                            ?.getItemAt(0)
                                            ?.coerceToText(context)
                                            ?.toString()
                                    }.getOrNull().orEmpty()
                                    viewModel.importPurchaseText(pasted)
                                }
                            },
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
                                        .semantics {
                                            contentDescription = scanningReceiptA11y
                                        },
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = stringResource(
                                        R.string.expense_scanning_receipt_message
                                    ),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    uiState.receiptScanBadge?.let { badgeText ->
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
                                IconButton(onClick = viewModel::dismissReceiptScanBadge) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(
                                            R.string.expense_dismiss_receipt_badge_a11y
                                        ),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (uiState.expenseTemplates.isNotEmpty()) {
                        ExpenseTemplatesRow(
                            templates = uiState.expenseTemplates,
                            onApply = viewModel::applyTemplate,
                            onDelete = viewModel::deleteTemplate
                        )
                    }
                }

                // Encabezado compacto: Pagado por + selector de Fecha (apila en fontScale >= 1.35x)
                val stackPayerAndDate = LocalDensity.current.fontScale >= 1.35f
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        if (uiState.isLoadingMembers) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(18.dp)
                                    .semantics {
                                        contentDescription = loadingMembersA11y
                                    },
                                strokeWidth = 2.dp
                            )
                        } else if (uiState.membersError != null || uiState.integrantes.isEmpty()) {
                            TextButton(onClick = { viewModel.loadMembers() }) {
                                Text(stringResource(R.string.common_retry))
                            }
                        }
                    }
                }
                val datePillButton: @Composable (Modifier) -> Unit = { mod ->
                    FilledTonalButton(
                        onClick = { showDatePicker = true },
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
                        Text(
                            text = uiState.fechaIso,
                            style = MaterialTheme.typography.labelLarge
                        )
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
                            selected = uiState.pagadoPorEmail.equals(
                                member.email,
                                ignoreCase = true
                            ),
                            onClick = { viewModel.onPayerSelected(member.email) },
                            label = { Text(member.displayName) }
                        )
                    }
                    if (uiState.canAddMoreMembers) {
                        AssistChip(
                            onClick = { showAddMemberDialog = true },
                            enabled = !uiState.isSavingMember && !uiState.isLoadingMembers,
                            leadingIcon = {
                                if (uiState.isSavingMember) {
                                    CircularProgressIndicator(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .semantics {
                                                contentDescription = savingMemberA11y
                                            },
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

                // Receptor(es) (solo Transferencia, permite seleccionar 1, 2 o más personas)
                if (isTransferencia) {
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
                                    onClick = {
                                        viewModel.onTransferRecipientToggled(member.email)
                                    },
                                    label = { Text(member.displayName) }
                                )
                            }
                        }
                    }
                }

                // Categoría (fija en Transferencia; desplegable en Gasto e Ingreso)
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
                        onExpandedChange = { categoryExpanded = it }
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
                                            .semantics {
                                                contentDescription = savingCategoryA11y
                                            },
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    ExposedDropdownMenuDefaults.TrailingIcon(
                                        expanded = categoryExpanded
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = categoryExpanded,
                            onDismissRequest = { categoryExpanded = false }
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
                                    categoryExpanded = false
                                    showAddCategoryDialog = true
                                }
                            )
                            HorizontalDivider()
                            uiState.availableCategories.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat) },
                                    onClick = {
                                        viewModel.onCategorySelected(cat)
                                        categoryExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Descripción
                OutlinedTextField(
                    value = uiState.descripcion,
                    onValueChange = viewModel::onDescriptionChanged,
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
                                    isTransferencia ->
                                        R.string.expense_description_placeholder_transfer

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

                // Monto + Moneda emparejados en la misma sección
                val isClp = uiState.moneda == Moneda.CLP
                val amountKeyboardType = if (isClp) {
                    KeyboardType.Number
                } else {
                    KeyboardType.Decimal
                }
                if (uiState.isMultiRecipientTransfer) {
                    val stackCurrencyHeader = LocalDensity.current.fontScale >= 1.35f
                    if (stackCurrencyHeader) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.common_currency),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() }
                            )
                            CurrencyToggleRow(
                                selected = uiState.moneda,
                                onSelected = viewModel::onMonedaSelected
                            )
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
                            CurrencyToggleRow(
                                selected = uiState.moneda,
                                onSelected = viewModel::onMonedaSelected
                            )
                        }
                    }
                    MultiRecipientTransferCard(
                        moneda = uiState.moneda,
                        recipients = uiState.selectedTransferRecipients,
                        amountsByEmail = uiState.transferRecipientAmounts,
                        keyboardType = amountKeyboardType,
                        onAmountChanged = viewModel::onTransferRecipientAmountChanged
                    )
                } else {
                    val hasInlineSum = isClp &&
                        AmountExpressionEvaluator.hasAddition(uiState.montoInput)
                    val stackCurrencyChips = LocalDensity.current.fontScale >= 1.35f
                    val amountField: @Composable (Modifier) -> Unit = { mod ->
                        AmountOutlinedTextField(
                            value = uiState.montoInput,
                            onValueChange = viewModel::onAmountChanged,
                            label = stringResource(
                                R.string.expense_amount_currency_label,
                                uiState.moneda.code
                            ),
                            formatClp = isClp,
                            inputFilter = if (isClp) {
                                AmountExpressionEvaluator::sanitizeClpExpression
                            } else {
                                null
                            },
                            trailingIcon = if (isClp) {
                                {
                                    IconButton(
                                        onClick = viewModel::appendPlusToAmount,
                                        enabled = uiState.montoInput.isNotEmpty() &&
                                            !uiState.montoInput.endsWith("+")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = stringResource(
                                                R.string.expense_add_another_amount_a11y
                                            )
                                        )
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
                                imeAction = if (uiState.moneda == Moneda.USD) {
                                    ImeAction.Next
                                } else {
                                    ImeAction.Done
                                }
                            ),
                            modifier = mod
                        )
                    }
                    if (stackCurrencyChips) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            amountField(Modifier.fillMaxWidth())
                            CurrencyToggleRow(
                                selected = uiState.moneda,
                                onSelected = viewModel::onMonedaSelected
                            )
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
                                CurrencyToggleRow(
                                    selected = uiState.moneda,
                                    onSelected = viewModel::onMonedaSelected
                                )
                            }
                        }
                    }
                }

                // Tipo de cambio (solo visible si USD)
                if (uiState.moneda == Moneda.USD) {
                    OutlinedTextField(
                        value = uiState.tipoCambioInput,
                        onValueChange = viewModel::onTipoCambioChanged,
                        label = { Text(stringResource(R.string.expense_exchange_rate_label)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done
                        ),
                        singleLine = true,
                        trailingIcon = if (uiState.isLoadingUsdRate) {
                            {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .semantics {
                                            contentDescription = loadingRateA11y
                                        },
                                    strokeWidth = 2.dp
                                )
                            }
                        } else {
                            null
                        },
                        supportingText = uiState.usdRateStatusText?.let { msg -> { Text(msg) } },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Modo de reparto (solo Gasto; oculto en Transferencia e Ingreso)
                if (!isTransferencia && !isIngreso) {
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
                                onClick = { viewModel.onModoRepartoSelected(modo) },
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
                                val formattedSum = String.format(
                                    Locale.US,
                                    "%.2f",
                                    uiState.porcentajeSum
                                )
                                Text(
                                    text = if (uiState.hasNegativePorcentaje) {
                                        stringResource(
                                            R.string.expense_percentage_negative_error,
                                            formattedSum
                                        )
                                    } else {
                                        stringResource(
                                            R.string.expense_percentage_sum_label,
                                            formattedSum
                                        )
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
                                        onValueChange = {
                                            viewModel.onPorcentajeChanged(member.email, it)
                                        },
                                        label = {
                                            Text(
                                                stringResource(
                                                    R.string.expense_percentage_member_label,
                                                    member.displayName
                                                )
                                            )
                                        },
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Decimal
                                        ),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                uiState.validationError?.let { error ->
                    ErrorBannerCard(message = error)
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            // Barra inferior fija: Total + botón principal Guardar
            val semanticColors = MaterialTheme.semanticColors
            val usePositiveTotal = isIngreso && uiState.montoClpPreview > 0L
            val totalTextColor = if (usePositiveTotal) {
                semanticColors.positive
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val totalCaption = stringResource(
                if (uiState.moneda == Moneda.USD) {
                    R.string.expense_clp_equivalent
                } else {
                    R.string.common_total
                }
            )
            val ctaLabel = when {
                isTransferencia && uiState.selectedTransferRecipients.size >= 2 ->
                    stringResource(
                        R.string.expense_save_transfers_count,
                        uiState.selectedTransferRecipients.size
                    )

                isTransferencia -> stringResource(R.string.expense_save_transfer)

                isIngreso -> stringResource(R.string.expense_save_income)

                else -> stringResource(R.string.expense_save_expense)
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                val stackBottomBar = LocalDensity.current.fontScale >= 1.35f
                val showSaveTemplate = !isIngreso && !isTransferencia &&
                    uiState.descripcion.isNotBlank() &&
                    uiState.montoOriginalParsed > 0.0
                val totalPreviewContent: @Composable (Modifier) -> Unit = { mod ->
                    Column(modifier = mod) {
                        Text(
                            text = totalCaption,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (usePositiveTotal) {
                                "+${ValidationUtils.formatClp(uiState.montoClpPreview)}"
                            } else {
                                ValidationUtils.formatClp(uiState.montoClpPreview)
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = totalTextColor
                        )
                    }
                }
                val saveButton: @Composable (Modifier) -> Unit = { mod ->
                    Button(
                        onClick = viewModel::guardarGasto,
                        enabled = !uiState.isSaving && uiState.userEmail.isNotBlank(),
                        shape = MaterialTheme.shapes.medium,
                        modifier = mod.heightIn(min = 48.dp)
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(20.dp)
                                    .semantics {
                                        contentDescription = savingMovementA11y
                                    },
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text(
                                text = ctaLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (stackBottomBar) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                totalPreviewContent(Modifier.weight(1f))
                                if (showSaveTemplate) {
                                    IconButton(
                                        onClick = viewModel::saveCurrentAsTemplate,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = CuadraCasaIcons.BookmarkAdd,
                                            contentDescription = stringResource(
                                                R.string.expense_save_template_a11y
                                            ),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            saveButton(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            totalPreviewContent(Modifier.weight(1f))
                            if (showSaveTemplate) {
                                IconButton(
                                    onClick = viewModel::saveCurrentAsTemplate,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = CuadraCasaIcons.BookmarkAdd,
                                        contentDescription = stringResource(
                                            R.string.expense_save_template_a11y
                                        ),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            saveButton(Modifier)
                        }
                    }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReceiptSourceBottomSheet(
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPickPdf: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.expense_scan_receipt),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.expense_receipt_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ReceiptSourceOptionCard(
                icon = CuadraCasaIcons.PhotoCamera,
                title = stringResource(R.string.expense_receipt_take_photo_title),
                subtitle = stringResource(R.string.expense_receipt_take_photo_subtitle),
                onClick = onTakePhoto
            )
            ReceiptSourceOptionCard(
                icon = CuadraCasaIcons.PhotoLibrary,
                title = stringResource(R.string.expense_receipt_gallery_title),
                subtitle = stringResource(R.string.expense_receipt_gallery_subtitle),
                onClick = onPickFromGallery
            )
            ReceiptSourceOptionCard(
                icon = CuadraCasaIcons.PictureAsPdf,
                title = stringResource(R.string.expense_receipt_pdf_title),
                subtitle = stringResource(R.string.expense_receipt_pdf_subtitle),
                onClick = onPickPdf
            )
        }
    }
}

@Composable
private fun ReceiptSourceOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    OutlinedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

internal fun createTempReceiptUri(context: Context): Uri? = runCatching {
    val dir = File(context.cacheDir, ReceiptImageAnalyzer.RECEIPTS_CACHE_DIR).apply { mkdirs() }
    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}.getOrNull()

internal fun deleteTempReceiptUri(context: Context, uri: Uri) {
    val lastSegment = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: return
    if (uri.authority != "${context.packageName}.fileprovider") return
    runCatching {
        val dir = File(context.cacheDir, ReceiptImageAnalyzer.RECEIPTS_CACHE_DIR)
        val candidate = File(dir, lastSegment)
        val canonicalDir = dir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
        if (candidate.canonicalPath.startsWith(canonicalDir) && candidate.exists()) {
            candidate.delete()
        }
    }
}
