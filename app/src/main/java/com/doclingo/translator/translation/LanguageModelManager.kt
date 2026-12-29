package com.doclingo.translator.translation

import com.doclingo.translator.model.ModelDownloadState
import com.doclingo.translator.model.SupportedLanguage
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await

/**
 * Manages the 5 offline ML Kit translation models (Arabic, English, Spanish, Korean, Japanese).
 */
class LanguageModelManager {

    private val remoteModelManager: RemoteModelManager = RemoteModelManager.getInstance()

    private val _modelStates = MutableStateFlow(
        SupportedLanguage.ALL.associateWith { ModelDownloadState.NOT_DOWNLOADED }
    )
    val modelStates: StateFlow<Map<SupportedLanguage, ModelDownloadState>> =
        _modelStates.asStateFlow()

    suspend fun refreshDownloadedModels(): Set<SupportedLanguage> {
        return try {
            val downloaded = remoteModelManager
                .getDownloadedModels(TranslateRemoteModel::class.java)
                .await()
            val downloadedLangs = downloaded
                .mapNotNull { SupportedLanguage.fromMlKitCode(it.language) }
                .toSet()

            _modelStates.update { current ->
                SupportedLanguage.ALL.associateWith { lang ->
                    when {
                        lang in downloadedLangs -> ModelDownloadState.DOWNLOADED
                        current[lang] == ModelDownloadState.DOWNLOADING -> ModelDownloadState.DOWNLOADING
                        else -> ModelDownloadState.NOT_DOWNLOADED
                    }
                }
            }
            downloadedLangs
        } catch (_: Exception) {
            _modelStates.value
                .filterValues { it == ModelDownloadState.DOWNLOADED }
                .keys
        }
    }

    suspend fun isModelDownloaded(language: SupportedLanguage): Boolean {
        val model = TranslateRemoteModel.Builder(language.mlKitCode).build()
        return try {
            val downloaded = remoteModelManager.isModelDownloaded(model).await()
            _modelStates.update { map ->
                map + (language to if (downloaded) ModelDownloadState.DOWNLOADED else ModelDownloadState.NOT_DOWNLOADED)
            }
            downloaded
        } catch (_: Exception) {
            false
        }
    }

    suspend fun missingModelsForPair(
        source: SupportedLanguage,
        target: SupportedLanguage
    ): List<SupportedLanguage> {
        val missing = mutableListOf<SupportedLanguage>()
        if (!isModelDownloaded(source)) missing.add(source)
        if (target != source && !isModelDownloaded(target)) missing.add(target)
        return missing
    }

    suspend fun downloadModel(
        language: SupportedLanguage,
        requireWifi: Boolean = false
    ): Result<Unit> {
        _modelStates.update { it + (language to ModelDownloadState.DOWNLOADING) }
        val model = TranslateRemoteModel.Builder(language.mlKitCode).build()
        val conditionsBuilder = DownloadConditions.Builder()
        if (requireWifi) {
            conditionsBuilder.requireWifi()
        }
        return try {
            remoteModelManager.download(model, conditionsBuilder.build()).await()
            _modelStates.update { it + (language to ModelDownloadState.DOWNLOADED) }
            Result.success(Unit)
        } catch (e: Exception) {
            _modelStates.update { it + (language to ModelDownloadState.ERROR) }
            Result.failure(e)
        }
    }

    suspend fun downloadAllModels(requireWifi: Boolean = false): Map<SupportedLanguage, Result<Unit>> {
        val results = mutableMapOf<SupportedLanguage, Result<Unit>>()
        for (lang in SupportedLanguage.ALL) {
            if (!isModelDownloaded(lang)) {
                results[lang] = downloadModel(lang, requireWifi)
            } else {
                results[lang] = Result.success(Unit)
            }
        }
        return results
    }

    suspend fun deleteModel(language: SupportedLanguage): Result<Unit> {
        val model = TranslateRemoteModel.Builder(language.mlKitCode).build()
        return try {
            remoteModelManager.deleteDownloadedModel(model).await()
            _modelStates.update { it + (language to ModelDownloadState.NOT_DOWNLOADED) }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
