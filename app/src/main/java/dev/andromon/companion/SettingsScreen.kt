// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Appearance, PC link, tool options, access the app has, and about. The last item in the bottom bar. */
internal class SettingsScreen(host: MainActivity) : Screen(host) {

    override val name = "Settings"
    override val navIcon = R.drawable.ic_settings
    override val navColor = R.color.bg

    private lateinit var themeValue: TextView
    private lateinit var accentValue: TextView
    private lateinit var textSizeValue: TextView
    private lateinit var contrastSwitch: Switch
    private lateinit var boldSwitch: Switch
    private lateinit var motionSwitch: Switch
    private lateinit var glowSwitch: Switch
    private lateinit var blurSwitch: Switch
    private lateinit var linkSwitch: Switch
    private lateinit var lockRow: UiRows.Row
    private lateinit var changePinRow: UiRows.Row
    private lateinit var biometricRow: UiRows.Row
    private lateinit var lockNote: TextView
    private lateinit var largeValue: TextView
    private lateinit var rulesValue: TextView
    private lateinit var dataSwitch: Switch
    private lateinit var autoSwitch: Switch
    private lateinit var filesValue: TextView
    private lateinit var usageValue: TextView
    private lateinit var notifyValue: TextView
    /** Debug builds only: shows or hides LeakCanary's "Leaks" icon on the home screen. */
    private var leaksSwitch: Switch? = null
    private lateinit var updateValue: TextView
    private lateinit var updateSwitch: Switch
    private val privileged by lazy { PrivilegedPanel(host) }
    /** A larger text size is chosen: rows show their whole subtitle instead of cutting it at two lines. */
    private val bigText = Prefs.textSize(host) != Prefs.TextSize.SYSTEM

    /** One page of Settings: a row on the first page that opens [box]. */
    private class Page(val key: String, val icon: Int, val title: String, val sub: String, val box: LinearLayout)

    companion object {
        /** Page to open the next time Settings is shown (a link from another screen, or the page that was open before a redraw). */
        var pending: String? = null
        /** The PC link lock's PIN pad (UnlockActivity): choose a PIN, check it before turning the lock off, change it. */
        private const val REQ_LOCK_ON = 7311
        private const val REQ_LOCK_OFF = 7312
        private const val REQ_CHANGE_PIN = 7313
        /** LeakCanary's launcher entry (the "Leaks" icon); only debug builds have it. */
        private const val LEAKS_LAUNCHER = "leakcanary.internal.activity.LeakLauncherActivity"
    }

    private val pages = mutableListOf<Page>()
    private var open: Page? = null
    private lateinit var title: TextView
    private lateinit var backBtn: View
    private lateinit var menu: LinearLayout
    private lateinit var menuSub: View

