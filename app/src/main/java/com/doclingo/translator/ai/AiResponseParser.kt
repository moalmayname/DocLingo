package com.doclingo.translator.ai

import com.doclingo.translator.model.ExtractionSource
import com.doclingo.translator.model.NormalizedRect
import com.doclingo.translator.model.TextRegion
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Pure-Kotlin resilient parser for Gemma 4 E2B structured JSON responses
 * (both multimodal vision OCR + translation with 2D bounding boxes and
 * context-aware batch text translation).
 */
object AiResponseParser {

    /**
     * Parses a multimodal OCR + translation response from Gemma 4 E2B.
     * Expected JSON array items:
     * { "box": [ymin, xmin, ymax, xmax], "original": "...", "translated": "..." }
     * Accepts coordinates in either [0..1000] (Gemma grounding scale) or [0..1].
     */
    fun parseVisionOcrRegions(rawOutput: String): List<TextRegion> {
        val jsonArray = extractJsonArray(rawOutput) ?: return emptyList()
        val regions = mutableListOf<TextRegion>()

        for (i in 0 until jsonArray.size()) {
            val element = jsonArray[i]
            if (!element.isJsonObject) continue
            val obj = element.asJsonObject

            val original = obj.optString("original").trim()
            val translated = obj.optString("translated").trim()
            if (original.isEmpty() && translated.isEmpty()) continue

            val boxArray = obj.optArray("box")
                ?: obj.optArray("bbox")
                ?: obj.optArray("box_2d")

            val bounds = parseBoundingBox(boxArray) ?: NormalizedRect(
                left = 0.05f,
                top = (0.06f + (i * 0.12f)).coerceAtMost(0.84f),
                right = 0.95f,
                bottom = (0.16f + (i * 0.12f)).coerceAtMost(0.96f)
            )

            regions.add(
                TextRegion(
                    id = regions.size + 1,
                    originalText = original.ifEmpty { translated },
                    translatedText = translated.ifEmpty { original },
                    bounds = bounds.clamped(),
                    source = ExtractionSource.AI_GEMMA4_VISION
                )
            )
        }
        return regions
    }

    /**
     * Parses batch text-translation JSON returned by Gemma 4 E2B:
     * [{"id": 1, "translated": "..."}, ...]
     * Falls back cleanly to index-aligned matching if IDs are omitted.
     */
    fun parseBatchTranslations(
        rawOutput: String,
        originalRegions: List<TextRegion>
    ): List<TextRegion> {
        if (originalRegions.isEmpty()) return emptyList()

        val byId = mutableMapOf<Int, String>()
        val byIndex = mutableListOf<String>()

        val jsonArray = extractJsonArray(rawOutput)
        if (jsonArray != null) {
            for (i in 0 until jsonArray.size()) {
                val item = jsonArray[i]
                when {
                    item.isJsonObject -> {
                        val obj = item.asJsonObject
                        val id = obj.optInt("id", -1)
                        val text = obj.optString("translated")
                            .ifBlank { obj.optString("text") }
                            .trim()
                        if (text.isNotEmpty()) {
                            if (id >= 0) byId[id] = text
                            byIndex.add(text)
                        }
                    }
                    item.isJsonPrimitive -> {
                        val str = item.asString.trim()
                        if (str.isNotEmpty()) byIndex.add(str)
                    }
                }
            }
        }

        return originalRegions.mapIndexed { idx, region ->
            val translated = byId[region.id]
                ?: byIndex.getOrNull(idx)
                ?: region.translatedText.ifBlank { region.originalText }
            region.copy(translatedText = translated)
        }
    }

    internal fun parseBoundingBox(array: JsonArray?): NormalizedRect? {
        if (array == null || array.size() < 4) return null
        val v0 = array[0].optFloat() ?: return null
        val v1 = array[1].optFloat() ?: return null
        val v2 = array[2].optFloat() ?: return null
        val v3 = array[3].optFloat() ?: return null

        val maxVal = maxOf(v0, v1, v2, v3)
        val scale = if (maxVal > 1.5f) 1000f else 1f

        // Standard Gemma grounding order: [ymin, xmin, ymax, xmax]
        val top = (v0 / scale).coerceIn(0f, 1f)
        val left = (v1 / scale).coerceIn(0f, 1f)
        val bottom = (v2 / scale).coerceIn(0f, 1f)
        val right = (v3 / scale).coerceIn(0f, 1f)

        if (right <= left || bottom <= top) return null
        return NormalizedRect(left = left, top = top, right = right, bottom = bottom)
    }

    internal fun extractJsonArray(raw: String): JsonArray? {
        val cleaned = stripCodeFences(raw).trim()
        if (cleaned.isEmpty()) return null

        // Direct JSON array or wrapped object
        parseJsonElement(cleaned)?.let { el ->
            if (el.isJsonArray) return el.asJsonArray
            if (el.isJsonObject) {
                val obj = el.asJsonObject
                for (key in listOf("regions", "blocks", "items", "translations", "results")) {
                    obj.optArray(key)?.let { return it }
                }
            }
        }

        // Substring scan for first '[' .. last ']'
        val start = cleaned.indexOf('[')
        val end = cleaned.lastIndexOf(']')
        if (start >= 0 && end > start) {
            parseJsonElement(cleaned.substring(start, end + 1))?.let { el ->
                if (el.isJsonArray) return el.asJsonArray
            }
        }

        return null
    }

    private fun parseJsonElement(json: String): JsonElement? =
        runCatching { JsonParser.parseString(json) }.getOrNull()

    internal fun stripCodeFences(raw: String): String {
        val trimmed = raw.trim()
        val fenceRegex = Regex("^```(?:json)?\\s*([\\s\\S]*?)\\s*```$", RegexOption.IGNORE_CASE)
        val match = fenceRegex.find(trimmed)
        return match?.groupValues?.getOrNull(1)?.trim() ?: trimmed
    }

    private fun JsonObject.optString(key: String): String {
        val el = get(key) ?: return ""
        return if (el.isJsonPrimitive) runCatching { el.asString }.getOrDefault("") else ""
    }

    private fun JsonObject.optInt(key: String, default: Int): Int {
        val el = get(key) ?: return default
        return if (el.isJsonPrimitive) runCatching { el.asInt }.getOrDefault(default) else default
    }

    private fun JsonObject.optArray(key: String): JsonArray? {
        val el = get(key) ?: return null
        return if (el.isJsonArray) el.asJsonArray else null
    }

    private fun JsonElement.optFloat(): Float? {
        if (!isJsonPrimitive) return null
        return runCatching { asFloat }.getOrNull()?.takeIf { !it.isNaN() }
    }
}
