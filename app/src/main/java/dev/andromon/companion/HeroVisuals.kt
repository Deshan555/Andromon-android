// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * The pictures at the top of the tool screens (StatusHero's `visual`): each tool shows what it is
 * about in a shape that fits it, instead of every tool opening with the same card.
 *
 *   Network      SpeedDial: a speedometer with a needle, live while the speed test runs
 *   Battery      BatteryGlyph: a battery whose cells fill with the charge
 *   Storage      SegmentBar: how the storage is shared out between the biggest folders
 *   Memory, Cleaner, Hardware, F-Droid   HeroVisuals.ringBadge: a ring with a figure or an icon inside
 *   Freezer      HeroVisuals.IconStack: the apps that would be frozen
 *   Apps         HeroVisuals.statTiles: downloaded, system and disabled apps
 *   Stats        HeroVisuals.Leaderboard: the top three apps of the page
 *   Recover      HeroVisuals.Mosaic: the first pictures found
 *   Permissions  HeroVisuals.PermTiles: how many apps hold each sensitive permission
 *   Saver        HeroVisuals.PowerButton: one big button that switches Battery Saver
 */

/** A speedometer: a 240° scale from 0 to 1000 Mbps (spaced like a speed-test dial), a needle and the figure under it. */
internal class SpeedDial(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val sp = d * resources.configuration.fontScale
    private val marks = floatArrayOf(0f, 1f, 5f, 10f, 20f, 50f, 100f, 250f, 500f, 1000f)
    private var shown = 0f
    private var animator: ValueAnimator? = null

    /** Mbps; moves the needle. */
    var value = 0f
        set(v) { field = v; moveTo(pos(v)) }
    /** The big figure under the needle ("236", "–"). */
    var figure = "–"
        set(v) { field = v; invalidate() }
    /** The line under the figure ("Mbps", "Download"). */
    var caption = "Mbps"
        set(v) { field = v; invalidate() }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hubHole = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labels = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val path = Path()

    fun colors(trackColor: Int, arcColor: Int, textColor: Int, ui: Ui) {
        track.color = trackColor; arc.color = arcColor; needle.color = arcColor; hubHole.color = trackColor
        labels.color = (textColor and 0x00FFFFFF) or 0x99000000.toInt()
        big.color = textColor; small.color = (textColor and 0x00FFFFFF) or 0xCC000000.toInt()
        big.typeface = ui.regular; small.typeface = ui.medium; labels.typeface = ui.regular
        invalidate()
    }

    /** Where [v] Mbps sits on the scale, 0..1: evenly between the marks. */
    private fun pos(v: Float): Float {
        if (v <= 0f) return 0f
        for (i in 0 until marks.size - 1) if (v < marks[i + 1])
            return (i + (v - marks[i]) / (marks[i + 1] - marks[i])) / (marks.size - 1)
        return 1f
    }

    private fun moveTo(target: Float) {
        animator?.cancel()
        if (Prefs.reduceMotion(context)) { shown = target; invalidate(); return }
        animator = ValueAnimator.ofFloat(shown, target).apply {
            duration = 260; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = 12 * d
        track.strokeWidth = stroke; arc.strokeWidth = stroke
        // The arc leaves the bottom 120° open: it is 1.5 radii tall.
        val r = min((width - stroke) / 2f, (height - stroke - 4 * d) / 1.5f)
        val cx = width / 2f; val cy = stroke / 2f + r
        rect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, 150f, 240f, false, track)
        if (shown > 0.002f) canvas.drawArc(rect, 150f, 240f * shown, false, arc)

        labels.textSize = 10 * sp
        val lr = r - stroke / 2f - 13 * d
        marks.forEachIndexed { i, m ->
            val a = Math.toRadians(150.0 + 240.0 * i / (marks.size - 1))
            canvas.drawText(m.toInt().toString(), cx + lr * cos(a).toFloat(), cy + lr * sin(a).toFloat() + labels.textSize / 3f, labels)
        }

        // The needle: a thin wedge from the hub towards the value.
        val a = Math.toRadians(150.0 + 240.0 * shown)
        val len = r - stroke / 2f - 30 * d
        val ux = cos(a).toFloat(); val uy = sin(a).toFloat()
        val half = 3.5f * d
        path.reset()
        path.moveTo(cx + ux * len, cy + uy * len)
        path.lineTo(cx - uy * half, cy + ux * half)
        path.lineTo(cx - ux * 8 * d, cy - uy * 8 * d)
        path.lineTo(cx + uy * half, cy - ux * half)
        path.close()
        canvas.drawPath(path, needle)
        canvas.drawCircle(cx, cy, 7 * d, needle)
        canvas.drawCircle(cx, cy, 2.5f * d, hubHole)

        big.textSize = 30 * sp
        small.textSize = 12 * sp
        val base = cy + r * 0.36f + 10 * d
        canvas.drawText(figure, cx, base, big)
        canvas.drawText(caption, cx, base + 17 * d, small)
    }
}

