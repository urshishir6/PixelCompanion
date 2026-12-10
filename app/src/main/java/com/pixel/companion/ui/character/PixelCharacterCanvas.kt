package com.pixel.companion.ui.character

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import com.pixel.companion.core.AnimationIntensity
import com.pixel.companion.emotion.EmotionVisualState
import com.pixel.companion.emotion.PixelEmotion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Custom vector/Canvas animated character for Pixel.
 * Optimized for smooth rendering on older Android tablets with optional Battery Saver mode.
 */
@Composable
fun PixelCharacterCanvas(
    visualState: EmotionVisualState,
    micLevel: Float,
    animationIntensity: AnimationIntensity,
    onTouchMove: (normX: Float, normY: Float) -> Unit,
    onTouchRelease: () -> Unit,
    onTap: (normX: Float, normY: Float) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val emotion = visualState.emotion
    val infiniteTransition = rememberInfiniteTransition(label = "pixel_ambient")

    val floatCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "float_phase"
    )

    val pulseCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_phase"
    )

    val shakeCycle by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 75, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shake_phase"
    )

    // Natural randomized blinking loop (with occasional double-blink)
    val blinkAnim = remember { Animatable(0f) }
    LaunchedEffect(emotion) {
        while (true) {
            val waitMs = if (emotion == PixelEmotion.SLEEPY) {
                Random.nextLong(2200L, 4200L)
            } else {
                Random.nextLong(2600L, 5800L)
            }
            delay(waitMs)
            blinkAnim.animateTo(1f, tween(85))
            blinkAnim.animateTo(0f, tween(115))
            if (Random.nextFloat() < 0.22f && emotion != PixelEmotion.SLEEPY) {
                delay(120L)
                blinkAnim.animateTo(1f, tween(75))
                blinkAnim.animateTo(0f, tween(105))
            }
        }
    }

    val smoothGazeX by animateFloatAsState(
        targetValue = visualState.gazeX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "gaze_x"
    )
    val smoothGazeY by animateFloatAsState(
        targetValue = visualState.gazeY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.72f),
        label = "gaze_y"
    )
    val smoothTilt by animateFloatAsState(
        targetValue = visualState.headTiltDeg,
        animationSpec = spring(stiffness = Spring.StiffnessLow, dampingRatio = 0.7f),
        label = "head_tilt"
    )
    val smoothMouthAmp by animateFloatAsState(
        targetValue = visualState.mouthAmplitude,
        animationSpec = tween(durationMillis = 65),
        label = "mouth_amp"
    )
    val accentPrimary by animateColorAsState(
        targetValue = Color(emotion.accentHex),
        animationSpec = tween(420),
        label = "accent_1"
    )
    val accentSecondary by animateColorAsState(
        targetValue = Color(emotion.secondaryAccentHex),
        animationSpec = tween(420),
        label = "accent_2"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val nx = ((offset.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = ((offset.y / size.height) * 2f - 1f).coerceIn(-1f, 1f)
                        onTap(nx, ny)
                    },
                    onLongPress = { onLongPress() }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val nx = ((offset.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = ((offset.y / size.height) * 2f - 1f).coerceIn(-1f, 1f)
                        onTouchMove(nx, ny)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val nx = ((change.position.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                        val ny = ((change.position.y / size.height) * 2f - 1f).coerceIn(-1f, 1f)
                        onTouchMove(nx, ny)
                    },
                    onDragEnd = { onTouchRelease() },
                    onDragCancel = { onTouchRelease() }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val minDim = min(w, h)
        val center = Offset(w / 2f, h / 2f)

        val bobAmp = when (emotion) {
            PixelEmotion.EXCITED -> minDim * 0.024f
            PixelEmotion.SLEEPY -> minDim * 0.008f
            else -> minDim * 0.015f
        }
        val bobY = sin(floatCycle) * bobAmp
        val breatheScale = 1f + sin(floatCycle * 0.5f) * 0.014f
        val shakeOffsetX = if (visualState.shakeIntensity > 0f && animationIntensity != AnimationIntensity.BATTERY_SAVER) {
            shakeCycle * minDim * 0.02f * visualState.shakeIntensity
        } else {
            0f
        }

        val headWidth = minDim * 0.68f * breatheScale
        val headHeight = minDim * 0.52f * breatheScale
        val headCorner = headHeight * 0.34f

        // 1. Ambient cosmic glow aura behind Pixel
        if (animationIntensity.glowEnabled) {
            val auraRadius = minDim * (0.46f + pulseCycle * 0.04f + micLevel * 0.05f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentPrimary.copy(alpha = 0.24f),
                        accentSecondary.copy(alpha = 0.11f),
                        Color.Transparent
                    ),
                    center = center + Offset(shakeOffsetX, bobY),
                    radius = auraRadius
                ),
                radius = auraRadius,
                center = center + Offset(shakeOffsetX, bobY)
            )
        }

        // Listening expanding rings
        if (emotion == PixelEmotion.LISTENING && animationIntensity != AnimationIntensity.BATTERY_SAVER) {
            val ringRadius = headWidth * (0.58f + pulseCycle * 0.14f + micLevel * 0.12f)
            drawCircle(
                color = accentPrimary.copy(alpha = 0.32f * (1f - pulseCycle * 0.5f)),
                radius = ringRadius,
                center = center + Offset(0f, bobY),
                style = Stroke(width = minDim * 0.007f)
            )
        }

        val headOrigin = Offset(
            center.x - headWidth / 2f + shakeOffsetX,
            center.y - headHeight / 2f + bobY
        )

        rotate(degrees = smoothTilt, pivot = center + Offset(shakeOffsetX, bobY)) {
            // 2. Cute side ear-pods & top antenna
            drawAntennaAndPods(
                headOrigin = headOrigin,
                headWidth = headWidth,
                headHeight = headHeight,
                accentPrimary = accentPrimary,
                accentSecondary = accentSecondary,
                pulseCycle = pulseCycle,
                micLevel = micLevel
            )

            // 3. Outer rounded robot head chassis
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF232B4D), Color(0xFF131830)),
                    start = headOrigin,
                    end = headOrigin + Offset(headWidth, headHeight)
                ),
                topLeft = headOrigin,
                size = Size(headWidth, headHeight),
                cornerRadius = CornerRadius(headCorner, headCorner)
            )
            // Rim highlight
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(accentPrimary.copy(alpha = 0.7f), accentSecondary.copy(alpha = 0.65f)),
                    start = headOrigin,
                    end = headOrigin + Offset(headWidth, headHeight)
                ),
                topLeft = headOrigin,
                size = Size(headWidth, headHeight),
                cornerRadius = CornerRadius(headCorner, headCorner),
                style = Stroke(width = minDim * 0.011f)
            )

            // 4. Inner dark glossy face visor
            val padX = headWidth * 0.085f
            val padY = headHeight * 0.11f
            val visorOrigin = Offset(headOrigin.x + padX, headOrigin.y + padY)
            val visorSize = Size(headWidth - padX * 2f, headHeight - padY * 2f)
            val visorCorner = headCorner * 0.78f

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A0E1D), Color(0xFF050711)),
                    startY = visorOrigin.y,
                    endY = visorOrigin.y + visorSize.height
                ),
                topLeft = visorOrigin,
                size = visorSize,
                cornerRadius = CornerRadius(visorCorner, visorCorner)
            )

            // Subtle visor glass reflection
            drawRoundRect(
                color = Color.White.copy(alpha = 0.04f),
                topLeft = Offset(visorOrigin.x + visorSize.width * 0.08f, visorOrigin.y + visorSize.height * 0.06f),
                size = Size(visorSize.width * 0.84f, visorSize.height * 0.18f),
                cornerRadius = CornerRadius(visorCorner * 0.5f, visorCorner * 0.5f)
            )

            // 5. Eyes & Facial Expression inside the visor
            val visorCenter = Offset(
                visorOrigin.x + visorSize.width / 2f,
                visorOrigin.y + visorSize.height / 2f
            )
            val eyeSpacing = visorSize.width * 0.23f
            val eyeBaseY = visorCenter.y - visorSize.height * 0.08f
            val gazeShiftX = smoothGazeX * visorSize.width * 0.075f
            val gazeShiftY = smoothGazeY * visorSize.height * 0.065f

            val leftEyeCenter = Offset(visorCenter.x - eyeSpacing + gazeShiftX, eyeBaseY + gazeShiftY)
            val rightEyeCenter = Offset(visorCenter.x + eyeSpacing + gazeShiftX, eyeBaseY + gazeShiftY)

            // Blush cheeks for Embarrassed / Happy
            if (emotion == PixelEmotion.EMBARRASSED || emotion == PixelEmotion.HAPPY || emotion == PixelEmotion.PLAYFUL) {
                val blushAlpha = if (emotion == PixelEmotion.EMBARRASSED) 0.48f else 0.18f
                val blushColor = Color(0xFFF472B6).copy(alpha = blushAlpha)
                val blushW = visorSize.width * 0.11f
                val blushH = visorSize.height * 0.065f
                drawOval(
                    color = blushColor,
                    topLeft = Offset(leftEyeCenter.x - blushW * 0.85f, eyeBaseY + visorSize.height * 0.19f),
                    size = Size(blushW, blushH)
                )
                drawOval(
                    color = blushColor,
                    topLeft = Offset(rightEyeCenter.x - blushW * 0.15f, eyeBaseY + visorSize.height * 0.19f),
                    size = Size(blushW, blushH)
                )
            }

            drawPixelEyes(
                leftCenter = leftEyeCenter,
                rightCenter = rightEyeCenter,
                visorSize = visorSize,
                emotion = emotion,
                blinkFraction = blinkAnim.value,
                pulseCycle = pulseCycle,
                accentPrimary = accentPrimary,
                accentSecondary = accentSecondary
            )

            // 6. Mouth (animated with TTS amplitude when speaking)
            val mouthCenter = Offset(
                visorCenter.x + gazeShiftX * 0.25f,
                visorCenter.y + visorSize.height * 0.24f
            )
            drawPixelMouth(
                center = mouthCenter,
                visorSize = visorSize,
                emotion = emotion,
                mouthAmp = smoothMouthAmp,
                accentPrimary = accentPrimary
            )

            // 7. Contextual emotional particles (sparkles, Zzz, thinking dots, anger glyph)
            drawEmotionOverlays(
                visorOrigin = visorOrigin,
                visorSize = visorSize,
                headOrigin = headOrigin,
                headWidth = headWidth,
                emotion = emotion,
                pulseCycle = pulseCycle,
                floatCycle = floatCycle,
                accentPrimary = accentPrimary,
                accentSecondary = accentSecondary
            )
        }
    }
}

