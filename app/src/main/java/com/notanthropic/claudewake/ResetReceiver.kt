package com.notanthropic.claudewake

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

/**
 * Wakes the phone for one of two reasons:
 *  - RESET:  the limit just ended -> open Claude and send the saved message.
 *  - HOURLY: no reset time known  -> open Claude and only READ the reset time, send nothing.
 */
class ResetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Prefs.enabled(context)) return

        val hourly = intent.action == Scheduler.ACTION_HOURLY
        if (hourly) {
            // A reset time was learned since this check was set: the reset alarm covers it, so
            // there is nothing to check.
            if (Scheduler.resetKnown(context) || !Prefs.hourlyEnabled(context)) { Scheduler.ensure(context); return }
            // Line up the next hourly check first, so one failed run never ends the chain.
            Scheduler.scheduleHourly(context)
        }
        Waker.wake(
            context,
            checkOnly = hourly, // hourly checks never send the message
            title = if (hourly) "Claude hourly check" else "Claude limit ended",
            status = if (hourly) "Hourly check, waking phone" else "Limit ended, waking phone"
        )
    }
}

/** Turns the screen on and opens [WakeActivity]. Shared by the alarms and by the in-app test. */
object Waker {
    @Suppress("DEPRECATION")
    fun wake(context: Context, checkOnly: Boolean, title: String, status: String) {
        // Turn the screen on.
        val pm = context.getSystemService(PowerManager::class.java)
        pm.newWakeLock(
            PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE, "claudewake:wake"
        ).acquire(90_000)

        Prefs.setStatus(context, status)

        // Full-screen intent is the reliable way to show an activity from the background.
        val wake = Intent(context, WakeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(WakeActivity.EXTRA_CHECK, checkOnly)
        val pi = PendingIntent.getActivity(
            context, 2, wake, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        Notify.post(
            context, 10, title,
            if (checkOnly) "Reading the reset time from Claude…" else "Sending your saved message…", pi
        )
        try { context.startActivity(wake) } catch (_: Exception) {}
    }
}