/** A battery on its side: an outline with a nub, ten cells that fill with [level], a bolt while charging. */
internal class BatteryGlyph(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var level = 0
        set(v) { field = v.coerceIn(0, 100); invalidate() }
    var charging = false
        set(v) { field = v; invalidate() }

    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val nub = Paint(Paint.ANTI_ALIAS_FLAG)
    private val full = Paint(Paint.ANTI_ALIAS_FLAG)
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bolt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boltEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private var good = 0; private var low = 0; private var critical = 0
    private val rect = RectF()
    private val path = Path()

    fun colors(ink: Int, track: Int, goodColor: Int, lowColor: Int, criticalColor: Int, card: Int) {
        outline.color = ink; nub.color = ink; empty.color = track; bolt.color = ink; boltEdge.color = card
        good = goodColor; low = lowColor; critical = criticalColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val s = 3 * d
        outline.strokeWidth = s
        val nubW = 6 * d
        val bodyR = width - nubW - 2 * d
        rect.set(s / 2, s / 2, bodyR - s / 2, height - s / 2)
        canvas.drawRoundRect(rect, 16 * d, 16 * d, outline)
        rect.set(bodyR + 2 * d, height * 0.32f, bodyR + 2 * d + nubW, height * 0.68f)
        canvas.drawRoundRect(rect, 3 * d, 3 * d, nub)

        full.color = when { level <= 10 -> critical; level <= 20 -> low; else -> good }
        val inset = s + 4 * d
        val gap = 4 * d
        val left = inset; val right = bodyR - inset; val top = inset; val bottom = height - inset
        val cell = (right - left - 9 * gap) / 10f
        for (k in 0 until 10) {
            val x = left + k * (cell + gap)
            rect.set(x, top, x + cell, bottom)
            canvas.drawRoundRect(rect, 5 * d, 5 * d, empty)
            val f = ((level - k * 10) / 10f).coerceIn(0f, 1f)
            if (f > 0f) {
                rect.right = x + cell * f
                canvas.drawRoundRect(rect, 5 * d, 5 * d, full)
            }
        }
        if (charging) {
            val cx = bodyR / 2f; val cy = height / 2f; val h = (bottom - top) * 0.9f; val w = h * 0.55f
            path.reset()
            path.moveTo(cx + w * 0.12f, cy - h / 2)
            path.lineTo(cx - w / 2, cy + h * 0.08f)
            path.lineTo(cx - w * 0.02f, cy + h * 0.08f)
            path.lineTo(cx - w * 0.12f, cy + h / 2)
            path.lineTo(cx + w / 2, cy - h * 0.08f)
            path.lineTo(cx + w * 0.02f, cy - h * 0.08f)
            path.close()
            boltEdge.strokeWidth = 3 * d
            canvas.drawPath(path, boltEdge)
            canvas.drawPath(path, bolt)
        }
    }
}

/** One rounded bar split into coloured parts (fractions of the whole); the rest shows the track. */
internal class SegmentBar(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var segments: List<Pair<Float, Int>> = emptyList()
        set(v) { field = v; invalidate() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val seg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()

    fun track(color: Int) { track.color = color; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, r, r, track)
        clip.reset(); clip.addRoundRect(rect, r, r, Path.Direction.CW)
        canvas.save(); canvas.clipPath(clip)
        val gap = 2.5f * d
        var x = 0f
        for ((f, c) in segments) {
            val w = f.coerceAtLeast(0f) * width
            if (w < 1f) continue
            seg.color = c
            canvas.drawRect(x, 0f, (x + w - gap).coerceAtLeast(x + 1f), height.toFloat(), seg)
            x += w
        }
        canvas.restore()
    }
}

internal object HeroVisuals {

    /** A ring with a figure or an icon in its middle. */
    class RingBadge(val view: FrameLayout, val ring: Ring, val figure: TextView, val icon: ImageView)

