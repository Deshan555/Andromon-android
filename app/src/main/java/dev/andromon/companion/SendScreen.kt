// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView

/**
 * The Send side of the transfer screen (shown by [TransferScreen] under its "Receive | Send"
 * switch, and opened by the share target): the queue of things to send, the devices found on
 * the Wi‑Fi, and the running transfer. The work happens in [WifiSend] and [SendService].
 *
 * Top to bottom: What to send (Files, Photos, Videos, Apps, then the picked items), Where to send
 * it (the devices found), and the lime Send button docked above the bottom bar. While a transfer
 * runs, the transfer card ([TransferProgressCard]) takes their place.
 */
internal class SendPanel(private val host: MainActivity) {
    private val ui: Ui get() = host.ui
    private fun color(id: Int) = ui.color(id)

    private lateinit var progress: TransferProgressCard
    private lateinit var whatCard: View
    private lateinit var queueCard: LinearLayout
    private lateinit var whereCard: View
    private lateinit var footer: View
    /** Small pictures of the picked photos and videos, by item id (null while one loads or there is none). */
    private val thumbs = HashMap<String, android.graphics.Bitmap?>()

    private lateinit var pinCard: LinearLayout
    private lateinit var pinTitle: TextView
    private lateinit var pinInput: EditText

    private lateinit var doneCard: LinearLayout
    private lateinit var doneTitle: TextView
    private lateinit var doneText: TextView

    private lateinit var queueCount: TextView
    private lateinit var queueList: LinearLayout
    private lateinit var queueButtons: View
    private lateinit var clearPill: TextView
    private var queueShown = ""
    private val queueSubs = ArrayList<Pair<WifiSend.Item, TextView>>()

    private lateinit var refreshPill: TextView
    private lateinit var deviceList: LinearLayout
    private lateinit var deviceEmpty: TextView
    private lateinit var addressRow: LinearLayout
    private lateinit var addressInput: EditText
    private lateinit var addressPill: TextView
    private lateinit var scanPill: TextView
    private var devicesShown = ""

    private lateinit var sendButton: TextView
    /** The Send button, docked above the bottom bar by [TransferScreen] while this side is shown. */
    val dockButton: View get() { view; return sendButton }
    private lateinit var messageText: TextView

    private val listener: () -> Unit = { refresh() }
    private var shown = false
    private var sendAfterPermission = false
    private var askedNotifications = false

    val view: View by lazy { build() }

    private fun build(): View = ui.column {
        progress = TransferProgressCard(host, LinkScene.Flow.TO_COMPUTER) { WifiSend.cancel() }
        addView(progress.view, ui.lp(top = 14))
        addView(pinCard(), ui.lp(top = 12))
        addView(doneCard(), ui.lp(top = 12))
        whatCard = whatCard()
        addView(whatCard, ui.lp(top = 14))
        queueCard = ui.column {
            background = ui.rounded(color(R.color.glass), 22)
            setPadding(ui.dp(14), ui.dp(4), ui.dp(10), ui.dp(4))
            queueList = ui.column()
            addView(queueList)
        }
        addView(queueCard, ui.lp(top = 10))
        whereCard = deviceCard()
        addView(whereCard, ui.lp(top = 12))
        // The main button, docked above the bottom bar: the lime of the app, like the chosen side.
        sendButton = ui.pill("Send", color(R.color.hero), color(R.color.ink), R.drawable.ic_up) { send() }.apply {
            textSize = 16f; minHeight = ui.dp(56)
        }
        messageText = ui.text(14f, color(R.color.ink)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        PrivacyBlur.ifFound(messageText)
        addView(messageText, ui.lp(top = 12))
        // How sending works, and the privacy notes: Settings › User guide (Guide.kt).
        footer = ui.row {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.text(13f, color(R.color.ink_soft)) { text = "Encrypted · nothing goes until both sides agree" }, ui.lp(w = 0, weight = 1f))
            addView(Guide.button(host, ui, "send"), ui.lp(w = WRAP_CONTENT, start = 8))
        }
        addView(footer, ui.lp(top = 12))
    }

    // ---------- lifecycle (driven by TransferScreen) ----------