    /**
     * The first page lists the pages; a tap opens one in place, and Back (or the arrow beside the
     * title) returns to the list. Keeps every page short enough to need little or no scrolling.
     */
    override fun build(): View = ui.column {
        addView(ui.row {
            gravity = android.view.Gravity.CENTER_VERTICAL
            backBtn = ui.circleButton(R.drawable.ic_back, "Back to Settings") { showPage(null) }
            addView(backBtn, ui.lp(w = ui.dp(42), h = ui.dp(42)))
            title = ui.text(28f, color(R.color.ink), ui.light) {
                letterSpacing = -0.02f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                minimumHeight = ui.dp(42); gravity = android.view.Gravity.CENTER_VERTICAL
                if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            }
            addView(title, ui.lp(w = 0, weight = 1f, start = 2))
        })

        page("display", R.drawable.ic_moon, "Display", "Theme, text size, contrast, motion and blur") {
            addView(ui.glassCard(6) {
                themeValue = valueRow(R.drawable.ic_moon, "Theme", "Light, dark or the same as your phone") { pickTheme() }
                accentValue = valueRow(R.drawable.ic_palette, "Colour theme", "The accent colour of cards and charts. Matches Andromon on your computer unless you pick one") { pickAccent() }
                glowSwitch = switchRow(R.drawable.ic_sparkles, "Glow around the PC link card",
                    "A soft, moving colour glow while a computer is linked") { on -> Prefs.setLinkGlow(host, on) }
            }, ui.lp(top = 20))
            // Each of these redraws the app (like Theme), so the switches only act on a real change.
            addView(ui.section("Accessibility"), ui.lp(top = 26))
            addView(ui.glassCard(6) {
                textSizeValue = valueRow(R.drawable.ic_text_size, "Text size", "Makes the text in this app bigger") { pickTextSize() }
                contrastSwitch = switchRow(R.drawable.ic_contrast, "High contrast", "Grey text and thin lines become as dark as the main text") { on ->
                    if (on != Prefs.highContrast(host)) { Prefs.setHighContrast(host, on); redraw() }
                }
                boldSwitch = switchRow(R.drawable.ic_bold, "Bold text", "Heavier letters everywhere in the app") { on ->
                    if (on != Prefs.boldText(host)) { Prefs.setBoldText(host, on); redraw() }
                }
                motionSwitch = switchRow(R.drawable.ic_motion, "Reduce motion", "Gauges jump to their value and pages don't glide when they scroll") { on ->
                    Prefs.setReduceMotion(host, on)
                }
                valueRow(R.drawable.ic_accessibility, "Phone accessibility settings", "TalkBack, magnification, colour correction and more") {
                    runCatching { host.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }.text = ""
            }, ui.lp(top = 12))
            // Takes effect on every screen's next frame (PrivacyBlur.kt): no redraw needed.
            addView(ui.section("Privacy"), ui.lp(top = 26))
            addView(ui.glassCard(6) {
                blurSwitch = switchRow(R.drawable.ic_eye_off, "Blur personal data",
                    "Names, numbers, addresses and messages, so screenshots are safe to share") { on ->
                    PrivacyBlur.setEnabled(host, on)
                }
                UiRows(host, ui).note(this, "Tap a blurred value to see it for a few seconds.")
            }, ui.lp(top = 12))
        }

        page("link", R.drawable.ic_usb, "PC link", "When the link starts, its lock and its history") {
            addView(ui.glassCard(6) {
                linkSwitch = switchRow(R.drawable.ic_usb, "Start when the app opens",
                    "Andromon can still start the link over USB when this is off") { on ->
                    Prefs.setStartLinkOnOpen(host, on)
                }
                valueRow(R.drawable.ic_clock, "Clear link history", "Recent activity, PC link stats and the computers' names, kept on this phone for 30 days") {
                    AlertDialog.Builder(host)
                        .setTitle("Clear link history?")
                        .setMessage("Recent activity, the PC link figures in Stats and the names of the computers that connected will be removed from this phone.")
                        .setPositiveButton("Clear") { _, _ -> LinkStats.clear(host) }
                        .setNegativeButton("Cancel", null)
                        .show()
                }.text = ""
            }, ui.lp(top = 20))
            // The PC link lock (LinkLock.kt): a PIN, or a fingerprint or face, before a computer reads anything.
            addView(ui.section("Lock"), ui.lp(top = 26))
            addView(ui.glassCard(6) {
                val rows = UiRows(host, ui)
                lockRow = rows.switch(this, R.drawable.ic_lock, "Lock the PC link",
                    "Ask for your PIN or fingerprint before a computer can read anything") { on -> setLinkLock(on) }
                changePinRow = rows.value(this, R.drawable.ic_key, "Change PIN", "Asks for your current PIN or fingerprint first") {
                    host.startActivityForResult(UnlockActivity.intent(host, UnlockActivity.Mode.CHANGE), REQ_CHANGE_PIN)
                }
                biometricRow = rows.switch(this, R.drawable.ic_fingerprint, "Use fingerprint or face",
                    "Unlock without typing the PIN. The PIN always works too.") { on ->
                    LinkLock.setBiometric(host, on)
                    refresh()
                }
                lockNote = rows.note(this, "Each time the link starts, it stays locked until you unlock it on this phone. " +
                    "It then stays open until the link stops: Stop, 15 idle minutes or a restart.")
            }, ui.lp(top = 12))
        }

        page("tools", R.drawable.ic_broom, "Tools", "Cleaner rules, speed tests and automation") {
            addView(ui.glassCard(6) {
                rulesValue = valueRow(R.drawable.ic_broom, "Cleaning rules", "What the Cleaner looks for") { pickRules() }
                largeValue = valueRow(R.drawable.ic_big_file, "Large files", "Size from which the Cleaner lists a file") { pickLargeSize() }
                dataSwitch = switchRow(R.drawable.ic_speed, "Save data on speed tests",
                    "Always run the shorter test (about 35 MB), also on Wi‑Fi") { on -> Prefs.setSaveData(host, on) }
            }, ui.lp(top = 20))
            addView(ui.section("Automation"), ui.lp(top = 26))
            addView(ui.glassCard(6) {
                autoSwitch = switchRow(R.drawable.ic_bolt, "Let other apps control this app",
                    "Tasker, Automate and similar apps can switch the PC link, Wi‑Fi receive and the Freezer") { on ->
                    Prefs.setAutomation(host, on)
                }
                valueRow(R.drawable.ic_info, "How to use it", "The actions an automation app can send") { showAutomation() }.text = ""
            }, ui.lp(top = 12))
        }

        page("access", R.drawable.ic_lock, "Access", "Files, usage, notifications and permissions") {
            addView(ui.glassCard(6) {
                filesValue = valueRow(R.drawable.ic_folder, "All files access", "Lets the Cleaner scan your storage") {
                    openAppSetting(if (Build.VERSION.SDK_INT >= 30) Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION else null)
                }
                usageValue = valueRow(R.drawable.ic_apps, "Usage access", "Stats, app sizes and caches") {
                    openAppSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                }
                notifyValue = valueRow(R.drawable.ic_info, "Notifications", "PC link status and Wi‑Fi receive requests") {
                    runCatching {
                        host.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, host.packageName))
                    }.onFailure { openAppSetting(null) }
                }
                valueRow(R.drawable.ic_lock, "App permissions", "Messages, contacts, call log and more") { openAppSetting(null) }
                    .text = ""
            }, ui.lp(top = 20))
        }

