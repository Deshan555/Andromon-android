// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.animation.TimeAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.View

/**
 * The PC link card's "linked" animation: this phone on the left, the computer on the right, each in
 * a white circle with a soft ring that keeps widening, and two lanes of dots between them, one
 * flowing to the computer and one back to the phone. [start] when a computer is linked and the
 * screen is showing, [stop] otherwise: it never runs in the background. With reduced motion (the
 * app's setting or Android's animation scale) the dots stand still.
 */
internal class LinkFlow(ctx: Context, private val ui: Ui) : View(ctx) {

    private val ink = ui.color(R.color.ink)
    private val chipBg = ui.color(R.color.glass_strong)
    private val phone: Drawable = ui.icon(R.drawable.ic_phone, ink)
    private val computer: Drawable = ui.icon(R.drawable.ic_desktop, ink)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(2).toFloat() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(2).toFloat(); strokeCap = Paint.Cap.ROUND }

    private val chipR = ui.dp(22).toFloat()
    private val iconHalf = ui.dp(11)
    private val dotR = ui.dp(3).toFloat()
    private val lane = ui.dp(6).toFloat()

    /** Seconds since [start]; drives every moving part. */
    private var t = 0f
    private var animator: TimeAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // the card's text already says "Linked"
    }

    fun start() {
        if (animator != null) return
        if (Prefs.reduceMotion(context)) { t = 0.35f; invalidate(); return }
        animator = TimeAnimator().apply {
            setTimeListener { _, total, _ -> t = total / 1000f; invalidate() }
            start()
        }
    }

    fun stop() {
        animator?.cancel()
        animator = null
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ui.dp(64))
    }

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        val left = chipR + ui.dp(10)
        val right = width - chipR - ui.dp(10)

        // Rings widening from both circles, the computer's half a beat after the phone's.
        for ((cx, offset) in listOf(left to 0f, right to 0.5f)) {
            val p = ((t / 1.8f) + offset) % 1f
            ring.color = ink
            ring.alpha = ((1f - p) * 70).toInt()
            canvas.drawCircle(cx, cy, chipR + p * ui.dp(10), ring)
        }

        // Two lanes between the circles, with dots flowing each way.
        val from = left + chipR + ui.dp(10)
        val to = right - chipR - ui.dp(10)
        track.color = ink
        track.alpha = 40
        canvas.drawLine(from, cy - lane, to, cy - lane, track)
        canvas.drawLine(from, cy + lane, to, cy + lane, track)
        val span = to - from
        fill.color = ink
        for (i in 0 until DOTS) {
            val p = ((t / 1.6f) + i.toFloat() / DOTS) % 1f
            fill.alpha = (fade(p) * 255).toInt()
            canvas.drawCircle(from + p * span, cy - lane, dotR, fill) // to the computer
            val q = ((t / 1.6f) + (i + 0.5f) / DOTS) % 1f
            fill.alpha = (fade(q) * 255).toInt()
            canvas.drawCircle(to - q * span, cy + lane, dotR, fill) // back to the phone
        }

        // The two circles with their icons, on top.
        fill.color = chipBg
        fill.alpha = 255
        for ((cx, icon) in listOf(left to phone, right to computer)) {
            canvas.drawCircle(cx, cy, chipR, fill)
            icon.setBounds((cx - iconHalf).toInt(), (cy - iconHalf).toInt(), (cx + iconHalf).toInt(), (cy + iconHalf).toInt())
            icon.draw(canvas)
        }
    }

    /** Dots fade in after leaving one circle and out before reaching the other. */
    private fun fade(p: Float) = minOf(1f, p / 0.15f, (1f - p) / 0.15f).coerceIn(0f, 1f)

    private companion object {
        const val DOTS = 4
    }
}
