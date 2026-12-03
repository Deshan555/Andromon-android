// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.min

/**
 * The picture at the top of PC link: a laptop and this phone (the robot on its screen) with a round
 * badge between them that says how they're linked. It follows the link:
 * - [State.OFF]: the screens are blank and the badge shows the power symbol;
 * - [State.WAITING]: rings pulse out from the link badge, as if calling the computer;
 * - [State.LINKED]: dots flow both ways between the computer and the phone;
 * - [State.LOCKED]: a lock in the badge, nothing moves;
 * - [State.IDLE]: lit screens, nothing moving (Transfer: ready, before anything is sent).
 * Transfer also uses it: [badgeIcon] puts its own icon in the badge (a file, Wi‑Fi) and [flow]
 * sends the dots one way only, along a line between the devices.
 * Nothing moves with Reduce motion on (Settings › Accessibility), or while [animating] is off.
 */
internal class LinkScene(ctx: Context, private val ui: Ui) : View(ctx) {
    enum class State { OFF, WAITING, LINKED, LOCKED, IDLE }
    /** Which way the dots go while [State.LINKED]. */
    enum class Flow { BOTH, TO_PHONE, TO_COMPUTER }

    private val d = resources.displayMetrics.density

    var state = State.OFF
        set(v) { if (field != v) { field = v; contentDescription = describe(); invalidate(); kick() } }

    /** The badge's icon instead of the one for the state (e.g. a file while a transfer runs). */
    var badgeIcon: Int? = null
        set(v) { field = v; invalidate() }
    var flow = Flow.BOTH
        set(v) { field = v; invalidate() }

