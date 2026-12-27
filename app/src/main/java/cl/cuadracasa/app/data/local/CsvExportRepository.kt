package cl.cuadracasa.app.data.local

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import cl.cuadracasa.app.di.IoDispatcher
import cl.cuadracasa.app.domain.logic.MovimientosCsvExporter
import cl.cuadracasa.app.domain.model.Movimiento
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ExportedCsvFile(val fileName: String, val uri: Uri)

/**
 * Genera archivos CSV temporales en el directorio de caché configurado en `file_paths.xml`
 * fuera de la capa de Compose/UI.
 */
@Singleton
class CsvExportRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    suspend fun exportMovimientosCsv(
        pendingMovimientos: List<Movimiento>,
        syncedMovimientos: List<Movimiento>,
        periodTag: String?,
        displayNameFor: (String) -> String,
        recipientDisplayNameFor: (Movimiento) -> String?
    ): ExportedCsvFile = withContext(ioDispatcher) {
        val csvContent = MovimientosCsvExporter.formatCsv(
            pendingMovimientos = pendingMovimientos,
            syncedMovimientos = syncedMovimientos,
            displayNameFor = displayNameFor,
            recipientDisplayNameFor = recipientDisplayNameFor
        )
        val exportsDir = File(context.cacheDir, EXPORTS_DIR).apply { mkdirs() }
        exportsDir.listFiles()?.forEach { oldFile ->
            if (oldFile.name.endsWith(".csv")) oldFile.delete()
        }
        val fileName = MovimientosCsvExporter.buildFileName(periodTag)
        val file = File(exportsDir, fileName)
        file.writeText(csvContent, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        ExportedCsvFile(fileName = fileName, uri = uri)
    }

    suspend fun clearExportsCache() = withContext(ioDispatcher) {
        val exportsDir = File(context.cacheDir, EXPORTS_DIR)
        exportsDir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    companion object {
        private const val EXPORTS_DIR = "exports"
    }
}
