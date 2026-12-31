package cl.cuadracasa.app.ui.expense

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import java.io.File
import java.time.LocalDate

@Composable
internal fun DuplicateMovementConfirmDialog(
    descripcion: String,
    montoClp: Long,
    fechaIso: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.expense_duplicate_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        R.string.expense_duplicate_message,
                        descripcion,
                        ValidationUtils.formatClp(montoClp),
                        fechaIso
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.expense_duplicate_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpenseDatePickerDialog(
    initialFechaIso: String,
    onDateSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val currentLocalDate = runCatching { LocalDate.parse(initialFechaIso) }
        .getOrDefault(DateTimeUtils.todaySantiago())
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = DateTimeUtils.utcMillisFromLocalDate(currentLocalDate)
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val selected = DateTimeUtils.localDateFromUtcMillis(millis)
                        onDateSelected(DateTimeUtils.formatLocalDate(selected))
                    }
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.common_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            DatePicker(state = pickerState)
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
    val cutoffMs = System.currentTimeMillis() - ReceiptImageAnalyzer.STALE_TEMP_FILE_TTL_MS
    dir.listFiles()?.forEach { existing ->
        if (existing.isFile && existing.lastModified() < cutoffMs) {
            runCatching { existing.delete() }
        }
    }
    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}.getOrNull()

internal fun deleteTempReceiptUri(context: Context, uri: Uri) {
    ReceiptImageAnalyzer.deleteTempReceiptUri(context, uri)
}
