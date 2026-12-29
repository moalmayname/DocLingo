package com.doclingo.translator

import com.doclingo.translator.data.PageCacheKey
import com.doclingo.translator.data.PageTranslationCache
import com.doclingo.translator.document.CbzDocumentSession
import com.doclingo.translator.document.NaturalOrderComparator
import com.doclingo.translator.export.TranslatedDocumentExporter
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ExportFormat
import com.doclingo.translator.model.ExtractionSource
import com.doclingo.translator.model.NormalizedRect
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TextRegion
import com.doclingo.translator.model.TranslatedPage
import com.doclingo.translator.ocr.TextBlockPostProcessor
import com.doclingo.translator.translation.OfflineTranslationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocLingoUnitTests {

    @Test
    fun supportedLanguages_areStrictlyTheFiveRequestedLanguages() {
        val codes = SupportedLanguage.ALL.map { it.code }.toSet()
        assertEquals(5, SupportedLanguage.ALL.size)
        assertEquals(setOf("ar", "en", "es", "ko", "ja"), codes)
        assertTrue(SupportedLanguage.ARABIC.isRtl)
        assertFalse(SupportedLanguage.ENGLISH.isRtl)
        assertFalse(SupportedLanguage.SPANISH.isRtl)
        assertFalse(SupportedLanguage.KOREAN.isRtl)
        assertFalse(SupportedLanguage.JAPANESE.isRtl)
        assertNull(SupportedLanguage.fromCode("fr"))
        assertNull(SupportedLanguage.fromCode("de"))
    }

    @Test
    fun documentTypeDetection_identifiesPdfAndCbzOnly() {
        assertEquals(DocumentType.PDF, DocumentType.detect("manual.pdf", null))
        assertEquals(DocumentType.PDF, DocumentType.detect("report", "application/pdf"))
        assertEquals(DocumentType.CBZ, DocumentType.detect("chapter_01.cbz", null))
        assertEquals(DocumentType.CBZ, DocumentType.detect("comic", "application/vnd.comicbook+zip"))
        assertNull(DocumentType.detect("notes.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertNull(DocumentType.detect("image.png", "image/png"))
    }

    @Test
    fun naturalOrderComparator_sortsComicPagesNaturallyAndFiltersJunk() {
        val entries = listOf(
            "ch1/page10.jpg",
            "ch1/page2.jpg",
            "ch1/page1.jpg",
            "__MACOSX/ch1/._page1.jpg",
            ".DS_Store",
            "ch1/ComicInfo.xml",
            "ch1/page20.webp",
            "ch1/page3.png"
        )

        val sortedImages = entries
            .filter { NaturalOrderComparator.isSupportedImageEntry(it) }
            .sortedWith(NaturalOrderComparator)

        assertEquals(
            listOf(
                "ch1/page1.jpg",
                "ch1/page2.jpg",
                "ch1/page3.png",
                "ch1/page10.jpg",
                "ch1/page20.webp"
            ),
            sortedImages
        )
    }

    @Test
    fun textBlockPostProcessor_mergesSpeechBubbleLinesAndSortsRtlVsLtr() {
        val leftRegion = TextRegion(
            id = 1,
            originalText = "Hello",
            bounds = NormalizedRect(0.10f, 0.20f, 0.35f, 0.25f),
            source = ExtractionSource.OCR_MLKIT
        )
        val leftSecondLine = TextRegion(
            id = 2,
            originalText = "World!",
            bounds = NormalizedRect(0.11f, 0.26f, 0.34f, 0.31f),
            source = ExtractionSource.OCR_MLKIT
        )
        val rightRegion = TextRegion(
            id = 3,
            originalText = "مرحبا بالعالم",
            bounds = NormalizedRect(0.60f, 0.21f, 0.88f, 0.29f),
            source = ExtractionSource.OCR_TESSERACT_ARABIC
        )
        val noise = TextRegion(
            id = 4,
            originalText = "...",
            bounds = NormalizedRect(0.50f, 0.50f, 0.52f, 0.52f),
            source = ExtractionSource.OCR_MLKIT
        )

        val ltr = TextBlockPostProcessor.process(
            rawRegions = listOf(rightRegion, leftSecondLine, leftRegion, noise),
            readingDirection = ReadingDirection.LTR
        )
        assertEquals(2, ltr.size)
        assertEquals("Hello\nWorld!", ltr[0].originalText)
        assertEquals("مرحبا بالعالم", ltr[1].originalText)

        val rtl = TextBlockPostProcessor.process(
            rawRegions = listOf(rightRegion, leftSecondLine, leftRegion, noise),
            readingDirection = ReadingDirection.RTL
        )
        assertEquals(2, rtl.size)
        assertEquals("مرحبا بالعالم", rtl[0].originalText)
        assertEquals("Hello\nWorld!", rtl[1].originalText)
    }

    @Test
    fun translationChunking_preservesMultilingualContentWithinLimit() {
        val longText = buildString {
            repeat(10) { i ->
                append("Paragraph $i: 日本語のテキストと한국어 텍스트와 النص العربي. ")
                append("Esta es una oración de prueba en español.\n\n")
            }
        }
        val chunks = OfflineTranslationEngine.splitIntoChunks(longText, maxChars = 180)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 180 })
        assertTrue(chunks.joinToString("\n").contains("النص العربي"))
        assertTrue(chunks.joinToString("\n").contains("한국어"))
    }

    @Test
    fun exportFileNameBuilder_producesCleanExtensions() {
        assertEquals(
            "manga_vol1_ar.cbz",
            TranslatedDocumentExporter.buildSuggestedFileName(
                originalName = "manga vol1.cbz",
                targetLanguage = SupportedLanguage.ARABIC,
                format = ExportFormat.CBZ_OVERLAY
            )
        )
        assertEquals(
            "guide_ja.pdf",
            TranslatedDocumentExporter.buildSuggestedFileName(
                originalName = "guide.pdf",
                targetLanguage = SupportedLanguage.JAPANESE,
                format = ExportFormat.PDF_OVERLAY
            )
        )
    }

    @Test
    fun pageTranslationCache_evictsLeastRecentlyUsed() {
        val cache = PageTranslationCache(maxEntries = 2)
        val k1 = PageCacheKey("doc", 0, SupportedLanguage.ENGLISH, SupportedLanguage.ARABIC, false)
        val k2 = PageCacheKey("doc", 1, SupportedLanguage.ENGLISH, SupportedLanguage.ARABIC, false)
        val k3 = PageCacheKey("doc", 2, SupportedLanguage.ENGLISH, SupportedLanguage.ARABIC, false)

        val p1 = TranslatedPage(0, SupportedLanguage.ENGLISH, SupportedLanguage.ARABIC, emptyList(), false)
        val p2 = TranslatedPage(1, SupportedLanguage.ENGLISH, SupportedLanguage.ARABIC, emptyList(), false)
        val p3 = TranslatedPage(2, SupportedLanguage.ENGLISH, SupportedLanguage.ARABIC, emptyList(), false)

        cache.put(k1, p1)
        cache.put(k2, p2)
        // Touch k1 so k2 becomes LRU
        assertNotNull(cache.get(k1))
        cache.put(k3, p3)

        assertEquals(2, cache.size())
        assertNotNull(cache.get(k1))
        assertNull(cache.get(k2))
        assertNotNull(cache.get(k3))
    }

    @Test
    fun cbzSampleSizeCalculation_preventsOversizedBitmapDecode() {
        assertEquals(1, CbzDocumentSession.calculateInSampleSize(1200, 1600, 1800))
        assertEquals(2, CbzDocumentSession.calculateInSampleSize(4000, 6000, 1800))
        assertEquals(4, CbzDocumentSession.calculateInSampleSize(8000, 10000, 1800))
    }
}
