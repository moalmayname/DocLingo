package com.doclingo.translator.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doclingo.translator.R
import com.doclingo.translator.model.DocumentType
import com.doclingo.translator.model.ExportFormat
import com.doclingo.translator.model.ExportScope
import com.doclingo.translator.model.ExtractionSource
import com.doclingo.translator.model.OverlayStyle
import com.doclingo.translator.model.ReaderViewMode
import com.doclingo.translator.model.SupportedLanguage
import com.doclingo.translator.model.TextRegion
import com.doclingo.translator.model.TranslationEngineMode
import com.doclingo.translator.ui.ExportUiState
import com.doclingo.translator.ui.MainUiState
import com.doclingo.translator.ui.components.LanguagePickerBar
import com.doclingo.translator.ui.theme.WarningAmber
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    uiState: MainUiState,
    onClose: () -> Unit,
    onSourceSelected: (SupportedLanguage) -> Unit,
    onTargetSelected: (SupportedLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    onToggleEngineMode: () -> Unit,
    onOpenModelsScreen: () -> Unit,
    onViewModeSelected: (ReaderViewMode) -> Unit,
    onToggleShowOverlay: () -> Unit,
    onOverlayOpacityChanged: (Float) -> Unit,
    onForceOcrChanged: (Boolean) -> Unit,
    onTranslatePage: (Boolean) -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onGoToPage: (Int) -> Unit,
    onDownloadMissingModels: () -> Unit,
    onRequestExport: (ExportFormat, ExportScope) -> Unit,
    onCancelExport: () -> Unit,
    onDismissExportResult: () -> Unit,
    onShareExported: () -> Unit,
    onCopyToast: () -> Unit
) {
    val reader = uiState.reader
    var showExportDialog by remember { mutableStateOf(false) }
    var inspectedRegion by remember { mutableStateOf<TextRegion?>(null) }
    val clipboard = LocalClipboardManager.current

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = reader.documentName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (reader.pageCount > 0) {
                            Text(
                                text = stringResource(
                                    R.string.page_indicator,
                                    reader.currentPageIndex + 1,
                                    reader.pageCount
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    val isAiMode = uiState.engineMode == TranslationEngineMode.AI_GEMMA4_VISION
                    FilterChip(
                        selected = isAiMode,
                        onClick = onToggleEngineMode,
                        label = {
                            Text(
                                text = stringResource(
                                    if (isAiMode) R.string.engine_badge_ai else R.string.engine_badge_fast
                                ),
                                maxLines = 1
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isAiMode) Icons.Default.AutoAwesome else Icons.Default.Bolt,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    )
                    IconButton(
                        onClick = { showExportDialog = true },
                        enabled = !reader.isOpeningDocument && reader.pageCount > 0
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileDownload,
                            contentDescription = stringResource(R.string.export_document)
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (!reader.isOpeningDocument && reader.pageCount > 0) {
                ReaderBottomControls(
                    currentPageIndex = reader.currentPageIndex,
                    pageCount = reader.pageCount,
                    isTranslating = reader.isTranslating,
                    hasTranslation = reader.translatedPage != null,
                    isPdf = reader.documentType == DocumentType.PDF,
                    forceOcrOnPdf = reader.forceOcrOnPdf,
                    showOverlay = reader.showOverlay,
                    showOverlayToggle = reader.viewMode != ReaderViewMode.TEXT,
                    onPreviousPage = onPreviousPage,
                    onNextPage = onNextPage,
                    onGoToPage = onGoToPage,
                    onTranslate = { onTranslatePage(reader.translatedPage != null) },
                    onForceOcrChanged = onForceOcrChanged,
                    onToggleShowOverlay = onToggleShowOverlay
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Compact language bar + view mode switcher
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LanguagePickerBar(
                    sourceLanguage = uiState.sourceLanguage,
                    targetLanguage = uiState.targetLanguage,
                    modelStates = uiState.modelStates,
                    onSourceSelected = onSourceSelected,
                    onTargetSelected = onTargetSelected,
                    onSwap = onSwapLanguages
                )

                val modes = listOf(
                    ReaderViewMode.OVERLAY to R.string.mode_overlay,
                    ReaderViewMode.TEXT to R.string.mode_text,
                    ReaderViewMode.SPLIT to R.string.mode_split
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, (mode, labelRes) ->
                        SegmentedButton(
                            selected = reader.viewMode == mode,
                            onClick = { onViewModeSelected(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, modes.size)
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Missing Gemma 4 E2B AI model banner
                if (reader.aiModelMissing) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WarningAmber.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.ai_model_missing_banner),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onOpenModelsScreen) {
                                Text(text = stringResource(R.string.ai_model_open_packs))
                            }
                        }
                    }
                }

                // Missing offline ML Kit models alert banner
                if (reader.missingModels.isNotEmpty()) {
                    val missingNames = reader.missingModels.joinToString(", ") { it.nativeName }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WarningAmber.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.missing_models_banner, missingNames),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDownloadMissingModels) {
                                Text(text = stringResource(R.string.download_missing_packs))
                            }
                        }
                    }
                }

                // Error banner
                reader.errorMessage?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            // Main reader surface
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    reader.isOpeningDocument || (reader.isRenderingPage && reader.currentBitmap == null) -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    reader.viewMode == ReaderViewMode.OVERLAY -> {
                        OverlayPageCanvas(
                            bitmap = reader.currentBitmap,
                            regions = reader.translatedPage?.regions.orEmpty(),
                            showOverlay = reader.showOverlay,
                            overlayStyle = uiState.overlayStyle,
                            overlayOpacity = reader.overlayOpacity,
                            targetLanguage = uiState.targetLanguage,
                            onOpacityChanged = onOverlayOpacityChanged,
                            onRegionTapped = { inspectedRegion = it }
                        )
                    }

                    reader.viewMode == ReaderViewMode.TEXT -> {
                        TranslatedTextList(
                            regions = reader.translatedPage?.regions,
                            sourceLanguage = uiState.sourceLanguage,
                            targetLanguage = uiState.targetLanguage,
                            onCopyText = { text ->
                                clipboard.setText(AnnotatedString(text))
                                onCopyToast()
                            }
                        )
                    }

                    reader.viewMode == ReaderViewMode.SPLIT -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(0.52f)
                            ) {
                                OverlayPageCanvas(
                                    bitmap = reader.currentBitmap,
                                    regions = reader.translatedPage?.regions.orEmpty(),
                                    showOverlay = reader.showOverlay,
                                    overlayStyle = uiState.overlayStyle,
                                    overlayOpacity = reader.overlayOpacity,
                                    targetLanguage = uiState.targetLanguage,
                                    onOpacityChanged = onOverlayOpacityChanged,
                                    onRegionTapped = { inspectedRegion = it },
                                    showOpacitySlider = false
                                )
                            }
                            HorizontalDivider()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(0.48f)
                            ) {
                                TranslatedTextList(
                                    regions = reader.translatedPage?.regions,
                                    sourceLanguage = uiState.sourceLanguage,
                                    targetLanguage = uiState.targetLanguage,
                                    onCopyText = { text ->
                                        clipboard.setText(AnnotatedString(text))
                                        onCopyToast()
                                    }
                                )
                            }
                        }
                    }
                }

                if (reader.isTranslating) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = stringResource(R.string.translating_page),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }

    // Inspect tapped region modal
    inspectedRegion?.let { region ->
        RegionInspectDialog(
            region = region,
            sourceLanguage = uiState.sourceLanguage,
            targetLanguage = uiState.targetLanguage,
            onCopy = { text ->
                clipboard.setText(AnnotatedString(text))
                onCopyToast()
            },
            onDismiss = { inspectedRegion = null }
        )
    }

    // Export options dialog
    if (showExportDialog) {
        ExportOptionsDialog(
            documentType = reader.documentType,
            currentPageIndex = reader.currentPageIndex,
            pageCount = reader.pageCount,
            onConfirm = { format, scope ->
                showExportDialog = false
                onRequestExport(format, scope)
            },
            onDismiss = { showExportDialog = false }
        )
    }

    // Export progress / result dialog
    ExportStatusDialog(
        exportState = uiState.exportState,
        onCancel = onCancelExport,
        onShare = onShareExported,
        onDismiss = onDismissExportResult
    )
}