    fun onShow() {
        if (!shown) { shown = true; WifiSend.listen(listener) }
        progress.scene.animating = progress.view.visibility == View.VISIBLE
        // Back from Scan code (QrScanActivity) with a code: look for the device it names.
        QrScanActivity.scanned?.let { QrScanActivity.scanned = null; WifiSend.addFromCode(host, it) }
        val stale = System.currentTimeMillis() - WifiSend.lastScan > 20_000
        if (!WifiSend.active && (WifiSend.devices.isEmpty() || stale)) WifiSend.scan(host, sweep = false)
        refresh()
    }

    fun onHide() {
        if (shown) { shown = false; WifiSend.unlisten(listener) }
        progress.scene.animating = false
    }

    fun onPermissionsResult() {
        if (!sendAfterPermission) return
        sendAfterPermission = false
        SendService.start(host) // with or without notifications: the transfer itself doesn't need them
    }

    // ---------- sections ----------

    private fun pinCard() = ui.card(color(R.color.good_bg), 18) {
        pinCard = this
        pinTitle = ui.text(18f, color(R.color.ink), ui.medium) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        PrivacyBlur.ifFound(pinTitle)
        addView(pinTitle)
        addView(ui.text(14f, color(R.color.ink_soft)) {
            text = "Shown in that device's receiving settings"
        }, ui.lp(top = 4))
        pinInput = input("PIN", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) { submitPin() }
        addView(pinInput, ui.lp(top = 12))
        addView(ui.row {
            addView(ui.pill("Cancel", color(R.color.surface), color(R.color.ink)) { WifiSend.cancel() }, ui.lp(w = 0, weight = 1f))
            addView(ui.pill("Continue", color(R.color.fab), color(R.color.on_fab), R.drawable.ic_check) { submitPin() },
                ui.lp(w = 0, weight = 1f, start = 10))
        }, ui.lp(top = 12))
    }

