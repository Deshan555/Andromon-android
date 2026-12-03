// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView

/**
 * Connection details, a speed test, and ping / DNS lookup for any host. The card at the top is a
 * speedometer (SpeedDial) whose needle follows the speed test live, with ping, download and upload
 * under it and the button that runs a test; then the details. The explanations
 * are in Settings › User guide › Network tools (Guide.kt).
 */
internal class NetworkScreen(host: MainActivity) : Screen(host) {

    override val name = "Network"
    override val navIcon = R.drawable.ic_wifi
    override val navColor = R.color.bg

    private val cm = host.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var info: NetTools.Info? = null
    private var testing = false
    /** The last speed test: ping (ms), download and upload (Mbps). */
    private var result: Triple<Long?, Float, Float>? = null

    // A speedometer on the soft lime card: the needle follows the speed test live.
    private val dial by lazy {
        val s = StatusHero.Surface.HERO
        SpeedDial(host).apply { colors(StatusHero.softOf(ui, s), StatusHero.accentOf(ui, s), StatusHero.inkOf(ui, s), ui) }
    }
    private val hero by lazy {
        StatusHero(ui, bar = true, visual = dial, layout = StatusHero.Layout.CENTER, surface = StatusHero.Surface.HERO, visualDp = 200).also { softCard(ui, it) }
    }
    private lateinit var pingStat: TextView
    private lateinit var downStat: TextView
    private lateinit var upStat: TextView
    private lateinit var startButton: TextView
    private lateinit var rows: LinearLayout
    private lateinit var rowsEmpty: TextView

    private lateinit var hostInput: EditText
    private lateinit var pingButton: TextView
    private lateinit var lookupButton: TextView
    private lateinit var output: TextView

    override fun build(): View = ui.column {
        addView(ui.topBar("Network", host::goHome).first)
        addView(hero.view, ui.lp(top = 16))
        hero.meter!!.visibility = View.GONE // shown while a test runs
        // The dark button that runs a test, then ping, download and upload of the last one.
        startButton = dashButton(ui, "Start test", R.drawable.ic_speed) {}
        hero.extra.addView(startButton, ui.lp(top = 16))
        val (stripRow, values) = figureStrip(ui, listOf("Ping", "Download", "Upload"))
        pingStat = values[0]; downStat = values[1]; upStat = values[2]
        hero.extra.addView(stripRow, ui.lp(top = 12))
        refreshAction()

        addView(ui.section("Connection") {
            addView(Guide.button(host, ui, "network"), ui.lp(w = WRAP_CONTENT, start = 8))
        }, ui.lp(top = 26))
        addView(ui.glassCard(16) {
            rows = ui.column {}
            addView(rows)
            rowsEmpty = ui.text(14f, color(R.color.ink_soft)) { text = "Not connected." }
            addView(rowsEmpty)
        }, ui.lp(top = 12))

        addView(ui.section("Ping & DNS"), ui.lp(top = 26))
        addView(hostCard(), ui.lp(top = 12))
    }

