package com.friday.ai

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The glowing 3D particle orb. mode: 0 = listening, 1 = thinking, 2 = speaking, 3 = idle */
class OrbView(ctx: Context) : View(ctx) {
    var level = 0f
    var mode = 3
    private var smooth = 0f
    private var t = 0f
    private val n = 1500
    private val pts = FloatArray(n * 3)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = ctx.resources.displayMetrics.density

    init {
        // Even points on a sphere (Fibonacci lattice)
        val golden = Math.PI * (3 - sqrt(5.0))
        for (i in 0 until n) {
            val y = 1 - (i / (n - 1f)) * 2
            val r = sqrt(1 - y * y)
            val th = golden * i
            pts[i * 3] = (cos(th) * r).toFloat()
            pts[i * 3 + 1] = y
            pts[i * 3 + 2] = (sin(th) * r).toFloat()
        }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        t += 0.016f
        val target = when (mode) {
            0 -> level
            1 -> 0.25f + 0.1f * sin(t * 3)
            2 -> 0.35f + 0.25f * kotlin.math.abs(sin(t * 7))
            else -> 0.05f
        }
        smooth += (target - smooth) * 0.12f
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.32f

        glow.shader = RadialGradient(
            cx, cy, radius * 1.6f,
            intArrayOf(Color.argb((60 + smooth * 80).toInt(), 45, 212, 191), Color.argb(0, 45, 212, 191)),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, radius * 1.6f, glow)

        val spin = if (mode == 1) 1.4f else 0.35f
        val ry = t * spin
        val rx = 0.35f * sin(t * 0.3f)
        val cyr = cos(ry); val syr = sin(ry); val cxr = cos(rx); val sxr = sin(rx)
        val amp = 0.08f + smooth * 0.38f
        for (i in 0 until n) {
            val x = pts[i * 3]; val y = pts[i * 3 + 1]; val z = pts[i * 3 + 2]
            val noise = sin(3f * x + t * 1.3f) * cos(2.5f * y - t) + 0.6f * sin(4f * z + t * 0.9f)
            val r = radius * (1 + amp * noise)
            val x1 = x * cyr - z * syr
            val z1 = x * syr + z * cyr
            val y2 = y * cxr - z1 * sxr
            val z2 = y * sxr + z1 * cxr
            val depth = (z2 + 1f) / 2f
            val f = 0.5f + 0.5f * sin(x * 2f + y * 1.5f + t * 0.5f)
            var col = Ui.lerpColor(Ui.TEAL, Ui.PURPLE, f * f * f)
            if (noise > 1.1f) col = Ui.lerpColor(col, Ui.PINK, 0.5f)
            paint.color = col
            paint.alpha = (35 + 220 * depth).toInt()
            c.drawCircle(cx + x1 * r, cy + y2 * r, density * (0.7f + 1.3f * depth), paint)
        }
        if (isAttachedToWindow && visibility == VISIBLE) postInvalidateOnAnimation()
    }
}

/** Voice waveform bars. */
class WaveView(ctx: Context) : View(ctx) {
    var level = 0f
    var active = true
    private var smooth = 0f
    private var t = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.TEAL
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        t += 0.016f
        smooth += ((if (active) level else 0f) - smooth) * 0.2f
        val bars = 15
        val gap = width / (bars + 1f)
        paint.strokeWidth = gap * 0.42f
        val cy = height / 2f
        for (i in 1..bars) {
            val centerBoost = 1f - kotlin.math.abs(i - (bars + 1) / 2f) / ((bars + 1) / 2f)
            val wobble = 0.5f + 0.5f * sin(t * 6f + i * 0.9f)
            val h = height * (0.12f + (0.15f + smooth * 0.75f) * centerBoost * wobble)
            val x = gap * i
            c.drawLine(x, cy - h / 2, x, cy + h / 2, paint)
        }
        if (isAttachedToWindow && visibility == VISIBLE) postInvalidateOnAnimation()
    }
}
