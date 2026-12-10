package com.notanthropic.claudewake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Alarms are wiped by a reboot and by installing an update; this puts them back. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Scheduler.restore(context)
        }
    }
}
