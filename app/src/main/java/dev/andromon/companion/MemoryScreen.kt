// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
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
 * RAM usage with a live one-minute chart, plus the RAM manager: the apps in memory, how much each
 * uses and whether it's in use, with Stop per app and "Free memory" for everything in the background.
 *
 * Seeing and stopping other apps needs shell or root rights, which [ShellHelper] provides once
 * Andromon (PC) or `su` has started it. Without it the screen explains how to turn it on, and on
 * Android 13 and older still offers the old "Boost" (killBackgroundProcesses).
 *
 * Laid out as a dashboard: a soft lime card (like Transfer) with the RAM ring, the main button (Free memory / Boost)
 * and a strip of figures, then the chart, the figures in full, and the running apps (the RAM
 * manager, or how to turn it on), one under the other.
 */
internal class MemoryScreen(host: MainActivity) : Screen(host) {

    override val name = "Memory"
    override val navIcon = R.drawable.ic_memory
    override val navColor = R.color.bg

    private val am = host.getSystemService(ActivityManager::class.java)
    private val canBoost = Build.VERSION.SDK_INT < 34
    private val samples = ArrayList<Float>()
    private val handler = Handler(Looper.getMainLooper())
    private var ticks = 0
    private val tick = object : Runnable {
        override fun run() {
            sample()
            // Look for the helper every 3 s until it's there (Andromon may turn it on any moment),
            // then refresh the app list every 10 s.
            if (helper == null && ticks % 3 == 0) checkHelper()
            else if (helper != null && ticks % 10 == 0) loadApps()
            ticks++
            handler.postDelayed(this, 1000)
        }
    }

    /** RAM in use as a ring, its figure inside, beside the words. */
    private val ram by lazy { HeroVisuals.ringBadge(ui, StatusHero.Surface.HERO, strokeDp = 11f, figureSp = 20f) }
    private val hero by lazy { StatusHero(ui, visual = ram.view, layout = StatusHero.Layout.SIDE, surface = StatusHero.Surface.HERO, visualDp = 104).also { softCard(ui, it) } }
    private lateinit var chart: LineChart
    /** The card's main button: Free memory, Boost, or Set up full access. */
    private lateinit var mainButton: TextView
    /** Free, average and peak over the last minute, swap in use. */
    private lateinit var strip: List<TextView>
    private lateinit var overview: LinearLayout
    private lateinit var appsTab: LinearLayout
    private lateinit var appsCount: TextView
    // Overview › Details
    private lateinit var dTotal: TextView
    private lateinit var dAvail: TextView
    private lateinit var dUsed: TextView
    private lateinit var dThreshold: TextView
    private lateinit var dSwap: TextView
    private lateinit var dLow: TextView

    // RAM manager
    /** The running helper (protocol version, runs as root), or null when it isn't running. */
    private var helper: Pair<Int, Boolean>? = null
    /** Which backend that is (Shizuku, Andromon helper, root), for the note under the list. */
    @Volatile private var access: Privileged.Active? = null
    private var checking = false
    private var loading = false
    private var busy = false
    private var running: List<RunningApp> = emptyList()
    private var showSystem = false
    private lateinit var manager: LinearLayout
    private lateinit var chipApps: TextView
    private lateinit var chipAll: TextView
    private lateinit var appsNote: TextView
    private lateinit var appsList: LinearLayout
    private lateinit var unlock: LinearLayout
    private lateinit var unlockNote: TextView
    private var rootBtn: TextView? = null

