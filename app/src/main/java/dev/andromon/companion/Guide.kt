// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Settings › User guide: the how-to steps and explanations, so PC link, Transfer and the tool
 * screens can stay short. Each topic is a row that opens to show its steps and notes. Other screens link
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
        Topic("memory", R.drawable.ic_memory, "Running apps and freeing memory", notes = listOf(
            "Android only lets an app see its own processes. To list the apps in memory and stop them, this app borrows the rights of ADB (or root).",
            "Without a computer: use the Shizuku app (Settings › Privileged access).",
            "With a computer: connect this phone to Andromon and click Turn on next to Phone RAM manager on its Shizuku page. It stays on until the phone restarts, even after you unplug.",
            "Free memory closes every app in the background, not the one you're using, the keyboard or the home screen. Closed apps start again when you open them.",
            "Without full access, Boost (Android 13 and older) closes background apps the old way. On Android 14 and later, stop apps yourself in Developer options › Running services.",
            "An app's size includes memory it shares with other apps, so the sizes add up to more than the RAM in use.",
        )),
        Topic("battery", R.drawable.ic_battery, "Battery health and details", notes = listOf(
            "The figures come from Android. A row is left out when the phone doesn't report it.",
            "Capacity is what a full charge holds now, against when new. “About” means it is worked out from the charge counter, not reported.",
            "Charge cycles show on Android 14 and later, on phones that report them.",
            "Above 42 °C the battery counts as hot. Let it cool down, and avoid charging in the sun or while gaming.",
            "If Android reports a battery problem, have the battery checked.",
            "The Battery Saver switch needs a permission most apps don't have. If it can't switch, the Saver screen opens and says what is missing.",
        )),
        Topic("saver", R.drawable.ic_leaf, "Battery Saver and Deep sleep", notes = listOf(
            "Apps normally can't switch Battery Saver. It needs the WRITE_SECURE_SETTINGS permission (Andromon grants it, or Settings › Privileged access › Finish setup), or full access through Shizuku, the Andromon helper or root.",
            "Android keeps Battery Saver off while the phone is charging. Phones with their own power saving mode may ignore Android's switch and its “Turn on automatically” level.",
            "Deep sleep (Doze) cuts apps off from the network and stops them waking the phone. Notifications and syncing arrive late, in Android's short maintenance windows or when you wake the phone. Calls, SMS and alarms still come through.",
            "Deep sleep now starts it at once. It ends when the screen turns on, or after ten minutes if the screen never goes off. “When the screen turns off” starts it each time (not while charging) and keeps the “Battery watch” notification.",
            "Current and power are estimates: battery current × battery voltage. While charging, the charger delivers a little more; the rest runs the phone.",
            "Charging alerts are notifications. They are exact while the “Battery watch” notification runs; otherwise the level is checked about every 15 minutes. The app can't stop the charging itself.",
        )),
        Topic("saver_apps", R.drawable.ic_apps, "Awake apps and app limits", notes = listOf(
            "Seeing which apps are awake needs full access: Shizuku, the Andromon helper or root (Settings › Privileged access).",
            "Awake now lists apps that keep the phone awake (wakelocks) first, then apps running in the background.",
            "Stop is a force stop: the app stays stopped until you open it. Tap an app to set it to “Always” in the Freezer.",
            "App limits lists the biggest battery users since the last full charge first (Android's own estimate).",
            "The bucket is how much Android lets an app do in the background: Active, Working set, Frequent, Rare, and on Android 12 and later Restricted. Android moves apps between buckets by itself as you use them. Buckets need Android 9 or later.",
            "Tap an app to change its bucket or restrict its background activity. Changing them needs full access.",
        )),
        Topic("hardware", R.drawable.ic_tools, "Hardware test", notes = listOf(
            "Tap a test to run it. Some results are automatic; for colours, sound, vibration and light you tap Passed or Failed.",
            "Results stay until you clear them or close the app. Nothing is sent unless you tap Share.",
            "These are quick checks, not a repair-shop diagnosis.",
            "Cameras: shows what Android lists. Extra lenses can hide behind one entry. No photo is taken.",
            "Wi‑Fi, Bluetooth, GPS and NFC: only checks that each is there and switched on, not signal strength.",
            "Fingerprint: only checks that the sensor is there. Try it on the lock screen.",
            "The power button can't be checked by an app.",
        )),
        Topic("cleaner", R.drawable.ic_broom, "Cleaning junk", listOf(
            "Open Cleaner. It looks for junk by itself; tap the refresh button to look again.",
            "Tap a group to see its files, and tick what you want to remove.",
            "Tap Clean, then confirm.",
        ), listOf(
            "The cleaning rules come from SD Maid SE. They cover your storage and SD cards.",
            "Leftover app folders, duplicates, large files and some other groups start unticked. Check them before you clean.",
            "Nothing is deleted until you confirm. Deleted files can't be recovered.",
            "App caches: Android asks you to confirm, then clears the caches of all apps on shared storage. Apps' private caches can only be cleared from Andromon on your computer.",
            "Allow usage access to see the size of app caches and how much space apps take. Without it, apps count as “System & other” under Storage. Android 11 doesn't report the cache size.",
        )),
        Topic("storage", R.drawable.ic_storage, "Folder sizes", notes = listOf(
            "Storage shows how much space each folder takes, largest first. Sizes are added up in the background.",
            "Tap a folder to go in, a file to open it. Back goes up one folder.",
            "The three dots next to an item open, extract, compress to zip or delete it. Deleting asks first, and deleted files don't go to a recycle bin.",
            "The folders add up to less than the space in use. Installed apps, their private data and Android itself aren't visible to a file browser.",
            "Since Android 11, Android/data and Android/obb are closed to apps, so they show as “Can't be read”.",
        )),
        Topic("recover", R.drawable.ic_trash, "Recovering deleted files", notes = listOf(
            "Recover finds deleted photos, videos and files that are still on this phone.",
            "Recently deleted: Android's trash keeps deleted photos and videos for 30 days.",
            "Recycle folders: gallery and file apps keep deleted files there until they empty their bin.",
            "Thumbnail copies: small, low-quality copies of pictures. Some may be of pictures that are gone.",
            "Recovering makes a copy in Download › Andromon › Recovered. The originals stay where they are.",
            "A file that is no longer in a trash or recycle folder is gone for good. The phone encrypts its storage and wipes the space of deleted files, so no app can bring it back.",
            "A memory card is different. Take it out, put it in your computer and use SD card recovery in Andromon. Stop using the card until then, so the deleted files aren't overwritten.",
        )),
        Topic("network", R.drawable.ic_wifi, "Network tools", notes = listOf(
            "The top card shows how the phone is connected and whether the internet works.",
            "Speed test measures ping, download and upload with ${NetTools.SPEED_HOST}. It uses up to about 125 MB of data, or 35 MB on mobile data or with Save data on.",
            "Ping checks whether a host answers and how fast. Look up shows its IP addresses and other DNS records.",
            "Metered means Android treats the connection as paid by the amount, like mobile data.",
            "With Settings › Display › Blur personal data on, IP addresses are blurred. Tap one to see it.",
        )),
        Topic("apps", R.drawable.ic_apps, "Managing apps", notes = listOf(
            "App sizes, screen time and last use need usage access. Tap the yellow note on the Apps screen to allow it.",
            "Tap an app for its details: open it, App info, Play Store, export the APK, or check it for trackers.",
            "Tick apps to export or uninstall several at once. Android asks to confirm each uninstall.",
            "For system apps you can only uninstall updates. Force stop and disabling apps aren't offered here.",
            "Exported APKs are saved in Download/Andromon/APKs.",
            "The tracker check looks for known tracking libraries from Exodus Privacy. Code found isn't always switched on, and well-hidden code isn't found.",
        )),
        Topic("permissions", R.drawable.ic_key, "App permissions", notes = listOf(
            "Each row shows how many apps are allowed a permission right now. “Only asked” apps asked but weren't allowed.",
            "System apps are part of Android or the phone maker's software. Switch to System or All to include them.",
            "Tap an app to open its App info page, where you can change the permission.",
            "When each app last used a permission needs full access: Shizuku (Settings › Privileged access) or the Andromon helper. Android only keeps the most recent use, and not for long.",
            "This list shows what Android reports. It can't tell whether an app misuses a permission.",
        )),
        Topic("freezer", R.drawable.ic_snow, "What freezing does", notes = listOf(
            "Freezing an app is the same as Force stop in App info. It stays stopped until you open it, or until another app calls it.",
            "While it's frozen it gets no notifications, doesn't sync and its alarms don't ring. Don't freeze messengers or your alarm clock.",
            "Nothing is uninstalled, disabled or deleted. Open the app and it works as before.",
            "Starting a frozen app takes more power than waking a sleeping one. Freeze apps you rarely use, not ones you open many times a day.",
            "“To freeze” counts the apps that are running and that you set to freeze, or that you haven't used for a while.",
            "Protected by default: system apps, your home screen, keyboard, phone and SMS apps, accessibility services, Shizuku and this app, and apps that are playing, navigating or on screen. Tap an app to change that. Android restarts many system apps at once anyway.",
            "With Shizuku, the Andromon helper or root, apps are stopped directly. Without them, App info opens for each app and you tap Force stop, or the accessibility method taps it for you. That is slower and doesn't work with the screen off.",
            "The home-screen shortcut and the quick-settings tile run Freeze now. To add the tile by hand, pull down quick settings, tap the pencil (Edit) and drag Freeze now into the panel.",
            "The freeze modes, the “When unused” rule and the accessibility method come from SuperFreezZ (GPL-3.0-or-later).",
        )),
        Topic("autofreeze", R.drawable.ic_timer, "Freezing automatically", notes = listOf(
            "When the screen turns off, the Freezer freezes what is pending. Turning the screen back on before the wait is over cancels it. This needs Shizuku, the helper or root.",
            "When the battery drops below the level you pick, it freezes once per discharge. Without Shizuku, the helper or root you get a notification to tap instead.",
            "Android only tells running apps that the screen went off. So while one of these is on, a small “Battery watch” notification stays.",
            "If Android stops the watch, it starts again when you open this app or restart the phone.",
            "“When unused” needs usage access to know which apps you haven't opened. Without it, nothing is frozen for being unused.",
            "Apps from F-Droid are left running unless you turn on “Also freeze F-Droid apps”. They rarely misbehave in the background.",
        )),
        Topic("stats", R.drawable.ic_chart, "Reading the stats", notes = listOf(
            "The figures come from Android's own records on this phone.",
            "Usage: the home screen and the system bars aren't counted. An open is an app coming to the front.",
            "Data: bytes sent and received, as Android counts them. Android keeps them in 2-hour blocks, so Today can include a little from late yesterday.",
            "Battery: Android's estimate since the last full charge, the same as Settings › Battery. On some phones it needs privileged access.",
            "Storage: app, data and cache size as Android counts them. Clear caches from Andromon on your computer (Apps › Clear app caches).",
            "Usage, Data and Storage need usage access. Andromon turns it on when it installs this app. You can also allow it yourself.",
            "PC link history stays on this phone for 30 days. Settings › PC link › Clear link history removes it.",
        )),
        Topic("fdroid", R.drawable.ic_bag, "Apps from F-Droid", listOf(
            "Tap Download to get the catalogue. It's a large download, so Wi‑Fi is best.",
            "Find an app under All apps, or the ones you have under On this phone.",
            "Tap Install or Update, then confirm in Android's prompt.",
        ), listOf(
            "These are free and open-source apps from f-droid.org. Every download is checked against F-Droid's signed catalogue before it is installed.",
            "The first time, Android asks you to turn on “Allow from this source” for Andromon Companion.",
            "Refresh looks for new apps and updates.",
            "Update all updates the apps one after another. Android asks before each one. Cancelling one goes on with the next, and Skip this app skips the one downloading.",
            "F-Droid's version can't replace an app installed from elsewhere. Uninstall it first; that also removes its data.",
            "“Good to know” lists F-Droid's anti-features, such as ads or tracking. Tap it for details.",
            "Remove the catalogue frees its space. Apps you installed stay.",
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
    private val views = HashMap<String, View>()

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
        views[id]?.let { v -> v.post { scrollTo(v) } }
    }

    /** Scrolls the page so [v] sits near the top (a topic far down the list would open off screen). */
    private fun scrollTo(v: View) {
        var y = 0
        var cur: View = v
        while (true) {
            val parent = cur.parent as? View ?: return
            y += cur.top
            if (parent is ScrollView) { parent.smoothScrollTo(0, (y - 12 * v.resources.displayMetrics.density).toInt().coerceAtLeast(0)); return }
            cur = parent
        }
    }

    /** The guide's topics, in one card. */
    fun build(host: MainActivity, ui: Ui): View = ui.glassCard(6) {
        toggles.clear()
        views.clear()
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
        views[topic.id] = this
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
