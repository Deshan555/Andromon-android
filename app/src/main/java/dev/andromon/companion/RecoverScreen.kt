// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Recover: deleted photos, videos and files that are still on the phone (see [Recovery]). Opened from Tools. */
internal class RecoverScreen(host: MainActivity) : Screen(host) {

    override val name = "Recover"
    override val navIcon = R.drawable.ic_trash
    override val navColor = R.color.bg

    private companion object {
        const val SHOWN_PER_KIND = 150
    }

    /** The first deleted pictures found, four in a square. */
    private val mosaic by lazy { HeroVisuals.Mosaic(ui, StatusHero.Surface.HERO, R.drawable.ic_image) }
    private var mosaicOf: List<Recovery.Found>? = null
    private val hero by lazy { StatusHero(ui, visual = mosaic.view, layout = StatusHero.Layout.SIDE, visualDp = 100) }
    private lateinit var list: LinearLayout
    private var found: List<Recovery.Found> = emptyList()
    private var scanning: AtomicBoolean? = null
    private var scanned = false
    private var recovering = false
    private val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private val thumbs = Executors.newSingleThreadExecutor { r -> Thread(r, "recover-thumbs").apply { isDaemon = true } }

    // Laid out like Memory: a short status card, then what was found. Where it looks and what can't
    // be recovered: Settings › User guide › Recovering deleted files (Guide.kt).
    override fun build(): View = ui.column {
        addView(ui.topBar("Recover", host::goHome, R.drawable.ic_refresh, "Look again") { scan() }.first)
        addView(hero.view, ui.lp(top = 16))
        addView(ui.section("Deleted items") {
            addView(Guide.button(host, ui, "recover"), ui.lp(w = WRAP_CONTENT, start = 8))
        }, ui.lp(top = 26))
        list = ui.column()
        addView(list)
    }

    override fun onShow() {
        val ok = Cleaner.hasFileAccess(host)
        if (!ok) {
            hero.status("No access", R.color.danger)
            hero.title.text = "No access to files"
            hero.sub.text = "Allow it to look for deleted items"
            hero.action("Allow", R.drawable.ic_folder, "Allow access to files") { requestAccess() }
            ui.setEnabled(hero.actionPill, true)
            list.removeAllViews()
            scanned = false
        } else if (!scanned) scan() else render()
    }

    override fun onHide() { scanning?.set(true) }

