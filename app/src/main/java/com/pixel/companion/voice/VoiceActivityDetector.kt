package com.pixel.companion.voice

/**
 * Adaptive Voice Activity Detector (VAD) using tracked ambient RMS noise floor
 * and Zero-Crossing Rate (ZCR) so quiet rooms do not waste CPU or trigger false speech.
 */
class VoiceActivityDetector(
    private val initialNoiseFloor: Float = 260f,
    private val minSpeechFrames: Int = 3,
    private val silenceHangoverFrames: Int = 22
) {
    private var noiseFloor = initialNoiseFloor
    private var activeSpeechFrames = 0
    private var trailingSilenceFrames = 0
    var isSpeechActive: Boolean = false
        private set

    fun reset() {
        noiseFloor = initialNoiseFloor
        activeSpeechFrames = 0
        trailingSilenceFrames = 0
        isSpeechActive = false
    }

    /**
     * Processes one 20ms-32ms 16kHz PCM frame and returns current speech status.
     */
    fun processFrame(samples: ShortArray, count: Int = samples.size): VadResult {
        val rms = AudioUtils.computeRms(samples, count)
        val zcr = AudioUtils.computeZeroCrossingRate(samples, count)

        val speechThreshold = (noiseFloor * 2.4f).coerceIn(320f, 3800f)
        // Human speech typically has ZCR between 0.02 and 0.45 alongside energy above floor
        val frameHasVoice = rms > speechThreshold && zcr in 0.015f..0.52f

        if (!frameHasVoice && !isSpeechActive) {
            // Smoothly adapt ambient noise floor during silence
            noiseFloor = (noiseFloor * 0.94f + rms * 0.06f).coerceIn(120f, 1800f)
        }

        var speechJustStarted = false
        var speechJustEnded = false

        if (frameHasVoice) {
            activeSpeechFrames++
            trailingSilenceFrames = 0
            if (!isSpeechActive && activeSpeechFrames >= minSpeechFrames) {
                isSpeechActive = true
                speechJustStarted = true
            }
        } else {
            if (isSpeechActive) {
                trailingSilenceFrames++
                if (trailingSilenceFrames >= silenceHangoverFrames) {
                    isSpeechActive = false
                    activeSpeechFrames = 0
                    trailingSilenceFrames = 0
                    speechJustEnded = true
                }
            } else {
                activeSpeechFrames = 0
            }
        }

        return VadResult(
            rms = rms,
            noiseFloor = noiseFloor,
            isSpeechActive = isSpeechActive,
            speechJustStarted = speechJustStarted,
            speechJustEnded = speechJustEnded
        )
    }

    data class VadResult(
        val rms: Float,
        val noiseFloor: Float,
        val isSpeechActive: Boolean,
        val speechJustStarted: Boolean,
        val speechJustEnded: Boolean
    )
}
