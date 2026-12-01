// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.animation.TimeAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/**
 * The PC link card's "linked" animation: a two-way progress bar. Two slim tracks, each with a bright
 * segment sweeping along it like an indeterminate progress bar: the top one towards the computer,
 * the bottom one back to the phone, half a beat apart. The segments use the glow's colours
 * ([GlowFrame]). [start] when a computer is linked and the screen is showing, [stop] otherwise: it
 * never runs in the background. With reduced motion (the app's setting or Android's animation
 * scale) the segments stand still.
 */
internal class LinkFlow(ctx: Context, private val ui: Ui) : View(ctx) {

    private val ink = ui.color(R.color.ink)
    private val colors = intArrayOf(GlowFrame.BLUE, GlowFrame.VIOLET, GlowFrame.ROSE)

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    private val barH = ui.dp(4).toFloat()
    private val gap = ui.dp(6).toFloat()

    /** Seconds since [start]; drives every moving part. */
    private var t = 0f
    private var animator: TimeAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // the card's text already says "Linked"
    }

    fun start() {
        if (animator != null) return
        if (Prefs.reduceMotion(context)) { t = CYCLE * 0.3f; invalidate(); return }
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
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (barH * 2 + gap).toInt() + ui.dp(2))
    }

    override fun onDraw(canvas: Canvas) {
        val top = (height - barH * 2 - gap) / 2
        lane(canvas, top, (t / CYCLE) % 1f, toRight = true) // to the computer
        lane(canvas, top + barH + gap, (t / CYCLE + 0.5f) % 1f, toRight = false) // back to the phone
    }

    /** One track with its segment at phase [p] (0..1) of a sweep. */
    private fun lane(canvas: Canvas, y: Float, p: Float, toRight: Boolean) {
        val w = width.toFloat()
        val r = barH / 2
        trackPaint.color = ink
        trackPaint.alpha = 38
        box.set(0f, y, w, y + barH)
        canvas.drawRoundRect(box, r, r, trackPaint)

        // The segment enters from one end and leaves at the other, eased, and is clipped to the track.
        val eased = ease(p)
        val len = w * SEGMENT
        val head = -len + eased * (w + len)
        var l = head; var rr = head + len
        if (!toRight) { l = w - rr; rr = w - head }
        l = l.coerceIn(0f, w); rr = rr.coerceIn(0f, w)
        if (rr - l < 1f) return
        val c = if (toRight) colors else colors.reversedArray()
        barPaint.shader = LinearGradient(l, 0f, rr, 0f, c, null, Shader.TileMode.CLAMP)
        box.set(l, y, rr, y + barH)
        canvas.drawRoundRect(box, r, r, barPaint)
    }

    /** Slow in, slow out, like a progress bar. */
    private fun ease(x: Float) = x * x * (3 - 2 * x)

    private companion object {
        const val CYCLE = 1.8f
        const val SEGMENT = 0.4f
    }
}