private fun DrawScope.drawAntennaAndPods(
    headOrigin: Offset,
    headWidth: Float,
    headHeight: Float,
    accentPrimary: Color,
    accentSecondary: Color,
    pulseCycle: Float,
    micLevel: Float
) {
    val podWidth = headWidth * 0.065f
    val podHeight = headHeight * 0.36f
    val podY = headOrigin.y + (headHeight - podHeight) / 2f

    // Left & right ear pods
    drawRoundRect(
        color = Color(0xFF1F2748),
        topLeft = Offset(headOrigin.x - podWidth * 0.72f, podY),
        size = Size(podWidth, podHeight),
        cornerRadius = CornerRadius(podWidth / 2f, podWidth / 2f)
    )
    drawRoundRect(
        color = accentPrimary.copy(alpha = 0.65f + micLevel * 0.35f),
        topLeft = Offset(headOrigin.x - podWidth * 0.55f, podY + podHeight * 0.2f),
        size = Size(podWidth * 0.35f, podHeight * 0.6f),
        cornerRadius = CornerRadius(podWidth / 4f, podWidth / 4f)
    )

    drawRoundRect(
        color = Color(0xFF1F2748),
        topLeft = Offset(headOrigin.x + headWidth - podWidth * 0.28f, podY),
        size = Size(podWidth, podHeight),
        cornerRadius = CornerRadius(podWidth / 2f, podWidth / 2f)
    )
    drawRoundRect(
        color = accentSecondary.copy(alpha = 0.65f + micLevel * 0.35f),
        topLeft = Offset(headOrigin.x + headWidth + podWidth * 0.2f, podY + podHeight * 0.2f),
        size = Size(podWidth * 0.35f, podHeight * 0.6f),
        cornerRadius = CornerRadius(podWidth / 4f, podWidth / 4f)
    )

    // Cute top antenna stem + glowing bulb
    val stemX = headOrigin.x + headWidth / 2f
    val stemBottomY = headOrigin.y
    val stemTopY = headOrigin.y - headHeight * 0.13f
    drawLine(
        color = Color(0xFF334155),
        start = Offset(stemX, stemBottomY),
        end = Offset(stemX, stemTopY),
        strokeWidth = headWidth * 0.022f,
        cap = StrokeCap.Round
    )
    val bulbRadius = headWidth * (0.036f + pulseCycle * 0.006f + micLevel * 0.015f)
    drawCircle(
        color = accentPrimary.copy(alpha = 0.3f),
        radius = bulbRadius * 1.9f,
        center = Offset(stemX, stemTopY)
    )
    drawCircle(
        color = accentPrimary,
        radius = bulbRadius,
        center = Offset(stemX, stemTopY)
    )
}

