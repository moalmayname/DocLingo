package com.doclingo.translator.ocr

import android.content.Context
import android.graphics.Bitmap
import com.doclingo.translator.model.ExtractionSource
import com.doclingo.translator.model.NormalizedRect
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TextRegion
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream

/**
 * 100% offline OCR engine covering all 5 supported languages:
 * - English & Spanish -> ML Kit Latin Text Recognition (bundled)
 * - Japanese -> ML Kit Japanese Text Recognition (bundled, supports vertical manga text)
 * - Korean -> ML Kit Korean Text Recognition (bundled)
 * - Arabic -> Tesseract4Android with bundled assets/tessdata/ara.traineddata
 */
class OfflineOcrEngine(
    private val context: Context
) : Closeable {

    private val latinRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val japaneseRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    private val koreanRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    private val tesseractMutex = Mutex()
    private var arabicTessApi: TessBaseAPI? = null

    suspend fun recognize(
        bitmap: Bitmap,
        sourceLanguage: SupportedLanguage,
        readingDirection: ReadingDirection
    ): List<TextRegion> = withContext(Dispatchers.Default) {
        val rawRegions = when (sourceLanguage) {
            SupportedLanguage.ENGLISH,
            SupportedLanguage.SPANISH -> runMlKitOcr(bitmap, latinRecognizer)
            SupportedLanguage.JAPANESE -> runMlKitOcr(bitmap, japaneseRecognizer)
            SupportedLanguage.KOREAN -> runMlKitOcr(bitmap, koreanRecognizer)
            SupportedLanguage.ARABIC -> runArabicTesseractOcr(bitmap)
        }
        TextBlockPostProcessor.process(
            rawRegions = rawRegions,
            readingDirection = readingDirection,
            mergeNearbyBlocks = sourceLanguage != SupportedLanguage.ARABIC
        )
    }

    private suspend fun runMlKitOcr(
        bitmap: Bitmap,
        recognizer: TextRecognizer
    ): List<TextRegion> {
        val width = bitmap.width.toFloat().coerceAtLeast(1f)
        val height = bitmap.height.toFloat().coerceAtLeast(1f)
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText = recognizer.process(image).await()

        return visionText.textBlocks.mapIndexedNotNull { index, block ->
            val box = block.boundingBox ?: return@mapIndexedNotNull null
            val text = block.text.trim()
            if (text.isEmpty()) return@mapIndexedNotNull null
            TextRegion(
                id = index + 1,
                originalText = text,
                bounds = NormalizedRect(
                    left = box.left / width,
                    top = box.top / height,
                    right = box.right / width,
                    bottom = box.bottom / height
                ).clamped(),
                source = ExtractionSource.OCR_MLKIT
            )
        }
    }

    private suspend fun runArabicTesseractOcr(bitmap: Bitmap): List<TextRegion> =
        tesseractMutex.withLock {
            val api = getOrInitArabicTesseract() ?: return@withLock emptyList()
            val width = bitmap.width.toFloat().coerceAtLeast(1f)
            val height = bitmap.height.toFloat().coerceAtLeast(1f)

            val safeBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }

            try {
                api.setImage(safeBitmap)
                // Trigger recognition before iterating bounding boxes
                api.getUTF8Text()

                val regions = mutableListOf<TextRegion>()
                val iterator = api.resultIterator
                if (iterator != null) {
                    iterator.begin()
                    var index = 1
                    val level = TessBaseAPI.PageIteratorLevel.RIL_PARA
                    do {
                        val text = iterator.getUTF8Text(level)?.trim().orEmpty()
                        val box = iterator.getBoundingRect(level)
                        if (text.isNotEmpty() && box != null && box.width() > 4 && box.height() > 4) {
                            regions.add(
                                TextRegion(
                                    id = index++,
                                    originalText = text,
                                    bounds = NormalizedRect(
                                        left = box.left / width,
                                        top = box.top / height,
                                        right = box.right / width,
                                        bottom = box.bottom / height
                                    ).clamped(),
                                    source = ExtractionSource.OCR_TESSERACT_ARABIC
                                )
                            )
                        }
                    } while (iterator.next(level))
                    iterator.delete()
                }
                api.clear()
                regions
            } finally {
                if (safeBitmap !== bitmap) {
                    safeBitmap.recycle()
                }
            }
        }

    private fun getOrInitArabicTesseract(): TessBaseAPI? {
        arabicTessApi?.let { return it }
        val dataRoot = ensureArabicTessdataCopied() ?: return null
        val api = TessBaseAPI()
        val initialized = api.init(dataRoot.absolutePath, "ara")
        if (!initialized) {
            api.recycle()
            return null
        }
        api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
        arabicTessApi = api
        return api
    }

    private fun ensureArabicTessdataCopied(): File? {
        val dataRoot = File(context.filesDir, "tesseract")
        val tessDir = File(dataRoot, "tessdata")
        if (!tessDir.exists()) {
            tessDir.mkdirs()
        }
        val targetFile = File(tessDir, "ara.traineddata")
        if (targetFile.exists() && targetFile.length() > 100_000L) {
            return dataRoot
        }
        val tempFile = File(tessDir, "ara.traineddata.tmp")
        return try {
            context.assets.open("tessdata/ara.traineddata").use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (targetFile.exists()) targetFile.delete()
            tempFile.renameTo(targetFile)
            dataRoot
        } catch (_: Exception) {
            tempFile.delete()
            null
        }
    }

    fun isArabicOcrAssetAvailable(): Boolean {
        return try {
            context.assets.open("tessdata/ara.traineddata").use { true }
        } catch (_: Exception) {
            false
        }
    }

    override fun close() {
        runCatching { latinRecognizer.close() }
        runCatching { japaneseRecognizer.close() }
        runCatching { koreanRecognizer.close() }
        runCatching { arabicTessApi?.recycle() }
        arabicTessApi = null
    }
}
