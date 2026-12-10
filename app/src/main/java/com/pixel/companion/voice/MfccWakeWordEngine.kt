package com.pixel.companion.voice

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
data class WakeWordTemplate(
    val id: String,
    val label: String,
    val frames: List<List<Float>>
)

/**
 * Pure-Kotlin offline wake-word engine using MFCC feature extraction + Dynamic Time Warping (DTW).
 * Runs 100% locally with zero cloud audio upload and zero external model downloads required.
 */
class MfccWakeWordEngine(context: Context? = null) {

    private val templateFile: File? = context?.let { File(it.filesDir, "hey_pixel_templates.json") }
    private val json = Json { ignoreUnknownKeys = true }
    private val templates = mutableListOf<WakeWordTemplate>()

    init {
        loadTemplates()
    }

    fun templateCount(): Int = templates.size

    fun hasEnrolledTemplates(): Boolean = templates.isNotEmpty()

    fun clearTemplates() {
        templates.clear()
        templateFile?.delete()
    }

    fun enrollSample(pcmSamples: ShortArray, label: String = "Hey Pixel"): Boolean {
        val trimmed = trimSilence(pcmSamples)
        if (trimmed.size < SAMPLE_RATE / 4) return false
        val mfcc = extractMfccSequence(trimmed)
        if (mfcc.size < 8) return false

        val template = WakeWordTemplate(
            id = System.currentTimeMillis().toString(),
            label = label,
            frames = mfcc.map { it.toList() }
        )
        templates.add(template)
        saveTemplates()
        return true
    }

    /**
     * Evaluates a 1.3s–1.8s candidate speech window against enrolled "Hey Pixel" templates.
     * Sensitivity is 0.2 (strict) .. 0.95 (lenient).
     */
    fun matches(candidatePcm: ShortArray, sensitivity: Float): Boolean {
        if (templates.isEmpty()) return false
        val trimmed = trimSilence(candidatePcm)
        if (trimmed.size < SAMPLE_RATE / 4 || trimmed.size > SAMPLE_RATE * 3) return false

        val candidateFrames = extractMfccSequence(trimmed)
        if (candidateFrames.size < 8) return false

        // Threshold calibrated on normalized cosine/Euclidean MFCC DTW distance
        val maxAllowedDistance = 2.1f + (sensitivity.coerceIn(0.2f, 0.95f) * 2.6f)

        for (template in templates) {
            val ref = template.frames.map { it.toFloatArray() }
            val dist = dtwDistance(candidateFrames, ref)
            if (dist <= maxAllowedDistance) {
                return true
            }
        }
        return false
    }

    private fun saveTemplates() {
        val file = templateFile ?: return
        try {
            file.writeText(json.encodeToString(templates))
        } catch (_: Exception) {
        }
    }

