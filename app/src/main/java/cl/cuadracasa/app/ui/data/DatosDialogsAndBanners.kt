package cl.cuadracasa.app.ui.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cl.cuadracasa.app.R
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.components.PlainTooltipBox
import cl.cuadracasa.app.ui.settings.formatArchiveCount
import cl.cuadracasa.app.ui.theme.CuadraCasaIcons
import cl.cuadracasa.app.ui.theme.semanticColors

@Composable
internal fun DatosDeleteConfirmDialog(
    movimiento: Movimiento,
    isPending: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val titleText = movimiento.descripcion.ifBlank { movimiento.categoria }
    val suffix = stringResource(
        if (isPending) {
            R.string.datos_delete_dialog_pending_suffix
        } else {
            R.string.datos_delete_dialog_synced_suffix
        }
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.datos_delete_dialog_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        R.string.datos_delete_dialog_message,
                        titleText,
                        ValidationUtils.formatClp(movimiento.montoClp),
                        movimiento.fecha,
                        suffix
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.common_delete),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

@Composable
internal fun DatosHeaderRow(
    syncedCount: Int,
    pendingCount: Int,
    showExportCsv: Boolean,
    onExportCsv: () -> Unit
) {
    val exportCsvA11y = stringResource(R.string.datos_export_csv_a11y)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = stringResource(R.string.datos_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = if (pendingCount == 0) {
                    stringResource(R.string.datos_in_sheet_count, syncedCount)
                } else {
                    pluralStringResource(
                        R.plurals.datos_in_sheet_with_pending,
                        pendingCount,
                        syncedCount,
                        pendingCount
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (showExportCsv) {
            OutlinedButton(
                onClick = onExportCsv,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = exportCsvA11y }
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.FileDownload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.datos_export_csv_label),
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
    }
}

@Composable
internal fun DatosArchiveHintBanner(onHide: () -> Unit, onGoToSettings: () -> Unit) {
    val hideArchiveHintA11y = stringResource(R.string.datos_archive_hint_hide_a11y)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.semanticColors.warningContainer,
            contentColor = MaterialTheme.semanticColors.onWarningContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(
                start = 14.dp,
                end = 14.dp,
                top = 14.dp,
                bottom = 6.dp
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = CuadraCasaIcons.Archive,
                    contentDescription = null,
                    tint = MaterialTheme.semanticColors.onWarningContainer,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(20.dp)
                )
                Text(
                    text = stringResource(
                        R.string.datos_archive_hint_message,
                        formatArchiveCount(Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.semanticColors.onWarningContainer,
                    modifier = Modifier.weight(1f)
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                TextButton(
                    onClick = onHide,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.semanticColors.onWarningContainer
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = hideArchiveHintA11y }
                ) {
                    Text(stringResource(R.string.datos_archive_hint_hide))
                }
                TextButton(
                    onClick = onGoToSettings,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.semanticColors.onWarningContainer
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.datos_archive_hint_go_settings))
                }
            }
        }
    }
}

@Composable
internal fun DatosSearchField(
    searchQuery: String,
    onSearchQueryChanged: (String) -> Unit,
    focusRequester: FocusRequester? = null
) {
    val searchA11y = stringResource(R.string.datos_search_a11y)
    val clearSearchLabel = stringResource(R.string.datos_search_clear_a11y)
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchQueryChanged,
        placeholder = {
            Text(
                text = stringResource(R.string.datos_search_placeholder),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (searchQuery.isNotEmpty()) {
                PlainTooltipBox(tooltip = clearSearchLabel) {
                    IconButton(onClick = { onSearchQueryChanged("") }) {
                        Icon(
                            Icons.Default.Clear,
                            contentDescription = clearSearchLabel
                        )
                    }
                }
            }
        },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.nativeKeyEvent.repeatCount == 0 &&
                    event.key == Key.Escape
                ) {
                    if (searchQuery.isNotEmpty()) {
                        onSearchQueryChanged("")
                    } else {
                        focusManager.clearFocus()
                    }
                    true
                } else {
                    false
                }
            }
            .semantics { contentDescription = searchA11y }
    )
}

@Composable
internal fun DatosEmptyStateCard(
    hasFilters: Boolean,
    onClearFilters: () -> Unit,
    onNavigateToRegistrar: () -> Unit
) {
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
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (hasFilters) Icons.Default.Search else CuadraCasaIcons.TableRows,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = stringResource(
                    if (hasFilters) R.string.datos_empty_filtered else R.string.datos_empty_none
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            FilledTonalButton(
                onClick = if (hasFilters) onClearFilters else onNavigateToRegistrar,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    stringResource(
                        if (hasFilters) {
                            R.string.datos_clear_filters
                        } else {
                            R.string.datos_register_movement
                        }
                    )
                )
            }
        }
    }
}
