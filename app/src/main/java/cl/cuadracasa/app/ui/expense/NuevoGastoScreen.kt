package cl.cuadracasa.app.ui.expense

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.categories.CategoryEditorDialog
import cl.cuadracasa.app.ui.components.ErrorBannerCard
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.settings.MemberEditorDialog
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var categoryExpanded by rememberSaveable { mutableStateOf(false) }
    var showAddCategoryDialog by rememberSaveable { mutableStateOf(false) }
    var showAddMemberDialog by rememberSaveable { mutableStateOf(false) }
    var showReceiptSourceSheet by rememberSaveable { mutableStateOf(false) }
    var showRecurringSheet by rememberSaveable { mutableStateOf(false) }

    val receiptActions = rememberReceiptCaptureActions(
        onReceiptCaptured = viewModel::scanReceiptImage,
        onShowSnackbar = onShowSnackbar
    )

    val pasteFromClipboard: () -> Unit = {
        coroutineScope.launch {
            val pasted = readClipboardTextSafely(clipboard, context)
            viewModel.importPurchaseText(pasted)
        }
    }

    val isIngreso = uiState.tipoMovimiento == TipoMovimiento.INGRESO
    val undoLabel = stringResource(R.string.common_undo)

    NuevoGastoEffects(
        viewModel = viewModel,
        currentTipoMovimiento = uiState.tipoMovimiento,
        onShowSnackbar = onShowSnackbar,
        onShowActionSnackbar = onShowActionSnackbar,
        onOpenReceiptScanner = { showReceiptSourceSheet = true }
    )

    NuevoGastoOverlays(
        uiState = uiState,
        isIngreso = isIngreso,
        showAddCategoryDialog = showAddCategoryDialog,
        showAddMemberDialog = showAddMemberDialog,
        showReceiptSourceSheet = showReceiptSourceSheet,
        showRecurringSheet = showRecurringSheet,
        showDatePicker = showDatePicker,
        onDismissAddCategory = { showAddCategoryDialog = false },
        onDismissAddMember = { showAddMemberDialog = false },
        onDismissReceiptSheet = { showReceiptSourceSheet = false },
        onDismissRecurringSheet = { showRecurringSheet = false },
        onDismissDatePicker = { showDatePicker = false },
        onTakePhoto = receiptActions.onTakePhoto,
        onPickFromGallery = receiptActions.onPickFromGallery,
        onPickPdf = receiptActions.onPickPdf,
        viewModel = viewModel
    )

    NuevoGastoContent(
        uiState = uiState,
        categoryExpanded = categoryExpanded,
        onCategoryExpandedChange = { categoryExpanded = it },
        onEnterEmail = viewModel::openManualEmailDialog,
        bankSuggestionsSlot = if (uiState.bankSuggestions.isNotEmpty()) {
            {
                BankSuggestionsCarouselHost(
                    uiState = uiState,
                    undoLabel = undoLabel,
                    onShowActionSnackbar = onShowActionSnackbar,
                    viewModel = viewModel
                )
            }
        } else {
            null
        },
        onTipoMovimientoSelected = viewModel::onTipoMovimientoSelected,
        onOpenRecurringSheet = { showRecurringSheet = true },
        onOpenReceiptSheet = { showReceiptSourceSheet = true },
        onNavigateToDividirCuenta = onNavigateToDividirCuenta,
        onPastePurchase = pasteFromClipboard,
        onRegisterRecurringNow = viewModel::registerRecurringExpenseNow,
        onPrefillRecurring = viewModel::prefillFromRecurringExpense,
        onSkipRecurring = viewModel::skipRecurringExpenseForMonth,
        onDismissReceiptBadge = viewModel::dismissReceiptScanBadge,
        onApplyTemplate = viewModel::applyTemplate,
        onDeleteTemplate = viewModel::deleteTemplate,
        onRetryLoadMembers = { viewModel.loadMembers() },
        onOpenDatePicker = { showDatePicker = true },
        onPayerSelected = viewModel::onPayerSelected,
        onAddMemberClick = { showAddMemberDialog = true },
        onToggleTransferRecipient = viewModel::onTransferRecipientToggled,
        onAddCategoryClick = { showAddCategoryDialog = true },
        onCategorySelected = viewModel::onCategorySelected,
        onDescriptionChanged = viewModel::onDescriptionChanged,
        onAmountChanged = viewModel::onAmountChanged,
        onAppendPlus = viewModel::appendPlusToAmount,
        onMonedaSelected = viewModel::onMonedaSelected,
        onTransferRecipientAmountChanged = viewModel::onTransferRecipientAmountChanged,
        onTipoCambioChanged = viewModel::onTipoCambioChanged,
        onModoRepartoSelected = viewModel::onModoRepartoSelected,
        onPorcentajeChanged = viewModel::onPorcentajeChanged,
        onSaveTemplate = viewModel::saveCurrentAsTemplate,
        onSave = viewModel::guardarGasto
    )
}

