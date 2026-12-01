// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings › User guide: the how-to steps and explanations, so the PC link and Transfer screens
 * can stay short. Each topic is a row that opens to show its steps and notes. Other screens link
 * to one topic with [open] (their small "Guide" buttons).
 */
internal object Guide {

    class Topic(val id: String, val icon: Int, val title: String, val steps: List<String> = emptyList(), val notes: List<String> = emptyList())

    val TOPICS = listOf(
        Topic("usb", R.drawable.ic_usb, "Connect with a USB cable", listOf(
            "Use a USB cable that carries data.",
            "Turn on Developer options › USB debugging (see “Turn on Developer options”).",
            "Open Andromon on the computer and click Connect.",
            "Tap Allow when the phone asks.",
        ), listOf("Andromon can start the PC link by itself over USB, also when “Start when the app opens” is off.")),
        Topic("devopts", R.drawable.ic_tools, "Turn on Developer options", listOf(
            "Open Settings › About phone (on some phones: › Software information).",
            "Tap Build number seven times, until the phone says you are a developer.",
            "Developer options now appear in Settings (often under System).",
        )),
        Topic("wifi", R.drawable.ic_wifi, "Connect over Wi‑Fi", listOf(
            "Connect once with the USB cable.",
            "In Andromon, click “Use this phone without the cable”.",
            "From then on, turn on Wi‑Fi connection on the PC link screen and pick this phone in Andromon. Both must be on the same Wi‑Fi.",
        ), listOf(
            "Or pair by hand: Developer options › Wireless debugging › Pair device with QR code, then scan the code Andromon shows under Connect › Wi‑Fi.",
            "Needs Android 11 or newer.",
        )),
        Topic("receive", R.drawable.ic_down, "Receive files from your computer", listOf(
            "Transfer › Receive: tap Turn on receiving.",
            "On the computer, open Andromon › Wi‑Fi transfer.",
            "Click Send files… next to this phone.",
            "Tap Accept on the phone.",
        ), listOf(
            "Files are saved in Download/${WifiServer.FOLDER}.",
            "Both devices must be on the same Wi‑Fi. No Wi‑Fi? Turn on this phone's hotspot and connect the computer to it.",
            "Requests also come as notifications, so you can accept them while the app is in the background.",
        )),
        Topic("send", R.drawable.ic_up, "Send files to your computer", listOf(
            "Transfer › Send: pick files or photos, or use Share › Andromon in Gallery, Files or another app.",
            "Pick your computer in the list.",
            "Tap Send, then accept on the computer.",
        ), listOf(
            "Computer not in the list? Open Andromon › Wi‑Fi transfer on it and turn it on, then tap Refresh.",
            "Still missing? On the computer click “Phone can't find this computer?” and tap Scan code here.",
            "If the other device asks for a PIN, it is shown in that device's receiving settings.",
        )),
        Topic("direct", R.drawable.ic_speed, "Direct link for big files", notes = listOf(
            "With Direct link on, your computer joins a private Wi‑Fi from this phone for a transfer, instead of going through the router. It's faster for big files.",
            "Android needs the Nearby devices permission for it (Android 12 and older: location access and Location turned on; your location isn't used).",
            "Some phones can't host a private Wi‑Fi while they're connected to Wi‑Fi.",
        )),
        Topic("access", R.drawable.ic_lock, "What the computer can read", notes = listOf(
            "Allow each kind of data on the PC link screen, under “What the computer can read”.",
            "Android only allows message and call-log access when Andromon installs this app over USB, not when the APK is opened on the phone.",
            "If Android won't ask again, allow it in App info › Permissions.",
            "To ask for a PIN or fingerprint before a computer reads anything: Settings › PC link › Lock the PC link.",
        )),
        Topic("privacy", R.drawable.ic_shield, "Privacy and safety", notes = listOf(
            "Your messages, contacts and call log only go to Andromon, on computers you connect or pair.",
            "Nothing is saved until you tap Accept, and nothing is sent until you tap Send and the other device accepts.",
            "Transfers are encrypted. The other device is checked against the identity it announced.",
            "Only devices on the same Wi‑Fi can see this phone while receiving is on.",
        )),
    )

    /** Topic to open the next time the guide is shown (from a "Guide" button on another screen). */
    private var pending: String? = null
    private val toggles = HashMap<String, (Boolean) -> Unit>()

    /** Opens Settings › User guide at [topic]. */
    fun open(host: MainActivity, topic: String) {
        pending = topic
        SettingsScreen.pending = "guide"
        host.show("Settings")
    }

    /** Called when the guide page shows: opens the topic another screen asked for. */
    fun showPending() {
        val id = pending ?: return
        pending = null
        toggles.forEach { (k, t) -> t(k == id) }
    }

    /** The guide's topics, in one card. */
    fun build(host: MainActivity, ui: Ui): View = ui.glassCard(6) {
        toggles.clear()
        TOPICS.forEachIndexed { i, topic -> addView(topicView(host, ui, topic), if (i == 0) ui.lp() else ui.lp(top = 2)) }
    }

    private fun topicView(host: MainActivity, ui: Ui, topic: Topic) = ui.column {
        val chevron = ui.iconView(R.drawable.ic_chevron_right, ui.color(R.color.ink_faint))
        val head = ui.row {
            background = ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 20))
            setPadding(ui.dp(10), ui.dp(12), ui.dp(12), ui.dp(12))
            addView(ui.chipIcon(topic.icon, 40))
            addView(ui.text(15f, ui.color(R.color.ink), ui.medium) { text = topic.title }, ui.lp(w = 0, weight = 1f, start = 12))
            addView(chevron, ui.lp(w = ui.dp(18), h = ui.dp(18), start = 8))
        }
        addView(head)
        val body = ui.column { visibility = View.GONE; setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(12)) }
        topic.steps.forEachIndexed { n, step -> body.addView(step(ui, n + 1, step), ui.lp(top = 10)) }
        topic.notes.forEach { note ->
            body.addView(ui.text(13f, ui.color(R.color.ink_soft)) { text = note; setLineSpacing(ui.dp(2).toFloat(), 1f) }, ui.lp(top = 10))
        }
        addView(body)
        fun set(open: Boolean) {
            body.visibility = if (open) View.VISIBLE else View.GONE
            chevron.rotation = if (open) 90f else 0f
            head.contentDescription = "${topic.title}, ${if (open) "open" else "closed"}"
        }
        set(false)
        head.setOnClickListener { set(body.visibility != View.VISIBLE) }
        toggles[topic.id] = ::set
    }

    private fun step(ui: Ui, n: Int, text: String) = ui.row {
        gravity = Gravity.TOP
        addView(ui.text(12f, ui.color(R.color.on_fab), ui.medium) {
            this.text = "$n"
            gravity = Gravity.CENTER
            background = ui.circle(ui.color(R.color.fab))
        }, ui.lp(w = ui.dp(22), h = ui.dp(22)))
        addView(ui.text(14f, ui.color(R.color.ink)) { this.text = text; setLineSpacing(ui.dp(2).toFloat(), 1f) },
            ui.lp(w = 0, weight = 1f, start = 12).apply { topMargin = ui.dp(1) })
    }

    /** A small "Guide" button that opens [topic]. */
    fun button(host: MainActivity, ui: Ui, topic: String, label: String = "Guide"): TextView =
        ui.smallPill(label) { open(host, topic) }
}
