package com.pixel.companion

import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class PcReply(val handled: Boolean, val reply: String, val emotion: String, val confirm: Boolean = false)

/** An error the PC server itself reported. [message] is already worded for the user. */
class PcError(val code: Int, message: String) : java.io.IOException(message)

/**
 * Client for the "Pixel PC server" (pixel_pc/pixel_server.py) running on your computer. One link gives the tablet:
 *  - /command    run PC actions (open YouTube/Chrome, volume, media, lock...) from an allowlist
 *  - /chat       a free local AI brain (Ollama on the PC)
 *  - /transcribe free speech recognition (Whisper on the PC), optional
 *  - /tts        free neural voice (edge-tts on the PC), optional
 * Every request carries the pairing token. Transport is plain HTTP on your LAN (or over USB with `adb reverse`).
 */
class PcLink(private val prefs: Prefs) {
    @Volatile var reachable = false; private set
    @Volatile var pcName = ""; private set

    val configured: Boolean get() = prefs.pcConfigured()

    private fun base() = "http://${prefs.pcHost.trim()}:${prefs.pcPort}"
    private fun hdr() = mapOf("X-Pixel-Token" to prefs.pcToken.trim())

    /** True if the server answers and accepts our token. */
    fun ping(): Boolean {
        if (!configured) { reachable = false; return false }
        return try {
            val j = Http.getJson(base() + "/ping", hdr(), 2500, 0)
            pcName = j.optString("name"); reachable = true; true
        } catch (e: Exception) { reachable = false; false }
    }

    /** Remember connectivity from real traffic: an HTTP error means the server answered; anything else means it is gone. */
    private inline fun <T> track(block: () -> T): T = try {
        block().also { reachable = true }
    } catch (e: Http.HttpError) { reachable = true; throw PcError(e.code, explain(e)) }
    catch (e: Exception) { reachable = false; throw e }

    private fun explain(e: Http.HttpError): String {
        val server = try { JSONObject(e.body).optString("error") } catch (_: Exception) { "" }
        return when {
            e.code == 401 -> "The PC rejected my pairing code. Please check it in Settings."
            e.code == 403 -> "The PC only accepts connections from your home network."
            e.code == 429 -> "The PC is pausing me after wrong pairing codes. Wait a minute."
            server.isNotBlank() -> server
            else -> Http.friendly(e)
        }
    }

    /** Throws on a bad token / unreachable PC with a message from [Http.friendly]. */
    fun test(): String {
        val j = Http.getJson(base() + "/ping", hdr(), 3000, 0)
        pcName = j.optString("name"); reachable = true
        val caps = j.optJSONObject("features")
        val ai = if (caps?.optBoolean("ollama") == true) "ready (${caps.optString("ollama_model")})" else "Ollama not running"
        val ears = caps?.optString("whisper")?.takeIf { it.isNotBlank() && it != "false" }?.let { "ready ($it)" } ?: "not installed"
        val voice = if (caps?.optBoolean("tts") == true) "ready" else "not installed (run --setup on the PC)"
        return "Connected to ${pcName.ifBlank { "your PC" }} (${j.optString("os")}).\nAI: $ai\nSpeech recognition: $ears\nNeural voice: $voice"
    }

    fun command(text: String, target: String = prefs.pcTarget): PcReply {
        val j = track { Http.postJson(base() + "/command", hdr(), JSONObject().put("text", text).put("target", target), 30_000, 0) }
        return PcReply(j.optBoolean("handled"), j.optString("reply"), j.optString("emotion", "happy"), j.optBoolean("confirm"))
    }

    /** Structured action for custom commands (open_url, youtube_play, volume_up, shutdown ...). */
    fun action(action: String, arg: String): PcReply {
        val j = track { Http.postJson(base() + "/action", hdr(), JSONObject().put("action", action).put("arg", arg), 15_000, 0) }
        return PcReply(j.optBoolean("handled"), j.optString("reply"), j.optString("emotion", "happy"), j.optBoolean("confirm"))
    }

