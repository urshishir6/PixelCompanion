package com.pixel.companion

import com.pixel.companion.ai.PixelPersonalityPrompt
import com.pixel.companion.emotion.PixelEmotion
import com.pixel.companion.info.WeatherService
import com.pixel.companion.reminders.TimerManager
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptAndUtilityTest {

    @Test
    fun emotionTagIsParsedAndStrippedFromSpokenText() {
        val raw = "[EMOTION:PLAYFUL] Oh sure, blame the tablet. What's next?"
        val (emotion, text) = PixelPersonalityPrompt.extractEmotionAndCleanText(raw)
        assertEquals(PixelEmotion.PLAYFUL, emotion)
        assertEquals("Oh sure, blame the tablet. What's next?", text)
    }

    @Test
    fun timerDurationFormatsCorrectly() {
        assertEquals("05:00", TimerManager.formatDuration(300_000L))
        assertEquals("1:01:05", TimerManager.formatDuration(3_665_000L))
    }

    @Test
    fun wmoWeatherCodeMapsCleanly() {
        assertEquals("Clear sky", WeatherService.wmoCodeToCondition(0))
        assertEquals("Rain", WeatherService.wmoCodeToCondition(63))
        assertEquals("Thunderstorm", WeatherService.wmoCodeToCondition(95))
    }
}
