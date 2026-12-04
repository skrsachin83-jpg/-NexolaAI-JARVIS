# NexolaAI Android Behavior Rules

Status: REQUIRED CONTRACT
Scope: Android app only. These rules do not authorize changes to Cloudflare Worker code, secrets, Voice Studio cloud rows, or app bindings.

## A. Single source of truth
1. `OrbStateHolder` is the sole runtime state authority: `IDLE`, `LISTENING`, `THINKING`, `SPEAKING`. Orb, overlay, HUD, and lock-screen renderers must read this state; no view may maintain an independent visible/idle state.
2. `IDLE` means no orb/HUD artwork is drawn and no animation loop is scheduled on Home, overlay, or lock screen. The former low-intensity rotating idle Arc is prohibited. Stop renderers while hidden.

## B. Appearance whitelist
3. The character may appear only after: (a) the on-device wake model detects the exact wake word `Nexula`; (b) the user presses the in-app mic/Live Voice control; (c) the user says or types a character name during an active session; or (d) shake-to-wake, only when explicitly enabled. Shake defaults OFF.
4. App launch, screen-on, unlock, charging, notifications, timers, proactive messages, and boot must not show or wake the character. Startup greeting is opt-in and defaults OFF.

## C. Character lock
5. The selected character ID is locked for the active session. Orb colour/style, label, personality prompt, and voice must all derive from that same ID. A different character is selected only by an explicit name command in the active session.
6. The bundled wake model recognizes only `Nexula`. From IDLE, only that wake word can start a wake session. Jarvis, Ultron, Friday, and Riya are character switches only after a session is active; do not simulate direct idle wake using continuous speech recognition. Riya is selected only when the name Riya is explicitly spoken/typed.
7. Per-character speech order is: that character's saved Voice Studio cloud voice, then that same character's saved offline Voice Studio voice, otherwise silence plus a visible text error. Never substitute another character's voice or the phone's default voice.

## D. Background and lock screen
8. Wake Word defaults OFF. When enabled by the user, `WakeWordService` runs as a microphone foreground service with its persistent notification and remains eligible to run after the app is swiped from recents.
9. Overlay windows require `SYSTEM_ALERT_WINDOW` and must use `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`. They must not intercept touches, take focus, or move the keyboard. If permission is absent, show a clear one-time prompt and keep the in-app orb as the fallback.
10. `VoiceLockActivity` (`showWhenLocked`) is the only character surface on the keyguard. While locked, sensitive phone actions are blocked. Phone actions always require explicit user confirmation.
11. Never auto-start the microphone service after reboot unless Wake Word was explicitly enabled. Otherwise display Wake Word OFF. Provide Samsung battery-optimization guidance in settings.

## E. Exit lifecycle
12. `ORB_HIDE_DELAY_MS = 2500L` is the single exit delay. When state becomes IDLE, remove the overlay view from `WindowManager` after this delay (do not leave an alpha-zero view attached). A new call before expiry cancels the pending removal.
13. Stop / चुप / बंद / cancel and the close control remove the character immediately.

## F. Interrupt and latency
14. If a new user command arrives while SPEAKING, stop current audio within approximately 300 ms, cancel the in-flight request, then process the new command using the same locked character. Wake acknowledgement should begin within approximately 1 second; no beep or listening tone.
15. The microphone is opened for user capture only in LISTENING. Wake detection remains on-device; no audio is sent off-device before the wake model detects Nexula.

## G. Verification
16. JVM tests cover: IDLE draws nothing; only whitelisted triggers activate; character lock; hide deadline and cancellation; speech interruption; and cloud/offline/silent voice ordering.
17. The PR must list changed files and a Samsung A71 manual test checklist. Do not claim physical-device testing unless it was actually performed.

## Implementation notes
- The in-app mic button and the exact on-device Nexula wake event are explicit session entry points.
- The Android app may send post-wake user audio for transcription only after the local wake detector has triggered.
- A locked-screen phone action is rejected before any device API is invoked; unlocked actions must present a confirmation UI.
- No changes to Worker routes, credentials, cloud Voice Studio rows, or bindings are part of this contract.