    /** On while the page is showing: the pulses and dots move only then. */
    var animating = false
        set(v) { field = v; kick() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val screen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val robot: Drawable? = ctx.getDrawable(R.drawable.andromon_foreground)

    init { contentDescription = describe(); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES }

    private fun describe() = when (state) {
        State.OFF -> "A computer and this phone, not linked"
        State.WAITING -> "This phone waiting for the computer"
        State.LINKED -> "This phone linked to the computer"
        State.LOCKED -> "The link to the computer is locked"
        State.IDLE -> "A computer and this phone"
    }

    private fun moving() = animating && (state == State.WAITING || state == State.LINKED) && !Prefs.reduceMotion(context)

    private fun kick() { if (moving()) postInvalidateOnAnimation() }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); animating = false }

    private fun alpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val ink = ui.color(R.color.ink)
        val accent = ui.color(R.color.hero)
        val lit = state != State.OFF
        val t = if (moving()) (System.currentTimeMillis() % 2400) / 2400f else 0.35f

        // Where things go: the laptop on the left, the phone on the right, the badge between them.
        // One-way (a transfer): a smaller laptop and more room between the devices for the file to travel.
        val apart = flow != Flow.BOTH
        val unit = min(w / 2.25f, h * 0.95f)
        val cy = h * 0.46f
        val laptopW = unit * (if (apart) 0.92f else 1.15f); val laptopH = laptopW * 0.574f
        val phoneW = unit * 0.38f; val phoneH = unit * 0.74f
        val gap = unit * (if (apart) 0.9f else 0.36f)
        val total = laptopW + gap + phoneW
        val left = (w - total) / 2f
        val lapL = left; val lapR = left + laptopW; val lapT = cy - laptopH / 2f - unit * 0.05f; val lapB = lapT + laptopH
        val phL = lapR + gap; val phR = phL + phoneW; val phT = cy - phoneH / 2f; val phB = phT + phoneH
        val bx = (lapR + phL) / 2f; val by = cy - unit * 0.04f
        val br = unit * 0.13f

        // Soft circles behind everything, kept inside the picture so their edges aren't cut off.
        val room = min(cy, h - cy) - 2 * d
        val outer = min(unit * 0.62f, room)
        fill.color = alpha(ui.color(R.color.hero_start), 0x55)
        canvas.drawCircle(bx, cy, outer, fill)
        fill.color = alpha(ui.color(R.color.hero_start), 0x88)
        canvas.drawCircle(bx, cy, outer * 0.7f, fill)

        // Shadows under the devices.
        fill.color = alpha(ink, 0x14)
        rect.set(lapL - unit * 0.06f, lapB + unit * 0.05f, lapR + unit * 0.06f, lapB + unit * 0.11f); canvas.drawOval(rect, fill)
        rect.set(phL - unit * 0.03f, phB - unit * 0.01f, phR + unit * 0.05f, phB + unit * 0.05f); canvas.drawOval(rect, fill)

        // The laptop: bezel, screen with a wave, base.
        val bezel = 5 * d
        fill.color = ink
        rect.set(lapL, lapT, lapR, lapB); canvas.drawRoundRect(rect, 10 * d, 10 * d, fill)
        rect.set(lapL + bezel, lapT + bezel, lapR - bezel, lapB - bezel)
        paintScreen(canvas, rect, lit, 6 * d)
        fill.color = alpha(ink, 0x55)
        rect.set(lapL - unit * 0.07f, lapB, lapR + unit * 0.07f, lapB + unit * 0.05f)
        canvas.drawRoundRect(rect, 4 * d, 4 * d, fill)
        fill.color = alpha(ink, 0x99)
        rect.set(lapL + laptopW * 0.4f, lapB, lapR - laptopW * 0.4f, lapB + unit * 0.018f)
        canvas.drawRoundRect(rect, 2 * d, 2 * d, fill)

        // The phone: bezel, screen, the robot.
        fill.color = ink
        rect.set(phL, phT, phR, phB); canvas.drawRoundRect(rect, 12 * d, 12 * d, fill)
        rect.set(phL + 3.5f * d, phT + 3.5f * d, phR - 3.5f * d, phB - 3.5f * d)
        paintScreen(canvas, rect, lit, 9 * d)
        robot?.let {
            val s = phoneW * 1.2f
            val rx = (phL + phR) / 2f; val ry = (phT + phB) / 2f + phoneH * 0.04f
            it.setBounds((rx - s / 2).toInt(), (ry - s / 2).toInt(), (rx + s / 2).toInt(), (ry + s / 2).toInt())
            it.alpha = if (lit) 255 else 110
            it.draw(canvas)
        }

        // Linked: a line between the devices through the badge, and dots flowing along it.
        if (state == State.LINKED) {
            val segs = listOf(lapR + 6 * d to bx - br - 8 * d, bx + br + 8 * d to phL - 6 * d)
            if (apart) {
                // A dotted track the file runs along.
                fill.color = alpha(ink, 0x2E)
                for (seg in segs) { var x = seg.first; while (x <= seg.second) { canvas.drawCircle(x, by, 1.6f * d, fill); x += 7 * d } }
            }
            fill.color = if (apart) ui.color(R.color.green_dot) else accent
            for ((i, seg) in segs.withIndex()) for (k in 0 until 3) {
                var p = (t + k / 3f) % 1f
                // BOTH: towards the phone on the left part, back towards the computer on the right part.
                val backwards = when (flow) { Flow.BOTH -> i == 1; Flow.TO_PHONE -> false; Flow.TO_COMPUTER -> true }
                if (backwards) p = 1f - p
                val x = seg.first + (seg.second - seg.first) * p
                val fade = (1f - kotlin.math.abs(p - 0.5f) * 2f).coerceIn(0.25f, 1f)
                fill.alpha = (255 * fade).toInt()
                canvas.drawCircle(x, by, (if (apart) 4.5f else 3.2f) * d, fill)
            }
            fill.alpha = 255
        }

        // Waiting: rings pulse out from the badge.
        if (state == State.WAITING) {
            stroke.strokeWidth = 2 * d
            for (k in 0..1) {
                val p = (t + k * 0.5f) % 1f
                stroke.color = alpha(accent, (200 * (1f - p)).toInt())
                canvas.drawCircle(bx, by, br + p * (outer * 0.7f - br), stroke)
            }
        }

        // A soft glow round the badge while a file moves.
        if (apart && state == State.LINKED) {
            val pulse = 0.5f + 0.5f * kotlin.math.sin(t * 2 * Math.PI).toFloat()
            fill.color = alpha(ui.color(R.color.hero), (70 + 60 * pulse).toInt())
            canvas.drawCircle(bx, by, br + (9 + 4 * pulse) * d, fill)
        }

        // The badge: a ring of the page colour, the disc, its icon.
        fill.color = ui.color(R.color.bg)
        canvas.drawCircle(bx, by, br + 5 * d, fill)
        fill.color = ui.color(if (lit) R.color.fab else R.color.chip)
        canvas.drawCircle(bx, by, br, fill)
        val icon = badgeIcon ?: when (state) { State.OFF -> R.drawable.ic_power; State.LOCKED -> R.drawable.ic_lock; else -> R.drawable.ic_link }
        val tint = ui.color(if (lit) R.color.hero_start else R.color.ink_soft)
        val s = (br * 0.95f).toInt()
        ui.icon(icon, tint).apply { setBounds((bx - s / 2f).toInt(), (by - s / 2f).toInt(), (bx + s / 2f).toInt(), (by + s / 2f).toInt()) }.draw(canvas)

        if (moving()) postInvalidateOnAnimation()
    }

    /** A screen: the lime gradient with a soft wave across its lower half, or a blank grey one while off. */
    private fun paintScreen(canvas: Canvas, r: RectF, lit: Boolean, radius: Float) {
        if (!lit) {
            screen.shader = null; screen.color = ui.color(R.color.glass_strong)
            canvas.drawRoundRect(r, radius, radius, screen)
            return
        }
        screen.shader = LinearGradient(r.left, r.top, r.right, r.bottom,
            intArrayOf(ui.color(R.color.hero_start), ui.color(R.color.hero), ui.color(R.color.hero_end)), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, radius, radius, screen)
        canvas.save()
        path.reset(); path.addRoundRect(r, radius, radius, Path.Direction.CW)
        canvas.clipPath(path)
        path.reset()
        path.moveTo(r.left, r.top + r.height() * 0.68f)
        path.cubicTo(r.left + r.width() * 0.3f, r.top + r.height() * 0.45f, r.left + r.width() * 0.55f, r.top + r.height() * 0.85f,
            r.right, r.top + r.height() * 0.55f)
        path.lineTo(r.right, r.bottom); path.lineTo(r.left, r.bottom); path.close()
        wave.color = alpha(ui.color(R.color.surface), 0x59)
        canvas.drawPath(path, wave)
        canvas.restore()
    }
}
