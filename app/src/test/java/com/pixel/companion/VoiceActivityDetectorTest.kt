package com.pixel.companion

import com.pixel.companion.voice.VoiceActivityDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VoiceActivityDetectorTest {

    @Test
    fun quietFramesStayInactiveAndLoudVoiceActivatesVad() {
        val vad = VoiceActivityDetector(initialNoiseFloor = 200f, minSpeechFrames = 2, silenceHangoverFrames = 4)
        val silence = ShortArray(512) { 20 }

        repeat(5) {
            val res = vad.processFrame(silence)
            assertFalse(res.isSpeechActive)
        }

        // Synthesize 300 Hz speech-like tone well above noise floor
        val voice = ShortArray(512) { i ->
            (sin(2.0 * PI * 300.0 * i / 16_000.0) * 6500.0).toInt().toShort()
        }
        var activated = false
        repeat(4) {
            val res = vad.processFrame(voice)
            if (res.isSpeechActive) activated = true
        }
        assertTrue(activated)

        var ended = false
        repeat(6) {
            val res = vad.processFrame(silence)
            if (res.speechJustEnded) ended = true
        }
        assertTrue(ended)
    }
}
