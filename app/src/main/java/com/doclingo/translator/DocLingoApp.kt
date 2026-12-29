package com.doclingo.translator

import android.app.Application
import com.doclingo.translator.ai.GemmaLiteRtEngine
import com.doclingo.translator.ai.LocalAiModelManager
import com.doclingo.translator.data.AppPreferences
import com.doclingo.translator.data.PageTranslationCache
import com.doclingo.translator.document.DocumentLoader
import com.doclingo.translator.document.PageTranslationCoordinator
import com.doclingo.translator.export.TranslatedDocumentExporter
import com.doclingo.translator.ocr.OfflineOcrEngine
import com.doclingo.translator.translation.LanguageModelManager
import com.doclingo.translator.translation.OfflineTranslationEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class DocLingoApp : Application() {

    lateinit var preferences: AppPreferences
        private set
    lateinit var modelManager: LanguageModelManager
        private set
    lateinit var translationEngine: OfflineTranslationEngine
        private set
    lateinit var ocrEngine: OfflineOcrEngine
        private set
    lateinit var localAiModelManager: LocalAiModelManager
        private set
    lateinit var gemmaEngine: GemmaLiteRtEngine
        private set
    lateinit var documentLoader: DocumentLoader
        private set
    lateinit var translationCache: PageTranslationCache
        private set
    lateinit var pageCoordinator: PageTranslationCoordinator
        private set
    lateinit var documentExporter: TranslatedDocumentExporter
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)

        preferences = AppPreferences(applicationContext)
        modelManager = LanguageModelManager()
        translationEngine = OfflineTranslationEngine(modelManager)
        ocrEngine = OfflineOcrEngine(applicationContext)
        localAiModelManager = LocalAiModelManager(applicationContext)
        gemmaEngine = GemmaLiteRtEngine(applicationContext, localAiModelManager)
        documentLoader = DocumentLoader(applicationContext)
        translationCache = PageTranslationCache(maxEntries = 80)
        pageCoordinator = PageTranslationCoordinator(
            ocrEngine = ocrEngine,
            translator = translationEngine,
            gemmaEngine = gemmaEngine,
            cache = translationCache
        )
        documentExporter = TranslatedDocumentExporter(pageCoordinator)
    }
}
