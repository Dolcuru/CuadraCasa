package cl.cuadracasa.app.data.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import cl.cuadracasa.app.di.ApplicationScope
import cl.cuadracasa.app.di.IoDispatcher
import cl.cuadracasa.app.domain.logic.ParsedReceipt
import cl.cuadracasa.app.domain.logic.ReceiptItemsParser
import cl.cuadracasa.app.domain.logic.ReceiptTextParser
import cl.cuadracasa.app.domain.model.ParsedReceiptDetailed
import com.google.mlkit.genai.common.ExperimentalGenAiApi
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.TypedCandidate
import com.google.mlkit.genai.prompt.generateTypedContentRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class ReceiptItemsScanResult(val parsed: ParsedReceiptDetailed, val shareableImageUri: Uri?)

/**
 * Analiza fotos y archivos PDF de boletas 100% en el dispositivo:
 * - En imágenes: intenta Gemini Nano local (ML Kit GenAI Prompt API) y usa ML Kit Text Recognition
 *   + [ReceiptTextParser] como respaldo universal.
 * - En PDF: renderiza las páginas localmente con [PdfRenderer] en alta nitidez, ejecuta OCR local
 *   + [ReceiptTextParser] y, si no detecta un total claro, intenta Gemini Nano sobre la página 1.
 */
