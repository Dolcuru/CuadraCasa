package cl.cuadracasa.app.data.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import cl.cuadracasa.app.domain.logic.ParsedReceipt
import cl.cuadracasa.app.domain.logic.ReceiptTextParser
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Analiza fotos de boletas 100% en el dispositivo:
 * 1) Intenta Gemini Nano local (ML Kit GenAI Prompt API) si el dispositivo lo tiene disponible.
 * 2) Si no está disponible o falla, usa automáticamente ML Kit Text Recognition (Play Services)
 *    + [ReceiptTextParser] como respaldo universal.
 */
@Singleton
class ReceiptImageAnalyzer @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    suspend fun analyze(imageUri: Uri, availableCategories: List<String>): ParsedReceipt? =
        withContext(Dispatchers.IO) {
            val bitmap = decodeScaledBitmap(imageUri) ?: return@withContext null
            try {
                val geminiResult = tryGeminiNano(bitmap, availableCategories)
                if (geminiResult != null) return@withContext geminiResult

                tryLocalOcr(bitmap, availableCategories)
            } finally {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
                cleanupReceiptCacheIfTemp(imageUri)
            }
        }

    /**
     * Copia una imagen recibida vía ACTION_SEND a cache/receipts/ para que el permiso temporal
     * del Intent no expire antes de terminar la lectura en la pestaña Registrar.
     */
    suspend fun copySharedImageToTempFile(sourceUri: Uri): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, RECEIPTS_CACHE_DIR).apply { mkdirs() }
            cleanupStaleTempFiles(dir)
            val dest = File(dir, "shared_${System.currentTimeMillis()}.img")
            val copied = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(8_192)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_SHARED_IMAGE_BYTES) {
                            return@use false
                        }
                        output.write(buffer, 0, read)
                    }
                    true
                }
            } ?: false
            if (!copied) {
                dest.delete()
                return@runCatching null
            }
            Uri.fromFile(dest)
        }.getOrNull()
    }

    private fun cleanupStaleTempFiles(receiptsDir: File) {
        val cutoff = System.currentTimeMillis() - STALE_TEMP_FILE_TTL_MS
        receiptsDir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    private suspend fun tryGeminiNano(
        bitmap: Bitmap,
        availableCategories: List<String>
    ): ParsedReceipt? {
        val model = runCatching { Generation.getClient() }.getOrNull() ?: return null
        return try {
            val status = withTimeoutOrNull(STATUS_CHECK_TIMEOUT) {
                model.checkStatus()
            }
            if (status != FeatureStatus.AVAILABLE) return null

            val prompt = buildGeminiPrompt(availableCategories)
            val request = GenerateContentRequest.builder(
                ImagePart(bitmap),
                TextPart(prompt)
            ).apply {
                temperature = 0.0f
                maxOutputTokens = 200
            }.build()

            val response = withTimeoutOrNull(GEMINI_INFERENCE_TIMEOUT) {
                model.generateContent(request)
            } ?: return null

            val responseText = response.candidates.firstOrNull()?.text.orEmpty()
            ReceiptTextParser.parseGeminiJson(responseText, availableCategories)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { model.close() }
        }
    }

    private suspend fun tryLocalOcr(
        bitmap: Bitmap,
        availableCategories: List<String>
    ): ParsedReceipt? {
        val recognizer = runCatching {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }.getOrNull() ?: return null
        return try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val visionText = withTimeoutOrNull(OCR_TIMEOUT) {
                recognizer.process(inputImage).await()
            } ?: return null

            val orderedText = reconstructVisualLines(visionText).ifBlank { visionText.text }
            ReceiptTextParser.parseOcrText(orderedText, availableCategories)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { recognizer.close() }
        }
    }

    /**
     * Reagrupa líneas OCR que comparten la misma fila visual (frecuente en boletas térmicas
     * donde "TOTAL" queda en la columna izquierda y "$15.990" en un bloque separado a la derecha).
     */
    private fun reconstructVisualLines(visionText: Text): String {
        val allLines = visionText.textBlocks
            .flatMap { it.lines }
            .filter { it.text.isNotBlank() && it.boundingBox != null }
        if (allLines.isEmpty()) return visionText.text

        val sortedByY = allLines.sortedBy { it.boundingBox!!.centerY() }
        val rows = mutableListOf<MutableList<Text.Line>>()

        for (line in sortedByY) {
            val box = line.boundingBox ?: continue
            val centerY = box.centerY()
            val height = max(box.height(), 12)
            val tolerance = (height * 0.6f).roundToInt()

            val targetRow = rows.lastOrNull { row ->
                val refBox = row.first().boundingBox ?: return@lastOrNull false
                abs(centerY - refBox.centerY()) <= tolerance
            }
            if (targetRow != null) {
                targetRow += line
            } else {
                rows += mutableListOf(line)
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.boundingBox?.left ?: 0 }
                .joinToString(" ") { it.text.trim() }
        }
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val maxSide = max(width, height)
                if (maxSide > MAX_IMAGE_DIMENSION) {
                    val scale = MAX_IMAGE_DIMENSION.toFloat() / maxSide.toFloat()
                    decoder.setTargetSize(
                        (width * scale).roundToInt().coerceAtLeast(1),
                        (height * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val maxSide = max(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxSide / (sampleSize * 2) >= MAX_IMAGE_DIMENSION) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }
    }.getOrNull()

    private fun cleanupReceiptCacheIfTemp(uri: Uri) {
        val receiptsDir = File(context.cacheDir, RECEIPTS_CACHE_DIR)
        val candidateFile = when (uri.scheme) {
            "file" -> uri.path?.let(::File)

            "content" -> {
                val lastSegment = uri.lastPathSegment
                if (!lastSegment.isNullOrBlank() &&
                    uri.authority?.endsWith(".fileprovider") == true
                ) {
                    File(receiptsDir, lastSegment)
                } else {
                    null
                }
            }

            else -> null
        } ?: return

        runCatching {
            val canonicalDir = receiptsDir.canonicalPath.trimEnd(File.separatorChar) +
                File.separatorChar
            val canonicalFile = candidateFile.canonicalPath
            if (canonicalFile.startsWith(canonicalDir) && candidateFile.exists()) {
                candidateFile.delete()
            }
        }
    }

    private fun buildGeminiPrompt(availableCategories: List<String>): String {
        val categoriesList = availableCategories.take(14).joinToString(", ")
        return "Extrae los datos de esta boleta o comprobante de compra en Chile y responde " +
            "UNICAMENTE con un objeto JSON valido sin texto adicional:\n" +
            "{\"comercio\":\"nombre corto del comercio\",\"monto\":12990," +
            "\"moneda\":\"CLP\",\"fecha\":\"YYYY-MM-DD\",\"categoria\":\"categoria\"}\n" +
            "Reglas: usa el TOTAL final a pagar (no neto, ni IVA, ni vuelto). " +
            "moneda debe ser CLP o USD. Si no ves fecha pon null. " +
            "Elige categoria solo entre: $categoriesList."
    }

    companion object {
        const val RECEIPTS_CACHE_DIR = "receipts"
        private const val MAX_IMAGE_DIMENSION = 1600
        private const val MAX_SHARED_IMAGE_BYTES = 25L * 1024L * 1024L
        private const val STALE_TEMP_FILE_TTL_MS = 60L * 60L * 1000L
        private val STATUS_CHECK_TIMEOUT = 3.seconds
        private val GEMINI_INFERENCE_TIMEOUT = 12.seconds
        private val OCR_TIMEOUT = 10.seconds
    }
}
