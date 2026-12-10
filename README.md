# Claude Wake

An Android app that waits for your Claude usage limit to reset, wakes and unlocks the phone, opens the Claude app and sends a saved message (default: "continue"), so you don't have to be awake or at your phone when the limit lifts.

**MADE ENTIRELY BY CLAUDE FOR CLAUDE ON FREE PLAN(SONNET ON HIGH) OVER MANY DAYS, A LOT ACTUALLY!**

> **Unofficial.** This is an independent hobby project. It is not made, endorsed or supported by Anthropic. It drives the Claude Android app (`com.anthropic.claude`) through Android's Accessibility service, so an app update can break it. Use it at your own risk, and read the security notes below before storing a PIN.

## What it does

- **Wakes at the reset time.** When it knows when your limit resets, it sets an alarm for that moment, wakes the screen, opens Claude and sends your message.
- **Finds the reset time itself.** While the reset time is unknown, it opens Claude every so often (default hourly) only to read the limit banner. It sends nothing on these checks. Once a time is learned, the timed checks stop.
- **Gets past the lock screen** (optional):
  - *PIN*: typed in through Accessibility.
  - *Pattern*: you swipe your pattern once on your real lock screen while the app records it, and it replays that exact path.
  - It tries once per wake-up. If that fails, auto-unlock switches itself off so you can't be locked out.
  - If the phone unlocks itself first (face or fingerprint), the PIN or swipe is skipped.
- **Picks the chat.** Continue in the most recent chat or a named project.
- **Built-in test.** "Run a test now" locks the phone, wakes it, unlocks it the way you chose, and reads the reset time without sending anything. A step-by-step log of the last wake-up is kept in Settings.

## Settings

Everything that isn't on the main screen lives in **Settings**:

- **Colours:** Notebook (default), Night, or Custom, with a full colour picker.
- **Type and shape:** heading and body fonts with live previews, text size, corner style, spacing.
- **Little touches:** note style, section dividers, squiggle, intro line.
- **Main screen:** show, hide and reorder each section.
- **Behaviour:** timed-check interval (or off), how long to wait for face/fingerprint unlock, Auto-continue on/off.
- **Extras:** launcher icon (dark, light, mono), setup checklist, wake-up log, reset to default.

## Permissions

| Permission | Why |
|---|---|
| Accessibility service | Reads Claude's screen, taps and types, draws the unlock swipe, reads the limit banner |
| Exact alarms | Wake at the right minute |
| Full-screen intent | Show over the lock screen from the background |
| Notifications | Tell you what happened |
| Wake lock / Disable keyguard | Turn the screen on and ask the system to dismiss the lock screen |
| Receive boot completed | Re-create alarms after a reboot |

The app has **no internet permission** and sends nothing off the phone.

## Security notes

- A stored PIN or recorded swipe **lowers your phone's security**: anyone holding the unlocked phone could use them, and any app with Accessibility access is powerful. Only enable auto-unlock if you accept that.
- The PIN and swipe are encrypted with a non-exportable key in the Android Keystore and stored only on the phone. Android backup is turned off for the app (`allowBackup="false"`), so they aren't copied to cloud backups.
- Auto-unlock runs at most once per wake-up and turns itself off on failure.

## Build

Requirements: Android Studio (recent), JDK 17, Android SDK 34. Min Android 9 (API 28), target 34.

1. Open the project folder in Android Studio and let Gradle sync. (If you want the command line, run `gradle wrapper` once to generate the wrapper files, then `./gradlew assembleDebug`.)
2. Run it on a device, or build an APK with `Build > Build APK(s)`.
3. Install, open the app and follow the **Setup checklist** in Settings: turn on the accessibility service, allow exact alarms, full-screen wake and notifications.
4. Optional: choose PIN or Pattern under "Getting past your lock screen", then press **Run a test now**.

Some phones (Xiaomi, Oppo, Vivo, Samsung and others) aggressively kill background apps. If wake-ups don't fire, set the app to "no restrictions" or "unrestricted" battery use and allow auto-start.

## Troubleshooting

- **Screen wakes and nothing happens, or a see-through screen stays up:** open Settings, read "Last wake-up, step by step", and keep the face/fingerprint wait at 1 s or more.
- **Test locks the screen and it never wakes:** check that "Full-screen wake" shows Allowed (Android 14 and up) and exact alarms are allowed.
- **It can't read the reset time:** Claude must show a limit message in a chat. If it doesn't, no time is learned and the checks continue.

## How it's built

Plain Kotlin on the Android framework, with no AndroidX or Material dependency and no XML layouts (the interface is built in code). Main pieces:

- `ClaudeAccessibilityService`: drives Claude and the lock screen
- `WakeActivity`: the translucent screen that wakes and unlocks the phone
- `Scheduler`, `ResetReceiver`, `BootReceiver`: alarms
- `LockRecorder`, `Stroke`, `SecretStore`: record and replay the pattern, and store secrets
- `Look`, `Ui`, `SettingsActivity`: theming and settings

## Legal

- **Licence:** MIT, see [LICENSE](LICENSE).
- **Privacy:** the app collects and sends nothing. See [PRIVACY.md](PRIVACY.md).
- **Terms and disclaimer:** see [TERMS.md](TERMS.md).

"Claude" and "Anthropic" are trademarks of Anthropic, PBC. This project is independent and not affiliated with or endorsed by Anthropic.
