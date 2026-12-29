package com.doclingo.translator.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.doclingo.translator.DocLingoApp
import com.doclingo.translator.ai.LocalAiModelNotInstalledException
import com.doclingo.translator.ai.LocalAiModelState
import com.doclingo.translator.document.DocumentSession
import com.doclingo.translator.export.ExportProgress
import com.doclingo.translator.export.TranslatedDocumentExporter
import com.doclingo.translator.model.AppUiLanguage
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ExportFormat
import com.doclingo.translator.model.ExportScope
import com.doclingo.translator.model.LocalAiModelStatus
import com.doclingo.translator.model.ModelDownloadState
import com.doclingo.translator.model.OverlayStyle
import com.doclingo.translator.model.ReaderViewMode
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.RecentDocument
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TranslatedPage
import com.doclingo.translator.model.TranslationEngineMode
import com.doclingo.translator.translation.MissingOfflineModelsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MainTab {
    LIBRARY,
    MODELS,
    SETTINGS
}

data class PendingExportRequest(
    val format: ExportFormat,
    val scope: ExportScope,
    val suggestedFileName: String,
    val mimeType: String
)

data class ExportUiState(
    val isExporting: Boolean = false,
    val progress: ExportProgress? = null,
    val completedUri: Uri? = null,
    val completedMimeType: String? = null,
    val errorMessage: String? = null
)

data class ReaderUiState(
    val isOpen: Boolean = false,
    val isOpeningDocument: Boolean = false,
    val documentId: String = "",
    val documentName: String = "",
    val documentType: DocumentType = DocumentType.PDF,
    val pageCount: Int = 0,
    val currentPageIndex: Int = 0,
    val currentBitmap: Bitmap? = null,
    val isRenderingPage: Boolean = false,
    val translatedPage: TranslatedPage? = null,
    val isTranslating: Boolean = false,
    val viewMode: ReaderViewMode = ReaderViewMode.OVERLAY,
    val showOverlay: Boolean = true,
    val overlayOpacity: Float = 0.92f,
    val forceOcrOnPdf: Boolean = false,
    val missingModels: List<SupportedLanguage> = emptyList(),
    val aiModelMissing: Boolean = false,
    val errorMessage: String? = null
)