@Composable
internal fun NuevoGastoContent(
    uiState: NuevoGastoUiState,
    categoryExpanded: Boolean = false,
    onCategoryExpandedChange: (Boolean) -> Unit = {},
    onEnterEmail: () -> Unit = {},
    bankSuggestionsSlot: (@Composable () -> Unit)? = null,
    onTipoMovimientoSelected: (TipoMovimiento) -> Unit = {},
    onOpenRecurringSheet: () -> Unit = {},
    onOpenReceiptSheet: () -> Unit = {},
    onNavigateToDividirCuenta: () -> Unit = {},
    onPastePurchase: () -> Unit = {},
    onRegisterRecurringNow: (EvaluatedRecurringExpense) -> Unit = {},
    onPrefillRecurring: (EvaluatedRecurringExpense) -> Unit = {},
    onSkipRecurring: (EvaluatedRecurringExpense) -> Unit = {},
    onDismissReceiptBadge: () -> Unit = {},
    onApplyTemplate: (GastoPlantilla) -> Unit = {},
    onDeleteTemplate: (String) -> Unit = {},
    onRetryLoadMembers: () -> Unit = {},
    onOpenDatePicker: () -> Unit = {},
    onPayerSelected: (String) -> Unit = {},
    onAddMemberClick: () -> Unit = {},
    onToggleTransferRecipient: (String) -> Unit = {},
    onAddCategoryClick: () -> Unit = {},
    onCategorySelected: (String) -> Unit = {},
    onDescriptionChanged: (String) -> Unit = {},
    onAmountChanged: (String) -> Unit = {},
    onAppendPlus: () -> Unit = {},
    onMonedaSelected: (Moneda) -> Unit = {},
    onTransferRecipientAmountChanged: (String, String) -> Unit = { _, _ -> },
    onTipoCambioChanged: (String) -> Unit = {},
    onModoRepartoSelected: (ModoReparto) -> Unit = {},
    onPorcentajeChanged: (String, String) -> Unit = { _, _ -> },
    onSaveTemplate: () -> Unit = {},
    onSave: () -> Unit = {}
) {
    val isIngreso = uiState.tipoMovimiento == TipoMovimiento.INGRESO
    val isTransferencia = uiState.tipoMovimiento == TipoMovimiento.TRANSFERENCIA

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
                    MissingUserEmailBanner(onEnterEmail = onEnterEmail)
                }

                bankSuggestionsSlot?.invoke()

                MovementTypeSelector(
                    selected = uiState.tipoMovimiento,
                    onSelected = onTipoMovimientoSelected
                )

                if (!isIngreso && !isTransferencia) {
                    ExpenseQuickActionsSection(
                        uiState = uiState,
                        onOpenRecurringSheet = onOpenRecurringSheet,
                        onOpenReceiptSheet = onOpenReceiptSheet,
                        onNavigateToDividirCuenta = onNavigateToDividirCuenta,
                        onPastePurchase = onPastePurchase,
                        onRegisterRecurringNow = onRegisterRecurringNow,
                        onPrefillRecurring = onPrefillRecurring,
                        onSkipRecurring = onSkipRecurring,
                        onDismissReceiptBadge = onDismissReceiptBadge,
                        onApplyTemplate = onApplyTemplate,
                        onDeleteTemplate = onDeleteTemplate
                    )
                }

                PayerAndDateSection(
                    uiState = uiState,
                    isIngreso = isIngreso,
                    isTransferencia = isTransferencia,
                    onRetryLoadMembers = onRetryLoadMembers,
                    onOpenDatePicker = onOpenDatePicker,
                    onPayerSelected = onPayerSelected,
                    onAddMemberClick = onAddMemberClick
                )

                if (isTransferencia) {
                    TransferRecipientsSection(
                        uiState = uiState,
                        onToggleRecipient = onToggleTransferRecipient
                    )
                }

                CategorySelectorSection(
                    uiState = uiState,
                    isTransferencia = isTransferencia,
                    categoryExpanded = categoryExpanded,
                    onExpandedChange = onCategoryExpandedChange,
                    onAddCategoryClick = onAddCategoryClick,
                    onCategorySelected = onCategorySelected
                )

                DescriptionInputField(
                    descripcion = uiState.descripcion,
                    isIngreso = isIngreso,
                    isTransferencia = isTransferencia,
                    onDescriptionChanged = onDescriptionChanged
                )

                AmountAndCurrencySection(
                    uiState = uiState,
                    onAmountChanged = onAmountChanged,
                    onAppendPlus = onAppendPlus,
                    onMonedaSelected = onMonedaSelected,
                    onTransferRecipientAmountChanged = onTransferRecipientAmountChanged,
                    onTipoCambioChanged = onTipoCambioChanged
                )

                if (!isTransferencia && !isIngreso) {
                    SplitModeSection(
                        uiState = uiState,
                        onModoRepartoSelected = onModoRepartoSelected,
                        onPorcentajeChanged = onPorcentajeChanged
                    )
                }

                uiState.validationError?.let { error ->
                    ErrorBannerCard(message = error)
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            NuevoGastoBottomBar(
                uiState = uiState,
                isIngreso = isIngreso,
                isTransferencia = isTransferencia,
                onSaveTemplate = onSaveTemplate,
                onSave = onSave
            )
        }
    }
}

