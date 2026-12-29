package com.doclingo.translator.export

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.doclingo.translator.document.DocumentSession
import com.doclingo.translator.document.PageTranslationCoordinator
import com.doclingo.translator.model.ExportFormat
import com.doclingo.translator.model.ExportScope
import com.doclingo.translator.model.OverlayStyle
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TranslatedPage
import com.doclingo.translator.model.TranslationEngineMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

data class ExportProgress(
    val currentPage: Int,
    val totalPages: Int
)

/**
 * Exports translated documents offline into:
 * 1. Visual Overlay PDF (preserves images/comics + translated speech-bubble/block overlays)
 * 2. Clean Text PDF (Unicode/Arabic/CJK-safe paginated readable document via Android PdfDocument)
 * 3. Translated CBZ archive (ZIP of translated comic page JPEGs)
 */
class TranslatedDocumentExporter(
    private val coordinator: PageTranslationCoordinator
) {

    suspend fun export(
        session: DocumentSession,
        outputStream: OutputStream,
        format: ExportFormat,
        scope: ExportScope,
        currentPageIndex: Int,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        engineMode: TranslationEngineMode,
        overlayStyle: OverlayStyle,
        overlayOpacity: Float,
        forceOcrOnPdf: Boolean,
        onProgress: (ExportProgress) -> Unit
    ) = withContext(Dispatchers.IO) {
        val pageIndices = when (scope) {
            ExportScope.ALL_PAGES -> (0 until session.pageCount).toList()
            ExportScope.CURRENT_PAGE -> listOf(currentPageIndex.coerceIn(0, session.pageCount - 1))
        }

        when (format) {
            ExportFormat.PDF_OVERLAY -> exportVisualOverlayPdf(
                session = session,
                pageIndices = pageIndices,
                outputStream = outputStream,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                readingDirection = readingDirection,
                engineMode = engineMode,
                overlayStyle = overlayStyle,
                overlayOpacity = overlayOpacity,
                forceOcrOnPdf = forceOcrOnPdf,
                onProgress = onProgress
            )
            ExportFormat.PDF_TEXT -> exportCleanTextPdf(
                session = session,
                pageIndices = pageIndices,
                outputStream = outputStream,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                readingDirection = readingDirection,
                engineMode = engineMode,
                forceOcrOnPdf = forceOcrOnPdf,
                onProgress = onProgress
            )
            ExportFormat.CBZ_OVERLAY -> exportTranslatedCbz(
                session = session,
                pageIndices = pageIndices,
                outputStream = outputStream,
                sourceLanguage = sourceLanguage,
                targetLanguage = targetLanguage,
                readingDirection = readingDirection,
                engineMode = engineMode,
                overlayStyle = overlayStyle,
                overlayOpacity = overlayOpacity,
                forceOcrOnPdf = forceOcrOnPdf,
                onProgress = onProgress
            )
        }
    }

    private suspend fun exportVisualOverlayPdf(
        session: DocumentSession,
        pageIndices: List<Int>,
        outputStream: OutputStream,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        engineMode: TranslationEngineMode,
        overlayStyle: OverlayStyle,
        overlayOpacity: Float,
        forceOcrOnPdf: Boolean,
        onProgress: (ExportProgress) -> Unit
    ) {
        val pdfDocument = PdfDocument()
        try {
            pageIndices.forEachIndexed { idx, pageIndex ->
                coroutineContext.ensureActive()
                onProgress(ExportProgress(idx + 1, pageIndices.size))

                val bitmap = session.renderPage(pageIndex, maxDimensionPx = 1600)
                try {
                    val translatedPage = coordinator.translatePage(
                        session = session,
                        pageIndex = pageIndex,
                        sourceLanguage = sourceLanguage,
                        targetLanguage = targetLanguage,
                        readingDirection = readingDirection,
                        engineMode = engineMode,
                        forceOcrOnPdf = forceOcrOnPdf,
                        preRenderedBitmap = bitmap
                    )

                    val pageInfo = PdfDocument.PageInfo.Builder(
                        bitmap.width,
                        bitmap.height,
                        idx + 1
                    ).create()
                    val pdfPage = pdfDocument.startPage(pageInfo)
                    pdfPage.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    PageOverlayRenderer.drawOverlays(
                        canvas = pdfPage.canvas,
                        pageWidth = bitmap.width.toFloat(),
                        pageHeight = bitmap.height.toFloat(),
                        regions = translatedPage.regions,
                        targetLanguage = targetLanguage,
                        overlayStyle = overlayStyle,
                        opacity = overlayOpacity
                    )
                    pdfDocument.finishPage(pdfPage)
                } finally {
                    bitmap.recycle()
                }
            }
            pdfDocument.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdfDocument.close()
        }
    }

    private suspend fun exportCleanTextPdf(
        session: DocumentSession,
        pageIndices: List<Int>,
        outputStream: OutputStream,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        engineMode: TranslationEngineMode,
        forceOcrOnPdf: Boolean,
        onProgress: (ExportProgress) -> Unit
    ) {
        // Standard A4 in 72 dpi points: 595 x 842
        val pageWidth = 595
        val pageHeight = 842
        val margin = 44
        val contentWidth = pageWidth - margin * 2
        val maxY = pageHeight - margin

        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(27, 86, 198)
            textSize = 11f
            isFakeBoldText = true
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(24, 30, 42)
            textSize = 13f
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 228, 240)
            strokeWidth = 1f
        }

        val direction = if (targetLanguage.isRtl) {
            TextDirectionHeuristics.RTL
        } else {
            TextDirectionHeuristics.FIRSTSTRONG_LTR
        }
        val alignment = if (targetLanguage.isRtl) {
            Layout.Alignment.ALIGN_OPPOSITE
        } else {
            Layout.Alignment.ALIGN_NORMAL
        }

        val pdfDocument = PdfDocument()
        try {
            var outPageNumber = 1

            pageIndices.forEachIndexed { idx, pageIndex ->
                coroutineContext.ensureActive()
                onProgress(ExportProgress(idx + 1, pageIndices.size))

                val translatedPage: TranslatedPage = coordinator.translatePage(
                    session = session,
                    pageIndex = pageIndex,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    readingDirection = readingDirection,
                    engineMode = engineMode,
                    forceOcrOnPdf = forceOcrOnPdf
                )

                val paragraphs = translatedPage.regions
                    .map { it.translatedText.ifBlank { it.originalText }.trim() }
                    .filter { it.isNotEmpty() }

                val pageBlocks = if (paragraphs.isEmpty()) listOf("—") else paragraphs
                var currentPage = pdfDocument.startPage(
                    PdfDocument.PageInfo.Builder(pageWidth, pageHeight, outPageNumber++).create()
                )
                var y = margin.toFloat()

                val headerText = "${session.displayName}  •  ${pageIndex + 1} / ${session.pageCount}  (${sourceLanguage.code.uppercase(Locale.US)} → ${targetLanguage.code.uppercase(Locale.US)})"
                currentPage.canvas.drawText(headerText, margin.toFloat(), y + 12f, headerPaint)
                y += 22f
                currentPage.canvas.drawLine(margin.toFloat(), y, (pageWidth - margin).toFloat(), y, dividerPaint)
                y += 16f

                for (paragraph in pageBlocks) {
                    val layout = StaticLayout.Builder
                        .obtain(paragraph, 0, paragraph.length, bodyPaint, contentWidth)
                        .setAlignment(alignment)
                        .setTextDirection(direction)
                        .setLineSpacing(4f, 1.15f)
                        .build()

                    if (y + layout.height > maxY && y > margin + 50f) {
                        pdfDocument.finishPage(currentPage)
                        currentPage = pdfDocument.startPage(
                            PdfDocument.PageInfo.Builder(pageWidth, pageHeight, outPageNumber++).create()
                        )
                        y = margin.toFloat()
                    }

                    currentPage.canvas.save()
                    currentPage.canvas.translate(margin.toFloat(), y)
                    layout.draw(currentPage.canvas)
                    currentPage.canvas.restore()
                    y += layout.height + 12f
                }

                pdfDocument.finishPage(currentPage)
            }

            pdfDocument.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdfDocument.close()
        }
    }

    private suspend fun exportTranslatedCbz(
        session: DocumentSession,
        pageIndices: List<Int>,
        outputStream: OutputStream,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection,
        engineMode: TranslationEngineMode,
        overlayStyle: OverlayStyle,
        overlayOpacity: Float,
        forceOcrOnPdf: Boolean,
        onProgress: (ExportProgress) -> Unit
    ) {
        ZipOutputStream(outputStream).use { zipOut ->
            pageIndices.forEachIndexed { idx, pageIndex ->
                coroutineContext.ensureActive()
                onProgress(ExportProgress(idx + 1, pageIndices.size))

                val sourceBitmap = session.renderPage(pageIndex, maxDimensionPx = 1800)
                val renderedBitmap = try {
                    val translatedPage = coordinator.translatePage(
                        session = session,
                        pageIndex = pageIndex,
                        sourceLanguage = sourceLanguage,
                        targetLanguage = targetLanguage,
                        readingDirection = readingDirection,
                        engineMode = engineMode,
                        forceOcrOnPdf = forceOcrOnPdf,
                        preRenderedBitmap = sourceBitmap
                    )
                    PageOverlayRenderer.renderOverlayBitmap(
                        sourceBitmap = sourceBitmap,
                        regions = translatedPage.regions,
                        targetLanguage = targetLanguage,
                        overlayStyle = overlayStyle,
                        opacity = overlayOpacity
                    )
                } finally {
                    sourceBitmap.recycle()
                }

                try {
                    val entryName = String.format(Locale.US, "page_%04d.jpg", idx + 1)
                    val buffer = ByteArrayOutputStream()
                    renderedBitmap.compress(Bitmap.CompressFormat.JPEG, 90, buffer)
                    zipOut.putNextEntry(ZipEntry(entryName))
                    zipOut.write(buffer.toByteArray())
                    zipOut.closeEntry()
                } finally {
                    renderedBitmap.recycle()
                }
            }
            zipOut.flush()
        }
    }

    companion object {
        fun buildSuggestedFileName(
            originalName: String,
            targetLanguage: SupportedLanguage,
            format: ExportFormat
        ): String {
            val baseName = originalName
                .substringBeforeLast('.')
                .replace(Regex("[^a-zA-Z0-9._\\-\\u0600-\\u06FF\\u3040-\\u30FF\\u4E00-\\u9FFF\\uAC00-\\uD7AF]+"), "_")
                .trim('_')
                .ifBlank { "translated_document" }
            val ext = when (format) {
                ExportFormat.PDF_OVERLAY, ExportFormat.PDF_TEXT -> "pdf"
                ExportFormat.CBZ_OVERLAY -> "cbz"
            }
            return "${baseName}_${targetLanguage.code}.$ext"
        }

        fun mimeTypeFor(format: ExportFormat): String = when (format) {
            ExportFormat.PDF_OVERLAY, ExportFormat.PDF_TEXT -> "application/pdf"
            ExportFormat.CBZ_OVERLAY -> "application/vnd.comicbook+zip"
        }
    }
}
