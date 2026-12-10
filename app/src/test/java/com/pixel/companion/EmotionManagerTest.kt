package com.pixel.companion

import com.pixel.companion.emotion.EmotionManager
import com.pixel.companion.emotion.InteractionReaction
import com.pixel.companion.emotion.PixelEmotion
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmotionManagerTest {

    @Test
    fun headPatMakesPixelHappyOrPlayful() {
        var fakeTime = 1_000L
        val scope = TestScope()
        val manager = EmotionManager(scope) { fakeTime }

        manager.onTap(normX = 0f, normY = -0.4f)
        assertTrue(manager.state.value.emotion in setOf(PixelEmotion.HAPPY, PixelEmotion.PLAYFUL))
    }

    @Test
    fun rapidRepeatedTapsMakePixelAnnoyed() {
        var fakeTime = 10_000L
        val scope = TestScope()
        val manager = EmotionManager(scope) { fakeTime }

        repeat(3) {
            fakeTime += 250L
            manager.onTap(0f, 0f)
        }
        fakeTime += 250L
        val fourthReaction = manager.onTap(0f, 0f)

        assertEquals(PixelEmotion.ANNOYED, manager.state.value.emotion)
        assertTrue(fourthReaction is InteractionReaction.SpeakQuip)
    }

    @Test
    fun shakeTriggersAngryWithFunnyQuip() {
        var fakeTime = 20_000L
        val scope = TestScope()
        val manager = EmotionManager(scope) { fakeTime }

        val reaction = manager.onShakeDetected()
        assertEquals(PixelEmotion.ANGRY, manager.state.value.emotion)
        assertTrue(reaction is InteractionReaction.SpeakQuip)
    }

    @Test
    fun allFourteenEmotionsExist() {
        assertEquals(14, PixelEmotion.entries.size)
    }
}
