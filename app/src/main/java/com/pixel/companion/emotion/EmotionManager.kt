package com.pixel.companion.emotion

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

data class EmotionVisualState(
    val emotion: PixelEmotion = PixelEmotion.HAPPY,
    val gazeX: Float = 0f, // -1f (left) .. 1f (right)
    val gazeY: Float = 0f, // -1f (up) .. 1f (down)
    val headTiltDeg: Float = 0f,
    val mouthAmplitude: Float = 0f, // 0f .. 1f during speech
    val shakeIntensity: Float = 0f, // 0f .. 1f for angry rattle
    val isTouchTracking: Boolean = false
)

sealed class InteractionReaction {
    data class SpeakQuip(val text: String, val emotion: PixelEmotion) : InteractionReaction()
    data object SubtleChime : InteractionReaction()
}

/**
 * Manages Pixel's emotional state transitions strictly from contextual events
 * (voice states, AI expression tags, touch gestures, tablet shake, idle timeout).
 */
class EmotionManager(
    private val scope: CoroutineScope,
    private val timeProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val _state = MutableStateFlow(EmotionVisualState())
    val state: StateFlow<EmotionVisualState> = _state.asStateFlow()

    private var lastInteractionMillis: Long = timeProvider()
    private val recentTapTimestamps = ArrayDeque<Long>()
    private var temporaryEmotionJob: Job? = null
    private var gazeResetJob: Job? = null
    private var idleLoopJob: Job? = null
    private var lastShakeHandledMillis = 0L

    private val shakeQuips = listOf(
        "HEY! What are you doing? I'm not a maraca!",
        "Whoa! Earthquake, or are you trying to scramble my circuits?",
        "Stop shaking me! My gyroscope is filing a complaint!",
        "Hey! Careful with the desk buddy—I get motion sickness!"
    )

    private val annoyedTapQuips = listOf(
        "Okay, okay, personal space please!",
        "Poke me one more time and I'm switching to silent mode.",
        "I am a sophisticated AI companion, not an arcade button!",
        "Hey! That tickles—and now it's just annoying."
    )

    private val headPatQuips = listOf(
        "Hehe, I like head pats.",
        "Oh! That's actually pretty nice.",
        "Okay, you're officially my favorite human today.",
        "Systems running at 110% happiness."
    )

    private val embarrassedQuips = listOf(
        "W-what? Stop staring at me like that!",
        "Okay, you're making my LEDs blush.",
        "Careful, if I get any more compliments my CPU will overheat."
    )

    private var lastShakeIndex = -1
    private var lastTapIndex = -1
    private var lastPatIndex = -1

    fun startIdleMonitor() {
        if (idleLoopJob?.isActive == true) return
        idleLoopJob = scope.launch {
            while (true) {
                delay(3_500L)
                val current = _state.value
                val idleDuration = timeProvider() - lastInteractionMillis

                // Transition calmly to SLEEPY after 90s of no interaction when idle
                if (idleDuration >= 90_000L &&
                    current.emotion !in setOf(
                        PixelEmotion.LISTENING,
                        PixelEmotion.THINKING,
                        PixelEmotion.SPEAKING,
                        PixelEmotion.ANGRY,
                        PixelEmotion.SLEEPY
                    )
                ) {
                    _state.value = current.copy(
                        emotion = PixelEmotion.SLEEPY,
                        gazeX = 0f,
                        gazeY = 0.25f,
                        headTiltDeg = -4f
                    )
                } else if (
                    !current.isTouchTracking &&
                    current.emotion in setOf(PixelEmotion.HAPPY, PixelEmotion.CURIOUS, PixelEmotion.PLAYFUL)
                ) {
                    // Subtle natural look-around while awake and idle
                    val nextX = Random.nextFloat() * 0.7f - 0.35f
                    val nextY = Random.nextFloat() * 0.4f - 0.2f
                    val nextTilt = nextX * 4f
                    _state.value = current.copy(
                        gazeX = nextX,
                        gazeY = nextY,
                        headTiltDeg = nextTilt
                    )
                }
            }
        }
    }

    fun stopIdleMonitor() {
        idleLoopJob?.cancel()
        idleLoopJob = null
    }

    fun markActive() {
        lastInteractionMillis = timeProvider()
    }

    fun setEmotion(
        emotion: PixelEmotion,
        holdMillis: Long? = null,
        revertTo: PixelEmotion = PixelEmotion.HAPPY
    ) {
        markActive()
        temporaryEmotionJob?.cancel()
        val tilt = when (emotion) {
            PixelEmotion.CURIOUS -> 7f
            PixelEmotion.CONFUSED -> -8f
            PixelEmotion.SLEEPY -> -4f
            PixelEmotion.PLAYFUL -> 5f
            else -> 0f
        }
        val shake = if (emotion == PixelEmotion.ANGRY) 1f else 0f
        _state.value = _state.value.copy(
            emotion = emotion,
            headTiltDeg = tilt,
            shakeIntensity = shake
        )

        if (holdMillis != null && holdMillis > 0L) {
            temporaryEmotionJob = scope.launch {
                delay(holdMillis)
                if (_state.value.emotion == emotion) {
                    _state.value = _state.value.copy(
                        emotion = revertTo,
                        headTiltDeg = 0f,
                        shakeIntensity = 0f
                    )
                }
            }
        }
    }

    fun onListeningStarted() {
        markActive()
        temporaryEmotionJob?.cancel()
        _state.value = _state.value.copy(
            emotion = PixelEmotion.LISTENING,
            gazeX = 0f,
            gazeY = 0f,
            headTiltDeg = 0f,
            shakeIntensity = 0f
        )
    }

    fun onThinkingStarted() {
        markActive()
        temporaryEmotionJob?.cancel()
        _state.value = _state.value.copy(
            emotion = PixelEmotion.THINKING,
            gazeX = 0.42f,
            gazeY = -0.35f,
            headTiltDeg = 5f,
            shakeIntensity = 0f
        )
    }

    fun onSpeakingStarted(expressionEmotion: PixelEmotion = PixelEmotion.SPEAKING) {
        markActive()
        temporaryEmotionJob?.cancel()
        _state.value = _state.value.copy(
            emotion = expressionEmotion,
            gazeX = 0f,
            gazeY = 0f,
            shakeIntensity = if (expressionEmotion == PixelEmotion.ANGRY) 0.7f else 0f
        )
    }

    fun updateMouthAmplitude(amplitude: Float) {
        _state.value = _state.value.copy(
            mouthAmplitude = amplitude.coerceIn(0f, 1f)
        )
    }

    fun onSpeakingFinished(restingEmotion: PixelEmotion = PixelEmotion.HAPPY) {
        markActive()
        _state.value = _state.value.copy(
            mouthAmplitude = 0f,
            emotion = restingEmotion,
            shakeIntensity = 0f,
            headTiltDeg = 0f
        )
    }

    /**
     * Called as the user drags/touches across Pixel's canvas. Coordinates normalized to [-1, 1].
     */
    fun onTouchMove(normX: Float, normY: Float) {
        markActive()
        gazeResetJob?.cancel()
        val current = _state.value
        val nextEmotion = if (current.emotion == PixelEmotion.SLEEPY) {
            PixelEmotion.CURIOUS
        } else {
            current.emotion
        }
        _state.value = current.copy(
            emotion = nextEmotion,
            gazeX = normX.coerceIn(-1f, 1f),
            gazeY = normY.coerceIn(-1f, 1f),
            headTiltDeg = normX.coerceIn(-1f, 1f) * 6f,
            isTouchTracking = true
        )
    }

    fun onTouchReleased() {
        gazeResetJob?.cancel()
        _state.value = _state.value.copy(isTouchTracking = false)
        gazeResetJob = scope.launch {
            delay(1_400L)
            if (!_state.value.isTouchTracking) {
                _state.value = _state.value.copy(gazeX = 0f, gazeY = 0f, headTiltDeg = 0f)
            }
        }
    }

    /**
     * Handles taps on Pixel: head pats make him happy/playful; repeated rapid taps make him annoyed.
     */
    fun onTap(normX: Float, normY: Float): InteractionReaction {
        val now = timeProvider()
        markActive()
        recentTapTimestamps.addLast(now)
        while (recentTapTimestamps.isNotEmpty() && now - recentTapTimestamps.first() > 3_500L) {
            recentTapTimestamps.removeFirst()
        }

        _state.value = _state.value.copy(
            gazeX = normX.coerceIn(-1f, 1f),
            gazeY = normY.coerceIn(-1f, 1f)
        )

        // Repeated rapid tapping -> ANNOYED
        if (recentTapTimestamps.size >= 4) {
            recentTapTimestamps.clear()
            setEmotion(PixelEmotion.ANNOYED, holdMillis = 5_000L)
            lastTapIndex = (lastTapIndex + 1) % annoyedTapQuips.size
            return InteractionReaction.SpeakQuip(annoyedTapQuips[lastTapIndex], PixelEmotion.ANNOYED)
        }

        // Tapping Pixel's head / upper area -> HAPPY or PLAYFUL
        if (normY < -0.12f) {
            val reactionEmotion = if (recentTapTimestamps.size % 2 == 0) {
                PixelEmotion.PLAYFUL
            } else {
                PixelEmotion.HAPPY
            }
            setEmotion(reactionEmotion, holdMillis = 4_000L)
            return if (recentTapTimestamps.size == 2) {
                lastPatIndex = (lastPatIndex + 1) % headPatQuips.size
                InteractionReaction.SpeakQuip(headPatQuips[lastPatIndex], reactionEmotion)
            } else {
                InteractionReaction.SubtleChime
            }
        }

        // Single wake tap from sleepy -> SURPRISED then CURIOUS
        if (_state.value.emotion == PixelEmotion.SLEEPY) {
            setEmotion(PixelEmotion.SURPRISED, holdMillis = 1_500L, revertTo = PixelEmotion.CURIOUS)
            return InteractionReaction.SubtleChime
        }

        setEmotion(PixelEmotion.CURIOUS, holdMillis = 3_000L)
        return InteractionReaction.SubtleChime
    }

    fun onLongPress(): InteractionReaction {
        markActive()
        setEmotion(PixelEmotion.EMBARRASSED, holdMillis = 4_500L)
        val quip = embarrassedQuips[Random.nextInt(embarrassedQuips.size)]
        return InteractionReaction.SpeakQuip(quip, PixelEmotion.EMBARRASSED)
    }

    /**
     * Triggered by tablet shake sensor or manual shake fallback.
     */
    fun onShakeDetected(): InteractionReaction? {
        val now = timeProvider()
        if (now - lastShakeHandledMillis < 4_500L) return null
        lastShakeHandledMillis = now
        markActive()
        setEmotion(PixelEmotion.ANGRY, holdMillis = 6_000L)
        lastShakeIndex = (lastShakeIndex + 1) % shakeQuips.size
        return InteractionReaction.SpeakQuip(shakeQuips[lastShakeIndex], PixelEmotion.ANGRY)
    }
}
