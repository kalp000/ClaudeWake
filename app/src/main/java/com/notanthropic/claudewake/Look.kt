package com.notanthropic.claudewake

import android.content.Context
import android.graphics.Color

/**
 * Everything about how the app looks and is laid out, chosen by the user in Settings.
 *
 * Two built-in looks:
 *  - NOTEBOOK: warm paper, ink and a terracotta pen (the default).
 *  - NIGHT: the original dark look.
 * Anything the user changes by hand is kept as CUSTOM, starting from whichever look was active.
 */
object Look {
    const val NOTEBOOK = "notebook"
    const val NIGHT = "night"
    const val CUSTOM = "custom"

    class Palette(
        val paper: Int, val text: Int, val muted: Int, val faint: Int,
        val accent: Int, val note: Int, val ok: Int, val warn: Int, val danger: Int, val tape: Int
    ) {
        fun with(key: String, color: Int) = when (key) {
            "paper" -> Palette(color, text, muted, faint, accent, note, ok, warn, danger, tape)
            "text" -> Palette(paper, color, muted, faint, accent, note, ok, warn, danger, tape)
            "muted" -> Palette(paper, text, color, faint, accent, note, ok, warn, danger, tape)
            "faint" -> Palette(paper, text, muted, color, accent, note, ok, warn, danger, tape)
            "accent" -> Palette(paper, text, muted, faint, color, note, ok, warn, danger, tape)
            "note" -> Palette(paper, text, muted, faint, accent, color, ok, warn, danger, tape)
            "ok" -> Palette(paper, text, muted, faint, accent, note, color, warn, danger, tape)
            "warn" -> Palette(paper, text, muted, faint, accent, note, ok, color, danger, tape)
            "danger" -> Palette(paper, text, muted, faint, accent, note, ok, warn, color, tape)
            else -> this
        }

        fun get(key: String) = when (key) {
            "paper" -> paper; "text" -> text; "muted" -> muted; "faint" -> faint
            "accent" -> accent; "note" -> note; "ok" -> ok; "warn" -> warn; "danger" -> danger
            else -> 0
        }
    }

    val NOTEBOOK_PALETTE = Palette(
        paper = 0xFFF4ECDD.toInt(), text = 0xFF2B221C.toInt(), muted = 0xFF6B5F54.toInt(),
        faint = 0xFF978A7C.toInt(), accent = 0xFFB8472A.toInt(), note = 0xFFF8E9A8.toInt(),
        ok = 0xFF4F7A4A.toInt(), warn = 0xFFA8701A.toInt(), danger = 0xFFA33A3A.toInt(),
        tape = 0xB3D9C9A0.toInt()
    )
    val NIGHT_PALETTE = Palette(
        paper = 0xFF141110.toInt(), text = 0xFFF5F1ED.toInt(), muted = 0xFFA9A199.toInt(),
        faint = 0xFF8A827B.toInt(), accent = 0xFFD97757.toInt(), note = 0xFF2A2523.toInt(),
        ok = 0xFF7BC49B.toInt(), warn = 0xFFE5B36A.toInt(), danger = 0xFFE06C6C.toInt(),
        tape = 0x55D97757
    )

    /** Colours the user can edit, in the order Settings lists them. */
    val COLOR_KEYS = listOf(
        "paper" to "Background",
        "text" to "Text",
        "muted" to "Quiet text",
        "faint" to "Faint text",
        "accent" to "Accent (buttons, links)",
        "note" to "Sticky note",
        "ok" to "Good / on",
        "warn" to "Warning"
    )

    // fonts
    const val F_SERIF = "serif"
    const val F_SANS = "sans"
    const val F_HAND = "hand"
    const val F_MONO = "mono"

    // corners
    const val C_HAND = "hand"
    const val C_ROUND = "round"
    const val C_SHARP = "sharp"

    // sticky note
    const val N_TILT = "tilt"
    const val N_STRAIGHT = "straight"
    const val N_FLAT = "flat"

    // dividers
    const val D_DASHED = "dashed"
    const val D_SOLID = "solid"
    const val D_NONE = "none"

    // density
    const val DENS_COMPACT = "compact"
    const val DENS_NORMAL = "normal"
    const val DENS_ROOMY = "roomy"

    /** Every block that can sit on the main screen, with its label. */
    val SECTIONS = listOf(
        "auto" to "Auto-continue",
        "message" to "What to send",
        "unlock" to "Lock screen unlock",
        "try" to "Try it",
        "icon" to "App icon",
        "setup" to "Setup checklist",
        "log" to "Last wake-up log"
    )
    private val DEFAULT_ORDER = SECTIONS.map { it.first }
    private val DEFAULT_HIDDEN = setOf("icon", "setup", "log")

    // ---- current state (loaded from storage) ----
    var preset = NOTEBOOK; private set
    var custom: Palette = NOTEBOOK_PALETTE; private set
    var headingFont = F_SERIF; private set
    var bodyFont = F_SANS; private set
    var corners = C_HAND; private set
    var noteStyle = N_TILT; private set
    var dividers = D_DASHED; private set
    var squiggle = true; private set
    var density = DENS_NORMAL; private set
    var textScale = 1f; private set
    var showNote = true; private set
    var showIntro = true; private set
    var order: List<String> = DEFAULT_ORDER; private set
    var hidden: Set<String> = DEFAULT_HIDDEN; private set

    /** Bumped on every change so screens already open know to rebuild themselves. */
    @Volatile var stamp = 0L; private set

    val palette: Palette
        get() = when (preset) {
            NIGHT -> NIGHT_PALETTE
            CUSTOM -> custom
            else -> NOTEBOOK_PALETTE
        }

