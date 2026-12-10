package com.pixel.companion.reminders

import com.pixel.companion.core.ActiveTimer
import com.pixel.companion.voice.AudioUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Manages live countdown timers with 1-second resolution and audio chime alerts.
 */
class TimerManager(private val scope: CoroutineScope) {

    private val _timers = MutableStateFlow<List<ActiveTimer>>(emptyList())
    val timers: StateFlow<List<ActiveTimer>> = _timers.asStateFlow()

    private val _timerCompleted = MutableSharedFlow<ActiveTimer>(extraBufferCapacity = 4)
    val timerCompleted = _timerCompleted.asSharedFlow()

    private var tickJob: Job? = null

    fun startTimer(durationMillis: Long, label: String = "Timer"): ActiveTimer {
        val safeDuration = durationMillis.coerceAtLeast(1_000L)
        val timer = ActiveTimer(
            id = UUID.randomUUID().toString(),
            label = label.ifBlank { "Timer" },
            totalMillis = safeDuration,
            remainingMillis = safeDuration,
            isRunning = true
        )
        _timers.value = _timers.value + timer
        ensureTickLoop()
        return timer
    }

    fun cancelTimer(id: String) {
        _timers.value = _timers.value.filterNot { it.id == id }
    }

    fun cancelAllTimers(): Int {
        val count = _timers.value.size
        _timers.value = emptyList()
        return count
    }

    private fun ensureTickLoop() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                val current = _timers.value
                if (current.isEmpty()) break
                delay(1_000L)
                val finished = mutableListOf<ActiveTimer>()
                val updated = current.mapNotNull { timer ->
                    if (!timer.isRunning) {
                        timer
                    } else {
                        val nextRem = (timer.remainingMillis - 1_000L).coerceAtLeast(0L)
                        if (nextRem == 0L) {
                            finished.add(timer.copy(remainingMillis = 0L, isRunning = false))
                            null
                        } else {
                            timer.copy(remainingMillis = nextRem)
                        }
                    }
                }
                _timers.value = updated
                for (done in finished) {
                    launch { AudioUtils.playChime(isAlert = true) }
                    _timerCompleted.tryEmit(done)
                }
            }
        }
    }

    companion object {
        fun formatDuration(millis: Long): String {
            val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0) {
                String.format("%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format("%02d:%02d", minutes, seconds)
            }
        }
    }
}
