// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.Manifest
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView

/**
 * Transfer ("Receive" in earlier versions): files between this phone and a computer over Wi‑Fi,
 * with a Receive | Send switch that remembers the side used last.
 *
 * Receive makes this phone visible to computers on the same Wi‑Fi (Andromon's Wi‑Fi transfer, or
 * another app that speaks the same open protocol) and saves what they send, after the person
 * accepts, to Download/Andromon. The work happens in [ReceiveService]. Send is [SendPanel].
 *
 * Receive, top to bottom: a request to accept; while files arrive, the transfer card
 * ([TransferProgressCard]: the laptop and phone with a file flowing, each file's state, Cancel) and
 * nothing else; otherwise the receive card (the laptop and phone, the state, Turn on receiving),
 * then rows for the download location, Direct link and the received files.
 */
internal class TransferScreen(host: MainActivity) : Screen(host) {

    companion object {
        /** Side to show next time Transfer opens ("Receive" / "Send" from a notification, tile or another screen). */
        private var wanted: Boolean? = null
        fun requestMode(send: Boolean) { wanted = send }
    }

    override val name = "Transfer"
    override val navIcon = R.drawable.ic_transfer
    override val navColor = R.color.bg

    private lateinit var hero: LinearLayout
    private lateinit var heroScene: LinkScene
    private lateinit var heroDot: View
    private lateinit var heroLabel: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var heroSteps: TextView
    private lateinit var details: LinearLayout
    private lateinit var nameValue: TextView
    private lateinit var addressRow: View
    private lateinit var addressValue: TextView
    private lateinit var linkValue: TextView
    private lateinit var linkRow: View
    private lateinit var directPill: TextView
    private lateinit var directSwitch: android.widget.Switch
    private lateinit var directNote: TextView
    private lateinit var askDirect: TextView
    private lateinit var toggle: TextView
    private lateinit var messageText: TextView

    private lateinit var askCard: LinearLayout
    private lateinit var askTitle: TextView
    private lateinit var askMeta: TextView
    private lateinit var askList: LinearLayout
    private lateinit var askTimer: TextView
    private var askShown: String? = null

    private lateinit var progress: TransferProgressCard
    /** The files of the request last accepted: the transfer card lists them while they arrive. */
    private var incoming: List<Pair<String, Long>> = emptyList()
    private lateinit var rowsBox: LinearLayout
    private lateinit var receivedSub: TextView
    private lateinit var receivedChevron: View
    private var receivedOpen = false
    private lateinit var receivedBody: LinearLayout