        // Shizuku, the Andromon helper, root (PrivilegedPanel.kt)
        page("privileged", R.drawable.ic_key, "Privileged access", "Shizuku, the Andromon helper or root") {
            privileged.addTo(this)
        }

        // Feedback.kt: opens GitHub with the text and versions filled in; nothing is sent from the app.
        // The same page as the desktop app's Settings › Feedback.
        page("feedback", R.drawable.ic_message, "Feedback", "Report a bug or share an idea") {
            addView(ui.glassCard(6) {
                valueRow(R.drawable.ic_bug, "Report a bug", "Something doesn't work? Tell us what happened") { Feedback.bug(host) }.text = ""
                valueRow(R.drawable.ic_message, "Send feedback", "Ideas, likes and dislikes, as a discussion everyone can read and reply to") { Feedback.feedback(host) }.text = ""
                valueRow(R.drawable.ic_warning, "Crash reports", "Kept on this phone; you decide whether to share one") { CrashReports.show(host) }.text = ""
            }, ui.lp(top = 20))
            addView(ui.section("How it's sent"), ui.lp(top = 26))
            addView(ui.glassCard(6) {
                UiRows(host, ui).note(this, "Through GitHub, by you: the form opens github.com in your browser with your text filled in. " +
                    "Nothing is sent until you press Submit there, with your own GitHub account. No names, numbers or " +
                    "messages from this phone are included.")
            }, ui.lp(top = 12))
        }

