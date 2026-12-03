// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView
import java.io.File

/**
 * Storage overview and cleaner: app caches (Android 11+, via the system's own confirmation),
 * thumbnails, temp/log files, empty folders, old APKs, duplicates and large files, on internal
 * storage and SD cards. Nothing is deleted until the user confirms.
 *
 * Laid out as a dashboard: a soft lime card (like Transfer) with the junk ring, Clean and a strip
 * of figures, then what to clean, then Storage (what fills the phone, SD cards, folder sizes).
 */
internal class CleanerScreen(host: MainActivity) : Screen(host) {

    override val name = "Cleaner"
    override val navIcon = R.drawable.ic_broom
    override val navColor = R.color.bg

    private companion object {
        const val REQ_STORAGE = 2
        const val REQ_CLEAR_CACHE = 7
        const val MAX_LISTED = 100
    }

    private var groups: List<JunkGroup> = emptyList()
    private var cacheGroup: JunkGroup? = null
    private var scanning = false
    private var cleaning = false
    /** Why the last scan failed, or null. */
    private var failure: String? = null
    private var autoScanned = false

    /** The junk ring: spins while scanning, then fills with the share of the junk that's ticked. */
    private val junkRing by lazy { HeroVisuals.ringBadge(ui, StatusHero.Surface.HERO, strokeDp = 11f, iconRes = R.drawable.ic_broom, iconDp = 34) }
    private val hero by lazy { StatusHero(ui, visual = junkRing.view, layout = StatusHero.Layout.SIDE, surface = StatusHero.Surface.HERO, visualDp = 104).also { softCard(ui, it) } }
    /** The card's main button: Clean (or Allow, without access to files). */
    private lateinit var cleanButton: TextView
    /** Junk found, selected, free space, storage used. */
    private lateinit var strip: List<TextView>
    private lateinit var junkTab: LinearLayout
    private lateinit var storageTab: LinearLayout
    private lateinit var usageRow: View
    private lateinit var resultsBox: LinearLayout
    private lateinit var groupList: LinearLayout

    private lateinit var storageUsed: TextView
    private lateinit var storageFree: TextView
    private lateinit var storageBar: LinearLayout
    private lateinit var legend: LinearLayout
    private lateinit var sdBox: LinearLayout

    // The explanations are in Settings › User guide › Cleaning junk (Guide.kt).
    override fun build(): View = ui.column {
        addView(ui.topBar("Cleaner", host::goHome, R.drawable.ic_refresh, "Scan again") { scan() }.first)
        addView(hero.view, ui.lp(top = 16))
        hero.detail.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE } // the folder being scanned
        cleanButton = dashButton(ui, "Clean", R.drawable.ic_broom) {}
        hero.extra.addView(cleanButton, ui.lp(top = 16))
        val (stripRow, values) = figureStrip(ui, listOf("Junk", "Selected", "Free", "Used"))
        strip = values
        hero.extra.addView(stripRow, ui.lp(top = 16))

