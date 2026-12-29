package com.doclingo.translator.document

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.TextRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.math.max

/**
 * Random-access CBZ comic archive reader backed by a cached local ZIP file.
 * Sorts pages naturally and decodes bitmaps with memory-safe subsampling.
 */
class CbzDocumentSession(
    override val id: String,
    override val displayName: String,
    private val localFile: File
) : DocumentSession {

    override val type: DocumentType = DocumentType.CBZ

    private val zipFile: ZipFile = ZipFile(localFile)
    private val pageEntries: List<ZipEntry> = zipFile.entries()
        .asSequence()
        .filter { !it.isDirectory && NaturalOrderComparator.isSupportedImageEntry(it.name) }
        .sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }
        .toList()

    private val mutex = Mutex()

    override val pageCount: Int = pageEntries.size

    override suspend fun renderPage(pageIndex: Int, maxDimensionPx: Int): Bitmap =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                require(pageIndex in pageEntries.indices) {
                    "Page index $pageIndex out of bounds for CBZ with $pageCount pages"
                }
                val entry = pageEntries[pageIndex]

                // Pass 1: inspect image dimensions without allocating pixel memory
                val boundsOptions = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                zipFile.getInputStream(entry).use { input ->
                    BitmapFactory.decodeStream(input, null, boundsOptions)
                }

                val sampleSize = calculateInSampleSize(
                    rawWidth = boundsOptions.outWidth,
                    rawHeight = boundsOptions.outHeight,
                    maxDimensionPx = maxDimensionPx
                )

                // Pass 2: decode at memory-safe resolution
                val decodeOptions = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bitmap = zipFile.getInputStream(entry).use { input ->
                    BitmapFactory.decodeStream(input, null, decodeOptions)
                } ?: throw IOException("Failed to decode CBZ image entry: ${entry.name}")

                // Downscale smoothly if still larger than maxDimensionPx
                val maxSide = max(bitmap.width, bitmap.height)
                if (maxSide > maxDimensionPx && maxDimensionPx > 0) {
                    val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
                    val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
                    if (scaled !== bitmap) {
                        bitmap.recycle()
                    }
                    scaled
                } else {
                    bitmap
                }
            }
        }

    override suspend fun extractEmbeddedText(
        pageIndex: Int,
        readingDirection: ReadingDirection
    ): List<TextRegion> {
        // CBZ archives contain raster images only; OCR handles text extraction.
        return emptyList()
    }

    override fun close() {
        runCatching { zipFile.close() }
        runCatching { localFile.delete() }
    }

    companion object {
        internal fun calculateInSampleSize(
            rawWidth: Int,
            rawHeight: Int,
            maxDimensionPx: Int
        ): Int {
            if (rawWidth <= 0 || rawHeight <= 0 || maxDimensionPx <= 0) return 1
            var inSampleSize = 1
            var halfW = rawWidth / 2
            var halfH = rawHeight / 2
            while (max(halfW, halfH) >= maxDimensionPx) {
                inSampleSize *= 2
                halfW /= 2
                halfH /= 2
            }
            return inSampleSize.coerceAtLeast(1)
        }
    }
}