    private fun doneCard() = ui.card(color(R.color.good_bg), 18) {
        doneCard = this
        addView(ui.row {
            doneTitle = ui.text(18f, color(R.color.ink), ui.medium) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
            addView(doneTitle, ui.lp(w = 0, weight = 1f))
            addView(ui.pill("OK", color(R.color.surface), color(R.color.ink)) { WifiSend.dismissDone() }.apply {
                textSize = 14f; minHeight = ui.dp(34)
            }, ui.lp(w = WRAP_CONTENT, start = 10))
        })
        doneText = ui.text(14f, color(R.color.ink)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        addView(doneText, ui.lp(top = 8))
        PrivacyBlur.ifFound(doneTitle)
        PrivacyBlur.ifFound(doneText)
    }

    /** A header (icon tile, title, how much is picked, Clear) and four tiles to pick from. */
    private fun whatCard() = ui.column {
        background = ui.rounded(color(R.color.glass), 22)
        setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
        addView(ui.row {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.iconTile(R.drawable.ic_folder, color(R.color.ink), color(R.color.peach), 44, 22), ui.lp(w = ui.dp(44), h = ui.dp(44)))
            addView(ui.column {
                addView(ui.text(16f, color(R.color.ink), ui.medium) { text = "What to send" })
                queueCount = ui.text(13f, color(R.color.ink_soft)) { maxLines = 1 }
                addView(queueCount, ui.lp(top = 2))
            }, ui.lp(w = 0, weight = 1f, start = 14))
            clearPill = ui.smallPill("Clear") { WifiSend.clearQueue() }
            addView(clearPill, ui.lp(w = WRAP_CONTENT, start = 8))
        })
        queueButtons = ui.row {
            listOf(
                Triple(R.drawable.ic_file, "Files") { pick(ShareActivity.ACTION_PICK_FILES) },
                Triple(R.drawable.ic_image, "Photos") { pick(ShareActivity.ACTION_PICK_PHOTOS) },
                Triple(R.drawable.ic_video, "Videos") { pick(ShareActivity.ACTION_PICK_VIDEOS) },
                Triple(R.drawable.ic_apps, "Apps") { pickApps() },
            ).forEachIndexed { i, (icon, label, go) ->
                addView(ui.column {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = ui.pressable(android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = ui.dp(18).toFloat(); setColor(color(R.color.surface)); setStroke(ui.dp(1f), color(R.color.line))
                    })
                    setPadding(ui.dp(4), ui.dp(14), ui.dp(4), ui.dp(12))
                    addView(ui.iconView(icon, color(R.color.ink)), ui.lp(w = ui.dp(24), h = ui.dp(24)))
                    addView(ui.text(13f, color(R.color.ink)) { text = label; gravity = Gravity.CENTER; maxLines = 1 }, ui.lp(w = WRAP_CONTENT, top = 8))
                    contentDescription = "Add $label"
                    setOnClickListener { go() }
                }, ui.lp(w = 0, weight = 1f, start = if (i == 0) 0 else 8))
            }
        }
        addView(queueButtons, ui.lp(top = 14))
    }

    /** A header (icon tile, title, Refresh), the devices found, then Enter address and Scan code. */
    private fun deviceCard() = ui.column {
        background = ui.rounded(color(R.color.glass), 22)
        setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
        addView(ui.row {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.iconTile(R.drawable.ic_desktop, color(R.color.ink), color(R.color.peach), 44, 22), ui.lp(w = ui.dp(44), h = ui.dp(44)))
            addView(ui.column {
                addView(ui.text(16f, color(R.color.ink), ui.medium) { text = "Where to send it" })
                addView(ui.text(13f, color(R.color.ink_soft)) { text = "Devices on this Wi‑Fi" }, ui.lp(top = 2))
            }, ui.lp(w = 0, weight = 1f, start = 14))
            refreshPill = ui.smallPill("Refresh", false, R.drawable.ic_refresh)
            addView(refreshPill, ui.lp(w = WRAP_CONTENT, start = 8))
        })
        deviceEmpty = ui.text(14f, color(R.color.ink_soft)) { setLineSpacing(ui.dp(2).toFloat(), 1f) }
        addView(deviceEmpty, ui.lp(top = 12))
        deviceList = ui.column()
        addView(deviceList, ui.lp(top = 4))
        addressPill = ui.pill("Enter address", color(R.color.surface), color(R.color.ink), R.drawable.ic_globe) {
            addressRow.visibility = View.VISIBLE
            // Only this pill gives way to the address field: hiding both left no way to Scan code.
            addressPill.visibility = View.GONE
            addressInput.requestFocus()
            host.getSystemService(InputMethodManager::class.java)?.showSoftInput(addressInput, 0)
        }
        scanPill = ui.pill("Scan code", color(R.color.surface), color(R.color.ink), R.drawable.ic_qr) {
            runCatching { host.startActivity(Intent(host, QrScanActivity::class.java)) }
        }
        // Side by side; one above the other when a large text size wouldn't fit both labels.
        val stacked = Prefs.textSize(host).scale >= 1.3f
        addView(if (stacked) ui.column {
            addView(addressPill)
            addView(scanPill, ui.lp(top = 8))
        } else ui.row {
            addView(addressPill, ui.lp(w = 0, weight = 1f))
            addView(scanPill, ui.lp(w = 0, weight = 1f, start = 8))
        }, ui.lp(top = 14))
        addressRow = ui.row {
            visibility = View.GONE
            addressInput = input("192.168.1.20", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { addAddress() }
            addView(addressInput, ui.lp(w = 0, weight = 1f))
            addView(ui.pill("Add", color(R.color.fab), color(R.color.on_fab)) { addAddress() }, ui.lp(w = WRAP_CONTENT, start = 8))
            // The field can be put away again without adding anything.
            addView(ui.circleButton(R.drawable.ic_close, "Close address field") { closeAddress() }, ui.lp(w = ui.dp(42), h = ui.dp(42), start = 6))
        }
        addView(addressRow, ui.lp(top = 14))
    }

    private fun input(hintText: String, type: Int, onGo: () -> Unit) = EditText(host).apply {
        hint = hintText
        textSize = 16f
        setTextColor(color(R.color.ink))
        setHintTextColor(color(R.color.ink_faint))
        isSingleLine = true
        inputType = type
        imeOptions = EditorInfo.IME_ACTION_GO
        background = ui.rounded(color(R.color.glass_strong), 18)
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
        setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_GO) { onGo(); true } else false }
    }

    // ---------- actions ----------

    private fun pick(action: String) {
        if (WifiSend.active) return
        runCatching { host.startActivity(Intent(host, ShareActivity::class.java).setAction(action)) }
    }

    /** Apps on this phone (the ones downloaded), ticked in a list; their APK files join the queue. */
    private fun pickApps() {
        if (WifiSend.active) return
        val pm = host.packageManager
        kotlin.concurrent.thread(name = "send-apps-list", isDaemon = true) {
            val apps = runCatching {
                pm.getInstalledApplications(0)
                    .filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != host.packageName }
                    .map { it.packageName to pm.getApplicationLabel(it).toString() }
                    .sortedBy { it.second.lowercase() }
            }.getOrDefault(emptyList())
            host.runOnUiThread {
                if (host.isDestroyed) return@runOnUiThread
                if (apps.isEmpty()) { WifiSend.post { message = "No downloaded apps found on this phone." }; return@runOnUiThread }
                val ticked = BooleanArray(apps.size)
                android.app.AlertDialog.Builder(host)
                    .setTitle("Send apps")
                    .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), ticked) { _, i, on -> ticked[i] = on }
                    .setPositiveButton("Add") { _, _ ->
                        val picked = apps.filterIndexed { i, _ -> ticked[i] }.map { it.first }
                        if (picked.isNotEmpty()) WifiSend.addApps(host, picked)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
    }

    /** The picture of a picked photo or video, read small off the main thread (Android 10+); null meanwhile. */
    private fun thumbOf(item: WifiSend.Item): android.graphics.Bitmap? {
        val uri = item.uri ?: return null
        if (Build.VERSION.SDK_INT < 29 || uri.scheme != "content" || !(item.mime.startsWith("image/") || item.mime.startsWith("video/"))) return null
        if (item.id in thumbs) return thumbs[item.id]
        thumbs[item.id] = null
        kotlin.concurrent.thread(name = "send-thumb", isDaemon = true) {
            val bmp = runCatching { host.contentResolver.loadThumbnail(uri, android.util.Size(120, 120), null) }.getOrNull() ?: return@thread
            host.runOnUiThread { thumbs[item.id] = bmp; queueShown = ""; refresh() }
        }
        return null
    }

    private fun iconOf(item: WifiSend.Item) = when {
        item.text != null -> R.drawable.ic_sms
        item.mime.startsWith("image/") -> R.drawable.ic_image
        item.mime.startsWith("video/") -> R.drawable.ic_video
        item.mime.startsWith("audio/") -> R.drawable.ic_music
        item.mime == "application/vnd.android.package-archive" -> R.drawable.ic_apk
        else -> R.drawable.ic_file
    }

    private fun hideKeyboard(v: View) {
        (host.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    private fun closeAddress() {
        hideKeyboard(addressInput)
        addressInput.setText("")
        addressRow.visibility = View.GONE
        addressPill.visibility = View.VISIBLE
    }

    private fun addAddress() {
        val typed = addressInput.text.toString().trim()
        if (typed.isEmpty()) return
        hideKeyboard(addressInput)
        WifiSend.addAddress(host, typed)
    }

    private fun submitPin() {
        val pin = pinInput.text.toString().trim()
        if (pin.isEmpty()) return
        hideKeyboard(pinInput)
        pinInput.setText("")
        WifiSend.submitPin(pin)
    }

    private fun send() {
        if (WifiSend.active || WifiSend.queue.isEmpty() || WifiSend.selectedDevice() == null) return
        // Notifications show the progress and Cancel while the app is in the background: ask once.
        if (Build.VERSION.SDK_INT >= 33 && !askedNotifications &&
            host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askedNotifications = true
            sendAfterPermission = true
            host.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4)
            return
        }
        SendService.start(host)
    }

    // ---------- state ----------

    private fun refresh() {
        val active = WifiSend.active
        val p = WifiSend.progress
        val dev = WifiSend.selectedDevice()
        Pii.addKnown(p?.to, WifiSend.done?.to, dev?.alias) // Blur personal data finds these names in the lines below

        // Progress: while a transfer runs, the transfer card takes the place of the rest.
        val showProg = p != null && p.stage != WifiSend.Stage.PIN
        if (showProg != (progress.view.visibility == View.VISIBLE)) progress.show(showProg && shown)
        progress.view.visibility = if (showProg) View.VISIBLE else View.GONE
        whatCard.visibility = if (active) View.GONE else View.VISIBLE
        whereCard.visibility = if (active) View.GONE else View.VISIBLE
        footer.visibility = if (active) View.GONE else View.VISIBLE
        sendButton.visibility = if (active) View.GONE else View.VISIBLE
        if (p != null && showProg) {
            val items = if (p.fileCount == 1) "1 item" else "${p.fileCount} items"
            progress.cancelLabel("Cancel")
            progress.via.visibility = View.GONE
            when (p.stage) {
                WifiSend.Stage.PREPARING -> {
                    progress.title.text = "Getting ready…"
                    progress.sub.text = "To ${p.to} · reading $items"
                    progress.meter.fraction = 0f
                    progress.line.text = ""
                }
                WifiSend.Stage.WAITING -> {
                    progress.title.text = "Waiting for ${p.to}"
                    progress.sub.text = "$items · ${fmtSize(p.total)}"
                    progress.meter.fraction = 0f
                    progress.line.text = "Accept the transfer on ${p.to}"
                }
                else -> {
                    val pct = if (p.total > 0) (p.sent * 100 / p.total).toInt().coerceIn(0, 100) else 100
                    progress.title.text = "Sending files…"
                    progress.sub.text = "To ${p.to} · ${p.filesDone} of $items · ${fmtSize(p.total)}"
                    progress.meter.fraction = if (p.total > 0) (p.sent.toFloat() / p.total).coerceIn(0f, 1f) else 1f
                    progress.line.text = listOfNotNull("$pct%", "${fmtSize(p.sent)} of ${fmtSize(p.total)}",
                        if (p.bytesPerSec > 0) "${fmtSize(p.bytesPerSec)}/s" else null).joinToString(" · ")
                }
            }
            progress.setFiles(WifiSend.queue.take(30).map { item ->
                val state = when (item.state) {
                    WifiSend.ItemState.QUEUED -> TransferProgressCard.FileState.WAITING
                    WifiSend.ItemState.SENDING -> TransferProgressCard.FileState.ACTIVE
                    WifiSend.ItemState.DONE -> TransferProgressCard.FileState.DONE
                    else -> TransferProgressCard.FileState.FAILED
                }
                val part = if (item.size > 0) (item.sent.toFloat() / item.size).coerceIn(0f, 1f) else null
                TransferProgressCard.File(item.id, iconOf(item), if (item.text != null) "Text" else item.name,
                    if (state == TransferProgressCard.FileState.ACTIVE && part != null) "${fmtSize(item.size)} · ${(part * 100).toInt()}%" else describe(item),
                    state, part, thumbs[item.id])
            })
        }

        // PIN
        val needPin = p?.stage == WifiSend.Stage.PIN
        if (needPin && pinCard.visibility != View.VISIBLE) host.scrollToTop()
        pinCard.visibility = if (needPin) View.VISIBLE else View.GONE
        if (p != null && needPin) {
            pinTitle.text = if (p.pinWrong) "That PIN wasn't right. Type ${p.to}'s PIN again." else "${p.to} asks for its PIN"
        }

        // Summary of the last transfer
        val d = WifiSend.done
        doneCard.visibility = if (d != null && !active) View.VISIBLE else View.GONE
        if (d != null) {
            val clean = d.problem == null && d.failed.isEmpty()
            doneCard.background = ui.rounded(color(if (clean) R.color.good_bg else R.color.surface), 26)
            val files = if (d.sent == 1) "1 item" else "${d.sent} items"
            doneTitle.text = when {
                d.cancelled -> "Transfer cancelled"
                clean -> "Sent $files to ${d.to}"
                d.sent > 0 -> "Sent $files to ${d.to}; ${d.count - d.sent} not sent"
                else -> "Nothing was sent to ${d.to}"
            }
            val lines = ArrayList<String>()
            d.problem?.let { lines += it }
            if (d.cancelled && d.sent > 0) lines += "$files arrived before you cancelled."
            if (clean) lines += fmtSize(d.bytes)
            d.failed.take(5).forEach { lines += "${it.first}: ${it.second}" }
            if (d.failed.size > 5) lines += "+ ${d.failed.size - 5} more not sent"
            if (!clean && d.count - d.sent > 0 && WifiSend.queue.isNotEmpty()) lines += "What wasn't sent is still in the list below, so you can try again."
            doneText.text = lines.joinToString("\n")
        }

        // Queue
        val q = WifiSend.queue
        val known = q.filter { it.size >= 0 }.sumOf { it.size }
        queueCount.text = when {
            WifiSend.adding -> "Adding…"
            q.isEmpty() -> "Nothing picked yet"
            else -> (if (q.size == 1) "1 item selected" else "${q.size} items selected") + " · ${fmtSize(known)}"
        }
        val stamp = q.joinToString(",") { "${it.id}:${it.state.ordinal}" } + "|$active"
        if (stamp != queueShown) {
            queueShown = stamp
            queueList.removeAllViews()
            queueSubs.clear()
            q.take(60).forEachIndexed { i, item ->
                if (i > 0) queueList.addView(View(host).apply { setBackgroundColor(color(R.color.line)) },
                    LinearLayout.LayoutParams(-1, maxOf(1, ui.dp(0.5f))).apply { marginStart = ui.dp(54) })
                queueList.addView(queueRow(item, active))
            }
            if (q.size > 60) queueList.addView(ui.text(14f, color(R.color.ink_soft)) { text = "+ ${q.size - 60} more" },
                ui.lp(top = 10, start = 56))
        }
        for ((item, sub) in queueSubs) sub.text = describe(item)
        queueCard.visibility = if (q.isEmpty() || active) View.GONE else View.VISIBLE
        clearPill.visibility = if (q.isEmpty() || active) View.GONE else View.VISIBLE
        queueButtons.visibility = if (active) View.GONE else View.VISIBLE

        // Devices
        val scanning = WifiSend.scanning
        val rescan: (() -> Unit)? = if (scanning) null else ({ WifiSend.scan(host, sweep = true) })
        ui.stylePill(refreshPill, if (scanning) "Looking…" else "Refresh", color(R.color.glass_strong),
            color(if (scanning) R.color.ink_soft else R.color.ink), R.drawable.ic_refresh,
            rescan)
        val devs = WifiSend.devices
        val dStamp = devs.joinToString(",") { "${it.key}:${it.ip}:${it.port}:${it.alias}" } + "|${WifiSend.selected}|$active"
        if (dStamp != devicesShown) {
            devicesShown = dStamp
            deviceList.removeAllViews()
            for (x in devs) deviceList.addView(deviceRow(x, x.key == WifiSend.selected, active), ui.lp(top = 8))
        }
        deviceEmpty.visibility = if (devs.isEmpty()) View.VISIBLE else View.GONE
        deviceEmpty.text = when {
            scanning -> "Looking for devices on this Wi‑Fi…"
            WifiServer.lanAddress() == null -> "Connect to the same Wi‑Fi as the other device."
            else -> "No devices found. Turn on Wi‑Fi transfer in Andromon on the computer, then Refresh."
        }
        if (WifiSend.probing) ui.setLabel(addressPill, "Checking…") else ui.setLabel(addressPill, "Enter address")
        val addressPills = addressPill.parent as View // "Enter address" and "Scan code", side by side
        if (active) { addressRow.visibility = View.GONE; addressPills.visibility = View.GONE }
        else {
            addressPills.visibility = View.VISIBLE
            addressPill.visibility = if (addressRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        ui.setEnabled(scanPill, !WifiSend.probing)

        // Send button
        val count = (if (q.size == 1) "1 item" else "${q.size} items") + if (known > 0) " (${fmtSize(known)})" else ""
        ui.setLabel(sendButton, when {
            active -> "Sending…"
            q.isEmpty() -> "Send"
            dev == null -> "Send $count"
            PrivacyBlur.enabled(host) -> "Send $count" // a button isn't blurred: leave the name out
            else -> "Send $count to ${dev.alias.take(20)}"
        })
        ui.setEnabled(sendButton, !active && q.isNotEmpty() && dev != null && !WifiSend.adding)

        val note = WifiSend.message ?: when {
            active -> null
            dev != null && !dev.https -> "${dev.alias} has encryption turned off: files sent to it can be read by others on this Wi‑Fi."
            q.isNotEmpty() && dev == null && devs.isNotEmpty() -> "Pick the device to send to."
            else -> null
        }
        messageText.text = note.orEmpty()
        messageText.visibility = if (note.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun describe(item: WifiSend.Item): String = when (item.state) {
        WifiSend.ItemState.QUEUED -> if (item.size >= 0) fmtSize(item.size) else "Size not known yet"
        WifiSend.ItemState.SENDING -> "Sending · ${fmtSize(item.sent)} of ${fmtSize(item.size.coerceAtLeast(0))}"
        WifiSend.ItemState.DONE -> "Sent"
        WifiSend.ItemState.FAILED -> item.error ?: "Not sent"
        WifiSend.ItemState.SKIPPED -> "Not taken by the other device"
    }

    private fun queueRow(item: WifiSend.Item, active: Boolean) = ui.row {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, ui.dp(10), 0, ui.dp(10))
        addView(thumbTile(ui, iconOf(item), thumbOf(item), 42), ui.lp(w = ui.dp(42), h = ui.dp(42)))
        addView(ui.column {
            addView(ui.text(15f, color(R.color.ink), ui.medium) {
                text = if (item.text != null) String(item.text, Charsets.UTF_8).take(80).replace('\n', ' ') else item.name
                maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
                if (item.text != null) PrivacyBlur.always(this) // the text itself, e.g. a copied message
            })
            val sub = ui.text(13f, color(if (item.state == WifiSend.ItemState.FAILED) R.color.danger else R.color.ink_soft)) {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }
            queueSubs += item to sub
            addView(sub, ui.lp(top = 2))
        }, ui.lp(w = 0, weight = 1f, start = 12))
        if (!active) addView(ui.roundIcon(36, android.graphics.Color.TRANSPARENT, R.drawable.ic_close, color(R.color.ink_soft), 18).apply {
            background = ui.pressable(ui.circle(android.graphics.Color.TRANSPARENT))
            contentDescription = "Remove ${item.name}"
            setOnClickListener { WifiSend.remove(item) }
        }, ui.lp(w = ui.dp(36), h = ui.dp(36), start = 6))
    }

    private fun deviceRow(d: WifiSend.Device, chosen: Boolean, active: Boolean) = ui.row {
        gravity = Gravity.CENTER_VERTICAL
        background = ui.pressable(ui.rounded(color(if (chosen) R.color.peach else R.color.surface), 20))
        setPadding(ui.dp(10), ui.dp(10), ui.dp(12), ui.dp(10))
        val icon = when (d.type.lowercase()) {
            "mobile" -> R.drawable.ic_cell
            "web" -> R.drawable.ic_globe
            else -> R.drawable.ic_desktop
        }
        addView(ui.iconTile(icon, color(R.color.ink), color(R.color.glass_strong), 42, 22), ui.lp(w = ui.dp(42), h = ui.dp(42)))
        addView(ui.column {
            addView(ui.text(15f, color(R.color.ink), ui.medium) {
                text = d.alias; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                PrivacyBlur.always(this)
            })
            // A green dot: found on this Wi‑Fi; then what it is and its address.
            addView(ui.row {
                gravity = Gravity.CENTER_VERTICAL
                addView(View(context).apply { background = ui.circle(color(R.color.green_dot)) }, ui.lp(w = ui.dp(7), h = ui.dp(7)))
                addView(ui.text(12f, color(R.color.ink_soft)) {
                    text = listOfNotNull(
                        "On the same Wi‑Fi",
                        when (d.type.lowercase()) { "mobile" -> "Phone"; "desktop" -> "Computer"; "web" -> "Browser"; "server" -> "Server"; "headless" -> "Server"; else -> null },
                        if (d.port == WifiServer.PORT) d.ip else "${d.ip}:${d.port}",
                        if (d.pinned) "ID ${d.fingerprint.take(8).uppercase()}" else if (!d.https) "not encrypted" else null,
                    ).joinToString(" · ")
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    PrivacyBlur.ifFound(this) // its IP address
                }, ui.lp(w = 0, weight = 1f, start = 6))
            }, ui.lp(top = 3))
        }, ui.lp(w = 0, weight = 1f, start = 12))
        addView(ui.iconView(if (chosen) R.drawable.ic_check_circle else R.drawable.ic_chevron_right, color(if (chosen) R.color.good else R.color.ink_soft)),
            ui.lp(w = ui.dp(22), h = ui.dp(22), start = 8))
        contentDescription = "Send to ${d.alias}"
        if (!active) setOnClickListener { WifiSend.select(d.key) }
    }

}
