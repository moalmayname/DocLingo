package com.doclingo.translator.ocr

import com.doclingo.translator.model.NormalizedRect
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.TextRegion
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin post-processor for OCR and PDF text regions.
 * Cleans OCR noise, merges closely stacked speech-bubble lines into coherent blocks,
 * and orders regions cleanly according to reading direction (LTR or RTL/Manga).
 */
object TextBlockPostProcessor {

    private const val MIN_REGION_WIDTH = 0.012f
    private const val MIN_REGION_HEIGHT = 0.008f

    fun process(
        rawRegions: List<TextRegion>,
        readingDirection: ReadingDirection,
        mergeNearbyBlocks: Boolean = true
    ): List<TextRegion> {
        val cleaned = rawRegions
            .mapNotNull { region ->
                val text = normalizeText(region.originalText)
                val rect = region.bounds.clamped()
                if (isMeaningfulText(text) && rect.width >= MIN_REGION_WIDTH && rect.height >= MIN_REGION_HEIGHT) {
                    region.copy(originalText = text, bounds = rect)
                } else {
                    null
                }
            }

        val merged = if (mergeNearbyBlocks) mergeStackedRegions(cleaned) else cleaned
        val sorted = sortReadingOrder(merged, readingDirection)
        return sorted.mapIndexed { index, region -> region.copy(id = index + 1) }
    }

    internal fun normalizeText(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .lines()
            .map { it.trim().replace(Regex("\\s{2,}"), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }

    internal fun isMeaningfulText(text: String): Boolean {
        if (text.isBlank()) return false
        // Must contain at least one letter or digit in any supported script
        return text.any { ch -> Character.isLetterOrDigit(ch) }
    }

    /**
     * Merges vertically adjacent OCR blocks inside the same comic speech bubble or paragraph
     * when they have strong horizontal overlap and a small vertical gap.
     */
    internal fun mergeStackedRegions(regions: List<TextRegion>): List<TextRegion> {
        if (regions.size <= 1) return regions

        val remaining = regions
            .sortedWith(compareBy<TextRegion> { it.bounds.top }.thenBy { it.bounds.left })
            .toMutableList()

        var didMerge = true
        while (didMerge) {
            didMerge = false
            outer@ for (i in 0 until remaining.size) {
                for (j in i + 1 until remaining.size) {
                    val a = remaining[i]
                    val b = remaining[j]
                    if (a.source == b.source && shouldMerge(a.bounds, b.bounds)) {
                        val combinedBounds = NormalizedRect(
                            left = min(a.bounds.left, b.bounds.left),
                            top = min(a.bounds.top, b.bounds.top),
                            right = max(a.bounds.right, b.bounds.right),
                            bottom = max(a.bounds.bottom, b.bounds.bottom)
                        )
                        val combinedText = if (a.bounds.top <= b.bounds.top) {
                            "${a.originalText}\n${b.originalText}"
                        } else {
                            "${b.originalText}\n${a.originalText}"
                        }
                        remaining[i] = a.copy(
                            originalText = combinedText,
                            bounds = combinedBounds
                        )
                        remaining.removeAt(j)
                        didMerge = true
                        break@outer
                    }
                }
            }
        }
        return remaining
    }

    private fun shouldMerge(a: NormalizedRect, b: NormalizedRect): Boolean {
        val horizontalOverlap = min(a.right, b.right) - max(a.left, b.left)
        val minWidth = min(a.width, b.width).coerceAtLeast(0.001f)
        val overlapRatio = horizontalOverlap / minWidth
        if (overlapRatio < 0.45f) return false

        val verticalGap = max(b.top - a.bottom, a.top - b.bottom)
        val maxAllowedGap = min(a.height, b.height).coerceIn(0.008f, 0.028f) * 1.15f
        val centersAligned = abs(a.centerX - b.centerX) <= max(a.width, b.width) * 0.45f

        return verticalGap in -0.01f..maxAllowedGap && centersAligned
    }

    /**
     * Groups regions into visual bands (rows) and sorts horizontally according to reading direction.
     */
    internal fun sortReadingOrder(
        regions: List<TextRegion>,
        direction: ReadingDirection
    ): List<TextRegion> {
        if (regions.size <= 1) return regions

        val bandTolerance = 0.055f
        val sortedByTop = regions.sortedBy { it.bounds.top }
        val bands = mutableListOf<MutableList<TextRegion>>()

        for (region in sortedByTop) {
            val band = bands.firstOrNull { existing ->
                val bandCenterY = existing.map { it.bounds.centerY }.average().toFloat()
                abs(region.bounds.centerY - bandCenterY) <= bandTolerance
            }
            if (band != null) {
                band.add(region)
            } else {
                bands.add(mutableListOf(region))
            }
        }

        return bands.flatMap { band ->
            when (direction) {
                ReadingDirection.LTR -> band.sortedBy { it.bounds.left }
                ReadingDirection.RTL -> band.sortedByDescending { it.bounds.right }
            }
        }
    }
}
