package com.notanthropic.claudewake

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.PowerManager
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.min

class ClaudeAccessibilityService : AccessibilityService() {

    companion object {
        const val CLAUDE = "com.anthropic.claude"
        var instance: ClaudeAccessibilityService? = null
        private const val MAX_ATTEMPTS = 30
        private val SKIP_LABELS = listOf("new chat", "search", "projects", "starred", "artifacts",
            "settings", "recents", "recent", "chats", "recent chats", "upgrade", "profile")
        /**
         * Top-level navigation entries, matched EXACTLY (so a chat called "Code review" is still
         * fine). Tapping these switches section (e.g. into Code) and never opens a conversation.
         * Controls that live on the chat screen are listed too, now that their content
         * descriptions are readable: they must never be tapped as if they were a chat row.
         */
        private val NAV_LABELS = setOf("code", "claude code", "chat", "cowork", "home", "customize",
            "new session", "sessions", "history", "menu", "close", "back", "open sidebar", "close sidebar",
            "open menu", "close menu", "more options", "send", "reply to claude", "add files and more",
            "start speech input", "stop speech input", "copy message", "share", "narrate", "retry message",
            "good response", "bad response", "view artifact", "scroll to bottom")
    }

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var attempts = 0
    private var navigated = false
    private var menuTries = 0
    private var inProject = false
    private var projectMisses = 0
    private var checkOnly = false          // true: only read the reset time, never send
    private var runNote = ""               // how the unlock went, prefixed to the final status
    private var lastScan = 0L
    private var clicks = 0                 // conversations/rows opened this run
    private var lastClickAttempt = 0       // attempt number of the last such click
    private val clickedRows = mutableSetOf<String>()

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        stopRecording(); instance = null; return super.onUnbind(intent)
    }
    override fun onInterrupt() {}

    // ---------- 1) Read the reset time whenever the Claude app shows it ----------
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (running || !Prefs.enabled(this)) return
        if (e.packageName?.toString() != CLAUDE) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastScan < 2000) return
        lastScan = now

        val root = rootInActiveWindow ?: return
        recordProjects(root)
        val resetAt = LimitParser.parse(collectText(root))
        if (resetAt != null && resetAt > System.currentTimeMillis() &&
            abs(resetAt - Prefs.resetAt(this)) > 60_000
        ) {
            Scheduler.schedule(this, resetAt)
        }
    }

    // ---------- Record the project names Claude shows in its sidebar ----------
    private var lastProjectRecord = 0L

    /**
     * Claude's sidebar lists sections ("Projects", "Recents", …). Everything between the
     * "Projects" header and the next section header is a project name, so it is remembered and
     * offered as a target in the app. Runs passively: no extra navigation.
     */
    private fun recordProjects(root: AccessibilityNodeInfo) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProjectRecord < 3000) return
        lastProjectRecord = now

        val all = mutableListOf<AccessibilityNodeInfo>()
        flatten(root, all)
        val start = all.indexOfFirst { label(it).trim().equals("projects", true) }
        if (start < 0) return

        val names = ArrayList<String>()
        for (i in start + 1 until all.size) {
            val t = label(all[i]).trim()
            if (t.isEmpty() || t.length > 80) continue
            val lower = t.lowercase()
            if (lower in SKIP_LABELS) break
            if (lower.startsWith("new ") || lower.startsWith("create ") ||
                lower.startsWith("add ") || lower.startsWith("see all") || lower.startsWith("show all")
            ) continue
            if (names.none { it.equals(t, ignoreCase = true) }) names.add(t)
            if (names.size >= 40) break
        }
        if (names.isEmpty()) return

        Prefs.setProjects(this, names)
        Prefs.setProjectScanAt(this, System.currentTimeMillis())
        Prefs.setStatus(this, "Recorded ${names.size} project${if (names.size == 1) "" else "s"} from Claude.")
    }

    // ---------- Test: lock the phone, then wake it the way a real wake-up does ----------

    /**
     * Locks the screen, then a few seconds later wakes it and opens the wake screen, so the
     * configured unlock method is really exercised.
     *
     * This deliberately does not use an alarm: without the exact-alarm permission Android delays
     * alarms by minutes, which made the screen stay off. Instead the service holds the CPU awake
     * with a wake lock for a moment and wakes the phone itself.
     * Returns false if the phone refused to lock.
     */
    fun runTest(sendMessage: Boolean): Boolean {
        if (running || unlocking || unlockingPattern) return false
        val pm = getSystemService(PowerManager::class.java)
        // Taken before locking: once the screen is off the CPU may sleep and stall our timer.
        val hold = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "claudewake:test")
        hold.acquire(45_000)
        if (!performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) {
            if (hold.isHeld) hold.release()
            Prefs.setStatus(this, "Test: couldn't lock the phone, so unlock can't be tested.")
            return false
        }
        WakeActivity.forgetLastRun()
        Prefs.setStatus(this, "Test: phone locked. Waking it in a few seconds. Don't touch it.")
        handler.postDelayed({
            val before = SystemClock.elapsedRealtime()
            Waker.wake(
                this,
                checkOnly = !sendMessage,
                title = "Claude Wake test",
                status = "Test: waking the phone"
            )
            // If the wake screen never opens, say why instead of leaving a silent failure.
            handler.postDelayed({
                if (WakeActivity.lastOpenedAt < before) {
                    Prefs.setStatus(
                        this,
                        "Test: the phone woke but the wake screen didn't open over the lock screen. " +
                            "Turn on Full-screen wake in the setup checklist, then try again."
                    )
                    Notify.post(this, 16, "Claude Wake test", "The wake screen didn't open. Check Full-screen wake in the app.")
                }
                if (hold.isHeld) hold.release()
            }, 8_000)
        }, 5_000)
        return true
    }

    // ---------- 2) Called after the phone is awake and Claude is launched ----------
    fun beginContinue(check: Boolean = false, note: String = "") {
        checkOnly = check; runNote = note
        running = true; attempts = 0; navigated = false; menuTries = 0
        inProject = false; projectMisses = 0
        clicks = 0; lastClickAttempt = 0; clickedRows.clear()
        Prefs.setStatus(this, if (check) "Reading the reset time from Claude…" else "Working in Claude…")
        handler.postDelayed({ tick() }, 3000)
    }

    private fun again() = handler.postDelayed({ tick() }, 1500)

    private fun tick() {
        if (!running) return
        if (++attempts > MAX_ATTEMPTS) {
            if (checkOnly) {
                finish("Couldn't find a limit message or a chat to read. Will check again in an hour.")
                return
            }
            if (navigated || menuTries > 0) noChat() else finish("Couldn't reach the Claude screen. Is the phone unlocked? Screen: " + screenDump(rootInActiveWindow))
            return
        }
        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != CLAUDE) { again(); return }

        // Still rate-limited? Reschedule instead of sending.
        LimitParser.parse(collectText(root))?.let {
            // A check wants any reset time in the future; a real run only waits for a long one.
            val ahead = if (checkOnly) 0L else 120_000L
            if (it > System.currentTimeMillis() + ahead) {
                Scheduler.schedule(this, it)
                finish(
                    if (checkOnly)
                        "Found the reset time: limit resets at " +
                            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) + ". Will wake then."
                    else "Still limited. Rescheduled."
                )
                return
            }
        }

        // In an existing chat the input says "Reply to Claude…"; on a new chat it doesn't.
        // After we have opened a conversation (navigated), accept any text box that isn't a search
        // field: Claude Code sessions don't always say "Reply to Claude…" in their input.
        val input = findNode(root) { isTextInput(it) }
        val hint = ((input?.hintText ?: "").toString() + " " + (input?.text ?: "")).lowercase()
        if (input != null && !hint.contains("search") && (hint.contains("reply") || navigated)) {
            if (checkOnly) {
                // Give a limit banner a moment to load before deciding there isn't one.
                if (attempts < 4) { again(); return }
                finish("No limit showing in Claude, so no reset time yet. Will check again in an hour.")
                return
            }
            sendMessage(input); return
        }

        // A project was chosen in the app: open it before looking for a chat.
        val target = Prefs.project(this)
        if (target.isNotEmpty() && !inProject && projectMisses < 8) {
            val item = findNode(root) {
                val t = label(it).trim()
                (t.equals(target, true) || t.lowercase().startsWith(target.lowercase() + " ")) &&
                    clickableAncestor(it) != null
            }
            if (item != null) {
                inProject = true
                click(item)
                again(); return
            }
            projectMisses++
        }

        // Otherwise open the sidebar and tap the newest chat under "Recents".
        val header = findNode(root) { label(it).lowercase().trim() in listOf("recents", "recent", "chats", "recent chats") }
        if (header != null) {
            // Click once; only try another row if the list is still showing a few ticks later.
            val mayClick = clicks == 0 || (clicks < 3 && attempts - lastClickAttempt >= 3)
            if (mayClick) {
                val item = firstChatAfter(root, header)
                if (item != null) {
                    click(item); navigated = true; clicks++; lastClickAttempt = attempts
                    again(); return
                }
            }
            if (attempts >= 12 && clicks == 0) {
                if (checkOnly) finish("Couldn't find a chat to read. Will check again in an hour.") else noChat()
                return
            }
        } else if (inProject && !navigated && attempts > 6) {
            // Inside a project the chat list has no "Recents" header: open its first row.
            val row = firstChatRow(root)
            if (row != null) { click(row); navigated = true; again(); return }
        } else if (!navigated && menuTries < 4) {
            val menu = findNode(root) {
                val l = label(it).lowercase()
                it.isClickable && (l.contains("menu") || l.contains("navigation") || l.contains("sidebar") || l.contains("drawer"))
            }
            if (menu != null) { click(menu); menuTries++ }
        }
        again()
    }

    private fun sendMessage(input: AccessibilityNodeInfo) {
        val text = Prefs.message(this)
        val composer = Rect()
        input.getBoundsInScreen(composer)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        handler.postDelayed({
            // Confirm the text really landed before pressing Send, otherwise a silent typing
            // failure would be reported as a successful send.
            val typed = rootInActiveWindow
                ?.let { r -> findNode(r) { isTextInput(it) } }
                ?.text?.toString()?.trim()
            if (typed.isNullOrEmpty()) finish("Couldn't type " + quoted(text) + " into Claude's message box")
            else pressSend(text, composer, 0)
        }, 900)
    }

    /**
     * Presses Send, and proves it happened by watching the composer.
     *
     * Claude's composer is drawn by a toolkit that often exposes the button with no label at all,
     * so four strategies are tried in turn until the text leaves the box: the Send node, a real
     * finger tap on it, a tap on the rightmost small control in the composer row, and finally the
     * keyboard's Enter action.
     */
    private fun pressSend(text: String, composer: Rect, attempt: Int) {
        val root = rootInActiveWindow
        if (root == null) { finish("Typed " + quoted(text) + " but Claude went away"); return }
        if (composerCleared(root, text)) { sent(text); return }
        if (attempt > 3) {
            finish("Typed " + quoted(text) + " but Send didn't respond. Screen: " + screenDump(root))
            return
        }
        val button = findSend(root, composer)
        val acted = when (attempt) {
            0 -> button != null && click(button)
            1 -> button != null && tap(button)
            2 -> tapAt(composerSendX(composer), composerSendY(composer))
            else -> enterKey()
        }
        handler.postDelayed({ pressSend(text, composer, attempt + 1) }, if (acted) 900 else 250)
    }

    private fun sent(text: String) {
        finish("Sent " + quoted(text) + " at " +
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()))
    }

    /** True once our text has left the composer - either the box is empty or it disappeared. */
    private fun composerCleared(root: AccessibilityNodeInfo, text: String): Boolean {
        val input = findNode(root) { isTextInput(it) }
        if (input == null) return true
        return (input.text?.toString() ?: "").trim() != text.trim()
    }

    /**
     * The Send control. Prefers a node that names itself, then any small control on the right of
     * the composer row (that is where Send always sits), which survives unlabelled buttons.
     */
    private fun findSend(root: AccessibilityNodeInfo, composer: Rect): AccessibilityNodeInfo? {
        val all = mutableListOf<AccessibilityNodeInfo>()
        flatten(root, all)
        val band = composerBand(composer)
        val named = all.firstOrNull { n ->
            if (!n.isVisibleToUser || !inBand(n, band)) return@firstOrNull false
            val l = label(n).lowercase().trim()
            val id = n.viewIdResourceName?.lowercase() ?: ""
            val sendish = l == "send" || l == "send message" || l == "submit" || l == "send prompt" ||
                l == "send message button" || (l.startsWith("send") && l.length <= 24 && !l.contains("feedback"))
            sendish || id.contains("send")
        }
        if (named != null) return named
        val (w, _) = Screen.size(this)
        return all.filter { n ->
            if (!n.isVisibleToUser || !inBand(n, band)) return@filter false
            val b = Rect(); n.getBoundsInScreen(b)
            b.width() > 0 && b.width() < w * 0.3f && b.centerX() > composer.centerX()
        }.maxByOrNull { val b = Rect(); it.getBoundsInScreen(b); b.centerX() }
    }

    /** Vertical strip around the composer, so buttons elsewhere on screen are never tapped. */
    private fun composerBand(composer: Rect) =
        (composer.top - composer.height())..(composer.bottom + composer.height())

    private fun inBand(n: AccessibilityNodeInfo, band: IntRange): Boolean {
        val b = Rect(); n.getBoundsInScreen(b)
        return b.centerY() in band
    }

    private fun composerSendX(composer: Rect): Float {
        val (w, _) = Screen.size(this)
        val x = if (composer.width() > 0) composer.right - composer.height() * 0.1f else w * 0.9f
        return x.coerceIn(w * 0.55f, w * 0.97f)
    }

    private fun composerSendY(composer: Rect): Float {
        val (_, h) = Screen.size(this)
        val y = if (composer.height() > 0) composer.centerY().toFloat() else h * 0.95f
        return y.coerceIn(h * 0.2f, h * 0.99f)
    }

    /** A finger tap on a real screen coordinate - what a hand-made button needs. */
    private fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y + 1f)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(g, null, null)
    }

    private fun tap(n: AccessibilityNodeInfo): Boolean {
        val b = Rect(); n.getBoundsInScreen(b)
        return b.width() > 0 && tapAt(b.centerX().toFloat(), b.centerY().toFloat())
    }

    /** Last resort: the Enter key of the keyboard, which Claude treats as Send. */
    private fun enterKey(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false
        val input = rootInActiveWindow?.let { r -> findNode(r) { isTextInput(it) } } ?: return false
        return input.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    private fun quoted(t: String): String {
        val short = if (t.length > 40) t.take(37) + "…" else t
        return "\"" + short + "\""
    }

    private fun noChat() {
        Prefs.setEnabled(this, false)
        Scheduler.cancel(this)
        finish("No chat to continue. Auto-continue turned OFF. Screen: " + screenDump(rootInActiveWindow))
        Notify.post(this, 12, "Claude Wake turned off", "No chat found to continue.")
    }

    private fun finish(msg: String) {
        running = false
        Prefs.setStatus(this, if (runNote.isEmpty()) msg else "$runNote. $msg")
        runNote = ""
        // The run is over: if no reset time is known now, the hourly pings carry on (and if one
        // was just learned, they stop).
        Scheduler.ensure(this)
    }

    // ---------- Optional: enter the user's PIN on the lock screen (opt-in) ----------
    private var unlocking = false

    /** Enters the PIN at most ONCE per call, to avoid triggering Android's wrong-PIN lockout. */
    fun unlockWithPin(pin: String, onResult: (Boolean) -> Unit) {
        if (unlocking) return
        unlocking = true
        val km = getSystemService(KeyguardManager::class.java)
        var tries = 0
        var verify = 0
        var pinEntered = false
        var looked = false
        lateinit var step: Runnable
        fun end(ok: Boolean) {
            unlocking = false
            if (!ok && pinEntered) {
                // PIN was typed but the phone is still locked: stop to avoid lockout.
                Prefs.setUnlockMode(this, Prefs.NONE)
                Prefs.setStatus(this, "PIN entry did not unlock. Auto-unlock turned OFF to avoid lockout. Re-enable it after checking your PIN.")
                Notify.post(this, 13, "Auto-unlock turned off", "PIN entry failed. Check the PIN and re-enable.")
            } else if (!ok) Prefs.setStatus(this, "Couldn't find the lock-screen keypad.")
            onResult(ok)
        }
        step = Runnable {
            if (!km.isKeyguardLocked) { end(true); return@Runnable }
            if (pinEntered) {
                if (++verify > 6) end(false) else handler.postDelayed(step, 700)
                return@Runnable
            }
            if (++tries > 25) { end(false); return@Runnable }
            val root = rootInActiveWindow
            val keypadShown = root?.let { r -> findNode(r) { label(it).trim() == "5" } } != null
            if (!keypadShown) { swipeUp(); handler.postDelayed(step, 1400 + jitter()); return@Runnable }
            if (!looked) {
                // The keypad just appeared: pause a beat before the first tap, like a person.
                looked = true
                handler.postDelayed(step, 800 + jitter())
                return@Runnable
            }
            pinEntered = true
            enterDigits(pin, 0) {
                handler.postDelayed({ pressEnter(); handler.postDelayed(step, 1000) }, 450 + jitter(200))
            }
        }
        handler.postDelayed(step, 2000 + jitter())
    }

    private fun enterDigits(pin: String, i: Int, done: () -> Unit) {
        if (i >= pin.length) { done(); return }
        val d = pin[i].toString()
        val node = rootInActiveWindow?.let { r -> findNode(r) { label(it).trim() == d } }
        if (node == null) { done(); return }
        click(node)
        handler.postDelayed({ enterDigits(pin, i + 1, done) }, 260 + jitter(190))
    }

    private fun pressEnter() {
        val root = rootInActiveWindow ?: return
        findNode(root) {
            val l = label(it).trim().lowercase()
            l == "enter" || l == "ok" || l == "done"
        }?.let { click(it) }
    }

    private fun swipeUp() {
        val m = resources.displayMetrics
        val path = Path().apply {
            moveTo(m.widthPixels / 2f, m.heightPixels * 0.85f)
            lineTo(m.widthPixels / 2f, m.heightPixels * 0.25f)
        }
        dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build(),
            null, null
        )
    }

    /** A little randomness so every pause isn't the same, like a person. */
    private fun jitter(maxMs: Int = 250) = (0..maxMs).random().toLong()

    // ---------- Optional: replay the user's recorded lock-screen swipe (opt-in) ----------
    private var unlockingPattern = false

    /**
     * Replays the swipe the user recorded on their own lock screen, point for point.
     *
     * Nothing about the grid is estimated: the path is the exact set of screen coordinates the
     * finger went through, injected at the speed it was drawn. If the phone shows its pattern view
     * and it now sits somewhere else than when recording, the path is shifted/scaled to follow it.
     */
    fun unlockWithPattern(stroke: Stroke, onResult: (Boolean) -> Unit) {
        if (unlocking || unlockingPattern) return
        unlockingPattern = true
        val km = getSystemService(KeyguardManager::class.java)
        var stage = 0 // 0 = reveal keyguard, 1 = draw, 2 = verify
        var checks = 0
        var revealWaits = 0
        var sawDots = false
        lateinit var step: Runnable

        fun end(ok: Boolean, drawn: Boolean) {
            unlockingPattern = false
            Prefs.logWake(
                this,
                if (ok) "swipe replay done: phone is unlocked"
                else if (drawn) "swipe was drawn but the phone stayed locked"
                else "couldn't draw the swipe"
            )
            if (!ok && drawn) {
                Prefs.setUnlockMode(this, Prefs.NONE)
                Prefs.setStatus(
                    this,
                    "The recorded pattern didn't unlock the phone. Auto-unlock turned OFF to avoid lockout. " +
                        "Record it again, then re-enable auto-unlock."
                )
                Notify.post(this, 14, "Auto-unlock turned off", "Pattern replay failed. Record it again.")
            } else if (!ok) {
                Prefs.setStatus(this, "Couldn't reach the lock-screen pattern. Unlock the phone manually.")
            }
            onResult(ok)
        }

        step = Runnable {
            if (!km.isKeyguardLocked) { end(true, stage > 1); return@Runnable }
            when (stage) {
                0 -> {
                    // `requestDismissKeyguard` (WakeActivity) normally raises the bouncer. If its
                    // dots are not readable yet, swipe up once and give the animation time.
                    if (patternBounds() != null) {
                        Prefs.logWake(this, "found the pattern dots on screen")
                        sawDots = true
                        stage = 1
                        // Look at the grid for a second before touching it.
                        handler.postDelayed(step, 1000 + jitter())
                    } else if (revealWaits < 5) {
                        if (revealWaits == 0) swipeUpEdge()
                        revealWaits++
                        handler.postDelayed(step, 700)
                    } else {
                        // This phone doesn't expose its pattern view. The recording doesn't need
                        // it, so draw after letting the bouncer finish animating.
                        Prefs.logWake(this, "can't see the pattern dots (the phone hides them), drawing anyway")
                        stage = 1
                        handler.postDelayed(step, 1200 + jitter())
                    }
                }
                1 -> {
                    val (w, h) = Screen.size(this)
                    val live = patternBounds()
                    if (live != null) sawDots = true
                    val remap = live?.let { stroke.remapTo(squareOf(it), w, h) }
                    Prefs.setStatus(this, "Replaying your recorded pattern…")
                    Prefs.logWake(this, "drawing your swipe" + if (remap != null) " (shifted to follow the grid)" else "")
                    stage = 2
                    dispatchPath(stroke.toPath(w, h, remap), stroke.durationMs) { delivered ->
                        // A gesture the platform refused to inject is not an unlock attempt, so
                        // do not count it as one (and do not turn auto-unlock off for it).
                        Prefs.logWake(this, if (delivered) "swipe delivered to the phone" else "the phone refused the swipe")
                        if (!delivered) end(false, false) else handler.postDelayed(step, 1600)
                    }
                }
                else -> {
                    if (++checks > 8) {
                        // A stroke was actually injected while the keyguard was locked, so treat
                        // it as the one permitted attempt even if the pattern view was hidden.
                        end(false, true)
                    } else {
                        handler.postDelayed(step, 700)
                    }
                }
            }
        }
        handler.postDelayed(step, 1500 + jitter())
    }

    /** The square the 3x3 dots occupy inside a pattern view's bounds. */
    private fun squareOf(b: Rect): RectF {
        val side = min(b.width(), b.height()).toFloat()
        val left = b.left + (b.width() - side) / 2f
        val top = b.top + (b.height() - side) / 2f
        return RectF(left, top, left + side, top + side)
    }

    // ---------- Record the user's swipe on the real lock screen ----------

    private val recorder by lazy {
        LockRecorder(this) { patternBounds()?.let { squareOf(it) } }
    }

    /** Arms the lock-screen recorder (see [LockRecorder]). */
    fun startRecording() = recorder.arm()

    fun stopRecording() { if (recorder.isArmed) recorder.disarm("Recording cancelled.") }

    internal fun patternBounds(): Rect? {
        val (sw, sh) = Screen.size(this)
        val roots = (windows.mapNotNull { it.root } + rootInActiveWindow).filterNotNull()
        for (r in roots) {
            val all = mutableListOf<AccessibilityNodeInfo>()
            flatten(r, all)
            for (n in all) {
                val id = n.viewIdResourceName?.lowercase() ?: ""
                val cls = n.className?.toString() ?: ""
                val looksLikePattern = id.contains("lockpattern") || id.contains("patternview") ||
                    cls.contains("LockPatternView") || cls.contains("PatternView")
                if (!looksLikePattern || !n.isVisibleToUser) continue
                val b = Rect()
                n.getBoundsInScreen(b)
                if (b.width() <= 0 || b.height() <= 0) continue
                val ratio = b.width().toFloat() / b.height().toFloat()
                // Guard against unrelated "pattern" nodes: must be a large, roughly square view.
                if (ratio in 0.7f..1.4f && b.width() > sw * 0.35f && b.top > sh * 0.15f) return b
            }
        }
        return null
    }

    /** Injects one stroke along [path]; [done] gets true once the platform completed it. */
    private fun dispatchPath(path: Path, recordedMs: Long, done: (Boolean) -> Unit) {
        val duration = recordedMs.coerceIn(450L, 3500L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
        var reported = false
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                if (!reported) { reported = true; done(true) }
            }
            override fun onCancelled(g: GestureDescription?) {
                if (!reported) { reported = true; done(false) }
            }
        }
        val sent = dispatchGesture(gesture, callback, handler)
        if (!sent && !reported) { reported = true; done(false) }
    }

    /** Swipe up along the edge so the stroke never crosses the pattern dots (which would count as an attempt). */
    private fun swipeUpEdge() {
        val (w, h) = Screen.size(this)
        val x = w * 0.06f
        val path = Path().apply {
            moveTo(x, h * 0.88f)
            lineTo(x, h * 0.30f)
        }
        dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 280)).build(),
            null, null
        )
    }

    // ---------- helpers ----------
    /**
     * A node's readable name. Buttons keep their label in the content description while their
     * text is an empty string, so text alone is not enough - that is exactly why "Send" used to
     * look like an unlabelled button.
     */
    private fun label(n: AccessibilityNodeInfo): String {
        val t = n.text?.toString()?.trim()
        if (!t.isNullOrEmpty()) return t
        return n.contentDescription?.toString()?.trim() ?: ""
    }

    private fun flatten(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (n == null) return
        out.add(n)
        for (i in 0 until n.childCount) flatten(n.getChild(i), out)
    }

    private fun findNode(root: AccessibilityNodeInfo, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val all = mutableListOf<AccessibilityNodeInfo>(); flatten(root, all)
        return all.firstOrNull(pred)
    }

    private fun collectText(root: AccessibilityNodeInfo): String {
        val all = mutableListOf<AccessibilityNodeInfo>(); flatten(root, all)
        return all.joinToString(" ") { label(it) }
    }

    private fun firstChatAfter(root: AccessibilityNodeInfo, header: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val all = mutableListOf<AccessibilityNodeInfo>(); flatten(root, all)
        val idx = all.indexOfFirst { it == header }
        if (idx < 0) return null
        for (i in idx + 1 until all.size) {
            val t = label(all[i]).trim()
            val lower = t.lowercase()
            if (t.isEmpty() || SKIP_LABELS.any { lower.startsWith(it) } || isNavLabel(lower)) continue
            if (lower in clickedRows) continue
            var p: AccessibilityNodeInfo? = all[i]
            while (p != null && !p.isClickable) p = p.parent
            if (p != null) { clickedRows.add(lower); return p }
        }
        return null
    }

    private fun isNavLabel(lower: String) = lower in NAV_LABELS ||
        lower.startsWith("new ") || lower.startsWith("create ") || lower.startsWith("add ") ||
        lower.startsWith("see all") || lower.startsWith("show all")

    /** A visible text box: either flagged editable or one that accepts ACTION_SET_TEXT. */
    private fun isTextInput(n: AccessibilityNodeInfo) = n.isVisibleToUser &&
        (n.isEditable || n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT })

    /** Short list of the labels on screen, shown in the status line when a run fails. */
    private fun screenDump(root: AccessibilityNodeInfo?): String {
        if (root == null) return "(no window)"
        val all = mutableListOf<AccessibilityNodeInfo>(); flatten(root, all)
        return all.map { label(it).trim() }.filter { it.isNotEmpty() }.distinct().take(25)
            .joinToString(" | ") { if (it.length > 30) it.take(30) + "…" else it }
    }

    private fun clickableAncestor(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var p: AccessibilityNodeInfo? = n
        while (p != null && !p.isClickable) p = p.parent
        return p
    }

    private fun click(n: AccessibilityNodeInfo): Boolean =
        clickableAncestor(n)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false

    /** First row that looks like a conversation, used inside a project where there is no header. */
    private fun firstChatRow(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val target = Prefs.project(this)
        val all = mutableListOf<AccessibilityNodeInfo>()
        flatten(root, all)
        for (n in all) {
            val t = label(n).trim()
            if (t.isEmpty() || t.length > 80) continue
            if (target.isNotEmpty() && t.equals(target, true)) continue
            val lower = t.lowercase()
            if (lower in SKIP_LABELS || isNavLabel(lower)) continue
            if (lower in clickedRows) continue
            val p = clickableAncestor(n) ?: continue
            clickedRows.add(lower)
            return p
        }
        return null
    }
}
