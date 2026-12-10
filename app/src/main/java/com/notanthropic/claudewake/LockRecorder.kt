package com.notanthropic.claudewake

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Records the user's real unlock swipe on the phone's own lock screen.
 *
 * How it works: once armed, a small "Record" pill floats over the lock screen. After the user has
 * swiped up so the phone shows its real pattern grid, they tap the pill and a see-through layer
 * covers the screen. The real dots stay visible underneath; the user draws their pattern over them
 * exactly as always. The layer reads every finger sample (position and time) straight from the
 * touch stream, so the coordinates are exactly where the finger really went.
 *
 * Because the layer swallows the touches, the phone itself never sees the stroke and no unlock
 * attempt is used. After saving, the user simply unlocks normally.
 *
 * The windows are accessibility overlays, which Android allows an enabled accessibility service
 * to place above other windows without any extra permission.
 */
class LockRecorder(private val ctx: Context, private val patternBounds: () -> RectF?) {

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val km = ctx.getSystemService(KeyguardManager::class.java)
    private val pm = ctx.getSystemService(PowerManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var armed = false
    private var deadline = 0L
    private var pill: View? = null
    private var layer: View? = null

    val isArmed get() = armed

    fun arm() {
        if (armed) return
        armed = true
        Ui.init(ctx) // pick up the user's pen colour
        deadline = SystemClock.elapsedRealtime() + ARM_MS
        Prefs.setStatus(ctx, "Recording armed. Lock the phone, wake it, swipe up to show your pattern, then tap Record.")
        handler.post(watch)
    }

    fun disarm(status: String? = null) {
        armed = false
        handler.removeCallbacks(watch)
        removePill()
        removeLayer()
        if (status != null) Prefs.setStatus(ctx, status)
    }

    /** Shows the pill only while the lock screen is really on screen. */
    private val watch = object : Runnable {
        override fun run() {
            if (!armed) return
            if (SystemClock.elapsedRealtime() > deadline) {
                disarm("Recording timed out. Start it again from the Pattern screen.")
                return
            }
            val onLockScreen = km.isKeyguardLocked && pm.isInteractive
            if (layer == null) {
                if (onLockScreen && pill == null) showPill()
                else if (!onLockScreen && pill != null) removePill()
            } else if (!onLockScreen) {
                // The phone got unlocked another way (fingerprint, face) mid-recording.
                removeLayer()
            }
            handler.postDelayed(this, 500)
        }
    }

    // ---------- the floating "Record" pill ----------

    private fun showPill() {
        val v = TextView(ctx).apply {
            text = "● Record pattern\nShow the pattern grid first, then tap"
            textSize = 12.5f
            setTextColor(Ui.ON_ACCENT)
            gravity = Gravity.CENTER
            setPadding(Ui.dp(ctx, 18f), Ui.dp(ctx, 10f), Ui.dp(ctx, 18f), Ui.dp(ctx, 10f))
            background = Ui.rounded(ctx, 22f, Ui.ACCENT)
            setOnClickListener { showLayer() }
        }
        val lp = overlayParams(WRAP_CONTENT, WRAP_CONTENT, fullScreen = false).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = Ui.dp(ctx, 56f)
        }
        if (add(v, lp)) pill = v
    }

    private fun removePill() {
        pill?.let { remove(it) }
        pill = null
    }

    // ---------- the see-through recording layer ----------

    private fun showLayer() {
        if (layer != null) return
        removePill()
        // Read where the phone says its grid is right now: it lets the replay follow the grid if
        // the phone ever lays it out somewhere else. The recording itself never depends on this.
        val ref = patternBounds()
        val (sw, sh) = Screen.size(ctx)
        val refFrac = ref?.let { RectF(it.left / sw, it.top / sh, it.right / sw, it.bottom / sh) }

        val root = FrameLayout(ctx)
        val canvas = TrailView(ctx)
        root.addView(canvas, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val hint = TextView(ctx).apply {
            text = "Draw your pattern over the dots, exactly as you always do"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = Ui.rounded(ctx, 14f, 0xCC000000.toInt())
            setPadding(Ui.dp(ctx, 16f), Ui.dp(ctx, 10f), Ui.dp(ctx, 16f), Ui.dp(ctx, 10f))
        }
        root.addView(hint, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = Ui.dp(ctx, 56f)
        })

        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val cancel = chip("Cancel", false) { disarm("Recording cancelled.") }
        val redo = chip("Redo", false) { canvas.clear(); bar.visibleOnly(cancel) }
        val save = chip("Save", true) {
            val stroke = canvas.build(sw, sh, refFrac)
            if (stroke == null) {
                Toast.makeText(ctx, "That was too short. Draw the whole pattern.", Toast.LENGTH_SHORT).show()
                canvas.clear(); bar.visibleOnly(cancel)
            } else {
                SecretStore.clear(ctx)
                SecretStore.saveStroke(ctx, stroke)
                Prefs.setUnlockMode(ctx, Prefs.PATTERN)
                disarm("Pattern recorded: ${stroke.size} points over ${stroke.durationMs} ms. Unlock your phone as usual, then use Run a test now.")
                Toast.makeText(ctx, "Pattern recorded. Now unlock your phone as usual.", Toast.LENGTH_LONG).show()
                Notify.post(ctx, 15, "Pattern recorded", "Unlock your phone as usual, then run a test from the app.")
            }
        }
        bar.addView(cancel); bar.addView(redo); bar.addView(save)
        bar.visibleOnly(cancel)
        root.addView(bar, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = Ui.dp(ctx, 28f)
        })
        canvas.onFinished = { ok -> if (ok) bar.visibleOnly(redo, save, cancel) else bar.visibleOnly(cancel) }

