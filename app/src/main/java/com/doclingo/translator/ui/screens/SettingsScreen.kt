package com.doclingo.translator.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doclingo.translator.R
import com.doclingo.translator.model.AppUiLanguage
import com.doclingo.translator.model.OverlayStyle
import com.doclingo.translator.model.ReadingDirection
import com.doclingo.translator.model.TranslationEngineMode
import com.doclingo.translator.ui.MainUiState

@Composable
fun SettingsScreen(
    uiState: MainUiState,
    onEngineModeSelected: (TranslationEngineMode) -> Unit,
    onUiLanguageSelected: (AppUiLanguage) -> Unit,
    onOverlayStyleSelected: (OverlayStyle) -> Unit,
    onReadingDirectionSelected: (ReadingDirection) -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SettingsCard(title = stringResource(R.string.engine_section)) {
                RadioOptionWithSubtitleRow(
                    label = stringResource(R.string.engine_fast_title),
                    subtitle = stringResource(R.string.engine_fast_desc),
                    selected = uiState.engineMode == TranslationEngineMode.FAST_LITE,
                    onClick = { onEngineModeSelected(TranslationEngineMode.FAST_LITE) }
                )
                Spacer(modifier = Modifier.height(4.dp))
                RadioOptionWithSubtitleRow(
                    label = stringResource(R.string.engine_ai_title),
                    subtitle = stringResource(R.string.engine_ai_desc),
                    selected = uiState.engineMode == TranslationEngineMode.AI_GEMMA4_VISION,
                    onClick = { onEngineModeSelected(TranslationEngineMode.AI_GEMMA4_VISION) }
                )
            }
        }

        item {
            SettingsCard(title = stringResource(R.string.app_language_section)) {
                RadioOptionRow(
                    label = stringResource(R.string.app_lang_system),
                    selected = uiState.appUiLanguage == AppUiLanguage.SYSTEM,
                    onClick = { onUiLanguageSelected(AppUiLanguage.SYSTEM) }
                )
                RadioOptionRow(
                    label = stringResource(R.string.app_lang_en),
                    selected = uiState.appUiLanguage == AppUiLanguage.ENGLISH,
                    onClick = { onUiLanguageSelected(AppUiLanguage.ENGLISH) }
                )
                RadioOptionRow(
                    label = stringResource(R.string.app_lang_ar),
                    selected = uiState.appUiLanguage == AppUiLanguage.ARABIC,
                    onClick = { onUiLanguageSelected(AppUiLanguage.ARABIC) }
                )
            }
        }

        item {
            SettingsCard(title = stringResource(R.string.overlay_style_section)) {
                RadioOptionRow(
                    label = stringResource(R.string.style_bubble_light),
                    selected = uiState.overlayStyle == OverlayStyle.LIGHT_BUBBLE,
                    onClick = { onOverlayStyleSelected(OverlayStyle.LIGHT_BUBBLE) }
                )
                RadioOptionRow(
                    label = stringResource(R.string.style_bubble_dark),
                    selected = uiState.overlayStyle == OverlayStyle.DARK_CARD,
                    onClick = { onOverlayStyleSelected(OverlayStyle.DARK_CARD) }
                )
                RadioOptionRow(
                    label = stringResource(R.string.style_translucent),
                    selected = uiState.overlayStyle == OverlayStyle.TRANSLUCENT,
                    onClick = { onOverlayStyleSelected(OverlayStyle.TRANSLUCENT) }
                )
            }
        }

        item {
            SettingsCard(title = stringResource(R.string.reading_order_section)) {
                RadioOptionRow(
                    label = stringResource(R.string.reading_ltr),
                    selected = uiState.readingDirection == ReadingDirection.LTR,
                    onClick = { onReadingDirectionSelected(ReadingDirection.LTR) }
                )
                RadioOptionRow(
                    label = stringResource(R.string.reading_rtl),
                    selected = uiState.readingDirection == ReadingDirection.RTL,
                    onClick = { onReadingDirectionSelected(ReadingDirection.RTL) }
                )
            }
        }

        item {
            SettingsCard(title = stringResource(R.string.storage_section)) {
                OutlinedButton(
                    onClick = onClearCache,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = stringResource(R.string.clear_cache_button))
                }
            }
        }

        item {
            SettingsCard(title = stringResource(R.string.about_section)) {
                Text(
                    text = stringResource(R.string.about_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun RadioOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 6.dp)
        )
    }
}

@Composable
private fun RadioOptionWithSubtitleRow(
    label: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.padding(start = 6.dp, top = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
