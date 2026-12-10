package com.pixel.companion.voice

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Manages the optional offline Vosk speech model (~40 MB) for speaker-independent
 * "Hey Pixel" wake-word detection and fully offline command transcription.
 */
class VoskWakeWordManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val modelsRoot = File(context.filesDir, "vosk_models")
    private val modelDir = File(modelsRoot, MODEL_FOLDER_NAME)

    private var voskModel: Model? = null
    private var wakeRecognizer: Recognizer? = null

    private val _downloadProgress = MutableStateFlow<Float?>(null)
    val downloadProgress: StateFlow<Float?> = _downloadProgress.asStateFlow()

    fun isModelInstalled(): Boolean {
        return modelDir.exists() && File(modelDir, "conf/mfcc.conf").exists()
    }

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (!isModelInstalled()) return false
        if (voskModel == null) {
            voskModel = Model(modelDir.absolutePath)
        }
        if (wakeRecognizer == null) {
            wakeRecognizer = Recognizer(
                voskModel,
                AudioUtils.SAMPLE_RATE_16K.toFloat(),
                "[\"hey pixel\", \"ok pixel\", \"pixel\", \"[unk]\"]"
            )
        }
        return true
    }

    @Synchronized
    fun processWakeAudio(pcm: ShortArray, count: Int): Boolean {
        if (!ensureLoaded()) return false
        val rec = wakeRecognizer ?: return false
        val accepted = rec.acceptWaveForm(pcm, count)
        val rawJson = if (accepted) rec.result else rec.partialResult
        val textKey = if (accepted) "text" else "partial"
        val spoken = parseJsonField(rawJson, textKey)
        if (spoken.contains("hey pixel") || spoken.contains("ok pixel")) {
            rec.reset()
            return true
        }
        return false
    }

    @Synchronized
    fun resetWakeRecognizer() {
        try {
            wakeRecognizer?.reset()
        } catch (_: Exception) {
        }
    }

    /**
     * Performs 100% offline speech-to-text on a recorded command PCM buffer.
     */
    suspend fun transcribeOffline(pcmSamples: ShortArray): String = withContext(Dispatchers.IO) {
        if (!ensureLoaded() || pcmSamples.isEmpty()) return@withContext ""
        val model = voskModel ?: return@withContext ""
        val cmdRecognizer = Recognizer(model, AudioUtils.SAMPLE_RATE_16K.toFloat())
        try {
            cmdRecognizer.acceptWaveForm(pcmSamples, pcmSamples.size)
            parseJsonField(cmdRecognizer.finalResult, "text")
        } finally {
            cmdRecognizer.close()
        }
    }

    suspend fun downloadSmallEnglishModel(): Result<Unit> = withContext(Dispatchers.IO) {
        if (isModelInstalled()) return@withContext Result.success(Unit)
        try {
            modelsRoot.mkdirs()
            val zipFile = File(modelsRoot, "$MODEL_FOLDER_NAME.zip")
            val req = Request.Builder().url(MODEL_ZIP_URL).build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Download HTTP ${resp.code}"))
                }
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Empty body"))
                val totalBytes = body.contentLength().coerceAtLeast(1L)
                var copied = 0L
                body.byteStream().use { input ->
                    FileOutputStream(zipFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            _downloadProgress.value = (copied.toFloat() / totalBytes).coerceIn(0f, 0.95f)
                        }
                    }
                }
            }

            // Unzip safely into modelsRoot with Zip Slip path traversal check
            val canonicalRoot = modelsRoot.canonicalPath + File.separator
            ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val outFile = File(modelsRoot, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        throw SecurityException("Invalid zip entry path")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                    }
                    zis.closeEntry()
                }
            }
            zipFile.delete()
            _downloadProgress.value = null
            if (isModelInstalled()) Result.success(Unit)
            else Result.failure(IllegalStateException("Model verification failed after extraction"))
        } catch (e: Exception) {
            _downloadProgress.value = null
            Result.failure(e)
        }
    }

    fun deleteModel() {
        release()
        modelDir.deleteRecursively()
    }

    @Synchronized
    fun release() {
        try {
            wakeRecognizer?.close()
            voskModel?.close()
        } catch (_: Exception) {
        } finally {
            wakeRecognizer = null
            voskModel = null
        }
    }

    private fun parseJsonField(raw: String, field: String): String {
        return try {
            json.parseToJsonElement(raw).jsonObject[field]?.jsonPrimitive?.content.orEmpty().trim()
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        private const val MODEL_FOLDER_NAME = "vosk-model-small-en-us-0.15"
        private const val MODEL_ZIP_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    }
}
