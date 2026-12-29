package com.doclingo.translator.ai

import android.content.Context
import android.graphics.Bitmap
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TextRegion
import com.doclingo.translator.ocr.TextBlockPostProcessor
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import kotlin.math.max

class LocalAiModelNotInstalledException :
    Exception("Gemma 4 E2B offline AI model is not downloaded yet. Download or import it in Offline Packs.")

/**
 * 100% offline on-device Vision-Language & Translation engine powered by
 * Google AI Edge LiteRT-LM running Gemma 4 E2B (Apache 2.0).
 *
 * - Attempts GPU acceleration (+ Multi-Token Prediction) first and falls back to CPU automatically.
 * - Supports single-pass multimodal Vision OCR + Translation (for CBZ comics & scanned PDFs).
 * - Supports full-page context-aware JSON batch translation (for embedded digital PDFs).
 */
class GemmaLiteRtEngine(
    private val context: Context,
    private val modelManager: LocalAiModelManager
) : Closeable {

    private val engineMutex = Mutex()
    private var engine: Engine? = null
    private var loadedModelPath: String? = null

    private suspend fun getOrInitEngine(): Engine = engineMutex.withLock {
        val modelPath = modelManager.getReadyModelPath()
            ?: throw LocalAiModelNotInstalledException()

        if (engine != null && loadedModelPath == modelPath) {
            return@withLock engine!!
        }

        releaseLocked()

        val cacheDir = File(context.cacheDir, "litertlm_cache").apply { mkdirs() }.absolutePath

        @OptIn(ExperimentalApi::class)
        runCatching { ExperimentalFlags.enableSpeculativeDecoding = true }

        val initialized = tryInitEngine(
            modelPath = modelPath,
            backend = Backend.GPU(),
            visionBackend = Backend.GPU(),
            cacheDir = cacheDir
        ) ?: tryInitEngine(
            modelPath = modelPath,
            backend = Backend.CPU(),
            visionBackend = Backend.CPU(),
            cacheDir = cacheDir
        ) ?: throw IllegalStateException("Unable to initialize LiteRT-LM engine on GPU or CPU.")

        engine = initialized
        loadedModelPath = modelPath
        initialized
    }

    private fun tryInitEngine(
        modelPath: String,
        backend: Backend,
        visionBackend: Backend,
        cacheDir: String
    ): Engine? {
        return try {
            val config = EngineConfig(
                modelPath = modelPath,
                backend = backend,
                visionBackend = visionBackend,
                cacheDir = cacheDir
            )
            Engine(config).also { it.initialize() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Single-pass multimodal Vision OCR + Translation for comic/manga (CBZ) and scanned PDF pages.
     * Detects text blocks with normalized 2D coordinates AND translates them in full page context.
     */
    suspend fun extractAndTranslateImage(
        bitmap: Bitmap,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage,
        readingDirection: ReadingDirection
    ): List<TextRegion> = withContext(Dispatchers.IO) {
        val activeEngine = getOrInitEngine()
        val imageBytes = encodeBitmapForVision(bitmap, maxSidePx = 1024)

        val orderHint = if (readingDirection == ReadingDirection.RTL) {
            "right-to-left, top-to-bottom"
        } else {
            "left-to-right, top-to-bottom"
        }

        val prompt = buildString {
            appendLine("Read every text region / speech bubble in this page image.")
            appendLine("Source language: ${sourceLanguage.name} (${sourceLanguage.nativeName}).")
            appendLine("Target language: ${targetLanguage.name} (${targetLanguage.nativeName}).")
            appendLine("Reading order: $orderHint.")
            appendLine("Return ONLY a valid JSON array with no extra commentary.")
            appendLine("Each item must have:")
            appendLine("- \"box\": [ymin, xmin, ymax, xmax] integers in 0..1000 scale")
            appendLine("- \"original\": exact extracted source text")
            appendLine("- \"translated\": natural, accurate translation into ${targetLanguage.name}")
            append("If there is no text on the page, return [].")
        }

        val rawResponse = engineMutex.withLock {
            val config = ConversationConfig(
                systemInstruction = Contents.of(
                    "You are an expert offline document and comic OCR translator supporting Arabic, English, Spanish, Korean, and Japanese. Output strict JSON only."
                ),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.15),
                thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
                maxOutputToken = 2048
            )
            activeEngine.createConversation(config).use { conversation ->
                val message = conversation.sendMessage(
                    Contents.of(
                        Content.ImageBytes(imageBytes),
                        Content.Text(prompt)
                    )
                )
                message.toString()
            }
        }

        val parsed = AiResponseParser.parseVisionOcrRegions(rawResponse)
        if (parsed.isEmpty()) {
            emptyList()
        } else {
            TextBlockPostProcessor.process(
                rawRegions = parsed,
                readingDirection = readingDirection,
                mergeNearbyBlocks = false
            )
        }
    }

    /**
     * Context-aware offline LLM translation for pre-extracted text regions (e.g., digital PDF text
     * or fallback OCR boxes), preserving exact bounding boxes.
     */
    suspend fun translateRegionsWithContext(
        regions: List<TextRegion>,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage
    ): List<TextRegion> = withContext(Dispatchers.IO) {
        if (regions.isEmpty()) return@withContext emptyList()
        if (sourceLanguage == targetLanguage) {
            return@withContext regions.map { it.copy(translatedText = it.originalText) }
        }

        val activeEngine = getOrInitEngine()

        // Process in chunks of up to 16 regions so JSON output stays compact and fast
        val output = mutableListOf<TextRegion>()
        for (batch in regions.chunked(16)) {
            val inputJson = JSONArray().apply {
                batch.forEach { region ->
                    put(
                        JSONObject().apply {
                            put("id", region.id)
                            put("text", region.originalText)
                        }
                    )
                }
            }

            val prompt = buildString {
                appendLine("Translate all text items below from ${sourceLanguage.name} (${sourceLanguage.nativeName}) to ${targetLanguage.name} (${targetLanguage.nativeName}).")
                appendLine("Keep the exact same \"id\" values. Use full page context so dialogue and terminology stay consistent.")
                appendLine("Return ONLY a JSON array: [{\"id\": 1, \"translated\": \"...\"}, ...]")
                appendLine("Input:")
                append(inputJson.toString())
            }

            val rawResponse = engineMutex.withLock {
                val config = ConversationConfig(
                    systemInstruction = Contents.of(
                        "You are an expert offline translator for Arabic, English, Spanish, Korean, and Japanese. Output strict JSON only."
                    ),
                    samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.15),
                    thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
                    maxOutputToken = 2048
                )
                activeEngine.createConversation(config).use { conversation ->
                    conversation.sendMessage(prompt).toString()
                }
            }

            output.addAll(AiResponseParser.parseBatchTranslations(rawResponse, batch))
        }
        output
    }

    fun unloadEngine() {
        runCatching { releaseLocked() }
    }

    private fun releaseLocked() {
        runCatching { engine?.close() }
        engine = null
        loadedModelPath = null
    }

    override fun close() {
        releaseLocked()
    }

    private fun encodeBitmapForVision(bitmap: Bitmap, maxSidePx: Int): ByteArray {
        val maxSide = max(bitmap.width, bitmap.height)
        val scaled = if (maxSide > maxSidePx && maxSidePx > 0) {
            val ratio = maxSidePx.toFloat() / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }

        return try {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }
}
