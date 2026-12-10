package com.pixel.companion.voice

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.pixel.companion.core.NetworkMonitor
import com.pixel.companion.core.SttProviderType
import com.pixel.companion.security.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import kotlin.coroutines.resume

class SpeechToTextManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val voskManager: VoskWakeWordManager,
    private val okHttpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Captures a single spoken user command after wake-word or tap-to-talk, using
     * configurable STT (Android SpeechRecognizer, OpenAI Whisper, or offline Vosk).
     */
    suspend fun listenAndTranscribe(
        onAmplitude: (Float) -> Unit,
        onStatusHint: (String) -> Unit = {}
    ): Result<String> {
        val settings = settingsRepository.current
        val online = networkMonitor.checkCurrentConnectivity()

        val effectiveProvider = when (settings.sttProvider) {
            SttProviderType.OPENAI_WHISPER -> {
                if (online && settings.openAiApiKey.isNotBlank()) SttProviderType.OPENAI_WHISPER
                else if (voskManager.isModelInstalled()) SttProviderType.VOSK_OFFLINE
                else SttProviderType.ANDROID_SPEECH
            }
            SttProviderType.VOSK_OFFLINE -> {
                if (voskManager.isModelInstalled()) SttProviderType.VOSK_OFFLINE
                else SttProviderType.ANDROID_SPEECH
            }
            SttProviderType.ANDROID_SPEECH -> SttProviderType.ANDROID_SPEECH
        }

        return when (effectiveProvider) {
            SttProviderType.ANDROID_SPEECH -> {
                onStatusHint("Listening via Android Speech...")
                recognizeViaAndroidSpeech(preferOffline = !online, onAmplitude = onAmplitude)
            }
            SttProviderType.OPENAI_WHISPER -> {
                onStatusHint("Listening...")
                val pcm = recordCommandWithVad(onAmplitude = onAmplitude)
                if (pcm.isEmpty()) return Result.failure(IllegalStateException("No speech detected"))
                onStatusHint("Transcribing...")
                transcribeWithWhisper(pcm, settings.openAiApiKey)
            }
            SttProviderType.VOSK_OFFLINE -> {
                onStatusHint("Listening offline...")
                val pcm = recordCommandWithVad(onAmplitude = onAmplitude)
                if (pcm.isEmpty()) return Result.failure(IllegalStateException("No speech detected"))
                val text = voskManager.transcribeOffline(pcm)
                if (text.isBlank()) Result.failure(IllegalStateException("Could not recognize offline speech"))
                else Result.success(text)
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun recordCommandWithVad(
        maxDurationMs: Long = 10_000L,
        initialSilenceTimeoutMs: Long = 4_500L,
        onAmplitude: (Float) -> Unit
    ): ShortArray = withContext(Dispatchers.IO) {
        val sampleRate = AudioUtils.SAMPLE_RATE_16K
        val frameSamples = 512 // 32ms per frame
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(frameSamples * 4)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBufBytes
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext ShortArray(0)
        }

        val vad = VoiceActivityDetector(minSpeechFrames = 2, silenceHangoverFrames = 26)
        val collected = ArrayList<Short>(sampleRate * 4)
        val frame = ShortArray(frameSamples)
        val startMs = System.currentTimeMillis()
        var speechDetectedEver = false

        try {
            recorder.startRecording()
            while (true) {
                val now = System.currentTimeMillis()
                val elapsed = now - startMs
                if (elapsed >= maxDurationMs) break
                if (!speechDetectedEver && elapsed >= initialSilenceTimeoutMs) break

                val read = recorder.read(frame, 0, frame.size)
                if (read <= 0) continue

                val res = vad.processFrame(frame, read)
                onAmplitude((res.rms / 5000f).coerceIn(0f, 1f))

                for (i in 0 until read) {
                    collected.add(frame[i])
                }
                if (res.isSpeechActive) {
                    speechDetectedEver = true
                }
                if (speechDetectedEver && res.speechJustEnded) {
                    break
                }
            }
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
            onAmplitude(0f)
        }

        if (!speechDetectedEver) ShortArray(0) else collected.toShortArray()
    }

    private suspend fun transcribeWithWhisper(pcm: ShortArray, apiKey: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val wavBytes = AudioUtils.pcm16ToWav(pcm, AudioUtils.SAMPLE_RATE_16K)
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "file",
                        "command.wav",
                        wavBytes.toRequestBody("audio/wav".toMediaType())
                    )
                    .addFormDataPart("model", "whisper-1")
                    .build()

                val request = Request.Builder()
                    .url("https://api.openai.com/v1/audio/transcriptions")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .post(body)
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException("Whisper error ${response.code}")
                        )
                    }
                    val text = json.parseToJsonElement(raw).jsonObject["text"]
                        ?.jsonPrimitive?.content.orEmpty().trim()
                    if (text.isBlank()) {
                        Result.failure(IllegalStateException("No speech recognized"))
                    } else {
                        Result.success(text)
                    }
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private suspend fun recognizeViaAndroidSpeech(
        preferOffline: Boolean,
        onAmplitude: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            return@withContext Result.failure(IllegalStateException("Speech recognition unavailable on device"))
        }

        val result = withTimeoutOrNull(14_000L) {
            suspendCancellableCoroutine<Result<String>> { cont ->
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    if (preferOffline) {
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    }
                }

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) {
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        onAmplitude(norm)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() {
                        onAmplitude(0f)
                    }
                    override fun onError(error: Int) {
                        onAmplitude(0f)
                        recognizer.destroy()
                        if (cont.isActive) {
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard"
                                SpeechRecognizer.ERROR_NETWORK,
                                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network error"
                                else -> "Speech recognizer error ($error)"
                            }
                            cont.resume(Result.failure(IllegalStateException(msg)))
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        onAmplitude(0f)
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                            .trim()
                        recognizer.destroy()
                        if (cont.isActive) {
                            if (text.isBlank()) cont.resume(Result.failure(IllegalStateException("Empty speech")))
                            else cont.resume(Result.success(text))
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                cont.invokeOnCancellation {
                    onAmplitude(0f)
                    recognizer.cancel()
                    recognizer.destroy()
                }
                recognizer.startListening(intent)
            }
        }
        result ?: Result.failure(IllegalStateException("Listening timed out"))
    }
}