        // Guide.kt: the how-to steps from the PC link and Transfer screens, kept here so those stay short.
        page("guide", R.drawable.ic_book, "User guide", "Connecting, sending and receiving files, privacy") {
            addView(Guide.build(host, ui), ui.lp(top = 20))
        }
        page("about", R.drawable.ic_info, "About", "Version, updates, your data and licences") {
            addView(ui.glassCard(6) {
                val version = runCatching { host.packageManager.getPackageInfo(host.packageName, 0).versionName }.getOrNull()
                valueRow(R.drawable.ic_desktop, "Andromon Companion", "Helper app for Andromon on your computer", null).text =
                    version?.let { "v$it (build ${BuildConfig.BUILD_NUMBER})" } ?: ""
                // Updates.kt: the newest release in Andromon_Releases (latest.json), installed only when the person agrees.
                updateValue = valueRow(R.drawable.ic_refresh, "Check for updates", "Looks for a newer version on GitHub") { checkUpdates() }
                updateSwitch = switchRow(R.drawable.ic_clock, "Check automatically",
                    "Once a day when the app opens. Nothing is installed without asking") { on -> Updates.setAuto(host, on) }
                valueRow(R.drawable.ic_info, "Welcome tour", "What the app does, in eight pages") { OnboardingActivity.open(host) }.text = ""
                valueRow(R.drawable.ic_shield, "Your data", "What the app reads and where it goes") { showPrivacy() }.text = ""
                valueRow(R.drawable.ic_lock, "Licence", "Free software under the GNU GPL version 3") { showLicence() }.text = "GPL-3.0"
                valueRow(R.drawable.ic_file, "Third-party notices", "SD Maid SE, SuperFreezZ, Exodus Privacy, the libraries, Poppins and Lucide icons") { showThirdParty() }.text = ""
            }, ui.lp(top = 20))
            // Only in debug builds, which include LeakCanary; release builds have no such icon.
            if (hasLeaksIcon()) {
                addView(ui.section("Developer"), ui.lp(top = 26))
                addView(ui.glassCard(6) {
                    leaksSwitch = switchRow(R.drawable.ic_apps, "Show Leaks icon on home screen",
                        "LeakCanary's memory-leak reports. Leaks are still reported in a notification when it's hidden.") { on ->
                        setLeaksIcon(on)
                    }
                }, ui.lp(top = 12))
            }
        }

