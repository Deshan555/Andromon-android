// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.animation.TimeAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.widget.FrameLayout
import kotlin.math.sin

/**
 * A soft, slowly turning glow around one card (the PC link card while a computer is linked): blue,
 * violet, rose and the colour theme's accent, blooming out from the card's edge with a thin bright
 * border on it. Holds the card as its only child, inset by [spread] on every side so the glow has
 * room; give it margins of −[spread] (and turn off clipToPadding on the screen) so the card lines up
 * with the cards around it.
 *
 * The bloom is a few wide, faint strokes on the card's outline rather than a blur, so it costs little
 * and works on every Android version. [start] and [stop] follow the screen like [LinkFlow]; with
 * reduced motion the glow stays put. [glowing] off draws nothing at all.
 */
internal class GlowFrame(ctx: Context, private val ui: Ui, private val radiusDp: Int = 26) : FrameLayout(ctx) {

    val spread = ui.dp(12)

    private val colors = intArrayOf(BLUE, VIOLET, ROSE, ui.color(R.color.green_dot), BLUE)
    private val bloom = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(1.5f).toFloat() }
    private val rotation = Matrix()
    private val box = RectF()
    private var shader: SweepGradient? = null

    /** Seconds since [start]. */
    private var t = 0f
    private var animator: TimeAnimator? = null

    var glowing = false
        set(v) { if (field != v) { field = v; if (!v) stop(); invalidate() } }

    init {
        setWillNotDraw(false)
        setPadding(spread, spread, spread, spread)
        clipChildren = false
        clipToPadding = false
    }

    fun start() {
        if (!glowing || animator != null) return
        if (Prefs.reduceMotion(context)) { invalidate(); return }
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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shader = SweepGradient(w / 2f, h / 2f, colors, null)
        bloom.shader = shader
        edge.shader = shader
    }

    // The bloom goes under the card (its inner half is hidden by the card), the edge over it.
    override fun onDraw(canvas: Canvas) {
        if (!glowing) return
        turn()
        cardBox(0f)
        val r = ui.dp(radiusDp).toFloat()
        // Breathes a little, like the colours are catching the light.
        val breath = 0.8f + 0.2f * sin(t * 1.7f)
        for (i in LAYERS downTo 1) {
            bloom.strokeWidth = 2f * spread * i / LAYERS
            bloom.alpha = (BLOOM_ALPHA * breath).toInt()
            canvas.drawRoundRect(box, r, r, bloom)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!glowing) return
        val half = edge.strokeWidth / 2
        cardBox(half)
        val r = ui.dp(radiusDp) - half
        edge.alpha = 235
        canvas.drawRoundRect(box, r, r, edge)
    }

    /** One turn every [TURN_SECONDS]: the colours travel round the card. */
    private fun turn() {
        rotation.setRotate(t * 360f / TURN_SECONDS, width / 2f, height / 2f)
        shader?.setLocalMatrix(rotation)
    }

    private fun cardBox(inset: Float) =
        box.set(spread + inset, spread + inset, width - spread - inset, height - spread - inset)

    companion object {
        private const val LAYERS = 12
        private const val BLOOM_ALPHA = 24
        private const val TURN_SECONDS = 6f
        // The blue, violet and rose of an AI glow; the fourth colour is the theme's (Accent.kt).
        // LinkFlow's progress bars use them too.
        const val BLUE = 0xFF4796E3.toInt()
        const val VIOLET = 0xFF9177C7.toInt()
        const val ROSE = 0xFFCA6673.toInt()
    }
}
