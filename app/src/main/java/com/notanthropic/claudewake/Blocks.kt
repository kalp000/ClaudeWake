package com.notanthropic.claudewake

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** What the phone currently allows. Shared by the main screen hint and the setup checklist. */
object Perms {
    fun a11yOn(c: Context): Boolean {
        if (ClaudeAccessibilityService.instance != null) return true
        val s = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return s.contains("${c.packageName}/")
    }

    fun alarmOk(c: Context) = Build.VERSION.SDK_INT < 31 ||
        c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun fullOk(c: Context) = Build.VERSION.SDK_INT < 34 ||
        c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun notifOk(c: Context) = Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Everything except accessibility (which has its own, louder message). */
    fun restOk(c: Context) = alarmOk(c) && fullOk(c) && notifOk(c)
}

/** Turning Auto-continue on or off, from the main screen switch or from Settings. */
object Auto {
    fun set(c: Context, on: Boolean) {
        if (on == Prefs.enabled(c)) return
        Prefs.setEnabled(c, on)
        if (!on) {
            Scheduler.cancel(c)
            Prefs.setStatus(c, "Turned off")
        } else {
            val t = Prefs.resetAt(c)
            if (t > System.currentTimeMillis()) Scheduler.schedule(c, t)
            else Scheduler.ensure(c) // no reset time yet: check on a timer
        }
    }
}

/**
 * Launcher icon. Android can't repaint an icon on the fly, so there are three launcher aliases
 * and exactly one is enabled at a time.
 */
object Icons {
    private val ALIASES = listOf("IconDark", "IconLight", "IconMono")

    fun aliasFor(theme: String) = when (theme) {
        Prefs.ICON_LIGHT -> "IconLight"
        Prefs.ICON_MONO -> "IconMono"
        else -> "IconDark"
    }

    /** Turns on exactly one alias; the app is never reinstalled or killed. */
    fun apply(c: Context, theme: String) {
        val wanted = aliasFor(theme)
        for (alias in ALIASES) {
            val component = ComponentName(c, "${c.packageName}.$alias")
            val state = if (alias == wanted) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            c.packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        }
        Prefs.setIcon(c, theme)
    }

