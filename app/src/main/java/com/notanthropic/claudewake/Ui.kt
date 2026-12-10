package com.notanthropic.claudewake

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.sin

/**
 * Hand-rolled look with no AndroidX/Material dependency. Everything visual (colours, fonts,
 * corners, spacing, decoration) comes from [Look], which the user edits in Settings.
 *
 * The default is "Notebook": warm paper, dark ink, one terracotta pen, serif headings, sections
 * told apart by a dashed rule instead of cards, and a status note stuck on slightly crooked.
 */
object Ui {
    // Colours. Reloaded by [load]; call sites read them as before.
    var PAPER = 0xFFF4ECDD.toInt(); private set
    var TEXT = 0xFF2B221C.toInt(); private set          // ink
    var MUTED = 0xFF6B5F54.toInt(); private set
    var FAINT = 0xFF978A7C.toInt(); private set
    var ACCENT = 0xFFB8472A.toInt(); private set        // pen
    var ON_ACCENT = 0xFFFFF8EE.toInt(); private set     // ink on top of the accent
    var PEN = 0xFFFF7A4D.toInt(); private set           // brighter pen, for drawing over the lock screen
    var OK = 0xFF4F7A4A.toInt(); private set
    var WARN = 0xFFA8701A.toInt(); private set
    var DANGER = 0xFFA33A3A.toInt(); private set
    var NOTE = 0xFFF8E9A8.toInt(); private set          // sticky note
    var NOTE_INK = 0xFF2B221C.toInt(); private set      // text on the sticky note
    var NOTE_MUTED = 0xFF6B5F54.toInt(); private set
    var TAPE = 0xB3D9C9A0.toInt(); private set
    var RULE = 0x4D2B221C; private set

    /** Pulls the current [Look] into the colour fields. Look.load calls this. */
    fun load() {
        val p = Look.palette
        PAPER = p.paper; TEXT = p.text; MUTED = p.muted; FAINT = p.faint
        ACCENT = p.accent; OK = p.ok; WARN = p.warn; DANGER = p.danger
        NOTE = p.note; TAPE = p.tape
        ON_ACCENT = Look.readableOn(p.accent)
        NOTE_INK = Look.readableOn(p.note, dark = 0xFF2B221C.toInt(), light = 0xFFF5F1ED.toInt())
        NOTE_MUTED = Look.blend(NOTE_INK, p.note, 0.35f)
        PEN = if (p.accent == Look.NOTEBOOK_PALETTE.accent) 0xFFFF7A4D.toInt()
        else Look.blend(p.accent, 0xFFFFFFFF.toInt(), 0.3f)
        RULE = withAlpha(p.text, 0x4D)
    }

    /** Make sure the saved look is loaded. Cheap; safe to call from every screen. */
    fun init(c: Context) = Look.load(c.applicationContext)

    fun dp(c: Context, v: Float): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    /** Spacing that follows the user's density setting (compact / normal / roomy). */
    fun sp(c: Context, v: Float): Int = dp(c, v * Look.densityFactor)

    fun background() = GradientDrawable().apply { setColor(PAPER) }

    /** Turns a design's corner radii into whatever the user's corner style asks for. */
    private fun cornerSet(r: FloatArray): FloatArray = when (Look.corners) {
        Look.C_ROUND -> {
            val m = (r.maxOrNull() ?: 8f) * 1.5f + 3f
            floatArrayOf(m, m, m, m)
        }
        Look.C_SHARP -> floatArrayOf(1f, 1f, 1f, 1f)
        else -> r
    }

