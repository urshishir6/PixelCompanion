package com.pixel.companion

import com.pixel.companion.voice.MfccWakeWordEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class MfccWakeWordEngineTest {

    private fun synthChirp(freqStart: Double, freqEnd: Double, samples: Int = 12_000): ShortArray {
        return ShortArray(samples) { i ->
            val progress = i.toDouble() / samples
            val freq = freqStart + (freqEnd - freqStart) * progress
            (sin(2.0 * PI * freq * i / 16_000.0) * 8000.0).toInt().toShort()
        }
    }

    @Test
    fun enrolledTemplateMatchesSimilarSignalAndRejectsDifferentSignal() {
        val engine = MfccWakeWordEngine(context = null)
        val wakeSample = synthChirp(350.0, 950.0)
        assertTrue(engine.enrollSample(wakeSample))

        val similarSample = synthChirp(365.0, 970.0)
        assertTrue(engine.matches(similarSample, sensitivity = 0.65f))

        val differentSignal = synthChirp(1800.0, 2600.0)
        assertFalse(engine.matches(differentSignal, sensitivity = 0.35f))
    }
}
