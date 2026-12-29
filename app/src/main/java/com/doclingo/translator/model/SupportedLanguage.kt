package com.doclingo.translator.model

import androidx.annotation.StringRes
import com.doclingo.translator.R
import com.google.mlkit.nl.translate.TranslateLanguage

/**
 * Strictly limited to the five requested languages:
 * Arabic, English, Spanish, Korean, and Japanese.
 */
enum class SupportedLanguage(
    val code: String,
    val mlKitCode: String,
    val nativeName: String,
    @param:StringRes val labelRes: Int,
    val isRtl: Boolean
) {
    ARABIC(
        code = "ar",
        mlKitCode = TranslateLanguage.ARABIC,
        nativeName = "العربية",
        labelRes = R.string.lang_ar,
        isRtl = true
    ),
    ENGLISH(
        code = "en",
        mlKitCode = TranslateLanguage.ENGLISH,
        nativeName = "English",
        labelRes = R.string.lang_en,
        isRtl = false
    ),
    SPANISH(
        code = "es",
        mlKitCode = TranslateLanguage.SPANISH,
        nativeName = "Español",
        labelRes = R.string.lang_es,
        isRtl = false
    ),
    KOREAN(
        code = "ko",
        mlKitCode = TranslateLanguage.KOREAN,
        nativeName = "한국어",
        labelRes = R.string.lang_ko,
        isRtl = false
    ),
    JAPANESE(
        code = "ja",
        mlKitCode = TranslateLanguage.JAPANESE,
        nativeName = "日本語",
        labelRes = R.string.lang_ja,
        isRtl = false
    );

    companion object {
        val ALL: List<SupportedLanguage> = entries.toList()

        fun fromCode(code: String?): SupportedLanguage? =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) }

        fun fromMlKitCode(mlKitCode: String): SupportedLanguage? =
            entries.firstOrNull { it.mlKitCode == mlKitCode }
    }
}

enum class DocumentType {
    PDF,
    CBZ;

    companion object {
        fun detect(fileName: String?, mimeType: String?): DocumentType? {
            val lowerName = fileName?.lowercase().orEmpty()
            val lowerMime = mimeType?.lowercase().orEmpty()
            return when {
                lowerName.endsWith(".pdf") || lowerMime == "application/pdf" -> PDF
                lowerName.endsWith(".cbz") ||
                    lowerMime == "application/vnd.comicbook+zip" ||
                    lowerMime == "application/x-cbz" ||
                    (lowerName.endsWith(".zip") && lowerMime.contains("zip")) -> CBZ
                else -> null
            }
        }
    }
}

enum class ExtractionSource {
    PDF_EMBEDDED_TEXT,
    OCR_MLKIT,
    OCR_TESSERACT_ARABIC,
    AI_GEMMA4_VISION
}

enum class TranslationEngineMode {
    FAST_LITE,
    AI_GEMMA4_VISION
}

enum class LocalAiModelStatus {
    NOT_INSTALLED,
    DOWNLOADING,
    IMPORTING,
    READY,
    ERROR
}

/**
 * Resolution-independent bounding box normalized to [0f, 1f] of page width/height.
 */
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun clamped(): NormalizedRect = NormalizedRect(
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f)
    )
}

data class TextRegion(
    val id: Int,
    val originalText: String,
    val translatedText: String = "",
    val bounds: NormalizedRect,
    val source: ExtractionSource
)

data class TranslatedPage(
    val pageIndex: Int,
    val sourceLanguage: SupportedLanguage,
    val targetLanguage: SupportedLanguage,
    val regions: List<TextRegion>,
    val usedOcr: Boolean
)

data class RecentDocument(
    val uriString: String,
    val displayName: String,
    val type: DocumentType,
    val pageCount: Int,
    val lastOpenedMillis: Long
)

enum class ReaderViewMode {
    OVERLAY,
    TEXT,
    SPLIT
}

enum class OverlayStyle {
    LIGHT_BUBBLE,
    DARK_CARD,
    TRANSLUCENT
}

enum class ReadingDirection {
    LTR,
    RTL
}

enum class ExportFormat {
    PDF_OVERLAY,
    PDF_TEXT,
    CBZ_OVERLAY
}

enum class ExportScope {
    ALL_PAGES,
    CURRENT_PAGE
}

enum class AppUiLanguage(val tag: String) {
    SYSTEM(""),
    ENGLISH("en"),
    ARABIC("ar");

    companion object {
        fun fromTag(tag: String?): AppUiLanguage = when {
            tag.isNullOrBlank() -> SYSTEM
            tag.startsWith("ar", ignoreCase = true) -> ARABIC
            tag.startsWith("en", ignoreCase = true) -> ENGLISH
            else -> SYSTEM
        }
    }
}

enum class ModelDownloadState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    DOWNLOADED,
    ERROR
}
