// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView

/**
 * Battery saver: Battery Saver as a switch, Deep sleep (Doze), the charging helper, the apps that
 * are awake right now, and per-app limits (App Standby bucket, background restriction). Opened
 * from the Battery screen. Every part says what it needs and is greyed out, with the reason, when
 * that isn't there. Figures the phone doesn't report are shown as "Not reported", never guessed.
 * The explanations are in Settings › User guide › Battery Saver and Deep sleep, and › Awake apps
 * and app limits (Guide.kt).
 */
internal class SaverScreen(host: MainActivity) : Screen(host) {

    override val name = "Saver"
    override val navIcon = R.drawable.ic_leaf
    override val navColor = R.color.bg

    private companion object {
        const val NEEDS = "Needs Shizuku, the Andromon helper or root"
        const val MAX_LIMIT_ROWS = 60
        const val MAX_AWAKE_ROWS = 25
    }

    private val rows by lazy { UiRows(host, ui) }
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { live(); handler.postDelayed(this, 2000) }
    }

    private var active: Privileged.Active? = null
    private var loading = false
    private var busy = false

    /** The big leaf button: switches Battery Saver (filled while it's on). */
    private val leaf by lazy { HeroVisuals.PowerButton(ui, R.drawable.ic_leaf) }
    private val hero by lazy { StatusHero(ui, visual = leaf.view, layout = StatusHero.Layout.SIDE, surface = StatusHero.Surface.HERO, visualDp = 92).also { softCard(ui, it) } }
    /** The card's main button: switches Battery Saver, or sets up access. */
    private lateinit var saverButton: TextView
    /** Battery Saver as last shown, so [live] notices when it changes elsewhere. */
    private var shownOn: Boolean? = null
    private lateinit var autoRow: UiRows.Row
    private lateinit var dozeRow: UiRows.Row
    private lateinit var dozeOffRow: UiRows.Row
    private lateinit var dozeNote: TextView
    private lateinit var current: Ui.Stat
    private lateinit var power: Ui.Stat
    private lateinit var chargeNote: TextView
    private lateinit var limitRow: UiRows.Row
    private lateinit var fullRow: UiRows.Row
    private lateinit var heatRow: UiRows.Row
    private lateinit var awakeNote: TextView
    private lateinit var awakeList: LinearLayout
    private lateinit var limitsNote: TextView
    private lateinit var limitsList: LinearLayout
    private lateinit var setup: View

    // Laid out like Memory: the soft lime card (the leaf, the dark button), then the parts.
    override fun build(): View = ui.column {
        addView(ui.topBar("Saver", { host.show("Battery") }, R.drawable.ic_snow, "Freezer") { host.show("Freezer") }.first)
        addView(hero.view, ui.lp(top = 16))
        saverButton = dashButton(ui, "Turn on Battery Saver", R.drawable.ic_leaf) {}
        hero.extra.addView(saverButton, ui.lp(top = 16))

        // Without full access: one line to set it up (Deep sleep and the app lists need it).
        val (box, label) = ui.insight(R.drawable.ic_key, color(R.color.peach)) { host.showSettings("privileged") }
        label.text = "Deep sleep and app lists need full access. Tap to set up."
        setup = box
        addView(setup, ui.lp(top = 12))

        addView(ui.glassCard(6) {
            autoRow = rows.value(this, R.drawable.ic_battery, "Turn on automatically", "") {
                val now = BatterySaver.autoLevel(host) ?: 0
                rows.pick("Turn Battery Saver on below", (BatterySaver.AUTO_CHOICES + now).distinct().sorted(), now,
                    { if (it == 0) "Never" else "$it%" }) { level ->
                    work({ BatterySaver.setAutoLevel(host, level) }) { e ->
                        if (e != null) rows.message("Battery Saver", "Couldn't change it: ${e.message}")
                    }
                }
            }
        }, ui.lp(top = 12))

        addView(ui.section("Deep sleep") {
            addView(Guide.button(host, ui, "saver"), ui.lp(w = WRAP_CONTENT))
        }, ui.lp(top = 26))
        addView(ui.glassCard(6) {
            dozeRow = rows.value(this, R.drawable.ic_moon, "Deep sleep now", "") { dozeNow() }
            dozeOffRow = rows.switch(this, R.drawable.ic_power, "When the screen turns off", "") { on ->
                BatterySaver.setDozeOnScreenOff(host, on)
                PowerWatch.sync(host); PowerWatch.refreshNotification(host)
                refresh()
            }
            dozeNote = rows.note(this, "")
        }, ui.lp(top = 12))

        addView(ui.section("Charging"), ui.lp(top = 26))
        addView(ui.row {
            current = ui.stat(color(R.color.glass), R.drawable.ic_bolt, "Current")
            power = ui.stat(color(R.color.glass), R.drawable.ic_plug, "Power")
            addView(current.box, ui.lp(w = 0, weight = 1f))
            addView(power.box, ui.lp(w = 0, weight = 1f, start = 12))
        }, ui.lp(top = 12))
        chargeNote = ui.text(12f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        addView(chargeNote, ui.lp(top = 8))
        addView(ui.glassCard(6) {
            limitRow = rows.value(this, R.drawable.ic_battery, "Charge limit reminder",
                "Notifies at this level; can't stop charging") {
                rows.pick("Remind me when charging reaches", BatterySaver.LIMIT_CHOICES, BatterySaver.chargeLimit(host),
                    { if (it == 0) "Off" else "$it%" }) { BatterySaver.setChargeLimit(host, it); alertsChanged(it > 0) }
            }
            fullRow = rows.switch(this, R.drawable.ic_check_circle, "Fully charged alert", "Notifies at 100%") { on ->
                BatterySaver.setFullAlert(host, on); alertsChanged(on)
            }
            heatRow = rows.switch(this, R.drawable.ic_thermo, "Overheating alert",
                "Notifies at ${BatterySaver.HOT_C.toInt()} °C, at most every 30 min") { on ->
                BatterySaver.setHeatAlert(host, on); alertsChanged(on)
            }
        }, ui.lp(top = 12))

        addView(ui.section("Awake now") {
            addView(Guide.button(host, ui, "saver_apps"), ui.lp(w = WRAP_CONTENT))
            addView(ui.circleButton(R.drawable.ic_refresh, "Refresh", 36) { load() }, ui.lp(w = WRAP_CONTENT, start = 8))
        }, ui.lp(top = 26))
        awakeNote = ui.text(13f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        addView(awakeNote, ui.lp(top = 12))
        awakeList = ui.column {}
        addView(awakeList, ui.lp(top = 4))

        addView(ui.section("App limits") {
            addView(Guide.button(host, ui, "saver_apps"), ui.lp(w = WRAP_CONTENT))
        }, ui.lp(top = 26))
        limitsNote = ui.text(13f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        addView(limitsNote, ui.lp(top = 12))
        limitsList = ui.column {}
        addView(limitsList, ui.lp(top = 4))
    }

    override fun onShow() {
        handler.removeCallbacks(tick)
        handler.post(tick)
        refresh()
        load()
    }

    override fun onHide() = handler.removeCallbacks(tick)

    // Back returns to the screen the Saver was opened from (Battery, or Tools from a notification).
    override fun onBack(): Boolean = false

    override fun onPermissionsResult() = refresh()

    // ---------- Battery Saver, Deep sleep, charging ----------

    /** Runs [task] off the main thread, then [done] with its error (null = fine) and refreshes. */
    private fun work(task: () -> Unit, done: (Throwable?) -> Unit) {
        if (busy) return
        busy = true
        background({ task(); Thread.sleep(500) }) { r ->
            busy = false
            done(r.exceptionOrNull())
            refresh()
        }
    }

    private fun canSwitchSaver() = BatterySaver.canWriteSecure(host) || active != null

    private fun toggleSaver() {
        if (busy) return
        val want = !BatterySaver.saverOn(host)
        hero.say("")
        work({ BatterySaver.setSaver(host, want) }) { e ->
            when {
                e != null -> hero.say("Couldn't switch it: ${e.message}")
                BatterySaver.saverOn(host) == want -> {}
                want && Phone.battery(host).charging -> hero.say("Android keeps it off while charging. Unplug and try again.")
                else -> rows.message("Battery Saver",
                    "This phone didn't follow the setting. Some makers use their own power saving mode: use Android's own switch.",
                    "Open Android's setting") { runCatching { host.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) } }
            }
        }
        refresh() // shows "Switching…" until it's done
    }

    private fun dozeNow() {
        val lift = BatterySaver.dozeForced(host)
        fun go() = work({ BatterySaver.doze(host, !lift) }) { e ->
            if (e != null) rows.message("Deep sleep", if (e is ShellHelperClient.Unavailable) "$NEEDS. ${Privileged.HOW_TO}" else "Android answered: ${e.message}")
        }
        if (lift) { go(); return }
        AlertDialog.Builder(host)
            .setTitle("Deep sleep now?")
            .setMessage("Apps lose network access and can't wake the phone, even with the screen on. Notifications and " +
                "syncing arrive late; calls, SMS and alarms still come through.\n\nEnds when you turn the screen on, " +
                "or after ten minutes if it never goes off.")
            .setPositiveButton("Deep sleep") { _, _ -> go() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun alertsChanged(turnedOn: Boolean) {
        // The alerts are notifications: explain and ask, also when notifications were turned off in Android's settings.
        if (turnedOn) Perms.ensure(host, Perms.NOTIFICATIONS,
            "Charging alerts arrive as notifications. Allow notifications so the battery-full and temperature alerts can appear.")
        PowerWatch.sync(host); PowerWatch.refreshNotification(host)
        refresh()
    }

    private fun refresh() {
        val on = BatterySaver.saverOn(host)
        val can = canSwitchSaver()
        val level = BatterySaver.autoLevel(host)
        shownOn = on
        hero.title.text = if (on) "Battery Saver on" else "Battery Saver off"
        hero.sub.text = when {
            !can -> "Needs permission to switch it"
            on -> "Limiting background activity and syncing"
            Phone.battery(host).charging -> "Android keeps it off while charging"
            level != null && level > 0 -> "Turns on below $level%"
            else -> "Limits background activity to save power"
        }
        val (label, dot) = when {
            active != null -> "Full access" to R.color.good
            can -> "Saver only" to R.color.peach_dot
            else -> "No access" to R.color.danger
        }
        hero.status(label, dot)
        // Without any access the button sets it up; otherwise it switches Battery Saver.
        if (can) {
            hero.hideAction()
            leaf.set(on, !busy, if (on) "Turn Battery Saver off" else "Turn Battery Saver on") { toggleSaver() }
            setDashButton(ui, saverButton, when { busy -> "Switching…"; on -> "Turn off Battery Saver"; else -> "Turn on Battery Saver" },
                R.drawable.ic_leaf) { toggleSaver() }
            ui.setEnabled(saverButton, !busy)
        } else {
            hero.hideAction()
            leaf.set(false, true, "Set up access to switch Battery Saver") { host.showSettings("privileged") }
            setDashButton(ui, saverButton, "Set up access", R.drawable.ic_key) { host.showSettings("privileged") }
            ui.setEnabled(saverButton, true)
        }
        hero.detail("")
        setup.visibility = if (active == null && can) View.VISIBLE else View.GONE

        autoRow.value?.text = when (level) { null -> "Not readable"; 0 -> "Never"; else -> "Below $level%" }
        autoRow.available(can, ui, "Needs permission (Set up above)", "Android's own setting")

        val privileged = active != null
        val forced = BatterySaver.dozeForced(host)
        dozeRow.value?.text = if (forced) "Lift" else "Start"
        dozeRow.available(privileged, ui, "Needs full access",
            if (forced) "Forced now. Tap to lift it." else "Doze at once, until the screen turns on")
        dozeOffRow.switch?.isChecked = BatterySaver.dozeOnScreenOff(host)
        dozeOffRow.available(privileged || BatterySaver.dozeOnScreenOff(host), ui, "Needs full access",
            "Doze each time the screen goes off")
        dozeNote.text = if (!privileged && BatterySaver.dozeOnScreenOff(host)) "Not working right now: needs full access." else ""
        dozeNote.visibility = if (dozeNote.text.isEmpty()) View.GONE else View.VISIBLE

        val limit = BatterySaver.chargeLimit(host)
        limitRow.value?.text = if (limit == 0) "Off" else "$limit%"
        fullRow.switch?.isChecked = BatterySaver.fullAlert(host)
        heatRow.switch?.isChecked = BatterySaver.heatAlert(host)
        live()
    }

    /** Current and estimated power, every two seconds while the screen is open. */
    private fun live() {
        val b = Phone.battery(host)
        val c = BatterySaver.charge(host, b)
        val ma = c.milliAmps
        current.caption.text = if (b.charging) "Charging current" else "Battery current"
        current.value.text = if (ma == null) "Not reported" else ui.withUnit("%+.0f".format(ma), "mA")
        current.value.textSize = if (ma == null) 16f else 24f
        power.caption.text = if (b.charging) "Charging power" else "Power draw"
        power.value.text = c.watts?.let { ui.withUnit("%.1f".format(it), "W") } ?: "Not reported"
        power.value.textSize = if (c.watts == null) 16f else 24f
        chargeNote.text = when {
            ma == null -> "This phone doesn't report the battery current."
            b.charging -> "Estimate at the battery" + (b.voltageMv?.let { ", %.2f V".format(it / 1000f) } ?: "")
            else -> "Estimate. Plug in to see the charging speed."
        }
        if (shownOn != BatterySaver.saverOn(host) && !busy) refresh()
    }

    // ---------- lists ----------

    private class Awake(val pkg: String, val label: String, val icon: Drawable?, val what: String, val locked: Boolean, val keep: Boolean)
    private class Limit(val pkg: String, val label: String, val icon: Drawable?, val bucket: Int?, val restricted: Boolean?, val mah: Float?)
    private class Loaded(val active: Privileged.Active?, val awake: List<Awake>, val awakeError: String?,
                         val limits: List<Limit>, val haveUse: Boolean, val haveBuckets: Boolean)

    private fun load() {
        if (loading) return
        loading = true
        background({
            val how = Privileged.active(host)
            val pm = host.packageManager
            var awake = emptyList<Awake>()
            var awakeError: String? = null
            if (how != null) try {
                val running = RamManager.load(host)
                val locks = runCatching { BatterySaver.wakeLocks(host) }.getOrDefault(emptyList()).filter { it.pkg != null }.groupBy { it.pkg!! }
                awake = running.filter { !it.system || it.pkg in locks }
                    .filter { it.pkg in locks || (it.state != RamManager.State.ACTIVE && it.state != RamManager.State.CACHED) }
                    .map { app ->
                        val held = locks[app.pkg]
                        val what = if (held != null) "Keeps the phone awake: " + held.take(2).joinToString(", ") { it.tag.take(40) }
                        else "${app.state.label} in the background · ${fmtSize(app.bytes)}"
                        Awake(app.pkg, app.label, app.icon, what, held != null, app.keepRunning)
                    }.sortedByDescending { it.locked }
            } catch (e: Exception) { awakeError = e.message ?: e.javaClass.simpleName }

            val use = if (how != null) runCatching { BatteryUse.load(host) }.getOrNull() else null
            val mah = use?.apps?.mapNotNull { a -> a.pkg?.let { it to a.mah } }?.toMap() ?: emptyMap()
            val buckets = if (how != null && Build.VERSION.SDK_INT >= 28) runCatching { BatterySaver.buckets(host) }.getOrNull() else null
            val limits = pm.getInstalledApplications(0)
                .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != host.packageName && it.enabled }
                .map { ai ->
                    Triple(ai, mah[ai.packageName], runCatching { ai.loadLabel(pm).toString() }.getOrDefault(ai.packageName))
                }
                .sortedWith(compareByDescending<Triple<ApplicationInfo, Float?, String>> { it.second ?: -1f }.thenBy { it.third.lowercase() })
                .take(MAX_LIMIT_ROWS)
                .map { (ai, m, label) ->
                    Limit(ai.packageName, label, runCatching { ai.loadIcon(pm) }.getOrNull(), buckets?.get(ai.packageName),
                        BatterySaver.restricted(host, ai.packageName, ai.uid), m)
                }
            Loaded(how, awake, awakeError, limits, use != null && mah.isNotEmpty(), buckets != null)
        }) { r ->
            loading = false
            val d = r.getOrNull()
            if (d == null) { setAwakeNote("Couldn't load: ${r.exceptionOrNull()?.message}"); return@background }
            active = d.active
            refresh()
            showAwake(d)
            showLimits(d)
        }
    }

    private fun appRow(icon: Drawable?, label: String, sub: String, trailing: LinearLayout.() -> Unit, onClick: () -> Unit) = ui.row {
        background = ui.pressable(ui.rounded(color(R.color.surface), 18))
        setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
        addView(ImageView(context).apply { setImageDrawable(icon?.constantState?.newDrawable(resources) ?: icon) }, ui.lp(w = ui.dp(42), h = ui.dp(42)))
        addView(ui.column {
            addView(ui.text(15f, color(R.color.ink), ui.medium) { text = label; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            addView(ui.text(12f, color(R.color.ink_soft)) { text = sub; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, ui.lp(top = 3))
        }, ui.lp(w = 0, weight = 1f, start = 14))
        trailing()
        setOnClickListener { onClick() }
    }

    private fun showAwake(d: Loaded) {
        awakeList.removeAllViews()
        setAwakeNote(when {
            d.active == null -> "Needs full access."
            d.awakeError != null -> "Couldn't read it: ${d.awakeError}"
            d.awake.isEmpty() -> "Nothing is keeping the phone awake right now."
            else -> ""
        })
        for (a in d.awake.take(MAX_AWAKE_ROWS)) awakeList.addView(appRow(a.icon, a.label, a.what, {
            if (a.keep) addView(ui.text(12f, color(R.color.ink_soft)) { text = "Needed" }, ui.lp(w = WRAP_CONTENT, start = 8))
            else addView(ui.pill("Stop", color(R.color.glass_strong), color(R.color.danger)) { stop(a) }.apply {
                minHeight = ui.dp(36); textSize = 13f; contentDescription = "Stop ${a.label}"
            }, ui.lp(w = WRAP_CONTENT, start = 8))
        }) { awakeMenu(a) }, ui.lp(top = 8))
    }

    private fun setAwakeNote(t: String) {
        awakeNote.text = t
        awakeNote.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun stop(a: Awake) {
        setAwakeNote("Stopping ${a.label}…")
        work({ Privileged.freeze(host, a.pkg) }) { e ->
            if (e != null) rows.message("Stop", "Couldn't stop ${a.label}: ${e.message}")
            load()
        }
    }

    private fun awakeMenu(a: Awake) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (!a.keep) {
            items += "Stop now" to { stop(a) }
            items += "Always freeze it (Freezer)" to {
                Freezer.setMode(host, a.pkg, Freezer.Mode.ALWAYS)
                rows.message("Freezer", "${a.label} is now set to “Always” in the Freezer: it is stopped each time you freeze.",
                    "Open Freezer") { host.show("Freezer") }
            }
        }
        items += "App info" to { appInfo(a.pkg) }
        AlertDialog.Builder(host).setTitle(a.label)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("Close", null).show()
    }

    private fun appInfo(pkg: String) {
        runCatching { host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
    }

    private fun showLimits(d: Loaded) {
        limitsList.removeAllViews()
        limitsNote.text = when {
            d.active == null -> "By name. Battery use and buckets need full access."
            Build.VERSION.SDK_INT < 28 -> "By name. Buckets need Android 9 or later."
            d.haveUse -> "Biggest battery users since the last full charge first."
            else -> "By name: Android gave no battery figures."
        }
        for (l in d.limits) {
            val parts = ArrayList<String>()
            parts += l.bucket?.let { BatterySaver.Bucket.of(it)?.label ?: "Bucket $it" } ?: if (d.haveBuckets) "No bucket" else "Bucket not readable"
            when (l.restricted) { true -> parts += "background restricted"; null -> parts += "restriction not readable"; else -> {} }
            l.mah?.let { parts += (if (it >= 10f) "%.0f mAh" else "%.1f mAh").format(it) }
            limitsList.addView(appRow(l.icon, l.label, parts.joinToString(" · "), {
                addView(ui.iconView(R.drawable.ic_chevron_right, color(R.color.ink_faint)), ui.lp(w = ui.dp(20), h = ui.dp(20), start = 4))
            }) { limitMenu(l) }, ui.lp(top = 8))
        }
    }

    private fun limitMenu(l: Limit) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun change(what: String, task: () -> Unit) {
            if (active == null) { rows.message(what, "$NEEDS. ${Privileged.HOW_TO}", "Open Settings") { host.showSettings("privileged") }; return }
            work(task) { e ->
                if (e != null) rows.message(what, "Android answered: ${e.message}")
                load()
            }
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val choices = buildList {
                add(BatterySaver.Bucket.ACTIVE); add(BatterySaver.Bucket.RARE)
                if (Build.VERSION.SDK_INT >= 31) add(BatterySaver.Bucket.RESTRICTED)
            }
            for (b in choices) items += ((if (l.bucket == b.code) "● " else "○ ") + "Bucket: ${b.label}") to {
                change("Standby bucket") {
                    val out = BatterySaver.setBucket(host, l.pkg, b)
                    if (out.contains("Error", ignoreCase = true) || out.contains("Exception")) throw java.io.IOException(out.take(200))
                }
            }
        }
        if (l.restricted != null) items += (if (l.restricted) "Allow background activity again" else "Restrict background activity") to {
            change("Background restriction") { BatterySaver.setRestricted(host, l.pkg, !l.restricted) }
        }
        items += "App info" to { appInfo(l.pkg) }
        AlertDialog.Builder(host).setTitle(l.label)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("Close", null).show()
    }

}
