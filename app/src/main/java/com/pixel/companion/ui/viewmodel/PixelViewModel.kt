package com.pixel.companion.ui.viewmodel

import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.companion.PixelApplication
import com.pixel.companion.core.ActiveTimer
import com.pixel.companion.core.CompanionBanner
import com.pixel.companion.core.InteractionStatus
import com.pixel.companion.core.PixelSettings
import com.pixel.companion.core.WakeWordEngineType
import com.pixel.companion.core.WeatherData
import com.pixel.companion.data.db.ConversationMessageEntity
import com.pixel.companion.data.db.CustomCommandEntity
import com.pixel.companion.data.db.MemoryEntity
import com.pixel.companion.data.db.NoteTodoEntity
import com.pixel.companion.data.db.ReminderEntity
import com.pixel.companion.emotion.EmotionVisualState
import com.pixel.companion.emotion.InteractionReaction
import com.pixel.companion.emotion.PixelEmotion
import com.pixel.companion.info.GeocodingPlace
import com.pixel.companion.reminders.ReminderEventBus
import com.pixel.companion.sensors.ShakeDetector
import com.pixel.companion.voice.AudioUtils
import com.pixel.companion.voice.WakeWordEventBus
import com.pixel.companion.voice.WakeWordForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

data class ClockDisplay(
    val timeText: String = "",
    val dateText: String = "",
    val dayText: String = ""
)

class PixelViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PixelApplication
    private val container = app.container

    val settings: StateFlow<PixelSettings> = container.settingsRepository.settings
    val emotionState: StateFlow<EmotionVisualState> = container.emotionManager.state
    val isOnline: StateFlow<Boolean> = container.networkMonitor.isOnline
    val weather: StateFlow<WeatherData?> = container.weatherService.weather
    val timers: StateFlow<List<ActiveTimer>> = container.timerManager.timers
    val voskDownloadProgress: StateFlow<Float?> = container.voskWakeWordManager.downloadProgress
    val isStandbyWakeListening: StateFlow<Boolean> = WakeWordEventBus.isListeningInStandby

    val memories: StateFlow<List<MemoryEntity>> = container.memoryRepository.memories
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val recentMessages: StateFlow<List<ConversationMessageEntity>> = container.memoryRepository.recentMessages
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val reminders: StateFlow<List<ReminderEntity>> = container.memoryRepository.reminders
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val notesAndTodos: StateFlow<List<NoteTodoEntity>> = container.memoryRepository.notesAndTodos
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val customCommands: StateFlow<List<CustomCommandEntity>> = container.memoryRepository.customCommands
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _clock = MutableStateFlow(ClockDisplay())
    val clock: StateFlow<ClockDisplay> = _clock.asStateFlow()

    private val _status = MutableStateFlow(InteractionStatus.STANDBY)
    val status: StateFlow<InteractionStatus> = _status.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _captionText = MutableStateFlow("")
    val captionText: StateFlow<String> = _captionText.asStateFlow()

    private val _activeBanner = MutableStateFlow<CompanionBanner?>(null)
    val activeBanner: StateFlow<CompanionBanner?> = _activeBanner.asStateFlow()

    private val _locationResults = MutableStateFlow<List<GeocodingPlace>>(emptyList())
    val locationResults: StateFlow<List<GeocodingPlace>> = _locationResults.asStateFlow()

    private val _wakeWordTemplateCount = MutableStateFlow(container.mfccWakeWordEngine.templateCount())
    val wakeWordTemplateCount: StateFlow<Int> = _wakeWordTemplateCount.asStateFlow()

    private val _voskInstalled = MutableStateFlow(container.voskWakeWordManager.isModelInstalled())
    val voskInstalled: StateFlow<Boolean> = _voskInstalled.asStateFlow()

    private var activeVoiceJob: Job? = null
    private var captionHideJob: Job? = null

    val shakeDetector: ShakeDetector = ShakeDetector(app) {
        val reaction = container.emotionManager.onShakeDetected()
        if (reaction is InteractionReaction.SpeakQuip) {
            speakReaction(reaction.text, reaction.emotion)
        }
    }

    init {
        container.emotionManager.startIdleMonitor()
        shakeDetector.setSensitivity(settings.value.shakeSensitivity)

        startClockAndBriefingLoop()
        observeConnectivityRecovery()
        observeWakeWordEvents()
        observeRemindersAndTimers()
        startProactiveCompanionLoop()

        viewModelScope.launch {
            container.weatherService.refreshConfiguredWeather()
        }
    }

    fun startSensorsAndServicesIfPermitted() {
        shakeDetector.start()
        syncWakeWordService()
    }

    fun stopSensorsOnBackground() {
        shakeDetector.stop()
        if (!settings.value.backgroundWakeWordEnabled) {
            WakeWordForegroundService.stop(app)
        }
    }

    fun syncWakeWordService() {
        val s = settings.value
        val hasMic = ContextCompat.checkSelfPermission(
            app,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val needsService = hasMic &&
            !s.micMuted &&
            s.wakeWordEngine != WakeWordEngineType.MANUAL_ONLY

        if (needsService) {
            WakeWordForegroundService.start(app)
        } else {
            WakeWordForegroundService.stop(app)
        }
    }

    private fun startClockAndBriefingLoop() {
        viewModelScope.launch {
            var weatherCounter = 0
            while (isActive) {
                val now = LocalDateTime.now()
                val timeFmt = if (settings.value.use24HourTime) "HH:mm" else "h:mm a"
                _clock.value = ClockDisplay(
                    timeText = now.format(DateTimeFormatter.ofPattern(timeFmt)),
                    dateText = now.format(DateTimeFormatter.ofPattern("MMM d, yyyy")),
                    dayText = now.format(DateTimeFormatter.ofPattern("EEEE"))
                )

                if (container.dailyBriefingManager.shouldTriggerScheduledBriefing() &&
                    _status.value == InteractionStatus.STANDBY
                ) {
                    triggerDailyBriefing()
                }

                // Refresh weather every 20 minutes
                weatherCounter++
                if (weatherCounter >= 120) {
                    weatherCounter = 0
                    container.weatherService.refreshConfiguredWeather()
                }
                delay(10_000L)
            }
        }
    }

    private fun observeConnectivityRecovery() {
        viewModelScope.launch {
            var wasOffline = !isOnline.value
            isOnline.collect { online ->
                if (!online) {
                    wasOffline = true
                    if (_status.value == InteractionStatus.STANDBY) {
                        _status.value = InteractionStatus.OFFLINE
                    }
                } else {
                    if (_status.value == InteractionStatus.OFFLINE) {
                        _status.value = InteractionStatus.STANDBY
                    }
                    if (wasOffline) {
                        wasOffline = false
                        container.weatherService.refreshConfiguredWeather()
                    }
                }
            }
        }
    }

    private fun observeWakeWordEvents() {
        viewModelScope.launch {
            WakeWordEventBus.wakeWordDetected.collect {
                if (!settings.value.micMuted) {
                    onWakeOrTapMic(playChime = true)
                }
            }
        }
    }

    private fun observeRemindersAndTimers() {
        viewModelScope.launch {
            container.timerManager.timerCompleted.collect { timer ->
                showBanner("Timer Finished", "${timer.label} is done!")
                container.emotionManager.setEmotion(PixelEmotion.EXCITED, holdMillis = 5_000L)
                speakReaction("Hey! Your ${timer.label} timer is done!", PixelEmotion.EXCITED)
            }
        }
        viewModelScope.launch {
            ReminderEventBus.fired.collect { event ->
                val kind = if (event.isAlarm) "Alarm" else "Reminder"
                showBanner(kind, event.title)
                container.emotionManager.setEmotion(PixelEmotion.SURPRISED, holdMillis = 5_000L)
                speakReaction("Quick reminder: ${event.title}.", PixelEmotion.HAPPY)
            }
        }
    }

    private fun startProactiveCompanionLoop() {
        val proactiveLines = listOf(
            "Just checking in—need anything, or are we just vibing?",
            "Hey, remember to drink a sip of water if you've been staring at screens.",
            "Fun fact: I'm running right here on your desk, ready whenever you say Hey Pixel."
        )
        viewModelScope.launch {
            while (isActive) {
                delay(25 * 60_000L)
                val s = settings.value
                if (s.proactiveInteractionEnabled &&
                    _status.value == InteractionStatus.STANDBY &&
                    container.emotionManager.state.value.emotion != PixelEmotion.SLEEPY
                ) {
                    val line = proactiveLines[Random.nextInt(proactiveLines.size)]
                    showCaption(line, autoHideMs = 6_000L)
                    container.emotionManager.setEmotion(PixelEmotion.CURIOUS, holdMillis = 4_000L)
                }
            }
        }
    }

    fun onWakeOrTapMic(playChime: Boolean = true) {
        // Interrupt speaking if Pixel is currently talking
        if (container.ttsManager.isSpeaking || activeVoiceJob?.isActive == true) {
            interruptInteraction()
            if (!playChime) return
        }

        if (settings.value.micMuted) {
            showCaption("Microphone is muted. Tap the mic toggle to unmute.", 3_500L)
            return
        }

        val hasMic = ContextCompat.checkSelfPermission(
            app,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            showCaption("Please grant Microphone permission so Pixel can hear you.", 4_000L)
            return
        }

        activeVoiceJob = viewModelScope.launch {
            WakeWordEventBus.isCommandCaptureActive = true
            try {
                container.emotionManager.onListeningStarted()
                _status.value = InteractionStatus.LISTENING
                showCaption("Listening...", autoHideMs = 15_000L)

                if (playChime) {
                    AudioUtils.playChime(isAlert = false)
                }

                val sttResult = container.speechToTextManager.listenAndTranscribe(
                    onAmplitude = { amp -> _micLevel.value = amp },
                    onStatusHint = { hint -> _captionText.value = hint }
                )

                val transcript = sttResult.getOrElse { err ->
                    container.emotionManager.setEmotion(PixelEmotion.CURIOUS, holdMillis = 2_500L)
                    showCaption(err.message ?: "Didn't catch that.", 3_000L)
                    _status.value = defaultStandbyStatus()
                    return@launch
                }

                showCaption("You: $transcript", 12_000L)
                processUserPrompt(transcript)
            } finally {
                _micLevel.value = 0f
                WakeWordEventBus.isCommandCaptureActive = false
                syncWakeWordService()
            }
        }
    }

    fun submitTextCommand(text: String) {
        if (text.isBlank()) return
        interruptInteraction()
        activeVoiceJob = viewModelScope.launch {
            processUserPrompt(text.trim())
        }
    }

    private suspend fun processUserPrompt(prompt: String) {
        container.emotionManager.onThinkingStarted()
        _status.value = InteractionStatus.THINKING

        val reply = container.orchestrator.handleUserInput(prompt)
        showCaption(reply.spokenText, autoHideMs = 12_000L)

        _status.value = InteractionStatus.SPEAKING
        container.emotionManager.onSpeakingStarted(reply.emotion)

        container.ttsManager.speak(
            text = reply.spokenText,
            emotion = reply.emotion,
            onAmplitude = { amp -> container.emotionManager.updateMouthAmplitude(amp) },
            onFinished = {
                val resting = if (reply.emotion in setOf(PixelEmotion.ANGRY, PixelEmotion.SAD, PixelEmotion.ANNOYED)) {
                    PixelEmotion.HAPPY
                } else {
                    reply.emotion
                }
                container.emotionManager.onSpeakingFinished(resting)
                _status.value = defaultStandbyStatus()
            }
        )
    }

    fun interruptInteraction() {
        activeVoiceJob?.cancel()
        activeVoiceJob = null
        container.ttsManager.stopSpeaking()
        container.emotionManager.onSpeakingFinished(PixelEmotion.HAPPY)
        _micLevel.value = 0f
        WakeWordEventBus.isCommandCaptureActive = false
        _status.value = defaultStandbyStatus()
    }

    fun toggleMute() {
        val nextMuted = !settings.value.micMuted
        container.settingsRepository.update { it.copy(micMuted = nextMuted) }
        if (nextMuted) {
            interruptInteraction()
            _status.value = InteractionStatus.MUTED
            showCaption("Microphone muted.", 2_500L)
        } else {
            _status.value = defaultStandbyStatus()
            showCaption("Microphone active.", 2_500L)
        }
        syncWakeWordService()
    }

    fun onPixelTouchMove(nx: Float, ny: Float) {
        container.emotionManager.onTouchMove(nx, ny)
    }

    fun onPixelTouchRelease() {
        container.emotionManager.onTouchReleased()
    }

    fun onPixelTap(nx: Float, ny: Float) {
        if (container.ttsManager.isSpeaking) {
            interruptInteraction()
            return
        }
        when (val reaction = container.emotionManager.onTap(nx, ny)) {
            is InteractionReaction.SpeakQuip -> speakReaction(reaction.text, reaction.emotion)
            is InteractionReaction.SubtleChime -> {
                viewModelScope.launch { AudioUtils.playChime(isAlert = false) }
            }
        }
    }

    fun onPixelLongPress() {
        val reaction = container.emotionManager.onLongPress()
        if (reaction is InteractionReaction.SpeakQuip) {
            speakReaction(reaction.text, reaction.emotion)
        }
    }

    fun triggerManualShakeFallback() {
        val reaction = container.emotionManager.onShakeDetected()
        if (reaction is InteractionReaction.SpeakQuip) {
            speakReaction(reaction.text, reaction.emotion)
        }
    }

    fun triggerDailyBriefing() {
        viewModelScope.launch {
            _status.value = InteractionStatus.THINKING
            container.emotionManager.onThinkingStarted()
            val briefing = container.dailyBriefingManager.buildDailyBriefing(markAsDeliveredToday = true)
            showBanner("Daily Briefing", briefing)
            speakReaction(briefing, PixelEmotion.HAPPY)
        }
    }

    private fun speakReaction(text: String, emotion: PixelEmotion) {
        viewModelScope.launch {
            showCaption(text, autoHideMs = 8_000L)
            _status.value = InteractionStatus.SPEAKING
            container.emotionManager.onSpeakingStarted(emotion)
            container.ttsManager.speak(
                text = text,
                emotion = emotion,
                onAmplitude = { amp -> container.emotionManager.updateMouthAmplitude(amp) },
                onFinished = {
                    container.emotionManager.onSpeakingFinished(PixelEmotion.HAPPY)
                    _status.value = defaultStandbyStatus()
                }
            )
        }
    }

    fun dismissBanner() {
        _activeBanner.value = null
    }

    private fun showBanner(title: String, message: String) {
        _activeBanner.value = CompanionBanner(
            id = System.currentTimeMillis().toString(),
            title = title,
            message = message
        )
    }

    private fun showCaption(text: String, autoHideMs: Long) {
        _captionText.value = text
        captionHideJob?.cancel()
        captionHideJob = viewModelScope.launch {
            delay(autoHideMs)
            _captionText.value = ""
        }
    }

    private fun defaultStandbyStatus(): InteractionStatus {
        return when {
            settings.value.micMuted -> InteractionStatus.MUTED
            !isOnline.value -> InteractionStatus.OFFLINE
            else -> InteractionStatus.STANDBY
        }
    }

    // --- Settings & Management Actions ---

    fun updateSettings(transform: (PixelSettings) -> PixelSettings) {
        container.settingsRepository.update(transform)
        shakeDetector.setSensitivity(settings.value.shakeSensitivity)
        syncWakeWordService()
    }

    fun searchWeatherCities(query: String) {
        viewModelScope.launch {
            val res = container.weatherService.searchCity(query)
            _locationResults.value = res.getOrDefault(emptyList())
        }
    }

    fun selectWeatherCity(place: GeocodingPlace) {
        updateSettings {
            it.copy(
                weatherLocationName = place.name,
                weatherLatitude = place.latitude,
                weatherLongitude = place.longitude
            )
        }
        _locationResults.value = emptyList()
        viewModelScope.launch {
            container.weatherService.refreshConfiguredWeather()
        }
    }

    fun refreshWeatherNow() {
        viewModelScope.launch {
            container.weatherService.refreshConfiguredWeather()
        }
    }

    fun downloadVoskModel() {
        viewModelScope.launch {
            val res = container.voskWakeWordManager.downloadSmallEnglishModel()
            _voskInstalled.value = container.voskWakeWordManager.isModelInstalled()
            if (res.isSuccess) {
                updateSettings { it.copy(wakeWordEngine = WakeWordEngineType.VOSK_GRAMMAR) }
            }
        }
    }

    fun deleteVoskModel() {
        container.voskWakeWordManager.deleteModel()
        _voskInstalled.value = false
    }

    @SuppressLint("MissingPermission")
    suspend fun recordAndEnrollWakeWordSample(): Boolean = withContext(Dispatchers.IO) {
        WakeWordEventBus.isCommandCaptureActive = true
        try {
            val sampleRate = AudioUtils.SAMPLE_RATE_16K
            val durationSamples = sampleRate * 2 // 2 seconds max window
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@withContext false
            }

            val samples = ShortArray(durationSamples)
            var offset = 0
            try {
                recorder.startRecording()
                while (offset < durationSamples) {
                    val read = recorder.read(samples, offset, minOf(512, durationSamples - offset))
                    if (read > 0) offset += read else break
                }
            } finally {
                try { recorder.stop() } catch (_: Exception) {}
                recorder.release()
            }

            val ok = container.mfccWakeWordEngine.enrollSample(samples)
            _wakeWordTemplateCount.value = container.mfccWakeWordEngine.templateCount()
            ok
        } finally {
            WakeWordEventBus.isCommandCaptureActive = false
            syncWakeWordService()
        }
    }

    fun clearWakeWordTemplates() {
        container.mfccWakeWordEngine.clearTemplates()
        _wakeWordTemplateCount.value = 0
    }

    fun deleteMemory(id: Long) = viewModelScope.launch { container.memoryRepository.deleteMemory(id) }
    fun clearAllMemories() = viewModelScope.launch { container.memoryRepository.clearAllMemories() }
    fun clearConversationHistory() = viewModelScope.launch { container.memoryRepository.clearConversationHistory() }

    fun addNoteOrTodo(isTodo: Boolean, content: String) = viewModelScope.launch {
        if (content.isNotBlank()) container.memoryRepository.addNoteOrTodo(isTodo, content)
    }

    fun toggleTodo(id: Long, done: Boolean) = viewModelScope.launch {
        container.memoryRepository.toggleTodoDone(id, done)
    }

    fun deleteNoteOrTodo(item: NoteTodoEntity) = viewModelScope.launch {
        container.memoryRepository.deleteNoteOrTodo(item)
    }

    fun deleteReminder(id: Long) = viewModelScope.launch {
        container.reminderScheduler.cancelReminder(id)
    }

    fun cancelTimer(id: String) = container.timerManager.cancelTimer(id)

    fun addCustomCommand(phrase: String, actionType: String, payload: String, response: String) =
        viewModelScope.launch {
            if (phrase.isNotBlank()) {
                container.memoryRepository.addCustomCommand(phrase, actionType, payload, response)
            }
        }

    fun deleteCustomCommand(id: Long) = viewModelScope.launch {
        container.memoryRepository.deleteCustomCommand(id)
    }

    suspend fun exportMemoriesJson(): String = container.memoryRepository.exportMemoriesAsJson()

    fun listInputMicrophones(): List<String> = AudioUtils.listInputMicrophoneNames(app)

    override fun onCleared() {
        shakeDetector.stop()
        container.emotionManager.stopIdleMonitor()
        super.onCleared()
    }
}
