package com.doclingo.translator.translation

import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TextRegion
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.Closeable

class MissingOfflineModelsException(
    val missingLanguages: List<SupportedLanguage>
) : Exception("Missing offline translation models: ${missingLanguages.joinToString { it.nativeName }}")

interface TextTranslator {
    suspend fun translate(
        text: String,
        source: SupportedLanguage,
        target: SupportedLanguage
    ): String

    suspend fun translateRegions(
        regions: List<TextRegion>,
        source: SupportedLanguage,
        target: SupportedLanguage
    ): List<TextRegion>
}

/**
 * 100% on-device translator powered by Google ML Kit Translate.
 * Enforces that required offline language packs are already downloaded on device
 * before translating (no silent network calls during offline translation).
 */
class OfflineTranslationEngine(
    private val modelManager: LanguageModelManager
) : TextTranslator, Closeable {

    private val cacheMutex = Mutex()
    private val translators = mutableMapOf<Pair<SupportedLanguage, SupportedLanguage>, Translator>()

    private suspend fun getOrCreateTranslator(
        source: SupportedLanguage,
        target: SupportedLanguage
    ): Translator = cacheMutex.withLock {
        val key = source to target
        translators.getOrPut(key) {
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(source.mlKitCode)
                .setTargetLanguage(target.mlKitCode)
                .build()
            Translation.getClient(options)
        }
    }

    override suspend fun translate(
        text: String,
        source: SupportedLanguage,
        target: SupportedLanguage
    ): String = withContext(Dispatchers.Default) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || source == target) {
            return@withContext trimmed
        }

        val missing = modelManager.missingModelsForPair(source, target)
        if (missing.isNotEmpty()) {
            throw MissingOfflineModelsException(missing)
        }

        val translator = getOrCreateTranslator(source, target)
        translateChunked(trimmed, translator)
    }

    override suspend fun translateRegions(
        regions: List<TextRegion>,
        source: SupportedLanguage,
        target: SupportedLanguage
    ): List<TextRegion> = withContext(Dispatchers.Default) {
        if (regions.isEmpty()) return@withContext emptyList()
        if (source == target) {
            return@withContext regions.map { it.copy(translatedText = it.originalText) }
        }

        val missing = modelManager.missingModelsForPair(source, target)
        if (missing.isNotEmpty()) {
            throw MissingOfflineModelsException(missing)
        }

        val translator = getOrCreateTranslator(source, target)
        regions.map { region ->
            val cleaned = region.originalText.trim()
            val translated = if (cleaned.isEmpty()) {
                ""
            } else {
                translateChunked(cleaned, translator)
            }
            region.copy(translatedText = translated)
        }
    }

    /**
     * Splits long passages along paragraph/sentence boundaries so ML Kit's on-device
     * model keeps strong accuracy and preserves paragraph formatting.
     */
    private suspend fun translateChunked(text: String, translator: Translator): String {
        val chunks = splitIntoChunks(text, MAX_CHUNK_CHARS)
        val translatedChunks = chunks.map { chunk ->
            if (chunk.isBlank()) chunk else translator.translate(chunk).await()
        }
        return translatedChunks.joinToString("\n")
    }

    override fun close() {
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
    }

    companion object {
        const val MAX_CHUNK_CHARS = 450

        internal fun splitIntoChunks(text: String, maxChars: Int = MAX_CHUNK_CHARS): List<String> {
            val normalized = text.replace("\r\n", "\n").trim()
            if (normalized.length <= maxChars) return listOf(normalized)

            val result = mutableListOf<String>()
            val paragraphs = normalized.split(Regex("\n+"))
            val current = StringBuilder()

            for (paragraph in paragraphs) {
                val p = paragraph.trim()
                if (p.isEmpty()) continue

                if (p.length <= maxChars) {
                    if (current.isNotEmpty() && current.length + 1 + p.length > maxChars) {
                        result.add(current.toString())
                        current.clear()
                    }
                    if (current.isNotEmpty()) current.append('\n')
                    current.append(p)
                } else {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        current.clear()
                    }
                    // Split very long paragraph by sentence punctuation or whitespace
                    val sentences = p.split(Regex("(?<=[.!?。！？؟])\\s*"))
                    for (sentence in sentences) {
                        val s = sentence.trim()
                        if (s.isEmpty()) continue
                        if (s.length <= maxChars) {
                            if (current.isNotEmpty() && current.length + 1 + s.length > maxChars) {
                                result.add(current.toString())
                                current.clear()
                            }
                            if (current.isNotEmpty()) current.append(' ')
                            current.append(s)
                        } else {
                            if (current.isNotEmpty()) {
                                result.add(current.toString())
                                current.clear()
                            }
                            var start = 0
                            while (start < s.length) {
                                val end = (start + maxChars).coerceAtMost(s.length)
                                result.add(s.substring(start, end).trim())
                                start = end
                            }
                        }
                    }
                }
            }

            if (current.isNotEmpty()) {
                result.add(current.toString())
            }
            return result
        }
    }
}