    val densityFactor: Float
        get() = when (density) { DENS_COMPACT -> 0.75f; DENS_ROOMY -> 1.3f; else -> 1f }

    private fun sp(c: Context) = c.getSharedPreferences("claudewake_look", Context.MODE_PRIVATE)

    fun load(c: Context) {
        val s = sp(c)
        preset = s.getString("preset", NOTEBOOK) ?: NOTEBOOK
        val base = NOTEBOOK_PALETTE
        fun col(k: String, d: Int) = s.getInt("c_$k", d)
        custom = Palette(
            col("paper", base.paper), col("text", base.text), col("muted", base.muted), col("faint", base.faint),
            col("accent", base.accent), col("note", base.note), col("ok", base.ok), col("warn", base.warn),
            col("danger", base.danger), col("tape", base.tape)
        )
        headingFont = s.getString("headingFont", F_SERIF) ?: F_SERIF
        bodyFont = s.getString("bodyFont", F_SANS) ?: F_SANS
        corners = s.getString("corners", C_HAND) ?: C_HAND
        noteStyle = s.getString("noteStyle", N_TILT) ?: N_TILT
        dividers = s.getString("dividers", D_DASHED) ?: D_DASHED
        squiggle = s.getBoolean("squiggle", true)
        density = s.getString("density", DENS_NORMAL) ?: DENS_NORMAL
        textScale = s.getFloat("textScale", 1f)
        showNote = s.getBoolean("showNote", true)
        showIntro = s.getBoolean("showIntro", true)

        val saved = (s.getString("order", "") ?: "").split(",").filter { id -> DEFAULT_ORDER.contains(id) }
        // Keep the saved order, and slot in any block added in a later version.
        order = saved + DEFAULT_ORDER.filter { it !in saved }
        hidden = if (s.contains("hidden"))
            (s.getString("hidden", "") ?: "").split(",").filter { it.isNotEmpty() }.toSet()
        else DEFAULT_HIDDEN
        stamp = s.getLong("stamp", 0L)
        Ui.load()
    }

    private inline fun edit(c: Context, block: android.content.SharedPreferences.Editor.() -> Unit) {
        val e = sp(c).edit()
        e.block()
        e.putLong("stamp", System.currentTimeMillis())
        e.apply()
        load(c)
    }

    fun setPreset(c: Context, p: String) = edit(c) { putString("preset", p) }

    /** Edits one colour. The first edit turns the current look into a custom one, so nothing jumps. */
    fun setColor(c: Context, key: String, color: Int) {
        val start = if (preset == CUSTOM) custom else palette
        val next = start.with(key, color)
        edit(c) {
            putString("preset", CUSTOM)
            for ((k, _) in COLOR_KEYS + listOf("danger" to "", "tape" to "")) putInt("c_$k", next.get2(k))
        }
    }

    /** Switches to "Custom", starting from whatever palette is showing now, so nothing jumps. */
    fun makeCustom(c: Context) {
        if (preset == CUSTOM) return
        val cur = palette
        edit(c) {
            putString("preset", CUSTOM)
            for ((k, _) in COLOR_KEYS + listOf("danger" to "", "tape" to "")) putInt("c_$k", cur.get2(k))
        }
    }

    private fun Palette.get2(k: String) = if (k == "tape") tape else get(k)

    fun setHeadingFont(c: Context, v: String) = edit(c) { putString("headingFont", v) }
    fun setBodyFont(c: Context, v: String) = edit(c) { putString("bodyFont", v) }
    fun setCorners(c: Context, v: String) = edit(c) { putString("corners", v) }
    fun setNoteStyle(c: Context, v: String) = edit(c) { putString("noteStyle", v) }
    fun setDividers(c: Context, v: String) = edit(c) { putString("dividers", v) }
    fun setSquiggle(c: Context, v: Boolean) = edit(c) { putBoolean("squiggle", v) }
    fun setDensity(c: Context, v: String) = edit(c) { putString("density", v) }
    fun setTextScale(c: Context, v: Float) = edit(c) { putFloat("textScale", v) }
    fun setShowNote(c: Context, v: Boolean) = edit(c) { putBoolean("showNote", v) }
    fun setShowIntro(c: Context, v: Boolean) = edit(c) { putBoolean("showIntro", v) }

    fun setOrder(c: Context, v: List<String>) = edit(c) { putString("order", v.joinToString(",")) }
    fun setHidden(c: Context, v: Set<String>) = edit(c) { putString("hidden", v.joinToString(",")) }

    fun moveSection(c: Context, id: String, delta: Int) {
        val list = order.toMutableList()
        val i = list.indexOf(id)
        val j = i + delta
        if (i < 0 || j < 0 || j >= list.size) return
        list.removeAt(i); list.add(j, id)
        setOrder(c, list)
    }

    fun toggleSection(c: Context, id: String, show: Boolean) =
        setHidden(c, if (show) hidden - id else hidden + id)

    /** Back to exactly how the app first looked. */
    fun resetAppearance(c: Context) {
        sp(c).edit().clear().putLong("stamp", System.currentTimeMillis()).apply()
        load(c)
    }

    fun resetLayout(c: Context) = edit(c) {
        remove("order"); remove("hidden")
    }

    // ---- colour helpers ----
    fun luminance(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

    /** Ink that stays readable on [bg]. */
    fun readableOn(bg: Int, dark: Int = 0xFF2B221C.toInt(), light: Int = 0xFFFFF8EE.toInt()) =
        if (luminance(bg) > 0.55f) dark else light

    fun blend(a: Int, b: Int, t: Float): Int {
        fun m(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
        return Color.argb(255, m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b)))
    }
}