    /** Keeps the enabled alias in step with the stored choice, e.g. after a restore. */
    fun sync(c: Context) {
        val wanted = aliasFor(Prefs.icon(c))
        for (alias in ALIASES) {
            val component = ComponentName(c, "${c.packageName}.$alias")
            val on = c.packageManager.getComponentEnabledSetting(component) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            if (on != (alias == wanted)) {
                c.packageManager.setComponentEnabledSetting(
                    component,
                    if (alias == wanted) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}

/** A piece of UI that can sit on the main screen or in Settings. */
abstract class Block(protected val a: Activity) {
    abstract fun build(): LinearLayout
    abstract fun refresh()
    protected fun d(v: Float) = Ui.sp(a, v)
}

class IconBlock(a: Activity) : Block(a) {
    private lateinit var dark: TextView
    private lateinit var light: TextView
    private lateinit var mono: TextView

    override fun build(): LinearLayout {
        val sec = Ui.section(a)
        sec.addView(Ui.heading(a, "Icon"))
        sec.addView(Ui.text(
            a,
            "Android can't repaint an icon on the fly, so I keep three launcher entries and switch " +
                "which one is turned on. A dead Claude, three ways.",
            14.5f, Ui.MUTED
        ).apply { setPadding(0, d(8f), d(8f), d(16f)) })

        val choices = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        dark = Ui.choice(a, "Dark") { pick(Prefs.ICON_DARK) }
        light = Ui.choice(a, "Light") { pick(Prefs.ICON_LIGHT) }
        mono = Ui.choice(a, "Mono") { pick(Prefs.ICON_MONO) }
        choices.addView(dark, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        choices.addView(Ui.spacer(a, 10f))
        choices.addView(light, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        choices.addView(Ui.spacer(a, 10f))
        choices.addView(mono, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        sec.addView(choices)

        sec.addView(Ui.aside(
            a, "If your home screen still shows the old one, it catches up after the app restarts."
        ).apply { setPadding(0, d(12f), 0, 0) })
        return sec
    }

    private fun pick(theme: String) {
        Icons.apply(a, theme)
        Toast.makeText(
            a, "Icon changed. If the launcher still shows the old one, it refreshes after the app restarts.",
            Toast.LENGTH_LONG
        ).show()
        refresh()
    }

    override fun refresh() {
        val icon = Prefs.icon(a)
        Ui.styleChoice(dark, icon == Prefs.ICON_DARK)
        Ui.styleChoice(light, icon == Prefs.ICON_LIGHT)
        Ui.styleChoice(mono, icon == Prefs.ICON_MONO)
    }
}

class SetupBlock(a: Activity) : Block(a) {
    private lateinit var a11yState: TextView
    private lateinit var alarmState: TextView
    private lateinit var fullState: TextView
    private lateinit var notifState: TextView

    override fun build(): LinearLayout {
        val sec = Ui.section(a)
        sec.addView(Ui.heading(a, "Setup checklist"))
        sec.addView(Ui.spacer(a, 4f, vertical = true))
        a11yState = row(sec, "Accessibility service", "Lets me read Claude and tap the screen") {
            a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        alarmState = row(sec, "Exact alarms", "So I wake at the right minute") {
            if (Build.VERSION.SDK_INT >= 31)
                a.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${a.packageName}")))
        }
        fullState = row(sec, "Full-screen wake", "Lets me show up over the lock screen") {
            if (Build.VERSION.SDK_INT >= 34)
                a.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${a.packageName}")))
            else a.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName)
            )
        }
        notifState = row(sec, "Notifications", "So I can tell you what happened while you were away") {
            a.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName)
            )
        }
        return sec
    }

    private fun row(parent: LinearLayout, title: String, desc: String, action: () -> Unit): TextView {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            setPadding(0, d(10f), 0, d(10f))
        }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(a, title, 15f, Ui.TEXT))
        col.addView(Ui.text(a, desc, 12.5f, Ui.FAINT))
        row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val state = Ui.text(a, "", 13.5f, Ui.ACCENT, true)
        row.addView(state)
        row.addView(Ui.text(a, "›", 20f, Ui.FAINT).apply { setPadding(d(8f), 0, 0, 0) })
        parent.addView(row)
        return state
    }

    override fun refresh() {
        set(a11yState, Perms.a11yOn(a), "On", "Off")
        set(alarmState, Perms.alarmOk(a), "Allowed", "Blocked")
        set(fullState, Perms.fullOk(a), "Allowed", "Blocked")
        set(notifState, Perms.notifOk(a), "On", "Off")
    }

    private fun set(v: TextView, ok: Boolean, yes: String, no: String) {
        v.text = if (ok) yes else no
        v.setTextColor(if (ok) Ui.OK else Ui.ACCENT)
    }
}

class LogBlock(a: Activity) : Block(a) {
    private lateinit var log: TextView

    override fun build(): LinearLayout {
        val sec = Ui.section(a)
        sec.addView(Ui.heading(a, "Last wake-up, step by step"))
        sec.addView(Ui.aside(
            a, "What happened the last time I woke the phone. If something goes wrong, this shows where."
        ).apply { setPadding(0, d(6f), d(8f), d(10f)) })
        log = Ui.text(a, "", 12f, Ui.MUTED).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        sec.addView(log, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        sec.addView(Ui.button(a, "Clear it") {
            Prefs.clearWakeLog(a)
            refresh()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = d(6f) })
        return sec
    }

    override fun refresh() {
        val now = Prefs.wakeLog(a).ifEmpty { "Nothing yet. Run a test." }
        // Don't reset the text while someone is selecting it to copy.
        if (log.text.toString() != now && !log.hasSelection()) log.text = now
    }
}