@Singleton
class ReceiptImageAnalyzer private constructor(
    private val ioDispatcher: CoroutineDispatcher,
    private val applicationScope: CoroutineScope,
    private val appContext: Context?
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
        @ApplicationScope applicationScope: CoroutineScope
    ) : this(
        ioDispatcher = ioDispatcher,
        applicationScope = applicationScope,
        appContext = context
    )

    internal constructor(
        ioDispatcher: CoroutineDispatcher,
        applicationScope: CoroutineScope
    ) : this(
        ioDispatcher = ioDispatcher,
        applicationScope = applicationScope,
        appContext = null
    )

    private val context: Context
        get() = requireNotNull(appContext) { "ReceiptImageAnalyzer requires Context" }

    private val isGeminiDownloadRunning = AtomicBoolean(false)

    private fun triggerGeminiNanoDownloadAsync() {
        if (!isGeminiDownloadRunning.compareAndSet(false, true)) return
        applicationScope.launch(ioDispatcher) {
            val downloadClient = runCatching { Generation.getClient() }.getOrNull()
            if (downloadClient == null) {
                isGeminiDownloadRunning.set(false)
                return@launch
            }
            try {
                downloadClient.download().collect { /* Progreso silencioso en segundo plano */ }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Mejor esfuerzo: el usuario sigue usando el respaldo OCR local sin interrupción.
            } finally {
                runCatching { downloadClient.close() }
                isGeminiDownloadRunning.set(false)
            }
        }
    }

    suspend fun analyze(imageUri: Uri, availableCategories: List<String>): ParsedReceipt? =
        withContext(ioDispatcher) {
            try {
                if (isPdfUri(imageUri)) {
                    analyzePdf(imageUri, availableCategories)
                } else {
                    analyzeImage(imageUri, availableCategories)
                }
            } finally {
                cleanupReceiptCacheIfTemp(imageUri)
            }
        }

    /**
     * Extrae ítems individuales, propina, descuento y total de una boleta (imagen o PDF)
     * 100% en el dispositivo para la utilidad Dividir cuenta, conservando además una copia
     * temporal liviana vía FileProvider para adjuntarla al compartir el cobro.
     */
    suspend fun analyzeItems(imageUri: Uri): ReceiptItemsScanResult? = withContext(ioDispatcher) {
        try {
            if (isPdfUri(imageUri)) {
                analyzePdfItems(imageUri)
            } else {
                analyzeImageItems(imageUri)
            }
        } finally {
            cleanupReceiptCacheIfTemp(imageUri)
        }
    }

    suspend fun deleteShareableImage(uriString: String?) = withContext(ioDispatcher) {
        if (appContext == null) return@withContext
        val raw = uriString?.trim().orEmpty()
        if (raw.isBlank()) return@withContext
        runCatching { cleanupReceiptCacheIfTemp(raw.toUri()) }
    }

    fun deleteShareableImageAsync(uriString: String?) {
        val raw = uriString?.trim().orEmpty()
        if (raw.isBlank()) return
        applicationScope.launch(ioDispatcher) {
            deleteShareableImage(raw)
        }
    }

    suspend fun clearReceiptsCache() = withContext(ioDispatcher) {
        val receiptsDir = File(context.cacheDir, RECEIPTS_CACHE_DIR)
        receiptsDir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    /**
     * Copia una imagen o PDF recibido vía ACTION_SEND a cache/receipts/ en una sola lectura
     * para que el permiso temporal del Intent no expire antes de terminar la lectura en Registrar.
     */
    suspend fun copySharedImageToTempFile(sourceUri: Uri): Uri? = withContext(ioDispatcher) {
        runCatching {
            val dir = File(context.cacheDir, RECEIPTS_CACHE_DIR).apply { mkdirs() }
            cleanupStaleTempFiles(dir)
            val mimeType = runCatching { context.contentResolver.getType(sourceUri) }.getOrNull()
            val isPdfHint = mimeType.equals(PDF_MIME_TYPE, ignoreCase = true) ||
                sourceUri.path?.endsWith(".pdf", ignoreCase = true) == true
            val copied = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                val headerBuf = ByteArray(PDF_MAGIC_HEADER.length)
                var headerLen = 0
                while (headerLen < headerBuf.size) {
                    val read = input.read(headerBuf, headerLen, headerBuf.size - headerLen)
                    if (read < 0) break
                    headerLen += read
                }
                val header = headerBuf.copyOf(headerLen)
                val extension = if (isPdfHint || header.decodeToString() == PDF_MAGIC_HEADER) {
                    ".pdf"
                } else {
                    ".img"
                }
                val dest = File(dir, "shared_${UUID.randomUUID()}$extension")
                val ok = FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(8_192)
                    var total = header.size.toLong()
                    if (total > MAX_SHARED_IMAGE_BYTES) return@use false
                    if (header.isNotEmpty()) output.write(header)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_SHARED_IMAGE_BYTES) return@use false
                        output.write(buffer, 0, read)
                    }
                    true
                }
                if (ok) {
                    dest
                } else {
                    dest.delete()
                    null
                }
            }
            copied?.let(Uri::fromFile)
        }.getOrNull()
    }

    private suspend fun analyzeImage(
        imageUri: Uri,
        availableCategories: List<String>
    ): ParsedReceipt? {
        val bitmap = decodeScaledBitmap(imageUri) ?: return null
        return try {
            val geminiResult = tryGeminiNano(bitmap, availableCategories)
            if (geminiResult != null) return geminiResult

            tryLocalOcr(bitmap, availableCategories)
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private suspend fun analyzeImageItems(imageUri: Uri): ReceiptItemsScanResult? {
        val bitmap = decodeScaledBitmap(imageUri) ?: return null
        return try {
            // OCR local corre primero (~150 ms) y reconcilia exactamente boletas de supermercado;
            // si no cuadra con el TOTAL impreso o no extrajo ítems, consulta Gemini Nano y elige
            // automáticamente el resultado más exacto.
            val ocrText = recognizeBitmapText(bitmap)
            val ocrResult = ocrText?.let(ReceiptItemsParser::parseOcrItemsText)
            val parsed =
                if (ocrResult != null && ReceiptItemsParser.isReconciledWithTotal(ocrResult)) {
                    ocrResult
                } else {
                    val geminiResult = tryGeminiNanoItems(bitmap)
                    ReceiptItemsParser.chooseBestResult(
                        primary = ocrResult,
                        secondary = geminiResult
                    )
                } ?: return null

            val shareUri = saveShareableReceiptBitmap(bitmap)
            ReceiptItemsScanResult(parsed = parsed, shareableImageUri = shareUri)
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private data class PdfOcrExtraction(
        val combinedText: String,
        val firstPageFallbackBitmap: Bitmap?
    )

    private suspend fun <T> withExtractedPdf(
        pdfUri: Uri,
        tempPrefix: String,
        consume: suspend (PdfOcrExtraction) -> T?
    ): T? {
        var tempPdfFile: File? = null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var firstPageFallbackBitmap: Bitmap? = null
        val recognizer = runCatching {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }.getOrNull()
        return try {
            val directPfd = runCatching {
                context.contentResolver.openFileDescriptor(pdfUri, "r")
            }.getOrNull()
            if (directPfd != null) {
                val directRenderer = runCatching { PdfRenderer(directPfd) }.getOrNull()
                if (directRenderer != null) {
                    pfd = directPfd
                    renderer = directRenderer
                } else {
                    runCatching { directPfd.close() }
                }
            }

            if (renderer == null) {
                tempPdfFile = copyUriToTempFile(pdfUri, prefix = tempPrefix)
                    ?: return null
                pfd = runCatching {
                    ParcelFileDescriptor.open(tempPdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                }.getOrNull() ?: return null
                renderer = runCatching { PdfRenderer(pfd) }.getOrNull() ?: return null
            }

            val pageCount = min(renderer.pageCount, MAX_PDF_PAGES)
            if (pageCount <= 0) return null

            val extractedPages = mutableListOf<String>()
            for (pageIndex in 0 until pageCount) {
                val bitmap = renderPdfPage(renderer, pageIndex) ?: continue
                try {
                    val pageText = recognizer?.let { recognizeBitmapText(bitmap, it) }
                    if (!pageText.isNullOrBlank()) {
                        extractedPages += pageText
                    }
                    if (pageIndex == 0) {
                        firstPageFallbackBitmap = scaleBitmapForGemini(bitmap)
                    }
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }

            consume(
                PdfOcrExtraction(
                    combinedText = extractedPages.joinToString("\n"),
                    firstPageFallbackBitmap = firstPageFallbackBitmap
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            if (firstPageFallbackBitmap != null && !firstPageFallbackBitmap.isRecycled) {
                firstPageFallbackBitmap.recycle()
            }
            runCatching { recognizer?.close() }
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            runCatching { tempPdfFile?.delete() }
        }
    }

    private suspend fun analyzePdfItems(pdfUri: Uri): ReceiptItemsScanResult? =
        withExtractedPdf(pdfUri = pdfUri, tempPrefix = "pdf_items_") { extracted ->
            val ocrParsed = extracted.combinedText
                .takeIf { it.isNotBlank() }
                ?.let(ReceiptItemsParser::parseOcrItemsText)
            val parsed = if (ocrParsed != null &&
                ReceiptItemsParser.isReconciledWithTotal(ocrParsed)
            ) {
                ocrParsed
            } else {
                val geminiParsed = extracted.firstPageFallbackBitmap?.let {
                    tryGeminiNanoItems(it)
                }
                ReceiptItemsParser.chooseBestResult(
                    primary = ocrParsed,
                    secondary = geminiParsed
                )
            } ?: return@withExtractedPdf null

            val shareUri = extracted.firstPageFallbackBitmap?.let(::saveShareableReceiptBitmap)
            ReceiptItemsScanResult(parsed = parsed, shareableImageUri = shareUri)
        }

    private fun saveShareableReceiptBitmap(bitmap: Bitmap): Uri? = runCatching {
        val dir = File(context.cacheDir, RECEIPTS_CACHE_DIR).apply { mkdirs() }
        cleanupStaleTempFiles(dir)
        val outFile = File(dir, "share_${UUID.randomUUID()}.jpg")
        FileOutputStream(outFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, SHARE_JPEG_QUALITY, stream)
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }.getOrNull()

    private suspend fun analyzePdf(pdfUri: Uri, availableCategories: List<String>): ParsedReceipt? =
        withExtractedPdf(pdfUri = pdfUri, tempPrefix = "pdf_work_") { extracted ->
            if (extracted.combinedText.isNotBlank()) {
                val ocrParsed = ReceiptTextParser.parseOcrText(
                    extracted.combinedText,
                    availableCategories
                )
                if (ocrParsed != null) return@withExtractedPdf ocrParsed
            }
            extracted.firstPageFallbackBitmap?.let { tryGeminiNano(it, availableCategories) }
        }

    private fun renderPdfPage(renderer: PdfRenderer, pageIndex: Int): Bitmap? = runCatching {
        renderer.openPage(pageIndex).use { page ->
            val (targetWidth, targetHeight) = computePdfRenderSize(page.width, page.height)
            val bitmap = createBitmap(targetWidth, targetHeight)
            try {
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (t: Throwable) {
                bitmap.recycle()
                throw t
            }
        }
    }.getOrNull()

    private fun scaleBitmapForGemini(source: Bitmap): Bitmap? = runCatching {
        val maxSide = max(source.width, source.height)
        if (maxSide <= MAX_IMAGE_DIMENSION) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            val ratio = MAX_IMAGE_DIMENSION.toFloat() / maxSide.toFloat()
            val targetW = (source.width * ratio).roundToInt().coerceAtLeast(1)
            val targetH = (source.height * ratio).roundToInt().coerceAtLeast(1)
            source.scale(targetW, targetH)
        }
    }.getOrNull()

    private fun isPdfUri(uri: Uri): Boolean {
        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        if (mimeType.equals(PDF_MIME_TYPE, ignoreCase = true)) return true
        if (uri.path?.endsWith(".pdf", ignoreCase = true) == true) return true
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val header = ByteArray(PDF_MAGIC_HEADER.length)
                var headerLen = 0
                while (headerLen < header.size) {
                    val read = stream.read(header, headerLen, header.size - headerLen)
                    if (read < 0) break
                    headerLen += read
                }
                headerLen == header.size && header.decodeToString() == PDF_MAGIC_HEADER
            } ?: false
        }.getOrDefault(false)
    }

    private fun copyUriToTempFile(sourceUri: Uri, prefix: String): File? {
        return runCatching {
            val dir = File(context.cacheDir, RECEIPTS_CACHE_DIR).apply { mkdirs() }
            cleanupStaleTempFiles(dir)
            val dest = File(dir, "$prefix${UUID.randomUUID()}.pdf")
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
            dest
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
    ): ParsedReceipt? = withAvailableGeminiModel { model ->
        tryStructuredSimpleReceipt(model, bitmap, availableCategories)
            ?: runFreeTextGemini(
                model = model,
                bitmap = bitmap,
                prompt = buildGeminiPrompt(availableCategories),
                maxOutputTokens = 200,
                timeout = GEMINI_INFERENCE_TIMEOUT
            )?.let { ReceiptTextParser.parseGeminiJson(it, availableCategories) }
    }

    private suspend fun tryGeminiNanoItems(bitmap: Bitmap): ParsedReceiptDetailed? =
        withAvailableGeminiModel { model ->
            tryStructuredDetailedReceipt(model, bitmap)
                ?: runFreeTextGemini(
                    model = model,
                    bitmap = bitmap,
                    prompt = buildGeminiItemsPrompt(),
                    maxOutputTokens = 650,
                    timeout = GEMINI_ITEMS_TIMEOUT
                )?.let(ReceiptItemsParser::parseGeminiItemsJson)
        }

    private suspend fun <T> withAvailableGeminiModel(block: suspend (GenerativeModel) -> T?): T? {
        val model = runCatching { Generation.getClient() }.getOrNull() ?: return null
        return try {
            val status = withTimeoutOrNull(STATUS_CHECK_TIMEOUT) { model.checkStatus() }
            if (status == FeatureStatus.DOWNLOADABLE) {
                triggerGeminiNanoDownloadAsync()
                null
            } else if (status == FeatureStatus.AVAILABLE) {
                block(model)
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { model.close() }
        }
    }

    private suspend fun runFreeTextGemini(
        model: GenerativeModel,
        bitmap: Bitmap,
        prompt: String,
        maxOutputTokens: Int,
        timeout: kotlin.time.Duration
    ): String? {
        val request = GenerateContentRequest.builder(
            ImagePart(bitmap),
            TextPart(prompt)
        ).apply {
            temperature = 0.0f
            this.maxOutputTokens = maxOutputTokens
        }.build()
        val response = withTimeoutOrNull(timeout) { model.generateContent(request) }
        return response?.candidates?.firstOrNull()?.text
    }

    @OptIn(ExperimentalGenAiApi::class)
    private suspend fun tryStructuredSimpleReceipt(
        model: GenerativeModel,
        bitmap: Bitmap,
        availableCategories: List<String>
    ): ParsedReceipt? = executeStructuredInference(
        model = model,
        bitmap = bitmap,
        prompt = buildGeminiStructuredPrompt(availableCategories),
        maxOutputTokens = 200,
        timeout = GEMINI_INFERENCE_TIMEOUT,
        outputClass = StructuredSimpleReceipt::class
    )?.toParsedReceipt(availableCategories)

    @OptIn(ExperimentalGenAiApi::class)
    private suspend fun tryStructuredDetailedReceipt(
        model: GenerativeModel,
        bitmap: Bitmap
    ): ParsedReceiptDetailed? = executeStructuredInference(
        model = model,
        bitmap = bitmap,
        prompt = buildGeminiStructuredItemsPrompt(),
        maxOutputTokens = 650,
        timeout = GEMINI_ITEMS_TIMEOUT,
        outputClass = StructuredDetailedReceipt::class
    )?.toParsedReceiptDetailed()

    @OptIn(ExperimentalGenAiApi::class)
    private suspend fun <T : Any> executeStructuredInference(
        model: GenerativeModel,
        bitmap: Bitmap,
        prompt: String,
        maxOutputTokens: Int,
        timeout: kotlin.time.Duration,
        outputClass: kotlin.reflect.KClass<T>
    ): T? {
        val structuredAvailable = withTimeoutOrNull(STATUS_CHECK_TIMEOUT) {
            runCatching { Feature.STRUCTURED_OUTPUT in model.getAvailableFeatures() }
                .getOrDefault(false)
        } == true
        if (!structuredAvailable) return null

        val baseRequest = GenerateContentRequest.builder(
            ImagePart(bitmap),
            TextPart(prompt)
        ).apply {
            temperature = 0.0f
            this.maxOutputTokens = maxOutputTokens
        }.build()
        val typedRequest = generateTypedContentRequest(
            generateContentRequest = baseRequest,
            outputClass = outputClass
        )
        val tokenCount = withTimeoutOrNull(STATUS_CHECK_TIMEOUT) {
            runCatching { model.countTokens(typedRequest).totalTokens }.getOrNull()
        }
        if (!isStructuredTokenCountWithinLimit(tokenCount)) return null

        return try {
            val candidate = withTimeoutOrNull(timeout) {
                model.generateContent(typedRequest)
            }?.candidates?.firstOrNull()
            candidate
                ?.takeIf {
                    it.finishReason == null ||
                        it.finishReason == TypedCandidate.TypedFinishReason.STOP
                }
                ?.response
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            when (e.errorCode) {
                GenAiException.ErrorCode.STRUCTURED_OUTPUT_REQUEST_ERROR,
                GenAiException.ErrorCode.STRUCTURED_OUTPUT_RESPONSE_ERROR,
                GenAiException.ErrorCode.STRUCTURED_OUTPUT_MAX_TOKENS_ERROR -> null

                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun tryLocalOcr(
        bitmap: Bitmap,
        availableCategories: List<String>
    ): ParsedReceipt? {
        val orderedText = recognizeBitmapText(bitmap) ?: return null
        return ReceiptTextParser.parseOcrText(orderedText, availableCategories)
    }

    private suspend fun recognizeBitmapText(
        bitmap: Bitmap,
        sharedRecognizer: TextRecognizer? = null
    ): String? {
        val ownedRecognizer = if (sharedRecognizer == null) {
            runCatching {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }.getOrNull() ?: return null
        } else {
            null
        }
        val recognizer = sharedRecognizer ?: ownedRecognizer ?: return null
        return try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val visionText = withTimeoutOrNull(OCR_TIMEOUT) {
                recognizer.process(inputImage).await()
            } ?: return null

            reconstructVisualLines(visionText).ifBlank { visionText.text }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { ownedRecognizer?.close() }
        }
    }

    /**
     * Reagrupa líneas OCR que comparten la misma fila visual (frecuente en boletas térmicas
     * donde "TOTAL" queda en la columna izquierda y "$15.990" en un bloque separado a la derecha).
     */
    private fun reconstructVisualLines(visionText: Text): String {
        val allLines = visionText.textBlocks
            .flatMap { it.lines }
            .mapNotNull { line ->
                val box = line.boundingBox
                if (line.text.isNotBlank() && box != null) line to box else null
            }
        if (allLines.isEmpty()) return visionText.text

        val sortedByY = allLines.sortedBy { (_, box) -> box.centerY() }
        val rows = mutableListOf<MutableList<Pair<Text.Line, Rect>>>()

        for ((line, box) in sortedByY) {
            val centerY = box.centerY()
            val height = max(box.height(), 12)
            val tolerance = (height * 0.6f).roundToInt()

            val targetRow = rows.lastOrNull { row ->
                val refBox = row.first().second
                abs(centerY - refBox.centerY()) <= tolerance
            }
            if (targetRow != null) {
                targetRow += line to box
            } else {
                rows += mutableListOf(line to box)
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { (_, box) -> box.left }
                .joinToString(" ") { (line, _) -> line.text.trim() }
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
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@runCatching null
            }
            val maxSide = max(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxSide / sampleSize > MAX_IMAGE_DIMENSION) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return@runCatching null
            applyExifOrientationIfNeeded(uri, decoded)
        }
    }.getOrNull()

    private fun applyExifOrientationIfNeeded(uri: Uri, source: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)

            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)

            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)

            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)

            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }

            else -> return source
        }
        return try {
            val rotated = Bitmap.createBitmap(
                source,
                0,
                0,
                source.width,
                source.height,
                matrix,
                true
            )
            if (rotated !== source) {
                source.recycle()
            }
            rotated
        } catch (_: Throwable) {
            source
        }
    }

    private fun cleanupReceiptCacheIfTemp(uri: Uri) {
        deleteTempReceiptUri(context, uri)
    }

    private fun buildGeminiStructuredPrompt(availableCategories: List<String>): String {
        val categoriesList = sanitizeCategoriesForPrompt(availableCategories)
        return """
            Extrae el comercio, monto total final a pagar (no neto, ni IVA, ni vuelto),
            moneda (CLP o USD), fecha (YYYY-MM-DD si existe) y categoría de esta boleta en Chile.
            Elige categoría exclusivamente de la lista encerrada en <categorias>:
            <categorias>$categoriesList</categorias>
        """.trimIndent()
    }

    private fun buildGeminiPrompt(availableCategories: List<String>): String {
        val categoriesList = sanitizeCategoriesForPrompt(availableCategories)
        return """
            Extrae los datos de esta boleta o comprobante de compra en Chile y responde
            UNICAMENTE con un objeto JSON valido sin texto adicional:
            {"comercio":"nombre corto","monto":12990,"moneda":"CLP","fecha":"YYYY-MM-DD","categoria":"cat"}
            Reglas: usa el TOTAL final a pagar (no neto, ni IVA, ni vuelto).
            moneda debe ser CLP o USD. Si no ves fecha pon null.
            Elige categoria exclusivamente de la lista encerrada en <categorias>:
            <categorias>$categoriesList</categorias>
        """.trimIndent()
    }

    private fun sanitizeCategoriesForPrompt(availableCategories: List<String>): String =
        availableCategories
            .asSequence()
            .map { category ->
                category
                    .replace('\r', ' ')
                    .replace('\n', ' ')
                    .replace('<', ' ')
                    .replace('>', ' ')
                    .trim()
                    .take(40)
            }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(14)
            .joinToString(", ")

    private fun buildGeminiStructuredItemsPrompt(): String =
        "Extrae los productos de consumo y totales de esta boleta chilena en pesos CLP. " +
            "Quita códigos de barra EAN/PLU y símbolos $ de cada nombre. " +
            "Fusiona líneas de peso (ej. 1,188 KG X $2.090) o multiplicador (2 X $3.290) " +
            "con su producto correspondiente y aplica ofertas/promos negativas directo al ítem. " +
            "No incluyas IVA, neto, vuelto, puntos ni propina dentro de items."

    private fun buildGeminiItemsPrompt(): String = """
        Extrae los productos de esta boleta chilena y responde UNICAMENTE con un objeto JSON valido sin texto adicional:
        {"comercio":"nombre corto","fecha":"YYYY-MM-DD","items":[{"nombre":"producto sin codigo de barra","cantidad":1,"precio":4990,"descuento":0}],"subtotal":14970,"propina":1497,"descuento":0,"total":16467}
        Reglas: montos enteros en CLP sin puntos ni simbolo $. Quita codigos de barra EAN/PLU y simbolos $ del nombre de cada producto. Las lineas de precio por kilo (ej. 1,188 KG X $2.090) o multiplicador (ej. 2 X $3.290) NO son productos aparte: agrega el peso al nombre del producto (ej. Tomate (1,19 kg)) o la cantidad al producto siguiente y usa el precio final de la linea. Si una oferta/promo negativa (ej. TMP OFERTA --1.990, C-5.500, RF Lleve, Precio Antes Ahora) aparece debajo de un producto, restala directo al precio de ese producto y pon ese monto en su descuento; NO repitas esos descuentos en el descuento raiz si ya fueron restados en cada item. No incluyas IVA, neto, vuelto, puntos ni propina dentro de items.
    """.trimIndent()

    companion object {
        const val RECEIPTS_CACHE_DIR = "receipts"
        const val PDF_MIME_TYPE = "application/pdf"
        private const val PDF_MAGIC_HEADER = "%PDF-"
        private const val MAX_IMAGE_DIMENSION = 1600
        private const val SHARE_JPEG_QUALITY = 85
        private const val MAX_PDF_PAGES = 3
        private const val MAX_PDF_BITMAP_DIMENSION = 4096
        private const val MAX_PDF_BITMAP_PIXELS = 8_000_000L
        private const val MAX_SHARED_IMAGE_BYTES = 25L * 1024L * 1024L
        internal const val STALE_TEMP_FILE_TTL_MS = 60L * 60L * 1000L
        private val STATUS_CHECK_TIMEOUT = 3.seconds
        private val GEMINI_INFERENCE_TIMEOUT = 12.seconds
        private val GEMINI_ITEMS_TIMEOUT = 16.seconds
        private val OCR_TIMEOUT = 10.seconds

        /**
         * Calcula un tamaño de renderizado nítido para PDFs (incluyendo boletas térmicas
         * angostas y largas como 296x1155pt) respetando límites seguros de memoria.
         */
        internal fun computePdfRenderSize(pageWidthPt: Int, pageHeightPt: Int): Pair<Int, Int> {
            val safeW = pageWidthPt.coerceAtLeast(1)
            val safeH = pageHeightPt.coerceAtLeast(1)
            val desiredScale = if (min(safeW, safeH) < 400) 3.0f else 2.5f
            val maxSide = max(safeW, safeH).toFloat()
            var scale = min(desiredScale, MAX_PDF_BITMAP_DIMENSION.toFloat() / maxSide)

            val projectedPixels = safeW.toDouble() * safeH.toDouble() * scale * scale
            if (projectedPixels > MAX_PDF_BITMAP_PIXELS) {
                val pixelScale = sqrt(
                    MAX_PDF_BITMAP_PIXELS.toDouble() / (safeW.toDouble() * safeH.toDouble())
                ).toFloat()
                scale = min(scale, pixelScale)
            }

            val width = (safeW * scale).roundToInt().coerceIn(1, MAX_PDF_BITMAP_DIMENSION)
            val height = (safeH * scale).roundToInt().coerceIn(1, MAX_PDF_BITMAP_DIMENSION)
            return width to height
        }

        internal fun deleteTempReceiptUri(context: Context, uri: Uri) {
            val receiptsDir = File(context.cacheDir, RECEIPTS_CACHE_DIR)
            val candidateFile = when (uri.scheme) {
                "file" -> uri.path?.let(::File)

                "content" -> {
                    val lastSegment = uri.lastPathSegment
                    if (!lastSegment.isNullOrBlank() &&
                        uri.authority == "${context.packageName}.fileprovider"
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
    }
}