    override fun onShow() {
        refreshInfo()
        if (callback == null) {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: android.net.NetworkCapabilities) = post()
                override fun onLost(network: Network) = post()
                private fun post() { host.runOnUiThread { if (!host.isDestroyed) refreshInfo() } }
            }
            runCatching { cm.registerDefaultNetworkCallback(cb) }.onSuccess { callback = cb }
        }
    }

    override fun onHide() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
    }

    // ---------- connection ----------

    private fun refreshInfo() {
        val i = NetTools.info(host)
        info = i
        val (label, dot) = when {
            !i.connected -> "Offline" to R.color.danger
            !i.validated -> "${i.kind} · no internet" to R.color.peach_dot
            else -> i.kind to R.color.good
        }
        hero.status(label, dot)
        if (!testing) showResult()

        rows.removeAllViews()
        for ((k, v) in i.rows) {
            val (row, value) = ui.keyValue(k)
            value.text = v
            PrivacyBlur.ifFound(value) // IP, gateway and DNS addresses; signal or "Metered" stay readable
            rows.addView(row, if (rows.childCount == 0) ui.lp() else ui.lp(top = 10))
        }
        rows.visibility = if (i.rows.isEmpty()) View.GONE else View.VISIBLE
        rowsEmpty.visibility = if (i.rows.isEmpty()) View.VISIBLE else View.GONE
    }

    /** The card when no test is running: whether the internet works, and the last result on the dial. */
    private fun showResult() {
        val i = info ?: return
        val r = result
        hero.title.text = when {
            !i.connected -> "Not connected"
            !i.validated -> "No internet access"
            else -> "Internet works"
        }
        hero.sub.text = i.detail
        hero.sub.visibility = if (i.detail.isEmpty()) View.GONE else View.VISIBLE
        hero.detail(if (i.connected) "Speed test uses up to ${if (smallTest()) "35 MB of mobile data" else "125 MB"}" else "")
        if (r == null) {
            dial.value = 0f; dial.figure = "–"; dial.caption = "Mbps"
            pingStat.text = "–"; downStat.text = "–"; upStat.text = "–"
        } else {
            val (ping, down, up) = r
            dial.value = down; dial.figure = fmtMbps(down); dial.caption = "Mbps download"
            pingStat.text = ping?.let { "$it ms" } ?: "–"
            downStat.text = fmtMbps(down)
            upStat.text = fmtMbps(up)
        }
        dial.contentDescription = if (r == null) "Speed test: not run yet"
            else "Last speed test: ${downStat.text} Mbps download, ${upStat.text} Mbps upload, ping ${pingStat.text}"
        refreshAction() // "Test again" after a result; off while offline
    }

    // ---------- speed test ----------

    /** Smaller test on mobile data, or when Save data is on. */
    private fun smallTest() = info?.metered == true || Prefs.saveData(host)

    private fun refreshAction() {
        setDashButton(ui, startButton, if (testing) "Testing…" else if (result == null) "Start test" else "Test again",
            R.drawable.ic_speed) { runSpeedTest() }
        startButton.contentDescription = "Run speed test"
        ui.setEnabled(startButton, !testing && info?.connected != false)
    }

    private fun runSpeedTest() {
        if (testing) return
        testing = true
        refreshAction()
        hero.say("")
        val meter = hero.meter!!
        meter.fraction = 0f
        meter.visibility = View.VISIBLE
        // The bar moves with time: ping, then up to 8 s of download and 8 s of upload.
        var from = 0f; var span = 0.1f; var since = SystemClock.uptimeMillis()
        var figure: TextView? = null // the result being measured, under the dial
        pingStat.text = "–"; downStat.text = "–"; upStat.text = "–"
        fun phase(name: String, start: Float, width: Float, caption: String, into: TextView?) = host.runOnUiThread {
            from = start; span = width; since = SystemClock.uptimeMillis()
            meter.fraction = start
            figure = into
            dial.value = 0f; dial.figure = "–"; dial.caption = caption
            hero.title.text = name
        }
        fun live(mbps: Float) = host.runOnUiThread {
            dial.value = mbps; dial.figure = fmtMbps(mbps)
            figure?.text = fmtMbps(mbps)
            meter.fraction = from + span * ((SystemClock.uptimeMillis() - since) / 8000f).coerceAtMost(1f)
        }
        val small = smallTest()
        background({
            phase("Measuring ping…", 0f, 0.1f, "Mbps", null)
            val ping = NetTools.latency()
            host.runOnUiThread { pingStat.text = ping?.let { "$it ms" } ?: "–" }
            phase("Downloading…", 0.1f, 0.45f, "Mbps download", downStat)
            val down = NetTools.download(if (small) 25_000_000 else 100_000_000, 8000, ::live)
            phase("Uploading…", 0.55f, 0.45f, "Mbps upload", upStat)
            val up = NetTools.upload(if (small) 10_000_000 else 25_000_000, 8000, ::live)
            Triple(ping, down, up)
        }) { r ->
            testing = false
            refreshAction()
            meter.visibility = View.GONE
            r.onSuccess { result = it }
                .onFailure { hero.say("Couldn't reach ${NetTools.SPEED_HOST}: ${it.message ?: it.javaClass.simpleName}") }
            showResult()
        }
    }

    private fun fmtMbps(v: Float) = if (v >= 100) "%.0f".format(v) else "%.1f".format(v)

    // ---------- ping & DNS ----------

    private fun hostCard() = ui.glassCard(16) {
        hostInput = EditText(context).apply {
            setText("google.com")
            hint = "Host name or IP address"
            textSize = 16f
            setTextColor(color(R.color.ink))
            setHintTextColor(color(R.color.ink_faint))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = ui.rounded(color(R.color.glass_strong), 18)
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_GO) { runPing(); true } else false }
        }
        addView(hostInput)
        addView(ui.row {
            pingButton = ui.pill("Ping", color(R.color.fab), color(R.color.on_fab), R.drawable.ic_timer) { runPing() }
            lookupButton = ui.pill("Look up", color(R.color.glass_strong), color(R.color.ink), R.drawable.ic_globe) { runLookup() }
            addView(pingButton, ui.lp(w = 0, weight = 1f))
            addView(lookupButton, ui.lp(w = 0, weight = 1f, start = 8))
        }, ui.lp(top = 10))
        output = ui.text(13f, color(R.color.ink)) {
            typeface = Typeface.MONOSPACE
            setLineSpacing(ui.dp(4).toFloat(), 1f)
            setTextIsSelectable(true)
            visibility = View.GONE
        }
        PrivacyBlur.ifFound(output) // ping and lookup lines carry IP addresses
        addView(output, ui.lp(top = 14))
    }

    private fun targetHost(): String? {
        val h = hostInput.text.toString().trim().removePrefix("https://").removePrefix("http://").substringBefore('/')
        host.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(hostInput.windowToken, 0)
        if (!NetTools.validHost(h)) {
            output.visibility = View.VISIBLE
            output.text = "Enter a host name like example.com or an IP address."
            return null
        }
        return h
    }

    private fun busy(on: Boolean) {
        ui.setEnabled(pingButton, !on)
        ui.setEnabled(lookupButton, !on)
    }

    private fun runPing() {
        val h = targetHost() ?: return
        busy(true)
        output.visibility = View.VISIBLE
        output.text = ""
        background({
            NetTools.ping(h) { line -> host.runOnUiThread { output.append(if (output.text.isEmpty()) line else "\n$line") } }
        }) { r ->
            busy(false)
            r.exceptionOrNull()?.let { output.append("\nPing failed: ${it.message}") }
        }
    }

    private fun runLookup() {
        val h = targetHost() ?: return
        busy(true)
        output.visibility = View.VISIBLE
        output.text = "Looking up $h…"
        background({
            // Addresses from Android's resolver, then the other record types (DnsRecords.kt). A name
            // with mail records but no address is still an answer.
            val addresses = runCatching { NetTools.lookup(h) }
            val records = runCatching { DnsRecords.lookup(host, h) }.getOrDefault(emptyList())
            if (records.isEmpty()) addresses.getOrThrow() else addresses.getOrDefault(emptyList()) + records
        }) { r ->
            busy(false)
            output.text = r.fold({ it.joinToString("\n") }, { "No DNS answer for $h (${it.message ?: "not found"})" })
        }
    }
}
