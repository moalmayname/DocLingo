package com.doclingo.translator.document

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ExtractionSource
import com.doclingo.translator.model.NormalizedRect
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.TextRegion
import com.doclingo.translator.ocr.TextBlockPostProcessor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.StringWriter
import kotlin.math.max
import kotlin.math.min

/**
 * Hybrid PDF reader:
 * - Renders pages at crisp resolution with Android's native [PdfRenderer].
 * - Extracts embedded digital text with normalized coordinates using PDFBox-Android.
 * - Returns an empty list for image-only/scanned PDF pages so the caller seamlessly
 *   falls back to offline OCR.
 */
class PdfDocumentSession(
    override val id: String,
    override val displayName: String,
    private val localFile: File
) : DocumentSession {

    override val type: DocumentType = DocumentType.PDF

    private val fileDescriptor: ParcelFileDescriptor =
        ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
    private val pdfRenderer: PdfRenderer = PdfRenderer(fileDescriptor)
    private val renderMutex = Mutex()
    private val textMutex = Mutex()

    override val pageCount: Int = pdfRenderer.pageCount

    override suspend fun renderPage(pageIndex: Int, maxDimensionPx: Int): Bitmap =
        withContext(Dispatchers.IO) {
            renderMutex.withLock {
                require(pageIndex in 0 until pageCount) {
                    "Page index $pageIndex out of bounds for PDF with $pageCount pages"
                }
                pdfRenderer.openPage(pageIndex).use { page ->
                    val pageWidth = page.width.coerceAtLeast(1)
                    val pageHeight = page.height.coerceAtLeast(1)
                    val maxSide = max(pageWidth, pageHeight).toFloat()
                    val scale = (maxDimensionPx.toFloat() / maxSide).coerceIn(1f, 3.0f)

                    val targetWidth = (pageWidth * scale).toInt().coerceAtLeast(1)
                    val targetHeight = (pageHeight * scale).toInt().coerceAtLeast(1)

                    val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }

    override suspend fun extractEmbeddedText(
        pageIndex: Int,
        readingDirection: ReadingDirection
    ): List<TextRegion> = withContext(Dispatchers.IO) {
        textMutex.withLock {
            require(pageIndex in 0 until pageCount) {
                "Page index $pageIndex out of bounds for PDF with $pageCount pages"
            }
            try {
                PDDocument.load(localFile).use { document ->
                    val pdPage = document.getPage(pageIndex)
                    val cropBox = pdPage.cropBox ?: pdPage.mediaBox
                    val pageWidth = cropBox.width.coerceAtLeast(1f)
                    val pageHeight = cropBox.height.coerceAtLeast(1f)

                    val stripper = PositionAwarePdfTextStripper(pageWidth, pageHeight).apply {
                        sortByPosition = true
                        startPage = pageIndex + 1
                        endPage = pageIndex + 1
                    }
                    // Execute extraction
                    stripper.writeText(document, StringWriter())

                    val rawRegions = stripper.capturedRegions
                    if (rawRegions.isEmpty()) {
                        emptyList()
                    } else {
                        TextBlockPostProcessor.process(
                            rawRegions = rawRegions,
                            readingDirection = readingDirection,
                            mergeNearbyBlocks = true
                        )
                    }
                }
            } catch (_: Exception) {
                // On corrupted/unsupported PDF font tables, gracefully fall back to OCR
                emptyList()
            }
        }
    }

    override fun close() {
        runCatching { pdfRenderer.close() }
        runCatching { fileDescriptor.close() }
        runCatching { localFile.delete() }
    }

    /**
     * Subclass of PDFBox's [PDFTextStripper] that records per-line bounding boxes
     * normalized to [0f..1f] in top-left screen coordinates.
     */
    private class PositionAwarePdfTextStripper(
        private val pageWidth: Float,
        private val pageHeight: Float
    ) : PDFTextStripper() {

        val capturedRegions = mutableListOf<TextRegion>()
        private var nextId = 1

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            val cleaned = text?.trim().orEmpty()
            if (cleaned.isNotEmpty() && !textPositions.isNullOrEmpty()) {
                var minX = Float.MAX_VALUE
                var minY = Float.MAX_VALUE
                var maxX = Float.MIN_VALUE
                var maxY = Float.MIN_VALUE

                for (pos in textPositions) {
                    val x = pos.xDirAdj
                    val endX = pos.xDirAdj + pos.widthDirAdj
                    val topY = pos.yDirAdj - pos.heightDir.coerceAtLeast(pos.fontSizeInPt * 0.85f)
                    val bottomY = pos.yDirAdj + pos.fontSizeInPt * 0.2f

                    minX = min(minX, x)
                    maxX = max(maxX, endX)
                    minY = min(minY, topY)
                    maxY = max(maxY, bottomY)
                }

                if (minX < maxX && minY < maxY) {
                    capturedRegions.add(
                        TextRegion(
                            id = nextId++,
                            originalText = cleaned,
                            bounds = NormalizedRect(
                                left = (minX / pageWidth).coerceIn(0f, 1f),
                                top = (minY / pageHeight).coerceIn(0f, 1f),
                                right = (maxX / pageWidth).coerceIn(0f, 1f),
                                bottom = (maxY / pageHeight).coerceIn(0f, 1f)
                            ),
                            source = ExtractionSource.PDF_EMBEDDED_TEXT
                        )
                    )
                }
            }
            super.writeString(text, textPositions)
        }
    }
}
