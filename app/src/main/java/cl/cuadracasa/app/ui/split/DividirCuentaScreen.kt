package cl.cuadracasa.app.ui.split

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.ui.expense.ReceiptSourceBottomSheet
import cl.cuadracasa.app.ui.expense.createTempReceiptUri
import cl.cuadracasa.app.ui.expense.deleteTempReceiptUri
import cl.cuadracasa.app.ui.theme.AdaptiveContentContainer
import cl.cuadracasa.app.ui.theme.AdaptiveSegmentedSelector
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.LocalBottomNavigationInsetPadding
import cl.cuadracasa.app.ui.theme.rememberReducedMotionEnabled
import cl.cuadracasa.app.ui.theme.rememberShouldStackCompact
import cl.cuadracasa.app.ui.theme.semanticColors
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DIVIDIR_CUENTA_STEPS = listOf(
    DividirCuentaStep.BOLETA to R.string.split_step_receipt,
    DividirCuentaStep.REPARTO to R.string.split_step_assign,
    DividirCuentaStep.COBRO to R.string.split_step_summary
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DividirCuentaScreen(
    onShowSnackbar: (String) -> Unit,
    onNavigateToRegistrar: () -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    viewModel: DividirCuentaViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnShowSnackbar by rememberUpdatedState(onShowSnackbar)
    val currentOnNavigateToRegistrar by rememberUpdatedState(onNavigateToRegistrar)
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var showReceiptSourceSheet by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showHistorySheet by rememberSaveable { mutableStateOf(false) }
    var showItemDialog by rememberSaveable { mutableStateOf(false) }
    var editingItemId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingItem = editingItemId?.let { id ->
        uiState.draft.items.firstOrNull { it.id == id }
    }
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uriString = pendingCameraUriString
        pendingCameraUriString = null
        if (success && !uriString.isNullOrBlank()) {
            viewModel.scanReceiptImage(uriString.toUri())
        } else if (!uriString.isNullOrBlank()) {
            coroutineScope.launch(ioDispatcher) {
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
    val copiedMsg = stringResource(R.string.split_copied_snackbar)
    val shareChooserTitle = stringResource(R.string.split_share_chooser_title)

    val launchCamera: () -> Unit = {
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
    }

    val launchGallery: () -> Unit = {
        try {
            pickPhotoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            currentOnShowSnackbar(galleryUnavailableMsg)
        }
    }

    val launchPdf: () -> Unit = {
        try {
            pickPdfLauncher.launch(arrayOf(ReceiptImageAnalyzer.PDF_MIME_TYPE))
        } catch (_: ActivityNotFoundException) {
            currentOnShowSnackbar(filePickerUnavailableMsg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is DividirCuentaEvent.ShowSnackbar -> currentOnShowSnackbar(event.message)
                DividirCuentaEvent.NavigateToRegistrar -> currentOnNavigateToRegistrar()
            }
        }
    }

    if (showReceiptSourceSheet) {
        ReceiptSourceBottomSheet(
            onDismiss = { showReceiptSourceSheet = false },
            onTakePhoto = {
                showReceiptSourceSheet = false
                launchCamera()
            },
            onPickFromGallery = {
                showReceiptSourceSheet = false
                launchGallery()
            },
            onPickPdf = {
                showReceiptSourceSheet = false
                launchPdf()
            }
        )
    }

    if (showItemDialog) {
        BillSplitItemEditorDialog(
            initialItem = editingItem,
            onDismiss = {
                showItemDialog = false
                editingItemId = null
            },
            onConfirm = { nombre, cantidad, precio ->
                viewModel.upsertItem(
                    editingId = editingItem?.id,
                    nombre = nombre,
                    cantidad = cantidad,
                    precioTotalClp = precio
                )
                showItemDialog = false
                editingItemId = null
            }
        )
    }

    if (showDatePicker) {
        val currentLocalDate = runCatching { LocalDate.parse(uiState.draft.fechaIso) }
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
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                DatePicker(state = pickerState)
            }
        }
    }

    if (uiState.showPrefillScopeSheet) {
        BillSplitPrefillScopeSheet(
            myShareClp = uiState.myShareAmountClp,
            householdShareClp = uiState.householdShareAmountClp,
            householdCount = uiState.householdParticipantsCount,
            onSelectScope = viewModel::loadInRegistrar,
            onDismiss = viewModel::dismissPrefillScopeSheet
        )
    }

    if (showHistorySheet) {
        BillSplitHistorySheet(
            history = uiState.history,
            onSelectRecord = { record ->
                viewModel.loadFromHistory(record)
                showHistorySheet = false
            },
            onDeleteRecord = viewModel::deleteHistoryRecord,
            onDismiss = { showHistorySheet = false }
        )
    }

    DividirCuentaContent(
        uiState = uiState,
        onSelectStep = viewModel::selectStep,
        onStartNew = viewModel::startNewSplit,
        onOpenHistory = { showHistorySheet = true },
        onOpenReceiptScanner = { showReceiptSourceSheet = true },
        onDismissScanBadge = viewModel::dismissScanBadge,
        onTitleChanged = viewModel::onTitleChanged,
        onOpenDatePicker = { showDatePicker = true },
        onModeSelected = viewModel::onModeSelected,
        onManualTotalChanged = viewModel::onManualTotalChanged,
        onOpenAddItem = {
            editingItemId = null
            showItemDialog = true
        },
        onEditItem = { item ->
            editingItemId = item.id
            showItemDialog = true
        },
        onDeleteItem = viewModel::deleteItem,
        onSplitItemIntoUnits = viewModel::splitItemIntoUnits,
        onAddScannedDiff = viewModel::addScannedDifferenceAsItem,
        onDismissScannedDiff = viewModel::dismissScannedDifference,
        onTipPresetSelected = viewModel::onTipPresetSelected,
        onCustomTipChanged = viewModel::onCustomTipChanged,
        onAdjustmentTypeSelected = viewModel::onAdjustmentTypeSelected,
        onAdjustmentAmountChanged = viewModel::onAdjustmentAmountChanged,
        onExtraDistributionSelected = viewModel::onExtraDistributionSelected,
        onAddParticipant = { viewModel.addParticipant(it) },
        onToggleHouseholdMember = viewModel::toggleHouseholdMember,
        onRemoveParticipant = viewModel::removeParticipant,
        onSelectPayer = viewModel::selectPayer,
        onToggleItemAssignee = viewModel::toggleItemAssignee,
        onToggleItemAssignAll = viewModel::toggleItemAssignAll,
        onAssignRemainingToAll = viewModel::assignRemainingItemsToAll,
        onTogglePaid = { id ->
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            viewModel.toggleParticipantPaid(id)
        },
        onIncludeItemsChanged = viewModel::onIncludeItemBreakdownChanged,
        onAttachReceiptImageChanged = viewModel::onAttachReceiptImageChanged,
        onIncludeTransferChanged = viewModel::onIncludeTransferInfoChanged,
        onTransferInfoChanged = viewModel::onTransferInfoChanged,
        onShare = {
            val text = viewModel.buildShareText()
            val candidateUri = uiState.receiptShareUri
                ?.takeIf { uiState.attachReceiptImage }
                ?.toUri()
            coroutineScope.launch {
                val imageAttachment = if (candidateUri != null) {
                    withContext(ioDispatcher) {
                        val readable = runCatching {
                            context.contentResolver.openAssetFileDescriptor(candidateUri, "r")
                                ?.use { true }
                                ?: false
                        }.getOrDefault(false)
                        if (readable) {
                            val clipData = runCatching {
                                ClipData.newUri(context.contentResolver, "Boleta", candidateUri)
                            }.getOrNull()
                            candidateUri to clipData
                        } else {
                            null
                        }
                    }
                } else {
                    null
                }
                val intent = if (imageAttachment != null) {
                    val (imageUri, imageClipData) = imageAttachment
                    Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, imageUri)
                        putExtra(Intent.EXTRA_TEXT, text)
                        if (imageClipData != null) {
                            clipData = imageClipData
                        }
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                }
                val chooser = Intent.createChooser(intent, shareChooserTitle).apply {
                    if (imageAttachment != null) {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                runCatching {
                    context.startActivity(chooser)
                }.onFailure {
                    currentOnShowSnackbar("No se pudo abrir el menú para compartir el resumen.")
                }
            }
        },
        onCopy = {
            val text = viewModel.buildShareText()
            coroutineScope.launch {
                val copied = runCatching {
                    clipboard.setClipEntry(
                        ClipEntry(ClipData.newPlainText("CuadraCasa", text))
                    )
                }.isSuccess
                if (copied) {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    currentOnShowSnackbar(copiedMsg)
                }
            }
        },
        onLoadInRegistrar = viewModel::onRequestLoadInRegistrar
    )
}

@Composable
internal fun DividirCuentaContent(
    uiState: DividirCuentaUiState,
    onSelectStep: (DividirCuentaStep) -> Unit,
    onStartNew: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenReceiptScanner: () -> Unit,
    onDismissScanBadge: () -> Unit,
    onTitleChanged: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onModeSelected: (cl.cuadracasa.app.domain.model.BillSplitMode) -> Unit,
    onManualTotalChanged: (String) -> Unit,
    onOpenAddItem: () -> Unit,
    onEditItem: (BillSplitItem) -> Unit,
    onDeleteItem: (String) -> Unit,
    onSplitItemIntoUnits: (String) -> Unit,
    onAddScannedDiff: () -> Unit,
    onDismissScannedDiff: () -> Unit,
    onTipPresetSelected: (Int?) -> Unit,
    onCustomTipChanged: (String) -> Unit,
    onAdjustmentTypeSelected: (BillSplitAdjustmentType) -> Unit,
    onAdjustmentAmountChanged: (String) -> Unit,
    onExtraDistributionSelected: (cl.cuadracasa.app.domain.model.ExtraDistributionMode) -> Unit,
    onAddParticipant: (String) -> Unit,
    onToggleHouseholdMember: (cl.cuadracasa.app.domain.model.Integrante) -> Unit,
    onRemoveParticipant: (String) -> Unit,
    onSelectPayer: (String) -> Unit,
    onToggleItemAssignee: (String, String) -> Unit,
    onToggleItemAssignAll: (String) -> Unit,
    onAssignRemainingToAll: () -> Unit,
    onTogglePaid: (String) -> Unit,
    onIncludeItemsChanged: (Boolean) -> Unit,
    onAttachReceiptImageChanged: (Boolean) -> Unit = {},
    onIncludeTransferChanged: (Boolean) -> Unit,
    onTransferInfoChanged: (String) -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onLoadInRegistrar: () -> Unit
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val scrollState = rememberScrollState()

    val backState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
    NavigationBackHandler(
        state = backState,
        isBackEnabled = uiState.currentStep != DividirCuentaStep.BOLETA,
        onBackCompleted = {
            when (uiState.currentStep) {
                DividirCuentaStep.COBRO -> onSelectStep(DividirCuentaStep.REPARTO)
                DividirCuentaStep.REPARTO -> onSelectStep(DividirCuentaStep.BOLETA)
                DividirCuentaStep.BOLETA -> Unit
            }
        }
    )

    LaunchedEffect(uiState.currentStep) {
        scrollState.scrollTo(0)
    }

    AdaptiveContentContainer(maxWidth = 640.dp) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            // Cabecera compacta: acciones Historial / Nueva + barra de 3 pasos
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = onOpenHistory,
                        leadingIcon = {
                            Icon(
                                imageVector = CuadraCasaIcons.History,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = {
                            Text(
                                if (uiState.history.isEmpty()) {
                                    stringResource(R.string.split_history_action)
                                } else {
                                    stringResource(
                                        R.string.split_history_action_count,
                                        uiState.history.size
                                    )
                                }
                            )
                        }
                    )
                    TextButton(
                        onClick = onStartNew,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.split_new_action))
                    }
                }

                AdaptiveSegmentedSelector(
                    options = DIVIDIR_CUENTA_STEPS,
                    selectedOption = DIVIDIR_CUENTA_STEPS.first { it.first == uiState.currentStep },
                    onSelect = { (step, _) -> onSelectStep(step) },
                    labelFor = { (_, labelRes) -> stringResource(labelRes) }
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Cuerpo scrollable del paso activo
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (reducedMotion) {
                    StepBody(
                        step = uiState.currentStep,
                        uiState = uiState,
                        onOpenReceiptScanner = onOpenReceiptScanner,
                        onDismissScanBadge = onDismissScanBadge,
                        onTitleChanged = onTitleChanged,
                        onOpenDatePicker = onOpenDatePicker,
                        onModeSelected = onModeSelected,
                        onManualTotalChanged = onManualTotalChanged,
                        onOpenAddItem = onOpenAddItem,
                        onEditItem = onEditItem,
                        onDeleteItem = onDeleteItem,
                        onSplitItemIntoUnits = onSplitItemIntoUnits,
                        onAddScannedDiff = onAddScannedDiff,
                        onDismissScannedDiff = onDismissScannedDiff,
                        onTipPresetSelected = onTipPresetSelected,
                        onCustomTipChanged = onCustomTipChanged,
                        onAdjustmentTypeSelected = onAdjustmentTypeSelected,
                        onAdjustmentAmountChanged = onAdjustmentAmountChanged,
                        onExtraDistributionSelected = onExtraDistributionSelected,
                        onAddParticipant = onAddParticipant,
                        onToggleHouseholdMember = onToggleHouseholdMember,
                        onRemoveParticipant = onRemoveParticipant,
                        onSelectPayer = onSelectPayer,
                        onToggleItemAssignee = onToggleItemAssignee,
                        onToggleItemAssignAll = onToggleItemAssignAll,
                        onAssignRemainingToAll = onAssignRemainingToAll,
                        onTogglePaid = onTogglePaid,
                        onIncludeItemsChanged = onIncludeItemsChanged,
                        onAttachReceiptImageChanged = onAttachReceiptImageChanged,
                        onIncludeTransferChanged = onIncludeTransferChanged,
                        onTransferInfoChanged = onTransferInfoChanged,
                        onShare = onShare,
                        onCopy = onCopy,
                        onLoadInRegistrar = onLoadInRegistrar
                    )
                } else {
                    AnimatedContent(
                        targetState = uiState.currentStep,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "split_step_transition"
                    ) { step ->
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            StepBody(
                                step = step,
                                uiState = uiState,
                                onOpenReceiptScanner = onOpenReceiptScanner,
                                onDismissScanBadge = onDismissScanBadge,
                                onTitleChanged = onTitleChanged,
                                onOpenDatePicker = onOpenDatePicker,
                                onModeSelected = onModeSelected,
                                onManualTotalChanged = onManualTotalChanged,
                                onOpenAddItem = onOpenAddItem,
                                onEditItem = onEditItem,
                                onDeleteItem = onDeleteItem,
                                onSplitItemIntoUnits = onSplitItemIntoUnits,
                                onAddScannedDiff = onAddScannedDiff,
                                onDismissScannedDiff = onDismissScannedDiff,
                                onTipPresetSelected = onTipPresetSelected,
                                onCustomTipChanged = onCustomTipChanged,
                                onAdjustmentTypeSelected = onAdjustmentTypeSelected,
                                onAdjustmentAmountChanged = onAdjustmentAmountChanged,
                                onExtraDistributionSelected = onExtraDistributionSelected,
                                onAddParticipant = onAddParticipant,
                                onToggleHouseholdMember = onToggleHouseholdMember,
                                onRemoveParticipant = onRemoveParticipant,
                                onSelectPayer = onSelectPayer,
                                onToggleItemAssignee = onToggleItemAssignee,
                                onToggleItemAssignAll = onToggleItemAssignAll,
                                onAssignRemainingToAll = onAssignRemainingToAll,
                                onTogglePaid = onTogglePaid,
                                onIncludeItemsChanged = onIncludeItemsChanged,
                                onAttachReceiptImageChanged = onAttachReceiptImageChanged,
                                onIncludeTransferChanged = onIncludeTransferChanged,
                                onTransferInfoChanged = onTransferInfoChanged,
                                onShare = onShare,
                                onCopy = onCopy,
                                onLoadInRegistrar = onLoadInRegistrar
                            )
                        }
                    }
                }
                val bottomNavInset = LocalBottomNavigationInsetPadding.current
                Spacer(
                    modifier = Modifier
                        .height(8.dp)
                        .then(
                            if (uiState.currentStep == DividirCuentaStep.COBRO &&
                                bottomNavInset > 0.dp
                            ) {
                                Modifier.navigationBarsPadding()
                            } else {
                                Modifier
                            }
                        )
                )
            }

            // Barra inferior fija para Pasos 1 y 2
            if (uiState.currentStep != DividirCuentaStep.COBRO) {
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
                        val stackBottomBar = rememberShouldStackCompact(
                            fontScaleThreshold = 1.25f,
                            minWidthDp = 380.dp
                        )
                        val stackActionButtons = rememberShouldStackCompact(
                            fontScaleThreshold = 1.45f,
                            minWidthDp = 360.dp
                        )
                        val totalBlock: @Composable (Modifier) -> Unit = { mod ->
                            Column(modifier = mod) {
                                Text(
                                    text = stringResource(R.string.common_total),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = ValidationUtils.formatClp(
                                        uiState.calculation.finalTotalClp
                                    ),
                                    style = MaterialTheme.typography.headlineSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (uiState.currentStep == DividirCuentaStep.REPARTO &&
                                    uiState.draft.mode ==
                                    cl.cuadracasa.app.domain.model.BillSplitMode.POR_ITEM &&
                                    uiState.calculation.unassignedItemsCount > 0
                                ) {
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.split_bottom_bar_unassigned_hint,
                                            uiState.calculation.unassignedItemsCount,
                                            uiState.calculation.unassignedItemsCount
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.semanticColors.warning,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        val backButton: @Composable (Modifier) -> Unit = { mod ->
                            OutlinedButton(
                                onClick = { onSelectStep(DividirCuentaStep.BOLETA) },
                                shape = MaterialTheme.shapes.medium,
                                modifier = mod.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.split_back_action))
                            }
                        }
                        val nextEnabled = when (uiState.currentStep) {
                            DividirCuentaStep.BOLETA -> uiState.canAdvanceFromBoleta
                            DividirCuentaStep.REPARTO -> uiState.canAdvanceFromReparto
                            DividirCuentaStep.COBRO -> false
                        }
                        val nextStep = when (uiState.currentStep) {
                            DividirCuentaStep.BOLETA -> DividirCuentaStep.REPARTO
                            DividirCuentaStep.REPARTO -> DividirCuentaStep.COBRO
                            DividirCuentaStep.COBRO -> DividirCuentaStep.COBRO
                        }
                        val nextLabel = when (uiState.currentStep) {
                            DividirCuentaStep.BOLETA ->
                                stringResource(R.string.split_next_to_assign)

                            DividirCuentaStep.REPARTO ->
                                stringResource(R.string.split_next_to_summary)

                            DividirCuentaStep.COBRO -> ""
                        }
                        val nextButton: @Composable (Modifier) -> Unit = { mod ->
                            Button(
                                onClick = { onSelectStep(nextStep) },
                                enabled = nextEnabled,
                                shape = MaterialTheme.shapes.medium,
                                modifier = mod.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = nextLabel,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (stackBottomBar) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                totalBlock(Modifier.fillMaxWidth())
                                if (stackActionButtons &&
                                    uiState.currentStep == DividirCuentaStep.REPARTO
                                ) {
                                    nextButton(Modifier.fillMaxWidth())
                                    backButton(Modifier.fillMaxWidth())
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (uiState.currentStep == DividirCuentaStep.REPARTO) {
                                            backButton(Modifier.weight(1f))
                                        }
                                        nextButton(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                totalBlock(Modifier.weight(1f))
                                if (uiState.currentStep == DividirCuentaStep.REPARTO) {
                                    backButton(Modifier)
                                }
                                nextButton(Modifier)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepBody(
    step: DividirCuentaStep,
    uiState: DividirCuentaUiState,
    onOpenReceiptScanner: () -> Unit,
    onDismissScanBadge: () -> Unit,
    onTitleChanged: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onModeSelected: (cl.cuadracasa.app.domain.model.BillSplitMode) -> Unit,
    onManualTotalChanged: (String) -> Unit,
    onOpenAddItem: () -> Unit,
    onEditItem: (BillSplitItem) -> Unit,
    onDeleteItem: (String) -> Unit,
    onSplitItemIntoUnits: (String) -> Unit,
    onAddScannedDiff: () -> Unit,
    onDismissScannedDiff: () -> Unit,
    onTipPresetSelected: (Int?) -> Unit,
    onCustomTipChanged: (String) -> Unit,
    onAdjustmentTypeSelected: (BillSplitAdjustmentType) -> Unit,
    onAdjustmentAmountChanged: (String) -> Unit,
    onExtraDistributionSelected: (cl.cuadracasa.app.domain.model.ExtraDistributionMode) -> Unit,
    onAddParticipant: (String) -> Unit,
    onToggleHouseholdMember: (cl.cuadracasa.app.domain.model.Integrante) -> Unit,
    onRemoveParticipant: (String) -> Unit,
    onSelectPayer: (String) -> Unit,
    onToggleItemAssignee: (String, String) -> Unit,
    onToggleItemAssignAll: (String) -> Unit,
    onAssignRemainingToAll: () -> Unit,
    onTogglePaid: (String) -> Unit,
    onIncludeItemsChanged: (Boolean) -> Unit,
    onAttachReceiptImageChanged: (Boolean) -> Unit = {},
    onIncludeTransferChanged: (Boolean) -> Unit,
    onTransferInfoChanged: (String) -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onLoadInRegistrar: () -> Unit
) {
    when (step) {
        DividirCuentaStep.BOLETA -> BoletaStepContent(
            uiState = uiState,
            onOpenReceiptScanner = onOpenReceiptScanner,
            onDismissScanBadge = onDismissScanBadge,
            onTitleChanged = onTitleChanged,
            onOpenDatePicker = onOpenDatePicker,
            onModeSelected = onModeSelected,
            onManualTotalChanged = onManualTotalChanged,
            onOpenAddItem = onOpenAddItem,
            onEditItem = onEditItem,
            onDeleteItem = onDeleteItem,
            onSplitItemIntoUnits = onSplitItemIntoUnits,
            onAddScannedDiff = onAddScannedDiff,
            onDismissScannedDiff = onDismissScannedDiff,
            onTipPresetSelected = onTipPresetSelected,
            onCustomTipChanged = onCustomTipChanged,
            onAdjustmentTypeSelected = onAdjustmentTypeSelected,
            onAdjustmentAmountChanged = onAdjustmentAmountChanged,
            onExtraDistributionSelected = onExtraDistributionSelected
        )

        DividirCuentaStep.REPARTO -> RepartoStepContent(
            uiState = uiState,
            onAddParticipant = onAddParticipant,
            onToggleHouseholdMember = onToggleHouseholdMember,
            onRemoveParticipant = onRemoveParticipant,
            onSelectPayer = onSelectPayer,
            onToggleItemAssignee = onToggleItemAssignee,
            onToggleItemAssignAll = onToggleItemAssignAll,
            onSplitItemIntoUnits = onSplitItemIntoUnits,
            onAssignRemainingToAll = onAssignRemainingToAll
        )

        DividirCuentaStep.COBRO -> CobroStepContent(
            uiState = uiState,
            onTogglePaid = onTogglePaid,
            onIncludeItemsChanged = onIncludeItemsChanged,
            onAttachReceiptImageChanged = onAttachReceiptImageChanged,
            onIncludeTransferChanged = onIncludeTransferChanged,
            onTransferInfoChanged = onTransferInfoChanged,
            onShare = onShare,
            onCopy = onCopy,
            onLoadInRegistrar = onLoadInRegistrar
        )
    }
}
