package cl.cuadracasa.app.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ReadStatementFileResult(val fileName: String, val text: String)

/**
 * Lee archivos PDF o CSV/TXT seleccionados mediante Storage Access Framework sin permisos
 * adicionales de almacenamiento.
 */
@Singleton
class StatementFileReader @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    private val pdfBoxInitialized = AtomicBoolean(false)

    suspend fun read(uri: Uri): ReadStatementFileResult = withContext(Dispatchers.IO) {
        val fileName = resolveFileName(uri)
        val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase()
        val isPdf = fileName.lowercase().endsWith(".pdf") || "pdf" in mimeType

        val text = if (isPdf) {
            extractPdfText(uri)
        } else {
            extractPlainText(uri)
        }
        ReadStatementFileResult(fileName = fileName, text = text)
    }

    private fun extractPdfText(uri: Uri): String {
        if (pdfBoxInitialized.compareAndSet(false, true)) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo PDF seleccionado.")
        return input.use { stream ->
            PDDocument.load(stream).use { doc ->
                if (doc.isEncrypted) {
                    throw IllegalStateException(
                        "El PDF está protegido con contraseña. Quita la clave o expórtalo como CSV."
                    )
                }
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                }
                stripper.getText(doc).orEmpty()
            }
        }
    }

    private fun extractPlainText(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
        return input.use { stream ->
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
                reader.readText()
            }
        }
    }

    private fun resolveFileName(uri: Uri): String {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)?.trim().orEmpty()
                    if (name.isNotBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "cartola" } ?: "cartola"
    }
}
