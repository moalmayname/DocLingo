package com.doclingo.translator.data

import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TranslatedPage
import com.doclingo.translator.model.TranslationEngineMode

data class PageCacheKey(
    val documentId: String,
    val pageIndex: Int,
    val sourceLanguage: SupportedLanguage,
    val targetLanguage: SupportedLanguage,
    val forceOcr: Boolean,
    val engineMode: TranslationEngineMode = TranslationEngineMode.FAST_LITE
)

/**
 * Bounded LRU cache storing translated pages in memory so turning back and forth
 * between pages is instant without re-running OCR or translation.
 */
class PageTranslationCache(private val maxEntries: Int = 80) {

    private val map = object : LinkedHashMap<PageCacheKey, TranslatedPage>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PageCacheKey, TranslatedPage>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(key: PageCacheKey): TranslatedPage? = map[key]

    @Synchronized
    fun put(key: PageCacheKey, value: TranslatedPage) {
        map[key] = value
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun size(): Int = map.size
}
