package cl.cuadracasa.app.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import cl.cuadracasa.app.di.IoDispatcher
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Locale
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

    @Volatile
    private var pdfBoxInitialized = false

    suspend fun read(uri: Uri): ReadStatementFileResult = withContext(ioDispatcher) {
        val fileName = resolveFileName(uri)
        val mimeType = runCatching { context.contentResolver.getType(uri) }
            .getOrNull()
            .orEmpty()
            .lowercase(Locale.ROOT)
        val isPdfHint = fileName.lowercase(Locale.ROOT).endsWith(".pdf") || "pdf" in mimeType
        val input = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: SecurityException) {
            throw IllegalStateException(
                "El permiso para leer el archivo expiró. Selecciónalo nuevamente.",
                e
            )
        } ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado.")

        val text = input.use { stream ->
            val headerBytes = ByteArray(PDF_MAGIC_HEADER.length)
            var headerLen = 0
            while (headerLen < headerBytes.size) {
                val read = stream.read(headerBytes, headerLen, headerBytes.size - headerLen)
                if (read < 0) break
                headerLen += read
            }
            val header = headerBytes.copyOf(headerLen)
            val isPdf = isPdfHint || hasPdfMagicHeader(header)

            if (isPdf) {
                val statementsDir = File(context.cacheDir, STATEMENTS_CACHE_DIR).apply { mkdirs() }
                cleanupStaleTempFiles(statementsDir)
                val tempFile = File.createTempFile("statement_", ".pdf", statementsDir)
                try {
                    tempFile.outputStream().buffered().use { out ->
                        copyBounded(
                            input = stream,
                            prefix = header,
                            output = out,
                            maxBytes = MAX_STATEMENT_FILE_BYTES,
                            tooLargeMessage = FILE_TOO_LARGE_MESSAGE
                        )
                    }
                    extractPdfText(tempFile, statementsDir)
                } finally {
                    tempFile.delete()
                }
            } else {
                val out = ByteArrayOutputStream()
                copyBounded(
                    input = stream,
                    prefix = header,
                    output = out,
                    maxBytes = MAX_TEXT_STATEMENT_BYTES,
                    tooLargeMessage = TEXT_FILE_TOO_LARGE_MESSAGE
                )
                decodeUtf8OrWindows1252(out.toByteArray())
            }
        }
        ReadStatementFileResult(fileName = fileName, text = text)
    }

    private fun extractPdfText(pdfFile: File, scratchDir: File): String {
        ensurePdfBoxInitialized()
        return try {
            val memoryUsage = MemoryUsageSetting.setupTempFileOnly()
                .setTempDir(scratchDir)
            PDDocument.load(pdfFile, memoryUsage).use { doc ->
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

    private fun ensurePdfBoxInitialized() {
        if (pdfBoxInitialized) return
        synchronized(this) {
            if (!pdfBoxInitialized) {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxInitialized = true
            }
        }
    }

    private fun copyBounded(
        input: InputStream,
        prefix: ByteArray,
        output: OutputStream,
        maxBytes: Long,
        tooLargeMessage: String
    ) {
        var total = 0L
        if (prefix.isNotEmpty()) {
            total += prefix.size
            if (total > maxBytes) {
                throw IllegalStateException(tooLargeMessage)
            }
            output.write(prefix)
        }
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalStateException(tooLargeMessage)
            }
            output.write(buffer, 0, read)
        }
    }

    suspend fun clearStatementsCache() = withContext(ioDispatcher) {
        clearStatementsCache(context)
    }

    companion object {
        internal const val STATEMENTS_CACHE_DIR = "statements"
        internal const val MAX_STATEMENT_FILE_BYTES = 25L * 1024L * 1024L
        internal const val MAX_TEXT_STATEMENT_BYTES = 5L * 1024L * 1024L
        private const val STREAM_BUFFER_BYTES = 8_192
        private const val MAX_PDF_PAGES = 100
        private const val STALE_TEMP_FILE_TTL_MS = 60L * 60L * 1000L
        private const val PDF_MAGIC_HEADER = "%PDF-"
        private const val FILE_TOO_LARGE_MESSAGE =
            "El archivo supera el límite de 25 MB para importar."
        private const val TEXT_FILE_TOO_LARGE_MESSAGE =
            "El archivo de texto/CSV supera el límite de 5 MB para importar."
        private const val ENCRYPTED_PDF_MESSAGE =
            "El PDF está protegido con contraseña. Quita la clave o expórtalo como CSV."

        fun clearStatementsCache(context: Context) {
            val dir = File(context.cacheDir, STATEMENTS_CACHE_DIR)
            dir.listFiles()?.forEach { file ->
                runCatching { file.delete() }
            }
        }

        private fun cleanupStaleTempFiles(dir: File) {
            val cutoff = System.currentTimeMillis() - STALE_TEMP_FILE_TTL_MS
            dir.listFiles()?.forEach { file ->
                if (file.lastModified() < cutoff) {
                    runCatching { file.delete() }
                }
            }
        }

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
