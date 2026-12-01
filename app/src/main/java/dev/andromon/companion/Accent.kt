package dev.andromon.companion

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The colour theme: the same five themes as Andromon on the computer (Settings › Appearance › Colour
 * theme), or "Same as computer", the default, which follows whatever the computer last sent
 * (`link.hello` / `link.accent`, its custom colour included).
 *
 * Lime is the colours in res/values/colors.xml and res/values-night/colors.xml. The others swap only the accent colours, in [Ui.color]:
 * the tokens and values are the computer's (pc/renderer/index.html, and pc/renderer/theme.js for a
 * custom colour), so both apps look alike. Ink, surfaces, warnings and the splash keep their colours.
 */
internal object Accent {

    /** The computer's tokens: --lime, --lime-soft, --green, --magenta, --good and the hero gradient. */
    class Palette(val lime: Int, val soft: Int, val green: Int, val magenta: Int, val good: Int, val hero: IntArray)

    class Theme(val id: String, val label: String, val light: Palette?, val dark: Palette?)

    private fun c(hex: String) = Color.parseColor(hex)
    private fun p(lime: String, soft: String, green: String, magenta: String, good: String, vararg hero: String) =
        Palette(c(lime), c(soft), c(green), c(magenta), c(good), hero.map(::c).toIntArray())

    // pc/renderer/index.html :root[data-accent=…]. In dark mode the computer keeps the light --green.
    val THEMES = listOf(
        Theme("lime", "Lime", null, null),
        Theme("ocean", "Ocean",
            p("#bfe0fb", "#e3f0fb", "#3d9be9", "#1f6fb8", "#2f8f6e", "#d6ecff", "#9fd0fb", "#6fb6f4"),
            p("#1c3a55", "#1b2a38", "#3d9be9", "#8cc8fa", "#7fdcc0", "#24507a", "#1d4266", "#173452")),
        Theme("sunset", "Sunset",
            p("#ffd2b8", "#fde9dc", "#f5824a", "#c4551f", "#2f8f6e", "#ffe3cf", "#ffc19c", "#ff9f73"),
            p("#55301c", "#38251b", "#f5824a", "#ffb38c", "#7fdcc0", "#7a4526", "#66391f", "#522d18")),
        Theme("violet", "Violet",
            p("#dcd3fb", "#eeeafc", "#8b6ff0", "#6548c9", "#2f8f6e", "#ebe4ff", "#cfc2fb", "#b3a0f6"),
            p("#382f5e", "#2a2640", "#8b6ff0", "#c3b3fb", "#7fdcc0", "#4d4080", "#40356b", "#332a57")),
        Theme("graphite", "Graphite",
            p("#dcdcd8", "#ebebe8", "#6c6d70", "#4a4b4e", "#2f8f6e", "#f2f2ee", "#dededa", "#c9c9c4"),
            p("#3a3b3e", "#2b2c2f", "#6c6d70", "#d0d1d3", "#7fdcc0", "#4a4b4f", "#3e3f43", "#333438")),
    )

    /** The phone's own choice: [SAME_AS_PC] or one of [THEMES]. */
    const val SAME_AS_PC = "pc"
    private val HEX = Regex("^#[0-9a-fA-F]{6}$")

