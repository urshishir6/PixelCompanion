package com.pixel.companion.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.pixel.companion.core.NetworkMonitor
import com.pixel.companion.core.TtsProviderType
import com.pixel.companion.emotion.PixelEmotion
import com.pixel.companion.security.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.sin

/**
 * Handles natural voice synthesis across OpenAI Neural TTS, ElevenLabs Streaming PCM,
 * and offline Android TextToSpeech, with instant interruption and real-time mouth amplitude.
 */
class TtsManager(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val okHttpClient: OkHttpClient,
    private val scope: CoroutineScope
) : TextToSpeech.OnInitListener {

    private var androidTts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private val androidTtsReady = AtomicBoolean(false)

    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    @Volatile
    private var activeSpeakJob: Job? = null

    @Volatile
    var isSpeaking: Boolean = false
        private set

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            androidTts?.language = Locale.US
            androidTtsReady.set(true)
        }
    }

    suspend fun speak(
        text: String,
        emotion: PixelEmotion,
        onAmplitude: (Float) -> Unit,
        onStarted: () -> Unit = {},
        onFinished: () -> Unit = {}
    ) {
        val cleanText = cleanForSpeech(text)
        if (cleanText.isBlank()) {
            onFinished()
            return
        }

        stopSpeaking()
        isSpeaking = true
        onStarted()

        val job = scope.launch(Dispatchers.IO) {
            try {
                val settings = settingsRepository.current
                val online = networkMonitor.checkCurrentConnectivity()

                val success = when (settings.ttsProvider) {
                    TtsProviderType.OPENAI_TTS -> {
                        if (online && settings.openAiApiKey.isNotBlank()) {
                            speakOpenAiPcm(
                                text = cleanText,
                                apiKey = settings.openAiApiKey,
                                voice = settings.openAiVoice,
                                speed = settings.speakingSpeed,
                                emotion = emotion,
                                onAmplitude = onAmplitude
                            )
                        } else {
                            false
                        }
                    }
                    TtsProviderType.ELEVENLABS -> {
                        if (online && settings.elevenLabsApiKey.isNotBlank()) {
                            speakElevenLabsPcm(
                                text = cleanText,
                                apiKey = settings.elevenLabsApiKey,
                                voiceId = settings.elevenLabsVoiceId,
                                onAmplitude = onAmplitude
                            )
                        } else {
                            false
                        }
                    }
                    TtsProviderType.ANDROID_LOCAL -> false
                }

                if (!success && isActive) {
                    speakLocalAndroid(
                        text = cleanText,
                        baseSpeed = settings.speakingSpeed,
                        emotion = emotion,
                        onAmplitude = onAmplitude
                    )
                }
            } catch (_: CancellationException) {
                // Interrupted intentionally by user
            } finally {
                isSpeaking = false
                onAmplitude(0f)
                withContext(Dispatchers.Main) {
                    onFinished()
                }
            }
        }
        activeSpeakJob = job
        job.join()
    }

    fun stopSpeaking() {
        activeSpeakJob?.cancel()
        activeSpeakJob = null
        try {
            activeAudioTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
                track.stop()
                track.release()
            }
        } catch (_: Exception) {
        } finally {
            activeAudioTrack = null
        }
        try {
            androidTts?.stop()
        } catch (_: Exception) {
        }
        isSpeaking = false
    }

    private suspend fun speakOpenAiPcm(
        text: String,
        apiKey: String,
        voice: String,
        speed: Float,
        emotion: PixelEmotion,
        onAmplitude: (Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("model", "gpt-4o-mini-tts")
            put("input", text)
            put("voice", voice.ifBlank { "coral" })
            put("response_format", "pcm")
            put("speed", speed.toDouble().coerceIn(0.6, 1.6))
            put("instructions", "Speak naturally like a friendly robot companion in a ${emotion.voiceStyleHint} tone.")
        }.toString()

        val request = Request.Builder()
            .url("https://api.openai.com/v1/audio/speech")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        streamPcmResponse(request, AudioUtils.SAMPLE_RATE_24K, onAmplitude)
    }

    private suspend fun speakElevenLabsPcm(
        text: String,
        apiKey: String,
        voiceId: String,
        onAmplitude: (Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val safeVoice = voiceId.ifBlank { "21m00Tcm4TlvDq8ikWAM" }
        val payload = buildJsonObject {
            put("text", text)
            put("model_id", "eleven_flash_v2_5")
            put("voice_settings", buildJsonObject {
                put("stability", 0.45)
                put("similarity_boost", 0.78)
                put("style", 0.35)
                put("use_speaker_boost", true)
            })
        }.toString()

        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$safeVoice/stream?output_format=pcm_24000")
            .addHeader("xi-api-key", apiKey)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        streamPcmResponse(request, AudioUtils.SAMPLE_RATE_24K, onAmplitude)
    }

    private suspend fun streamPcmResponse(
        request: Request,
        sampleRate: Int,
        onAmplitude: (Float) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                val body = response.body ?: return@withContext false

                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(8192)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                activeAudioTrack = track
                track.play()

                val buffer = ByteArray(4096)
                var leftoverByte: Byte? = null
                body.byteStream().use { stream ->
                    while (isActive) {
                        val read = stream.read(buffer)
                        if (read <= 0) break

                        // Ensure 16-bit sample alignment across chunk boundaries
                        val chunk: ByteArray
                        val chunkLen: Int
                        if (leftoverByte != null) {
                            chunk = ByteArray(read + 1)
                            chunk[0] = leftoverByte
                            System.arraycopy(buffer, 0, chunk, 1, read)
                            leftoverByte = null
                            chunkLen = chunk.size
                        } else {
                            chunk = buffer
                            chunkLen = read
                        }

                        val alignedLen = if (chunkLen % 2 != 0) {
                            leftoverByte = chunk[chunkLen - 1]
                            chunkLen - 1
                        } else {
                            chunkLen
                        }

                        if (alignedLen > 0) {
                            onAmplitude(AudioUtils.computeNormalizedPcmAmplitude(chunk, alignedLen))
                            track.write(chunk, 0, alignedLen)
                        }
                    }
                }
                onAmplitude(0f)
                track.stop()
                track.release()
                activeAudioTrack = null
                true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            activeAudioTrack?.release()
            activeAudioTrack = null
            false
        }
    }

    private suspend fun speakLocalAndroid(
        text: String,
        baseSpeed: Float,
        emotion: PixelEmotion,
        onAmplitude: (Float) -> Unit
    ) {
        val tts = androidTts ?: return
        var waitAttempts = 0
        while (!androidTtsReady.get() && waitAttempts < 15) {
            delay(100)
            waitAttempts++
        }
        if (!androidTtsReady.get()) return

        tts.setPitch(emotion.ttsPitch.coerceIn(0.6f, 1.5f))
        tts.setSpeechRate((baseSpeed * emotion.ttsRateMultiplier).coerceIn(0.6f, 1.7f))

        val utteranceId = UUID.randomUUID().toString()
        var mouthJob: Job? = null

        suspendCancellableCoroutine<Unit> { cont ->
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    if (id == utteranceId) {
                        mouthJob = scope.launch {
                            var phase = 0.0
                            while (isActive) {
                                phase += 0.45
                                val amp = (0.35 + 0.45 * kotlin.math.abs(sin(phase))).toFloat()
                                onAmplitude(amp)
                                delay(55L)
                            }
                        }
                    }
                }

                override fun onDone(id: String?) {
                    if (id == utteranceId) {
                        mouthJob?.cancel()
                        onAmplitude(0f)
                        if (cont.isActive) cont.resume(Unit)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) {
                        mouthJob?.cancel()
                        onAmplitude(0f)
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            })

            cont.invokeOnCancellation {
                mouthJob?.cancel()
                onAmplitude(0f)
                tts.stop()
            }

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }
    }

    fun release() {
        stopSpeaking()
        androidTts?.shutdown()
        androidTts = null
    }

    private fun cleanForSpeech(raw: String): String {
        return raw
            .replace(Regex("\\[EMOTION:[A-Za-z]+\\]"), "")
            .replace("**", "")
            .replace("*", "")
            .replace("`", "")
            .replace(Regex("#+\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
