package com.pixel.companion.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.pixel.companion.core.AiProviderType
import com.pixel.companion.core.AnimationIntensity
import com.pixel.companion.core.SttProviderType
import com.pixel.companion.core.TtsProviderType
import com.pixel.companion.core.WakeWordEngineType
import com.pixel.companion.ui.components.PermissionChecklistCard
import com.pixel.companion.ui.components.WakeWordEnrollmentDialog
import com.pixel.companion.ui.viewmodel.PixelViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: PixelViewModel,
    onRequestMicAndNotif: () -> Unit,
    onRequestCalendar: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenExactAlarm: () -> Unit,
    canScheduleExact: Boolean,
    canWriteSettings: Boolean,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val templateCount by viewModel.wakeWordTemplateCount.collectAsState()
    val voskInstalled by viewModel.voskInstalled.collectAsState()
    val voskProgress by viewModel.voskDownloadProgress.collectAsState()
    val locationResults by viewModel.locationResults.collectAsState()

    var showEnrollmentDialog by remember { mutableStateOf(false) }
    var revealKeys by remember { mutableStateOf(false) }
    var cityQuery by remember { mutableStateOf(settings.weatherLocationName) }
    val mics = remember { viewModel.listInputMicrophones() }

    if (showEnrollmentDialog) {
        WakeWordEnrollmentDialog(
            enrolledCount = templateCount,
            onRecordSample = { viewModel.recordAndEnrollWakeWordSample() },
            onClearSamples = { viewModel.clearWakeWordTemplates() },
            onDismiss = { showEnrollmentDialog = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pixel Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = { revealKeys = !revealKeys },
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Text(if (revealKeys) "Hide Keys" else "Show Keys")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { Spacer(modifier = Modifier.height(4.dp)) }

            // 1. AI Intelligence & Keystore API Keys
            item {
                SectionCard("AI Intelligence & API Keys (Keystore Encrypted)") {
                    Text("Provider", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiProviderType.entries.forEach { provider ->
                            FilterChip(
                                selected = settings.aiProvider == provider,
                                onClick = {
                                    viewModel.updateSettings {
                                        it.copy(aiProvider = provider, aiModel = provider.defaultModel)
                                    }
                                },
                                label = { Text(provider.displayName) }
                            )
                        }
                    }

                    Text("Model", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        settings.aiProvider.models.forEach { model ->
                            FilterChip(
                                selected = settings.aiModel == model,
                                onClick = { viewModel.updateSettings { it.copy(aiModel = model) } },
                                label = { Text(model) }
                            )
                        }
                    }

                    val keyLabel = "${settings.aiProvider.displayName} API Key"
                    val currentKey = settings.activeAiKey()
                    ApiKeyField(
                        label = keyLabel,
                        value = currentKey,
                        reveal = revealKeys,
                        onValueChange = { next ->
                            viewModel.updateSettings { s ->
                                when (s.aiProvider) {
                                    AiProviderType.OPENAI -> s.copy(openAiApiKey = next)
                                    AiProviderType.CLAUDE -> s.copy(claudeApiKey = next)
                                    AiProviderType.GEMINI -> s.copy(geminiApiKey = next)
                                }
                            }
                        }
                    )

                    if (settings.aiProvider != AiProviderType.OPENAI) {
                        ApiKeyField(
                            label = "OpenAI API Key (Optional for Whisper / OpenAI TTS)",
                            value = settings.openAiApiKey,
                            reveal = revealKeys,
                            onValueChange = { next ->
                                viewModel.updateSettings { it.copy(openAiApiKey = next) }
                            }
                        )
                    }

                    Text("Wit & Sarcasm: ${(settings.personalitySarcasmLevel * 100).roundToInt()}%")
                    Slider(
                        value = settings.personalitySarcasmLevel,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(personalitySarcasmLevel = v) } }
                    )
                }
            }

            // 2. Voice & Natural Speech
            item {
                SectionCard("Natural Voice (TTS) & Speech Recognition (STT)") {
                    Text("Voice Output Provider", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TtsProviderType.entries.forEach { tts ->
                            FilterChip(
                                selected = settings.ttsProvider == tts,
                                onClick = { viewModel.updateSettings { it.copy(ttsProvider = tts) } },
                                label = { Text(tts.displayName) }
                            )
                        }
                    }

                    when (settings.ttsProvider) {
                        TtsProviderType.OPENAI_TTS -> {
                            Text("OpenAI Voice", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("coral", "nova", "alloy", "ash", "ballad", "sage", "shimmer").forEach { v ->
                                    FilterChip(
                                        selected = settings.openAiVoice == v,
                                        onClick = { viewModel.updateSettings { it.copy(openAiVoice = v) } },
                                        label = { Text(v) }
                                    )
                                }
                            }
                        }
                        TtsProviderType.ELEVENLABS -> {
                            ApiKeyField(
                                label = "ElevenLabs API Key",
                                value = settings.elevenLabsApiKey,
                                reveal = revealKeys,
                                onValueChange = { v -> viewModel.updateSettings { it.copy(elevenLabsApiKey = v) } }
                            )
                            OutlinedTextField(
                                value = settings.elevenLabsVoiceId,
                                onValueChange = { v -> viewModel.updateSettings { it.copy(elevenLabsVoiceId = v) } },
                                label = { Text("ElevenLabs Voice ID") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                        TtsProviderType.ANDROID_LOCAL -> {
                            Text(
                                "Uses your tablet's built-in TTS engine offline with emotion-modulated pitch and speed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text("Speaking Speed: ${String.format("%.2fx", settings.speakingSpeed)}")
                    Slider(
                        value = settings.speakingSpeed,
                        valueRange = 0.7f..1.45f,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(speakingSpeed = v) } }
                    )

                    Text("Speech-to-Text Engine", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SttProviderType.entries.forEach { stt ->
                            FilterChip(
                                selected = settings.sttProvider == stt,
                                onClick = { viewModel.updateSettings { it.copy(sttProvider = stt) } },
                                label = { Text(stt.displayName) }
                            )
                        }
                    }
                }
            }

            // 3. Offline Wake Word & Privacy
            item {
                SectionCard("Offline \"Hey Pixel\" Wake Word & Microphone") {
                    Text(
                        "Audio stays 100% on-device during standby. Command audio is only sent to cloud STT when you wake Pixel and choose a cloud STT engine.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WakeWordEngineType.entries.forEach { engine ->
                            FilterChip(
                                selected = settings.wakeWordEngine == engine,
                                onClick = { viewModel.updateSettings { it.copy(wakeWordEngine = engine) } },
                                label = { Text(engine.displayName) }
                            )
                        }
                    }

                    if (settings.wakeWordEngine == WakeWordEngineType.MFCC_PERSONAL) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enrolled voiceprints: $templateCount", style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { showEnrollmentDialog = true }) {
                                Text(if (templateCount == 0) "Enroll \"Hey Pixel\"" else "Retrain")
                            }
                        }
                    }

                    if (settings.wakeWordEngine == WakeWordEngineType.VOSK_GRAMMAR || voskInstalled) {
                        if (voskProgress != null) {
                            Text("Downloading offline Vosk model (${((voskProgress ?: 0f) * 100).roundToInt()}%)...")
                            LinearProgressIndicator(
                                progress = { voskProgress ?: 0f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else if (!voskInstalled) {
                            Button(onClick = { viewModel.downloadVoskModel() }) {
                                Text("Download Offline Wake Model (~40 MB)")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Vosk Offline Model: Installed", color = MaterialTheme.colorScheme.primary)
                                OutlinedButton(onClick = { viewModel.deleteVoskModel() }) {
                                    Text("Remove Model")
                                }
                            }
                        }
                    }

                    Text("Wake Sensitivity: ${(settings.wakeWordSensitivity * 100).roundToInt()}%")
                    Slider(
                        value = settings.wakeWordSensitivity,
                        valueRange = 0.2f..0.95f,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(wakeWordSensitivity = v) } }
                    )

                    ToggleRow(
                        title = "Keep Wake-Word Service Active in Background",
                        subtitle = "Android requires a persistent foreground notification when mic runs in background.",
                        checked = settings.backgroundWakeWordEnabled,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(backgroundWakeWordEnabled = v) } }
                    )

                    Text(
                        "Detected Audio Inputs: ${if (mics.isEmpty()) "Default Mic" else mics.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 4. Weather, News & Daily Companion
            item {
                SectionCard("Weather, Search & Daily Companion") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = cityQuery,
                            onValueChange = { cityQuery = it },
                            label = { Text("Weather City (e.g. Seoul)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(onClick = { viewModel.searchWeatherCities(cityQuery) }) {
                            Text("Find")
                        }
                    }

                    locationResults.forEach { place ->
                        OutlinedButton(
                            onClick = {
                                cityQuery = place.name
                                viewModel.selectWeatherCity(place)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${place.name}, ${place.country}")
                        }
                    }

                    ToggleRow(
                        title = "Use Fahrenheit (°F)",
                        checked = settings.useFahrenheit,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(useFahrenheit = v) } }
                    )
                    ToggleRow(
                        title = "24-Hour Clock",
                        checked = settings.use24HourTime,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(use24HourTime = v) } }
                    )
                    ToggleRow(
                        title = "Daily Morning Briefing",
                        subtitle = "Time: ${String.format("%02d:%02d", settings.dailyBriefingHour, settings.dailyBriefingMinute)}",
                        checked = settings.dailyBriefingEnabled,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(dailyBriefingEnabled = v) } }
                    )
                    Button(onClick = {
                        viewModel.triggerDailyBriefing()
                        onBack()
                    }) {
                        Text("Run Daily Briefing Now")
                    }
                    ToggleRow(
                        title = "Proactive Idle Check-ins",
                        checked = settings.proactiveInteractionEnabled,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(proactiveInteractionEnabled = v) } }
                    )
                    ApiKeyField(
                        label = "Tavily Web Search API Key (Optional; free DuckDuckGo/HN/Wiki built-in)",
                        value = settings.webSearchApiKey,
                        reveal = revealKeys,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(webSearchApiKey = v) } }
                    )
                }
            }

            // 5. Display, Hardware Performance & Privacy
            item {
                SectionCard("Display, Older Tablet Performance & Sensors") {
                    ToggleRow(
                        title = "Keep Screen Awake While Pixel Is Open",
                        checked = settings.keepScreenAwake,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(keepScreenAwake = v) } }
                    )

                    val brightnessLabel = if (settings.screenBrightness < 0f) "System Default"
                    else "${(settings.screenBrightness * 100).roundToInt()}%"
                    Text("Pixel Screen Brightness: $brightnessLabel")
                    Slider(
                        value = if (settings.screenBrightness < 0f) 0.55f else settings.screenBrightness,
                        valueRange = 0.08f..1.0f,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(screenBrightness = v) } }
                    )

                    Text("Animation Intensity", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AnimationIntensity.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.animationIntensity == mode,
                                onClick = { viewModel.updateSettings { it.copy(animationIntensity = mode) } },
                                label = { Text(mode.displayName) }
                            )
                        }
                    }

                    Text(
                        "Motion Sensors: ${viewModel.shakeDetector.sensorDescription}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Shake Sensitivity: ${(settings.shakeSensitivity * 100).roundToInt()}%")
                    Slider(
                        value = settings.shakeSensitivity,
                        valueRange = 0.2f..1.0f,
                        onValueChange = { v -> viewModel.updateSettings { it.copy(shakeSensitivity = v) } }
                    )
                    OutlinedButton(onClick = {
                        viewModel.triggerManualShakeFallback()
                        onBack()
                    }) {
                        Text("Test / Trigger Shake Reaction")
                    }

                    ToggleRow(
                        title = "Enable Long-Term Memory",
                        checked = settings.memoryEnabled,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(memoryEnabled = v) } }
                    )
                    ToggleRow(
                        title = "Save Conversation Transcripts Locally",
                        checked = settings.privacyStoreTranscripts,
                        onCheckedChange = { v -> viewModel.updateSettings { it.copy(privacyStoreTranscripts = v) } }
                    )
                }
            }

            // 6. Permissions Checklist
            item {
                PermissionChecklistCard(
                    onRequestMicAndNotif = onRequestMicAndNotif,
                    onRequestCalendar = onRequestCalendar,
                    onOpenWriteSettings = onOpenWriteSettings,
                    onOpenAccessibility = onOpenAccessibility,
                    onOpenExactAlarm = onOpenExactAlarm,
                    canScheduleExact = canScheduleExact,
                    canWriteSettings = canWriteSettings
                )
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun ApiKeyField(
    label: String,
    value: String,
    reveal: Boolean,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