        junkTab = ui.column {
            val (row, label) = ui.insight(R.drawable.ic_info, color(R.color.green_tile)) { openUsageAccess() }
            label.text = "Allow usage access to see app cache sizes"
            row.visibility = View.GONE
            usageRow = row
            addView(row, ui.lp().apply { bottomMargin = ui.dp(12) })
            addView(ui.row {
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text(20f, color(R.color.ink), ui.medium) { text = "What to clean" }, ui.lp(w = 0, weight = 1f))
                addView(Guide.button(host, ui, "cleaner"), ui.lp(w = WRAP_CONTENT, start = 8))
            })
            resultsBox = ui.column {
                groupList = ui.column {
                    background = ui.rounded(color(R.color.glass), 22)
                    setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
                }
                addView(groupList, ui.lp(top = 12))
            }
            addView(resultsBox)
            emptyNote = ui.text(14f, color(R.color.ink_soft)) {
                background = ui.rounded(color(R.color.glass), 22)
                setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(18))
                setLineSpacing(ui.dp(2).toFloat(), 1f)
            }
            addView(emptyNote, ui.lp(top = 12))
        }
        addView(junkTab, ui.lp(top = 22))

        storageTab = ui.column {
            addView(ui.text(20f, color(R.color.ink), ui.medium) { text = "Storage" })
            addView(storageCard(), ui.lp(top = 12))
            addView(ui.listPill(R.drawable.ic_folder, "Folder sizes") { host.show("Storage") }.first, ui.lp(top = 12))
        }
        addView(storageTab, ui.lp(top = 26))
        showHero()
    }

    private lateinit var emptyNote: TextView

    /** Sets the card's main button; null [onClick] hides it. */
    private fun mainAction(label: String, icon: Int?, enabled: Boolean = true, onClick: (() -> Unit)?) {
        hero.hideAction()
        if (onClick == null) { cleanButton.visibility = View.GONE; return }
        cleanButton.visibility = View.VISIBLE
        setDashButton(ui, cleanButton, label, icon, onClick)
        ui.setEnabled(cleanButton, enabled)
    }

    override fun onShow() {
        refreshStorage()
        val access = Cleaner.hasFileAccess(host)
        updateUsage()
        showHero()
        if (access && !autoScanned && !scanning) { autoScanned = true; scan() }
    }

    override fun onPermissionsResult() = onShow()

    override fun onActivityResult(requestCode: Int) {
        if (requestCode == REQ_CLEAR_CACHE) {
            refreshStorage()
            scan(keepNote = true)
        }
    }

    // ---------- status card ----------

    /** The card at the top: access, scanning, the junk found and how much of it is ticked (the bar), and Clean. */
    private fun showHero() {
        if (!::cleanButton.isInitialized) return
        val meter = junkRing.ring
        val listed = scanning || groups.isNotEmpty()
        resultsBox.visibility = if (listed) View.VISIBLE else View.GONE
        emptyNote.visibility = if (listed || (Cleaner.hasFileAccess(host) && failure == null && !autoScanned)) View.GONE else View.VISIBLE
        meter.busy = scanning
        when {
            !Cleaner.hasFileAccess(host) -> {
                hero.status("No access", R.color.danger)
                hero.title.text = "No access to files"
                hero.sub.text = "Allow it to look for junk"
                hero.detail("")
                meter.fraction = 0f
                mainAction("Allow access to files", R.drawable.ic_folder) { requestFileAccess() }
                strip[0].text = "–"; strip[1].text = "–"
                emptyNote.text = "Cleaner needs access to files to look for junk."
            }
            scanning -> {
                hero.status("Scanning", R.color.peach_dot)
                hero.title.text = "Scanning…"
                hero.sub.text = "Looking through your storage"
                meter.fraction = 0f
                mainAction("Scanning…", R.drawable.ic_broom, enabled = false) {}
                strip[0].text = "…"; strip[1].text = "…"
            }
            failure != null -> {
                hero.status("Failed", R.color.danger)
                hero.title.text = "Scan failed"
                hero.sub.text = failure
                hero.detail("")
                meter.fraction = 0f
                mainAction("Scan again", R.drawable.ic_refresh) { scan() }
                strip[0].text = "–"; strip[1].text = "–"
                emptyNote.text = "The scan failed: $failure"
            }
            groups.isEmpty() -> {
                hero.status("Tidy", R.color.good)
                hero.title.text = "No junk"
                hero.sub.text = "Nothing to clean"
                hero.detail("")
                meter.fraction = 1f
                mainAction("Scan again", R.drawable.ic_refresh) { scan() }
                strip[0].text = "0 B"; strip[1].text = "0 B"
                emptyNote.text = "No junk found. Your storage is tidy."
            }
            else -> {
                val total = groups.sumOf { it.size }
                val (files, cache, selected) = selection()
                val picked = files.size + (if (cache) 1 else 0)
                val items = groups.sumOf { it.items.size }
                hero.status(if (cleaning) "Cleaning" else "Junk found", R.color.peach_dot)
                hero.title.text = "${fmtSize(total)} junk"
                hero.sub.text = "${plural(items, "item")} found · ${plural(picked, "item")} ticked"
                hero.detail("")
                val share = if (total > 0) selected.toFloat() / total else 0f
                meter.fraction = share
                meter.contentDescription = "${Math.round(share * 100)}% of the junk selected"
                mainAction(when { cleaning -> "Cleaning…"; selected > 0 -> "Clean ${fmtSize(selected)}"; else -> "Clean" }, R.drawable.ic_broom,
                    enabled = !cleaning && (files.isNotEmpty() || cache)) { confirmClean() }
                strip[0].text = fmtSize(total); strip[1].text = fmtSize(selected)
            }
        }
    }

    // ---------- storage ----------

    /** Internal storage: one line, a bar split by what fills it, the parts, then SD cards. */
    private fun storageCard() = ui.glassCard(16) {
        addView(ui.row {
            storageUsed = ui.text(15f, color(R.color.ink), ui.medium) { text = "–"; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            addView(storageUsed, ui.lp(w = 0, weight = 1f))
            storageFree = ui.text(13f, color(R.color.ink_soft)) { maxLines = 1 }
            addView(storageFree, ui.lp(w = WRAP_CONTENT, start = 8))
        })
        storageBar = ui.row {
            background = ui.rounded(color(R.color.chip), 50)
            clipToOutline = true
        }
        addView(storageBar, ui.lp(h = ui.dp(10), top = 12))
        legend = ui.column()
        addView(legend, ui.lp(top = 4))
        sdBox = ui.column()
        addView(sdBox)
    }

    private fun refreshStorage() {
        background({
            val vols = Cleaner.volumes(host)
            val main = vols.first()
            Triple(vols, StorageBreakdown.of(host, main.total, main.free), main)
        }) { r ->
            val (vols, parts, main) = r.getOrNull() ?: return@background
            if (main.total <= 0) return@background
            val used = main.total - main.free
            val pct = (used * 100 / main.total).toInt()
            storageUsed.text = "$pct% used · ${fmtSize(used)} of ${fmtSize(main.total)}"
            storageFree.text = "${fmtSize(main.free)} free"
            strip[2].text = fmtSize(main.free)
            strip[3].text = "$pct%"
            storageBar.removeAllViews()
            var filled = 0f
            for (part in parts) {
                val f = part.bytes.toFloat() / main.total
                if (f <= 0f) continue
                filled += f
                storageBar.addView(View(host).apply { setBackgroundColor(color(part.color)) },
                    ui.lp(w = 0, h = LinearLayout.LayoutParams.MATCH_PARENT, weight = f))
            }
            storageBar.addView(ui.spacer(), ui.lp(w = 0, h = LinearLayout.LayoutParams.MATCH_PARENT, weight = (1f - filled).coerceAtLeast(0.001f)))
            storageBar.contentDescription = "$pct% used: " + parts.joinToString(", ") { "${it.name} ${fmtSize(it.bytes)}" }
            legend.removeAllViews()
            for (part in parts) {
                legend.addView(ui.row {
                    addView(View(host).apply { background = ui.rounded(color(part.color), 3) }, ui.lp(w = ui.dp(10), h = ui.dp(10)))
                    addView(ui.text(14f, color(R.color.ink)) { text = part.name }, ui.lp(w = 0, weight = 1f, start = 12))
                    addView(ui.text(14f, color(R.color.ink)) { text = fmtSize(part.bytes) }, ui.lp(w = WRAP_CONTENT))
                }, ui.lp(top = 10))
            }
            sdBox.removeAllViews()
            for (v in vols.drop(1)) {
                sdBox.addView(ui.column {
                    background = ui.rounded(color(R.color.glass_strong), 18)
                    setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(14))
                    addView(ui.row {
                        addView(ui.iconTile(R.drawable.ic_sd, color(R.color.cat_purple), color(R.color.purple_strong), 32, 18),
                            ui.lp(w = ui.dp(32), h = ui.dp(32)))
                        addView(ui.text(15f, color(R.color.ink), ui.medium) { text = v.name }, ui.lp(w = 0, weight = 1f, start = 10))
                        addView(ui.text(13f, color(R.color.ink_soft)) { text = "${fmtSize(v.free)} free of ${fmtSize(v.total)}" },
                            ui.lp(w = WRAP_CONTENT))
                    })
                    addView(Meter(context).apply {
                        colors(color(R.color.glass), color(R.color.magenta))
                        fraction = (v.total - v.free).toFloat() / v.total
                    }, ui.lp(h = ui.dp(8), top = 12))
                }, ui.lp(top = 14))
            }
        }
    }

    // ---------- access ----------

    private fun requestFileAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val pkg = Uri.fromParts("package", host.packageName, null)
            runCatching { host.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)) }
                .onFailure { host.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else {
            host.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE)
        }
    }

    // ---------- scan results ----------

    /** Looks for junk. [keepNote] keeps what Clean just did in the card (the scan after cleaning). */
    private fun scan(keepNote: Boolean = false) {
        if (scanning || !Cleaner.hasFileAccess(host)) return
        scanning = true
        failure = null
        if (!keepNote) hero.say("")
        groups = emptyList(); cacheGroup = null
        hero.detail("")
        showHero()
        groupList.removeAllViews()
        groupList.addView(ui.skeletonList(5, 40, bg = color(R.color.glass_strong), gapDp = 8))
        background({
            val found = Cleaner.scan(host) { where ->
                host.runOnUiThread { if (scanning) hero.detail(where) }
            }
            // Only the part Android's clear-cache screen can free; hidden when that's nothing.
            val cacheBytes = Cleaner.clearableCacheBytes(host)
            val cache = if (Build.VERSION.SDK_INT >= 30 && Prefs.ruleOn(host, "cache") && cacheBytes != 0L) {
                JunkGroup("cache", "App caches", "Android asks you to confirm", R.drawable.ic_cache, false, false).apply {
                    items += JunkItem(File(""), cacheBytes ?: 0L)
                }
            } else null
            cache to found
        }) { r ->
            scanning = false
            hero.detail("")
            r.onSuccess { (cache, found) ->
                cacheGroup = cache
                groups = listOfNotNull(cache) + found.filter { it.items.isNotEmpty() }
                showResults()
            }.onFailure {
                failure = it.message ?: it.javaClass.simpleName
                groupList.removeAllViews()
                showHero()
            }
            updateUsage()
        }
    }

    private fun showResults() {
        groupList.removeAllViews()
        for ((i, g) in groups.withIndex()) {
            if (i > 0) groupList.addView(View(host).apply { setBackgroundColor(color(R.color.line)) },
                LinearLayout.LayoutParams(-1, maxOf(1, ui.dp(0.5f))).apply { marginStart = ui.dp(60); marginEnd = ui.dp(8) })
            groupList.addView(groupView(g))
        }
        showHero()
    }

    private fun groupView(g: JunkGroup): View = ui.column {
        val check = ImageView(context)
        val sizeText = ui.text(14f, color(R.color.ink), ui.medium) { gravity = Gravity.END }
        val items = ui.column { visibility = if (g.expanded) View.VISIBLE else View.GONE }
        val chevron = if (g.listItems) ui.iconView(R.drawable.ic_expand, color(R.color.ink_soft)) else null

        fun refreshHeader() {
            val checked = g.items.count { it.checked }
            check.setImageDrawable(when {
                checked == 0 -> ui.icon(R.drawable.ic_dot_empty, color(R.color.ink_faint))
                checked == g.items.size -> ui.icon(R.drawable.ic_check_circle, color(R.color.magenta))
                else -> ui.icon(R.drawable.ic_check_circle, color(R.color.ink_faint)) // some ticked
            })
            sizeText.text = when {
                g.key == "cache" && g.size == 0L -> "–"
                g.key == "sdm_empty" -> plural(g.items.size, "folder")
                else -> fmtSize(g.size)
            }
            chevron?.rotation = if (g.expanded) 180f else 0f
        }

        val header = ui.row {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 18))
            setPadding(ui.dp(4), ui.dp(10), ui.dp(2), ui.dp(10))
            check.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            check.setOnClickListener {
                val on = g.items.any { !it.checked }
                g.items.forEach { it.checked = on }
                refreshHeader(); fillItems(g, items); showHero()
            }
            val (fg, bg) = groupColors(g.key)
            addView(ui.roundIcon(40, color(bg), g.icon, color(fg), 19), ui.lp(w = ui.dp(40), h = ui.dp(40)))
            addView(ui.column {
                addView(ui.text(15f, color(R.color.ink), ui.medium) { text = g.name; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(ui.text(13f, color(R.color.ink_soft)) {
                    text = when {
                        g.key == "cache" && !Cleaner.hasUsageAccess(host) -> "Size needs usage access"
                        g.key == "cache" && g.size == 0L -> "Size not reported on Android 11"
                        g.key == "cache" -> g.hint
                        g.key == "sdm_empty" -> "${plural(g.items.size, "folder")} · ${g.hint.lowercase()}"
                        g.key == "corpses" -> "${plural(g.items.size, "folder")} · ${g.hint.replaceFirstChar { it.lowercase() }}"
                        else -> "${plural(g.items.size, when {
                            g.items.all { it.recursive } -> "folder"
                            g.items.any { it.recursive } -> "item"
                            else -> "file"
                        })} · ${g.hint}"
                    }
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                }, ui.lp(top = 3))
            }, ui.lp(w = 0, weight = 1f, start = 12))
            addView(sizeText, ui.lp(w = WRAP_CONTENT, start = 8))
            chevron?.let { addView(it, ui.lp(w = ui.dp(20), h = ui.dp(20), start = 4)) }
            addView(check, ui.lp(w = ui.dp(34), h = ui.dp(34), start = 4))
            setOnClickListener {
                if (g.listItems) {
                    g.expanded = !g.expanded
                    items.visibility = if (g.expanded) View.VISIBLE else View.GONE
                    if (g.expanded) fillItems(g, items)
                    refreshHeader()
                } else check.performClick()
            }
        }
        addView(header)
        addView(items)
        if (g.expanded) fillItems(g, items)
        refreshHeader()
        // Keep the header in sync when single files are ticked.
        items.tag = Runnable { refreshHeader() }
    }

    private fun fillItems(g: JunkGroup, box: LinearLayout) {
        if (!g.listItems || !g.expanded) return
        box.removeAllViews()
        for (item in g.items.take(MAX_LISTED)) {
            val check = ImageView(host).apply { setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3)) }
            ui.setCheck(check, item.checked)
            box.addView(ui.row {
                background = ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 16))
                setPadding(ui.dp(60), ui.dp(8), ui.dp(12), ui.dp(8))
                addView(check, ui.lp(w = ui.dp(28), h = ui.dp(28)))
                addView(ui.column {
                    addView(ui.text(14f, color(R.color.ink)) {
                        text = item.file.name; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
                    })
                    addView(ui.text(12f, color(R.color.ink_soft)) {
                        text = item.note; maxLines = 1; ellipsize = TextUtils.TruncateAt.START
                    }, ui.lp(top = 2))
                }, ui.lp(w = 0, weight = 1f, start = 10))
                addView(ui.text(13f, color(R.color.ink_soft)) { text = fmtSize(item.size) }, ui.lp(w = WRAP_CONTENT, start = 8))
                setOnClickListener {
                    item.checked = !item.checked
                    ui.setCheck(check, item.checked)
                    (box.tag as? Runnable)?.run()
                    showHero()
                }
            })
        }
        if (g.items.size > MAX_LISTED) {
            box.addView(ui.text(13f, color(R.color.ink_soft)) {
                text = "+ ${g.items.size - MAX_LISTED} more (ticked with the group)"
                setPadding(ui.dp(90), ui.dp(8), ui.dp(12), ui.dp(8))
            })
        }
    }

    /** Icon colour and tile colour per junk group. */
    private fun groupColors(key: String) = when (key) {
        "cache" -> R.color.cat_blue to R.color.blue
        "sdm_thumbs", "sdm_screenshots" -> R.color.cat_teal to R.color.green
        "sdm_temp", "sdm_logs" -> R.color.danger to R.color.peach
        "sdm_empty" -> R.color.cat_yellow to R.color.yellow
        "sdm_apks" -> R.color.cat_green to R.color.green_tile
        "sdm_ads", "sdm_analytics" -> R.color.magenta to R.color.pink
        "sdm_linux", "sdm_mac", "sdm_windows", "sdm_trashed", "sdm_lostdir" -> R.color.cat_blue to R.color.sky
        "corpses" -> R.color.cat_salmon to R.color.salmon
        "dups" -> R.color.cat_purple to R.color.purple
        else -> R.color.cat_salmon to R.color.peach_tile
    }

    private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

    private fun selection(): Triple<List<JunkItem>, Boolean, Long> {
        val files = groups.filter { it.key != "cache" }.flatMap { g -> g.items.filter { it.checked } }
        val cache = cacheGroup?.items?.firstOrNull()?.checked == true && groups.contains(cacheGroup)
        val bytes = files.distinctBy { it.file.path }.sumOf { it.size } + (if (cache) cacheGroup!!.size else 0L)
        return Triple(files, cache, bytes)
    }

    private fun confirmClean() {
        val (files, cache, bytes) = selection()
        if (files.isEmpty() && !cache) return
        val message = buildString {
            if (files.size == 1) append("1 item will be deleted. It can't be recovered.")
            else if (files.isNotEmpty()) append("${files.size} files and folders will be deleted. They can't be recovered.")
            if (cache) {
                if (isNotEmpty()) append("\n\n")
                append("Android will then ask you to confirm clearing the cache of all apps.")
            }
        }
        AlertDialog.Builder(host)
            .setTitle(if (bytes > 0) "Clean ${fmtSize(bytes)}?" else "Clean now?")
            .setMessage(message)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clean") { _, _ -> clean(files, cache) }
            .show()
    }

    private fun clean(files: List<JunkItem>, cache: Boolean) {
        cleaning = true
        hero.say("")
        showHero()
        background({ Cleaner.delete(host, files) }) { r ->
            cleaning = false
            val (freed, failed) = r.getOrDefault(0L to files.size)
            val note = StringBuilder()
            if (files.isNotEmpty()) note.append("Freed ${fmtSize(freed)}.")
            if (failed > 0) note.append(" ${plural(failed, "item")} couldn't be deleted (in use or on a read-only SD card).")
            if (cache && Build.VERSION.SDK_INT >= 30) {
                // The system shows its own confirmation, then clears every app's cache.
                val opened = runCatching { host.startActivityForResult(Intent(StorageManager.ACTION_CLEAR_APP_CACHE), REQ_CLEAR_CACHE) }
                opened.exceptionOrNull()?.let { note.append(" App caches couldn't be cleared: ${it.message}") }
                hero.say(note.toString().trim())
                if (opened.isFailure) { refreshStorage(); scan(keepNote = true) }
            } else {
                hero.say(note.toString().trim())
                refreshStorage()
                scan(keepNote = true)
            }
        }
    }

    // ---------- usage access ----------

    /** The one note under the card: usage access, needed for the size of app caches (Android 11+). */
    private fun updateUsage() {
        val need = Build.VERSION.SDK_INT >= 30 && Cleaner.hasFileAccess(host) && !Cleaner.hasUsageAccess(host)
        usageRow.visibility = if (need) View.VISIBLE else View.GONE
    }

    private fun openUsageAccess() {
        if (Build.VERSION.SDK_INT >= 30 && !Cleaner.hasUsageAccess(host)) {
            runCatching {
                host.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,
                    Uri.fromParts("package", host.packageName, null)))
            }.onFailure { runCatching { host.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }
        }
    }
}