    private fun loadTemplates() {
        val file = templateFile ?: return
        if (!file.exists()) return
        try {
            val loaded = json.decodeFromString<List<WakeWordTemplate>>(file.readText())
            templates.clear()
            templates.addAll(loaded)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val FRAME_SIZE = 512 // 32ms power-of-two for radix-2 FFT
        private const val HOP_SIZE = 256   // 16ms hop
        private const val NUM_MEL_FILTERS = 24
        private const val NUM_MFCC = 13

        private val hammingWindow = FloatArray(FRAME_SIZE) { n ->
            (0.54 - 0.46 * cos(2.0 * PI * n / (FRAME_SIZE - 1))).toFloat()
        }

        private val melFilterBank: Array<FloatArray> by lazy { buildMelFilterBank() }

        fun trimSilence(samples: ShortArray): ShortArray {
            if (samples.isEmpty()) return samples
            var peak = 0
            for (s in samples) {
                val a = abs(s.toInt())
                if (a > peak) peak = a
            }
            if (peak < 250) return ShortArray(0)
            val threshold = (peak * 0.12f).toInt().coerceAtLeast(180)
            var start = 0
            while (start < samples.size && abs(samples[start].toInt()) < threshold) start++
            var end = samples.size - 1
            while (end > start && abs(samples[end].toInt()) < threshold) end--
            val paddedStart = (start - 800).coerceAtLeast(0)
            val paddedEnd = (end + 800).coerceAtMost(samples.size - 1)
            return samples.copyOfRange(paddedStart, paddedEnd + 1)
        }

        fun extractMfccSequence(samples: ShortArray): List<FloatArray> {
            if (samples.size < FRAME_SIZE) return emptyList()
            val frames = mutableListOf<FloatArray>()
            var offset = 0
            val real = DoubleArray(FRAME_SIZE)
            val imag = DoubleArray(FRAME_SIZE)

            while (offset + FRAME_SIZE <= samples.size) {
                // Pre-emphasis + Hamming window
                for (i in 0 until FRAME_SIZE) {
                    val curr = samples[offset + i].toDouble()
                    val prev = if (offset + i > 0) samples[offset + i - 1].toDouble() else 0.0
                    real[i] = (curr - 0.97 * prev) * hammingWindow[i]
                    imag[i] = 0.0
                }
                fft(real, imag)

                val powerSpec = DoubleArray(FRAME_SIZE / 2 + 1)
                for (k in powerSpec.indices) {
                    powerSpec[k] = (real[k] * real[k] + imag[k] * imag[k]) / FRAME_SIZE
                }

                val logMels = DoubleArray(NUM_MEL_FILTERS)
                for (m in 0 until NUM_MEL_FILTERS) {
                    var energy = 1e-9
                    val bank = melFilterBank[m]
                    for (k in powerSpec.indices) {
                        energy += powerSpec[k] * bank[k]
                    }
                    logMels[m] = ln(energy)
                }

                // DCT-II -> 12 cepstral coefficients (skip c0 energy for volume invariance)
                val mfcc = FloatArray(NUM_MFCC - 1)
                for (c in 1 until NUM_MFCC) {
                    var sum = 0.0
                    for (m in 0 until NUM_MEL_FILTERS) {
                        sum += logMels[m] * cos(PI * c * (m + 0.5) / NUM_MEL_FILTERS)
                    }
                    mfcc[c - 1] = sum.toFloat()
                }
                frames.add(mfcc)
                offset += HOP_SIZE
            }

            // Cepstral Mean & Variance Normalization (CMVN) for mic & volume robustness
            if (frames.isNotEmpty()) {
                val dims = frames[0].size
                for (d in 0 until dims) {
                    var mean = 0f
                    for (f in frames) mean += f[d]
                    mean /= frames.size
                    var variance = 0f
                    for (f in frames) {
                        val diff = f[d] - mean
                        variance += diff * diff
                    }
                    val std = sqrt((variance / frames.size).toDouble()).toFloat().coerceAtLeast(1e-4f)
                    for (f in frames) {
                        f[d] = (f[d] - mean) / std
                    }
                }
            }
            return frames
        }

        fun dtwDistance(seqA: List<FloatArray>, seqB: List<FloatArray>): Float {
            val n = seqA.size
            val m = seqB.size
            if (n == 0 || m == 0) return Float.MAX_VALUE

            // Reject massive length mismatches (> 2.3x)
            val ratio = maxOf(n.toFloat() / m, m.toFloat() / n)
            if (ratio > 2.3f) return Float.MAX_VALUE

            val dp = Array(n + 1) { FloatArray(m + 1) { Float.MAX_VALUE / 4f } }
            dp[0][0] = 0f

            for (i in 1..n) {
                for (j in 1..m) {
                    val cost = frameEuclidean(seqA[i - 1], seqB[j - 1])
                    val bestPrev = min(dp[i - 1][j], min(dp[i][j - 1], dp[i - 1][j - 1]))
                    dp[i][j] = cost + bestPrev
                }
            }
            return dp[n][m] / (n + m)
        }

        private fun frameEuclidean(a: FloatArray, b: FloatArray): Float {
            var sum = 0f
            for (i in a.indices) {
                val d = a[i] - b[i]
                sum += d * d
            }
            return sqrt(sum.toDouble()).toFloat()
        }

        private fun fft(real: DoubleArray, imag: DoubleArray) {
            val n = real.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = real[i]; real[i] = real[j]; real[j] = tr
                    val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
                }
            }
            var len = 2
            while (len <= n) {
                val ang = -2.0 * PI / len
                val wlenR = cos(ang)
                val wlenI = sin(ang)
                var i = 0
                while (i < n) {
                    var wR = 1.0
                    var wI = 0.0
                    for (k in 0 until len / 2) {
                        val uR = real[i + k]
                        val uI = imag[i + k]
                        val vR = real[i + k + len / 2] * wR - imag[i + k + len / 2] * wI
                        val vI = real[i + k + len / 2] * wI + imag[i + k + len / 2] * wR
                        real[i + k] = uR + vR
                        imag[i + k] = uI + vI
                        real[i + k + len / 2] = uR - vR
                        imag[i + k + len / 2] = uI - vI
                        val nextWR = wR * wlenR - wI * wlenI
                        wI = wR * wlenI + wI * wlenR
                        wR = nextWR
                    }
                    i += len
                }
                len = len shl 1
            }
        }

        private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
        private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

        private fun buildMelFilterBank(): Array<FloatArray> {
            val lowMel = hzToMel(80.0)
            val highMel = hzToMel(SAMPLE_RATE / 2.0)
            val melPoints = DoubleArray(NUM_MEL_FILTERS + 2) { i ->
                lowMel + i * (highMel - lowMel) / (NUM_MEL_FILTERS + 1)
            }
            val bins = IntArray(NUM_MEL_FILTERS + 2) { i ->
                ((FRAME_SIZE + 1) * melToHz(melPoints[i]) / SAMPLE_RATE).toInt()
                    .coerceIn(0, FRAME_SIZE / 2)
            }
            val bank = Array(NUM_MEL_FILTERS) { FloatArray(FRAME_SIZE / 2 + 1) }
            for (m in 1..NUM_MEL_FILTERS) {
                val left = bins[m - 1]
                val center = bins[m]
                val right = bins[m + 1]
                for (k in left until center) {
                    if (center > left) {
                        bank[m - 1][k] = ((k - left).toDouble() / (center - left)).toFloat()
                    }
                }
                for (k in center until right) {
                    if (right > center) {
                        bank[m - 1][k] = ((right - k).toDouble() / (right - center)).toFloat()
                    }
                }
            }
            return bank
        }
    }
}