@Composable
private fun NuevoGastoEffects(
    viewModel: NuevoGastoViewModel,
    currentTipoMovimiento: TipoMovimiento,
    onShowSnackbar: (String) -> Unit,
    onShowActionSnackbar: (String, String, () -> Unit) -> Unit,
    onOpenReceiptScanner: () -> Unit
) {
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val currentOnShowActionSnackbar by rememberUpdatedState(onShowActionSnackbar)
    val currentOnOpenReceiptScanner by rememberUpdatedState(onOpenReceiptScanner)
    val latestTipo by rememberUpdatedState(currentTipoMovimiento)
    val undoLabel = stringResource(R.string.common_undo)
    val currentUndoLabel by rememberUpdatedState(undoLabel)
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(viewModel) {
        viewModel.loadMembers(force = false)
        launch {
            viewModel.snackbarMessages.collect { message -> currentOnShowSnackbar(message) }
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
                    if (latestTipo != TipoMovimiento.GASTO) {
                        viewModel.onTipoMovimientoSelected(TipoMovimiento.GASTO)
                    }
                    currentOnOpenReceiptScanner()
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
                val clip = readClipboardTextSafely(clipboard, context)
                viewModel.importPurchaseText(clip)
            }
        }
    }
}

private suspend fun readClipboardTextSafely(
    clipboard: androidx.compose.ui.platform.Clipboard,
    context: android.content.Context,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
): String = runCatching {
    val clipItem = clipboard.getClipEntry()
        ?.clipData
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)
    clipItem?.text?.toString() ?: clipItem?.let { item ->
        withContext(ioDispatcher) {
            item.coerceToText(context.applicationContext)?.toString()
        }
    }
}.getOrNull().orEmpty()