    private lateinit var recentList: LinearLayout
    private lateinit var recentEmpty: TextView
    private lateinit var clearPill: TextView
    private var recentShown = -1

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { updateTimer(); handler.postDelayed(this, 1000) }
    }
    private val listener: () -> Unit = { refresh() }
    private var startAfterPermission = false

    private lateinit var receiveBody: LinearLayout
    private var selectMode: (Int) -> Unit = {}
    private var sendMode = false
    private val sendPanel by lazy { SendPanel(host) }

    override fun build(): View = ui.column {
        val (bar, _) = ui.topBar("Transfer", host::goHome)
        addView(bar)
        // Short on purpose: the how-to steps and the privacy notes are in Settings › User guide (Guide.kt).
        // Receive | Send: the Send side lives in SendPanel (SendScreen.kt).
        val (modeSwitch, select) = iconSegmented(ui, listOf("Receive" to R.drawable.ic_down, "Send" to R.drawable.ic_up)) {
            setMode(it == 1, remember = true)
        }
        selectMode = select
        addView(modeSwitch, ui.lp(top = 16))
        receiveBody = ui.column {
            // Requests and progress go first, so Accept is on screen without scrolling.
            addView(askCard(), ui.lp(top = 14))
            progress = TransferProgressCard(host, LinkScene.Flow.TO_PHONE) { WifiReceive.stopTransfer() }
            addView(progress.view, ui.lp(top = 14))
            addView(heroCard(), ui.lp(top = 14))
            rowsBox = ui.column {
                val (location, locationSub) = iconRow(ui, R.drawable.ic_folder, "Download location") { openDownloads() }
                locationSub.text = "Internal storage › Download › ${WifiServer.FOLDER}"
                addView(location)
                addView(directCard(), ui.lp(top = 10))
                addView(recentCard(), ui.lp(top = 10))
            }
            addView(rowsBox, ui.lp(top = 12))
        }
        addView(receiveBody)
        addView(sendPanel.view.apply { visibility = View.GONE })
    }

    private var modeSet = false

    /** Switches between the Receive side (this class) and the Send side ([SendPanel]); [remember] keeps it for next time. */
    private fun setMode(send: Boolean, remember: Boolean = false) {
        view // make sure the screen is built
        if (remember) Prefs.setTransferSend(host, send)
        if (send == sendMode && modeSet) { host.setDock(if (send) sendPanel.dockButton else null); return }
        val first = !modeSet
        modeSet = true
        sendMode = send
        selectMode(if (send) 1 else 0)
        receiveBody.visibility = if (send) View.GONE else View.VISIBLE
        sendPanel.view.visibility = if (send) View.VISIBLE else View.GONE
        if (send) sendPanel.onShow() else sendPanel.onHide()
        // Send's main button stays above the bottom bar, so it is never hidden under it.
        host.setDock(if (send) sendPanel.dockButton else null)
        if (!first) host.scrollToTop()
    }

    override fun onShow() {
        WifiReceive.loadRecent(host)
        WifiReceive.listen(listener)
        WifiReceive.server?.announce()
        heroScene.animating = true
        handler.removeCallbacks(tick)
        handler.post(tick)
        // Opened from Share › Andromon, a picker or a send notification: the Send side. Else the side
        // a link asked for, else the one used last.
        val send = when {
            WifiSend.takeOpenRequest() -> true
            wanted != null -> wanted!!
            !modeSet -> Prefs.transferSend(host)
            else -> sendMode
        }
        wanted = null
        modeSet = modeSet && send == sendMode
        setMode(send)
        if (sendMode) sendPanel.onShow()
        refresh()
    }

    override fun onHide() {
        WifiReceive.unlisten(listener)
        heroScene.animating = false
        progress.scene.animating = false
        handler.removeCallbacks(tick)
        sendPanel.onHide()
    }

    override fun onPermissionsResult() {
        if (sendMode) sendPanel.onPermissionsResult()
        refresh()
        if (!startAfterPermission) return
        startAfterPermission = false
        if (Build.VERSION.SDK_INT < 29 &&
            host.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            WifiReceive.post { message = "Allow storage access so received files can be saved to Download." }
            return
        }
        ReceiveService.start(host)
    }

    // ---------- sections ----------

    // The headline: is this phone ready to receive? The laptop and phone, the state as the title, how
    // the computer sees the phone and the steps on the computer under it, then the one big button.
    private fun heroCard(): View {
        hero = ui.column {
            background = ui.rounded(color(R.color.peach), 28)
            setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(18))
        }
        hero.addView(ui.row {
            gravity = Gravity.CENTER_VERTICAL
            heroDot = View(context)
            addView(heroDot, ui.lp(w = ui.dp(8), h = ui.dp(8)))
            heroLabel = ui.text(13f, color(R.color.ink), ui.medium)
            addView(heroLabel, ui.lp(w = 0, weight = 1f, start = 8))
            addView(Guide.button(host, ui, "receive"), ui.lp(w = WRAP_CONTENT, start = 8))
        })
        heroScene = LinkScene(host, ui)
        hero.addView(heroScene, ui.lp(h = ui.dp(150), top = 4))
        heroTitle = ui.text(21f, color(R.color.ink), ui.medium) {
            gravity = Gravity.CENTER; letterSpacing = -0.01f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        hero.addView(heroTitle, ui.lp(top = 6))
        heroSub = ui.text(14f, color(R.color.ink_soft)) { gravity = Gravity.CENTER; setLineSpacing(ui.dp(2).toFloat(), 1f) }
        hero.addView(heroSub, ui.lp(top = 2))
        heroSteps = ui.text(13f, color(R.color.ink), ui.medium) {
            gravity = Gravity.CENTER
            background = ui.rounded(color(R.color.glass_strong), 14)
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
        }
        hero.addView(heroSteps, ui.lp(top = 12))

        details = ui.column {
            background = ui.rounded(color(R.color.glass_strong), 18)
            setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(12))
        }
        val (nRow, nValue) = ui.keyValue("Shown as")
        nameValue = nValue
        PrivacyBlur.always(nValue) // this phone's name
        details.addView(nRow, ui.lp(top = 10))
        val (aRow, aValue) = ui.keyValue("Address")
        addressRow = aRow; addressValue = aValue
        PrivacyBlur.always(aValue)
        details.addView(aRow, ui.lp(top = 10))
        val (lRow, lValue) = ui.keyValue("Wi‑Fi")
        linkRow = lRow; linkValue = lValue
        details.addView(lRow, ui.lp(top = 10))
        hero.addView(details, ui.lp(top = 10))

        toggle = ui.pill("", color(R.color.fab), color(R.color.on_fab), R.drawable.ic_power) { toggle() }.apply { minHeight = ui.dp(52) }
        hero.addView(toggle, ui.lp(top = 16))
        messageText = ui.text(14f, color(R.color.ink)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        PrivacyBlur.ifFound(messageText)
        hero.addView(messageText, ui.lp(top = 12))
        return hero
    }

    // Direct link: a setting for speed, kept out of the headline so it doesn't compete with
    // Turn on receiving. The switch turns it on or off; a line under it asks for what it needs.
    private fun directCard() = ui.column {
        background = ui.rounded(color(R.color.glass), 22)
        directSwitch = ui.toggle { on -> DirectLink.setEnabled(host, on); refresh() }
        directSwitch.contentDescription = "Direct link"
        val (row, sub) = iconRow(ui, R.drawable.ic_link, "Direct link", directSwitch)
        row.background = null
        sub.text = "Faster for big files · what is it?"
        sub.setOnClickListener { Guide.open(host, "direct") }
        addView(row)
        // Only when Android needs something first: what, and the button that does it.
        directNote = ui.text(13f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        directPill = ui.smallPill("")
        addView(ui.row {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(14))
            addView(directNote, ui.lp(w = 0, weight = 1f))
            addView(directPill, ui.lp(w = WRAP_CONTENT, start = 8))
        })
    }

    private fun askCard() = ui.card(color(R.color.good_bg), 18) {
        askCard = this
        addView(ui.row {
            addView(ui.chipIcon(R.drawable.ic_down, 40))
            addView(ui.column {
                askTitle = ui.text(18f, color(R.color.ink), ui.medium) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
                addView(askTitle)
                askMeta = ui.text(14f, color(R.color.ink_soft))
                addView(askMeta, ui.lp(top = 4))
                PrivacyBlur.ifFound(askTitle) // the sender's name
                PrivacyBlur.ifFound(askMeta) // its IP address
            }, ui.lp(w = 0, weight = 1f, start = 14))
        })
        askList = ui.column { setPadding(ui.dp(4), 0, ui.dp(4), 0) }
        addView(askList, ui.lp(top = 8))
        askDirect = ui.text(14f, color(R.color.ink)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        addView(askDirect, ui.lp(top = 12))
        askTimer = ui.text(13f, color(R.color.ink_soft))
        addView(askTimer, ui.lp(top = 12))
        addView(ui.row {
            addView(ui.pill("Decline", color(R.color.surface), color(R.color.ink)) { answer(false) }, ui.lp(w = 0, weight = 1f))
            addView(ui.pill("Accept", color(R.color.fab), color(R.color.on_fab), R.drawable.ic_check) { answer(true) },
                ui.lp(w = 0, weight = 1f, start = 10))
        }, ui.lp(top = 12))
    }

    /** Received files: one row with how many; tapping it opens the list (newest first) and its buttons. */
    private fun recentCard() = ui.column {
        background = ui.rounded(color(R.color.glass), 22)
        val (row, sub) = iconRow(ui, R.drawable.ic_clock, "Received files") {
            receivedOpen = !receivedOpen
            refresh()
        }
        row.background = ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 22))
        receivedSub = sub
        receivedChevron = row.getChildAt(row.childCount - 1)
        addView(row)
        receivedBody = ui.column {
            setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(14))
            recentEmpty = ui.text(14f, color(R.color.ink_soft)) { text = "Files you receive appear here."; setLineSpacing(ui.dp(2).toFloat(), 1f) }
            addView(recentEmpty, ui.lp(top = 4))
            recentList = ui.column()
            addView(recentList)
            addView(ui.row {
                clearPill = ui.smallPill("Clear") { WifiReceive.recent.clear(); WifiReceive.saveRecent(host); refresh() }
                addView(clearPill, ui.lp(w = WRAP_CONTENT))
                addView(ui.spacer(), ui.lp(w = 0, h = 1, weight = 1f))
                addView(ui.smallPill("Open Downloads") { openDownloads() }, ui.lp(w = WRAP_CONTENT, start = 8))
            }, ui.lp(top = 12))
        }
        addView(receivedBody)
    }

    // ---------- actions ----------

    private fun toggle() {
        if (WifiReceive.running || WifiReceive.starting) {
            ReceiveService.stop(host)
            return
        }
        // Accept/Decline while the app is in the background come as notifications. Refused for good (or
        // turned off in Android's settings): say so and offer the settings instead of starting silently
        // without them; "Not now" starts anyway.
        if (!Perms.granted(host, Perms.NOTIFICATIONS) && Perms.opensSettings(host, Perms.NOTIFICATIONS)) {
            Perms.ensure(host, Perms.NOTIFICATIONS,
                "Requests to send you files appear as notifications, so you can accept or decline them while the app is in the background.",
                onSkip = { startReceive(skipNotifications = true) })
            return
        }
        startReceive(skipNotifications = false)
    }

    private fun startReceive(skipNotifications: Boolean) {
        val ask = buildList {
            if (Build.VERSION.SDK_INT >= 33 && !skipNotifications) add(Manifest.permission.POST_NOTIFICATIONS) // Accept/Decline while in the background
            if (Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { host.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (ask.isNotEmpty()) {
            startAfterPermission = true
            ask.forEach { Prefs.setAskedPermission(host, it) } // so a refusal for good is recognised next time (Perms.blocked)
            host.requestPermissions(ask.toTypedArray(), 2)
        } else {
            ReceiveService.start(host)
        }
    }

    private fun answer(accept: Boolean) {
        WifiReceive.request?.let { WifiReceive.respond(it.id, accept) }
    }

    private fun openDownloads() {
        try {
            host.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        } catch (_: ActivityNotFoundException) {
            WifiReceive.post { message = "No Downloads app found. Look in Download/${WifiServer.FOLDER} with a file manager." }
        }
    }

    private fun open(item: WifiReceive.Saved) {
        val uri = Uri.parse(item.uri)
        if (uri.scheme == "file") { openDownloads(); return } // not indexed yet (Android 8–9)
        try {
            host.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: ActivityNotFoundException) {
            WifiReceive.post { message = "No app on this phone can open ${item.name}." }
        } catch (_: SecurityException) {
            WifiReceive.post { message = "${item.name} was moved or deleted." }
        }
    }

    // ---------- state ----------

    private fun onLan(): Boolean {
        val cm = host.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        if (caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return true
        return WifiServer.lanAddress() != null // e.g. this phone's own hotspot
    }

    private fun refresh() {
        val on = WifiReceive.running
        val starting = WifiReceive.starting && !on
        val lan = onLan()

        heroDot.background = ui.circle(color(when { on -> R.color.green_dot; !lan -> R.color.peach_dot; else -> R.color.ink_faint }))
        heroLabel.text = when { !lan -> "Not on Wi‑Fi"; on -> "Ready"; starting -> "Starting"; else -> "Off" }
        heroScene.state = when { !lan -> LinkScene.State.OFF; on || starting -> LinkScene.State.WAITING; else -> LinkScene.State.IDLE }
        heroScene.badgeIcon = if (!lan) R.drawable.ic_wifi_off else R.drawable.ic_wifi
        heroTitle.text = when {
            !lan -> "Not on Wi‑Fi"
            on -> "Ready to receive"
            starting -> "Starting…"
            else -> "Receive files from your computer"
        }
        heroSub.text = when {
            !lan -> "Join your computer's Wi‑Fi, or use this phone's hotspot"
            on -> "Your computer can see this phone"
            else -> "Turn on receiving to get files instantly"
        }
        heroSteps.visibility = if (on) View.VISIBLE else View.GONE
        heroSteps.text = "On the computer: Wi‑Fi transfer › Send files…"
        details.visibility = if (on) View.VISIBLE else View.GONE
        nameValue.text = WifiReceive.alias
        val addr = WifiServer.lanAddress()
        addressRow.visibility = if (addr != null) View.VISIBLE else View.GONE
        addressValue.text = if (WifiReceive.port == WifiServer.PORT) "$addr" else "$addr:${WifiReceive.port}"
        ui.setLabel(toggle, if (on || starting) "Turn off receiving" else "Turn on receiving")
        val link = WifiServer.wifiLink(host)
        linkRow.visibility = if (link != null) View.VISIBLE else View.GONE
        if (link != null) {
            val rssi = link.optInt("rssi", -127)
            val signal = when { rssi >= -60 -> "strong"; rssi >= -70 -> "fair"; rssi > -127 -> "weak"; else -> null }
            linkValue.text = listOfNotNull(link.optString("band").ifEmpty { null },
                link.optInt("linkMbps").takeIf { it > 0 }?.let { "$it Mbit/s" }, signal?.let { "$it signal" }).joinToString(" · ")
        }
        refreshDirect()
        messageText.text = WifiReceive.message.orEmpty()
        messageText.visibility = if (WifiReceive.message.isNullOrEmpty()) View.GONE else View.VISIBLE

        // Incoming request
        val r = WifiReceive.request
        askCard.visibility = if (r != null) View.VISIBLE else View.GONE
        if (r != null) incoming = r.files
        if (r != null && r.id != askShown) {
            askShown = r.id
            Pii.addKnown(r.from) // Blur personal data finds the name in the lines below
            askTitle.text = "${r.from} wants to send you " + if (r.files.size == 1) "a file" else "${r.files.size} files"
            askMeta.text = listOfNotNull(fmtSize(r.total), r.model, r.ip).joinToString(" · ")
            askList.removeAllViews()
            for ((name, size) in r.files.take(5)) {
                askList.addView(ui.row {
                    addView(ui.iconView(R.drawable.ic_file, color(R.color.ink_soft)), ui.lp(w = ui.dp(18), h = ui.dp(18)))
                    addView(ui.text(15f, color(R.color.ink)) {
                        text = name; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
                    }, ui.lp(w = 0, weight = 1f, start = 10))
                    addView(ui.text(14f, color(R.color.ink_soft)) { text = fmtSize(size) }, ui.lp(w = WRAP_CONTENT, start = 10))
                }, ui.lp(top = 10))
            }
            if (r.files.size > 5) askList.addView(ui.text(14f, color(R.color.ink_soft)) {
                text = "+ ${r.files.size - 5} more"
            }, ui.lp(top = 10, start = 28))
        }
        if (r != null) {
            askDirect.visibility = if (r.direct) View.VISIBLE else View.GONE
            askDirect.text = "Direct link: faster, over a private Wi‑Fi from this phone. Keep this app open."
        }
        if (r != null && askCard.tag != r.id) {
            askCard.tag = r.id
            setMode(false) // a new request while on the Send side: bring Accept into view
            host.scrollToTop()
        }
        if (r == null) askShown = null
        updateTimer()

        // Progress: while files arrive, the transfer card is all there is (besides a new request).
        val p = WifiReceive.progress
        progress.show(p != null)
        hero.visibility = if (p != null) View.GONE else View.VISIBLE
        rowsBox.visibility = if (p != null) View.GONE else View.VISIBLE
        if (p != null) {
            Pii.addKnown(p.from)
            val pct = if (p.total > 0) (p.received * 100 / p.total).toInt() else 100
            progress.title.text = "Receiving files…"
            progress.sub.text = "From ${p.from} · ${if (p.fileCount == 1) "1 file" else "${p.fileCount} files"} · ${fmtSize(p.total)}"
            progress.meter.fraction = if (p.total > 0) p.received.toFloat() / p.total else 1f
            progress.line.text = listOfNotNull("$pct%", "${fmtSize(p.received)} of ${fmtSize(p.total)}",
                if (p.bytesPerSec > 0) "${fmtSize(p.bytesPerSec)}/s" else null).joinToString(" · ")
            progress.via.text = p.via.orEmpty()
            progress.via.visibility = if (p.via == null) View.GONE else View.VISIBLE
            progress.cancelLabel("Stop")
            // The files in the order they were offered; the one arriving is filled by how much of it is here.
            val files = if (incoming.size == p.fileCount) incoming else emptyList()
            var before = 0L
            progress.setFiles(files.mapIndexed { i, (name, size) ->
                val state = when { i < p.filesDone -> TransferProgressCard.FileState.DONE; i == p.filesDone -> TransferProgressCard.FileState.ACTIVE
                    else -> TransferProgressCard.FileState.WAITING }
                val part = if (size > 0) ((p.received - before).toFloat() / size).coerceIn(0f, 1f) else null
                before += size
                TransferProgressCard.File("$i:$name", iconFor(name), name,
                    if (state == TransferProgressCard.FileState.ACTIVE && part != null) "${fmtSize(size)} · ${(part * 100).toInt()}%" else fmtSize(size),
                    state, part)
            })
        }

        // Received files
        val items = WifiReceive.recent
        val stamp = items.size * 31 + (items.firstOrNull()?.time?.hashCode() ?: 0) + (items.firstOrNull()?.uri?.hashCode() ?: 0)
        if (stamp != recentShown) {
            recentShown = stamp
            recentList.removeAllViews()
            for (item in items.take(20)) recentList.addView(recentRow(item), ui.lp(top = 8))
        }
        recentEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        clearPill.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        receivedSub.text = if (items.isEmpty()) "None yet" else
            "${if (items.size == 1) "1 file" else "${items.size} files"} · ${fmtSize(items.sumOf { it.size })}"
        receivedBody.visibility = if (receivedOpen) View.VISIBLE else View.GONE
        receivedChevron.rotation = if (receivedOpen) 90f else 0f
    }

    /** A file's icon from its name: pictures and videos, apps, anything else. */
    private fun iconFor(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp" -> R.drawable.ic_image
        "mp4", "mkv", "mov", "webm", "avi", "3gp" -> R.drawable.ic_video
        "mp3", "m4a", "flac", "wav", "ogg", "opus" -> R.drawable.ic_music
        "apk", "apks", "xapk" -> R.drawable.ic_apk
        else -> R.drawable.ic_file
    }

    private fun recentRow(item: WifiReceive.Saved) = ui.row {
        background = ui.pressable(ui.rounded(android.graphics.Color.TRANSPARENT, 20))
        setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
        val icon = when {
            item.mime.startsWith("image/") || item.mime.startsWith("video/") -> R.drawable.ic_image
            item.mime == "application/vnd.android.package-archive" -> R.drawable.ic_apk
            else -> R.drawable.ic_file
        }
        addView(ui.roundIcon(40, color(R.color.glass_strong), icon, color(R.color.ink), 19))
        addView(ui.column {
            addView(ui.text(15f, color(R.color.ink)) {
                text = item.name; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            Pii.addKnown(item.from)
            addView(ui.text(13f, color(R.color.ink_soft)) {
                text = listOf(fmtSize(item.size), item.from, ago(item.time)).joinToString(" · ")
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                PrivacyBlur.ifFound(this) // the sender's name
            }, ui.lp(top = 4))
        }, ui.lp(w = 0, weight = 1f, start = 12))
        setOnClickListener { open(item) }
    }

    private fun refreshDirect() {
        val state = DirectLink.state(host)
        // The switch is the setting; it can't be used where the phone can't host a private Wi‑Fi.
        directSwitch.isChecked = DirectLink.enabled(host) && state != DirectLink.State.UNSUPPORTED
        ui.setEnabled(directSwitch, state != DirectLink.State.UNSUPPORTED)
        directPill.visibility = View.VISIBLE
        when (state) {
            DirectLink.State.READY, DirectLink.State.OFF -> {
                directNote.text = ""
                directPill.visibility = View.GONE
            }
            DirectLink.State.NEEDS_PERMISSION -> {
                directNote.text = if (Build.VERSION.SDK_INT >= 33) "Needs the Nearby devices permission"
                    else "Needs location access (your location isn't used)"
                ui.stylePill(directPill, "Allow", color(R.color.fab), color(R.color.on_fab)) {
                    host.requestPermissions(arrayOf(DirectLink.permission), 3)
                }
            }
            DirectLink.State.NEEDS_LOCATION -> {
                directNote.text = "Needs Location turned on"
                ui.stylePill(directPill, "Settings", color(R.color.fab), color(R.color.on_fab)) {
                    runCatching { host.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                }
            }
            DirectLink.State.UNSUPPORTED -> {
                directNote.text = "Not on this phone while it uses Wi‑Fi"
                directPill.visibility = View.GONE
            }
        }
        (directNote.parent as View).visibility = if (directNote.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateTimer() {
        val r = WifiReceive.request ?: return
        val left = ((r.expires - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        askTimer.text = "Declines automatically in $left s"
        askTimer.gravity = Gravity.START
    }
}
