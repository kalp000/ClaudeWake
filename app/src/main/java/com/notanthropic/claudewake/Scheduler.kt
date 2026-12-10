package com.notanthropic.claudewake

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.text.DateFormat
import java.util.Date

/**
 * Two alarms for real wake-ups, never both at once:
 *  - RESET: the reset time is known, so wake Claude exactly then and do not check before it.
 *  - HOURLY: no reset time is known, so open Claude every hour and read its reset time. Nothing
 *    is sent; once a limit message shows a reset time, the hourly alarm stops.
 */
object Scheduler {
    const val ACTION_RESET = "com.notanthropic.claudewake.RESET"
    const val ACTION_HOURLY = "com.notanthropic.claudewake.HOURLY"
    private const val BUFFER_MS = 60_000L // wake 1 min after the stated reset time

    private fun pending(c: Context, action: String, code: Int) = PendingIntent.getBroadcast(
        c, code, Intent(c, ResetReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun set(c: Context, at: Long, pi: PendingIntent) {
        val am = c.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Gap between checks while no reset time is known (a Settings option, one hour by default). */
    fun hourlyMs(c: Context) = Prefs.hourlyMinutes(c) * 60_000L

    /** True while a reset time in the future is known. */
    fun resetKnown(c: Context) = Prefs.resetAt(c) > System.currentTimeMillis()

    /** A reset time is known: wake at it, and stop the hourly checks. */
    fun schedule(c: Context, resetAt: Long) {
        val t = resetAt + BUFFER_MS
        set(c, t, pending(c, ACTION_RESET, 1))
        Prefs.setResetAt(c, resetAt)
        stopHourly(c)
        Prefs.setStatus(c, "Waiting. Will wake Claude at " +
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t)))
    }

    /** No reset time known: check Claude one hour from now (and every hour after). */
    fun scheduleHourly(c: Context) {
        val at = System.currentTimeMillis() + hourlyMs(c)
        set(c, at, pending(c, ACTION_HOURLY, 3))
        Prefs.setHourlyAt(c, at)
    }

    private fun stopHourly(c: Context) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c, ACTION_HOURLY, 3))
        Prefs.setHourlyAt(c, 0L)
    }

    /**
     * Puts the right alarm in place for the current state. Safe to call at any time:
     * off -> nothing; reset known -> the reset alarm only; unknown -> the hourly alarm only.
     */
    fun ensure(c: Context) {
        if (!Prefs.enabled(c)) { stopHourly(c); return }
        if (resetKnown(c) || !Prefs.hourlyEnabled(c)) {
            stopHourly(c)
            if (!resetKnown(c)) Prefs.setStatus(c, "No reset time known. Timed checks are off in Settings.")
            return
        }
        val pendingHourly = Prefs.hourlyAt(c)
        if (pendingHourly <= System.currentTimeMillis()) {
            scheduleHourly(c)
            Prefs.setStatus(c, "No reset time known. Checking Claude " + everyText(c) + " (nothing is sent).")
        }
    }

    /** The interval or on/off setting changed: drop the pending check and line up a fresh one. */
    fun restartHourly(c: Context) {
        stopHourly(c)
        ensure(c)
    }

    fun everyText(c: Context): String {
        val m = Prefs.hourlyMinutes(c)
        return when {
            m == 60 -> "every hour"
            m % 60 == 0 -> "every ${m / 60} hours"
            else -> "every $m minutes"
        }
    }

    /** Re-creates the alarms after a reboot or app update, which clear them. */
    fun restore(c: Context) {
        if (!Prefs.enabled(c)) return
        if (resetKnown(c)) {
            schedule(c, Prefs.resetAt(c))
        } else {
            Prefs.setHourlyAt(c, 0L)
            ensure(c)
        }
    }

    fun cancel(c: Context) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c, ACTION_RESET, 1))
        Prefs.setResetAt(c, 0L)
        stopHourly(c)
    }
}