    // The explanations are in Settings › User guide › Running apps and freeing memory (Guide.kt).
    override fun build(): View = ui.column {
        addView(ui.topBar("Memory", host::goHome).first)
        addView(hero.view, ui.lp(top = 16))
        mainButton = dashButton(ui, "Boost", R.drawable.ic_bolt) {}
        hero.extra.addView(mainButton, ui.lp(top = 16))
        val (stripRow, values) = figureStrip(ui, listOf("Free", "Average", "Peak", "Swap"))
        strip = values
        hero.extra.addView(stripRow, ui.lp(top = 16))
        refreshAction()

        overview = ui.column {
            addView(ui.glassCard(16) {
                addView(ui.row {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.text(17f, color(R.color.ink), ui.medium) { text = "Last minute" }, ui.lp(w = 0, weight = 1f))
                    addView(View(context).apply { background = ui.circle(color(R.color.green_dot)) }, ui.lp(w = ui.dp(8), h = ui.dp(8)))
                    addView(ui.text(13f, color(R.color.ink_soft)) { text = "Live" }, ui.lp(w = WRAP_CONTENT, start = 6))
                })
                chart = LineChart(context).apply {
                    minSpan = 6f; fill = true
                    marker = color(R.color.marker)
                    colors(color(R.color.chart), color(R.color.glass_strong), color(R.color.surface))
                }
                addView(chart, ui.lp(h = ui.dp(130), top = 12))
                addView(ui.row {
                    addView(ui.text(12f, color(R.color.ink_soft)) { text = "1 min ago" }, ui.lp(w = 0, weight = 1f))
                    addView(ui.text(12f, color(R.color.ink_soft)) { text = "now" }, ui.lp(w = WRAP_CONTENT))
                }, ui.lp(top = 6))
            })
            addView(ui.glassCard(16) {
                addView(ui.text(17f, color(R.color.ink), ui.medium) { text = "Details" })
                fun kv(label: String): TextView { val (r, v) = ui.keyValue(label); addView(r, ui.lp(top = 12)); return v }
                dTotal = kv("Usable total")
                dAvail = kv("Available")
                dUsed = kv("In use")
                dThreshold = kv("Android closes apps below")
                dSwap = kv("Swap (zRAM)")
                dLow = kv("Running low")
            }, ui.lp(top = 12))
        }
        addView(overview, ui.lp(top = 16))

