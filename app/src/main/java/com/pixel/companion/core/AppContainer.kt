package com.pixel.companion.core

import android.content.Context
import com.pixel.companion.ai.ConversationOrchestrator
import com.pixel.companion.ai.LocalIntentRouter
import com.pixel.companion.ai.PixelToolExecutor
import com.pixel.companion.control.TabletControlManager
import com.pixel.companion.data.MemoryRepository
import com.pixel.companion.data.db.PixelDatabase
import com.pixel.companion.emotion.EmotionManager
import com.pixel.companion.info.DailyBriefingManager
import com.pixel.companion.info.WeatherService
import com.pixel.companion.info.WebSearchService
import com.pixel.companion.reminders.ReminderScheduler
import com.pixel.companion.reminders.TimerManager
import com.pixel.companion.security.SettingsRepository
import com.pixel.companion.voice.MfccWakeWordEngine
import com.pixel.companion.voice.SpeechToTextManager
import com.pixel.companion.voice.TtsManager
import com.pixel.companion.voice.VoskWakeWordManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val networkMonitor = NetworkMonitor(appContext)
    val settingsRepository = SettingsRepository(appContext)
    val database = PixelDatabase.getInstance(appContext)
    val memoryRepository = MemoryRepository(database, settingsRepository)

    val emotionManager = EmotionManager(appScope)
    val timerManager = TimerManager(appScope)
    val reminderScheduler = ReminderScheduler(appContext)
    val tabletControlManager = TabletControlManager(appContext, settingsRepository)

    val weatherService = WeatherService(settingsRepository, networkMonitor, okHttpClient)
    val webSearchService = WebSearchService(settingsRepository, networkMonitor, okHttpClient)
    val dailyBriefingManager = DailyBriefingManager(
        appContext,
        settingsRepository,
        weatherService,
        webSearchService,
        database
    )

    val mfccWakeWordEngine = MfccWakeWordEngine(appContext)
    val voskWakeWordManager = VoskWakeWordManager(appContext, okHttpClient)
    val speechToTextManager = SpeechToTextManager(
        appContext,
        settingsRepository,
        networkMonitor,
        voskWakeWordManager,
        okHttpClient
    )
    val ttsManager = TtsManager(
        appContext,
        settingsRepository,
        networkMonitor,
        okHttpClient,
        appScope
    )

    val localIntentRouter = LocalIntentRouter(
        settingsRepository,
        tabletControlManager,
        timerManager,
        reminderScheduler,
        memoryRepository
    )

    val toolExecutor = PixelToolExecutor(
        settingsRepository,
        memoryRepository,
        weatherService,
        webSearchService,
        dailyBriefingManager,
        tabletControlManager,
        reminderScheduler,
        timerManager,
        emotionManager
    )

    val orchestrator = ConversationOrchestrator(
        settingsRepository,
        memoryRepository,
        networkMonitor,
        localIntentRouter,
        toolExecutor,
        emotionManager,
        okHttpClient
    )
}
