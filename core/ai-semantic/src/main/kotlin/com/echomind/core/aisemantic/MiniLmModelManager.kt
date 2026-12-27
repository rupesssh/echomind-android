package com.echomind.core.aisemantic

import android.content.Context
import com.echomind.core.model.AiModelManager
import com.echomind.core.model.AiModelState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Manages the optional one-time download of the quantized all-MiniLM-L6-v2 ONNX model (~23 MB)
 * and its BERT vocabulary (231 KB). Once downloaded, all AI inference runs 100% offline.
 */
class MiniLmModelManager(
    context: Context
) : AiModelManager {
    companion object {
        const val MODEL_URL = "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/main/onnx/model_quantized.onnx"
        const val VOCAB_URL = "https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/resolve/main/vocab.txt"
        const val MODEL_FILE_NAME = "model_quantized.onnx"
        const val VOCAB_FILE_NAME = "vocab.txt"
        const val EXPECTED_TOTAL_BYTES = 23_203_878L // ~22.1 MB
    }

    private val modelDir = File(context.filesDir, "echomind_ai")
    val modelFile: File get() = File(modelDir, MODEL_FILE_NAME)
    val vocabFile: File get() = File(modelDir, VOCAB_FILE_NAME)

    override val estimatedSizeMb: Int = 23
    override val modelDisplayName: String = "MiniLM-L6-v2 (INT8)"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow<AiModelState>(detectExistingState())
    override val state: StateFlow<AiModelState> = _state.asStateFlow()

    private fun detectExistingState(): AiModelState {
        return if (isReadyOnDisk()) {
            AiModelState.Ready(sizeMb = installedSizeMb(), modelName = modelDisplayName)
        } else {
            AiModelState.NotDownloaded
        }
    }

    fun isReadyOnDisk(): Boolean =
        modelFile.exists() && modelFile.length() > 10_000_000L &&
            vocabFile.exists() && vocabFile.length() > 50_000L

    private fun installedSizeMb(): Int {
        val bytes = modelFile.length() + vocabFile.length()
        return ((bytes + 512 * 1024) / (1024 * 1024)).toInt().coerceAtLeast(1)
    }

    override fun startDownload() {
        if (downloadJob?.isActive == true) return
        if (isReadyOnDisk()) {
            _state.value = AiModelState.Ready(installedSizeMb(), modelDisplayName)
            return
        }

        downloadJob = scope.launch {
            try {
                modelDir.mkdirs()
                val totalMb = ((EXPECTED_TOTAL_BYTES + 512 * 1024) / (1024 * 1024)).toInt()
                _state.value = AiModelState.Downloading(0f, 0, totalMb)

                var downloadedSoFar = 0L

                // 1) Download vocab.txt (small, fast)
                downloadFile(
                    urlStr = VOCAB_URL,
                    target = vocabFile,
                    onBytes = { added ->
                        downloadedSoFar += added
                        val progress = (downloadedSoFar.toFloat() / EXPECTED_TOTAL_BYTES).coerceIn(0f, 0.99f)
                        _state.value = AiModelState.Downloading(
                            progress = progress,
                            downloadedMb = (downloadedSoFar / (1024 * 1024)).toInt(),
                            totalMb = totalMb
                        )
                    }
                )

                // 2) Download model_quantized.onnx (~22 MB)
                downloadFile(
                    urlStr = MODEL_URL,
                    target = modelFile,
                    onBytes = { added ->
                        downloadedSoFar += added
                        val progress = (downloadedSoFar.toFloat() / EXPECTED_TOTAL_BYTES).coerceIn(0f, 0.99f)
                        _state.value = AiModelState.Downloading(
                            progress = progress,
                            downloadedMb = (downloadedSoFar / (1024 * 1024)).toInt(),
                            totalMb = totalMb
                        )
                    }
                )

                if (!isReadyOnDisk()) {
                    throw IllegalStateException("Downloaded AI model files look incomplete.")
                }
                _state.value = AiModelState.Loading
                _state.value = AiModelState.Ready(installedSizeMb(), modelDisplayName)
            } catch (_: CancellationException) {
                cleanupTempFiles()
                _state.value = AiModelState.NotDownloaded
            } catch (t: Throwable) {
                cleanupTempFiles()
                _state.value = AiModelState.Error(t.message ?: "Could not download AI model.")
            }
        }
    }

    override fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        cleanupTempFiles()
        _state.value = if (isReadyOnDisk()) {
            AiModelState.Ready(installedSizeMb(), modelDisplayName)
        } else {
            AiModelState.NotDownloaded
        }
    }

    override fun deleteModel() {
        cancelDownload()
        runCatching {
            modelFile.delete()
            vocabFile.delete()
        }
        _state.value = AiModelState.NotDownloaded
    }

    private suspend fun downloadFile(
        urlStr: String,
        target: File,
        onBytes: (Int) -> Unit
    ) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        var currentUrl = urlStr
        var conn: HttpURLConnection? = null
        try {
            // Follow up to 5 redirects (Hugging Face CDN redirects to S3/LFS hosts)
            repeat(5) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    requestMethod = "GET"
                }
                val code = conn!!.responseCode
                if (code in 300..399) {
                    val loc = conn!!.getHeaderField("Location") ?: error("Redirect missing Location")
                    conn!!.disconnect()
                    currentUrl = loc
                } else if (code in 200..299) {
                    conn!!.inputStream.use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (kotlin.coroutines.coroutineContext.isActive) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                onBytes(read)
                            }
                        }
                    }
                    if (tmp.exists()) {
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                    return
                } else {
                    error("Download failed (HTTP $code)")
                }
            }
            error("Too many redirects while downloading AI model.")
        } finally {
            conn?.disconnect()
        }
    }

    private fun cleanupTempFiles() {
        runCatching {
            File(modelDir, "$MODEL_FILE_NAME.tmp").delete()
            File(modelDir, "$VOCAB_FILE_NAME.tmp").delete()
        }
    }
}
