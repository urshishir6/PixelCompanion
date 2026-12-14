package com.pixel.companion

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** Where the offline speech model lives, plus download/import helpers. */
object ModelStore {
    const val URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    fun dir(ctx: Context) = File(ctx.filesDir, "vosk-model")
    fun isInstalled(ctx: Context) = File(dir(ctx), "am").exists() && File(dir(ctx), "conf").exists()

    /** Downloads (~40 MB, one time) and unpacks the model. Blocking: call from a background thread. */
    fun download(ctx: Context, onProgress: (Int) -> Unit) {
        val tmp = File(ctx.cacheDir, "vosk-model.zip")
        val conn = URL(URL).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000; conn.readTimeout = 30_000
            if (conn.responseCode != 200) throw java.io.IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLength.toLong()
            conn.inputStream.use { i -> tmp.outputStream().use { o ->
                val buf = ByteArray(32 * 1024); var done = 0L
                while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); done += n
                    if (total > 0) onProgress((done * 90 / total).toInt()) }
            } }
        } finally { conn.disconnect() }
        tmp.inputStream().use { install(ctx, it) }
        tmp.delete()
        onProgress(100)
    }

    /** Unpacks a model zip (from download or a user-picked file), dropping the zip's top-level folder. */
    fun install(ctx: Context, zip: InputStream) {
        val out = dir(ctx)
        out.deleteRecursively(); out.mkdirs()
        val root = out.canonicalPath
        ZipInputStream(zip.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val rel = e.name.substringAfter('/', "")
                if (rel.isEmpty()) continue
                val f = File(out, rel)
                if (!f.canonicalPath.startsWith(root)) throw SecurityException("Bad path in zip")   // zip-slip guard
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) } }
            }
        }
        if (!isInstalled(ctx)) { out.deleteRecursively(); throw java.io.IOException("That zip doesn't look like a Vosk model.") }
    }
}

/**
 * Offline wake word using Vosk speech recognition constrained to a tiny grammar: just your phrase ("hey pixel")
 * and [unk] for everything else. No account, no key, no network: audio is processed on the tablet and discarded.
 *
 * Honest trade-offs versus a dedicated wake-word engine: it uses more CPU while idle (a small neural model runs
 * continuously), and being grammar-based it can occasionally mishear similar phrases. Battery saver users may
 * prefer tap-to-talk. All methods are synchronized and called from one executor in [PixelCore].
 */
class WakeWord(private val ctx: Context, private val prefs: Prefs, private val onWake: () -> Unit) {
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var service: SpeechService? = null
    @Volatile var running = false; private set
    @Volatile var error: String? = null; private set
    private var lastFire = 0L

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) { check(hypothesis, "partial") }
        override fun onResult(hypothesis: String?) { check(hypothesis, "text") }
        override fun onFinalResult(hypothesis: String?) {}
        override fun onError(exception: Exception?) { error = "Wake word stopped: ${exception?.message ?: "audio error"}" }
        override fun onTimeout() {}
    }

    private fun phrase() = prefs.wakePhrase.trim().lowercase().ifBlank { "hey pixel" }

    private fun check(json: String?, key: String) {
        if (json == null) return
        val said = try { JSONObject(json).optString(key) } catch (e: Exception) { "" }
        if (said.isNotEmpty() && said.contains(phrase())) {
            val now = System.currentTimeMillis()
            if (now - lastFire > 2500) { lastFire = now; onWake() }
        }
    }

    @Synchronized fun start(): Boolean {
        if (running) return true
        error = null
        if (!ModelStore.isInstalled(ctx)) {
            error = "Download the offline wake-word model in Settings (40 MB, one time), or tap the mic to talk."
            return false
        }
        return try {
            if (model == null) { LibVosk.setLogLevel(LogLevel.WARNINGS); model = Model(ModelStore.dir(ctx).absolutePath) }
            val grammar = JSONArray().put(phrase()).put("[unk]").toString()
            val rec = Recognizer(model, 16000.0f, grammar)
            val s = SpeechService(rec, 16000.0f)
            if (!s.startListening(listener)) throw java.io.IOException("microphone is busy")
            recognizer = rec; service = s; running = true
            true
        } catch (e: Exception) {
            error = "Wake word failed: ${e.message ?: e.javaClass.simpleName}"
            closeService()
            false
        }
    }

    private fun closeService() {
        try { service?.stop() } catch (_: Exception) {}
        try { service?.shutdown() } catch (_: Exception) {}
        try { recognizer?.close() } catch (_: Exception) {}
        service = null; recognizer = null
    }

    @Synchronized fun stop() {
        if (!running && service == null) return
        closeService()
        running = false
    }

    @Synchronized fun release() {
        stop()
        try { model?.close() } catch (_: Exception) {}
        model = null
    }
}
