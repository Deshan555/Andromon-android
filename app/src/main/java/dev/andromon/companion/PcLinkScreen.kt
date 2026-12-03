// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.Manifest
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView
import org.json.JSONObject
import java.text.NumberFormat

/**
 * Where the app opens: the link to Andromon on the computer. The page follows the link's state:
 * - a headline, then a picture of a laptop and this phone ([LinkScene]) that shows the link: blank
 *   screens while off, pulses while waiting, dots flowing while linked, a lock while locked;
 * - the status card says it in words (linked to which computer, how and for how long; waiting;
 *   locked; off). Its big button only starts or unlocks the link; Stop is a small one;
 * - while no computer is linked, Choose a connection method (Wi‑Fi, USB) comes right under it; once
 *   one is, it moves to the end as Other ways to connect;
 * - then quick actions (send files or the clipboard, receive files, scan the computer's code),
 *   Activity (today's figures, the latest events, PC link stats) and what the computer can read.
 */
internal class PcLinkScreen(host: MainActivity) : Screen(host) {

    private companion object {
        const val ADB_WIFI = "adb_wifi_enabled" // Settings.Global, hidden constant
        /** The PC link lock's PIN pad: before Start ([REQ_START]) and to open a locked session ([REQ_UNLOCK]). */
        const val REQ_START = 7301
        const val REQ_UNLOCK = 7302
    }

    override val name = "PC link"
    override val navIcon = R.drawable.ic_desktop
    override val navColor = R.color.bg

