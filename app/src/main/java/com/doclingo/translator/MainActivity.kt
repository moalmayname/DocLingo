package com.doclingo.translator

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.doclingo.translator.model.ExportFormat
import com.doclingo.translator.ui.MainTab
import com.doclingo.translator.ui.MainViewModel
import com.doclingo.translator.ui.screens.LibraryScreen
import com.doclingo.translator.ui.screens.ModelsScreen
import com.doclingo.translator.ui.screens.ReaderScreen
import com.doclingo.translator.ui.screens.SettingsScreen
import com.doclingo.translator.ui.theme.DocLingoTheme
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        handleIncomingIntent(intent)

        setContent {
            DocLingoTheme {
                DocLingoRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                viewModel.openDocument(uri)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocLingoRoot(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val copiedText = stringResource(R.string.copied_toast)
    val cacheClearedText = stringResource(R.string.cache_cleared_toast)

    // SAF picker for opening PDF or CBZ files
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.openDocument(uri)
        }
    }

    // SAF picker for importing a local .litertlm offline model file
    val importModelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importLocalGemma4Model(uri)
        }
    }

    val handleExportDestination: (Uri?) -> Unit = { uri ->
        val req = viewModel.uiState.value.pendingExport
        if (uri != null && req != null) {
            viewModel.startExportToUri(uri, req.format, req.scope)
        } else {
            viewModel.clearPendingExport()
        }
    }

    // Dedicated SAF save launchers so the exact MIME type (PDF vs CBZ) is honored
    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
        onResult = handleExportDestination
    )
    val exportCbzLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip"),
        onResult = handleExportDestination
    )

    val pendingExport = uiState.pendingExport
    LaunchedEffect(pendingExport) {
        if (pendingExport != null) {
            when (pendingExport.format) {
                ExportFormat.PDF_OVERLAY,
                ExportFormat.PDF_TEXT ->
                    exportPdfLauncher.launch(pendingExport.suggestedFileName)
                ExportFormat.CBZ_OVERLAY ->
                    exportCbzLauncher.launch(pendingExport.suggestedFileName)
            }
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    if (uiState.reader.isOpen) {
        ReaderScreen(
            uiState = uiState,
            onClose = { viewModel.closeReader() },
            onSourceSelected = { viewModel.setSourceLanguage(it) },
            onTargetSelected = { viewModel.setTargetLanguage(it) },
            onSwapLanguages = { viewModel.swapLanguages() },
            onToggleEngineMode = { viewModel.toggleEngineMode() },
            onOpenModelsScreen = { viewModel.openModelsFromReader() },
            onViewModeSelected = { viewModel.setViewMode(it) },
            onToggleShowOverlay = { viewModel.toggleShowOverlay() },
            onOverlayOpacityChanged = { viewModel.setOverlayOpacity(it) },
            onForceOcrChanged = { viewModel.setForceOcrOnPdf(it) },
            onTranslatePage = { bypassCache -> viewModel.translateCurrentPage(bypassCache) },
            onPreviousPage = { viewModel.previousPage() },
            onNextPage = { viewModel.nextPage() },
            onGoToPage = { viewModel.goToPage(it) },
            onDownloadMissingModels = { viewModel.downloadMissingForSelectedPair() },
            onRequestExport = { format, scopeChoice -> viewModel.requestExport(format, scopeChoice) },
            onCancelExport = { viewModel.cancelExport() },
            onDismissExportResult = { viewModel.dismissExportResult() },
            onShareExported = {
                val uri = uiState.exportState.completedUri ?: return@ReaderScreen
                val mime = uiState.exportState.completedMimeType ?: "*/*"
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_exported)))
            },
            onCopyToast = {
                scope.launch { snackbarHostState.showSnackbar(copiedText) }
            }
        )
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (uiState.selectedTab) {
                                MainTab.LIBRARY -> stringResource(R.string.app_name)
                                MainTab.MODELS -> stringResource(R.string.models_title)
                                MainTab.SETTINGS -> stringResource(R.string.settings_title)
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = uiState.selectedTab == MainTab.LIBRARY,
                        onClick = { viewModel.selectTab(MainTab.LIBRARY) },
                        icon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_library)) }
                    )
                    NavigationBarItem(
                        selected = uiState.selectedTab == MainTab.MODELS,
                        onClick = { viewModel.selectTab(MainTab.MODELS) },
                        icon = { Icon(Icons.Default.CloudDownload, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_models)) }
                    )
                    NavigationBarItem(
                        selected = uiState.selectedTab == MainTab.SETTINGS,
                        onClick = { viewModel.selectTab(MainTab.SETTINGS) },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_settings)) }
                    )
                }
            }
        ) { innerPadding ->
            when (uiState.selectedTab) {
                MainTab.LIBRARY -> LibraryScreen(
                    uiState = uiState,
                    onPickDocument = {
                        openDocumentLauncher.launch(
                            arrayOf(
                                "application/pdf",
                                "application/vnd.comicbook+zip",
                                "application/x-cbz",
                                "application/zip",
                                "application/octet-stream"
                            )
                        )
                    },
                    onOpenRecent = { doc -> viewModel.openDocument(Uri.parse(doc.uriString)) },
                    onRemoveRecent = { doc -> viewModel.removeRecentDocument(doc.uriString) },
                    onSourceSelected = { viewModel.setSourceLanguage(it) },
                    onTargetSelected = { viewModel.setTargetLanguage(it) },
                    onSwapLanguages = { viewModel.swapLanguages() },
                    onEngineModeSelected = { viewModel.setEngineMode(it) },
                    onManagePacks = { viewModel.selectTab(MainTab.MODELS) },
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.MODELS -> ModelsScreen(
                    uiState = uiState,
                    onDownloadLanguage = { viewModel.downloadModel(it) },
                    onDeleteLanguage = { viewModel.deleteModel(it) },
                    onDownloadAll = { viewModel.downloadAllModels() },
                    onDownloadGemma4 = { viewModel.downloadGemma4Model() },
                    onCancelGemma4Download = { viewModel.cancelGemma4Download() },
                    onImportGemma4 = { importModelLauncher.launch(arrayOf("*/*")) },
                    onDeleteGemma4 = { viewModel.deleteGemma4Model() },
                    onWifiOnlyChanged = { viewModel.setWifiOnlyDownloads(it) },
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.SETTINGS -> SettingsScreen(
                    uiState = uiState,
                    onEngineModeSelected = { viewModel.setEngineMode(it) },
                    onUiLanguageSelected = { viewModel.setAppUiLanguage(it) },
                    onOverlayStyleSelected = { viewModel.setOverlayStyle(it) },
                    onReadingDirectionSelected = { viewModel.setReadingDirection(it) },
                    onClearCache = { viewModel.clearTranslationCache(cacheClearedText) },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
    }
}
