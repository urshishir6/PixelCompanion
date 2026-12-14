package com.pixel.companion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Pixel's face, in the style of the EMO desk robot: a black screen with two glowing squircle eyes and (by default)
 * no mouth. Everything is drawn with Canvas paths, no bitmaps.
 *
 * What makes it feel alive:
 *  - every expression parameter is driven by a damped SPRING, so changes overshoot and settle like jelly;
 *  - blinks and quick glances SQUASH & STRETCH the eyes (width grows as height shrinks);
 *  - the far eye narrows slightly when looking sideways (cheap fake 3D);
 *  - happy = "^ ^" arc eyes, love = beating hearts, dizzy = spinning spirals, sleepy = thin lines;
 *  - idle behaviours while resting: glances, a slow sweep, a little hop, a squint, slow and double blinks;
 *  - when speaking (no mouth), the eyes pulse and bob with the voice.
 */
class PixelFaceView(ctx: Context) : View(ctx) {
    enum class Region { HEAD, EYES, MOUTH, OTHER }
    interface Listener { fun onFaceTouch(region: Region); fun onTwoFingerHold() }

    var state: FaceState? = null
    var palette: Palette = Themes.resolve("dark")
    var intensity = 1f
    var batterySaver = false
    var showMouth = false
    var listener: Listener? = null

    private val cur = Face()
    private val vel = FloatArray(Face.N)
    private var tgt: Face = Faces.of(Emotion.NEUTRAL)
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var lastT = 0L

    // gaze (spring)
    private var gX = 0f; private var gXv = 0f; private var gY = 0f; private var gYv = 0f
    private var wanderX = 0f; private var wanderY = 0f; private var nextWander = 0L
    private var sacX = 0f; private var sacY = 0f; private var nextSaccade = 0L
    private var touching = false; private var touchX = 0f; private var touchY = 0f; private var touchUntil = 0L

    // blink & idle
    private var blinkStart = -1000L; private var blinkDur = 150f; private var nextBlink = 0L
    private enum class Idle { NONE, SWEEP, HOP, SQUINT }
    private var idle = Idle.NONE; private var idleStart = 0L; private var nextIdle = 0L
    private var hopY = 0f; private var hopV = 0f
    private var squint = 0f
    private var sweepX = 0f

    private var asleepNow = false; private var talkingNow = false; private var talkEnv = 0f