@Composable
private fun NuevoGastoOverlays(
    uiState: NuevoGastoUiState,
    isIngreso: Boolean,
    showAddCategoryDialog: Boolean,
    showAddMemberDialog: Boolean,
    showReceiptSourceSheet: Boolean,
    showRecurringSheet: Boolean,
    showDatePicker: Boolean,
    onDismissAddCategory: () -> Unit,
    onDismissAddMember: () -> Unit,
    onDismissReceiptSheet: () -> Unit,
    onDismissRecurringSheet: () -> Unit,
    onDismissDatePicker: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPickPdf: () -> Unit,
    viewModel: NuevoGastoViewModel
) {
    uiState.pendingDuplicateWarning?.let { warning ->
        DuplicateMovementConfirmDialog(
            descripcion = warning.descripcion,
            montoClp = warning.montoClp,
            fechaIso = warning.fechaIso,
            onDismiss = viewModel::dismissDuplicateWarning,
            onConfirm = viewModel::confirmDuplicateSave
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
            onDismiss = onDismissAddCategory,
            onConfirm = { newName ->
                viewModel.addCategory(newName)
                onDismissAddCategory()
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
            onDismiss = onDismissAddMember,
            onConfirm = { nombre, email ->
                viewModel.addMember(email = email, nombre = nombre)
                onDismissAddMember()
            }
        )
    }

    if (showReceiptSourceSheet) {
        ReceiptSourceBottomSheet(
            onDismiss = onDismissReceiptSheet,
            onTakePhoto = {
                onDismissReceiptSheet()
                onTakePhoto()
            },
            onPickFromGallery = {
                onDismissReceiptSheet()
                onPickFromGallery()
            },
            onPickPdf = {
                onDismissReceiptSheet()
                onPickPdf()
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
            onDismiss = onDismissRecurringSheet
        )
    }

    if (showDatePicker) {
        ExpenseDatePickerDialog(
            initialFechaIso = uiState.fechaIso,
            onDateSelected = viewModel::onDateSelected,
            onDismiss = onDismissDatePicker
        )
    }
}

@Composable
private fun BankSuggestionsCarouselHost(
    uiState: NuevoGastoUiState,
    undoLabel: String,
    onShowActionSnackbar: (String, String, () -> Unit) -> Unit,
    viewModel: NuevoGastoViewModel
) {
    var activeIndex by rememberSaveable(uiState.bankSuggestions.size) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, uiState.bankSuggestions.lastIndex)
    val suggestion = uiState.bankSuggestions[safeIndex]
    val dismissedMsg = stringResource(R.string.expense_suggestion_dismissed)
    BankSuggestionBanner(
        suggestion = suggestion,
        position = safeIndex + 1,
        total = uiState.bankSuggestions.size,
        isApplied = uiState.appliedSuggestionId == suggestion.id,
        isSaving = uiState.isSaving,
        onNext = { activeIndex = (safeIndex + 1) % uiState.bankSuggestions.size },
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

private class ReceiptCaptureActions(
    val onTakePhoto: () -> Unit,
    val onPickFromGallery: () -> Unit,
    val onPickPdf: () -> Unit
)

@Composable
private fun rememberReceiptCaptureActions(
    onReceiptCaptured: (android.net.Uri) -> Unit,
    onShowSnackbar: (String) -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
): ReceiptCaptureActions {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val currentOnCaptured by rememberUpdatedState(onReceiptCaptured)
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uriString = pendingCameraUriString
        pendingCameraUriString = null
        if (success && !uriString.isNullOrBlank()) {
            currentOnCaptured(uriString.toUri())
        } else if (!uriString.isNullOrBlank()) {
            coroutineScope.launch(ioDispatcher) {
                deleteTempReceiptUri(context, uriString.toUri())
            }
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) currentOnCaptured(uri) }

    val pickPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) currentOnCaptured(uri) }

    val cameraUnavailableMsg = stringResource(R.string.expense_camera_unavailable)
    val tempPhotoErrorMsg = stringResource(R.string.expense_temp_photo_error)
    val galleryUnavailableMsg = stringResource(R.string.expense_gallery_unavailable)
    val filePickerUnavailableMsg = stringResource(R.string.expense_file_picker_unavailable)

    return ReceiptCaptureActions(
        onTakePhoto = {
            coroutineScope.launch {
                val photoUri = withContext(ioDispatcher) { createTempReceiptUri(context) }
                if (photoUri != null) {
                    pendingCameraUriString = photoUri.toString()
                    try {
                        takePictureLauncher.launch(photoUri)
                    } catch (_: ActivityNotFoundException) {
                        pendingCameraUriString = null
                        withContext(ioDispatcher) { deleteTempReceiptUri(context, photoUri) }
                        currentOnShowSnackbar(cameraUnavailableMsg)
                    } catch (_: SecurityException) {
                        pendingCameraUriString = null
                        withContext(ioDispatcher) { deleteTempReceiptUri(context, photoUri) }
                        currentOnShowSnackbar(cameraUnavailableMsg)
                    }
                } else {
                    currentOnShowSnackbar(tempPhotoErrorMsg)
                }
            }
        },
        onPickFromGallery = {
            try {
                pickPhotoLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            } catch (_: ActivityNotFoundException) {
                currentOnShowSnackbar(galleryUnavailableMsg)
            }
        },
        onPickPdf = {
            try {
                pickPdfLauncher.launch(arrayOf(ReceiptImageAnalyzer.PDF_MIME_TYPE))
            } catch (_: ActivityNotFoundException) {
                currentOnShowSnackbar(filePickerUnavailableMsg)
            }
        }
    )
}