    /** The runtime permissions behind what the computer reads (names and asking: [Perms]). */
    private val wanted = buildList {
        add(Manifest.permission.READ_SMS); add(Manifest.permission.SEND_SMS)
        add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.WRITE_CONTACTS)
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.READ_CALENDAR)
        add(Manifest.permission.READ_PHONE_STATE) // call alerts on the computer
        addAll(Perms.MEDIA.permissions) // Photos and Music tabs
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    private val permissionNames = mapOf(
        Manifest.permission.READ_PHONE_STATE to "See incoming calls (call alerts)",
        "android.permission.POST_NOTIFICATIONS" to "Show the connection notification",
    )

    private lateinit var headline: TextView
    private lateinit var headSub: TextView
    /** The laptop and phone picture under the headline. */
    private lateinit var scene: LinkScene
    private lateinit var statusDot: View
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var heroDetail: TextView
    /** The glow around the card while a computer is linked. */
    private lateinit var glow: GlowFrame
    /** The big button: Start while the link is off, Unlock while it is locked. */
    private lateinit var startStop: TextView
    /** The small button at the top while the link runs: Stop. */
    private lateinit var stopPill: View
    private lateinit var actionNote: TextView
    private lateinit var permSub: TextView
    private lateinit var permPill: TextView
    private lateinit var permList: LinearLayout
    private lateinit var activityList: LinearLayout
    private lateinit var allActivity: TextView
    private lateinit var todayValues: List<TextView>
    private lateinit var wifiCard: View
    /** How to connect (USB and Wi‑Fi cards), moved between [connectTop] and [connectBottom]. */
    private lateinit var connectGroup: LinearLayout
    private lateinit var connectTitle: TextView
    private lateinit var connectTop: LinearLayout
    private lateinit var connectBottom: LinearLayout
    private lateinit var wifiSub: TextView
    private lateinit var wifiPill: TextView
    /** The guide the Wi‑Fi row opens: Developer options first while they're off, then Wi‑Fi. */
    private var wifiGuide = "wifi"
    private val numbers = NumberFormat.getIntegerInstance()

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refreshLink(); refreshActivity(); handler.postDelayed(this, 20_000) }
    }
    private val onStats: () -> Unit = { refreshLink(); refreshActivity() }

    override fun build(): View = ui.column {
        clipToPadding = false // the card's glow reaches into the page margin
        // Short on purpose: the how-to steps are in Settings › User guide (Guide.kt).
        addView(ui.topBar("PC link", host::goHome).first)
        headline = ui.text(26f, color(R.color.ink), ui.regular) { gravity = Gravity.CENTER; letterSpacing = -0.02f }
        addView(headline, ui.lp(top = 18))
        headSub = ui.text(14f, color(R.color.ink_soft)) {
            gravity = Gravity.CENTER; setLineSpacing(ui.dp(2).toFloat(), 1f)
            text = "Link this phone with Andromon on a Windows, Mac or Linux computer to move files, share the clipboard and more."
        }
        addView(headSub, ui.lp(top = 6))
        scene = LinkScene(host, ui)
        addView(scene, ui.lp(h = ui.dp(190), top = 18))
        val card = heroCard()
        val s = glow.spread
        addView(card, ui.lp().apply { marginStart = -s; marginEnd = -s; topMargin = ui.dp(14) - s; bottomMargin = -s })
        connectGroup = ui.glassCard(16) {
            connectTitle = ui.text(17f, color(R.color.ink), ui.medium) { text = "Choose a connection method" }
            addView(connectTitle, ui.lp(top = 2))
            wifiCard = wirelessCard()
            // Wireless debugging only exists from Android 11 (API 30): older phones connect by USB only.
            if (Build.VERSION.SDK_INT < 30) wifiCard.visibility = View.GONE
            addView(wifiCard, ui.lp(top = 12))
            addView(usbCard(), ui.lp(top = 10))
        }
        connectTop = ui.column()
        addView(connectTop)
        addView(actionsCard(), ui.lp(top = 24))
        addView(ui.section("Activity") {
            allActivity = ui.smallPill("See all") { showAllActivity() }
            addView(allActivity, ui.lp(w = WRAP_CONTENT))
        }, ui.lp(top = 26))
        addView(activityCard(), ui.lp(top = 12))
        addView(ui.section("What the computer can read"), ui.lp(top = 26))
        addView(permissionsCard(), ui.lp(top = 12))
        connectBottom = ui.column()
        addView(connectBottom)
    }

    override fun onShow() {
        CompanionService.stateListener = ::refresh
        LinkStats.listen(onStats)
        scene.animating = true
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 20_000)
        refresh()
    }

    override fun onHide() {
        scene.animating = false
        glow.stop()
        CompanionService.stateListener = null
        LinkStats.unlisten(onStats)
        handler.removeCallbacks(tick)
    }

    override fun onPermissionsResult() = refresh()

    // ---------- sections ----------

    /**
     * The status card, kept short and soft: a dot, the computer's name or the state, one or two small
     * lines on how and since when, Stop at the right while the link runs, and Start or Unlock under it
     * when needed. While a computer is linked it can glow ([GlowFrame], a setting, off by default).
     */
    private fun heroCard(): View {
        val card = ui.column {
            background = ui.rounded(color(R.color.peach), 28)
            setPadding(ui.dp(18), ui.dp(16), ui.dp(14), ui.dp(16))
            addView(ui.row {
                gravity = Gravity.TOP
                statusDot = View(context)
                addView(statusDot, ui.lp(w = ui.dp(10), h = ui.dp(10), top = 9)) // beside the title's first line
                addView(ui.column {
                    heroTitle = ui.text(18f, color(R.color.ink), ui.medium) {
                        letterSpacing = -0.01f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    }
                    addView(heroTitle)
                    heroSub = ui.text(13f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(1).toFloat(), 1f) }
                    addView(heroSub, ui.lp(top = 2))
                    heroDetail = ui.text(12f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(1).toFloat(), 1f); alpha = 0.85f }
                    addView(heroDetail, ui.lp(top = 2))
                }, ui.lp(w = 0, weight = 1f, start = 14))
                // Stop: a round icon button, in the middle of the card's right edge.
                stopPill = ui.roundIcon(44, color(R.color.glass_strong), R.drawable.ic_power, color(R.color.ink), 20).apply {
                    background = ui.pressable(ui.circle(color(R.color.glass_strong)))
                    contentDescription = "Stop the link"
                    tooltipText = "Stop the link"
                    setOnClickListener { CompanionService.stopByUser(host) }
                }
                stopPill.visibility = View.GONE
                addView(stopPill, ui.lp(w = ui.dp(44), h = ui.dp(44), start = 10).apply { gravity = Gravity.CENTER_VERTICAL })
            })
            // The computer's name (Pii.addKnown in refreshLink()); "Ready" and "Link is off" stay readable.
            PrivacyBlur.ifFound(heroTitle)
            PrivacyBlur.ifFound(heroSub)
            startStop = ui.pill("Start", color(R.color.fab), color(R.color.on_fab), R.drawable.ic_power) { togglePcLink() }.apply {
                minHeight = ui.dp(46)
            }
            addView(startStop, ui.lp(top = 14))
        }
        glow = GlowFrame(host, ui).apply { addView(card) }
        return glow
    }

    /** Four things people come here to do: round buttons with their names under them. */
    private fun actionsCard() = ui.column {
        val actions = listOf(
            Triple(R.drawable.ic_up, "Send files") { sendFiles() },
            Triple(R.drawable.ic_clipboard, "Share clipboard") { sendClipboard() },
            Triple(R.drawable.ic_down, "Receive files") { TransferScreen.requestMode(send = false); host.show("Transfer"); Unit },
            Triple(R.drawable.ic_qr, "Scan code") { scanCode() },
        )
        addView(ui.row {
            gravity = Gravity.TOP
            actions.forEach { (icon, label, go) -> addView(actionCell(icon, label, go), ui.lp(w = 0, weight = 1f)) }
        })
        actionNote = ui.text(13f, color(R.color.ink_soft)) {
            visibility = View.GONE; setLineSpacing(ui.dp(2).toFloat(), 1f); gravity = Gravity.CENTER
            setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6))
        }
        PrivacyBlur.ifFound(actionNote) // "Sent the clipboard to <computer>."
        addView(actionNote)
    }

    private fun actionCell(icon: Int, label: String, go: () -> Unit) = ui.column {
        gravity = Gravity.CENTER_HORIZONTAL
        background = ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 20))
        setPadding(ui.dp(2), ui.dp(6), ui.dp(2), ui.dp(6))
        addView(ui.roundIcon(56, color(R.color.glass_strong), icon, color(R.color.ink), 24), ui.lp(w = ui.dp(56), h = ui.dp(56)))
        addView(ui.text(13f, color(R.color.ink)) { text = label; gravity = Gravity.CENTER; maxLines = 2 }, ui.lp(top = 8))
        contentDescription = label
        setOnClickListener { go() }
    }

    /** Today's figures, the latest events and the way to PC link stats, in one card. */
    private fun activityCard() = ui.glassCard(16) {
        addView(ui.text(13f, color(R.color.ink_soft), ui.medium) { text = "Today" })
        val (nums, values) = ui.numbers(listOf("Linked", "Requests", "Files"))
        todayValues = values
        addView(nums, ui.lp(top = 6))
        activityList = ui.column()
        addView(activityList, ui.lp(top = 14))
        val (row, _) = ui.listPill(R.drawable.ic_chart, "PC link stats") { StatsScreen.pending = "PC link"; host.show("Stats") }
        addView(row, ui.lp(top = 10))
    }

    private fun permissionsCard() = ui.glassCard(16) {
        val (head, sub) = ui.cardHeader(R.drawable.ic_lock, "Data access") {
            permPill = ui.smallPill("")
            addView(permPill, ui.lp(w = WRAP_CONTENT, start = 8))
        }
        permSub = sub
        addView(head)
        permList = ui.column()
        addView(permList, ui.lp(top = 8))
    }

    /** One way to connect: an icon tile, its name and one line, then a button or an arrow. Tapping it opens its guide. */
    private fun methodRow(icon: Int, title: String, guide: String, end: View?): Pair<LinearLayout, TextView> {
        val sub = ui.text(12f, color(R.color.ink_soft)) { maxLines = 2; setLineSpacing(ui.dp(2).toFloat(), 1f) }
        val row = ui.row {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.pressable(ui.rounded(color(R.color.surface), 22))
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            addView(ui.iconTile(icon, color(R.color.ink), color(R.color.peach), 46, 22), ui.lp(w = ui.dp(46), h = ui.dp(46)))
            addView(ui.column {
                addView(ui.text(15f, color(R.color.ink), ui.medium) { text = title; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(sub, ui.lp(top = 2))
            }, ui.lp(w = 0, weight = 1f, start = 14))
            if (end != null) addView(end, ui.lp(w = WRAP_CONTENT, start = 8))
            addView(ui.iconView(R.drawable.ic_chevron_right, color(R.color.ink_soft)), ui.lp(w = ui.dp(20), h = ui.dp(20), start = 6))
            contentDescription = "$title: guide"
            setOnClickListener { Guide.open(host, if (guide == "wifi") wifiGuide else guide) }
        }
        return row to sub
    }

    /** USB: one line; the steps are in the guide. */
    private fun usbCard(): View {
        val (row, sub) = methodRow(R.drawable.ic_plug, "Connect with USB cable", "usb", null)
        sub.text = "Plug in, then click Connect in Andromon"
        return row
    }

    /**
     * Andromon can also connect without a cable through Android's Wireless debugging
     * (Android 11+). This row shows how far along the phone is, and what to do next, also when
     * Developer options are still off.
     */
    private fun wirelessCard(): View {
        wifiPill = ui.smallPill("")
        val (row, sub) = methodRow(R.drawable.ic_wifi, "Connect over Wi‑Fi", "wifi", wifiPill)
        wifiSub = sub
        return row
    }

    // ---------- quick actions ----------

    private fun say(text: String?) {
        actionNote.text = text.orEmpty()
        actionNote.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun sendFiles() {
        say(null)
        // The picker hands the files to Transfer › Send (ShareActivity), which then opens.
        TransferScreen.requestMode(send = true)
        Prefs.setTransferSend(host, true)
        runCatching { host.startActivity(Intent(host, ShareActivity::class.java).setAction(ShareActivity.ACTION_PICK_FILES)) }
            .onFailure { host.show("Transfer") }
    }

    /** The app is in front, so it may read the clipboard itself (Android 10+ allows only that). */
    private fun sendClipboard() {
        val text = runCatching {
            val clip = host.getSystemService(ClipboardManager::class.java).primaryClip
            if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(host)?.toString() else null
        }.getOrNull()
        if (text.isNullOrEmpty()) { say("Nothing is copied on this phone."); return }
        if (LinkEvents.listening) {
            val cut = text.length > Links.MAX_CLIP
            LinkEvents.emit(JSONObject().put("type", "clip").put("text", if (cut) text.take(Links.MAX_CLIP) else text).put("truncated", cut))
            LinkStats.clipToComputer(host)
            say("Sent the clipboard to ${LinkStats.computerName(host)}.")
        } else {
            // No computer is listening on the link: send it over Wi‑Fi instead, like a file.
            WifiSend.addText(text)
            TransferScreen.requestMode(send = true)
            say(null)
            host.show("Transfer")
        }
    }

    private fun scanCode() {
        say(null)
        // The code is read by Transfer › Send when the scanner closes (QrScanActivity.scanned).
        TransferScreen.requestMode(send = true)
        Prefs.setTransferSend(host, true)
        host.show("Transfer")
        runCatching { host.startActivity(Intent(host, QrScanActivity::class.java)) }
    }

    // ---------- state ----------

    private fun togglePcLink() {
        when {
            // Locked (Settings › PC link › Lock the PC link): the PIN pad opens the session.
            CompanionService.running && CompanionService.locked ->
                host.startActivityForResult(UnlockActivity.intent(host, UnlockActivity.Mode.UNLOCK), REQ_UNLOCK)
            CompanionService.running -> CompanionService.stopByUser(host)
            // The person is here: ask for the PIN first, then start the link already unlocked.
            LinkLock.enabled(host) -> host.startActivityForResult(UnlockActivity.intent(host, UnlockActivity.Mode.VERIFY,
                "Start the PC link", "Enter your PIN. The link then starts unlocked."), REQ_START)
            else -> CompanionService.start(host, byUser = true)
        }
        // refresh() runs via CompanionService.stateListener once the service has started/stopped.
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int) {
        if (requestCode == REQ_START && resultCode == android.app.Activity.RESULT_OK) {
            LinkLock.allowUnlockedStart()
            CompanionService.start(host, byUser = true)
        }
    }

    private fun refresh() {
        refreshLink()
        refreshActivity()
        refreshWireless()
        refreshPermissions()
    }

    private fun refreshLink() {
        val on = CompanionService.running
        val locked = on && CompanionService.locked
        val linked = LinkStats.linkedNow()
        val name = LinkStats.computerName(host)
        val hello = LinkStats.hello(host)
        if (hello != null) Pii.addKnown(hello.computer) // not the "Your computer" stand-in
        statusDot.background = ui.circle(color(when { locked -> R.color.ink; linked -> R.color.good; on -> R.color.green_dot; else -> R.color.ink_faint }))
        statusDot.contentDescription = when { locked -> "Locked"; linked -> "Linked"; on -> "Ready"; else -> "Off" }
        scene.state = when { locked -> LinkScene.State.LOCKED; linked -> LinkScene.State.LINKED; on -> LinkScene.State.WAITING; else -> LinkScene.State.OFF }
        headline.text = when { locked -> "The link is locked"; linked -> "Linked to your computer"; else -> "Connect to your computer" }
        when {
            locked -> {
                // Settings › PC link › Lock the PC link: nothing is read until the person unlocks.
                heroTitle.text = "Locked"
                if (CompanionService.waiting) {
                    heroSub.text = "A computer is waiting. Unlock to continue."
                    heroDetail.text = if (hello != null && name != "Your computer") "$name wants to connect." else ""
                } else {
                    heroSub.text = "Nothing can be read until you unlock"
                    heroDetail.text = ""
                }
            }
            linked -> {
                heroTitle.text = name
                val how = when (LinkStats.transport(host)) { "usb" -> "Over USB"; "wifi" -> "Over Wi‑Fi"; else -> "Through adb" }
                val since = LinkStats.sessionStart.takeIf { it > 0 }?.let { System.currentTimeMillis() - it }
                heroSub.text = how + (since?.let { if (it < 60_000) " · just linked" else " · linked for ${duration(it)}" } ?: "")
                heroDetail.text = hello?.let { listOf(it.app, it.os).filter { s -> s.isNotBlank() }.joinToString(" on ") }.orEmpty()
            }
            on -> {
                heroTitle.text = "Waiting for ${if (name == "Your computer") "your computer" else name}"
                heroSub.text = "Open Andromon on the computer to link"
                heroDetail.text = hello?.let { "Last linked ${ago(LinkStats.lastTouch.takeIf { t -> t > 0 } ?: it.time)}." }.orEmpty()
            }
            else -> {
                heroTitle.text = "Link is off"
                heroSub.text = "Andromon can't reach this phone"
                heroDetail.text = if (Prefs.linkPaused(host)) "You stopped it. Start it to link again."
                    else "Andromon can also start it over USB."
            }
        }
        heroDetail.visibility = if (heroDetail.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        // Linked (and not locked): data moves between the phone and the computer until the link ends.
        val moving = linked && !locked
        // Settings › Display › Glow around the PC link card; off by default.
        glow.glowing = moving && Prefs.linkGlow(host)
        glow.start()
        // The big button only starts or unlocks; while the link runs, Stop is the small button.
        ui.stylePill(startStop, if (locked) "Unlock" else "Start the link", color(R.color.fab), color(R.color.on_fab),
            if (locked) R.drawable.ic_lock else R.drawable.ic_power) { togglePcLink() }
        startStop.contentDescription = if (locked) "Unlock the PC link" else "Start the PC link"
        startStop.visibility = if (!on || locked) View.VISIBLE else View.GONE
        stopPill.visibility = if (on) View.VISIBLE else View.GONE

        // How to connect: right under the status card until a computer is linked, then at the end.
        val target = if (linked) connectBottom else connectTop
        if (connectGroup.parent !== target) {
            (connectGroup.parent as? android.view.ViewGroup)?.removeView(connectGroup)
            target.addView(connectGroup, ui.lp(top = if (linked) 26 else 18))
        }
        connectTitle.text = if (linked) "Other ways to connect" else "Choose a connection method"

        val today = LinkStats.days(host, 1).last()
        todayValues[0].text = if (today.linkedMs > 0) duration(today.linkedMs) else "–"
        todayValues[1].text = numbers.format(today.callTotal)
        todayValues[2].text = numbers.format(today.filesSent + today.filesReceived)
        todayValues.forEach { it.textSize = 20f }
    }

    private fun refreshActivity() {
        val items = LinkStats.recent(host, 3)
        Pii.addKnown(*LinkStats.computers(host).map { it.optString("name") }.toTypedArray()) // "<computer> connected"
        activityList.removeAllViews()
        allActivity.visibility = if (items.size >= 3) View.VISIBLE else View.GONE
        if (items.isEmpty()) {
            UiRows(host, ui).note(activityList, "Nothing yet. What Andromon on your computer reads or sends shows up here.")
            return
        }
        items.forEach { activityList.addView(activityRow(it)) }
    }

    private fun activityRow(a: LinkStats.Activity) = ui.row {
        setPadding(0, ui.dp(8), ui.dp(2), ui.dp(8))
        addView(ui.roundIcon(36, color(R.color.glass_strong), kindIcon(a.kind), color(R.color.ink), 17), ui.lp(w = ui.dp(36), h = ui.dp(36)))
        addView(ui.text(14f, color(R.color.ink)) {
            text = a.text + if (a.count > 1) " (${a.count}×)" else ""
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            // Wi‑Fi transfers name the other device, which may not be known any more: blur the whole line.
            if (a.kind == "send" || a.kind == "receive") PrivacyBlur.always(this) else PrivacyBlur.ifFound(this)
        }, ui.lp(w = 0, weight = 1f, start = 12))
        addView(ui.text(12f, color(R.color.ink_soft)) { text = ago(a.time); maxLines = 1 }, ui.lp(w = WRAP_CONTENT, start = 8))
    }

    private fun kindIcon(kind: String) = when (kind) {
        "sms", "mms" -> R.drawable.ic_sms
        "contacts" -> R.drawable.ic_person
        "calls", "call" -> R.drawable.ic_call
        "calendar" -> R.drawable.ic_timer
        "media" -> R.drawable.ic_image
        "notif" -> R.drawable.ic_bell
        "push", "clip" -> R.drawable.ic_clipboard
        "phone" -> R.drawable.ic_volume
        "player" -> R.drawable.ic_music
        "battery" -> R.drawable.ic_battery
        "stats" -> R.drawable.ic_chart
        "send" -> R.drawable.ic_up
        "receive" -> R.drawable.ic_down
        else -> R.drawable.ic_desktop
    }

    private fun showAllActivity() {
        val list = ui.column { setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4)) }
        LinkStats.recent(host).forEach { list.addView(activityRow(it)) }
        AlertDialog.Builder(host)
            .setTitle("Recent activity")
            .setView(android.widget.ScrollView(host).apply { addView(list) })
            .setPositiveButton("Close", null)
            .show()
    }

    // ---------- Wi‑Fi ----------

    private fun refreshWireless() {
        if (Build.VERSION.SDK_INT < 30) return // no Wireless debugging: the card is hidden
        val cr = host.contentResolver
        val devOn = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        val wifiOn = Settings.Global.getInt(cr, ADB_WIFI, 0) == 1
        // Granted by Andromon during its one-time USB setup ("Use this phone without the cable").
        val canSwitch = host.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
        wifiPill.visibility = View.VISIBLE
        val glass = color(R.color.glass_strong); val ink = color(R.color.ink)
        when {
            !devOn -> {
                // Wireless debugging lives in Developer options; the guide says how to turn them on.
                wifiSub.text = "Turn on Developer options first"
                wifiGuide = "devopts"
                wifiPill.visibility = View.GONE // the row opens the guide
            }
            canSwitch -> {
                wifiGuide = "wifi"
                wifiSub.text = if (wifiOn) "On · pick this phone in Andromon" else "No cable, same Wi‑Fi"
                if (wifiOn) ui.stylePill(wifiPill, "Turn off", glass, ink, null) { setAdbWifi(false) }
                else ui.stylePill(wifiPill, "Turn on", color(R.color.fab), color(R.color.on_fab), null) { setAdbWifi(true) }
            }
            else -> {
                wifiSub.text = "Set up once over USB"
                wifiGuide = "wifi"
                wifiPill.visibility = View.GONE // the row opens the guide
            }
        }
    }

    private fun setAdbWifi(on: Boolean) {
        try {
            Settings.Global.putInt(host.contentResolver, ADB_WIFI, if (on) 1 else 0)
        } catch (_: SecurityException) {
            // The permission was revoked (e.g. after a reinstall): fall back to the Settings screen.
            runCatching { host.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        }
        // Android asks to trust the network the first time; re-read the result shortly after.
        wifiSub.postDelayed({ if (!host.isDestroyed) refreshWireless() }, 1500)
        wifiSub.postDelayed({
            if (host.isDestroyed) return@postDelayed
            refreshWireless()
            // Android ignores the switch when the phone isn't on a Wi‑Fi network: say so instead
            // of leaving the button looking as if the tap did nothing.
            if (on && Settings.Global.getInt(host.contentResolver, ADB_WIFI, 0) != 1) {
                wifiSub.text = if (WifiServer.wifiLink(host) == null) "Connect this phone to Wi‑Fi first"
                    else "Didn't turn on. Try again"
            }
        }, 6000)
    }

    // ---------- data access ----------

    /** Asked before and refused with "don't ask again" (or blocked by Android): only App info can allow it now. */
    private fun blocked(p: String) = Perms.blocked(host, p)

    private fun ask(ps: List<String>) {
        ps.forEach { Prefs.setAskedPermission(host, it) }
        host.requestPermissions(ps.toTypedArray(), 1)
    }

    /** Media access is also covered by All files access (see Media.canRead). */
    private fun missingPermissions(): List<String> {
        val media = Perms.granted(host, Perms.MEDIA)
        return wanted.filter { host.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED && !(media && it in Perms.MEDIA.permissions) }
    }

    private fun openAppInfo() {
        runCatching { host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", host.packageName, null))) }
    }

    private fun refreshPermissions() {
        val missing = missingPermissions()
        val askable = missing.filterNot(::blocked)
        // Phone notifications on the computer: Android's Notification access, a Settings page of its own.
        val notifAccess = Perms.granted(host, Perms.NOTIFICATION_ACCESS)
        val total = wanted.size + 1
        permSub.text = "${total - missing.size - (if (notifAccess) 0 else 1)} of $total allowed"
        // Everything allowed: "N of N allowed" says it, so no badge; the pill is only there to act.
        permPill.visibility = if (missing.isEmpty() && notifAccess) View.GONE else View.VISIBLE
        when {
            missing.isEmpty() && notifAccess -> Unit
            askable.isNotEmpty() -> ui.stylePill(permPill, "Allow", color(R.color.fab), color(R.color.on_fab)) { ask(askable) }
            missing.isEmpty() -> ui.stylePill(permPill, "Allow", color(R.color.fab), color(R.color.on_fab)) {
                Perms.ensure(host, Perms.NOTIFICATION_ACCESS)
            }
            else -> ui.stylePill(permPill, "App info", color(R.color.fab), color(R.color.on_fab)) { openAppInfo() }
        }
        permList.removeAllViews()
        if (missing.isEmpty() && notifAccess) return
        for (p in wanted) {
            val ok = p !in missing
            val stuck = !ok && blocked(p)
            permList.addView(ui.row {
                background = if (ok) null else ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 16))
                setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
                addView(ui.iconView(if (ok) R.drawable.ic_check else R.drawable.ic_dot_empty,
                    color(if (ok) R.color.good else R.color.ink_faint)), ui.lp(w = ui.dp(18), h = ui.dp(18)))
                addView(ui.text(14f, color(R.color.ink)) {
                    text = permissionNames[p] ?: Perms.label(p)
                }, ui.lp(w = 0, weight = 1f, start = 12))
                if (!ok) {
                    addView(ui.text(13f, color(R.color.ink), ui.medium) { text = if (stuck) "App info" else "Allow" }, ui.lp(w = WRAP_CONTENT, start = 8))
                    addView(ui.iconView(R.drawable.ic_chevron_right, color(R.color.ink_faint)), ui.lp(w = ui.dp(18), h = ui.dp(18), start = 2))
                    setOnClickListener { if (stuck) openAppInfo() else ask(listOf(p)) }
                }
            })
        }
        permList.addView(ui.row {
            background = if (notifAccess) null else ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 16))
            setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
            addView(ui.iconView(if (notifAccess) R.drawable.ic_check else R.drawable.ic_dot_empty,
                color(if (notifAccess) R.color.good else R.color.ink_faint)), ui.lp(w = ui.dp(18), h = ui.dp(18)))
            addView(ui.text(14f, color(R.color.ink)) { text = "Phone notifications (Notification access)" }, ui.lp(w = 0, weight = 1f, start = 12))
            if (!notifAccess) {
                addView(ui.text(13f, color(R.color.ink), ui.medium) { text = "Allow" }, ui.lp(w = WRAP_CONTENT, start = 8))
                addView(ui.iconView(R.drawable.ic_chevron_right, color(R.color.ink_faint)), ui.lp(w = ui.dp(18), h = ui.dp(18), start = 2))
                setOnClickListener { Perms.ensure(host, Perms.NOTIFICATION_ACCESS) }
            }
        })
        // Why some can't be allowed here (App info, install over USB): in the guide.
        val restricted = listOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_CALL_LOG)
        if (missing.any(::blocked) || missing.any { it in restricted }) permList.addView(ui.row {
            addView(ui.text(13f, color(R.color.ink_soft)) { text = "Can't allow one?" }, ui.lp(w = 0, weight = 1f))
            addView(Guide.button(host, ui, "access"), ui.lp(w = WRAP_CONTENT, start = 8))
        }, ui.lp(top = 8))
    }
}