    fun chat(system: String, messages: List<Pair<String, String>>, model: String): String {
        val arr = JSONArray(); messages.forEach { arr.put(JSONObject().put("role", it.first).put("content", it.second)) }
        val body = JSONObject().put("system", system).put("messages", arr)
        if (model.isNotBlank()) body.put("model", model)
        return track { Http.postJson(base() + "/chat", hdr(), body, 180_000, 0).optString("text") }
    }

    fun transcribe(wav: ByteArray, lang: String): String {
        val raw = track { Http.call("POST", base() + "/transcribe?lang=${Http.enc(lang)}", hdr(), wav, "audio/wav", 90_000, 0) }
        return JSONObject(String(raw, Charsets.UTF_8)).optString("text")
    }

    fun tts(text: String, emotion: Emotion): ByteArray = track {
        Http.postJsonForBytes(base() + "/tts", hdr(), JSONObject().put("text", text).put("voice", prefs.pcVoice)
            .put("emotion", emotion.tag).put("speed", prefs.speechRate.toDouble())
            .put("engine", prefs.pcEngine).put("kokoro_voice", prefs.pcKokoroVoice), 45_000, 0)
    }

    /** Synthesises a short sample so Settings can say exactly what works. Throws with the PC's own error text. */
    fun testVoice(): String {
        val bytes = tts("Hello! I'm Pixel.", Emotion.HAPPY)
        return "PC voice works (${bytes.size / 1024} KB of audio, ${if (bytes.size > 4 && bytes[0] == 'R'.code.toByte()) "WAV, offline Kokoro" else "MP3, Microsoft neural"})."
    }

    private var lastRediscover = 0L

    /**
     * Called repeatedly while the PC is unreachable. Pings the saved address; if that fails (the PC was off, or its
     * address changed after a restart), looks for it again on the WiFi and re-adopts it if it accepts our pairing code.
     */
    fun reconnect(): Boolean {
        if (!configured) return false
        if (ping()) return true
        val now = System.currentTimeMillis()
        if (now - lastRediscover < 20_000) return false
        lastRediscover = now
        for ((host, port) in discover(1500)) {
            if (host == prefs.pcHost.trim() && port == prefs.pcPort) continue
            val oldHost = prefs.pcHost; val oldPort = prefs.pcPort
            prefs.pcHost = host; prefs.pcPort = port
            if (ping()) return true
            prefs.pcHost = oldHost; prefs.pcPort = oldPort       // a different PC (wrong code): put it back
        }
        return false
    }

    /** Should this utterance be offered to the PC first? */
    fun shouldRoute(text: String): Boolean {
        if (!configured) return false
        val t = text.lowercase()
        val tablet = Regex("\\b(tablet|this device|this tablet)\\b").containsMatchIn(t)
        return when (prefs.pcTarget) {
            "pc" -> !tablet
            "tablet" -> false
            else -> mentionsPc(t) && !tablet
        }
    }

    fun mentionsPc(text: String) = Regex("\\b(pc|computer|laptop|desktop|mac|macbook|windows)\\b").containsMatchIn(text.lowercase())

    /** Broadcasts on the LAN and returns (ip, port) of every Pixel server that answers. */
    fun discover(waitMs: Int = 2500): List<Pair<String, Int>> {
        val found = LinkedHashMap<String, Int>()
        try {
            DatagramSocket().use { s ->
                s.broadcast = true; s.soTimeout = 500
                val msg = "PIXEL_DISCOVER".toByteArray()
                s.send(DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), 8766))
                val end = System.currentTimeMillis() + waitMs
                val buf = ByteArray(512)
                while (System.currentTimeMillis() < end) {
                    try {
                        val p = DatagramPacket(buf, buf.size); s.receive(p)
                        val j = JSONObject(String(p.data, 0, p.length))
                        found[p.address.hostAddress ?: continue] = j.optInt("port", 8765)
                    } catch (_: java.net.SocketTimeoutException) {} catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
        return found.map { it.key to it.value }
    }
}
