package com.doclingo.translator.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.doclingo.translator.model.OverlayStyle
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TextRegion
import kotlin.math.max

/**
 * Renders translated text regions onto a page [Bitmap] with proper Unicode shaping,
 * Arabic RTL directionality, and binary-search font auto-fitting inside each bounding box.
 */
object PageOverlayRenderer {

    fun renderOverlayBitmap(
        sourceBitmap: Bitmap,
        regions: List<TextRegion>,
        targetLanguage: SupportedLanguage,
        overlayStyle: OverlayStyle,
        opacity: Float = 0.94f
    ): Bitmap {
        val output = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        drawOverlays(
            canvas = canvas,
            pageWidth = output.width.toFloat(),
            pageHeight = output.height.toFloat(),
            regions = regions,
            targetLanguage = targetLanguage,
            overlayStyle = overlayStyle,
            opacity = opacity
        )
        return output
    }

    fun drawOverlays(
        canvas: Canvas,
        pageWidth: Float,
        pageHeight: Float,
        regions: List<TextRegion>,
        targetLanguage: SupportedLanguage,
        overlayStyle: OverlayStyle,
        opacity: Float = 0.94f
    ) {
        val clampedAlpha = (opacity.coerceIn(0.2f, 1f) * 255).toInt()
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = when (overlayStyle) {
                OverlayStyle.LIGHT_BUBBLE -> Color.argb(clampedAlpha, 255, 255, 255)
                OverlayStyle.DARK_CARD -> Color.argb(clampedAlpha, 18, 22, 31)
                OverlayStyle.TRANSLUCENT -> Color.argb((clampedAlpha * 0.80f).toInt(), 245, 248, 255)
            }
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, pageWidth * 0.0014f)
            color = when (overlayStyle) {
                OverlayStyle.LIGHT_BUBBLE -> Color.argb(180, 200, 210, 228)
                OverlayStyle.DARK_CARD -> Color.argb(180, 86, 128, 224)
                OverlayStyle.TRANSLUCENT -> Color.argb(160, 27, 86, 198)
            }
        }
        val textColor = when (overlayStyle) {
            OverlayStyle.LIGHT_BUBBLE -> Color.rgb(18, 24, 38)
            OverlayStyle.DARK_CARD -> Color.rgb(245, 248, 255)
            OverlayStyle.TRANSLUCENT -> Color.rgb(15, 23, 42)
        }

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            isSubpixelText = true
        }

        val direction = if (targetLanguage.isRtl) {
            TextDirectionHeuristics.RTL
        } else {
            TextDirectionHeuristics.FIRSTSTRONG_LTR
        }

        val padding = max(6f, pageWidth * 0.006f)
        val cornerRadius = max(6f, pageWidth * 0.008f)

        for (region in regions) {
            val text = region.translatedText.ifBlank { region.originalText }.trim()
            if (text.isEmpty()) continue

            val left = (region.bounds.left * pageWidth - padding * 0.4f).coerceAtLeast(2f)
            val top = (region.bounds.top * pageHeight - padding * 0.4f).coerceAtLeast(2f)
            val right = (region.bounds.right * pageWidth + padding * 0.4f).coerceAtMost(pageWidth - 2f)
            val bottom = (region.bounds.bottom * pageHeight + padding * 0.4f).coerceAtMost(pageHeight - 2f)

            val boxWidth = (right - left).coerceAtLeast(28f)
            val boxHeight = (bottom - top).coerceAtLeast(22f)

            val availableW = (boxWidth - padding * 2).toInt().coerceAtLeast(16)
            val availableH = (boxHeight - padding * 1.4f).toInt().coerceAtLeast(14)

            val layout = buildAutoFittedLayout(
                text = text,
                paint = textPaint,
                availableWidth = availableW,
                availableHeight = availableH,
                direction = direction,
                minFontSize = max(9f, pageWidth * 0.010f),
                maxFontSize = max(18f, pageWidth * 0.036f)
            )

            // Expand box slightly vertically if translated text still needs extra breathing room
            val finalHeight = max(boxHeight, layout.height + padding * 1.6f)
            val finalBottom = (top + finalHeight).coerceAtMost(pageHeight - 2f)
            val finalTop = (finalBottom - finalHeight).coerceAtLeast(2f)
            val rect = RectF(left, finalTop, left + boxWidth, finalBottom)

            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)

            canvas.save()
            val textTop = rect.top + ((rect.height() - layout.height) / 2f).coerceAtLeast(padding * 0.5f)
            canvas.translate(rect.left + padding, textTop)
            canvas.clipRect(0f, 0f, availableW.toFloat(), rect.height())
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun buildAutoFittedLayout(
        text: String,
        paint: TextPaint,
        availableWidth: Int,
        availableHeight: Int,
        direction: android.text.TextDirectionHeuristic,
        minFontSize: Float,
        maxFontSize: Float
    ): StaticLayout {
        var low = minFontSize
        var high = maxFontSize
        var bestLayout: StaticLayout? = null

        repeat(8) {
            val mid = (low + high) / 2f
            paint.textSize = mid
            val candidate = StaticLayout.Builder
                .obtain(text, 0, text.length, paint, availableWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(direction)
                .setLineSpacing(0f, 1.08f)
                .setIncludePad(false)
                .build()

            if (candidate.height <= availableHeight) {
                bestLayout = candidate
                low = mid
            } else {
                high = mid
            }
        }

        if (bestLayout != null) return bestLayout!!

        paint.textSize = minFontSize
        return StaticLayout.Builder
            .obtain(text, 0, text.length, paint, availableWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(direction)
            .setLineSpacing(0f, 1.05f)
            .setIncludePad(false)
            .build()
    }
}