data class MainUiState(
    val selectedTab: MainTab = MainTab.LIBRARY,
    val sourceLanguage: SupportedLanguage = SupportedLanguage.ENGLISH,
    val targetLanguage: SupportedLanguage = SupportedLanguage.ARABIC,
    val engineMode: TranslationEngineMode = TranslationEngineMode.FAST_LITE,
    val modelStates: Map<SupportedLanguage, ModelDownloadState> =
        SupportedLanguage.ALL.associateWith { ModelDownloadState.NOT_DOWNLOADED },
    val aiModelState: LocalAiModelState = LocalAiModelState(),
    val recentDocuments: List<RecentDocument> = emptyList(),
    val overlayStyle: OverlayStyle = OverlayStyle.LIGHT_BUBBLE,
    val readingDirection: ReadingDirection = ReadingDirection.LTR,
    val wifiOnlyDownloads: Boolean = false,
    val appUiLanguage: AppUiLanguage = AppUiLanguage.SYSTEM,
    val arabicOcrReady: Boolean = true,
    val reader: ReaderUiState = ReaderUiState(),
    val exportState: ExportUiState = ExportUiState(),
    val pendingExport: PendingExportRequest? = null,
    val snackbarMessage: String? = null
) {
    val isSelectedPairOfflineReady: Boolean
        get() = when (engineMode) {
            TranslationEngineMode.AI_GEMMA4_VISION ->
                aiModelState.status == LocalAiModelStatus.READY
            TranslationEngineMode.FAST_LITE ->
                modelStates[sourceLanguage] == ModelDownloadState.DOWNLOADED &&
                    modelStates[targetLanguage] == ModelDownloadState.DOWNLOADED
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app: DocLingoApp = application as DocLingoApp
    private val prefs = app.preferences
    private val modelManager = app.modelManager
    private val localAiModelManager = app.localAiModelManager
    private val gemmaEngine = app.gemmaEngine
    private val documentLoader = app.documentLoader
    private val pageCoordinator = app.pageCoordinator
    private val exporter = app.documentExporter

    private var activeSession: DocumentSession? = null
    private var pageLoadJob: Job? = null
    private var translateJob: Job? = null
    private var exportJob: Job? = null
    private var aiDownloadJob: Job? = null

    private val _uiState = MutableStateFlow(
        MainUiState(
            sourceLanguage = prefs.sourceLanguage,
            targetLanguage = prefs.targetLanguage,
            engineMode = prefs.engineMode,
            aiModelState = localAiModelManager.state.value,
            recentDocuments = prefs.recentDocuments.value,
            overlayStyle = prefs.overlayStyle,
            readingDirection = prefs.readingDirection,
            wifiOnlyDownloads = prefs.wifiOnlyDownloads,
            appUiLanguage = currentAppLocale(),
            arabicOcrReady = app.ocrEngine.isArabicOcrAssetAvailable()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            modelManager.modelStates.collect { states ->
                _uiState.update { it.copy(modelStates = states) }
                refreshMissingModelsBanner()
            }
        }
        viewModelScope.launch {
            localAiModelManager.state.collect { aiState ->
                _uiState.update { it.copy(aiModelState = aiState) }
                refreshMissingModelsBanner()
            }
        }
        viewModelScope.launch {
            prefs.recentDocuments.collect { recents ->
                _uiState.update { it.copy(recentDocuments = recents) }
            }
        }
        refreshModels()
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun openModelsFromReader() {
        closeReader()
        _uiState.update { it.copy(selectedTab = MainTab.MODELS) }
    }

    fun setEngineMode(mode: TranslationEngineMode) {
        prefs.engineMode = mode
        _uiState.update { it.copy(engineMode = mode) }
        onLanguageOrEngineChanged()
    }

    fun toggleEngineMode() {
        val next = if (_uiState.value.engineMode == TranslationEngineMode.FAST_LITE) {
            TranslationEngineMode.AI_GEMMA4_VISION
        } else {
            TranslationEngineMode.FAST_LITE
        }
        setEngineMode(next)
    }

    fun setSourceLanguage(language: SupportedLanguage) {
        _uiState.update { state ->
            val newTarget = if (state.targetLanguage == language) state.sourceLanguage else state.targetLanguage
            prefs.sourceLanguage = language
            prefs.targetLanguage = newTarget
            state.copy(sourceLanguage = language, targetLanguage = newTarget)
        }
        onLanguageOrEngineChanged()
    }

    fun setTargetLanguage(language: SupportedLanguage) {
        _uiState.update { state ->
            val newSource = if (state.sourceLanguage == language) state.targetLanguage else state.sourceLanguage
            prefs.sourceLanguage = newSource
            prefs.targetLanguage = language
            state.copy(sourceLanguage = newSource, targetLanguage = language)
        }
        onLanguageOrEngineChanged()
    }

    fun swapLanguages() {
        _uiState.update { state ->
            prefs.sourceLanguage = state.targetLanguage
            prefs.targetLanguage = state.sourceLanguage
            state.copy(
                sourceLanguage = state.targetLanguage,
                targetLanguage = state.sourceLanguage
            )
        }
        onLanguageOrEngineChanged()
    }

    private fun onLanguageOrEngineChanged() {
        refreshMissingModelsBanner()
        val session = activeSession ?: return
        val state = _uiState.value
        val cached = pageCoordinator.getCachedPage(
            documentId = session.id,
            pageIndex = state.reader.currentPageIndex,
            sourceLanguage = state.sourceLanguage,
            targetLanguage = state.targetLanguage,
            forceOcr = session.type == DocumentType.CBZ || state.reader.forceOcrOnPdf,
            engineMode = state.engineMode
        )
        _uiState.update {
            it.copy(
                reader = it.reader.copy(
                    translatedPage = cached,
                    errorMessage = null
                )
            )
        }
    }

    fun refreshModels() {
        viewModelScope.launch {
            modelManager.refreshDownloadedModels()
            refreshMissingModelsBanner()
        }
    }

    fun downloadModel(language: SupportedLanguage) {
        viewModelScope.launch {
            val result = modelManager.downloadModel(
                language = language,
                requireWifi = _uiState.value.wifiOnlyDownloads
            )
            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        snackbarMessage = result.exceptionOrNull()?.localizedMessage
                            ?: "Download failed"
                    )
                }
            }
            refreshMissingModelsBanner()
        }
    }

    fun downloadMissingForSelectedPair() {
        val state = _uiState.value
        viewModelScope.launch {
            val missing = modelManager.missingModelsForPair(state.sourceLanguage, state.targetLanguage)
            for (lang in missing) {
                modelManager.downloadModel(lang, state.wifiOnlyDownloads)
            }
            refreshMissingModelsBanner()
            if (_uiState.value.reader.isOpen && _uiState.value.isSelectedPairOfflineReady) {
                translateCurrentPage()
            }
        }
    }

    fun downloadAllModels() {
        viewModelScope.launch {
            modelManager.downloadAllModels(_uiState.value.wifiOnlyDownloads)
            refreshMissingModelsBanner()
        }
    }

    fun deleteModel(language: SupportedLanguage) {
        viewModelScope.launch {
            modelManager.deleteModel(language)
            refreshMissingModelsBanner()
        }
    }

    // Gemma 4 E2B LiteRT-LM model actions
    fun downloadGemma4Model() {
        aiDownloadJob?.cancel()
        aiDownloadJob = viewModelScope.launch {
            val result = localAiModelManager.downloadGemma4Model(_uiState.value.wifiOnlyDownloads)
            if (result.isSuccess) {
                // Switch to AI Pro Mode automatically once the model finishes downloading
                setEngineMode(TranslationEngineMode.AI_GEMMA4_VISION)
            } else {
                result.exceptionOrNull()?.localizedMessage?.let { msg ->
                    _uiState.update { it.copy(snackbarMessage = msg) }
                }
            }
        }
    }

    fun cancelGemma4Download() {
        aiDownloadJob?.cancel()
        aiDownloadJob = null
    }

    fun importLocalGemma4Model(uri: Uri) {
        aiDownloadJob?.cancel()
        aiDownloadJob = viewModelScope.launch {
            val result = localAiModelManager.importLocalModel(uri)
            if (result.isSuccess) {
                setEngineMode(TranslationEngineMode.AI_GEMMA4_VISION)
            } else {
                result.exceptionOrNull()?.localizedMessage?.let { msg ->
                    _uiState.update { it.copy(snackbarMessage = msg) }
                }
            }
        }
    }

    fun deleteGemma4Model() {
        aiDownloadJob?.cancel()
        gemmaEngine.unloadEngine()
        localAiModelManager.deleteModel()
        if (_uiState.value.engineMode == TranslationEngineMode.AI_GEMMA4_VISION) {
            setEngineMode(TranslationEngineMode.FAST_LITE)
        }
    }

    private fun refreshMissingModelsBanner() {
        val state = _uiState.value
        val aiMissing = state.engineMode == TranslationEngineMode.AI_GEMMA4_VISION &&
            state.aiModelState.status != LocalAiModelStatus.READY

        val missingMlKit = if (state.engineMode == TranslationEngineMode.FAST_LITE) {
            buildList {
                if (state.modelStates[state.sourceLanguage] != ModelDownloadState.DOWNLOADED) {
                    add(state.sourceLanguage)
                }
                if (state.targetLanguage != state.sourceLanguage &&
                    state.modelStates[state.targetLanguage] != ModelDownloadState.DOWNLOADED
                ) {
                    add(state.targetLanguage)
                }
            }
        } else {
            emptyList()
        }

        _uiState.update {
            it.copy(
                reader = it.reader.copy(
                    missingModels = missingMlKit,
                    aiModelMissing = aiMissing
                )
            )
        }
    }

    fun openDocument(uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        pageLoadJob?.cancel()
        translateJob?.cancel()

        _uiState.update {
            it.copy(
                reader = ReaderUiState(
                    isOpen = true,
                    isOpeningDocument = true
                )
            )
        }

        viewModelScope.launch {
            val result = documentLoader.openDocument(uri)
            result.fold(
                onSuccess = { session ->
                    activeSession?.close()
                    activeSession = session

                    prefs.recordRecentDocument(
                        RecentDocument(
                            uriString = uri.toString(),
                            displayName = session.displayName,
                            type = session.type,
                            pageCount = session.pageCount,
                            lastOpenedMillis = System.currentTimeMillis()
                        )
                    )

                    _uiState.update { state ->
                        state.copy(
                            reader = state.reader.copy(
                                isOpen = true,
                                isOpeningDocument = false,
                                documentId = session.id,
                                documentName = session.displayName,
                                documentType = session.type,
                                pageCount = session.pageCount,
                                currentPageIndex = 0,
                                translatedPage = null,
                                forceOcrOnPdf = false,
                                errorMessage = null
                            )
                        )
                    }
                    refreshMissingModelsBanner()
                    loadPage(0)
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            reader = ReaderUiState(isOpen = false),
                            snackbarMessage = err.localizedMessage ?: "Failed to open file"
                        )
                    }
                }
            )
        }
    }

    fun removeRecentDocument(uriString: String) {
        prefs.removeRecentDocument(uriString)
    }

    fun closeReader() {
        pageLoadJob?.cancel()
        translateJob?.cancel()
        val oldBitmap = _uiState.value.reader.currentBitmap
        activeSession?.close()
        activeSession = null
        _uiState.update {
            it.copy(reader = ReaderUiState(isOpen = false))
        }
        oldBitmap?.recycle()
    }

    fun goToPage(index: Int) {
        val session = activeSession ?: return
        val clamped = index.coerceIn(0, session.pageCount - 1)
        if (clamped == _uiState.value.reader.currentPageIndex &&
            _uiState.value.reader.currentBitmap != null
        ) {
            return
        }
        loadPage(clamped)
    }

    fun nextPage() {
        goToPage(_uiState.value.reader.currentPageIndex + 1)
    }

    fun previousPage() {
        goToPage(_uiState.value.reader.currentPageIndex - 1)
    }

    private fun loadPage(pageIndex: Int) {
        val session = activeSession ?: return
        pageLoadJob?.cancel()
        translateJob?.cancel()

        val state = _uiState.value
        val cached = pageCoordinator.getCachedPage(
            documentId = session.id,
            pageIndex = pageIndex,
            sourceLanguage = state.sourceLanguage,
            targetLanguage = state.targetLanguage,
            forceOcr = session.type == DocumentType.CBZ || state.reader.forceOcrOnPdf,
            engineMode = state.engineMode
        )

        _uiState.update {
            it.copy(
                reader = it.reader.copy(
                    currentPageIndex = pageIndex,
                    isRenderingPage = true,
                    isTranslating = false,
                    translatedPage = cached,
                    errorMessage = null
                )
            )
        }

        pageLoadJob = viewModelScope.launch {
            try {
                val newBitmap = session.renderPage(pageIndex, maxDimensionPx = 1800)
                val previousBitmap = _uiState.value.reader.currentBitmap
                _uiState.update {
                    it.copy(
                        reader = it.reader.copy(
                            currentBitmap = newBitmap,
                            isRenderingPage = false
                        )
                    )
                }
                if (previousBitmap != null && previousBitmap !== newBitmap) {
                    previousBitmap.recycle()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        reader = it.reader.copy(
                            isRenderingPage = false,
                            errorMessage = e.localizedMessage ?: "Failed to render page"
                        )
                    )
                }
            }
        }
    }

    fun translateCurrentPage(bypassCache: Boolean = false) {
        val session = activeSession ?: return
        val state = _uiState.value
        val pageIndex = state.reader.currentPageIndex

        translateJob?.cancel()
        _uiState.update {
            it.copy(
                reader = it.reader.copy(
                    isTranslating = true,
                    errorMessage = null
                )
            )
        }

        translateJob = viewModelScope.launch {
            try {
                val translated = pageCoordinator.translatePage(
                    session = session,
                    pageIndex = pageIndex,
                    sourceLanguage = state.sourceLanguage,
                    targetLanguage = state.targetLanguage,
                    readingDirection = state.readingDirection,
                    engineMode = state.engineMode,
                    forceOcrOnPdf = state.reader.forceOcrOnPdf,
                    bypassCache = bypassCache,
                    preRenderedBitmap = state.reader.currentBitmap
                )
                _uiState.update {
                    it.copy(
                        reader = it.reader.copy(
                            translatedPage = translated,
                            isTranslating = false,
                            missingModels = emptyList(),
                            aiModelMissing = false,
                            errorMessage = null
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LocalAiModelNotInstalledException) {
                _uiState.update {
                    it.copy(
                        reader = it.reader.copy(
                            isTranslating = false,
                            aiModelMissing = true
                        )
                    )
                }
            } catch (e: MissingOfflineModelsException) {
                _uiState.update {
                    it.copy(
                        reader = it.reader.copy(
                            isTranslating = false,
                            missingModels = e.missingLanguages
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        reader = it.reader.copy(
                            isTranslating = false,
                            errorMessage = e.localizedMessage ?: "Translation failed"
                        )
                    )
                }
            }
        }
    }

    fun setViewMode(mode: ReaderViewMode) {
        _uiState.update { it.copy(reader = it.reader.copy(viewMode = mode)) }
    }

    fun toggleShowOverlay() {
        _uiState.update {
            it.copy(reader = it.reader.copy(showOverlay = !it.reader.showOverlay))
        }
    }

    fun setOverlayOpacity(opacity: Float) {
        _uiState.update {
            it.copy(reader = it.reader.copy(overlayOpacity = opacity.coerceIn(0.35f, 1f)))
        }
    }

    fun setForceOcrOnPdf(enabled: Boolean) {
        _uiState.update {
            it.copy(reader = it.reader.copy(forceOcrOnPdf = enabled, translatedPage = null))
        }
    }

    fun requestExport(format: ExportFormat, scope: ExportScope) {
        val state = _uiState.value
        val session = activeSession ?: return
        val suggestedName = TranslatedDocumentExporter.buildSuggestedFileName(
            originalName = session.displayName,
            targetLanguage = state.targetLanguage,
            format = format
        )
        _uiState.update {
            it.copy(
                pendingExport = PendingExportRequest(
                    format = format,
                    scope = scope,
                    suggestedFileName = suggestedName,
                    mimeType = TranslatedDocumentExporter.mimeTypeFor(format)
                )
            )
        }
    }

    fun clearPendingExport() {
        _uiState.update { it.copy(pendingExport = null) }
    }

    fun startExportToUri(outputUri: Uri, format: ExportFormat, scope: ExportScope) {
        val session = activeSession ?: return
        val state = _uiState.value
        val mimeType = TranslatedDocumentExporter.mimeTypeFor(format)

        exportJob?.cancel()
        _uiState.update {
            it.copy(
                pendingExport = null,
                exportState = ExportUiState(
                    isExporting = true,
                    progress = ExportProgress(
                        currentPage = 1,
                        totalPages = if (scope == ExportScope.ALL_PAGES) session.pageCount else 1
                    )
                )
            )
        }

        exportJob = viewModelScope.launch {
            try {
                app.contentResolver.openOutputStream(outputUri)?.use { out ->
                    exporter.export(
                        session = session,
                        outputStream = out,
                        format = format,
                        scope = scope,
                        currentPageIndex = state.reader.currentPageIndex,
                        sourceLanguage = state.sourceLanguage,
                        targetLanguage = state.targetLanguage,
                        readingDirection = state.readingDirection,
                        engineMode = state.engineMode,
                        overlayStyle = state.overlayStyle,
                        overlayOpacity = state.reader.overlayOpacity,
                        forceOcrOnPdf = state.reader.forceOcrOnPdf,
                        onProgress = { progress ->
                            _uiState.update {
                                it.copy(exportState = it.exportState.copy(progress = progress))
                            }
                        }
                    )
                } ?: throw IllegalStateException("Unable to open destination file for writing")

                _uiState.update {
                    it.copy(
                        exportState = ExportUiState(
                            isExporting = false,
                            completedUri = outputUri,
                            completedMimeType = mimeType
                        )
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(exportState = ExportUiState()) }
                throw e
            } catch (e: LocalAiModelNotInstalledException) {
                _uiState.update {
                    it.copy(
                        exportState = ExportUiState(
                            isExporting = false,
                            errorMessage = e.localizedMessage
                        ),
                        reader = it.reader.copy(aiModelMissing = true)
                    )
                }
            } catch (e: MissingOfflineModelsException) {
                _uiState.update {
                    it.copy(
                        exportState = ExportUiState(
                            isExporting = false,
                            errorMessage = e.localizedMessage
                        ),
                        reader = it.reader.copy(missingModels = e.missingLanguages)
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        exportState = ExportUiState(
                            isExporting = false,
                            errorMessage = e.localizedMessage ?: "Export failed"
                        )
                    )
                }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        _uiState.update { it.copy(exportState = ExportUiState()) }
    }

    fun dismissExportResult() {
        _uiState.update { it.copy(exportState = ExportUiState()) }
    }

    fun setAppUiLanguage(language: AppUiLanguage) {
        val locales = if (language == AppUiLanguage.SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(language.tag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
        _uiState.update { it.copy(appUiLanguage = language) }
    }

    fun setOverlayStyle(style: OverlayStyle) {
        prefs.overlayStyle = style
        _uiState.update { it.copy(overlayStyle = style) }
    }

    fun setReadingDirection(direction: ReadingDirection) {
        prefs.readingDirection = direction
        _uiState.update { it.copy(readingDirection = direction) }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        prefs.wifiOnlyDownloads = enabled
        _uiState.update { it.copy(wifiOnlyDownloads = enabled) }
    }

    fun clearTranslationCache(confirmationMessage: String) {
        pageCoordinator.clearCache()
        _uiState.update {
            it.copy(
                reader = it.reader.copy(translatedPage = null),
                snackbarMessage = confirmationMessage
            )
        }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun currentAppLocale(): AppUiLanguage {
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        return AppUiLanguage.fromTag(tags)
    }

    override fun onCleared() {
        super.onCleared()
        _uiState.value.reader.currentBitmap?.recycle()
        activeSession?.close()
    }
}
