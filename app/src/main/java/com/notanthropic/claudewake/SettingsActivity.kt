package com.notanthropic.claudewake

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Everything that doesn't belong on the main screen: how the app looks, which pieces show on the
 * main screen and in what order, how the wake-up behaves, and the setup/diagnostic extras.
 * Every choice applies immediately and this screen redraws itself so you see the result.
 */
class SettingsActivity : Activity() {

    private var scroll: ScrollView? = null
    private var blocks: List<Block> = emptyList()
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { blocks.forEach { it.refresh() }; handler.postDelayed(this, 2000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        Ui.window(this)
        setContentView(build())
    }

    override fun onResume() { super.onResume(); handler.post(tick) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }

    private fun d(v: Float) = Ui.sp(this, v)

    /** Redraws everything with the new look, keeping the scroll position. */
    private fun rebuild() {
        val y = scroll?.scrollY ?: 0
        Ui.window(this)
        setContentView(build())
        scroll?.post { scroll?.scrollTo(0, y) }
    }

    private fun space(h: Float) = Ui.spacer(this, h, vertical = true)

    private fun build(): View {
        val sv = ScrollView(this).apply {
            background = Ui.background()
            isFillViewport = true
        }
        scroll = sv
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(d(24f), d(22f), d(24f), d(48f))
        }
        sv.addView(root)

        root.addView(Ui.button(this, "‹ back") { finish() },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        root.addView(Ui.serif(this, "settings", 36f, Ui.TEXT, italic = true).apply { setPadding(0, d(8f), 0, 0) })
        root.addView(Ui.squiggle(this).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = d(2f) })
        root.addView(Ui.text(
            this,
            "Make the app look and act the way you like. Changes apply right away.",
            15f, Ui.MUTED
        ).apply { setPadding(0, d(12f), d(20f), 0) })

        val icon = IconBlock(this)
        val setup = SetupBlock(this)
        val log = LogBlock(this)
        blocks = listOf(icon, setup, log)

        val parts = listOf(
            colourSection(), shapeSection(), decorSection(), layoutSection(), behaviourSection(),
            icon.build(), setup.build(), log.build(), resetSection()
        )
        for (part in parts) {
            root.addView(space(26f))
            if (Look.dividers != Look.D_NONE) {
                root.addView(Ui.rule(this))
                root.addView(space(26f))
            }
            root.addView(part)
        }
        blocks.forEach { it.refresh() }
        return sv
    }

    // ---------- helpers ----------

    private fun group(title: String, hint: String? = null): LinearLayout {
        val sec = Ui.section(this)
        sec.addView(Ui.heading(this, title))
        if (hint != null) sec.addView(Ui.text(this, hint, 14.5f, Ui.MUTED).apply { setPadding(0, d(8f), d(8f), 0) })
        return sec
    }

    private fun label(text: String) = Ui.text(this, text, 15f, Ui.TEXT).apply { setPadding(0, d(18f), 0, d(8f)) }

