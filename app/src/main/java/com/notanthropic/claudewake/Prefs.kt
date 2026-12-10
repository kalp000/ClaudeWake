package com.notanthropic.claudewake

import android.content.Context

object Prefs {
    const val NONE = "none"
    const val PIN = "pin"
    const val PATTERN = "pattern"

    private fun sp(c: Context) = c.getSharedPreferences("claudewake", Context.MODE_PRIVATE)

    fun enabled(c: Context) = sp(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("enabled", v).apply()

    fun resetAt(c: Context) = sp(c).getLong("resetAt", 0L)
    fun setResetAt(c: Context, v: Long) = sp(c).edit().putLong("resetAt", v).apply()

    /** When the next hourly ping is due (0 = none pending). */
    fun hourlyAt(c: Context) = sp(c).getLong("hourlyAt", 0L)
    fun setHourlyAt(c: Context, v: Long) = sp(c).edit().putLong("hourlyAt", v).apply()

    /** A short step-by-step trail of the latest wake-up, shown in the app to explain what happened. */
    fun wakeLog(c: Context) = sp(c).getString("wakeLog", "") ?: ""
    fun clearWakeLog(c: Context) = sp(c).edit().remove("wakeLog").apply()
    fun logWake(c: Context, msg: String) {
        val t = java.text.SimpleDateFormat("h:mm:ss", java.util.Locale.US).format(java.util.Date())
        val lines = (wakeLog(c).lines().filter { it.isNotBlank() } + "$t  $msg").takeLast(16)
        sp(c).edit().putString("wakeLog", lines.joinToString("\n")).apply()
    }

    // ---------- Behaviour options (Settings) ----------
    /** Check Claude on a timer while no reset time is known. On by default. */
    fun hourlyEnabled(c: Context) = sp(c).getBoolean("hourlyEnabled", true)
    fun setHourlyEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("hourlyEnabled", v).apply()

    /** Minutes between those checks. */
    fun hourlyMinutes(c: Context) = sp(c).getInt("hourlyMinutes", 60).coerceIn(15, 720)
    fun setHourlyMinutes(c: Context, v: Int) = sp(c).edit().putInt("hourlyMinutes", v).apply()

    /** How long to wait for the phone's own face/fingerprint unlock before typing the PIN / swipe. */
    fun settleMs(c: Context) = sp(c).getLong("settleMs", 2500L).coerceIn(0L, 15_000L)
    fun setSettleMs(c: Context, v: Long) = sp(c).edit().putLong("settleMs", v).apply()

    fun status(c: Context) = sp(c).getString("status", "Idle") ?: "Idle"
    fun setStatus(c: Context, v: String) = sp(c).edit().putString("status", v).apply()

    /** "none", "pin" or "pattern". Migrates the pre-pattern release's boolean flag. */
    fun unlockMode(c: Context): String =
        sp(c).getString("unlockMode", null)
            ?: if (sp(c).getBoolean("unlock", false)) PIN else NONE

    fun setUnlockMode(c: Context, v: String) =
        sp(c).edit().putString("unlockMode", v).putBoolean("unlock", v != NONE).apply()

    // ---------- What gets sent when the limit resets ----------
    const val DEFAULT_MESSAGE = "continue"

    fun message(c: Context): String =
        sp(c).getString("message", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_MESSAGE

    fun setMessage(c: Context, v: String) =
        sp(c).edit().putString("message", v.trim().ifEmpty { DEFAULT_MESSAGE }).apply()

    /** Empty means "the most recent chat/project", which is the default. */
    fun project(c: Context): String = sp(c).getString("project", "") ?: ""

    fun setProject(c: Context, v: String) = sp(c).edit().putString("project", v).apply()

    /** Project names recorded from Claude's sidebar, most recent first. */
    fun projects(c: Context): List<String> =
        (sp(c).getString("projects", "") ?: "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    fun setProjects(c: Context, names: List<String>) =
        sp(c).edit().putString("projects", names.joinToString("\n")).apply()

    fun projectScanAt(c: Context) = sp(c).getLong("projectScanAt", 0L)
    fun setProjectScanAt(c: Context, v: Long) = sp(c).edit().putLong("projectScanAt", v).apply()

    // ---------- Launcher icon theme ----------
    const val ICON_DARK = "dark"
    const val ICON_LIGHT = "light"
    const val ICON_MONO = "mono"

    /** "dark" (coral on black), "light" (orange on white) or "mono" (grey on charcoal). */
    fun icon(c: Context): String = sp(c).getString("icon", ICON_DARK) ?: ICON_DARK

    fun setIcon(c: Context, v: String) = sp(c).edit().putString("icon", v).apply()
}
