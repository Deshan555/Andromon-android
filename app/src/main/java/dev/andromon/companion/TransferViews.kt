// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView

/*
 * Parts shared by both sides of Transfer (TransferScreen.kt for Receive, SendScreen.kt for Send):
 * the card shown while files move, and the rows with an icon tile.
 */

/**
 * The card while files move, in either direction: the laptop and phone with a file flowing between
 * them ([LinkScene]), "Sending files…", how far along (a bar and a line), each file with its state
 * (a tick when done, a ring while it goes), and Cancel.
 */
internal class TransferProgressCard(private val host: MainActivity, flow: LinkScene.Flow, private val onCancel: () -> Unit) {
    private val ui: Ui get() = host.ui
    private fun color(id: Int) = ui.color(id)

    enum class FileState { WAITING, ACTIVE, DONE, FAILED }

    /** One file in the list: [fraction] null while its share isn't known (the ring turns). */
    class File(val key: String, val icon: Int, val name: String, val detail: String, val state: FileState,
               val fraction: Float? = null, val thumb: Bitmap? = null)

    val scene = LinkScene(host, ui).apply { state = LinkScene.State.LINKED; this.flow = flow; badgeIcon = R.drawable.ic_file }
    lateinit var title: TextView; private set
    lateinit var sub: TextView; private set
    lateinit var meter: Meter; private set
    lateinit var line: TextView; private set
    lateinit var via: TextView; private set
    private lateinit var list: LinearLayout
    private lateinit var cancel: TextView
    private var shownKeys = ""
    private val rows = HashMap<String, Triple<TextView, FrameLayout, Ring>>()

    val view: LinearLayout = ui.glassCard(18) {
        addView(scene, ui.lp(h = ui.dp(150)))
        title = ui.text(22f, color(R.color.ink), ui.medium) { gravity = Gravity.CENTER; letterSpacing = -0.01f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        addView(title, ui.lp(top = 8))
        sub = ui.text(14f, color(R.color.ink_soft)) { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        addView(sub, ui.lp(top = 2))
        meter = Meter(context).apply { colors(color(R.color.chip), color(R.color.green_dot)) }
        addView(meter, ui.lp(h = ui.dp(10), top = 16))
        line = ui.text(13f, color(R.color.ink_soft)) { gravity = Gravity.CENTER }
        addView(line, ui.lp(top = 10))
        via = ui.text(13f, color(R.color.ink_soft)) { gravity = Gravity.CENTER; visibility = View.GONE }
        addView(via, ui.lp(top = 2))
        list = ui.column {
            background = ui.rounded(color(R.color.surface), 20)
            setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4))
        }
        addView(list, ui.lp(top = 14))
        cancel = ui.pill("Cancel", android.graphics.Color.TRANSPARENT, color(R.color.ink)) { onCancel() }.apply {
            background = ui.pressable(GradientDrawable().apply {
                cornerRadius = ui.dp(50).toFloat(); setColor(android.graphics.Color.TRANSPARENT)
                setStroke(ui.dp(1.5f), color(R.color.line))
            })
            minHeight = ui.dp(48)
        }
        addView(cancel, ui.lp(top = 16))
        // Names of the other device and of the files: Blur personal data (Pii.addKnown by the screens).
        PrivacyBlur.ifFound(title); PrivacyBlur.ifFound(sub); PrivacyBlur.ifFound(via)
    }

    /** Shows or hides the card; the picture moves only while it shows. */
    fun show(on: Boolean) {
        view.visibility = if (on) View.VISIBLE else View.GONE
        scene.animating = on
    }

    fun cancelLabel(label: String) = ui.setLabel(cancel, label)

    fun setFiles(files: List<File>) {
        list.visibility = if (files.isEmpty()) View.GONE else View.VISIBLE
        val keys = files.joinToString("|") { it.key }
        if (keys != shownKeys) {
            shownKeys = keys
            list.removeAllViews(); rows.clear()
            files.forEachIndexed { i, f -> list.addView(row(f), ui.lp(top = 0)); if (i < files.size - 1) list.addView(divider()) }
        }
        for (f in files) {
            val (detail, status, ring) = rows[f.key] ?: continue
            detail.text = f.detail
            detail.setTextColor(color(if (f.state == FileState.FAILED) R.color.danger else R.color.ink_soft))
            for (i in 0 until status.childCount) status.getChildAt(i).visibility = View.GONE
            when (f.state) {
                FileState.DONE -> status.getChildAt(0).visibility = View.VISIBLE
                FileState.FAILED -> status.getChildAt(1).visibility = View.VISIBLE
                FileState.WAITING -> status.getChildAt(2).visibility = View.VISIBLE
                FileState.ACTIVE -> {
                    ring.visibility = View.VISIBLE
                    if (f.fraction == null) ring.busy = true else { ring.busy = false; ring.fraction = f.fraction }
                }
            }
        }
    }

