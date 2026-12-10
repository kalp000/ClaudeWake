# Privacy Policy

**Claude Wake** (app ID `com.notanthropic.claudewake`)
Last updated: 10 December 2026

## The short version

Claude Wake does not collect, send, sell or share any data about you. The app has no internet permission, no account, no analytics, no advertising and no crash reporting. Everything it stores stays on your phone.

## What the app stores on your phone

| Data | Why | How it's kept |
|---|---|---|
| Your saved message (e.g. "continue") and chosen project/chat name | To send it when your limit resets | Private app storage |
| The time your Claude limit resets, the next planned wake-up | To set alarms | Private app storage |
| Your lock-screen PIN, if you choose PIN unlock | To type it in when waking the phone | Encrypted with a non-exportable key in the Android Keystore |
| Your recorded unlock swipe (screen coordinates and timing), if you choose Pattern unlock | To replay it when waking the phone | Encrypted with the same kind of Keystore key |
| A short log of the last wake-up (about 16 lines: times and steps such as "unlock requested") | So you can see where a wake-up went wrong | Private app storage. Never contains your PIN or swipe |
| Your appearance and behaviour settings | To remember your choices | Private app storage |

Android backup is turned off for the app, so this data is not copied to cloud backups. Uninstalling the app deletes it. You can also delete the PIN or swipe at any time from the unlock section of the app.

## What the Accessibility service can see

To work, Claude Wake uses Android's Accessibility service. It is set up to listen only to three apps: the Claude app (`com.anthropic.claude`), the system lock screen / system UI, and Android Settings. It reads on-screen text in those apps to:

- find the chat, the message box, the send button and the usage-limit message (to read the reset time);
- find the lock-screen keypad or pattern grid so it can unlock the phone.

It performs taps, typing and one swipe gesture for you. What it reads is used in the moment, on the phone. It is not stored (apart from the reset time it extracts), not transmitted, and not shared.

While you record your unlock swipe, the app shows a transparent layer over the lock screen and records only the touch path you draw on it. Nothing else is recorded.

## Network, third parties and children

- The app makes no network requests and contains no third-party code that does.
- The messages you send go through the Claude app itself, which is a separate product governed by Anthropic's own terms and privacy policy. Claude Wake has no access to your conversations beyond what is visible on screen while it runs.
- The app is not directed at children.

## Your choices

You can switch off Auto-continue, remove your PIN or swipe, turn off the Accessibility service in Android settings, or uninstall the app, at any time.

## Changes and contact

If this policy changes, the date above will change with it. Questions can be raised as an issue on the project's repository page.