        if (add(root, overlayParams(MATCH_PARENT, MATCH_PARENT, fullScreen = true))) layer = root
    }

    private fun LinearLayout.visibleOnly(vararg keep: View) {
        for (i in 0 until childCount) getChildAt(i).visibility = if (getChildAt(i) in keep) View.VISIBLE else View.GONE
    }

    private fun chip(label: String, primary: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(if (primary) Ui.ON_ACCENT else Color.WHITE)
        background = Ui.rounded(ctx, 20f, if (primary) Ui.ACCENT else 0xCC000000.toInt())
        setPadding(Ui.dp(ctx, 22f), Ui.dp(ctx, 12f), Ui.dp(ctx, 22f), Ui.dp(ctx, 12f))
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            leftMargin = Ui.dp(ctx, 6f); rightMargin = Ui.dp(ctx, 6f)
        }
        setOnClickListener { onClick() }
    }

    private fun removeLayer() {
        layer?.let { remove(it) }
        layer = null
    }

    // ---------- window plumbing ----------

    private fun overlayParams(w: Int, h: Int, fullScreen: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (fullScreen) flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        return WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply {
            if (fullScreen) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }

    private fun add(v: View, lp: WindowManager.LayoutParams): Boolean = try {
        wm.addView(v, lp); true
    } catch (e: Exception) {
        Prefs.setStatus(ctx, "Couldn't draw over the lock screen: " + (e.message ?: e.javaClass.simpleName))
        false
    }

    private fun remove(v: View) {
        try { wm.removeView(v) } catch (_: Exception) {}
    }

    /**
     * Collects one stroke. Positions are raw screen coordinates (the same space the replay
     * gesture is injected in), and every batched historical sample is kept so fast swipes are
     * not reduced to a few points.
     */
    private class TrailView(c: Context) : View(c) {
        var onFinished: ((Boolean) -> Unit)? = null

        private val pts = ArrayList<PointF>()
        private val times = ArrayList<Long>()
        private var done = false

        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = Ui.dp(c, 5f).toFloat()
            color = Ui.withAlpha(Ui.PEN, 0xE6)
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.PEN }
        private val path = android.graphics.Path()

        fun clear() {
            pts.clear(); times.clear(); path.reset(); done = false
            invalidate()
        }

        /** Null if the stroke is not a plausible pattern. */
        fun build(w: Int, h: Int, ref: RectF?): Stroke? {
            if (pts.size < 8) return null
            val s = Stroke.fromSamples(pts, times, w, h, ref)
            return if (s.size >= 6 && s.lengthInWidths(h.toFloat() / w) >= 0.25f) s else null
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (done) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { clear(); add(e) }
                MotionEvent.ACTION_MOVE -> add(e)
                MotionEvent.ACTION_UP -> {
                    add(e)
                    done = true
                    onFinished?.invoke(pts.size >= 8)
                }
                MotionEvent.ACTION_CANCEL -> { clear(); onFinished?.invoke(false) }
            }
            return true
        }

        private fun add(e: MotionEvent) {
            // rawX/rawY are display coordinates; x/y are view coordinates for the batched samples.
            val offX = e.rawX - e.x
            val offY = e.rawY - e.y
            for (i in 0 until e.historySize) {
                put(e.getHistoricalX(i) + offX, e.getHistoricalY(i) + offY, e.getHistoricalEventTime(i))
            }
            put(e.rawX, e.rawY, e.eventTime)
            invalidate()
        }

        private fun put(x: Float, y: Float, t: Long) {
            if (pts.isNotEmpty() && t < times.last()) return
            pts.add(PointF(x, y)); times.add(t)
            // The view fills the display, so display coordinates are view coordinates plus the offset.
            val loc = IntArray(2); getLocationOnScreen(loc)
            val vx = x - loc[0]; val vy = y - loc[1]
            if (pts.size == 1) path.moveTo(vx, vy) else path.lineTo(vx, vy)
        }

        override fun onDraw(canvas: Canvas) {
            if (pts.isEmpty()) return
            canvas.drawPath(path, line)
            val loc = IntArray(2); getLocationOnScreen(loc)
            val f = pts.first(); val l = pts.last()
            canvas.drawCircle(f.x - loc[0], f.y - loc[1], Ui.dp(context, 7f).toFloat(), dot)
            canvas.drawCircle(l.x - loc[0], l.y - loc[1], Ui.dp(context, 5f).toFloat(), dot)
        }
    }

    companion object {
        private const val ARM_MS = 10 * 60_000L
    }
}
