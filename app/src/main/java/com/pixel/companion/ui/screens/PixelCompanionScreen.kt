package com.pixel.companion.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.companion.core.InteractionStatus
import com.pixel.companion.reminders.TimerManager
import com.pixel.companion.ui.character.PixelCharacterCanvas
import com.pixel.companion.ui.theme.PixelCyan
import com.pixel.companion.ui.theme.PixelPurple
import com.pixel.companion.ui.theme.PixelRose
import com.pixel.companion.ui.theme.PixelVoid
import com.pixel.companion.ui.viewmodel.PixelViewModel
import kotlin.math.roundToInt

@Composable
fun PixelCompanionScreen(
    viewModel: PixelViewModel,
    onOpenMemories: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val emotionState by viewModel.emotionState.collectAsState()
    val clock by viewModel.clock.collectAsState()
    val weather by viewModel.weather.collectAsState()
    val status by viewModel.status.collectAsState()
    val micLevel by viewModel.micLevel.collectAsState()
    val caption by viewModel.captionText.collectAsState()
    val banner by viewModel.activeBanner.collectAsState()
    val timers by viewModel.timers.collectAsState()
    val isOnline by viewModel.isOnline.collectAsState()
    val standbyListening by viewModel.isStandbyWakeListening.collectAsState()

    var showTextInput by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }
    var showWeatherDetails by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF101730), PixelVoid)
                )
            )
    ) {
        val isLandscape = maxWidth > maxHeight

        // Center Stage: Animated Pixel Character
        PixelCharacterCanvas(
            visualState = emotionState,
            micLevel = micLevel,
            animationIntensity = settings.animationIntensity,
            onTouchMove = viewModel::onPixelTouchMove,
            onTouchRelease = viewModel::onPixelTouchRelease,
            onTap = viewModel::onPixelTap,
            onLongPress = viewModel::onPixelLongPress,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = if (isLandscape) 42.dp else 72.dp,
                    bottom = if (isLandscape) 64.dp else 96.dp
                )
        )

        // Top Minimal HUD (Clock + Date + Weather + Timers)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            // Left: Time & Date
            Column {
                Text(
                    text = clock.timeText,
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${clock.dayText} • ${clock.dateText}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Right: Timers + Weather Pill
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = Color(0xAA11162B),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.clickable {
                        showWeatherDetails = !showWeatherDetails
                        viewModel.refreshWeatherNow()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.WbCloudy,
                            contentDescription = "Weather",
                            tint = PixelCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        val w = weather
                        if (w != null) {
                            val tempText = if (settings.useFahrenheit) {
                                "${(w.temperatureC * 9.0 / 5.0 + 32.0).roundToInt()}°F"
                            } else {
                                "${w.temperatureC.roundToInt()}°C"
                            }
                            Column {
                                Text(
                                    text = "$tempText • ${w.city}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = buildString {
                                        append(w.conditionText)
                                        if (!isOnline || w.isCached) append(" (Cached)")
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Text(
                                text = if (isOnline) "${settings.weatherLocationName} • Tap to load"
                                else "Offline",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = showWeatherDetails && weather != null) {
                    weather?.let { w ->
                        Surface(
                            color = Color(0xCC161E38),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = "Humidity ${w.humidityPercent}% • Wind ${w.windSpeedKmh.roundToInt()} km/h • Rain ${w.rainProbability}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Active Countdown Timers
                timers.forEach { timer ->
                    Surface(
                        color = PixelPurple.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.clickable { viewModel.cancelTimer(timer.id) }
                    ) {
                        Text(
                            text = "${timer.label}: ${TimerManager.formatDuration(timer.remainingMillis)}  ✕",
                            style = MaterialTheme.typography.labelMedium,
                            color = PixelCyan,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Optional Notification / Daily Briefing Banner
        AnimatedVisibility(
            visible = banner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 86.dp, start = 24.dp, end = 24.dp)
        ) {
            banner?.let { b ->
                Surface(
                    color = Color(0xE61B2342),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.widthIn(max = 560.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = b.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = PixelCyan,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = b.message,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { viewModel.dismissBanner() }) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss")
                        }
                    }
                }
            }
        }

        // Subtle Bottom Area: Caption + Minimal Control Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(visible = caption.isNotBlank(), enter = fadeIn(), exit = fadeOut()) {
                Surface(
                    color = Color(0xBF0F152B),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.widthIn(max = 640.dp)
                ) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }

            AnimatedVisibility(visible = showTextInput) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = textDraft,
                        onValueChange = { textDraft = it },
                        placeholder = { Text("Ask Pixel anything...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (textDraft.isNotBlank()) {
                                    viewModel.submitTextCommand(textDraft)
                                    textDraft = ""
                                }
                            }
                        )
                    )
                    FilledIconButton(
                        onClick = {
                            if (textDraft.isNotBlank()) {
                                viewModel.submitTextCommand(textDraft)
                                textDraft = ""
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            }

            // Minimal Docked Companion Bar
            Surface(
                color = Color(0xB3121830),
                shape = RoundedCornerShape(32.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Status Dot + Label
                    val dotColor = when {
                        settings.micMuted -> PixelRose
                        status == InteractionStatus.LISTENING -> PixelCyan
                        status == InteractionStatus.THINKING -> PixelPurple
                        status == InteractionStatus.SPEAKING -> Color(0xFF34D399)
                        standbyListening -> PixelCyan.copy(alpha = 0.75f)
                        !isOnline -> Color(0xFFF59E0B)
                        else -> Color(0xFF64748B)
                    }
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = when {
                            status != InteractionStatus.STANDBY -> status.label
                            standbyListening -> "Hey Pixel Ready"
                            else -> emotionState.emotion.displayName
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    // Primary Mic / Interrupt Orb
                    FilledIconButton(
                        onClick = { viewModel.onWakeOrTapMic(playChime = true) },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (status == InteractionStatus.LISTENING) PixelCyan
                            else if (settings.micMuted) PixelRose.copy(alpha = 0.35f)
                            else PixelPurple
                        ),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (settings.micMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Talk to Pixel",
                            tint = Color.White
                        )
                    }

                    // Mute Toggle
                    IconButton(onClick = { viewModel.toggleMute() }) {
                        Icon(
                            imageVector = if (settings.micMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Toggle Mic Mute",
                            tint = if (settings.micMuted) PixelRose else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Keyboard Quick Chat Toggle
                    IconButton(onClick = { showTextInput = !showTextInput }) {
                        Icon(
                            Icons.Default.Keyboard,
                            contentDescription = "Type message",
                            tint = if (showTextInput) PixelCyan else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Touch-based shake fallback if tablet lacks accelerometer/gyroscope
                    if (!viewModel.shakeDetector.hasMotionSensors) {
                        IconButton(onClick = { viewModel.triggerManualShakeFallback() }) {
                            Icon(
                                Icons.Default.Vibration,
                                contentDescription = "Shake Pixel",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Memory & Productivity Drawer
                    IconButton(onClick = onOpenMemories) {
                        Icon(
                            Icons.Default.Bookmark,
                            contentDescription = "Memory & Reminders",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Settings
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
