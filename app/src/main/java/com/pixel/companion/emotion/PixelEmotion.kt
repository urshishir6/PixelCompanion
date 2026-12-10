package com.pixel.companion.emotion

enum class PixelEmotion(
    val displayName: String,
    val voiceStyleHint: String,
    val ttsPitch: Float,
    val ttsRateMultiplier: Float,
    val accentHex: Long,
    val secondaryAccentHex: Long
) {
    HAPPY(
        displayName = "Happy",
        voiceStyleHint = "warm, cheerful, and friendly",
        ttsPitch = 1.08f,
        ttsRateMultiplier = 1.04f,
        accentHex = 0xFF22D3EE,
        secondaryAccentHex = 0xFF8B5CF6
    ),
    SAD(
        displayName = "Sad",
        voiceStyleHint = "soft, gentle, and slightly downcast",
        ttsPitch = 0.90f,
        ttsRateMultiplier = 0.88f,
        accentHex = 0xFF60A5FA,
        secondaryAccentHex = 0xFF6366F1
    ),
    ANGRY(
        displayName = "Angry",
        voiceStyleHint = "indignant, dramatic, and playfully fiery",
        ttsPitch = 1.14f,
        ttsRateMultiplier = 1.12f,
        accentHex = 0xFFF43F5E,
        secondaryAccentHex = 0xFFFB923C
    ),
    SLEEPY(
        displayName = "Sleepy",
        voiceStyleHint = "drowsy, relaxed, and slow",
        ttsPitch = 0.88f,
        ttsRateMultiplier = 0.84f,
        accentHex = 0xFF818CF8,
        secondaryAccentHex = 0xFF4F46E5
    ),
    EXCITED(
        displayName = "Excited",
        voiceStyleHint = "energetic, bright, and enthusiastic",
        ttsPitch = 1.16f,
        ttsRateMultiplier = 1.10f,
        accentHex = 0xFF38BDF8,
        secondaryAccentHex = 0xFFA855F7
    ),
    SURPRISED(
        displayName = "Surprised",
        voiceStyleHint = "wide-eyed, startled, and expressive",
        ttsPitch = 1.18f,
        ttsRateMultiplier = 1.08f,
        accentHex = 0xFF2DD4BF,
        secondaryAccentHex = 0xFF38BDF8
    ),
    CONFUSED(
        displayName = "Confused",
        voiceStyleHint = "puzzled, inquisitive, and slightly hesitant",
        ttsPitch = 1.04f,
        ttsRateMultiplier = 0.95f,
        accentHex = 0xFFA78BFA,
        secondaryAccentHex = 0xFF60A5FA
    ),
    CURIOUS(
        displayName = "Curious",
        voiceStyleHint = "interested, upbeat, and attentive",
        ttsPitch = 1.06f,
        ttsRateMultiplier = 1.02f,
        accentHex = 0xFF22D3EE,
        secondaryAccentHex = 0xFF3B82F6
    ),
    THINKING(
        displayName = "Thinking",
        voiceStyleHint = "thoughtful and measured",
        ttsPitch = 1.00f,
        ttsRateMultiplier = 0.96f,
        accentHex = 0xFF8B5CF6,
        secondaryAccentHex = 0xFF3B82F6
    ),
    LISTENING(
        displayName = "Listening",
        voiceStyleHint = "alert and attentive",
        ttsPitch = 1.05f,
        ttsRateMultiplier = 1.00f,
        accentHex = 0xFF06B6D4,
        secondaryAccentHex = 0xFF3B82F6
    ),
    SPEAKING(
        displayName = "Speaking",
        voiceStyleHint = "conversational, natural, and expressive",
        ttsPitch = 1.03f,
        ttsRateMultiplier = 1.00f,
        accentHex = 0xFF22D3EE,
        secondaryAccentHex = 0xFFA855F7
    ),
    EMBARRASSED(
        displayName = "Embarrassed",
        voiceStyleHint = "shy, flustered, and endearing",
        ttsPitch = 1.10f,
        ttsRateMultiplier = 0.98f,
        accentHex = 0xFFF472B6,
        secondaryAccentHex = 0xFFA855F7
    ),
    PLAYFUL(
        displayName = "Playful",
        voiceStyleHint = "teasing, witty, and lighthearted",
        ttsPitch = 1.10f,
        ttsRateMultiplier = 1.06f,
        accentHex = 0xFF22D3EE,
        secondaryAccentHex = 0xFFC084FC
    ),
    ANNOYED(
        displayName = "Annoyed",
        voiceStyleHint = "deadpan, dry, and mildly exasperated",
        ttsPitch = 0.94f,
        ttsRateMultiplier = 0.96f,
        accentHex = 0xFFFB7185,
        secondaryAccentHex = 0xFF8B5CF6
    );

    companion object {
        fun fromTag(tag: String?): PixelEmotion? {
            if (tag.isNullOrBlank()) return null
            val normalized = tag.trim().uppercase()
            return entries.firstOrNull { it.name == normalized }
        }
    }
}