        appsTab = ui.column {
            addView(ui.row {
                gravity = Gravity.CENTER_VERTICAL
                appsCount = ui.text(20f, color(R.color.ink), ui.medium) { text = "Running apps" }
                addView(appsCount, ui.lp(w = 0, weight = 1f))
            })
            manager = buildManager()
            addView(manager, ui.lp(top = 12))
            unlock = buildUnlock()
            addView(unlock, ui.lp(top = 12))
        }
        addView(appsTab, ui.lp(top = 26))
        showManager(false)
    }

    /** Free memory with full access; Boost on Android 13 and older without it; else the way to full access. */
    private fun refreshAction() {
        hero.hideAction()
        when {
            helper != null -> setDashButton(ui, mainButton, if (busy) "Freeing…" else "Free memory", R.drawable.ic_bolt) { freeMemory() }
            canBoost -> setDashButton(ui, mainButton, if (busy) "Boosting…" else "Boost memory", R.drawable.ic_bolt) { boost() }
            else -> setDashButton(ui, mainButton, "Set up full access", R.drawable.ic_lock) { host.showSettings("privileged") }
        }
        mainButton.alpha = if (busy) 0.6f else 1f
    }

    private fun say(text: String) = hero.say(text)

    // ---------- RAM manager (helper running) ----------

    private fun buildManager() = ui.column {
        addView(ui.row {
            chipApps = ui.pill("Apps", 0, 0).apply { minHeight = ui.dp(36); textSize = 13f }
            chipAll = ui.pill("All", 0, 0).apply { minHeight = ui.dp(36); textSize = 13f }
            addView(chipApps, ui.lp(w = WRAP_CONTENT))
            addView(chipAll, ui.lp(w = WRAP_CONTENT, start = 8))
            addView(ui.spacer(), ui.lp(w = 0, weight = 1f))
            addView(Guide.button(host, ui, "memory"), ui.lp(w = WRAP_CONTENT))
            addView(ui.circleButton(R.drawable.ic_refresh, "Refresh", 36) { loadApps() }, ui.lp(w = WRAP_CONTENT, start = 8))
        })
        appsList = ui.column {
            background = ui.rounded(color(R.color.glass), 22)
            setPadding(ui.dp(14), ui.dp(4), ui.dp(10), ui.dp(4))
        }
        addView(appsList, ui.lp(top = 12))
        appsNote = ui.text(13f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        addView(appsNote, ui.lp(top = 10))
    }

    private fun renderApps() {
        val system = running.count { it.system }
        val apps = running.size - system
        fun chip(tv: TextView, label: String, on: Boolean, all: Boolean) =
            if (on) ui.stylePill(tv, label, color(R.color.fab), color(R.color.on_fab)) { showSystem = all; renderApps() }
            else ui.stylePill(tv, label, color(R.color.surface), color(R.color.ink)) { showSystem = all; renderApps() }
        chip(chipApps, "Apps ($apps)", !showSystem, false)
        chip(chipAll, "All (${running.size})", showSystem, true)

        val shown = if (showSystem) running else running.filter { !it.system }
        appsCount.text = if (running.isEmpty()) "Running apps" else "Running apps (${shown.size})"
        appsList.removeAllViews()
        shown.forEachIndexed { i, app ->
            if (i > 0) appsList.addView(View(host).apply { setBackgroundColor(color(R.color.line)) },
                LinearLayout.LayoutParams(-1, maxOf(1, ui.dp(0.5f))).apply { marginStart = ui.dp(56) })
            appsList.addView(appRow(app))
        }
        if (shown.isEmpty() && loading) appsList.addView(ui.skeletonList(4, 42, bg = color(R.color.surface), gapDp = 8), ui.lp(top = 10))
        if (shown.isEmpty() && !loading) appsList.addView(ui.text(14f, color(R.color.ink_soft)) {
            text = if (showSystem) "Nothing is running." else "No downloaded apps are in memory right now."
            setPadding(ui.dp(12), ui.dp(16), ui.dp(12), ui.dp(16))
        })
    }

    private fun appRow(app: RunningApp) = ui.row {
        gravity = Gravity.CENTER_VERTICAL
        background = ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 16))
        setPadding(0, ui.dp(10), 0, ui.dp(10))
        addView(ImageView(context).apply {
            setImageDrawable(app.icon?.constantState?.newDrawable(resources) ?: app.icon)
        }, ui.lp(w = ui.dp(42), h = ui.dp(42)))
        addView(ui.column {
            addView(ui.text(15f, color(R.color.ink), ui.medium) {
                text = app.label; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            val parts = mutableListOf(fmtSize(app.bytes), app.state.label)
            if (app.processes > 1) parts += "${app.processes} processes"
            addView(ui.text(12f, color(R.color.ink_soft)) {
                text = parts.joinToString(" · "); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, ui.lp(top = 3))
        }, ui.lp(w = 0, weight = 1f, start = 14))
        if (app.keepRunning) {
            addView(ui.text(12f, color(R.color.ink_soft)) { text = "Needed" }, ui.lp(w = WRAP_CONTENT, start = 8))
        } else {
            addView(ui.pill("Stop", color(R.color.glass_strong), color(R.color.danger)) { confirmStop(app) }.apply {
                minHeight = ui.dp(36); textSize = 13f
                contentDescription = "Stop ${app.label}"
            }, ui.lp(w = WRAP_CONTENT, start = 8))
        }
        setOnClickListener { openAppInfo(app.pkg) }
    }

    private fun confirmStop(app: RunningApp) {
        if (busy) return
        if (!app.system && app.state != RamManager.State.ACTIVE && app.state != RamManager.State.VISIBLE) { stop(app); return }
        val why = if (app.system) "${app.label} is part of the system. Stopping it can make some features misbehave until it starts again."
        else "${app.label} is open right now. Anything unsaved in it will be lost."
        AlertDialog.Builder(host)
            .setTitle("Stop ${app.label}?")
            .setMessage(why)
            .setPositiveButton("Stop") { _, _ -> stop(app) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Force stop: like App info › Force stop. The app starts again only when it's opened or called. */
    private fun stop(app: RunningApp) {
        busy = true
        say("Stopping ${app.label}…")
        background({
            val before = RamManager.availMem(host)
            RamManager.forceStop(host, app.pkg)
            Thread.sleep(700)
            RamManager.availMem(host) - before
        }) { r ->
            busy = false
            val freed = r.getOrNull()
            say(if (freed == null) "Couldn't stop ${app.label}: ${r.exceptionOrNull()?.message}"
            else "Stopped ${app.label}" + (if (freed > 10_000_000) ", freed ${fmtSize(freed)}." else "."))
            loadApps(keepNote = true)
        }
    }

    /** Closes every app in the background (not the one in use, not the keyboard or home screen). */
    private fun freeMemory() {
        if (busy) return
        busy = true
        refreshAction()
        background({
            val before = RamManager.availMem(host)
            RamManager.freeMemory(host)
            Thread.sleep(1500) // let the system reclaim the memory
            RamManager.availMem(host) - before
        }) { r ->
            busy = false
            refreshAction()
            val freed = r.getOrNull()
            say(when {
                freed == null -> "Couldn't free memory: ${r.exceptionOrNull()?.message}"
                freed < 20_000_000 -> "Already in good shape. Nothing more to free."
                else -> "Freed ${fmtSize(freed)}. Closed apps start again when you open them."
            })
            sample()
            loadApps(keepNote = true)
        }
    }

    private fun loadApps(keepNote: Boolean = false) {
        if (loading || helper == null) return
        loading = true
        if (running.isEmpty()) renderApps() // placeholder rows until the list arrives
        background({ RamManager.load(host) }) { r ->
            loading = false
            val list = r.getOrNull()
            if (list == null) {
                // The helper went away (phone restarted it, or it was stopped): back to the explanation.
                helper = null; showManager(false)
                return@background
            }
            running = list
            appsNote.text = helperNote() // results of Stop and Free memory show in the card above
            renderApps()
        }
    }

    /** Why the sizes add up to more than the RAM in use: Settings › User guide. */
    private fun helperNote(): String =
        "${running.size} in memory · full access ${access?.how() ?: "through the helper"} · tap one for App info"

    // ---------- turning it on (no helper) ----------

    /** Without full access: one line, Set up, and the guide for the why and how. */
    private fun buildUnlock() = ui.glassCard(16) {
        val (head, sub) = ui.cardHeader(R.drawable.ic_lock, "Full access") {
            addView(Guide.button(host, ui, "memory"), ui.lp(w = WRAP_CONTENT, start = 8))
            addView(ui.smallPill("Set up", filled = true) { host.showSettings("privileged") }, ui.lp(w = WRAP_CONTENT, start = 8))
        }
        sub.text = "To see and stop apps"
        addView(head)
        // Other ways, only where they apply: root, or stopping apps by hand on Android 14 and later.
        val more = ui.row {
            if (ShellHelperClient.hasSu()) {
                rootBtn = ui.smallPill("Use root") { startRoot() }
                addView(rootBtn, ui.lp(w = WRAP_CONTENT))
            }
            if (!canBoost) addView(ui.smallPill("Running services") { openDeveloperOptions() }, ui.lp(w = WRAP_CONTENT, start = if (childCount > 0) 8 else 0))
        }
        if (more.childCount > 0) addView(more, ui.lp(top = 12))
        unlockNote = ui.text(13f, color(R.color.ink_soft)) { visibility = View.GONE }
        addView(unlockNote, ui.lp(top = 10))
    }

    private fun startRoot() {
        val btn = rootBtn ?: return
        ui.setEnabled(btn, false)
        ui.setLabel(btn, "Waiting…")
        setUnlockNote("Allow Andromon Companion in your root app if it asks.")
        background({ ShellHelperClient.startWithRoot(host) }) { r ->
            ui.setEnabled(btn, true)
            ui.setLabel(btn, "Use root")
            if (r.getOrNull() == true) { setUnlockNote(""); checkHelper() }
            else setUnlockNote("Root wasn't granted" + (r.exceptionOrNull()?.message?.let { ": $it" } ?: "."))
        }
    }

    private fun setUnlockNote(t: String) {
        unlockNote.text = t
        unlockNote.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun checkHelper() {
        if (checking) return
        checking = true
        background({
            // Any privileged backend will do (Shizuku, the PC-started helper, root): see Privileged.
            Privileged.active(host).also { access = it }?.let { PrivilegedCommands.VERSION to it.root }
        }) { r ->
            checking = false
            val h = r.getOrNull()?.takeIf { it.first >= 1 }
            val was = helper
            helper = h
            if ((h != null) != (was != null)) showManager(h != null)
            if (h != null && was == null) loadApps()
        }
    }

    private fun showManager(on: Boolean) {
        manager.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) appsCount.text = "Running apps"
        unlock.visibility = if (on) View.GONE else View.VISIBLE
        refreshAction()
        if (on) { appsNote.text = ""; renderApps() }
    }

    private fun openAppInfo(pkg: String) {
        runCatching {
            host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        }
    }

    // ---------- memory figures ----------

    override fun onShow() {
        handler.removeCallbacks(tick)
        ticks = 0
        handler.post(tick)
    }

    override fun onHide() {
        handler.removeCallbacks(tick)
    }

    private fun memInfo() = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }

    private fun sample() {
        val m = memInfo()
        val used = m.totalMem - m.availMem
        val fraction = used.toFloat() / m.totalMem
        samples += fraction * 100
        if (samples.size > 60) samples.removeAt(0)
        chart.values = samples

        ram.ring.fraction = fraction
        ram.figure.text = "${(fraction * 100).toInt()}%"
        ram.view.contentDescription = "${(fraction * 100).toInt()}% of the memory in use"
        hero.title.text = "${String.format("%.1f", used / 1e9)} GB in use"
        hero.sub.text = "of ${String.format("%.0f", Math.ceil(m.totalMem / 1e9))} GB · ${fmtSize(m.availMem)} free"
        val (swapTotal, swapFree) = readSwap()
        hero.detail("")
        strip[0].text = fmtSize(m.availMem)
        strip[1].text = "${samples.average().toInt()}%"
        strip[2].text = "${samples.max().toInt()}%"
        strip[3].text = if (swapTotal > 0) fmtSize(swapTotal - swapFree) else "Off"
        dTotal.text = fmtSize(m.totalMem)
        dAvail.text = fmtSize(m.availMem)
        dUsed.text = "${fmtSize(used)} · ${(fraction * 100).toInt()}%"
        dThreshold.text = "${fmtSize(m.threshold)} free"
        dSwap.text = if (swapTotal > 0) "${fmtSize(swapTotal - swapFree)} of ${fmtSize(swapTotal)}" else "Off"
        dLow.text = if (m.lowMemory) "Yes" else "No"

        val (label, dot) = when {
            m.lowMemory -> "Low" to R.color.danger
            fraction < 0.7f -> "Normal" to R.color.good
            fraction < 0.85f -> "Busy" to R.color.peach_dot
            else -> "Full" to R.color.danger
        }
        hero.status(label, dot)
    }

    /** SwapTotal / SwapFree from /proc/meminfo, in bytes (zRAM on most phones). */
    private fun readSwap(): Pair<Long, Long> = try {
        val lines = File("/proc/meminfo").readLines()
        fun kb(key: String) = lines.firstOrNull { it.startsWith("$key:") }
            ?.filter { it.isDigit() }?.toLongOrNull()?.times(1024) ?: 0L
        kb("SwapTotal") to kb("SwapFree")
    } catch (_: Exception) {
        0L to 0L
    }

    /** Without the helper, on Android 13 and older: close background apps the old way. */
    @Suppress("DEPRECATION")
    private fun boost() {
        if (busy) return
        busy = true
        refreshAction()
        background({
            val before = memInfo().availMem
            val pm = host.packageManager
            val home = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                ?.activityInfo?.packageName
            val keyboard = Settings.Secure.getString(host.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')
            // Apps with a launcher icon, minus ourselves, the home screen and the keyboard.
            val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.toSet() - setOfNotNull(host.packageName, home, keyboard)
            apps.forEach { runCatching { am.killBackgroundProcesses(it) } }
            Thread.sleep(1500)
            memInfo().availMem - before
        }) { r ->
            busy = false
            refreshAction()
            val freed = r.getOrNull()
            say(when {
                freed == null -> "Boost failed: ${r.exceptionOrNull()?.message}"
                freed < 20_000_000 -> "Already in good shape. Nothing more to free."
                else -> "Freed ${fmtSize(freed)} by closing apps in the background."
            })
            sample()
        }
    }

    private fun openDeveloperOptions() {
        runCatching { host.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
    }
}