    /** A row of equal-width choices with the current one highlighted. */
    private fun <T> choices(
        options: List<Pair<String, T>>, current: T, face: ((T) -> String)? = null, pick: (T) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEachIndexed { i, (name, value) ->
            if (i > 0) row.addView(Ui.spacer(this, 8f))
            val v = Ui.choice(this, name) { pick(value) }
            Ui.styleChoice(v, value == current)
            // Font rows draw each name in its own font, so the choice is also the preview.
            if (face != null) v.typeface = Ui.faceFor(face(value), if (value == current) Typeface.BOLD else Typeface.NORMAL)
            row.addView(v, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        return row
    }

    private fun switchRow(title: String, desc: String?, checked: Boolean, change: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, d(12f), 0, d(4f))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(this, title, 15f, Ui.TEXT))
        if (desc != null) col.addView(Ui.text(this, desc, 12.5f, Ui.FAINT))
        row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val sw = Ui.switch(this)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, on -> if (on != checked) change(on) }
        row.addView(sw)
        return row
    }

    // ---------- colours ----------

    private fun colourSection(): LinearLayout {
        val sec = group(
            "Colours",
            "Notebook is how the app first looked: cream paper and a terracotta pen. Night is the dark " +
                "look from before. Custom is yours; tap any colour below to change it."
        )
        sec.addView(space(14f))
        sec.addView(choices(
            listOf("Notebook" to Look.NOTEBOOK, "Night" to Look.NIGHT, "Custom" to Look.CUSTOM),
            Look.preset
        ) { p ->
            if (p == Look.CUSTOM) Look.makeCustom(this) else Look.setPreset(this, p)
            rebuild()
        })

        sec.addView(space(8f))
        for ((key, name) in Look.COLOR_KEYS) {
            val color = Look.palette.get(key)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                setPadding(0, d(11f), 0, d(11f))
                setOnClickListener {
                    ColorDialog.show(this@SettingsActivity, name, color) { picked ->
                        Look.setColor(this@SettingsActivity, key, picked)
                        rebuild()
                    }
                }
            }
            val sw = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(Ui.dp(this@SettingsActivity, 1.5f), Ui.withAlpha(Ui.TEXT, 0x66))
                }
            }
            val size = Ui.dp(this, 26f)
            row.addView(sw, LinearLayout.LayoutParams(size, size).apply { rightMargin = Ui.dp(this@SettingsActivity, 14f) })
            row.addView(Ui.text(this, name, 15f, Ui.TEXT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(Ui.text(this, String.format("#%06X", color and 0xFFFFFF), 13f, Ui.FAINT).apply {
                typeface = android.graphics.Typeface.MONOSPACE
            })
            sec.addView(row)
        }
        sec.addView(Ui.aside(this, "Text and background need to contrast, or nothing will be readable.")
            .apply { setPadding(0, d(6f), 0, 0) })
        sec.addView(Ui.button(this, "Back to the Notebook colours") {
            Look.setPreset(this, Look.NOTEBOOK)
            rebuild()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = d(6f) })
        return sec
    }

    // ---------- type and shape ----------

    private fun shapeSection(): LinearLayout {
        val sec = group("Type and shape")
        val fonts = listOf("Serif" to Look.F_SERIF, "Sans" to Look.F_SANS, "Hand" to Look.F_HAND, "Mono" to Look.F_MONO)

        sec.addView(label("Headings"))
        sec.addView(choices(fonts, Look.headingFont, face = { it }) { Look.setHeadingFont(this, it); rebuild() })
        sec.addView(Ui.serif(this, "Waking at 7:12 PM", 24f, Ui.TEXT).apply { setPadding(0, d(10f), 0, 0) })
        sec.addView(label("Everything else"))
        sec.addView(choices(fonts, Look.bodyFont, face = { it }) { Look.setBodyFont(this, it); rebuild() })
        sec.addView(Ui.text(this, "When the limit resets I'll wake the phone and send your message.", 15f, Ui.TEXT)
            .apply { setPadding(0, d(10f), 0, 0) })
        sec.addView(Ui.aside(this, "Each name is drawn in its own font. \"Hand\" is your phone's handwriting-style font; some phones only have one, so it may look like Sans.")
            .apply { setPadding(0, d(8f), 0, 0) })

        sec.addView(label("Text size"))
        sec.addView(choices(
            listOf("Small" to 0.9f, "Normal" to 1f, "Large" to 1.15f, "Huge" to 1.3f),
            Look.textScale
        ) { Look.setTextScale(this, it); rebuild() })

        sec.addView(label("Corners"))
        sec.addView(choices(
            listOf("Hand-cut" to Look.C_HAND, "Round" to Look.C_ROUND, "Sharp" to Look.C_SHARP),
            Look.corners
        ) { Look.setCorners(this, it); rebuild() })

        sec.addView(label("Spacing"))
        sec.addView(choices(
            listOf("Tight" to Look.DENS_COMPACT, "Normal" to Look.DENS_NORMAL, "Roomy" to Look.DENS_ROOMY),
            Look.density
        ) { Look.setDensity(this, it); rebuild() })
        return sec
    }

    // ---------- decoration ----------

    private fun decorSection(): LinearLayout {
        val sec = group("Little touches")
        sec.addView(label("The \"right now\" note"))
        sec.addView(choices(
            listOf("Crooked" to Look.N_TILT, "Straight" to Look.N_STRAIGHT, "Flat" to Look.N_FLAT),
            Look.noteStyle
        ) { Look.setNoteStyle(this, it); rebuild() })

        sec.addView(label("Lines between sections"))
        sec.addView(choices(
            listOf("Dashed" to Look.D_DASHED, "Solid" to Look.D_SOLID, "None" to Look.D_NONE),
            Look.dividers
        ) { Look.setDividers(this, it); rebuild() })

        sec.addView(switchRow("Pen squiggle under titles", null, Look.squiggle) {
            Look.setSquiggle(this, it); rebuild()
        })
        sec.addView(switchRow("Intro line under the title", null, Look.showIntro) {
            Look.setShowIntro(this, it); rebuild()
        })
        sec.addView(switchRow(
            "\"Right now\" note on the main screen",
            "The next wake-up and whether setup is OK", Look.showNote
        ) { Look.setShowNote(this, it); rebuild() })
        return sec
    }

    // ---------- main-screen layout ----------

    private fun layoutSection(): LinearLayout {
        val sec = group(
            "Main screen",
            "Choose what shows on the main screen and in what order. Anything you hide still works; " +
                "it just isn't on the main screen. Icon, setup and the wake-up log are always here in Settings."
        )
        sec.addView(space(8f))
        val order = Look.order
        order.forEachIndexed { i, id ->
            val name = Look.SECTIONS.first { it.first == id }.second
            val shown = id !in Look.hidden
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, d(4f), 0, d(4f))
            }
            row.addView(
                Ui.text(this, name, 15f, if (shown) Ui.TEXT else Ui.FAINT),
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            )
            row.addView(arrow("↑", i > 0) { Look.moveSection(this, id, -1); rebuild() })
            row.addView(arrow("↓", i < order.size - 1) { Look.moveSection(this, id, +1); rebuild() })
            row.addView(Ui.spacer(this, 6f))
            val sw = Ui.switch(this)
            sw.isChecked = shown
            sw.setOnCheckedChangeListener { _, on -> if (on != shown) { Look.toggleSection(this, id, on); rebuild() } }
            row.addView(sw)
            sec.addView(row)
        }
        sec.addView(Ui.button(this, "Put the main screen back how it was") {
            Look.resetLayout(this)
            rebuild()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = d(10f) })
        return sec
    }

    private fun arrow(glyph: String, enabled: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = glyph
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(if (enabled) Ui.ACCENT else Ui.withAlpha(Ui.FAINT, 0x66))
            val px = d(10f)
            setPadding(px, d(6f), px, d(6f))
            if (enabled) {
                isClickable = true
                isFocusable = true
                background = Ui.ripple(GradientDrawable().apply { setColor(0) }, Ui.withAlpha(Ui.TEXT, 0x18))
                setOnClickListener { onClick() }
            }
        }

    // ---------- behaviour ----------

    private fun behaviourSection(): LinearLayout {
        val sec = group("How it behaves")

        sec.addView(switchRow(
            "Auto-continue",
            "The main switch. Off means no alarms and no wake-ups.", Prefs.enabled(this)
        ) { Auto.set(this, it); rebuild() })

        sec.addView(label("Look for the reset time on a timer"))
        sec.addView(choices(
            listOf("Off" to 0, "30 m" to 30, "1 h" to 60, "2 h" to 120, "3 h" to 180),
            if (Prefs.hourlyEnabled(this)) Prefs.hourlyMinutes(this) else 0
        ) {
            if (it == 0) Prefs.setHourlyEnabled(this, false)
            else { Prefs.setHourlyEnabled(this, true); Prefs.setHourlyMinutes(this, it) }
            Scheduler.restartHourly(this)
            rebuild()
        })
        sec.addView(Ui.aside(
            this,
            "While I don't know when your limit resets, I open Claude this often just to read the time. " +
                "Nothing is sent. Off means I only wake at a reset time I already know."
        ).apply { setPadding(0, d(8f), d(8f), 0) })

        sec.addView(label("Wait for face / fingerprint unlock"))
        sec.addView(choices(
            listOf("None" to 0L, "1.5 s" to 1500L, "2.5 s" to 2500L, "4 s" to 4000L, "6 s" to 6000L),
            Prefs.settleMs(this)
        ) { Prefs.setSettleMs(this, it); rebuild() })
        sec.addView(Ui.aside(
            this,
            "After waking, I give the phone this long to unlock itself with your face or finger " +
                "before I type your PIN or swipe. If it unlocks on its own, I skip the PIN. " +
                "Raise this if your phone's face unlock is slow."
        ).apply { setPadding(0, d(8f), d(8f), 0) })
        sec.addView(Ui.text(
            this,
            "Tip: if you end up stuck on a see-through screen after waking, keep this at 1 s or more. " +
                "\"None\" makes me act the instant the phone wakes, before it has finished unlocking.",
            13.5f, Ui.WARN
        ).apply { setPadding(0, d(10f), d(8f), 0) })
        return sec
    }

    // ---------- reset ----------

    private fun resetSection(): LinearLayout {
        val sec = group(
            "Start over",
            "Puts colours, fonts, spacing and the main-screen layout back to how the app first looked " +
                "(Notebook). Your message, PIN or swipe and wake-up settings are not touched."
        )
        sec.addView(Ui.button(this, "Reset appearance to the default") {
            AlertDialog.Builder(this)
                .setTitle("Reset appearance?")
                .setMessage("Colours, fonts, corners, spacing and the main-screen layout go back to the Notebook default.")
                .setPositiveButton("Reset") { _, _ -> Look.resetAppearance(this); rebuild() }
                .setNegativeButton("Cancel", null)
                .show()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = d(8f) })
        return sec
    }
}