@Composable
private fun NuevoGastoBottomBar(
    uiState: NuevoGastoUiState,
    isIngreso: Boolean,
    isTransferencia: Boolean,
    onSaveTemplate: () -> Unit,
    onSave: () -> Unit
) {
    val usePositiveTotal = isIngreso && uiState.montoClpPreview > 0L
    val ctaLabel = resolveBottomBarCtaLabel(
        isIngreso = isIngreso,
        isTransferencia = isTransferencia,
        transferCount = uiState.selectedTransferRecipients.size
    )
    val showSaveTemplate = !isIngreso && !isTransferencia &&
        uiState.descripcion.isNotBlank() &&
        uiState.montoOriginalParsed > 0.0

    val bottomNavInset = LocalBottomNavigationInsetPadding.current

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (bottomNavInset > 0.dp) {
                        Modifier.navigationBarsPadding()
                    } else {
                        Modifier
                    }
                )
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (rememberShouldStackCompact(fontScaleThreshold = 1.25f, minWidthDp = 380.dp)) {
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
                        BottomBarTotalPreview(
                            moneda = uiState.moneda,
                            montoClpPreview = uiState.montoClpPreview,
                            usePositiveTotal = usePositiveTotal,
                            modifier = Modifier.weight(1f)
                        )
                        if (showSaveTemplate) {
                            SaveTemplateIconButton(onClick = onSaveTemplate)
                        }
                    }
                    BottomBarSaveButton(
                        ctaLabel = ctaLabel,
                        isSaving = uiState.isSaving,
                        enabled = !uiState.isSaving && uiState.userEmail.isNotBlank(),
                        onClick = onSave,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BottomBarTotalPreview(
                        moneda = uiState.moneda,
                        montoClpPreview = uiState.montoClpPreview,
                        usePositiveTotal = usePositiveTotal,
                        modifier = Modifier.weight(1f)
                    )
                    if (showSaveTemplate) {
                        SaveTemplateIconButton(onClick = onSaveTemplate)
                    }
                    BottomBarSaveButton(
                        ctaLabel = ctaLabel,
                        isSaving = uiState.isSaving,
                        enabled = !uiState.isSaving && uiState.userEmail.isNotBlank(),
                        onClick = onSave
                    )
                }
            }
        }
    }
}

@Composable
private fun resolveBottomBarCtaLabel(
    isIngreso: Boolean,
    isTransferencia: Boolean,
    transferCount: Int
): String = when {
    isTransferencia && transferCount >= 2 ->
        stringResource(R.string.expense_save_transfers_count, transferCount)

    isTransferencia -> stringResource(R.string.expense_save_transfer)

    isIngreso -> stringResource(R.string.expense_save_income)

    else -> stringResource(R.string.expense_save_expense)
}

@Composable
private fun BottomBarTotalPreview(
    moneda: Moneda,
    montoClpPreview: Long,
    usePositiveTotal: Boolean,
    modifier: Modifier = Modifier
) {
    val totalCaption = stringResource(
        if (moneda == Moneda.USD) R.string.expense_clp_equivalent else R.string.common_total
    )
    val totalTextColor = if (usePositiveTotal) {
        MaterialTheme.semanticColors.positive
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(modifier = modifier) {
        Text(
            text = totalCaption,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = if (usePositiveTotal) {
                "+${ValidationUtils.formatClp(montoClpPreview)}"
            } else {
                ValidationUtils.formatClp(montoClpPreview)
            },
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = totalTextColor
        )
    }
}

@Composable
private fun BottomBarSaveButton(
    ctaLabel: String,
    isSaving: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val savingMovementA11y = stringResource(R.string.expense_saving_movement_a11y)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        if (isSaving) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(20.dp)
                    .semantics { contentDescription = savingMovementA11y },
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
            )
        } else {
            Text(text = ctaLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SaveTemplateIconButton(onClick: () -> Unit) {
    val label = stringResource(R.string.expense_save_template_a11y)
    PlainTooltipBox(tooltip = label) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = CuadraCasaIcons.BookmarkAdd,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
