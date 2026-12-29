package com.doclingo.translator.document

import android.graphics.Bitmap
import com.doclingo.translator.ai.GemmaLiteRtEngine
import com.doclingo.translator.data.PageCacheKey
import com.doclingo.translator.data.PageTranslationCache
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TranslatedPage
import com.doclingo.translator.model.TranslationEngineMode
import com.doclingo.translator.ocr.OfflineOcrEngine
import com.doclingo.translator.translation.TextTranslator

/**
 * Coordinates the full offline extraction + translation pipeline for any PDF or CBZ page
 * across both offline engines:
 * - [TranslationEngineMode.FAST_LITE]: PDFBox / ML Kit / Tesseract OCR + ML Kit Translate.
 * - [TranslationEngineMode.AI_GEMMA4_VISION]: On-device Gemma 4 E2B (LiteRT-LM) multimodal
 *   vision OCR + context-aware LLM translation.
 */
class PageTranslationCoordinator(
    private val ocrEngine: OfflineOcrEngine,
    private val translator: TextTranslator,
    private val gemmaEngine: GemmaLiteRtEngine,
    private val cache: PageTranslationCache
) {

    suspend fun translatePage(
        session: DocumentSession,
        pageIndex: Int,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        engineMode: TranslationEngineMode = TranslationEngineMode.FAST_LITE,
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
            forceOcr = effectiveForceOcr,
            engineMode = engineMode
        )

        if (!bypassCache) {
            cache.get(cacheKey)?.let { return it }
        }

        val result = when (engineMode) {
            TranslationEngineMode.FAST_LITE -> translateFastLite(
                session = session,
                pageIndex = pageIndex,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                readingDirection = readingDirection,
                forceOcrOnPdf = forceOcrOnPdf,
                preRenderedBitmap = preRenderedBitmap
            )
            TranslationEngineMode.AI_GEMMA4_VISION -> translateWithGemma4(
                session = session,
                pageIndex = pageIndex,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                readingDirection = readingDirection,
                forceOcrOnPdf = forceOcrOnPdf,
                preRenderedBitmap = preRenderedBitmap
            )
        }

        cache.put(cacheKey, result)
        return result
    }

    private suspend fun translateFastLite(
        session: DocumentSession,
        pageIndex: Int,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        forceOcrOnPdf: Boolean,
        preRenderedBitmap: Bitmap?
    ): TranslatedPage {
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

        return TranslatedPage(
            pageIndex = pageIndex,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            regions = translatedRegions,
            usedOcr = usedOcr
        )
    }

    private suspend fun translateWithGemma4(
        session: DocumentSession,
        pageIndex: Int,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        forceOcrOnPdf: Boolean,
        preRenderedBitmap: Bitmap?
    ): TranslatedPage {
        // For digital PDFs with selectable text, preserve exact PDFBox coordinates
        // while using Gemma 4 E2B for full-page context-aware LLM translation.
        if (session.type == DocumentType.PDF && !forceOcrOnPdf) {
            val embeddedRegions = session.extractEmbeddedText(pageIndex, readingDirection)
            val embeddedCharCount = embeddedRegions.sumOf { it.originalText.count { ch -> !ch.isWhitespace() } }
            if (embeddedRegions.isNotEmpty() && embeddedCharCount >= MIN_EMBEDDED_TEXT_CHARS) {
                val translated = gemmaEngine.translateRegionsWithContext(
                    regions = embeddedRegions,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage
                )
                return TranslatedPage(
                    pageIndex = pageIndex,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    regions = translated,
                    usedOcr = false
                )
            }
        }

        // For CBZ comics or scanned/image PDFs: run Gemma 4 E2B multimodal Vision OCR + Translation.
        val ownedBitmap = preRenderedBitmap == null
        val bitmap = preRenderedBitmap ?: session.renderPage(pageIndex, maxDimensionPx = 1800)
        try {
            var regions = gemmaEngine.extractAndTranslateImage(
                bitmap = bitmap,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                readingDirection = readingDirection
            )

            // Resilient fallback: if Gemma returned empty JSON on a complex page,
            // locate regions with local OCR and translate them with Gemma 4 context-aware LLM.
            if (regions.isEmpty()) {
                val ocrRegions = ocrEngine.recognize(
                    bitmap = bitmap,
                    sourceLanguage = sourceLanguage,
                    readingDirection = readingDirection
                )
                if (ocrRegions.isNotEmpty()) {
                    regions = gemmaEngine.translateRegionsWithContext(
                        regions = ocrRegions,
                        sourceLanguage = sourceLanguage,
                        targetLanguage = targetLanguage
                    )
                }
            }

            return TranslatedPage(
                pageIndex = pageIndex,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                regions = regions,
                usedOcr = true
            )
        } finally {
            if (ownedBitmap) {
                bitmap.recycle()
            }
        }
    }

    fun getCachedPage(
        documentId: String,
        pageIndex: Int,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        forceOcr: Boolean,
        engineMode: TranslationEngineMode
    ): TranslatedPage? = cache.get(
        PageCacheKey(documentId, pageIndex, sourceLanguage, targetLanguage, forceOcr, engineMode)
    )

    fun clearCache() {
        cache.clear()
    }

    companion object {
        private const val MIN_EMBEDDED_TEXT_CHARS = 5
    }
}