private fun DrawScope.drawPixelEyes(
    leftCenter: Offset,
    rightCenter: Offset,
    visorSize: Size,
    emotion: PixelEmotion,
    blinkFraction: Float,
    pulseCycle: Float,
    accentPrimary: Color,
    accentSecondary: Color
) {
    val baseRadiusX = visorSize.width * 0.105f
    val baseRadiusY = visorSize.height * 0.185f

    // Happy / Playful curved joyful eyes when not blinking, or blink line
    if (blinkFraction > 0.72f) {
        drawClosedBlinkEye(leftCenter, baseRadiusX, accentPrimary)
        drawClosedBlinkEye(rightCenter, baseRadiusX, accentPrimary)
        return
    }

    val openScaleY = (1f - blinkFraction).coerceIn(0.08f, 1f)

    when (emotion) {
        PixelEmotion.HAPPY -> {
            drawHappyArchEye(leftCenter, baseRadiusX, baseRadiusY * openScaleY, accentPrimary)
            drawHappyArchEye(rightCenter, baseRadiusX, baseRadiusY * openScaleY, accentPrimary)
        }

        PixelEmotion.PLAYFUL -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX, baseRadiusY * openScaleY, accentPrimary, accentSecondary, pupilScale = 0.9f)
            // Playful wink on right eye!
            drawHappyArchEye(rightCenter, baseRadiusX, baseRadiusY * 0.85f, accentPrimary)
        }

        PixelEmotion.SLEEPY -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX, baseRadiusY * 0.42f * openScaleY, accentPrimary, accentSecondary, lidTopFraction = 0.52f)
            drawDigitalOrbEye(rightCenter, baseRadiusX, baseRadiusY * 0.42f * openScaleY, accentPrimary, accentSecondary, lidTopFraction = 0.52f)
        }

        PixelEmotion.ANGRY -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX, baseRadiusY * 0.78f * openScaleY, accentPrimary, accentSecondary, pupilScale = 0.72f)
            drawDigitalOrbEye(rightCenter, baseRadiusX, baseRadiusY * 0.78f * openScaleY, accentPrimary, accentSecondary, pupilScale = 0.72f)
            // Sharp angled angry brows
            drawBrow(leftCenter, baseRadiusX, -baseRadiusY * 0.9f, angleDeg = 22f, color = accentPrimary)
            drawBrow(rightCenter, baseRadiusX, -baseRadiusY * 0.9f, angleDeg = -22f, color = accentPrimary)
        }

        PixelEmotion.ANNOYED -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX, baseRadiusY * 0.56f * openScaleY, accentPrimary, accentSecondary, lidTopFraction = 0.45f)
            drawDigitalOrbEye(rightCenter, baseRadiusX, baseRadiusY * 0.56f * openScaleY, accentPrimary, accentSecondary, lidTopFraction = 0.45f)
            drawBrow(leftCenter, baseRadiusX, -baseRadiusY * 0.65f, angleDeg = 4f, color = accentPrimary)
            drawBrow(rightCenter, baseRadiusX, -baseRadiusY * 0.65f, angleDeg = -4f, color = accentPrimary)
        }

        PixelEmotion.SAD -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX, baseRadiusY * 0.92f * openScaleY, accentPrimary, accentSecondary, pupilScale = 1.05f)
            drawDigitalOrbEye(rightCenter, baseRadiusX, baseRadiusY * 0.92f * openScaleY, accentPrimary, accentSecondary, pupilScale = 1.05f)
            drawBrow(leftCenter, baseRadiusX, -baseRadiusY * 1.15f, angleDeg = -18f, color = accentPrimary)
            drawBrow(rightCenter, baseRadiusX, -baseRadiusY * 1.15f, angleDeg = 18f, color = accentPrimary)
        }

        PixelEmotion.SURPRISED -> {
            val wide = 1.18f
            drawDigitalOrbEye(leftCenter, baseRadiusX * wide, baseRadiusY * wide * openScaleY, accentPrimary, accentSecondary, pupilScale = 0.65f)
            drawDigitalOrbEye(rightCenter, baseRadiusX * wide, baseRadiusY * wide * openScaleY, accentPrimary, accentSecondary, pupilScale = 0.65f)
            drawBrow(leftCenter, baseRadiusX, -baseRadiusY * 1.45f, angleDeg = -8f, color = accentPrimary)
            drawBrow(rightCenter, baseRadiusX, -baseRadiusY * 1.45f, angleDeg = 8f, color = accentPrimary)
        }

        PixelEmotion.EXCITED -> {
            val scale = 1.12f + pulseCycle * 0.06f
            drawDigitalOrbEye(leftCenter, baseRadiusX * scale, baseRadiusY * scale * openScaleY, accentPrimary, accentSecondary, starSparkle = true)
            drawDigitalOrbEye(rightCenter, baseRadiusX * scale, baseRadiusY * scale * openScaleY, accentPrimary, accentSecondary, starSparkle = true)
        }

        PixelEmotion.CONFUSED -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX * 0.88f, baseRadiusY * 0.72f * openScaleY, accentPrimary, accentSecondary)
            drawDigitalOrbEye(rightCenter, baseRadiusX * 1.1f, baseRadiusY * 1.08f * openScaleY, accentPrimary, accentSecondary)
            drawBrow(leftCenter, baseRadiusX, -baseRadiusY * 1.0f, angleDeg = 10f, color = accentPrimary)
            drawBrow(rightCenter, baseRadiusX, -baseRadiusY * 1.35f, angleDeg = -14f, color = accentPrimary)
        }

        PixelEmotion.CURIOUS -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX * 1.06f, baseRadiusY * 1.06f * openScaleY, accentPrimary, accentSecondary)
            drawDigitalOrbEye(rightCenter, baseRadiusX * 0.96f, baseRadiusY * 0.96f * openScaleY, accentPrimary, accentSecondary)
            drawBrow(leftCenter, baseRadiusX, -baseRadiusY * 1.25f, angleDeg = -10f, color = accentPrimary)
        }

        PixelEmotion.THINKING -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX * 0.95f, baseRadiusY * 0.76f * openScaleY, accentPrimary, accentSecondary)
            drawDigitalOrbEye(rightCenter, baseRadiusX * 0.95f, baseRadiusY * 0.76f * openScaleY, accentPrimary, accentSecondary)
        }

        PixelEmotion.EMBARRASSED -> {
            drawDigitalOrbEye(leftCenter, baseRadiusX * 0.95f, baseRadiusY * 0.85f * openScaleY, accentPrimary, accentSecondary, pupilScale = 0.85f)
            drawDigitalOrbEye(rightCenter, baseRadiusX * 0.95f, baseRadiusY * 0.85f * openScaleY, accentPrimary, accentSecondary, pupilScale = 0.85f)
            drawBrow(leftCenter, baseRadiusX, -baseRadiusY * 1.05f, angleDeg = -12f, color = accentPrimary)
            drawBrow(rightCenter, baseRadiusX, -baseRadiusY * 1.05f, angleDeg = 12f, color = accentPrimary)
        }

        PixelEmotion.LISTENING, PixelEmotion.SPEAKING -> {
            val boost = 1.05f + pulseCycle * 0.04f
            drawDigitalOrbEye(leftCenter, baseRadiusX * boost, baseRadiusY * boost * openScaleY, accentPrimary, accentSecondary)
            drawDigitalOrbEye(rightCenter, baseRadiusX * boost, baseRadiusY * boost * openScaleY, accentPrimary, accentSecondary)
        }
    }
}

