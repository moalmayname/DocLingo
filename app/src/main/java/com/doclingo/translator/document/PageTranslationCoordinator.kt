package com.doclingo.translator.document

import android.graphics.Bitmap
import com.doclingo.translator.data.PageCacheKey
import com.doclingo.translator.data.PageTranslationCache
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TranslatedPage
import com.doclingo.translator.ocr.OfflineOcrEngine
import com.doclingo.translator.translation.TextTranslator

/**
 * Coordinates the full offline extraction + translation pipeline for any PDF or CBZ page:
 * 1. Check in-memory LRU cache.
 * 2. For PDF (unless [forceOcrOnPdf] is enabled), try embedded PDF text extraction first.
 * 3. For CBZ or scanned/image-only PDF pages, run [OfflineOcrEngine] for the source language.
 * 4. Translate all detected regions offline via [TextTranslator].
 * 5. Cache and return [TranslatedPage].
 */
class PageTranslationCoordinator(
    private val ocrEngine: OfflineOcrEngine,
    private val translator: TextTranslator,
    private val cache: PageTranslationCache
) {

    suspend fun translatePage(
        session: DocumentSession,
        pageIndex: Int,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        forceOcrOnPdf: Boolean = false,
        bypassCache: Boolean = false,
        preRenderedBitmap: Bitmap? = null
    ): TranslatedPage {
        val effectiveForceOcr = session.type == DocumentType.CBZ || forceOcrOnPdf
        val cacheKey = PageCacheKey(
            documentId = session.id,
            pageIndex = pageIndex,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            forceOcr = effectiveForceOcr
        )

        if (!bypassCache) {
            cache.get(cacheKey)?.let { return it }
        }

        var usedOcr = false
        var extractedRegions = if (session.type == DocumentType.PDF && !forceOcrOnPdf) {
            session.extractEmbeddedText(pageIndex, readingDirection)
        } else {
            emptyList()
        }

        val embeddedCharCount = extractedRegions.sumOf { it.originalText.count { ch -> !ch.isWhitespace() } }
        if (extractedRegions.isEmpty() || embeddedCharCount < MIN_EMBEDDED_TEXT_CHARS) {
            usedOcr = true
            val ownedBitmap = preRenderedBitmap == null
            val bitmap = preRenderedBitmap ?: session.renderPage(pageIndex, maxDimensionPx = 1800)
            try {
                extractedRegions = ocrEngine.recognize(
                    bitmap = bitmap,
                    sourceLanguage = sourceLanguage,
                    readingDirection = readingDirection
                )
            } finally {
                if (ownedBitmap) {
                    bitmap.recycle()
                }
            }
        }

        val translatedRegions = translator.translateRegions(
            regions = extractedRegions,
            source = sourceLanguage,
            target = targetLanguage
        )

        val result = TranslatedPage(
            pageIndex = pageIndex,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            regions = translatedRegions,
            usedOcr = usedOcr
        )
        cache.put(cacheKey, result)
        return result
    }

    fun getCachedPage(
        documentId: String,
        pageIndex: Int,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        forceOcr: Boolean
    ): TranslatedPage? = cache.get(
        PageCacheKey(documentId, pageIndex, sourceLanguage, targetLanguage, forceOcr)
    )

    fun clearCache() {
        cache.clear()
    }

    companion object {
        private const val MIN_EMBEDDED_TEXT_CHARS = 5
    }
}
