package com.doclingo.translator.document

import android.graphics.Bitmap
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.TextRegion
import java.io.Closeable

interface DocumentSession : Closeable {
    val id: String
    val displayName: String
    val type: DocumentType
    val pageCount: Int

    suspend fun renderPage(pageIndex: Int, maxDimensionPx: Int = 1800): Bitmap

    /**
     * Extracts embedded selectable text with normalized bounding boxes when supported (PDF).
     * Returns empty list for image-only formats (CBZ) or scanned PDF pages.
     */
    suspend fun extractEmbeddedText(
        pageIndex: Int,
        readingDirection: ReadingDirection
    ): List<TextRegion>
}