private fun DrawScope.drawDigitalOrbEye(
    center: Offset,
    rx: Float,
    ry: Float,
    accentPrimary: Color,
    accentSecondary: Color,
    pupilScale: Float = 1f,
    lidTopFraction: Float = 0f,
    starSparkle: Boolean = false
) {
    val topLeft = Offset(center.x - rx, center.y - ry)
    val eyeSize = Size(rx * 2f, ry * 2f)

    // Outer luminous digital iris
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(accentPrimary, accentSecondary),
            startY = topLeft.y,
            endY = topLeft.y + eyeSize.height
        ),
        topLeft = topLeft,
        size = eyeSize,
        cornerRadius = CornerRadius(rx, rx)
    )

    // Inner dark pupil depth
    val pRx = rx * 0.44f * pupilScale
    val pRy = ry * 0.44f * pupilScale
    drawOval(
        color = Color(0xFF060914),
        topLeft = Offset(center.x - pRx, center.y - pRy),
        size = Size(pRx * 2f, pRy * 2f)
    )

    // Specular catchlights for expressive living look
    val catchR = min(rx, ry) * (if (starSparkle) 0.28f else 0.22f)
    drawCircle(
        color = Color.White.copy(alpha = 0.92f),
        radius = catchR,
        center = Offset(center.x - rx * 0.34f, center.y - ry * 0.34f)
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.65f),
        radius = catchR * 0.5f,
        center = Offset(center.x + rx * 0.26f, center.y + ry * 0.26f)
    )

    if (starSparkle) {
        val sr = catchR * 1.4f
        drawLine(Color.White, Offset(center.x - rx * 0.34f - sr, center.y - ry * 0.34f), Offset(center.x - rx * 0.34f + sr, center.y - ry * 0.34f), strokeWidth = 2.5f)
        drawLine(Color.White, Offset(center.x - rx * 0.34f, center.y - ry * 0.34f - sr), Offset(center.x - rx * 0.34f, center.y - ry * 0.34f + sr), strokeWidth = 2.5f)
    }

    // Optional droopy upper eyelid mask
    if (lidTopFraction > 0f) {
        drawRect(
            color = Color(0xFF080C18),
            topLeft = Offset(topLeft.x - 4f, topLeft.y - 4f),
            size = Size(eyeSize.width + 8f, eyeSize.height * lidTopFraction)
        )
    }
}

