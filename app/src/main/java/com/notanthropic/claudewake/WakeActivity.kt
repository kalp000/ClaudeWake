package com.notanthropic.claudewake

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager

/**
 * Shows over the lock screen and dismisses the keyguard.
 *  - swipe / no lock: handled by Android.
 *  - PIN lock: only if the user opted in (PIN stored encrypted on-device).
 *  - Pattern lock: replays the swipe the user recorded on their own lock screen.
 *
 * This window is see-through (you can see the wallpaper behind it), so it must never be left
 * on screen: every path below ends in [go] or [leave], and a watchdog closes it regardless.
 * Each step is written to the wake log, which the app shows, so a stuck wake-up explains itself.
 */
class WakeActivity : Activity() {
    private var launched = false
    private var begun = false
    private var duplicate = false
    private var note = "" // how the unlock went, shown with the final result
    private val handler = Handler(Looper.getMainLooper())
    private val watchdog = Runnable {
        log("still open after ${WATCHDOG_MS / 1000}s, closing it myself")
        leave()
    }

    private fun log(msg: String) = Prefs.logWake(this, msg)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // One wake-up must run once. The alarm starts this screen two ways (directly and through
        // the full-screen notification), so a second copy arriving right after the first is
        // dropped here: it would otherwise sit on screen with nothing left to do.
        val now = SystemClock.elapsedRealtime()
        lastOpenedAt = now
        if (now < busyUntil) {
            duplicate = true
            log("a second copy of the wake screen opened, closing it")
            leave()
            return
        }
        busyUntil = now + DEDUPE_MS
        Prefs.clearWakeLog(this)
        handler.postDelayed(watchdog, WATCHDOG_MS)

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // This activity is only a trampoline over the lock screen. Accessibility gestures are
        // injected at input level and go to the topmost touchable window, so a normal full-screen
        // window here would swallow the pattern stroke and the "swipe up" of the PIN keypad.
        // Being non-touchable keeps it visible but lets every touch reach the keyguard underneath.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

        val km = getSystemService(KeyguardManager::class.java)
        log("wake screen opened (phone locked: ${km.isKeyguardLocked}, unlock method: ${Prefs.unlockMode(this)})")
    }

    // The unlock request goes out once the window is actually on screen. Asking from onCreate,
    // before the window exists, is the usual reason a phone never raises its PIN/pattern screen.
    override fun onResume() {
        super.onResume()
        if (duplicate || begun || isFinishing) return
        begun = true
        begin()
    }

    /**
     * Like a person would: wake the phone, then give it a moment. Turning the screen on makes the
     * phone start its own face / fingerprint check, and poking at the lock screen during that
     * check is what confuses it. So wait for that to finish first; if it unlocks the phone, there
     * is nothing left to do.
     */
    private fun begin() {
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) {
            note = "Phone was already unlocked (unlock not tested)"
            log("phone is already unlocked")
            go(); return
        }
        val settle = Prefs.settleMs(this) // time for the phone's own face/fingerprint check (Settings)
        if (settle > 0) log("waiting ${settle / 1000.0}s for the phone's own face/fingerprint unlock")
        else { unlock(km); return }
        val started = SystemClock.elapsedRealtime()
        val poll = object : Runnable {
            override fun run() {
                if (isFinishing || launched) return
                if (!km.isKeyguardLocked) {
                    note = "Phone unlocked itself (face or fingerprint)"
                    log("the phone unlocked itself, nothing to do")
                    go(); return
                }
                if (SystemClock.elapsedRealtime() - started >= settle) { unlock(km); return }
                handler.postDelayed(this, 200)
            }
        }
        handler.postDelayed(poll, 200)
    }

    private fun unlock(km: KeyguardManager) {
        val mode = Prefs.unlockMode(this)
        val secure = mode != Prefs.NONE

        log("asking the phone to show its unlock screen")
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                log("phone says it is unlocked")
                if (note.isEmpty()) note = unlockedNote()
                go()
            }
            override fun onDismissCancelled() {
                log("the unlock request was cancelled")
                if (!secure) blocked()
            }
            override fun onDismissError() {
                log("the phone refused to show its unlock screen")
                if (!secure) blocked()
            }
        })

        if (!secure) return
        val svc = ClaudeAccessibilityService.instance
        if (svc == null) {
            log("accessibility service isn't running, so I can't unlock")
            Prefs.setStatus(this, "Accessibility service not running, can't auto-unlock.")
            go()
            return
        }

        // Whether the auto-unlock worked or not, carry on: if it failed the user can still unlock
        // by hand during Claude's retry window, and this screen is closed either way.
        when (mode) {
            Prefs.PIN -> {
                val pin = SecretStore.loadPin(this)
                if (pin == null) { blocked(); return }
                Prefs.setStatus(this, "Unlocking with PIN…")
                log("typing the PIN")
                svc.unlockWithPin(pin) { ok -> note = if (ok) unlockedNote() else "PIN unlock FAILED"; go() }
            }
            Prefs.PATTERN -> {
                val stroke = SecretStore.loadStroke(this)
                if (stroke == null) { blocked(); return }
                Prefs.setStatus(this, "Replaying your recorded pattern…")
                log("replaying your recorded swipe")
                svc.unlockWithPattern(stroke) { ok -> note = if (ok) unlockedNote() else "Pattern unlock FAILED"; go() }
            }
        }
    }

    // A copy that arrives while this one is on top (e.g. the notification) just reuses it.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
    }

    override fun onStop() {
        if (!duplicate && !isFinishing) log("wake screen is hidden behind something (usually the unlock screen)")
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(watchdog)
        super.onDestroy()
    }

    private fun unlockedNote() = when (Prefs.unlockMode(this)) {
        Prefs.PIN -> "PIN unlock worked"
        Prefs.PATTERN -> "Pattern unlock worked"
        else -> "Phone unlocked"
    }

    private fun blocked() {
        note = "Auto-unlock isn't set up"
        log("auto-unlock isn't set up for this phone's lock")
        Prefs.setStatus(this, "Phone has a secure lock. Set up PIN or pattern auto-unlock in the app, or unlock manually.")
        Notify.post(this, 11, "Claude Wake can't unlock", "Unlock your phone, or set up auto-unlock.")
        go() // still try: works if the user unlocks within the retry window
    }

    private fun go() {
        if (launched) return
        launched = true
        val launch = packageManager.getLaunchIntentForPackage("com.anthropic.claude")
        if (launch == null) { log("Claude isn't installed"); Prefs.setStatus(this, "Claude app not installed"); leave(); return }
        log("opening Claude")
        startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ClaudeAccessibilityService.instance?.beginContinue(intent.getBooleanExtra(EXTRA_CHECK, false), note)
            ?: Prefs.setStatus(this, "Accessibility service is not running. Enable it in settings.")
        leave()
    }

    /** Closes this see-through screen and removes its task so nothing blank is left behind. */
    private fun leave() {
        launched = true
        if (!isFinishing) {
            if (!duplicate) log("wake screen closed")
            finishAndRemoveTask()
        }
    }

    companion object {
        /** True when this wake-up must only read the reset time and send nothing. */
        const val EXTRA_CHECK = "check"
        private const val DEDUPE_MS = 45_000L
        private const val WATCHDOG_MS = 40_000L

        @Volatile private var busyUntil = 0L

        /** When this screen last opened (SystemClock.elapsedRealtime), so the test can tell if it did. */
        @Volatile var lastOpenedAt = 0L
            private set

        /** A deliberate test is never a duplicate of the wake-up before it. */
        fun forgetLastRun() { busyUntil = 0L }
    }
}
