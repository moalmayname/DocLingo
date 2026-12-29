package com.doclingo.translator.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.doclingo.translator.model.LocalAiModelStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class LocalAiModelState(
    val status: LocalAiModelStatus = LocalAiModelStatus.NOT_INSTALLED,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = LocalAiModelManager.EXPECTED_SIZE_BYTES,
    val installedFileName: String? = null,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/**
 * Manages the offline Gemma 4 E2B LiteRT-LM model bundle (~2.31 GiB, Apache 2.0):
 * - Resumable HTTP Range download directly from Hugging Face litert-community (no login required).
 * - Offline import of a user-provided .litertlm file from device storage.
 * - Integrity size verification & deletion to reclaim space.
 */
class LocalAiModelManager(private val context: Context) {

    private val modelsDir: File = File(context.filesDir, "ai_models").apply { mkdirs() }
    private val modelFile: File = File(modelsDir, DEFAULT_MODEL_FILENAME)
    private val partFile: File = File(modelsDir, "$DEFAULT_MODEL_FILENAME.part")

    private val _state = MutableStateFlow(computeInitialState())
    val state: StateFlow<LocalAiModelState> = _state.asStateFlow()

    private fun computeInitialState(): LocalAiModelState {
        return when {
            modelFile.exists() && modelFile.length() >= MIN_VALID_MODEL_BYTES -> LocalAiModelState(
                status = LocalAiModelStatus.READY,
                downloadedBytes = modelFile.length(),
                totalBytes = modelFile.length(),
                installedFileName = modelFile.name
            )
            partFile.exists() && partFile.length() > 0L -> LocalAiModelState(
                status = LocalAiModelStatus.NOT_INSTALLED,
                downloadedBytes = partFile.length(),
                totalBytes = EXPECTED_SIZE_BYTES
            )
            else -> LocalAiModelState(
                status = LocalAiModelStatus.NOT_INSTALLED,
                downloadedBytes = 0L,
                totalBytes = EXPECTED_SIZE_BYTES
            )
        }
    }

    fun getReadyModelPath(): String? {
        return if (modelFile.exists() && modelFile.length() >= MIN_VALID_MODEL_BYTES) {
            modelFile.absolutePath
        } else {
            null
        }
    }

    fun isModelReady(): Boolean = getReadyModelPath() != null

    suspend fun downloadGemma4Model(requireWifi: Boolean): Result<String> =
        withContext(Dispatchers.IO) {
            if (isModelReady()) {
                _state.value = computeInitialState()
                return@withContext Result.success(modelFile.absolutePath)
            }

            if (requireWifi && !isOnWifi()) {
                val msg = "Wi-Fi is required for this download (disable Wi-Fi only to use mobile data)."
                _state.update { it.copy(status = LocalAiModelStatus.ERROR, errorMessage = msg) }
                return@withContext Result.failure(IOException(msg))
            }

            modelsDir.mkdirs()
            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            _state.value = LocalAiModelState(
                status = LocalAiModelStatus.DOWNLOADING,
                downloadedBytes = existingBytes,
                totalBytes = EXPECTED_SIZE_BYTES,
                errorMessage = null
            )

            var connection: HttpURLConnection? = null
            try {
                connection = openFollowingRedirects(GEMMA4_E2B_DOWNLOAD_URL, existingBytes)
                val responseCode = connection.responseCode

                val resuming = responseCode == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
                if (!resuming && responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("Download failed with HTTP $responseCode")
                }

                val contentLength = connection.contentLengthLong
                val totalSize = when {
                    resuming && contentLength > 0L -> existingBytes + contentLength
                    !resuming && contentLength > 0L -> contentLength
                    else -> EXPECTED_SIZE_BYTES
                }

                var downloaded = if (resuming) existingBytes else 0L
                _state.update {
                    it.copy(
                        status = LocalAiModelStatus.DOWNLOADING,
                        downloadedBytes = downloaded,
                        totalBytes = totalSize
                    )
                }

                connection.inputStream.use { input ->
                    FileOutputStream(partFile, resuming).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var lastEmit = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 250L) {
                                lastEmit = now
                                _state.update {
                                    it.copy(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalSize
                                    )
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (partFile.length() < MIN_VALID_MODEL_BYTES) {
                    throw IOException("Downloaded model file appears incomplete (${partFile.length()} bytes).")
                }

                if (modelFile.exists()) modelFile.delete()
                if (!partFile.renameTo(modelFile)) {
                    throw IOException("Failed to finalize model file.")
                }

                _state.value = LocalAiModelState(
                    status = LocalAiModelStatus.READY,
                    downloadedBytes = modelFile.length(),
                    totalBytes = modelFile.length(),
                    installedFileName = modelFile.name
                )
                Result.success(modelFile.absolutePath)
            } catch (e: CancellationException) {
                // Keep .part file so user can resume later!
                _state.value = computeInitialState()
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        status = LocalAiModelStatus.ERROR,
                        errorMessage = e.localizedMessage ?: "Download interrupted"
                    )
                }
                Result.failure(e)
            } finally {
                connection?.disconnect()
            }
        }

    suspend fun importLocalModel(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        modelsDir.mkdirs()
        _state.value = LocalAiModelState(
            status = LocalAiModelStatus.IMPORTING,
            downloadedBytes = 0L,
            totalBytes = EXPECTED_SIZE_BYTES
        )

        val tempImport = File(modelsDir, "import_tmp.litertlm")
        try {
            var copied = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempImport).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var lastEmit = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 250L) {
                            lastEmit = now
                            _state.update {
                                it.copy(
                                    downloadedBytes = copied,
                                    totalBytes = maxOf(copied, EXPECTED_SIZE_BYTES)
                                )
                            }
                        }
                    }
                    output.flush()
                }
            } ?: throw IOException("Unable to read selected model file")

            if (tempImport.length() < MIN_VALID_MODEL_BYTES) {
                tempImport.delete()
                throw IOException("Selected file is too small to be a valid .litertlm model.")
            }

            partFile.delete()
            if (modelFile.exists()) modelFile.delete()
            if (!tempImport.renameTo(modelFile)) {
                throw IOException("Failed to save imported model file.")
            }

            _state.value = LocalAiModelState(
                status = LocalAiModelStatus.READY,
                downloadedBytes = modelFile.length(),
                totalBytes = modelFile.length(),
                installedFileName = modelFile.name
            )
            Result.success(modelFile.absolutePath)
        } catch (e: CancellationException) {
            tempImport.delete()
            _state.value = computeInitialState()
            throw e
        } catch (e: Exception) {
            tempImport.delete()
            _state.update {
                it.copy(
                    status = LocalAiModelStatus.ERROR,
                    errorMessage = e.localizedMessage ?: "Import failed"
                )
            }
            Result.failure(e)
        }
    }

    fun deleteModel() {
        runCatching { modelFile.delete() }
        runCatching { partFile.delete() }
        _state.value = computeInitialState()
    }

    private fun openFollowingRedirects(startUrl: String, rangeStart: Long): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "DocLingo-Android/0.2")
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
                }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect without Location header")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects while downloading AI model")
    }

    private fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    companion object {
        const val DEFAULT_MODEL_FILENAME = "gemma-4-E2B-it.litertlm"
        const val GEMMA4_E2B_DOWNLOAD_URL =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
        const val EXPECTED_SIZE_BYTES = 2_481_831_936L
        // Accept any valid .litertlm model >= 50 MB (allows importing smaller Gemma LiteRT-LM models too)
        const val MIN_VALID_MODEL_BYTES = 50L * 1024L * 1024L
    }
}