private fun DrawScope.drawHappyArchEye(center: Offset, rx: Float, ry: Float, color: Color) {
    val path = Path().apply {
        moveTo(center.x - rx, center.y + ry * 0.18f)
        quadraticTo(center.x, center.y - ry * 0.85f, center.x + rx, center.y + ry * 0.18f)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = rx * 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawClosedBlinkEye(center: Offset, rx: Float, color: Color) {
    drawLine(
        color = color,
        start = Offset(center.x - rx, center.y),
        end = Offset(center.x + rx, center.y),
        strokeWidth = rx * 0.22f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawBrow(
    eyeCenter: Offset,
    rx: Float,
    offsetY: Float,
    angleDeg: Float,
    color: Color
) {
    val browCenter = Offset(eyeCenter.x, eyeCenter.y + offsetY)
    rotate(degrees = angleDeg, pivot = browCenter) {
        drawLine(
            color = color,
            start = Offset(browCenter.x - rx * 0.95f, browCenter.y),
            end = Offset(browCenter.x + rx * 0.95f, browCenter.y),
            strokeWidth = rx * 0.18f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawPixelMouth(
    center: Offset,
    visorSize: Size,
    emotion: PixelEmotion,
    mouthAmp: Float,
    accentPrimary: Color
) {
    val w = visorSize.width * 0.16f
    val strokeW = visorSize.width * 0.015f

    // Active speaking waveform / rounded mouth driven by real-time audio amplitude
    if (mouthAmp > 0.04f) {
        val openH = visorSize.height * (0.04f + mouthAmp * 0.13f)
        val openW = w * (0.75f + mouthAmp * 0.3f)
        drawRoundRect(
            color = accentPrimary,
            topLeft = Offset(center.x - openW / 2f, center.y - openH / 2f),
            size = Size(openW, openH),
            cornerRadius = CornerRadius(openH / 2f, openH / 2f)
        )
        drawRoundRect(
            color = Color(0xFF0A1024),
            topLeft = Offset(center.x - openW * 0.34f, center.y - openH * 0.25f),
            size = Size(openW * 0.68f, openH * 0.5f),
            cornerRadius = CornerRadius(openH / 4f, openH / 4f)
        )
        return
    }

    when (emotion) {
        PixelEmotion.HAPPY, PixelEmotion.EXCITED -> {
            val path = Path().apply {
                moveTo(center.x - w * 0.65f, center.y - w * 0.08f)
                quadraticTo(center.x, center.y + w * 0.42f, center.x + w * 0.65f, center.y - w * 0.08f)
            }
            drawPath(path, accentPrimary, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        }

        PixelEmotion.PLAYFUL -> {
            // Cute ':3' cat-style playful smile
            val path = Path().apply {
                moveTo(center.x - w * 0.55f, center.y)
                quadraticTo(center.x - w * 0.27f, center.y + w * 0.28f, center.x, center.y)
                quadraticTo(center.x + w * 0.27f, center.y + w * 0.28f, center.x + w * 0.55f, center.y)
            }
            drawPath(path, accentPrimary, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        }

        PixelEmotion.SAD -> {
            val path = Path().apply {
                moveTo(center.x - w * 0.5f, center.y + w * 0.2f)
                quadraticTo(center.x, center.y - w * 0.18f, center.x + w * 0.5f, center.y + w * 0.2f)
            }
            drawPath(path, accentPrimary, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        }

        PixelEmotion.ANGRY -> {
            val path = Path().apply {
                moveTo(center.x - w * 0.65f, center.y + w * 0.12f)
                lineTo(center.x - w * 0.25f, center.y - w * 0.12f)
                lineTo(center.x, center.y + w * 0.12f)
                lineTo(center.x + w * 0.25f, center.y - w * 0.12f)
                lineTo(center.x + w * 0.65f, center.y + w * 0.12f)
            }
            drawPath(path, accentPrimary, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        PixelEmotion.SURPRISED, PixelEmotion.CURIOUS -> {
            val r = w * if (emotion == PixelEmotion.SURPRISED) 0.26f else 0.17f
            drawCircle(
                color = accentPrimary,
                radius = r,
                center = center,
                style = Stroke(width = strokeW)
            )
        }

        PixelEmotion.SLEEPY -> {
            drawOval(
                color = accentPrimary.copy(alpha = 0.75f),
                topLeft = Offset(center.x - w * 0.2f, center.y - w * 0.12f),
                size = Size(w * 0.4f, w * 0.24f),
                style = Stroke(width = strokeW * 0.85f)
            )
        }

        PixelEmotion.CONFUSED, PixelEmotion.EMBARRASSED -> {
            val path = Path().apply {
                moveTo(center.x - w * 0.5f, center.y)
                cubicTo(
                    center.x - w * 0.18f, center.y - w * 0.18f,
                    center.x + w * 0.18f, center.y + w * 0.18f,
                    center.x + w * 0.5f, center.y
                )
            }
            drawPath(path, accentPrimary, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        }

        PixelEmotion.ANNOYED, PixelEmotion.THINKING, PixelEmotion.LISTENING, PixelEmotion.SPEAKING -> {
            drawLine(
                color = accentPrimary,
                start = Offset(center.x - w * 0.45f, center.y),
                end = Offset(center.x + w * 0.45f, center.y),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawEmotionOverlays(
    visorOrigin: Offset,
    visorSize: Size,
    headOrigin: Offset,
    headWidth: Float,
    emotion: PixelEmotion,
    pulseCycle: Float,
    floatCycle: Float,
    accentPrimary: Color,
    accentSecondary: Color
) {
    when (emotion) {
        PixelEmotion.THINKING -> {
            val dotY = headOrigin.y - visorSize.height * 0.16f
            val baseX = headOrigin.x + headWidth * 0.78f
            for (i in 0..2) {
                val offset = sin(floatCycle * 2f + i * 0.9f) * visorSize.height * 0.03f
                drawCircle(
                    color = if (i % 2 == 0) accentPrimary else accentSecondary,
                    radius = visorSize.width * (0.015f + i * 0.005f),
                    center = Offset(baseX + i * visorSize.width * 0.055f, dotY + offset)
                )
            }
        }

        PixelEmotion.EXCITED -> {
            val s1 = Offset(visorOrigin.x + visorSize.width * 0.13f, visorOrigin.y + visorSize.height * 0.22f)
            val s2 = Offset(visorOrigin.x + visorSize.width * 0.87f, visorOrigin.y + visorSize.height * 0.26f)
            val r = visorSize.width * (0.024f + pulseCycle * 0.01f)
            drawSparkle(s1, r, accentPrimary)
            drawSparkle(s2, r * 0.85f, accentSecondary)
        }

        PixelEmotion.SLEEPY -> {
            val drift = pulseCycle * visorSize.height * 0.08f
            val zPos = Offset(headOrigin.x + headWidth * 0.85f, headOrigin.y + visorSize.height * 0.05f - drift)
            val zSize = visorSize.width * 0.05f
            val path = Path().apply {
                moveTo(zPos.x, zPos.y)
                lineTo(zPos.x + zSize, zPos.y)
                lineTo(zPos.x, zPos.y + zSize)
                lineTo(zPos.x + zSize, zPos.y + zSize)
            }
            drawPath(
                path = path,
                color = accentPrimary.copy(alpha = 0.85f - pulseCycle * 0.35f),
                style = Stroke(width = zSize * 0.22f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        PixelEmotion.ANGRY -> {
            val gx = visorOrigin.x + visorSize.width * 0.84f
            val gy = visorOrigin.y + visorSize.height * 0.18f
            val s = visorSize.width * 0.025f
            val stroke = Stroke(width = s * 0.35f, cap = StrokeCap.Round)
            val p = Path().apply {
                moveTo(gx - s, gy - s * 0.3f); quadraticTo(gx - s * 0.2f, gy - s * 0.2f, gx - s * 0.3f, gy - s)
                moveTo(gx + s, gy - s * 0.3f); quadraticTo(gx + s * 0.2f, gy - s * 0.2f, gx + s * 0.3f, gy - s)
                moveTo(gx - s, gy + s * 0.3f); quadraticTo(gx - s * 0.2f, gy + s * 0.2f, gx - s * 0.3f, gy + s)
                moveTo(gx + s, gy + s * 0.3f); quadraticTo(gx + s * 0.2f, gy + s * 0.2f, gx + s * 0.3f, gy + s)
            }
            drawPath(p, Color(0xFFFB7185), style = stroke)
        }

        else -> Unit
    }
}

private fun DrawScope.drawSparkle(center: Offset, radius: Float, color: Color) {
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius * 0.32f, center.y - radius * 0.32f)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + radius * 0.32f, center.y + radius * 0.32f)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius * 0.32f, center.y + radius * 0.32f)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - radius * 0.32f, center.y - radius * 0.32f)
        close()
    }
    drawPath(path, color)
}
