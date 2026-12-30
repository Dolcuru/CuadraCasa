package cl.cuadracasa.app.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import cl.cuadracasa.app.di.IoDispatcher
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ReadStatementFileResult(val fileName: String, val text: String)

/**
 * Lee archivos PDF o CSV/TXT seleccionados mediante Storage Access Framework sin permisos
 * adicionales de almacenamiento.
 */
@Singleton
class StatementFileReader @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    private val pdfBoxInitialized = AtomicBoolean(false)

    suspend fun read(uri: Uri): ReadStatementFileResult = withContext(ioDispatcher) {
        val fileName = resolveFileName(uri)
        val mimeType = runCatching { context.contentResolver.getType(uri) }
            .getOrNull()
            .orEmpty()
            .lowercase(Locale.ROOT)
        val bytes = readBoundedBytes(uri)
        val isPdf = fileName.lowercase(Locale.ROOT).endsWith(".pdf") ||
            "pdf" in mimeType ||
            hasPdfMagicHeader(bytes)

        val text = if (isPdf) {
            extractPdfText(bytes)
        } else {
            decodeUtf8OrWindows1252(bytes)
        }
        ReadStatementFileResult(fileName = fileName, text = text)
    }

    private fun extractPdfText(bytes: ByteArray): String {
        if (pdfBoxInitialized.compareAndSet(false, true)) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }
        return try {
            PDDocument.load(bytes).use { doc ->
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                    endPage = minOf(doc.numberOfPages, MAX_PDF_PAGES)
                }
                stripper.getText(doc).orEmpty()
            }
        } catch (_: InvalidPasswordException) {
            throw IllegalStateException(ENCRYPTED_PDF_MESSAGE)
        }
    }

    private fun readBoundedBytes(uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_STATEMENT_FILE_BYTES) {
                    throw IllegalStateException(
                        "El archivo supera el límite de 25 MB para importar."
                    )
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }

    companion object {
        private const val MAX_STATEMENT_FILE_BYTES = 25 * 1024 * 1024
        private const val MAX_PDF_PAGES = 100
        private const val PDF_MAGIC_HEADER = "%PDF-"
        private const val ENCRYPTED_PDF_MESSAGE =
            "El PDF está protegido con contraseña. Quita la clave o expórtalo como CSV."

        internal fun hasPdfMagicHeader(bytes: ByteArray): Boolean {
            if (bytes.size < PDF_MAGIC_HEADER.length) return false
            return bytes.copyOfRange(0, PDF_MAGIC_HEADER.length)
                .toString(StandardCharsets.US_ASCII) == PDF_MAGIC_HEADER
        }

        internal fun decodeUtf8OrWindows1252(bytes: ByteArray): String = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
    }

    private fun resolveFileName(uri: Uri): String {
        runCatching {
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
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "cartola" } ?: "cartola"
    }
}