    private fun divider() = View(host).apply {
        setBackgroundColor(color(R.color.line))
        layoutParams = LinearLayout.LayoutParams(-1, maxOf(1, ui.dp(0.5f))).apply { marginStart = ui.dp(52) }
    }

    private fun row(f: File) = ui.row {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, ui.dp(10), 0, ui.dp(10))
        addView(thumbTile(ui, f.icon, f.thumb, 40), ui.lp(w = ui.dp(40), h = ui.dp(40)))
        val detail = ui.text(12f, color(R.color.ink_soft)) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        addView(ui.column {
            addView(ui.text(14f, color(R.color.ink), ui.medium) { text = f.name; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
            addView(detail, ui.lp(top = 2))
        }, ui.lp(w = 0, weight = 1f, start = 12))
        val ring = Ring(context).apply { strokeDp = 3f; colors(color(R.color.chip), color(R.color.green_dot), color(R.color.green_dot)) }
        val status = FrameLayout(context).apply {
            addView(ImageView(context).apply { setImageDrawable(ui.icon(R.drawable.ic_check_circle, color(R.color.good))) }, FrameLayout.LayoutParams(-1, -1))
            addView(ImageView(context).apply { setImageDrawable(ui.icon(R.drawable.ic_warning, color(R.color.danger))) }, FrameLayout.LayoutParams(-1, -1))
            addView(ImageView(context).apply { setImageDrawable(ui.icon(R.drawable.ic_dot_empty, color(R.color.ink_faint))) }, FrameLayout.LayoutParams(-1, -1))
            addView(ring, FrameLayout.LayoutParams(-1, -1))
        }
        addView(status, ui.lp(w = ui.dp(24), h = ui.dp(24), start = 10))
        rows[f.key] = Triple(detail, status, ring)
    }
}

/** A file's picture when there is one, else its icon on a soft tile. */
internal fun thumbTile(ui: Ui, icon: Int, thumb: Bitmap?, sizeDp: Int): View =
    if (thumb != null) ImageView(ui.ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setImageBitmap(thumb)
        background = ui.rounded(ui.color(R.color.glass_strong), 12)
        clipToOutline = true
    } else ui.iconTile(icon, ui.color(R.color.ink), ui.color(R.color.glass_strong), sizeDp, sizeDp / 2)

/**
 * A row on its own rounded card: an icon tile, a title and a line under it, then [end] (a switch, a
 * button) and an arrow when [onClick] is set. Returns the row and its line, which screens update.
 */
internal fun iconRow(ui: Ui, icon: Int, title: String, end: View? = null, onClick: (() -> Unit)? = null): Pair<LinearLayout, TextView> {
    val sub = ui.text(12f, ui.color(R.color.ink_soft)) { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(ui.dp(2).toFloat(), 1f) }
    val row = ui.row {
        gravity = Gravity.CENTER_VERTICAL
        background = if (onClick != null) ui.pressable(ui.rounded(ui.color(R.color.glass), 22)) else ui.rounded(ui.color(R.color.glass), 22)
        setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
        addView(ui.iconTile(icon, ui.color(R.color.ink), ui.color(R.color.peach), 44, 22), ui.lp(w = ui.dp(44), h = ui.dp(44)))
        addView(ui.column {
            addView(ui.text(15f, ui.color(R.color.ink), ui.medium) { text = title; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            addView(sub, ui.lp(top = 2))
        }, ui.lp(w = 0, weight = 1f, start = 14))
        if (end != null) addView(end, ui.lp(w = WRAP_CONTENT, start = 8))
        if (onClick != null) {
            addView(ui.iconView(R.drawable.ic_chevron_right, ui.color(R.color.ink_soft)), ui.lp(w = ui.dp(20), h = ui.dp(20), start = 6))
            setOnClickListener { onClick() }
        }
    }
    return row to sub
}

/** Receive | Send with an icon on each side; the chosen side is filled with the lime of the app. */
internal fun iconSegmented(ui: Ui, items: List<Pair<String, Int>>, onPick: (Int) -> Unit): Pair<View, (Int) -> Unit> {
    val parts = ArrayList<TextView>()
    val select: (Int) -> Unit = { chosen ->
        parts.forEachIndexed { i, tv ->
            val on = i == chosen
            ui.stylePill(tv, items[i].first, if (on) ui.color(R.color.hero) else android.graphics.Color.TRANSPARENT,
                ui.color(R.color.ink), items[i].second) { onPick(i) }
            tv.isSelected = on
        }
    }
    val track = ui.row {
        background = ui.rounded(ui.color(R.color.glass), 50)
        val p = ui.dp(5)
        setPadding(p, p, p, p)
        items.forEach { (label, _) ->
            val tv = ui.text(15f, ui.color(R.color.ink), ui.medium) {
                text = label; gravity = Gravity.CENTER; minHeight = ui.dp(46); includeFontPadding = false
            }
            parts += tv
            addView(tv, ui.lp(w = 0, weight = 1f))
        }
    }
    select(0)
    return track to select
}
