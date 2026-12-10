package com.pixel.companion.voice

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pixel.companion.MainActivity
import com.pixel.companion.PixelApplication
import com.pixel.companion.R
import com.pixel.companion.core.WakeWordEngineType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object WakeWordEventBus {
    private val _wakeWordDetected = MutableSharedFlow<Long>(extraBufferCapacity = 4)
    val wakeWordDetected = _wakeWordDetected.asSharedFlow()

    private val _isListeningInStandby = MutableStateFlow(false)
    val isListeningInStandby = _isListeningInStandby.asStateFlow()

    @Volatile
    var isCommandCaptureActive: Boolean = false

    fun emitWakeWord() {
        _wakeWordDetected.tryEmit(System.currentTimeMillis())
    }

    fun setStandbyListening(active: Boolean) {
        _isListeningInStandby.value = active
    }
}

/**
 * Foreground service that runs 100% local offline wake-word detection for "Hey Pixel".
 * Never uploads standby audio to any cloud service; releases microphone immediately
 * when muted or when command speech capture takes over.
 */
class WakeWordForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMicPermission) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        startWakeWordLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        WakeWordEventBus.setStandbyListening(false)
        listenJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun startWakeWordLoop() {
        if (listenJob?.isActive == true) return
        val container = (application as PixelApplication).container

        listenJob = serviceScope.launch {
            val sampleRate = AudioUtils.SAMPLE_RATE_16K
            val frameSamples = 512
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(frameSamples * 8)

            val vad = VoiceActivityDetector(minSpeechFrames = 2, silenceHangoverFrames = 14)
            val speechRing = ArrayList<Short>(sampleRate * 2)
            val preRoll = ArrayDeque<Short>(sampleRate / 4)
            val maxPreRoll = sampleRate / 4
            var lastWakeMillis = 0L

            while (isActive) {
                val settings = container.settingsRepository.current
                val shouldRun = !settings.micMuted &&
                    !WakeWordEventBus.isCommandCaptureActive &&
                    settings.wakeWordEngine != WakeWordEngineType.MANUAL_ONLY

                if (!shouldRun) {
                    WakeWordEventBus.setStandbyListening(false)
                    delay(250L)
                    continue
                }

                // Wait if MFCC engine has no enrolled voice templates yet
                if (settings.wakeWordEngine == WakeWordEngineType.MFCC_PERSONAL &&
                    !container.mfccWakeWordEngine.hasEnrolledTemplates()
                ) {
                    WakeWordEventBus.setStandbyListening(false)
                    delay(500L)
                    continue
                }

                // Wait if Vosk engine selected without downloaded model
                if (settings.wakeWordEngine == WakeWordEngineType.VOSK_GRAMMAR &&
                    !container.voskWakeWordManager.ensureLoaded()
                ) {
                    WakeWordEventBus.setStandbyListening(false)
                    delay(500L)
                    continue
                }

                val recorder = try {
                    AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf
                    )
                } catch (_: Exception) {
                    null
                }

                if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder?.release()
                    WakeWordEventBus.setStandbyListening(false)
                    delay(1_000L)
                    continue
                }

                val frame = ShortArray(frameSamples)
                vad.reset()
                speechRing.clear()
                preRoll.clear()

                try {
                    recorder.startRecording()
                    WakeWordEventBus.setStandbyListening(true)

                    while (isActive) {
                        val cur = container.settingsRepository.current
                        if (cur.micMuted ||
                            WakeWordEventBus.isCommandCaptureActive ||
                            cur.wakeWordEngine == WakeWordEngineType.MANUAL_ONLY
                        ) {
                            break
                        }

                        val read = recorder.read(frame, 0, frame.size)
                        if (read <= 0) {
                            delay(20L)
                            continue
                        }

                        val vadRes = vad.processFrame(frame, read)

                        when (cur.wakeWordEngine) {
                            WakeWordEngineType.VOSK_GRAMMAR -> {
                                // Only feed Vosk when VAD detects vocal energy or brief hangover
                                if (vadRes.isSpeechActive || speechRing.isNotEmpty()) {
                                    if (container.voskWakeWordManager.processWakeAudio(frame, read)) {
                                        val now = System.currentTimeMillis()
                                        if (now - lastWakeMillis > 2_200L) {
                                            lastWakeMillis = now
                                            WakeWordEventBus.emitWakeWord()
                                            break
                                        }
                                    }
                                    if (vadRes.speechJustEnded) {
                                        container.voskWakeWordManager.resetWakeRecognizer()
                                        speechRing.clear()
                                    } else if (vadRes.isSpeechActive && speechRing.isEmpty()) {
                                        speechRing.add(1) // marker for active segment
                                    }
                                }
                            }

                            WakeWordEngineType.MFCC_PERSONAL -> {
                                if (!vadRes.isSpeechActive && speechRing.isEmpty()) {
                                    for (i in 0 until read) {
                                        if (preRoll.size >= maxPreRoll) preRoll.removeFirst()
                                        preRoll.addLast(frame[i])
                                    }
                                } else {
                                    if (speechRing.isEmpty()) {
                                        speechRing.addAll(preRoll)
                                    }
                                    for (i in 0 until read) {
                                        if (speechRing.size < sampleRate * 2) {
                                            speechRing.add(frame[i])
                                        }
                                    }
                                    if (vadRes.speechJustEnded || speechRing.size >= sampleRate * 2) {
                                        val candidate = speechRing.toShortArray()
                                        speechRing.clear()
                                        preRoll.clear()
                                        if (container.mfccWakeWordEngine.matches(candidate, cur.wakeWordSensitivity)) {
                                            val now = System.currentTimeMillis()
                                            if (now - lastWakeMillis > 2_200L) {
                                                lastWakeMillis = now
                                                WakeWordEventBus.emitWakeWord()
                                                break
                                            }
                                        }
                                    }
                                }
                            }

                            WakeWordEngineType.MANUAL_ONLY -> break
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    WakeWordEventBus.setStandbyListening(false)
                    try {
                        recorder.stop()
                    } catch (_: Exception) {
                    }
                    recorder.release()
                }
                delay(180L)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_wakeword_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_wakeword_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, WakeWordForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Pixel is listening locally")
            .setContentText("Offline standby for \"Hey Pixel\" — no audio leaves your tablet.")
            .setSmallIcon(R.drawable.ic_mic_notification)
            .setContentIntent(pendingOpen)
            .addAction(0, "Pause Listener", pendingStop)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "pixel_wakeword_channel"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_STOP = "com.pixel.companion.STOP_WAKEWORD"

        fun start(context: Context) {
            val intent = Intent(context, WakeWordForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordForegroundService::class.java))
        }
    }
}