        menu = ui.glassCard(6) {
            for (p in pages) valueRow(p.icon, p.title, p.sub) { showPage(p) }.text = ""
        }
        menuSub = ui.subtitle("Look, the PC link, tools, the access this app has and feedback")
        addView(menuSub, 1, ui.lp(top = 6))
        addView(menu, 2, ui.lp(top = 20))
        showPage(null)
    }

    /** Declares a page: built now, hidden until its row on the first page is tapped. */
    private fun LinearLayout.page(key: String, icon: Int, title: String, sub: String, content: LinearLayout.() -> Unit) {
        val box = ui.column(content).apply { visibility = View.GONE }
        pages += Page(key, icon, title, sub, box)
        addView(box)
    }

    /** Shows [page], or the list of pages when it is null. */
    private fun showPage(page: Page?) {
        open = page
        title.text = page?.title ?: "Settings"
        backBtn.visibility = if (page == null) View.GONE else View.VISIBLE
        title.setPadding(if (page == null) 0 else ui.dp(10), 0, 0, 0)
        menu.visibility = if (page == null) View.VISIBLE else View.GONE
        menuSub.visibility = menu.visibility
        for (p in pages) p.box.visibility = if (p === page) View.VISIBLE else View.GONE
        host.scrollToTop()
    }

    /** Redraws the whole app for a new look and comes back to the page that is open. */
    private fun redraw() {
        pending = open?.key
        host.recreate()
    }

    override fun onBack(): Boolean {
        if (open == null) return false
        showPage(null)
        return true
    }

    override fun onLeave() { if (pending == null) showPage(null) }

    override fun onReselect() { if (open != null) showPage(null) }

    override fun onShow() {
        view // builds the pages on first use
        pending?.let { key -> pages.firstOrNull { it.key == key }?.let(::showPage) }
        if (open?.key == "guide") Guide.showPending()
        pending = null
        refresh(); privileged.onShow()
    }

    override fun onHide() = privileged.onHide()

    override fun onPermissionsResult() = refresh()

    private fun refresh() {
        themeValue.text = Prefs.theme(host).label
        accentValue.text = Accent.choice(host).let { c -> Accent.THEMES.firstOrNull { it.id == c }?.label ?: "Computer's" }
        textSizeValue.text = Prefs.textSize(host).label
        contrastSwitch.isChecked = Prefs.highContrast(host)
        boldSwitch.isChecked = Prefs.boldText(host)
        motionSwitch.isChecked = Prefs.reduceMotionPref(host)
        glowSwitch.isChecked = Prefs.linkGlow(host)
        blurSwitch.isChecked = PrivacyBlur.enabled(host)
        linkSwitch.isChecked = Prefs.startLinkOnOpen(host)
        refreshLock()
        largeValue.text = sizeLabel(Prefs.largeFileMb(host))
        val rules = Prefs.CLEANING_RULES
        rulesValue.text = "${rules.count { Prefs.ruleOn(host, it.first) }} of ${rules.size} on"
        dataSwitch.isChecked = Prefs.saveData(host)
        autoSwitch.isChecked = Prefs.automation(host)
        leaksSwitch?.isChecked = leaksIconShown()
        updateSwitch.isChecked = Updates.auto(host)
        showUpdate(Updates.last)
        state(filesValue, Cleaner.hasFileAccess(host))
        state(usageValue, Cleaner.hasUsageAccess(host))
        state(notifyValue, Build.VERSION.SDK_INT < 33 ||
            host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }

    private fun refreshLock() {
        val on = LinkLock.enabled(host)
        lockRow.switch?.isChecked = on
        changePinRow.view.visibility = if (on) View.VISIBLE else View.GONE
        lockNote.visibility = changePinRow.view.visibility
        // Shown when the phone has a fingerprint reader or face unlock; greyed until one is set up.
        biometricRow.view.visibility = if (on && LinkLock.biometricHardware(host)) View.VISIBLE else View.GONE
        val ready = LinkLock.biometricReady(host)
        biometricRow.switch?.isChecked = ready && LinkLock.biometricChosen(host)
        biometricRow.available(ready, ui, why = "Set up a fingerprint or face in Android's settings first",
            normal = "Unlock without typing the PIN. The PIN always works too.")
    }

    /** On: choose a PIN first. Off: only after the PIN or fingerprint. */
    private fun setLinkLock(on: Boolean) {
        if (on) host.startActivityForResult(UnlockActivity.intent(host, UnlockActivity.Mode.SET), REQ_LOCK_ON)
        else host.startActivityForResult(UnlockActivity.intent(host, UnlockActivity.Mode.VERIFY, "Turn the lock off",
            "Enter your PIN. Computers can then read this phone's data without it."), REQ_LOCK_OFF)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int) {
        if (requestCode == REQ_LOCK_OFF && resultCode == android.app.Activity.RESULT_OK) LinkLock.turnOff(host)
        if (requestCode in REQ_LOCK_ON..REQ_CHANGE_PIN) refreshLock()
    }

    // ---------- updates (Updates.kt) ----------

    private fun showUpdate(r: Updates.Result?) {
        val (text, colour) = when {
            r == null -> "" to R.color.ink_soft
            r.latest != null -> "${r.latest.version} available" to R.color.good
            r.error != null -> "Couldn't check" to R.color.danger
            else -> "Up to date" to R.color.ink_soft
        }
        updateValue.text = text
        updateValue.setTextColor(color(colour))
    }

    private fun checkUpdates() {
        updateValue.text = "Checking…"
        updateValue.setTextColor(color(R.color.ink_soft))
        Updates.check(host) { r ->
            showUpdate(r)
            when {
                r.latest != null -> Updates.offer(host, r.latest)
                r.error != null -> AlertDialog.Builder(host).setTitle("Couldn't check for updates").setMessage(r.error)
                    .setPositiveButton("OK", null).show()
                else -> android.widget.Toast.makeText(host, "You have the newest Andromon Companion.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---------- LeakCanary's "Leaks" icon (debug builds) ----------

    private val leaksComponent get() = android.content.ComponentName(host, LEAKS_LAUNCHER)

    private fun hasLeaksIcon() = runCatching {
        host.packageManager.getActivityInfo(leaksComponent, PackageManager.MATCH_DISABLED_COMPONENTS)
    }.isSuccess

    /** Shown unless turned off here; LeakCanary's manifest enables it by default. */
    private fun leaksIconShown() =
        host.packageManager.getComponentEnabledSetting(leaksComponent) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    private fun setLeaksIcon(show: Boolean) {
        if (show == leaksIconShown()) return
        runCatching {
            host.packageManager.setComponentEnabledSetting(leaksComponent,
                if (show) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
        }
    }

    private fun state(v: TextView, on: Boolean) {
        v.text = if (on) "Allowed" else "Off"
        v.setTextColor(color(if (on) R.color.good else R.color.danger))
    }

    private fun sizeLabel(mb: Int) = if (mb >= 1000) "${mb / 1000} GB" else "$mb MB"

    // ---------- rows ----------

    /** Icon, title and subtitle; returns the value text shown on the right. */
    private fun LinearLayout.valueRow(icon: Int, title: String, sub: String, onClick: (() -> Unit)?): TextView {
        // At a larger text size the value may wrap, so the title and subtitle keep most of the row.
        val value = ui.text(13f, color(R.color.ink_soft), ui.medium) {
            maxLines = if (bigText) 2 else 1
            if (bigText) { maxWidth = ui.dp(104); gravity = android.view.Gravity.END }
        }
        addView(baseRow(icon, title, sub, onClick) {
            addView(value, ui.lp(w = WRAP_CONTENT, start = 8))
            if (onClick != null) addView(ui.iconView(R.drawable.ic_chevron_right, color(R.color.ink_faint)),
                ui.lp(w = ui.dp(20), h = ui.dp(20), start = 4))
        })
        return value
    }

    private fun LinearLayout.switchRow(icon: Int, title: String, sub: String, onToggle: (Boolean) -> Unit): Switch {
        val sw = ui.toggle().apply { setOnCheckedChangeListener { _, on -> onToggle(on) } }
        val row = baseRow(icon, title, sub, { sw.toggle() }) { addView(sw, ui.lp(w = WRAP_CONTENT, start = 8)) }
        asOneSwitch(row, sw, title, sub)
        addView(row)
        return sw
    }

    private fun baseRow(icon: Int, title: String, sub: String, onClick: (() -> Unit)?, trailing: LinearLayout.() -> Unit) = ui.row {
        background = if (onClick != null) ui.pressable(ui.rounded(Color.TRANSPARENT, 20)) else null
        setPadding(ui.dp(10), ui.dp(12), ui.dp(8), ui.dp(12))
        addView(ui.roundIcon(40, color(R.color.glass_strong), icon, color(R.color.ink), 19), ui.lp(w = ui.dp(40), h = ui.dp(40)))
        addView(ui.column {
            addView(ui.text(15f, color(R.color.ink), ui.medium) { text = title; maxLines = 2 })
            addView(ui.text(12f, color(R.color.ink_soft)) {
                text = sub; maxLines = if (bigText) 6 else 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(ui.dp(1).toFloat(), 1f)
            }, ui.lp(top = 2))
        }, ui.lp(w = 0, weight = 1f, start = 12))
        trailing()
        if (onClick != null) setOnClickListener { onClick() }
    }

    /** A screen reader reads [row] as one item ("High contrast, off, switch") instead of stopping on the switch separately. */
    private fun asOneSwitch(row: View, sw: Switch, title: String, sub: String) {
        sw.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(v: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(v, info)
                info.className = Switch::class.java.name
                info.isCheckable = true
                info.isChecked = sw.isChecked
                info.contentDescription = "$title. $sub"
            }
        }
    }

    // ---------- actions ----------

    private fun pickTheme() {
        val options = Prefs.Theme.values()
        val current = options.indexOf(Prefs.theme(host))
        AlertDialog.Builder(host)
            .setTitle("Theme")
            .setSingleChoiceItems(options.map { it.label }.toTypedArray(), current) { d, which ->
                d.dismiss()
                if (which != current) {
                    Prefs.setTheme(host, options[which])
                    redraw() // reloads every colour; Settings opens on the same page again
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Accent.kt: the computer's colour theme, or one of the same five themes chosen here. */
    private fun pickAccent() {
        val ids = listOf(Accent.SAME_AS_PC) + Accent.THEMES.map { it.id }
        val labels = listOf("Same as computer (${Accent.pcLabel(host)})") + Accent.THEMES.map { it.label }
        val current = ids.indexOf(Accent.choice(host))
        AlertDialog.Builder(host)
            .setTitle("Colour theme")
            .setSingleChoiceItems(labels.toTypedArray(), current) { d, which ->
                d.dismiss()
                if (which != current) {
                    val before = Accent.signature(host)
                    Accent.setChoice(host, ids[which])
                    // Same colours (say Ocean here and on the computer): just show the new choice.
                    if (Accent.signature(host) != before) redraw() else refresh()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickTextSize() {
        val options = Prefs.TextSize.values()
        val current = options.indexOf(Prefs.textSize(host))
        AlertDialog.Builder(host)
            .setTitle("Text size")
            .setSingleChoiceItems(options.map { it.label }.toTypedArray(), current) { d, which ->
                d.dismiss()
                if (which != current) {
                    Prefs.setTextSize(host, options[which])
                    redraw() // every text is measured again at the new size
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Switch Junk Cleaner rules on or off; switched-off rules aren't scanned at all. */
    private fun pickRules() {
        val rules = Prefs.CLEANING_RULES
        val on = BooleanArray(rules.size) { Prefs.ruleOn(host, rules[it].first) }
        AlertDialog.Builder(host)
            .setTitle("Cleaning rules")
            .setMultiChoiceItems(rules.map { it.second }.toTypedArray(), on) { _, which, checked -> on[which] = checked }
            .setPositiveButton("Save") { _, _ ->
                Prefs.setRules(host, rules.indices.associate { rules[it].first to on[it] })
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickLargeSize() {
        val choices = Prefs.LARGE_FILE_CHOICES
        val current = choices.indexOf(Prefs.largeFileMb(host))
        AlertDialog.Builder(host)
            .setTitle("List files larger than")
            .setSingleChoiceItems(choices.map(::sizeLabel).toTypedArray(), current) { d, which ->
                Prefs.setLargeFileMb(host, choices[which])
                d.dismiss()
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Opens [action] for this app, falling back to the general screen and then to App info. */
    private fun openAppSetting(action: String?) {
        val pkg = Uri.fromParts("package", host.packageName, null)
        val tries = listOfNotNull(
            action?.let { Intent(it, pkg) },
            action?.let { Intent(it) },
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg),
        )
        for (i in tries) if (runCatching { host.startActivity(i) }.isSuccess) return
    }

    private fun showPrivacy() = textDialog("Your data",
        "• Messages, contacts and call log are read only when Andromon asks over the USB cable, and only " +
            "go to that computer. Nothing is uploaded.\n\n" +
            "• The internet is used only for the speed test (speed.cloudflare.com), ping and DNS lookups you start, " +
            "and Wi‑Fi receive while you have it on.\n\n" +
            "• The camera is used only while you scan a code in Send; the picture is read on the phone and not kept.\n\n" +
            "• If the app crashes, the technical details stay on this phone until you share or delete them.\n\n" +
            "• The Cleaner and the Apps screen work on the phone itself. Nothing is deleted or uninstalled " +
            "until you confirm.\n\n" +
            "• With Settings › PC link › Lock the PC link on, a computer can read nothing until you unlock the link " +
            "on the phone. The PIN itself is never saved, only a salted hash of it, which isn't backed up.\n\n" +
            "• Settings are stored only on this phone.")

    private fun showAutomation() = textDialog("Automation",
        "With the switch on, an automation app can start an activity of this app with one of these actions " +
            "(in Tasker: System › Send Intent, Target “Activity”, Package ${host.packageName}):\n\n" +
            AutomationActivity.ACTIONS.joinToString("\n\n") { (action, what) -> "$what\n$action" } +
            "\n\nNothing else can be done this way: no data is read, deleted or sent. While the switch is off, the " +
            "actions do nothing.")

    private fun raw(id: Int, fallback: String) =
        runCatching { host.resources.openRawResource(id).bufferedReader().use { it.readText() } }.getOrDefault(fallback)

    /** GPL-3.0 section 5(d): the "Appropriate Legal Notices" an interactive program must show. */
    private fun showLicence() {
        AlertDialog.Builder(host)
            .setTitle("Licence")
            .setView(dialogText(
                "Andromon Companion\n" +
                    "Copyright (C) 2026 The Andromon authors\n\n" +
                    "This program is free software: you can redistribute it and/or modify it under the terms of " +
                    "the GNU General Public License as published by the Free Software Foundation, version 3.\n\n" +
                    "This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; " +
                    "without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. " +
                    "See the GNU General Public License for more details.\n\n" +
                    "You should have received a copy of the GNU General Public License along with this program. " +
                    "If not, see https://www.gnu.org/licenses/."))
            .setNeutralButton("Full licence") { _, _ ->
                textDialog("GNU GPL version 3", raw(R.raw.gpl_3_0, "https://www.gnu.org/licenses/gpl-3.0.html"))
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showThirdParty() {
        AlertDialog.Builder(host)
            .setTitle("Third-party notices")
            .setView(dialogText(
                "SD Maid SE\n" +
                    "The Cleaner's cleaning rules (System Cleaner filters and CorpseFinder) and its " +
                    "leftover-folder database are ported from SD Maid SE by the SD Maid SE authors " +
                    "(github.com/d4rken-org/sdmaid-se), GNU GPL version 3.\n\n" +
                    "SuperFreezZ\n" +
                    "The Freezer's freeze modes, its “not used for a while” rule, the freeze on screen off and the " +
                    "accessibility method are ported from SuperFreezZ, Copyright (c) 2018 Hocuri " +
                    "(gitlab.com/SuperFreezZ/SuperFreezZ), GNU GPL version 3 or later.\n\n" +
                    "Shizuku-API\n" +
                    "The library used to reach the Shizuku app (dev.rikka.shizuku:api and provider 13.1.5), " +
                    "Copyright (c) 2021 RikkaW, MIT License: permission is granted, free of charge, to use, copy, modify, " +
                    "merge, publish, distribute, sublicense and sell copies of the software, provided this copyright and " +
                    "permission notice is included. The software is provided “as is”, without warranty of any kind.\n\n" +
                    "libsu\n" +
                    "Root access for Privileged access (com.github.topjohnwu.libsu:core 6.0.0), Copyright John Wu, " +
                    "Apache License, Version 2.0.\n\n" +
                    "ZXing\n" +
                    "Reads the QR code in Send › Scan code (com.google.zxing:core 3.5.3), Copyright ZXing authors, " +
                    "Apache License, Version 2.0.\n\n" +
                    "Zip4j\n" +
                    "Makes and opens zip archives in Storage (net.lingala.zip4j 2.11.5), Copyright Srikanth Reddy Lingala, " +
                    "Apache License, Version 2.0.\n\n" +
                    "dnsjava\n" +
                    "DNS records in Network › Look up (dnsjava 3.6.3), Copyright (c) 1998-2019 Brian Wellington and " +
                    "2019-2023 dnsjava.org, BSD 3-Clause License: redistribution and use in source and binary forms are " +
                    "permitted provided the copyright notice, the list of conditions and the disclaimer are retained; the " +
                    "names of the contributors may not be used to endorse products without permission. Provided “as is”, " +
                    "without warranty. It uses SLF4J (slf4j-api 1.7.36), Copyright (c) 2004-2017 QOS.ch, MIT License.\n\n" +
                    "Exodus Privacy\n" +
                    "The tracker signatures used by Apps › Trackers come from Exodus Privacy " +
                    "(reports.exodus-privacy.eu.org), whose analysis tools are under the GNU AGPL version 3.\n\n" +
                    "Poppins font\n" +
                    "Copyright 2020 The Poppins Project Authors. SIL Open Font License 1.1. " +
                    "This app includes it subset to Latin characters.\n\n" +
                    "Lucide icons\n" +
                    "The app's icons are from Lucide (lucide.dev), Copyright (c) Lucide Icons and Contributors, " +
                    "ISC License: permission to use, copy, modify and distribute is granted, provided the copyright " +
                    "and permission notice appear in all copies. Some Lucide icons derive from Feather, " +
                    "Copyright (c) 2013-present Cole Bemis, MIT License. Provided “as is”, without warranty.\n\n" +
                    "Material icons\n" +
                    "The Freeze shortcut icon is based on Material Icons, Copyright Google LLC, " +
                    "licensed under the Apache License, Version 2.0."))
            .setNeutralButton("Font licence") { _, _ -> textDialog("SIL Open Font License 1.1", raw(R.raw.poppins_ofl, "SIL Open Font License 1.1")) }
            .setPositiveButton("Apache 2.0") { _, _ -> textDialog("Apache License 2.0", raw(R.raw.apache_2_0, "https://www.apache.org/licenses/LICENSE-2.0")) }
            .show()
    }

    private fun dialogText(body: String) = ScrollView(host).apply {
        addView(ui.text(13f, color(R.color.ink)) {
            text = body
            setLineSpacing(ui.dp(3).toFloat(), 1f)
            setTextIsSelectable(true)
            setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(8))
        })
    }

    private fun textDialog(title: String, body: String) {
        val tv = ui.text(13f, color(R.color.ink)) {
            text = body
            setLineSpacing(ui.dp(3).toFloat(), 1f)
            setTextIsSelectable(true)
            setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(8))
        }
        AlertDialog.Builder(host)
            .setTitle(title)
            .setView(ScrollView(host).apply { addView(tv) })
            .setPositiveButton("Close", null)
            .show()
    }
}