@Composable
private fun OverlayPageCanvas(
    bitmap: Bitmap?,
    regions: List<TextRegion>,
    showOverlay: Boolean,
    overlayStyle: OverlayStyle,
    overlayOpacity: Float,
    targetLanguage: SupportedLanguage,
    onOpacityChanged: (Float) -> Unit,
    onRegionTapped: (TextRegion) -> Unit,
    showOpacitySlider: Boolean = true
) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
    ) {
        if (bitmap == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bitmap) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = newScale
                        offset = if (newScale > 1.01f) {
                            offset + pan
                        } else {
                            Offset.Zero
                        }
                    }
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentAlignment = Alignment.Center
        ) {
            val density = LocalDensity.current
            val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)

            val fitScale = min(containerW / bmpW, containerH / bmpH)
            val fittedW = bmpW * fitScale
            val fittedH = bmpH * fitScale
            val fittedWDp = with(density) { fittedW.toDp() }
            val fittedHDp = with(density) { fittedH.toDp() }

            Box(
                modifier = Modifier
                    .width(fittedWDp)
                    .height(fittedHDp)
            ) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                if (showOverlay && regions.isNotEmpty()) {
                    val bgColor = when (overlayStyle) {
                        OverlayStyle.LIGHT_BUBBLE -> Color.White.copy(alpha = overlayOpacity)
                        OverlayStyle.DARK_CARD -> Color(0xFF12161F).copy(alpha = overlayOpacity)
                        OverlayStyle.TRANSLUCENT -> Color(0xFFF3F7FF).copy(alpha = overlayOpacity * 0.82f)
                    }
                    val borderColor = when (overlayStyle) {
                        OverlayStyle.LIGHT_BUBBLE -> Color(0xFFC8D2E4)
                        OverlayStyle.DARK_CARD -> Color(0xFF5680E0)
                        OverlayStyle.TRANSLUCENT -> Color(0xFF1B56C6).copy(alpha = 0.65f)
                    }
                    val textColor = when (overlayStyle) {
                        OverlayStyle.LIGHT_BUBBLE -> Color(0xFF121826)
                        OverlayStyle.DARK_CARD -> Color(0xFFF5F8FF)
                        OverlayStyle.TRANSLUCENT -> Color(0xFF0F172A)
                    }

                    val textDirection = if (targetLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

                    regions.forEach { region ->
                        val displayText = region.translatedText.ifBlank { region.originalText }
                        val xPx = (region.bounds.left * fittedW).roundToInt()
                        val yPx = (region.bounds.top * fittedH).roundToInt()
                        val wDp = with(density) { (region.bounds.width * fittedW).coerceAtLeast(36f).toDp() }
                        val hDp = with(density) { (region.bounds.height * fittedH).coerceAtLeast(24f).toDp() }

                        // Scale font dynamically from region box height
                        val approxLines = displayText.lines().size.coerceAtLeast(1)
                        val fontSp = ((region.bounds.height * fittedH / approxLines) * 0.42f)
                            .coerceIn(9f, 16f)

                        CompositionLocalProvider(LocalLayoutDirection provides textDirection) {
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(xPx, yPx) }
                                    .width(wDp)
                                    .height(hDp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(bgColor)
                                    .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                                    .clickable { onRegionTapped(region) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = displayText,
                                    color = textColor,
                                    fontSize = fontSp.sp,
                                    lineHeight = (fontSp * 1.15f).sp,
                                    textAlign = TextAlign.Center,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Reset zoom button when zoomed in
        if (scale > 1.05f) {
            Surface(
                onClick = {
                    scale = 1f
                    offset = Offset.Zero
                },
                shape = RoundedCornerShape(20.dp),
                tonalElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ZoomOutMap,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.zoom_reset),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // Subtle opacity slider when overlay is visible
        if (showOpacitySlider && showOverlay && regions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                tonalElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.overlay_opacity),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = overlayOpacity,
                        onValueChange = onOpacityChanged,
                        valueRange = 0.4f..1f,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun TranslatedTextList(
    regions: List<TextRegion>?,
    sourceLanguage: SupportedLanguage,
    targetLanguage: SupportedLanguage,
    onCopyText: (String) -> Unit
) {
    if (regions == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.tap_translate_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    if (regions.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.no_text_detected),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        val allTranslated = regions.joinToString("\n\n") {
                            it.translatedText.ifBlank { it.originalText }
                        }
                        onCopyText(allTranslated)
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.copy_all))
                }
            }
        }

        items(regions, key = { it.id }) { region ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val sourceBadgeRes = when (region.source) {
                            ExtractionSource.PDF_EMBEDDED_TEXT -> R.string.source_pdf_text
                            ExtractionSource.OCR_MLKIT -> R.string.source_mlkit_ocr
                            ExtractionSource.OCR_TESSERACT_ARABIC -> R.string.source_tesseract_ocr
                            ExtractionSource.AI_GEMMA4_VISION -> R.string.source_ai_gemma4
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "#${region.id} • ${stringResource(sourceBadgeRes)}",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                onCopyText(region.translatedText.ifBlank { region.originalText })
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = stringResource(R.string.copy_text),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Translated text (primary emphasis)
                    val targetDir = if (targetLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    CompositionLocalProvider(LocalLayoutDirection provides targetDir) {
                        Text(
                            text = region.translatedText.ifBlank { region.originalText },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    // Original text
                    val srcDir = if (sourceLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                    CompositionLocalProvider(LocalLayoutDirection provides srcDir) {
                        Text(
                            text = region.originalText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderBottomControls(
    currentPageIndex: Int,
    pageCount: Int,
    isTranslating: Boolean,
    hasTranslation: Boolean,
    isPdf: Boolean,
    forceOcrOnPdf: Boolean,
    showOverlay: Boolean,
    showOverlayToggle: Boolean,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onGoToPage: (Int) -> Unit,
    onTranslate: () -> Unit,
    onForceOcrChanged: (Boolean) -> Unit,
    onToggleShowOverlay: () -> Unit
) {
    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (pageCount > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPreviousPage,
                        enabled = currentPageIndex > 0
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.NavigateBefore,
                            contentDescription = stringResource(R.string.previous_page)
                        )
                    }
                    Slider(
                        value = currentPageIndex.toFloat(),
                        onValueChange = { onGoToPage(it.roundToInt()) },
                        valueRange = 0f..(pageCount - 1).toFloat(),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onNextPage,
                        enabled = currentPageIndex < pageCount - 1
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.NavigateNext,
                            contentDescription = stringResource(R.string.next_page)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showOverlayToggle) {
                    FilterChip(
                        selected = showOverlay,
                        onClick = onToggleShowOverlay,
                        label = {
                            Text(
                                text = stringResource(
                                    if (showOverlay) R.string.show_overlay else R.string.hide_overlay
                                ),
                                maxLines = 1
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (showOverlay) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }

                if (isPdf) {
                    FilterChip(
                        selected = forceOcrOnPdf,
                        onClick = { onForceOcrChanged(!forceOcrOnPdf) },
                        label = {
                            Text(
                                text = stringResource(R.string.force_ocr_toggle),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.DocumentScanner,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = onTranslate,
                    enabled = !isTranslating,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = if (hasTranslation) Icons.Default.Refresh else Icons.Default.Translate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (hasTranslation) R.string.retranslate_page else R.string.translate_page
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun RegionInspectDialog(
    region: TextRegion,
    sourceLanguage: SupportedLanguage,
    targetLanguage: SupportedLanguage,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.translated_label, targetLanguage.nativeName))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val targetDir = if (targetLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                CompositionLocalProvider(LocalLayoutDirection provides targetDir) {
                    Text(
                        text = region.translatedText.ifBlank { region.originalText },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.original_label, sourceLanguage.nativeName),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val srcDir = if (sourceLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                CompositionLocalProvider(LocalLayoutDirection provides srcDir) {
                    Text(
                        text = region.originalText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onCopy(region.translatedText.ifBlank { region.originalText })
                    onDismiss()
                }
            ) {
                Text(text = stringResource(R.string.copy_text))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun ExportOptionsDialog(
    documentType: DocumentType,
    currentPageIndex: Int,
    pageCount: Int,
    onConfirm: (ExportFormat, ExportScope) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedFormat by remember {
        mutableStateOf(
            if (documentType == DocumentType.CBZ) ExportFormat.CBZ_OVERLAY else ExportFormat.PDF_OVERLAY
        )
    }
    var selectedScope by remember { mutableStateOf(ExportScope.ALL_PAGES) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.export_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.export_format_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                ExportRadioItem(
                    label = stringResource(R.string.export_format_pdf_overlay),
                    selected = selectedFormat == ExportFormat.PDF_OVERLAY,
                    onClick = { selectedFormat = ExportFormat.PDF_OVERLAY }
                )
                ExportRadioItem(
                    label = stringResource(R.string.export_format_pdf_text),
                    selected = selectedFormat == ExportFormat.PDF_TEXT,
                    onClick = { selectedFormat = ExportFormat.PDF_TEXT }
                )
                ExportRadioItem(
                    label = stringResource(R.string.export_format_cbz),
                    selected = selectedFormat == ExportFormat.CBZ_OVERLAY,
                    onClick = { selectedFormat = ExportFormat.CBZ_OVERLAY }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text(
                    text = stringResource(R.string.export_scope_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                ExportRadioItem(
                    label = stringResource(R.string.export_scope_all, pageCount),
                    selected = selectedScope == ExportScope.ALL_PAGES,
                    onClick = { selectedScope = ExportScope.ALL_PAGES }
                )
                ExportRadioItem(
                    label = stringResource(R.string.export_scope_current, currentPageIndex + 1),
                    selected = selectedScope == ExportScope.CURRENT_PAGE,
                    onClick = { selectedScope = ExportScope.CURRENT_PAGE }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedFormat, selectedScope) }) {
                Text(text = stringResource(R.string.export_start))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun ExportRadioItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

@Composable
private fun ExportStatusDialog(
    exportState: ExportUiState,
    onCancel: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    if (exportState.isExporting) {
        val progress = exportState.progress
        AlertDialog(
            onDismissRequest = {},
            title = { Text(text = stringResource(R.string.export_document)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (progress != null) {
                        Text(
                            text = stringResource(
                                R.string.exporting_progress,
                                progress.currentPage,
                                progress.totalPages
                            )
                        )
                        LinearProgressIndicator(
                            progress = {
                                (progress.currentPage.toFloat() / progress.totalPages.coerceAtLeast(1).toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onCancel) {
                    Text(text = stringResource(R.string.cancel))
                }
            }
        )
    } else if (exportState.completedUri != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(text = stringResource(R.string.export_success)) },
            confirmButton = {
                Button(onClick = {
                    onShare()
                    onDismiss()
                }) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.share_exported))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onDismiss) {
                    Text(text = stringResource(R.string.close))
                }
            }
        )
    } else if (exportState.errorMessage != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(text = stringResource(R.string.export_document)) },
            text = { Text(text = stringResource(R.string.export_failed, exportState.errorMessage)) },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(R.string.close))
                }
            }
        )
    }
}
