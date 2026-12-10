package com.pixel.companion.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

object AudioUtils {

    const val SAMPLE_RATE_16K = 16_000
    const val SAMPLE_RATE_24K = 24_000

    fun computeRms(samples: ShortArray, count: Int = samples.size): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            sumSq += s * s
        }
        return sqrt(sumSq / count).toFloat()
    }

    fun computeZeroCrossingRate(samples: ShortArray, count: Int = samples.size): Float {
        if (count < 2) return 0f
        var crossings = 0
        for (i in 1 until count) {
            val prev = samples[i - 1]
            val curr = samples[i]
            if ((prev >= 0 && curr < 0) || (prev < 0 && curr >= 0)) {
                crossings++
            }
        }
        return crossings.toFloat() / (count - 1)
    }

    fun computeNormalizedPcmAmplitude(bytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sumSq = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val low = bytes[i].toInt() and 0xFF
            val high = bytes[i + 1].toInt()
            val sample = ((high shl 8) or low).toShort().toDouble()
            sumSq += sample * sample
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        val rms = sqrt(sumSq / samples)
        return (rms / 6500.0).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Wraps 16-bit mono PCM shorts into a standard RIFF/WAV byte array for Whisper API upload.
     */
    fun pcm16ToWav(pcmSamples: ShortArray, sampleRate: Int = SAMPLE_RATE_16K): ByteArray {
        val dataSize = pcmSamples.size * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1.toShort()) // PCM format
        header.putShort(1.toShort()) // Mono
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2) // Byte rate
        header.putShort(2.toShort()) // Block align
        header.putShort(16.toShort()) // Bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        out.write(header.array())

        val pcmBuffer = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in pcmSamples) {
            pcmBuffer.putShort(sample)
        }
        out.write(pcmBuffer.array())
        return out.toByteArray()
    }

    fun listInputMicrophoneNames(context: Context): List<String> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return devices.map { info ->
            val typeLabel = when (info.type) {
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Mic"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset Mic"
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Mic"
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Mic"
                else -> "Audio Input (${info.type})"
            }
            val product = info.productName?.toString()?.takeIf { it.isNotBlank() }
            if (product != null) "$typeLabel - $product" else typeLabel
        }.distinct()
    }

    /**
     * Plays a crisp synthesized two-tone harmonic chime when Pixel wakes up or finishes a timer.
     */
    suspend fun playChime(isAlert: Boolean = false) = withContext(Dispatchers.IO) {
        try {
            val sampleRate = SAMPLE_RATE_24K
            val durationSec = if (isAlert) 0.45 else 0.24
            val totalSamples = (sampleRate * durationSec).toInt()
            val pcm = ShortArray(totalSamples)
            val f1 = if (isAlert) 880.0 else 587.33 // A5 or D5
            val f2 = if (isAlert) 1174.66 else 880.0 // D6 or A5

            for (i in 0 until totalSamples) {
                val t = i.toDouble() / sampleRate
                val env = kotlin.math.exp(-t * if (isAlert) 5.0 else 9.0)
                val freq = if (t < durationSec * 0.42) f1 else f2
                val tone = sin(2.0 * PI * freq * t) + 0.25 * sin(4.0 * PI * freq * t)
                pcm[i] = (tone * env * 9000.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }

            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(pcm.size * 2)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(
                            if (isAlert) AudioAttributes.USAGE_ALARM
                            else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
                        )
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, pcm.size)
            track.play()
            kotlinx.coroutines.delay((durationSec * 1000).toLong() + 60L)
            track.stop()
            track.release()
        } catch (_: Exception) {
        }
    }
}