    private fun sp(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun choice(ctx: Context): String = sp(ctx).getString("accent", null)?.takeIf { it == SAME_AS_PC || theme(it) != null } ?: SAME_AS_PC
    /** Settings draws itself again after this; other activities catch up in onResume ([signature]). */
    fun setChoice(ctx: Context, id: String) { sp(ctx).edit().putString("accent", id).apply() }

    private fun theme(id: String?) = THEMES.firstOrNull { it.id == id }

    /** What the computer last sent: a theme id, or "custom" with its colour. Lime until it has said. */
    private fun pcAccent(ctx: Context): Pair<String, String?> {
        val id = sp(ctx).getString("pc_accent", null)
        val color = sp(ctx).getString("pc_accent_color", null)
        return when {
            id == "custom" && color != null && HEX.matches(color) -> "custom" to color
            theme(id) != null -> id!! to null
            else -> "lime" to null
        }
    }

    /** "Ocean", or "Custom #2BB3A3": the computer's theme, for Settings. */
    fun pcLabel(ctx: Context): String = pcAccent(ctx).let { (id, color) -> if (id == "custom") "Custom ${color!!.uppercase()}" else theme(id)!!.label }

    /** The light and dark palettes in use, or null for Lime (the colours in the resources). */
    private fun palettes(ctx: Context): Pair<Palette, Palette>? {
        val (id, color) = choice(ctx).let { if (it == SAME_AS_PC) pcAccent(ctx) else it to null }
        if (id == "custom") return custom(color!!)
        val t = theme(id) ?: return null
        return if (t.light != null && t.dark != null) t.light to t.dark else null
    }

    /** Changes whenever the colours would: an activity built with another one draws itself again. */
    fun signature(ctx: Context): String = choice(ctx).let { if (it == SAME_AS_PC) pcAccent(ctx).toList().joinToString(":") else it }

    /** Maps colour resources to this theme's colours; built once per [Ui], like high contrast. */
    class Mapper(ctx: Context) {
        private val pals = palettes(ctx)
        private val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        /** The theme's colour for [id], or null to use the resource. */
        fun color(id: Int): Int? {
            val (l, d) = pals ?: return null
            val p = if (dark) d else l
            return when (id) {
                // --lime: the pastel cards and tiles
                R.color.lavender, R.color.mint, R.color.yellow, R.color.olive, R.color.sky, R.color.green,
                R.color.purple, R.color.blue, R.color.good_bg -> p.lime
                // --lime-soft
                R.color.salmon, R.color.peach, R.color.coral, R.color.pink, R.color.cream, R.color.green_tile,
                R.color.peach_tile, R.color.purple_strong, R.color.yellow_tile, R.color.blue_tile -> p.soft
                R.color.green_dot, R.color.chart, R.color.cat_salmon -> p.green
                R.color.magenta, R.color.blue_line -> p.magenta
                R.color.cat_teal -> l.magenta
                R.color.cat_yellow -> if (dark) l.lime else l.hero[1]
                R.color.good -> p.good
                R.color.hero_start -> p.hero[0]
                R.color.hero -> p.hero[1]
                R.color.hero_end -> p.hero[2]
                // Dark mode only: the bright accent of the main button and "lime" text (ink in light mode).
                R.color.fab, R.color.lime -> if (dark) l.lime else null
                else -> null
            }
        }
    }

    /** One-off views that don't go through a [Ui]. */
    fun color(ctx: Context, id: Int): Int = Mapper(ctx).color(id) ?: ctx.getColor(id)

    /**
     * API `link.accent` (and the accent in `link.hello`): {accent: "lime"|"ocean"|"sunset"|"violet"|
     * "graphite"|"custom", accentColor: "#rrggbb" for custom}. An unknown or missing accent is ignored,
     * so an older Andromon leaves the colours alone.
     */
    fun fromPc(ctx: Context, accent: String, color: String): JSONObject {
        val ok = theme(accent) != null || (accent == "custom" && HEX.matches(color))
        if (ok) {
            val before = signature(ctx)
            sp(ctx).edit().putString("pc_accent", accent)
                .putString("pc_accent_color", if (accent == "custom") color.lowercase() else null).apply()
            if (signature(ctx) != before) changed()
        }
        return JSONObject().put("ok", ok)
    }

    // ---------- change listeners (MainActivity draws itself again) ----------
    private val listeners = LinkedHashSet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    fun listen(l: () -> Unit) { synchronized(listeners) { listeners += l } }
    fun unlisten(l: () -> Unit) { synchronized(listeners) { listeners -= l } }
    private fun changed() = main.post { synchronized(listeners) { listeners.toList() }.forEach { it() } }

    // ---------- a custom colour: pc/renderer/theme.js palette(), the same steps ----------
    private fun rgb(c: Int) = doubleArrayOf(Color.red(c).toDouble(), Color.green(c).toDouble(), Color.blue(c).toDouble())

    private fun toHsl(c: Int): DoubleArray {
        val v = rgb(c).map { it / 255 }
        val mx = v.max(); val mn = v.min(); val l = (mx + mn) / 2; val d = mx - mn
        var h = 0.0; var s = 0.0
        if (d != 0.0) {
            s = d / (1 - abs(2 * l - 1))
            h = when (mx) {
                v[0] -> ((v[1] - v[2]) / d) % 6
                v[1] -> (v[2] - v[0]) / d + 2
                else -> (v[0] - v[1]) / d + 4
            }
            h = (h * 60 + 360) % 360
        }
        return doubleArrayOf(h, s * 100, l * 100)
    }

    private fun hsl(h: Double, s0: Double, l0: Double): Int {
        val s = s0.coerceIn(0.0, 100.0) / 100; val l = l0.coerceIn(0.0, 100.0) / 100
        val a = s * min(l, 1 - l)
        val ch = intArrayOf(0, 8, 4).map { n ->
            val k = (n + h / 30) % 12
            (255 * (l - a * max(-1.0, min(min(k - 3, 9 - k), 1.0)))).roundToInt().coerceIn(0, 255)
        }
        return Color.rgb(ch[0], ch[1], ch[2])
    }

    private fun lum(c: Int): Double {
        val v = rgb(c).map { val x = it / 255; if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2]
    }

    private fun contrast(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }

    /** Start at lightness [l0] and step until [on] reads at [minRatio]:1 or better. */
    private fun fit(h: Double, s: Double, l0: Double, step: Int, on: Int, minRatio: Double): Int {
        var l = l0; var c = hsl(h, s, l)
        while (contrast(c, on) < minRatio && l > 0 && l < 100) { l += step; c = hsl(h, s, l) }
        return c
    }

    private val INK = c("#292a2c"); private val INK_DARK = c("#f2f2f0"); private val WHITE = c("#ffffff")

    private fun custom(hex: String): Pair<Palette, Palette> {
        val (h, s0, l0) = toHsl(c(hex)).let { Triple(it[0], it[1], it[2]) }
        val s = min(s0, 92.0)
        val green = hsl(h, s, max(42.0, min(62.0, l0)))
        val light = Palette(fit(h, s, 86.0, 1, INK, 9.0), hsl(h, s * 0.75, 94.0), green, fit(h, s, 40.0, -1, WHITE, 4.5), c("#2f8f6e"),
            intArrayOf(fit(h, s, 91.0, 1, INK, 11.0), fit(h, s, 79.0, 1, INK, 8.0), fit(h, s, 67.0, 1, INK, 6.0)))
        val dark = Palette(fit(h, s * 0.5, 22.0, -1, INK_DARK, 9.0), hsl(h, s * 0.35, 16.0), green, hsl(h, s * 0.9, 76.0), c("#7fdcc0"),
            intArrayOf(fit(h, s * 0.55, 31.0, -1, INK_DARK, 6.0), fit(h, s * 0.55, 26.0, -1, INK_DARK, 7.0), fit(h, s * 0.55, 21.0, -1, INK_DARK, 9.0)))
        return light to dark
    }
}
