package com.notanthropic.claudewake

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * Picks any colour: type a hex code, drag the red/green/blue sliders, or tap a swatch.
 * Uses the system dialog colours on purpose, so it stays readable whatever theme is chosen.
 */
object ColorDialog {
    private val QUICK = intArrayOf(
        0xFFB8472A.toInt(), 0xFFD97757.toInt(), 0xFFE0A030.toInt(), 0xFF4F7A4A.toInt(),
        0xFF1F8A70.toInt(), 0xFF2F6FDE.toInt(), 0xFF7A4FD1.toInt(), 0xFFD6336C.toInt(),
        0xFF2B221C.toInt(), 0xFF141110.toInt(), 0xFFF4ECDD.toInt(), 0xFFFFFFFF.toInt()
    )

    fun show(a: Activity, title: String, initial: Int, onPick: (Int) -> Unit) {
        fun dp(v: Float) = Ui.dp(a, v)
        var color = initial or 0xFF000000.toInt()
        var busy = false

        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(8f), dp(22f), 0)
        }
        val preview = View(a)
        col.addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, dp(56f)))

        val hex = EditText(a).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            hint = "#RRGGBB"
            isSingleLine = true
        }
        col.addView(hex, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10f) })

        fun bar(label: String): SeekBar {
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(a).apply { text = label }, LinearLayout.LayoutParams(dp(18f), WRAP_CONTENT))
            val sb = SeekBar(a).apply { max = 255 }
            row.addView(sb, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            col.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            return sb
        }
        val r = bar("R")
        val g = bar("G")
        val b = bar("B")

        fun paintPreview() {
            preview.background = GradientDrawable().apply {
                cornerRadius = dp(8f).toFloat()
                setColor(color)
                setStroke(dp(1f).coerceAtLeast(1), 0x55808080)
            }
        }

        // Pushes [color] into every control without the controls firing back.
        fun sync(skipHex: Boolean = false) {
            busy = true
            paintPreview()
            r.progress = Color.red(color); g.progress = Color.green(color); b.progress = Color.blue(color)
            if (!skipHex) {
                hex.setText(String.format("#%06X", color and 0xFFFFFF))
                hex.setSelection(hex.text.length)
            }
            busy = false
        }

        val slider = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (busy || !fromUser) return
                color = Color.rgb(r.progress, g.progress, b.progress)
                sync()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        }
        r.setOnSeekBarChangeListener(slider); g.setOnSeekBarChangeListener(slider); b.setOnSeekBarChangeListener(slider)

        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}
            override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (busy) return
                val t = s?.toString().orEmpty().trim().removePrefix("#")
                if (t.length != 6) return
                val v = t.toLongOrNull(16) ?: return
                color = (0xFF000000L or v).toInt()
                sync(skipHex = true)
            }
        })

        // Quick swatches, two rows of six.
        for (rowColors in QUICK.toList().chunked(6)) {
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in rowColors) {
                val sw = View(a).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(c)
                        setStroke(dp(1f).coerceAtLeast(1), 0x55808080)
                    }
                    setOnClickListener { color = c; sync() }
                }
                row.addView(sw, LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { rightMargin = dp(10f) })
            }
            col.addView(row, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12f) })
        }

        sync()
        AlertDialog.Builder(a)
            .setTitle(title)
            .setView(col)
            .setPositiveButton("Use this colour") { _, _ -> onPick(color) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
