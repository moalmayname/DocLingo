package com.doclingo.translator.data

import android.content.Context
import android.content.SharedPreferences
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.OverlayStyle
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.RecentDocument
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TranslationEngineMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("doclingo_prefs", Context.MODE_PRIVATE)

    private val _recentDocuments = MutableStateFlow(loadRecentDocuments())
    val recentDocuments: StateFlow<List<RecentDocument>> = _recentDocuments.asStateFlow()

    var sourceLanguage: SupportedLanguage
        get() = SupportedLanguage.fromCode(prefs.getString(KEY_SOURCE_LANG, null))
            ?: SupportedLanguage.ENGLISH
        set(value) {
            prefs.edit().putString(KEY_SOURCE_LANG, value.code).apply()
        }

    var targetLanguage: SupportedLanguage
        get() = SupportedLanguage.fromCode(prefs.getString(KEY_TARGET_LANG, null))
            ?: SupportedLanguage.ARABIC
        set(value) {
            prefs.edit().putString(KEY_TARGET_LANG, value.code).apply()
        }

    var overlayStyle: OverlayStyle
        get() = runCatching {
            OverlayStyle.valueOf(prefs.getString(KEY_OVERLAY_STYLE, OverlayStyle.LIGHT_BUBBLE.name)!!)
        }.getOrDefault(OverlayStyle.LIGHT_BUBBLE)
        set(value) {
            prefs.edit().putString(KEY_OVERLAY_STYLE, value.name).apply()
        }

    var readingDirection: ReadingDirection
        get() = runCatching {
            ReadingDirection.valueOf(prefs.getString(KEY_READING_DIR, ReadingDirection.LTR.name)!!)
        }.getOrDefault(ReadingDirection.LTR)
        set(value) {
            prefs.edit().putString(KEY_READING_DIR, value.name).apply()
        }

    var wifiOnlyDownloads: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
        }

    var engineMode: TranslationEngineMode
        get() = runCatching {
            TranslationEngineMode.valueOf(
                prefs.getString(KEY_ENGINE_MODE, TranslationEngineMode.FAST_LITE.name)!!
            )
        }.getOrDefault(TranslationEngineMode.FAST_LITE)
        set(value) {
            prefs.edit().putString(KEY_ENGINE_MODE, value.name).apply()
        }

    fun recordRecentDocument(doc: RecentDocument) {
        val updated = buildList {
            add(doc)
            addAll(_recentDocuments.value.filterNot { it.uriString == doc.uriString })
        }.take(MAX_RECENTS)
        saveRecentDocuments(updated)
        _recentDocuments.value = updated
    }

    fun removeRecentDocument(uriString: String) {
        val updated = _recentDocuments.value.filterNot { it.uriString == uriString }
        saveRecentDocuments(updated)
        _recentDocuments.value = updated
    }

    private fun loadRecentDocuments(): List<RecentDocument> {
        val raw = prefs.getString(KEY_RECENT_DOCS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val type = DocumentType.valueOf(obj.getString("type"))
                    add(
                        RecentDocument(
                            uriString = obj.getString("uri"),
                            displayName = obj.getString("name"),
                            type = type,
                            pageCount = obj.getInt("pages"),
                            lastOpenedMillis = obj.getLong("openedAt")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRecentDocuments(docs: List<RecentDocument>) {
        val array = JSONArray()
        docs.forEach { doc ->
            array.put(
                JSONObject().apply {
                    put("uri", doc.uriString)
                    put("name", doc.displayName)
                    put("type", doc.type.name)
                    put("pages", doc.pageCount)
                    put("openedAt", doc.lastOpenedMillis)
                }
            )
        }
        prefs.edit().putString(KEY_RECENT_DOCS, array.toString()).apply()
    }

    companion object {
        private const val KEY_SOURCE_LANG = "source_lang"
        private const val KEY_TARGET_LANG = "target_lang"
        private const val KEY_OVERLAY_STYLE = "overlay_style"
        private const val KEY_READING_DIR = "reading_dir"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_ENGINE_MODE = "engine_mode"
        private const val KEY_RECENT_DOCS = "recent_docs"
        private const val MAX_RECENTS = 15
    }
}