    override fun onPermissionsResult() = onShow()

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val pkg = Uri.fromParts("package", host.packageName, null)
            runCatching { host.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)) }
                .onFailure { runCatching { host.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
        } else {
            host.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 71)
        }
    }

    private fun scan() {
        if (!Cleaner.hasFileAccess(host)) return
        scanning?.set(true)
        val stop = AtomicBoolean(false)
        scanning = stop
        hero.say("")
        hero.status("Scanning", R.color.peach_dot)
        hero.title.text = "Scanning…"
        hero.sub.text = "Looking through your storage"
        hero.hideAction()
        fillMosaic(emptyList())
        list.removeAllViews()
        list.addView(ui.skeletonList(5, 48, bg = color(R.color.surface), gapDp = 8, squareIcon = true), ui.lp(top = 12))
        val own = Recovery.folder().path
        background({
            val roots = Cleaner.volumes(host).mapNotNull { it.dir }
            Recovery.scan(roots, stop).filter { !it.file.path.startsWith(own) }
        }) { r ->
            if (stop.get() || scanning !== stop) return@background
            scanning = null
            scanned = true
            found = r.getOrDefault(emptyList())
            render()
        }
    }

    private fun render() {
        list.removeAllViews()
        if (found.isEmpty()) {
            hero.status("Done", R.color.good)
            hero.title.text = "Nothing found"
            hero.sub.text = "No deleted items to recover"
            hero.hideAction()
            fillMosaic(emptyList())
            return
        }
        var first = true
        for (kind in Recovery.Kind.values()) {
            val items = found.filter { it.kind == kind }
            if (items.isEmpty()) continue
            list.addView(ui.row {
                addView(ui.column {
                    addView(ui.text(15f, color(R.color.ink), ui.medium) { text = kind.title })
                    addView(ui.text(12f, color(R.color.ink_soft)) { text = "${count(items.size)} · ${fmtSize(items.sumOf { it.size })}" },
                        ui.lp(top = 2))
                }, ui.lp(w = 0, weight = 1f))
                addView(ui.smallPill("Select all") {
                    val all = items.all { it.checked }
                    items.forEach { it.checked = !all }
                    render()
                }, ui.lp(w = WRAP_CONTENT, start = 8))
            }, ui.lp(top = if (first) 12 else 22))
            first = false
            for (item in items.take(SHOWN_PER_KIND)) list.addView(row(item), ui.lp(top = 8))
            if (items.size > SHOWN_PER_KIND) list.addView(ui.text(12f, color(R.color.ink_soft)) {
                text = "+ ${items.size - SHOWN_PER_KIND} older ones. Select all includes them."
            }, ui.lp(top = 8))
        }
        updateHero()
    }

    private fun count(n: Int) = "%,d item".format(n) + if (n == 1) "" else "s"

    /** Shows the first four deleted pictures (read small, off the main thread); empty tiles keep the picture icon. */
    private fun fillMosaic(items: List<Recovery.Found>) {
        val pics = items.filter { it.image }.take(4)
        if (pics == mosaicOf) return
        mosaicOf = pics
        mosaic.clear()
        mosaic.view.contentDescription = if (pics.isEmpty()) null else "The first pictures found"
        if (pics.isEmpty()) return
        background({ pics.map { thumbnail(it) } }) { r ->
            if (mosaicOf !== pics) return@background
            r.getOrNull()?.forEachIndexed { i, bmp -> if (bmp != null) mosaic.showPicture(mosaic.tiles[i], bmp) }
        }
    }

    /** The card with results: how much was found, what's ticked, and Recover. */
    private fun updateHero() {
        val picked = found.filter { it.checked }
        if (recovering) hero.status("Copying", R.color.peach_dot) else hero.status("Found", R.color.good)
        fillMosaic(found)
        hero.title.text = count(found.size)
        hero.sub.text = fmtSize(found.sumOf { it.size }) + " · " +
            if (picked.isEmpty()) "tick the ones to recover" else "${picked.size} selected (${fmtSize(picked.sumOf { it.size })})"
        hero.action(if (recovering) "Copying…" else "Recover", R.drawable.ic_down,
            if (picked.isEmpty()) "Recover" else "Recover ${count(picked.size)}") { recover() }
        ui.setEnabled(hero.actionPill, !recovering && picked.isNotEmpty())
    }

    private fun row(item: Recovery.Found) = ui.row {
        background = ui.pressable(ui.rounded(color(R.color.surface), 18))
        setPadding(ui.dp(10), ui.dp(10), ui.dp(8), ui.dp(10))
        val picture = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(color(R.color.glass_strong), 12)
            clipToOutline = true
            setImageDrawable(ui.icon(if (item.image) R.drawable.ic_image else R.drawable.ic_file, color(R.color.ink_soft)))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        if (item.image) thumbs.execute {
            val bmp = thumbnail(item) ?: return@execute
            host.runOnUiThread { if (!host.isDestroyed) { picture.scaleType = ImageView.ScaleType.CENTER_CROP; picture.setImageBitmap(bmp) } }
        }
        addView(picture, ui.lp(w = ui.dp(48), h = ui.dp(48)))
        addView(ui.column {
            addView(ui.text(15f, color(R.color.ink), ui.medium) { text = item.name; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
            addView(ui.text(12f, color(R.color.ink_soft)) {
                text = "${fmtSize(item.size)} · ${dates.format(Date(item.modified))} · ${item.file.parentFile?.name ?: ""}"
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, ui.lp(top = 3))
        }, ui.lp(w = 0, weight = 1f, start = 12))
        val check = ImageView(context).apply { setPadding(ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5)) }
        fun toggle() { item.checked = !item.checked; ui.setCheck(check, item.checked); updateHero() }
        ui.setCheck(check, item.checked)
        check.contentDescription = "Select ${item.name}"
        check.setOnClickListener { toggle() }
        addView(check, ui.lp(w = ui.dp(36), h = ui.dp(36), start = 8))
        setOnClickListener { toggle() }
    }

    /** A small picture of [item], read at a reduced size so big photos don't fill the memory. */
    private fun thumbnail(item: Recovery.Found): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(item.file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 160 && bounds.outHeight / (sample * 2) >= 160) sample *= 2
        BitmapFactory.decodeFile(item.file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun recover() {
        val picked = found.filter { it.checked }
        if (picked.isEmpty() || recovering) return
        recovering = true
        hero.say("")
        updateHero()
        background({ Recovery.recover(host, picked) }) { r ->
            recovering = false
            val n = r.getOrDefault(0)
            picked.forEach { it.checked = false }
            render()
            hero.say(if (n == picked.size) "Recovered ${count(n)} to Download › Andromon › Recovered."
                else "Recovered $n of ${picked.size} to Download › Andromon › Recovered. The rest couldn't be copied: there may not be enough free space.")
        }
    }
}