    fun rounded(c: Context, radiusDp: Float, fill: Int, stroke: Int = 0, strokeDp: Float = 1f) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(c, cornerSet(floatArrayOf(radiusDp, radiusDp, radiusDp, radiusDp))[0]).toFloat()
            setColor(fill)
            if (stroke != 0) setStroke(dp(c, strokeDp).coerceAtLeast(1), stroke)
        }

    /** Corners that are close to equal but not quite, like something cut by hand (in "hand" style). */
    fun uneven(c: Context, fill: Int, stroke: Int = 0, vararg radiiDp: Float): GradientDrawable {
        val base = if (radiiDp.size == 4) radiiDp else floatArrayOf(11f, 7f, 12f, 8f)
        val r = cornerSet(base)
        fun at(i: Int) = dp(c, r[i % r.size]).toFloat()
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(at(0), at(0), at(1), at(1), at(2), at(2), at(3), at(3))
            setColor(fill)
            if (stroke != 0) setStroke(dp(c, 1.5f).coerceAtLeast(1), stroke)
        }
    }

    fun ripple(content: Drawable, color: Int = 0x22000000): Drawable =
        RippleDrawable(ColorStateList.valueOf(color), content, content)

    fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    fun window(a: Activity) {
        val w = a.window
        // Touching decorView first: PhoneWindow#getInsetsController() NPEs before the decor exists.
        val decor = w.decorView
        w.statusBarColor = PAPER
        w.navigationBarColor = PAPER
        if (Build.VERSION.SDK_INT >= 29) {
            w.isStatusBarContrastEnforced = false
            w.isNavigationBarContrastEnforced = false
        }
        // Light paper needs dark system icons; dark paper needs light ones.
        val lightPaper = Look.luminance(PAPER) > 0.5f
        if (Build.VERSION.SDK_INT >= 30) {
            val flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            decor.windowInsetsController?.setSystemBarsAppearance(if (lightPaper) flags else 0, flags)
        } else {
            @Suppress("DEPRECATION")
            decor.systemUiVisibility =
                if (lightPaper) decor.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                else decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
    }

    // ---------- type ----------

    /** Typeface for a named font choice (used to preview fonts in Settings). */
    fun faceFor(font: String, style: Int = Typeface.NORMAL): Typeface = Typeface.create(family(font), style)

    private fun family(font: String): Typeface = when (font) {
        Look.F_SERIF -> Typeface.SERIF
        Look.F_MONO -> Typeface.MONOSPACE
        Look.F_HAND -> Typeface.create("cursive", Typeface.NORMAL)
        else -> Typeface.SANS_SERIF
    }

    /** Typeface for running text, in the user's chosen body font. */
    fun bodyFace(style: Int = Typeface.NORMAL): Typeface = Typeface.create(family(Look.bodyFont), style)

    /** Typeface for headings and little asides, in the user's chosen heading font. */
    fun headFace(style: Int = Typeface.NORMAL): Typeface = Typeface.create(family(Look.headingFont), style)

    /** A size in sp that follows the user's text-size setting. */
    fun fs(v: Float) = v * Look.textScale

    fun text(c: Context, s: String, size: Float = 14.5f, color: Int = TEXT, bold: Boolean = false) =
        TextView(c).apply {
            text = s
            textSize = fs(size)
            setTextColor(color)
            typeface = bodyFace(if (bold) Typeface.BOLD else Typeface.NORMAL)
            setLineSpacing(0f, 1.22f)
        }

    /** Heading font, for titles and the odd bit of voice. */
    fun serif(c: Context, s: String, size: Float, color: Int = TEXT, italic: Boolean = false) =
        TextView(c).apply {
            text = s
            textSize = fs(size)
            setTextColor(color)
            typeface = headFace(if (italic) Typeface.ITALIC else Typeface.NORMAL)
            setLineSpacing(0f, 1.1f)
        }

    fun heading(c: Context, s: String) = serif(c, s, 22f)

    /** A small side remark, the way you'd jot it in a margin. */
    fun aside(c: Context, s: String, color: Int = FAINT) = serif(c, s, 13f, color, italic = true)

    // ---------- pieces ----------

    /** A column with no box around it. Sections are told apart by [rule] and whitespace. */
    fun section(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    /** Hairline between sections: dashed, solid, or nothing, as the user chose. */
    fun rule(c: Context): View {
        val style = Look.dividers
        val v = object : View(c) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                color = RULE
                strokeWidth = dp(c, 1f).toFloat().coerceAtLeast(1f)
                if (style == Look.D_DASHED)
                    pathEffect = DashPathEffect(floatArrayOf(dp(c, 5f).toFloat(), dp(c, 4f).toFloat()), 0f)
            }

            override fun onDraw(canvas: Canvas) {
                if (style == Look.D_NONE) return
                val y = height / 2f
                canvas.drawLine(0f, y, width.toFloat(), y, p)
            }
        }
        v.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 1f).coerceAtLeast(1))
        return v
    }

    /** A wobbly pen underline, the sort you draw under a title. Hidden if the user turned it off. */
    fun squiggle(c: Context, widthDp: Float = 118f, color: Int = ACCENT): View {
        val v = object : View(c) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                this.color = color
                strokeWidth = dp(c, 2.2f).toFloat()
            }

            override fun onDraw(canvas: Canvas) {
                val amp = dp(c, 2.6f).toFloat()
                val wave = dp(c, 15f).toFloat()
                val path = Path()
                var x = amp
                path.moveTo(x, height / 2f)
                while (x < width - amp) {
                    // Slightly uneven so it doesn't look ruled.
                    val y = height / 2f + amp * sin(x / wave * 6.2832f) * (0.85f + 0.3f * sin(x / (wave * 3.7f)))
                    path.lineTo(x, y)
                    x += dp(c, 1.2f).toFloat()
                }
                canvas.drawPath(path, p)
            }
        }
        v.layoutParams = LinearLayout.LayoutParams(dp(c, widthDp), dp(c, 10f))
        if (!Look.squiggle) v.visibility = View.GONE
        return v
    }

    /**
     * Status note: stuck on with a strip of tape and a soft shadow, crooked, straight or flat
     * depending on the user's choice. Returns the frame to add to the page and the column to
     * put content in.
     */
    fun stickyNote(c: Context): Pair<FrameLayout, LinearLayout> {
        val flat = Look.noteStyle == Look.N_FLAT
        val frame = FrameLayout(c).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(c, if (flat) 2f else 10f), 0, dp(c, 4f))
        }
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = if (flat) uneven(c, NOTE, withAlpha(NOTE_INK, 0x33), 6f, 6f, 6f, 6f)
            else uneven(c, NOTE, 0, 3f, 4f, 3f, 5f)
            if (!flat) elevation = dp(c, 2f).toFloat()
            rotation = if (Look.noteStyle == Look.N_TILT) -1.1f else 0f
            val px = sp(c, 20f)
            setPadding(px, sp(c, if (flat) 16f else 22f), px, sp(c, if (flat) 16f else 18f))
        }
        frame.addView(body, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        if (!flat) {
            val tape = View(c).apply {
                background = uneven(c, TAPE, 0, 2f, 3f, 2f, 3f)
                rotation = if (Look.noteStyle == Look.N_TILT) 3f else 0f
                elevation = dp(c, 3f).toFloat()
            }
            frame.addView(tape, FrameLayout.LayoutParams(dp(c, 64f), dp(c, 20f), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        return frame to body
    }

    /** Writing on a line: a faint tint with a pen underline, not a boxed field. */
    fun input(c: Context, hint: String): android.widget.EditText =
        android.widget.EditText(c).apply {
            val tint = GradientDrawable().apply {
                setColor(withAlpha(TEXT, 0x12))
                val r = cornerSet(floatArrayOf(6f, 6f, 5f, 5f))
                val a = dp(c, r[0]).toFloat()
                val b = dp(c, r[1]).toFloat()
                cornerRadii = floatArrayOf(a, a, b, b, 0f, 0f, 0f, 0f)
            }
            val line = GradientDrawable().apply { setColor(TEXT) }
            background = LayerDrawable(arrayOf(tint, line)).apply {
                setLayerGravity(1, Gravity.BOTTOM)
                setLayerHeight(1, dp(c, 1.5f).coerceAtLeast(1))
            }
            setTextColor(TEXT)
            setHintTextColor(FAINT)
            textSize = fs(16f)
            typeface = bodyFace()
            this.hint = hint
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            val px = dp(c, 12f)
            setPadding(px, sp(c, 11f), px, sp(c, 11f))
        }

    fun switch(c: Context) = Switch(c).apply {
        val on = intArrayOf(android.R.attr.state_checked)
        val off = intArrayOf()
        val lightPaper = Look.luminance(PAPER) > 0.5f
        val trackOff = Look.blend(PAPER, TEXT, if (lightPaper) 0.28f else 0.22f)
        val thumbOff = if (lightPaper) Look.blend(PAPER, 0xFFFFFFFF.toInt(), 0.6f) else Look.blend(PAPER, TEXT, 0.6f)
        trackTintList = ColorStateList(arrayOf(on, off), intArrayOf(ACCENT, trackOff))
        thumbTintList = ColorStateList(arrayOf(on, off), intArrayOf(ON_ACCENT, thumbOff))
    }

    /**
     * Primary = a solid patch of the accent colour. Anything else is just underlined words,
     * because not every action needs to be a rounded rectangle.
     */
    fun button(c: Context, label: String, primary: Boolean = false, onClick: () -> Unit) =
        TextView(c).apply {
            text = label
            textSize = fs(15.5f)
            gravity = if (primary) Gravity.CENTER else Gravity.START
            if (primary) {
                typeface = bodyFace(Typeface.BOLD)
                setTextColor(ON_ACCENT)
                background = ripple(uneven(c, ACCENT), withAlpha(ON_ACCENT, 0x33))
                setPadding(dp(c, 20f), sp(c, 14f), dp(c, 20f), sp(c, 14f))
            } else {
                typeface = bodyFace()
                setTextColor(ACCENT)
                paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                background = ripple(GradientDrawable().apply { setColor(0) }, withAlpha(TEXT, 0x18))
                setPadding(dp(c, 2f), sp(c, 8f), dp(c, 2f), sp(c, 8f))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    /** One choice out of a few: the picked one is highlighted like marker pen. */
    fun choice(c: Context, label: String, onClick: () -> Unit): TextView =
        TextView(c).apply {
            text = label
            textSize = fs(15f)
            gravity = Gravity.CENTER
            setPadding(dp(c, 14f), sp(c, 9f), dp(c, 14f), sp(c, 9f))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            styleChoice(this, false)
        }

    fun styleChoice(v: TextView, on: Boolean) {
        val c = v.context
        v.setTextColor(if (on) TEXT else MUTED)
        v.typeface = bodyFace(if (on) Typeface.BOLD else Typeface.NORMAL)
        v.background = ripple(
            if (on) uneven(c, withAlpha(ACCENT, 0x38), 0, 9f, 5f, 10f, 6f)
            else uneven(c, 0, withAlpha(TEXT, 0x33), 9f, 5f, 10f, 6f),
            withAlpha(TEXT, 0x18)
        )
    }

    fun dot(c: Context, color: Int): View {
        val s = dp(c, 8f)
        return View(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            layoutParams = LinearLayout.LayoutParams(s, s)
        }
    }

    fun spacer(c: Context, dp: Float, vertical: Boolean = false): View =
        if (vertical) View(c).apply { layoutParams = LinearLayout.LayoutParams(1, sp(c, dp)) }
        else View(c).apply { layoutParams = LinearLayout.LayoutParams(dp(c, dp), 1) }
}

/** Real screen size (independent of the current window's insets). */
object Screen {
    fun size(c: Context): Pair<Int, Int> {
        val wm = c.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }
}
