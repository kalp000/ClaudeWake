package com.notanthropic.claudewake

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Pattern setup. There is nothing to configure and nothing to draw here: the user performs their
 * real unlock swipe once, on the phone's own lock screen, and the app records the exact finger
 * path (see [LockRecorder]). This screen explains the steps and arms the recorder.
 */
class PatternActivity : Activity() {

    private lateinit var state: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        Ui.window(this)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun d(v: Float) = Ui.sp(this, v)

    private fun build(): View {
        val root = FrameLayout(this).apply { background = Ui.background() }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        root.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(24f), d(40f), d(24f), d(32f))
        }
        scroll.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        col.addView(Ui.button(this, "‹ back") { finish() },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        col.addView(Ui.serif(this, "show me your swipe", 32f, Ui.TEXT, italic = true).apply {
            setPadding(0, d(14f), 0, 0)
        })
        col.addView(Ui.squiggle(this).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = d(2f)
        })
        col.addView(Ui.text(
            this,
            "No grid to line up and nothing to guess. You do your unlock swipe once, on your own " +
                "lock screen, and I write down exactly where your finger went and how fast. " +
                "Later I do the same swipe for you.",
            15f, Ui.MUTED
        ).apply { setPadding(0, d(14f), d(8f), 0) })

        col.addView(space(24f))
        col.addView(Ui.rule(this))
        col.addView(space(22f))

        col.addView(Ui.heading(this, "How it goes"))
        listOf(
            "Tap Start recording below.",
            "Press the power button to lock the phone, then wake it.",
            "Swipe up until your real pattern dots are showing.",
            "Tap the orange Record pill at the top of the screen.",
            "Draw your pattern over the dots, just like you always do. Lift your finger, look at the trail, tap Save.",
            "Unlock your phone the normal way. The phone never saw my recording, so it doesn't count as a wrong try."
        ).forEachIndexed { i, step ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, d(if (i == 0) 12f else 9f), 0, 0)
            }
            row.addView(Ui.serif(this, "${i + 1}.", 17f, Ui.ACCENT, italic = true).apply {
                minWidth = d(26f)
            })
            row.addView(Ui.text(this, step, 15f, Ui.TEXT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            col.addView(row)
        }

        col.addView(space(24f))
        col.addView(Ui.rule(this))
        col.addView(space(20f))

        state = Ui.serif(this, "", 17f, Ui.MUTED, italic = true)
        col.addView(state)

        col.addView(Ui.button(this, "Start recording", true) { start() },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = d(16f) })
        col.addView(Ui.button(this, "Cancel a recording I already started") {
            ClaudeAccessibilityService.instance?.stopRecording()
            render()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = d(6f) })

        col.addView(Ui.aside(
            this,
            "Your swipe is stored encrypted on this phone. I replay it once per wake-up, and if that " +
                "fails I switch auto-unlock off so you don't get locked out."
        ).apply { setPadding(0, d(22f), d(12f), 0) })
        return root
    }

    private fun space(h: Float) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, Ui.dp(this@PatternActivity, h))
    }

    private fun render() {
        val stroke = SecretStore.loadStroke(this)
        state.text = if (stroke != null)
            "Got it: ${stroke.size} points over ${stroke.durationMs} ms. Record again to replace it."
        else
            "Nothing recorded yet."
        state.setTextColor(if (stroke != null) Ui.OK else Ui.WARN)
    }

    private fun start() {
        val svc = ClaudeAccessibilityService.instance
        if (svc == null) {
            Toast.makeText(this, "Enable the Claude Wake accessibility service first", Toast.LENGTH_LONG).show()
            return
        }
        svc.startRecording()
        Toast.makeText(
            this,
            "Armed. Lock your phone, wake it, swipe up, then tap Record.",
            Toast.LENGTH_LONG
        ).show()
        finish()
    }
}
