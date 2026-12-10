package com.notanthropic.claudewake

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var autoSwitch: Switch
    private lateinit var nextWake: TextView
    private lateinit var statusLine: TextView
    private lateinit var healthDot: View
    private lateinit var healthLabel: TextView
    private lateinit var pillOff: TextView
    private lateinit var pillPin: TextView
    private lateinit var pillPattern: TextView
    private lateinit var unlockNote: TextView
    private lateinit var captureRow: LinearLayout
    private lateinit var gridRowState: TextView
    private lateinit var messageInput: EditText
    private lateinit var projectValue: TextView
    private lateinit var projectNote: TextView
    private var blocks: List<Block> = emptyList()
    private var builtStamp = -1L

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { render(); handler.postDelayed(this, 2000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        Ui.window(this)
        Icons.sync(this)
        setContentView(build())
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        // Settings may have changed the look or the layout while this screen was behind it.
        Ui.init(this)
        if (Look.stamp != builtStamp) { Ui.window(this); setContentView(build()) }
        Scheduler.ensure(this)
        handler.post(tick)
    }
    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }

    private fun d(v: Float) = Ui.sp(this, v)

    private fun build(): View {
        builtStamp = Look.stamp
        val scroll = ScrollView(this).apply {
            background = Ui.background()
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(d(24f), d(22f), d(24f), d(44f))
        }
        scroll.addView(root)

        // The settings button sits on its own line so a big title never squeezes it.
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(Ui.spacer(this, 1f), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(Ui.choice(this, "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        root.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        root.addView(Ui.serif(this, "claude wake", 40f, Ui.TEXT, italic = true).apply {
            setPadding(0, d(10f), 0, 0)
        })
        root.addView(Ui.squiggle(this).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = d(2f)
        })
        if (Look.showIntro) {
            root.addView(Ui.text(
                this,
                "I wake your phone when Claude's limit runs out, then nudge your chat so you don't have to.",
                15.5f, Ui.MUTED
            ).apply { setPadding(0, d(14f), d(24f), 0) })
        }

        // Every piece is built (so render() always has something to update) but only the ones the
        // user left switched on are put on the page, in the order they chose.
        val status = statusNote()
        val icon = IconBlock(this)
        val setup = SetupBlock(this)
        val log = LogBlock(this)
        blocks = listOf(icon, setup, log)
        val views = mapOf<String, View>(
            "auto" to automationSection(),
            "message" to messageSection(),
            "unlock" to unlockSection(),
            "try" to trySection(),
            "icon" to icon.build(),
            "setup" to setup.build(),
            "log" to log.build()
        )

        if (Look.showNote) {
            root.addView(space(22f))
            root.addView(status)
        }
        for (id in Look.order) {
            if (id in Look.hidden) continue
            val part = views[id] ?: continue
            root.addView(space(26f))
            if (Look.dividers != Look.D_NONE) {
                root.addView(Ui.rule(this))
                root.addView(space(26f))
            }
            root.addView(part)
        }
        root.addView(Ui.aside(
            this,
            "Your PIN and swipe are locked with a key that never leaves this phone."
        ).apply { setPadding(0, d(30f), d(20f), 0) })
        render()
        return scroll
    }

    private fun space(h: Float) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, Ui.dp(this@MainActivity, h))
    }

    private fun statusNote(): View {
        val (frame, note) = Ui.stickyNote(this)
        note.addView(Ui.aside(this, "right now", Ui.NOTE_MUTED))

        nextWake = Ui.serif(this, "—", 26f, Ui.NOTE_INK).apply { setPadding(0, d(4f), 0, 0) }
        note.addView(nextWake)

        statusLine = Ui.text(this, "", 14f, Ui.NOTE_MUTED).apply {
            setPadding(0, d(8f), 0, 0)
            maxLines = 4
        }
        note.addView(statusLine)

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, d(14f), 0, 0)
        }
        healthDot = Ui.dot(this, Ui.OK)
        healthLabel = Ui.text(this, "checking…", 13f, Ui.NOTE_MUTED)
        head.addView(healthDot)
        head.addView(Ui.spacer(this, 8f))
        head.addView(healthLabel)
        note.addView(head)
        return frame
    }

    private fun automationSection(): LinearLayout {
        val sec = Ui.section(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(Ui.heading(this, "Auto-continue"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        autoSwitch = Ui.switch(this).apply {
            setOnCheckedChangeListener { _, checked ->
                if (checked == Prefs.enabled(this@MainActivity)) return@setOnCheckedChangeListener
                Auto.set(this@MainActivity, checked)
                render()
            }
        }
        row.addView(autoSwitch)
        sec.addView(row)
        sec.addView(Ui.text(
            this,
            "When the limit resets I'll wake the phone, open your chat and send your message. " +
                "Until I know when that is, I'll open Claude now and then just to read the time. " +
                "Nothing gets sent on those peeks.",
            14.5f, Ui.MUTED
        ).apply { setPadding(0, d(8f), d(8f), 0) })
        return sec
    }

    private fun messageSection(): LinearLayout {
        val sec = Ui.section(this)
        sec.addView(Ui.heading(this, "What should I say?"))
        sec.addView(space(12f))
        messageInput = Ui.input(this, Prefs.DEFAULT_MESSAGE).apply {
            setText(Prefs.message(this@MainActivity))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    // Blank falls back to the default inside Prefs.
                    Prefs.setMessage(this@MainActivity, s?.toString().orEmpty())
                }
            })
        }
        sec.addView(messageInput, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { pickProject() }
            setPadding(0, d(18f), 0, d(4f))
        }
        row.addView(Ui.text(this, "Which chat?", 15f, Ui.TEXT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        projectValue = Ui.text(this, "", 15f, Ui.ACCENT, true)
        row.addView(projectValue)
        row.addView(Ui.text(this, "›", 20f, Ui.FAINT).apply { setPadding(d(8f), 0, 0, 0) })
        sec.addView(row)

        projectNote = Ui.aside(this, "")
        sec.addView(projectNote)
        return sec
    }

    private fun pickProject() {
        val recorded = Prefs.projects(this)
        val current = Prefs.project(this)
        val names = ArrayList(recorded)
        if (current.isNotEmpty() && names.none { it.equals(current, true) }) names.add(0, current)

        val options = ArrayList<String>()
        options.add("Most recent (default)")
        options.addAll(names)
        options.add("Type a project name…")

        val checked = if (current.isEmpty()) 0 else 1 + names.indexOfFirst { it.equals(current, true) }

        AlertDialog.Builder(this)
            .setTitle("Continue in")
            .setSingleChoiceItems(options.toTypedArray(), checked.coerceAtLeast(0)) { dialog, which ->
                dialog.dismiss()
                when {
                    which == 0 -> {
                        Prefs.setProject(this, "")
                        render()
                    }
                    which == options.size - 1 -> askProjectName()
                    else -> {
                        Prefs.setProject(this, names[which - 1])
                        render()
                    }
                }
            }
            .setNeutralButton("Record from Claude") { _, _ -> recordProjects() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askProjectName() {
        val input = Ui.input(this, "Project name, exactly as in Claude")
        input.setText(Prefs.project(this))
        AlertDialog.Builder(this)
            .setTitle("Project name")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                Prefs.setProject(this, input.text.toString().trim())
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun recordProjects() {
        val launch = packageManager.getLaunchIntentForPackage(ClaudeAccessibilityService.CLAUDE)
        if (launch == null) {
            Toast.makeText(this, "Claude is not installed", Toast.LENGTH_SHORT).show()
            return
        }
        if (!Perms.a11yOn(this)) {
            Toast.makeText(this, "Enable the accessibility service first", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(launch)
        Toast.makeText(
            this,
            "Open Claude's sidebar — project names are recorded automatically",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun unlockSection(): LinearLayout {
        val sec = Ui.section(this)
        sec.addView(Ui.heading(this, "Getting past your lock screen"))
        sec.addView(Ui.text(
            this,
            "I can't drive Claude while the phone is locked, so tell me how to open it. " +
                "For a pattern you just swipe it once on your own lock screen and I copy it. " +
                "I only ever try once per wake-up.",
            14.5f, Ui.MUTED
        ).apply { setPadding(0, d(8f), d(8f), d(16f)) })

        val choices = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pillOff = choice("Nothing") { clearUnlock() }
        pillPin = choice("PIN") { onPinTapped() }
        pillPattern = choice("Pattern") {
            startActivity(Intent(this@MainActivity, PatternActivity::class.java))
        }
        choices.addView(pillOff, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        choices.addView(Ui.spacer(this, 10f))
        choices.addView(pillPin, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        choices.addView(Ui.spacer(this, 10f))
        choices.addView(pillPattern, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        sec.addView(choices)

        unlockNote = Ui.aside(this, "").apply {
            setPadding(0, d(12f), 0, 0)
            maxLines = 5
        }
        sec.addView(unlockNote)

        captureRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setPadding(0, d(16f), 0, d(2f))
            setOnClickListener { captureGrid() }
        }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(Ui.text(this, "My recorded swipe", 15f, Ui.TEXT))
        gridRowState = Ui.text(this, "", 13f, Ui.ACCENT, true)
        info.addView(gridRowState)
        captureRow.addView(info, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        captureRow.addView(Ui.text(this, "›", 20f, Ui.FAINT))
        sec.addView(captureRow)
        return sec
    }

    private fun choice(label: String, onClick: () -> Unit): TextView = Ui.choice(this, label, onClick)

    private fun stylePill(v: TextView, on: Boolean) = Ui.styleChoice(v, on)

    private fun trySection(): LinearLayout {
        val sec = Ui.section(this)
        sec.addView(Ui.heading(this, "Try it"))
        sec.addView(space(14f))
        sec.addView(Ui.button(this, "Run a test now", true) { runTest(false) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        sec.addView(Ui.aside(
            this,
            "Locks your phone, wakes it, opens it the way you chose above, then opens Claude and " +
                "reads the reset time. Sends nothing. The result shows in the note up top."
        ).apply { setPadding(d(2f), d(10f), d(6f), d(6f)) })
        sec.addView(Ui.button(this, "Run the full test, message and all") { runTest(true) },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = d(8f) })
        sec.addView(Ui.button(this, "Just open Claude") {
            val launch = packageManager.getLaunchIntentForPackage("com.anthropic.claude")
            if (launch != null) startActivity(launch)
            else Toast.makeText(this, "Claude is not installed", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = d(2f) })

        return sec
    }

    /** Locks the phone and wakes it again, so the real unlock path is what gets tested. */
    private fun runTest(sendMessage: Boolean) {
        val svc = ClaudeAccessibilityService.instance
        if (svc == null) {
            Toast.makeText(this, "Enable the Claude Wake accessibility service first", Toast.LENGTH_LONG).show()
            return
        }
        if (svc.runTest(sendMessage)) {
            Toast.makeText(this, "Locking now. It wakes itself in a few seconds, don't touch it.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, Prefs.status(this), Toast.LENGTH_LONG).show()
        }
        render()
    }

    private fun render() {
        autoSwitch.isChecked = Prefs.enabled(this)

        val mode = Prefs.unlockMode(this)
        stylePill(pillOff, mode == Prefs.NONE)
        stylePill(pillPin, mode == Prefs.PIN)
        stylePill(pillPattern, mode == Prefs.PATTERN)

        unlockNote.text = when (mode) {
            Prefs.PIN ->
                "PIN saved. I try it once per wake-up. If it fails I switch auto-unlock off so you can't get locked out."
            Prefs.PATTERN -> {
                val stroke = SecretStore.loadStroke(this)
                if (stroke != null) "Your swipe is recorded. I'll replay that exact path."
                else "No swipe recorded yet. Tap the row below to record it."
            }
            else -> "Off. Your phone has to be unlocked already when the alarm goes off."
        }

        captureRow.visibility = if (mode == Prefs.PATTERN) View.VISIBLE else View.GONE
        if (mode == Prefs.PATTERN) {
            val captured = SecretStore.hasPattern(this)
            gridRowState.text = if (captured)
                "Recorded on your lock screen. Tap to redo it." else "Not recorded yet. Tap to record."
            gridRowState.setTextColor(if (captured) Ui.OK else Ui.WARN)
        }

        val a11y = Perms.a11yOn(this)
        val rest = Perms.restOk(this)
        val healthy = a11y && rest
        healthDot.background = Ui.rounded(this, 4f, if (healthy) Ui.OK else Ui.WARN)
        healthLabel.text = when {
            !a11y -> "Accessibility is off, so nothing will work yet"
            !rest -> "Setup isn't finished. Open Settings to see what's missing"
            else -> "Accessibility is on, all set"
        }
        healthLabel.setTextColor(if (healthy) Ui.OK else Ui.WARN)

        val msg = Prefs.message(this)
        if (!messageInput.hasFocus() && messageInput.text.toString() != msg) messageInput.setText(msg)
        val selection = Prefs.project(this)
        projectValue.text = if (selection.isEmpty()) "Most recent" else selection
        val recorded = Prefs.projects(this)
        projectNote.text = if (recorded.isEmpty())
            "I haven't seen your projects yet. Tap the row, then \"Record from Claude\"."
        else
            recorded.size.toString() + (if (recorded.size == 1) " project" else " projects") + " recorded."

        val scheduled = Prefs.enabled(this) && Prefs.resetAt(this) > System.currentTimeMillis()
        val hourlyAt = Prefs.hourlyAt(this)
        val hourly = Prefs.enabled(this) && !scheduled && hourlyAt > System.currentTimeMillis()
        val clock = SimpleDateFormat("h:mm a", Locale.getDefault())
        nextWake.text = when {
            scheduled -> "Waking at " + clock.format(Date(Prefs.resetAt(this)))
            hourly -> "Checking again at " + clock.format(Date(hourlyAt))
            else -> "Nothing planned yet"
        }
        nextWake.setTextColor(if (scheduled || hourly) Ui.NOTE_INK else Ui.NOTE_MUTED)
        statusLine.text = Prefs.status(this)

        blocks.forEach { it.refresh() }
    }

    private fun captureGrid() = startActivity(Intent(this, PatternActivity::class.java))

    private fun clearUnlock() {
        SecretStore.clear(this)
        Prefs.setUnlockMode(this, Prefs.NONE)
        Toast.makeText(this, "Auto-unlock removed", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun onPinTapped() {
        if (Prefs.unlockMode(this) == Prefs.PIN) { askPin(); return }
        AlertDialog.Builder(this)
            .setTitle("Allow auto-unlock?")
            .setMessage(
                "To unlock a PIN-protected phone, this app must store your PIN and type it into the lock " +
                "screen through the Accessibility service.\n\n" +
                "• The PIN is encrypted with a non-exportable Android Keystore key and stays on this phone.\n" +
                "• A stored PIN lowers your phone's security: anyone holding the unlocked phone can use it.\n" +
                "• It enters the PIN once per wake-up; if that fails, auto-unlock turns itself off.\n\n" +
                "Do you consent?"
            )
            .setPositiveButton("I consent") { _, _ -> askPin() }
            .setNegativeButton("Cancel") { _, _ -> }
            .show()
    }

    private fun askPin() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Your lock-screen PIN (4–16 digits)"
        }
        AlertDialog.Builder(this)
            .setTitle("Enter your lock-screen PIN")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val pin = input.text.toString()
                if (pin.length in 4..16 && pin.all { it.isDigit() }) {
                    SecretStore.clear(this)
                    SecretStore.savePin(this, pin)
                    Prefs.setUnlockMode(this, Prefs.PIN)
                    Toast.makeText(this, "PIN saved (encrypted)", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "PIN must be 4–16 digits", Toast.LENGTH_LONG).show()
                }
                render()
            }
            .setNegativeButton("Cancel") { _, _ -> render() }
            .show()
    }
}