    // geometry of the last frame, used for hit-testing
    private var fcx = 0f; private var fcy = 0f; private var gew = 1f; private var geh = 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val eyePath = Path(); private val cut = Path(); private val mouth = Path(); private val star = Path(); private val shape = Path()
    private val rect = RectF()

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            step(); invalidate()
            handler.postDelayed(this, interval())
        }
    }

    private fun interval(): Long = when { asleepNow -> 110L; batterySaver -> 66L; else -> 33L }

    fun start() { if (running) return; running = true; lastT = SystemClock.uptimeMillis(); handler.post(tick) }
    fun stop() { running = false; handler.removeCallbacks(tick) }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }

    // ------------------------------------------------------------------ animation state
    private fun step() {
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastT) / 1000f).coerceIn(0.001f, 0.1f); lastT = now
        val st = state
        asleepNow = st?.asleep == true
        talkingNow = st?.talking == true
        val emo = st?.emotion ?: Emotion.NEUTRAL
        tgt = if (asleepNow) Faces.sleeping else Faces.of(emo)
        val resting = !asleepNow && emo == Emotion.NEUTRAL && !touching

        // ---- idle behaviours (only while resting; never change the emotion itself)
        if (!resting) { idle = Idle.NONE; squint = 0f }
        else if (idle == Idle.NONE && now >= nextIdle) {
            if (nextIdle != 0L) {
                idle = when ((Math.random() * 4).toInt()) { 0 -> Idle.SWEEP; 1 -> Idle.HOP; 2 -> Idle.SQUINT
                    else -> { blinkDur = 460f; blinkStart = now; Idle.NONE } }
                idleStart = now
                if (idle == Idle.HOP) hopV = -height * 3.4f
            }
            nextIdle = now + (6500 + Math.random() * 9000).toLong()
        }
        val ip = (now - idleStart)
        sweepX = 0f
        when (idle) {
            Idle.SWEEP -> if (ip > 2000) idle = Idle.NONE else sweepX = sin(ip / 2000f * 2f * PI.toFloat()) * 0.95f
            Idle.SQUINT -> if (ip > 850) { idle = Idle.NONE; squint = 0f } else squint = 0.3f * sin(ip / 850f * PI.toFloat())
            Idle.HOP -> if (ip > 900) idle = Idle.NONE
            Idle.NONE -> {}
        }

        // ---- springs (sub-stepped so the physics stays stable on slow frames)
        val n = max(1, ceil(dt / 0.016f).toInt()); val h = dt / n
        for (s in 0 until n) {
            for (i in 0 until Face.N) {
                val a = SPRING_K * (tgt.v[i] - cur.v[i]) - SPRING_D * vel[i]
                vel[i] += a * h; cur.v[i] += vel[i] * h
            }
            val a2 = -420f * hopY - 18f * hopV
            hopV += a2 * h; hopY += hopV * h
        }
        cur.color = Face.mix(cur.color, tgt.color, 1f - exp(-dt * 8f))
        clampFace()

        // ---- gaze
        if (touching && now > touchUntil) touching = false
        if (now > nextWander) {
            wanderX = (Math.random().toFloat() - 0.5f) * 1.2f
            wanderY = (Math.random().toFloat() - 0.5f) * 0.55f
            nextWander = now + (2200 + Math.random() * 3800).toLong()
        }
        if (now > nextSaccade) {                              // tiny, quick eye darts make it feel alive
            sacX = (Math.random().toFloat() - 0.5f) * 0.14f; sacY = (Math.random().toFloat() - 0.5f) * 0.09f
            nextSaccade = now + (350 + Math.random() * 1100).toLong()
        }
        var tx = 0f; var ty = 0f
        if (touching) { tx = touchX; ty = touchY }
        else if (!asleepNow) { tx = (wanderX * intensity + sacX); ty = (wanderY * intensity + sacY); if (idle == Idle.SWEEP) { tx = sweepX; ty = 0f } }
        for (s in 0 until n) {
            gXv += (140f * (tx - gX) - 13f * gXv) * h; gX += gXv * h
            gYv += (140f * (ty - gY) - 13f * gYv) * h; gY += gYv * h
        }

        // ---- blinking
        if (!asleepNow && now >= nextBlink) {
            blinkStart = now; blinkDur = 150f
            nextBlink = now + if (Math.random() < 0.14) 360L else (2600 + Math.random() * 4400).toLong()
        }
        // ---- talking pulse
        val target = if (talkingNow) (abs(sin(now * 0.013)) * (0.55 + 0.45 * sin(now * 0.0047))).toFloat() else 0f
        talkEnv += (target - talkEnv) * (1f - exp(-dt * 18f))
    }

    private fun clampFace() {
        val v = cur.v
        v[0] = v[0].coerceIn(0.2f, 1.7f); v[1] = v[1].coerceIn(0.2f, 1.7f)
        v[2] = v[2].coerceIn(0f, 1f); v[3] = v[3].coerceIn(-1f, 1f)
        v[7] = v[7].coerceIn(0.3f, 1.6f); v[8] = v[8].coerceIn(0.3f, 1.6f)
        v[10] = v[10].coerceIn(-1f, 1f); v[12] = v[12].coerceIn(0.1f, 1f)
        for (i in intArrayOf(4, 9, 11, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26)) v[i] = v[i].coerceIn(0f, 1f)
    }

    private fun blinkAmount(now: Long): Float {
        val p = (now - blinkStart) / blinkDur
        return if (p in 0f..1f) 1f - abs(2f * p - 1f) else 0f
    }

    // ------------------------------------------------------------------ drawing
    private fun alpha(color: Int, a: Float) = (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(palette.bg)
        val f = cur
        val ew = min(w * 0.19f, h * 0.30f); val eh = ew * 1.22f
        val now = SystemClock.uptimeMillis()
        val col = palette.tint(f.color)
        val inten = intensity
        val floatY = (sin(now * 0.0017) * h * 0.010 * inten).toFloat()
        val breathe = 1f + (sin(now * 0.0022) * 0.010 * inten).toFloat()
        val bounce = abs(sin(now * 0.009)).toFloat() * h * 0.03f * f.bounce * inten
        val tremble = sin(now * 0.085).toFloat() * ew * 0.035f * f.tremble
        val bob = -talkEnv * ew * 0.05f
        fcx = w / 2f; fcy = h * 0.46f; gew = ew; geh = eh
        val blink = blinkAmount(now)

        c.save()
        c.translate(fcx + tremble, fcy + floatY - bounce + hopY + bob)
        c.scale(breathe, breathe)
        if (f.ring > 0.02f) drawRing(c, ew, eh, col, f.ring, state?.level ?: 0f, now)
        drawEye(c, true, ew, eh, col, blink, now)
        drawEye(c, false, ew, eh, col, blink, now)
        if (showMouth) drawMouth(c, ew, eh, col, now)
        drawExtras(c, ew, eh, col, now)
        c.restore()
    }

    private fun drawRing(c: Canvas, ew: Float, eh: Float, col: Int, amt: Float, level: Float, now: Long) {
        val r = eh * 1.45f + level * ew * 0.35f
        line.strokeWidth = ew * 0.05f
        line.color = alpha(palette.accent, 0.55f * amt); c.drawCircle(0f, eh * 0.05f, r, line)
        val pulse = ((now % 1400) / 1400f)
        line.color = alpha(col, (1f - pulse) * 0.35f * amt); c.drawCircle(0f, eh * 0.05f, r + pulse * ew * 0.6f, line)
    }

    private fun drawEye(c: Canvas, left: Boolean, ew: Float, eh: Float, col: Int, blink: Float, now: Long) {
        val f = cur
        val sc = if (left) f.scaleL else f.scaleR
        val side = if (left) -1f else 1f
        val gxEff = (gX + f.gx).coerceIn(-1.3f, 1.3f)
        val speed = min(0.14f, abs(gXv) * 0.035f + abs(gYv) * 0.02f)        // glance => stretch
        var wE = ew * f.eyeW * sc
        val hFull = eh * f.eyeH * sc * (1f + 0.09f * talkEnv)
        val close = max(blink, if (left) 0f else f.winkR)
        wE *= 1f + 0.24f * close + speed                                      // squash & stretch
        wE *= 1f + side * 0.10f * gxEff                                       // far eye narrows (fake perspective)
        val hE = max(hFull * (1f - 0.92f * close) * (1f - 0.7f * speed), ew * 0.11f)
        val ex = side * ew * 1.12f + (gX + f.gx) * ew * 0.34f
        val ey = (gY + f.gy) * eh * 0.17f

        val arcA = f.arc.coerceIn(0f, 1f); val heartA = f.heart.coerceIn(0f, 1f); val spiralA = f.spiral.coerceIn(0f, 1f)
        val solidA = (1f - max(arcA, max(heartA, spiralA))).coerceIn(0f, 1f)

        if (solidA > 0.02f) {
            rect.set(ex - wE / 2, ey - hE / 2, ex + wE / 2, ey + hE / 2)
            val rad = min(wE * 0.42f, hE / 2f)
            eyePath.reset(); eyePath.addRoundRect(rect, rad, rad, Path.Direction.CW)
            val lid = (f.lidTop + squint).coerceIn(0f, 1f)
            if (lid > 0.004f || abs(f.slant) > 0.004f) {          // slanted lid polygon removed from the eye top
                val inner = (lid + f.slant).coerceIn(0f, 1f) * hE
                val outer = (lid - f.slant).coerceIn(0f, 1f) * hE
                val xi = if (left) rect.right else rect.left
                val xo = if (left) rect.left else rect.right
                val pad = ew * 0.3f; val padI = if (left) pad else -pad
                cut.reset()
                cut.moveTo(xo - padI, rect.top - pad); cut.lineTo(xi + padI, rect.top - pad)
                cut.lineTo(xi + padI, rect.top + inner); cut.lineTo(xo - padI, rect.top + outer); cut.close()
                eyePath.op(cut, Path.Op.DIFFERENCE)
            }
            glow.color = alpha(col, 0.09f * solidA); glow.strokeWidth = ew * 0.34f; c.drawPath(eyePath, glow)
            glow.color = alpha(col, 0.15f * solidA); glow.strokeWidth = ew * 0.19f; c.drawPath(eyePath, glow)
            glow.color = alpha(col, 0.28f * solidA); glow.strokeWidth = ew * 0.08f; c.drawPath(eyePath, glow)
            fill.color = alpha(col, solidA); c.drawPath(eyePath, fill)
            if (close < 0.5f) {                                    // glint
                c.save(); c.clipPath(eyePath)
                fill.color = alpha(0xFFFFFFFF.toInt(), 0.7f * solidA)
                val gx = rect.left + wE * 0.18f + gX * wE * 0.05f; val gy = rect.top + hE * 0.12f + gY * hE * 0.03f
                c.drawRoundRect(gx, gy, gx + wE * 0.26f, gy + hE * 0.14f, wE * 0.07f, wE * 0.07f, fill)
                c.drawCircle(gx + wE * 0.38f, gy + hE * 0.20f, wE * 0.04f, fill)
                c.restore()
            }
        }
        if (arcA > 0.02f) drawArcEye(c, ex, ey, wE, hFull, col, arcA)
        if (heartA > 0.02f) drawHeart(c, ex, ey, wE, hFull, col, heartA, now)
        if (spiralA > 0.02f) drawSpiral(c, ex, ey, wE, col, spiralA, now, left)
    }

    /** EMO-style happy eye: a thick "^" arc. */
    private fun drawArcEye(c: Canvas, ex: Float, ey: Float, wE: Float, hFull: Float, col: Int, a: Float) {
        val w2 = wE * 0.6f
        shape.reset()
        shape.moveTo(ex - w2, ey + hFull * 0.16f); shape.quadTo(ex, ey - hFull * 0.66f, ex + w2, ey + hFull * 0.16f)
        glow.color = alpha(col, 0.10f * a); glow.strokeWidth = wE * 0.62f; c.drawPath(shape, glow)
        glow.color = alpha(col, 0.18f * a); glow.strokeWidth = wE * 0.45f; c.drawPath(shape, glow)
        line.color = alpha(col, a); line.strokeWidth = wE * 0.27f; c.drawPath(shape, line)
    }

    private fun drawHeart(c: Canvas, ex: Float, ey: Float, wE: Float, hFull: Float, col: Int, a: Float, now: Long) {
        val beat = 1f + 0.09f * sin(now * 0.013).toFloat() + 0.04f * sin(now * 0.026).toFloat()
        val s = min(wE, hFull) * 0.62f * beat
        shape.reset()
        shape.moveTo(ex, ey + s * 0.62f)
        shape.cubicTo(ex - s * 1.15f, ey - s * 0.05f, ex - s * 0.62f, ey - s * 0.85f, ex, ey - s * 0.28f)
        shape.cubicTo(ex + s * 0.62f, ey - s * 0.85f, ex + s * 1.15f, ey - s * 0.05f, ex, ey + s * 0.62f)
        shape.close()
        glow.color = alpha(col, 0.2f * a); glow.strokeWidth = s * 0.5f; c.drawPath(shape, glow)
        fill.color = alpha(col, a); c.drawPath(shape, fill)
    }

    private fun drawSpiral(c: Canvas, ex: Float, ey: Float, wE: Float, col: Int, a: Float, now: Long, left: Boolean) {
        val r = wE * 0.5f; val rot = now * 0.007f * (if (left) 1f else -1f)
        shape.reset()
        val steps = 64
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val ang = t * 4.2f * PI.toFloat() + rot
            val rr = t * r
            val x = ex + cos(ang) * rr; val y = ey + sin(ang) * rr
            if (i == 0) shape.moveTo(x, y) else shape.lineTo(x, y)
        }
        glow.color = alpha(col, 0.18f * a); glow.strokeWidth = wE * 0.24f; c.drawPath(shape, glow)
        line.color = alpha(col, a); line.strokeWidth = wE * 0.09f; c.drawPath(shape, line)
    }

    private fun drawMouth(c: Canvas, ew: Float, eh: Float, col: Int, now: Long) {
        val f = cur
        var open = f.mouthOpen
        if (talkingNow) open = max(open, (0.12f + 0.55f * talkEnv))
        val y = eh * 0.5f + ew * 0.62f
        val hw = ew * (0.15f + f.mouthW * 1.0f)
        val k = f.mouthCurve * ew * 0.28f
        val cornerY = y - k * 0.5f
        mouth.reset()
        if (open < 0.04f) {
            mouth.moveTo(-hw, cornerY); mouth.quadTo(0f, y + k * 0.9f, hw, cornerY)
            line.color = col; line.strokeWidth = ew * 0.075f; c.drawPath(mouth, line)
        } else {
            val depth = open * ew * 0.75f
            mouth.moveTo(-hw, cornerY); mouth.quadTo(0f, cornerY + k * 0.3f, hw, cornerY)
            mouth.quadTo(0f, cornerY + depth * 2f + max(k, 0f), -hw, cornerY); mouth.close()
            fill.color = alpha(col, 0.92f); c.drawPath(mouth, fill)
        }
    }

    private fun drawStar(c: Canvas, x: Float, y: Float, r: Float) {
        star.reset()
        star.moveTo(x, y - r); star.quadTo(x, y, x + r, y); star.quadTo(x, y, x, y + r)
        star.quadTo(x, y, x - r, y); star.quadTo(x, y, x, y - r); star.close()
        c.drawPath(star, fill)
    }

    private fun drawExtras(c: Canvas, ew: Float, eh: Float, col: Int, now: Long) {
        val f = cur
        if (f.blush > 0.02f) {
            fill.color = alpha(0xFFFF6FA8.toInt(), 0.34f * f.blush)
            for (s in intArrayOf(-1, 1)) c.drawOval(s * ew * 1.12f - ew * 0.38f, eh * 0.56f, s * ew * 1.12f + ew * 0.38f, eh * 0.56f + ew * 0.22f, fill)
        }
        if (f.tear > 0.02f) {
            val p = (now % 1900) / 1900f
            fill.color = alpha(0xFF8FD8FF.toInt(), 0.9f * f.tear * (1f - p * 0.6f))
            c.drawCircle(-ew * 1.12f - ew * 0.25f, eh * 0.45f + p * ew * 1.2f, ew * 0.075f, fill)
        }
        if (f.sparkle > 0.02f) {
            fill.color = alpha(0xFFFFF2A8.toInt(), f.sparkle)
            val s = 0.6f + 0.4f * sin(now * 0.008).toFloat()
            drawStar(c, -ew * 2.25f, -eh * 0.55f, ew * 0.2f * s); drawStar(c, ew * 2.3f, -eh * 0.3f, ew * 0.16f * (1.2f - s * 0.5f))
            drawStar(c, ew * 2.0f, eh * 0.5f, ew * 0.12f * s); drawStar(c, -ew * 2.1f, eh * 0.4f, ew * 0.13f * (1.2f - s * 0.5f))
        }
        if (f.zzz > 0.02f) {
            text.color = alpha(palette.accent, 0.9f * f.zzz)
            for (i in 0..2) {
                val p = ((now / 2200f) + i / 3f) % 1f
                text.textSize = ew * (0.22f + 0.1f * i)
                text.alpha = (sin(p * PI).toFloat() * 255 * f.zzz).toInt().coerceIn(0, 255)
                c.drawText("z", ew * 2.0f + p * ew * 0.5f, -eh * 0.25f - p * eh * 0.9f, text)
            }
        }
        if (f.sweat > 0.02f) {
            fill.color = alpha(0xFF8FD8FF.toInt(), 0.9f * f.sweat)
            val wob = sin(now * 0.004).toFloat() * ew * 0.03f
            c.drawCircle(-ew * 2.1f + wob, -eh * 0.35f, ew * 0.08f, fill); c.drawCircle(-ew * 2.1f + wob, -eh * 0.35f - ew * 0.14f, ew * 0.04f, fill)
        }
        if (f.qmark > 0.02f) {
            text.color = alpha(col, f.qmark); text.alpha = (f.qmark * 255).toInt(); text.textSize = ew * 0.95f
            c.save(); c.rotate(sin(now * 0.004).toFloat() * 8f, ew * 2.1f, -eh * 0.55f)
            c.drawText("?", ew * 2.1f, -eh * 0.45f, text); c.restore()
        }
        if (f.vein > 0.02f) {
            line.color = alpha(0xFFFF4D5E.toInt(), f.vein); line.strokeWidth = ew * 0.05f
            val p = 1f + 0.12f * sin(now * 0.02).toFloat()
            val x = ew * 2.1f; val y = -eh * 0.62f; val r = ew * 0.16f * p
            c.drawLine(x - r, y - r * 0.3f, x + r * 0.2f, y - r * 0.3f, line); c.drawLine(x - r * 0.3f, y - r, x - r * 0.3f, y + r * 0.2f, line)
            c.drawLine(x + r * 0.3f, y + r * 0.3f, x + r, y + r * 0.3f, line); c.drawLine(x + r * 0.3f, y + r * 0.3f, x + r * 0.3f, y + r, line)
        }
        if (f.dots > 0.02f) {
            for (i in 0..2) {
                val on = ((now / 380) % 4).toInt() > i
                fill.color = alpha(col, f.dots * (if (on) 1f else 0.25f))
                c.drawCircle(ew * 1.8f + i * ew * 0.3f, -eh * 0.72f, ew * 0.07f, fill)
            }
        }
    }

    // ------------------------------------------------------------------ touch
    private val twoFinger = Runnable { listener?.onTwoFingerHold() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                touching = true; touchUntil = SystemClock.uptimeMillis() + 1500
                touchX = ((e.x - fcx) / (width * 0.3f)).coerceIn(-1f, 1f)
                touchY = ((e.y - fcy) / (height * 0.3f)).coerceIn(-1f, 1f)
                if (e.actionMasked == MotionEvent.ACTION_DOWN) listener?.onFaceTouch(regionAt(e.x, e.y))
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) handler.postDelayed(twoFinger, 800)
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(twoFinger)
        }
        return true
    }

    private fun regionAt(x: Float, y: Float): Region {
        val dx = abs(x - fcx); val dy = y - fcy
        return when {
            dy < -geh * 0.62f && dx < gew * 2.6f -> Region.HEAD
            dy in (-geh * 0.62f)..(geh * 0.62f) && dx < gew * 1.9f -> Region.EYES
            dy > geh * 0.62f && dy < geh * 0.62f + gew * 1.4f && dx < gew * 1.5f -> Region.MOUTH
            else -> Region.OTHER
        }
    }

    companion object {
        private const val SPRING_K = 200f
        private const val SPRING_D = 14f
    }
}