    fun ringBadge(ui: Ui, s: StatusHero.Surface, strokeDp: Float = 10f, figureSp: Float = 18f, iconRes: Int? = null, iconDp: Int = 34): RingBadge {
        val ink = StatusHero.inkOf(ui, s)
        val ring = Ring(ui.ctx).apply { this.strokeDp = strokeDp; colors(StatusHero.softOf(ui, s), StatusHero.accentOf(ui, s), StatusHero.accentOf(ui, s)) }
        val figure = ui.text(figureSp, ink, ui.medium) { gravity = Gravity.CENTER; maxLines = 1 }
        val icon = ImageView(ui.ctx).apply { if (iconRes != null) setImageDrawable(ui.icon(iconRes, ink)) else visibility = View.GONE }
        val box = FrameLayout(ui.ctx).apply {
            addView(ring, FrameLayout.LayoutParams(-1, -1))
            addView(icon, FrameLayout.LayoutParams(ui.dp(iconDp), ui.dp(iconDp), Gravity.CENTER))
            addView(figure, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        if (iconRes != null) figure.visibility = View.GONE
        return RingBadge(box, ring, figure, icon)
    }

    /** App icons side by side, overlapping, with "+N" for the rest. */
    class IconStack(private val ui: Ui, private val s: StatusHero.Surface) {
        val view: LinearLayout = ui.row { gravity = Gravity.CENTER_VERTICAL }
        private val ink = StatusHero.inkOf(ui, s)
        private val soft = StatusHero.softOf(ui, s)

        /** [icons] (at most [max] shown) out of [total]; [empty] with a [emptyIcon] when there are none. */
        fun set(icons: List<Drawable?>, total: Int, empty: String, emptyIcon: Int, max: Int = 6) {
            view.removeAllViews()
            if (total == 0) {
                view.addView(ui.roundIcon(40, soft, emptyIcon, ink, 20))
                view.addView(ui.text(13f, ink, ui.medium) { text = empty }, ui.lp(w = WRAP_CONTENT, start = 10))
                return
            }
            icons.take(max).forEachIndexed { i, icon ->
                val v = ImageView(ui.ctx).apply {
                    background = ui.circle(ui.color(R.color.glass_strong))
                    val p = ui.dp(4); setPadding(p, p, p, p)
                    if (icon != null) setImageDrawable(icon.constantState?.newDrawable(resources) ?: icon)
                    else setImageDrawable(ui.icon(R.drawable.ic_apps, ui.color(R.color.ink)))
                }
                view.addView(v, LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)).apply { marginStart = if (i == 0) 0 else -ui.dp(10) })
            }
            val rest = total - min(max, icons.size)
            if (rest > 0) view.addView(ui.text(13f, ui.color(R.color.on_fab), ui.medium) {
                text = "+$rest"; gravity = Gravity.CENTER; background = ui.circle(ui.color(R.color.fab))
            }, LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)).apply { marginStart = -ui.dp(10) })
        }
    }

    /** A row of small tiles: a big number over a caption each. Returns the row and its figures. */
    fun statTiles(ui: Ui, s: StatusHero.Surface, captions: List<String>, icons: List<Int>): Pair<LinearLayout, List<TextView>> {
        val ink = StatusHero.inkOf(ui, s)
        val figures = ArrayList<TextView>()
        val row = ui.row {
            captions.forEachIndexed { i, cap ->
                addView(ui.column {
                    background = ui.rounded(ui.color(R.color.glass_strong), 18)
                    setPadding(ui.dp(12), ui.dp(10), ui.dp(10), ui.dp(10))
                    addView(ImageView(context).apply { setImageDrawable(ui.icon(icons[i], ink)) }, ui.lp(w = ui.dp(18), h = ui.dp(18)))
                    val f = ui.text(20f, ink, ui.medium) { text = "–"; maxLines = 1 }
                    figures += f
                    addView(f, ui.lp(top = 6))
                    addView(ui.text(12f, ui.color(R.color.ink_soft)) { text = cap; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                }, ui.lp(w = 0, weight = 1f, start = if (i == 0) 0 else 8))
            }
        }
        return row to figures
    }

    /** The top few entries of a page: icon, name, figure and a bar for their share. */
    class Leaderboard(private val ui: Ui, private val s: StatusHero.Surface) {
        val view: LinearLayout = ui.column {}
        private val ink = StatusHero.inkOf(ui, s)

        class Entry(val icon: Drawable?, val label: String, val figure: String, val share: Float)

        fun set(entries: List<Entry>) {
            view.removeAllViews()
            view.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
            entries.forEachIndexed { i, e ->
                view.addView(ui.row {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ImageView(context).apply {
                        setImageDrawable(e.icon?.let { it.constantState?.newDrawable(resources) ?: it } ?: ui.icon(R.drawable.ic_apps, ink))
                    }, ui.lp(w = ui.dp(30), h = ui.dp(30)))
                    addView(ui.column {
                        addView(ui.row {
                            addView(ui.text(13f, ink, ui.medium) { text = "${i + 1}. ${e.label}"; maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                                ui.lp(w = 0, weight = 1f))
                            addView(ui.text(13f, ink) { text = e.figure; maxLines = 1 }, ui.lp(w = WRAP_CONTENT, start = 8))
                        })
                        addView(Meter(context).apply { colors(StatusHero.softOf(ui, s), ink); fraction = e.share.coerceAtLeast(0.02f) },
                            ui.lp(h = ui.dp(5), top = 4))
                    }, ui.lp(w = 0, weight = 1f, start = 10))
                }, ui.lp(top = if (i == 0) 0 else 10))
            }
        }
    }

    /** Four pictures in a square (the first ones found); empty tiles show [placeholder]. */
    class Mosaic(private val ui: Ui, s: StatusHero.Surface, private val placeholder: Int) {
        private val ink = StatusHero.inkOf(ui, s)
        private val soft = StatusHero.softOf(ui, s)
        val tiles = List(4) {
            ImageView(ui.ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = ui.rounded(soft, 14)
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, ui.dp(14).toFloat()) }
                }
            }
        }
        val view: LinearLayout = ui.column {
            for (r in 0..1) addView(ui.row {
                for (c in 0..1) addView(tiles[r * 2 + c], ui.lp(w = 0, h = -1, weight = 1f, start = if (c == 0) 0 else 6))
            }, ui.lp(h = 0, weight = 1f, top = if (r == 0) 0 else 6))
        }

        init { clear() }

        fun clear() = tiles.forEach { showIcon(it, placeholder) }

        fun showIcon(tile: ImageView, res: Int) {
            tile.scaleType = ImageView.ScaleType.CENTER
            tile.setImageDrawable(ui.icon(res, (ink and 0x00FFFFFF) or 0x80000000.toInt()))
        }

        fun showPicture(tile: ImageView, bmp: android.graphics.Bitmap) {
            tile.scaleType = ImageView.ScaleType.CENTER_CROP
            tile.setImageBitmap(bmp)
        }
    }

    /** Small tiles of four across: a permission's icon and how many apps hold it. */
    class PermTiles(private val ui: Ui, private val s: StatusHero.Surface) {
        val view: LinearLayout = ui.column {}
        private val ink = StatusHero.inkOf(ui, s)

        class Item(val icon: Int, val title: String, val count: Int, val onClick: () -> Unit)

        fun set(items: List<Item>) {
            view.removeAllViews()
            view.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
            items.chunked(4).forEachIndexed { r, chunk ->
                view.addView(ui.row {
                    for (i in 0 until 4) {
                        val it = chunk.getOrNull(i)
                        if (it == null) { addView(ui.spacer(), ui.lp(w = 0, h = 1, weight = 1f, start = if (i == 0) 0 else 8)); continue }
                        addView(ui.column {
                            gravity = Gravity.CENTER_HORIZONTAL
                            background = ui.pressable(ui.rounded(if (it.count > 0) ui.color(R.color.glass_strong) else StatusHero.softOf(ui, s), 16))
                            setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(8))
                            addView(ImageView(context).apply { setImageDrawable(ui.icon(it.icon, ink)) }, ui.lp(w = ui.dp(20), h = ui.dp(20)))
                            addView(ui.text(16f, ink, ui.medium) { text = "${it.count}"; gravity = Gravity.CENTER }, ui.lp(w = WRAP_CONTENT, top = 4))
                            contentDescription = "${it.title}: ${it.count} apps"
                            setOnClickListener { _ -> it.onClick() }
                        }, ui.lp(w = 0, weight = 1f, start = if (i == 0) 0 else 8))
                    }
                }, ui.lp(top = if (r == 0) 0 else 8))
            }
        }
    }

    /** One big round button with an icon: filled when on. */
    class PowerButton(private val ui: Ui, private val iconRes: Int) {
        val view = ImageView(ui.ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            isClickable = true; isFocusable = true
        }

        fun set(on: Boolean, enabled: Boolean, description: String, onClick: () -> Unit) {
            view.background = ui.pressable(ui.circle(ui.color(if (on) R.color.fab else R.color.chip)))
            view.setImageDrawable(ui.icon(iconRes, ui.color(if (on) R.color.hero_start else R.color.ink)).apply {
                setBounds(0, 0, ui.dp(36), ui.dp(36))
            })
            view.scaleType = ImageView.ScaleType.FIT_CENTER
            val p = ui.dp(26); view.setPadding(p, p, p, p)
            view.contentDescription = description
            view.setOnClickListener { onClick() }
            ui.setEnabled(view, enabled)
        }
    }
}
