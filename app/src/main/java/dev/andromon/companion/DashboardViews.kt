// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/*
 * The dashboard pages (Memory, Cleaner), styled like Transfer: a soft lime card on top ([softCard])
 * holding the gauge, the page's dark main button and a strip of live figures, then the details
 * on the light cards of the page.
 */

/** Makes a [StatusHero] the soft lime card of Transfer's Receive side (use [StatusHero.Surface.HERO] for its colours). */
internal fun softCard(ui: Ui, hero: StatusHero) {
    hero.view.background = ui.rounded(ui.color(R.color.peach), 28)
    val p = ui.dp(18)
    hero.view.setPadding(p, ui.dp(16), p, p)
}

/** The main button on the card: dark, like Transfer's "Turn on receiving". */
internal fun dashButton(ui: Ui, label: String, icon: Int?, onClick: () -> Unit): TextView =
    ui.pill(label, ui.color(R.color.fab), ui.color(R.color.on_fab), icon, onClick).apply {
        textSize = 15f
        minHeight = ui.dp(52)
    }

/** Restyles [dashButton] with a new label and action. */
internal fun setDashButton(ui: Ui, b: TextView, label: String, icon: Int?, onClick: () -> Unit) =
    ui.stylePill(b, label, ui.color(R.color.fab), ui.color(R.color.on_fab), icon, onClick)

/**
 * A row of figures on a light panel inside the card: a small caption over each value
 * ("Free / 910 MB"). Returns the panel and the value views, in order.
 */
internal fun figureStrip(ui: Ui, captions: List<String>): Pair<LinearLayout, List<TextView>> {
    val ink = ui.color(R.color.ink)
    val values = ArrayList<TextView>()
    val box = ui.column {
        background = ui.rounded(ui.color(R.color.glass_strong), 18)
        setPadding(ui.dp(6), ui.dp(12), ui.dp(6), ui.dp(12))
        addView(ui.row {
            captions.forEachIndexed { i, caption ->
                addView(ui.column {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(ui.text(12f, ink) { text = caption; alpha = 0.7f; gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    val v = ui.text(16f, ink, ui.medium) { text = "–"; gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
                    values += v
                    addView(v, ui.lp(top = 3))
                }, ui.lp(w = 0, weight = 1f, start = if (i == 0) 0 else 4))
            }
        })
    }
    return box to values
}

/** A card of rows with thin lines between them; [rows] are added in order. */
internal fun dividedCard(ui: Ui, rows: List<View>, insetDp: Int = 0): LinearLayout = ui.column {
    background = ui.rounded(ui.color(R.color.glass), 22)
    setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4))
    rows.forEachIndexed { i, r ->
        if (i > 0) addView(View(context).apply { setBackgroundColor(ui.color(R.color.line)) },
            LinearLayout.LayoutParams(-1, maxOf(1, ui.dp(0.5f))).apply { marginStart = ui.dp(insetDp) })
        addView(r)
    }
}
