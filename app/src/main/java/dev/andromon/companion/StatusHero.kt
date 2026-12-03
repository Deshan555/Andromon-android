// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView

/**
 * The status card at the top of PC link and the tool screens: a status pill and one action on top,
 * a big figure, a line or two, an optional bar, then whatever a screen adds to [extra], and a note
 * for what an action just did ([say]).
 *
 * Each tool gives the card its own picture ([visual], from HeroVisuals.kt: a speedometer, a battery,
 * a ring of test results…) and picks where it goes ([Layout]) and what the card is made of
 * ([Surface]), so the tools don't all open with the same card.
 *
 * Usage: `val hero = StatusHero(ui, visual = ring, layout = Layout.SIDE); addView(hero.view, ui.lp(top = 16))`.
 */
internal class StatusHero(
    private val ui: Ui,
    bar: Boolean = false,
    /** The tool's own picture; null for words only. */
    visual: View? = null,
    layout: Layout = Layout.STACK,
    val surface: Surface = Surface.HERO,
    /** The picture's size: its side in [Layout.SIDE], its height otherwise (0: as tall as it needs). */
    visualDp: Int = 96,
) {
    /** STACK: the words, then the picture across the card. SIDE: the picture left of the words. CENTER: the picture big in the middle, the words centred under it. */
    enum class Layout { STACK, SIDE, CENTER }
    /** HERO: the lime gradient. GLASS: the light card of the page. INK: the dark card (lime in dark mode). */
    enum class Surface { HERO, GLASS, INK }

    companion object {
        /** The colour for words and lines on a card of [s]. */
        fun inkOf(ui: Ui, s: Surface) = ui.color(if (s == Surface.INK) R.color.on_fab else R.color.ink)
        /** A soft fill on a card of [s] (pills, tracks, empty tiles). */
        fun softOf(ui: Ui, s: Surface) = when (s) {
            Surface.HERO -> ui.color(R.color.glass)
            Surface.GLASS -> ui.color(R.color.chip)
            Surface.INK -> (inkOf(ui, s) and 0x00FFFFFF) or 0x24000000
        }
        /** The colour that stands out on a card of [s]: a gauge's arc, a filled bar. */
        fun accentOf(ui: Ui, s: Surface) = when (s) {
            Surface.HERO -> ui.color(R.color.ink)
            Surface.GLASS -> ui.color(R.color.green_dot)
            Surface.INK -> ui.color(R.color.hero_start)
        }
    }

    /** The colour for words and lines on this card. */
    val ink: Int = inkOf(ui, surface)
    /** A soft fill on this card (pills, tracks, empty tiles). */
    val soft: Int = softOf(ui, surface)
    private val actionBg = when (surface) { Surface.HERO -> ui.color(R.color.glass); Surface.GLASS -> ui.color(R.color.fab); Surface.INK -> ink }
    private val actionFg = when (surface) { Surface.HERO -> ui.color(R.color.ink); Surface.GLASS -> ui.color(R.color.on_fab); Surface.INK -> ui.color(R.color.fab) }

    private lateinit var dot: View
    private lateinit var statusLabel: TextView
    /** The card's one button, top right. Hidden until [action] is called. */
    lateinit var actionPill: TextView; private set
    /** The big figure, e.g. "44% in use". */
    lateinit var title: TextView; private set
    /** One line under it, e.g. "0.9 GB of 3 GB · 1.1 GB free". */
    lateinit var sub: TextView; private set
    /** A smaller, softer line; hidden while empty. */
    lateinit var detail: TextView; private set
    /** The usage bar, when built with `bar = true`. */
    var meter: Meter? = null; private set
    /** Room for a screen's own views (a progress bar, a row of small pills), above the note. */
    lateinit var extra: LinearLayout; private set
    private lateinit var note: TextView

    val view: LinearLayout = ui.column {
        background = when (surface) {
            Surface.HERO -> ui.hero(26)
            Surface.GLASS -> ui.rounded(ui.color(R.color.glass), 26)
            Surface.INK -> ui.rounded(ui.color(R.color.fab), 26)
        }
        val p = ui.dp(16)
        setPadding(p, p, p, p)
        addView(ui.row {
            val (row, d, label) = ui.dotLabel()
            dot = d
            statusLabel = label.apply { setTextColor(ink); typeface = ui.medium; textSize = 13f }
            (d.layoutParams as LinearLayout.LayoutParams).apply { width = ui.dp(7); height = ui.dp(7) }
            (label.layoutParams as LinearLayout.LayoutParams).marginStart = ui.dp(6)
            row.background = ui.rounded(soft, 50)
            row.setPadding(ui.dp(10), ui.dp(5), ui.dp(12), ui.dp(5))
            addView(row, ui.lp(w = WRAP_CONTENT))
            addView(ui.spacer(), ui.lp(w = 0, h = 1, weight = 1f))
            actionPill = ui.pill("", actionBg, actionFg).apply {
                textSize = 13f; minHeight = ui.dp(32); setPadding(ui.dp(12), 0, ui.dp(14), 0); visibility = View.GONE
            }
            addView(actionPill, ui.lp(w = WRAP_CONTENT, start = 8))
        })
        val centred = layout == Layout.CENTER
        title = ui.text(if (centred) 22f else 24f, ink, ui.regular) { text = "–"; letterSpacing = -0.02f }
        sub = ui.text(13f, ink, ui.medium) { setLineSpacing(ui.dp(1).toFloat(), 1f) }
        detail = ui.text(12f, ink) { alpha = 0.8f; visibility = View.GONE }
        val words = ui.column {
            addView(title)
            addView(sub, ui.lp(top = 2))
            addView(detail, ui.lp(top = 2))
            if (centred) {
                gravity = Gravity.CENTER_HORIZONTAL
                listOf(title, sub, detail).forEach { it.gravity = Gravity.CENTER_HORIZONTAL }
            }
        }
        val size = if (visualDp > 0) ui.dp(visualDp) else WRAP_CONTENT
        when (layout) {
            Layout.STACK -> {
                addView(words, ui.lp(top = 10))
                if (visual != null) addView(visual, ui.lp(h = size, top = 14))
            }
            Layout.SIDE -> addView(ui.row {
                gravity = Gravity.CENTER_VERTICAL
                if (visual != null) addView(visual, ui.lp(w = size, h = size))
                addView(words, ui.lp(w = 0, weight = 1f, start = if (visual != null) 16 else 0))
            }, ui.lp(top = 12))
            Layout.CENTER -> {
                if (visual != null) addView(visual, ui.lp(h = size, top = 8))
                addView(words, ui.lp(top = 6))
            }
        }
        if (bar) {
            meter = Meter(context).apply { colors(soft, ink) }
            addView(meter, ui.lp(h = ui.dp(6), top = 12))
        }
        extra = ui.column {}
        addView(extra, ui.lp(top = 0))
        note = ui.text(12f, ink) { visibility = View.GONE; setLineSpacing(ui.dp(1).toFloat(), 1f) }
        if (centred) note.gravity = Gravity.CENTER_HORIZONTAL
        addView(note, ui.lp(top = 10))
    }

    /** The pill's words and dot colour (a colour resource, e.g. R.color.good). */
    fun status(text: String, dotColor: Int) {
        statusLabel.text = text
        dot.background = ui.circle(ui.color(dotColor))
    }

    /** Shows the top-right button; null [onClick] hides it. */
    fun action(label: String, icon: Int? = null, description: String? = null, onClick: (() -> Unit)?) {
        if (onClick == null) { actionPill.visibility = View.GONE; return }
        actionPill.visibility = View.VISIBLE
        ui.stylePill(actionPill, label, actionBg, actionFg, icon, onClick)
        actionPill.contentDescription = description ?: label
    }

    fun hideAction() { actionPill.visibility = View.GONE }

    /** Sets [detail]; empty hides it. */
    fun detail(text: CharSequence) {
        detail.text = text
        detail.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    /** What an action just did, under everything; empty hides it. */
    fun say(text: CharSequence) {
        note.text = text
        note.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }
}
