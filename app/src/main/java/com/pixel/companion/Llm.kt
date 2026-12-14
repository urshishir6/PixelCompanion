package com.pixel.companion

/**
 * Pixel's only brain: Ollama running on your PC, reached through the Pixel server.
 * Free, private, no keys. (Small local models can't call tools, so PixelCore fetches live facts itself.)
 */
interface LlmProvider {
    /** [history] is earlier conversation (user/assistant); [userText] is the new message. Returns raw model text. */
    fun chat(system: String, history: List<ChatMsg>, userText: String): String
}

class PcChatProvider(private val pc: PcLink, private val model: String) : LlmProvider {
    override fun chat(system: String, history: List<ChatMsg>, userText: String): String {
        val msgs = ArrayList<Pair<String, String>>()
        for (m in history) if (m.text.isNotBlank()) msgs += m.role to m.text
        msgs += "user" to userText
        val text = pc.chat(system, msgs, model)
        if (text.isBlank()) throw java.io.IOException("The PC's AI returned nothing.")
        return text
    }
}

object LlmFactory {
    /** Null until the tablet is paired with a PC. */
    fun create(p: Prefs, pc: PcLink): LlmProvider? = if (pc.configured) PcChatProvider(pc, p.pcModel) else null
}
