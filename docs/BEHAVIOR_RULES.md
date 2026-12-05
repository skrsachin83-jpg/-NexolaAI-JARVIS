# NexolaAI Android Behavior Rules

Status: REQUIRED CONTRACT
Scope: Android app only. These rules do not authorize changes to Cloudflare Worker code, secrets, Voice Studio cloud rows, or app bindings.

## A. Single source of truth
1. `OrbStateHolder` is the sole runtime state authority: `IDLE`, `LISTENING`, `THINKING`, `SPEAKING`. Orb, overlay, HUD, and lock-screen renderers must read this state; no view may maintain an independent visible/idle state.
2. `IDLE` means no orb/HUD artwork is drawn and no animation loop is scheduled on Home, overlay, or lock screen. The former low-intensity rotating idle Arc is prohibited. Stop renderers while hidden.

## B. Appearance whitelist
3. The character may appear only after: (a) an installed, validated on-device wake model detects its exact character name (`Nexula`, `Jarvis`, `Ultron`, `Friday`, or `Riya`); (b) the user presses the in-app mic/Live Voice control; (c) the user says or types a character name during an active session; or (d) shake-to-wake, only when explicitly enabled. Shake defaults OFF. A character without its matching installed model is not idle-wake-callable.
4. App launch, screen-on, unlock, charging, notifications, timers, proactive messages, and boot must not show or wake the character. Startup greeting is opt-in and defaults OFF.

## C. Character lock
5. The selected character ID is locked for the active session. Orb colour/style, label, personality prompt, and voice must all derive from that same ID. A different character is selected only by an explicit name command in the active session.
6. Idle wake detection is on-device only and uses one independent ONNX model per installed name. The original `wake.onnx` / `wake.json` remains the Nexula model; optional `wake_jarvis`, `wake_ultron`, `wake_friday`, and `wake_riya` model pairs arm only when both a valid JSON config and ONNX model asset are present. Missing models are shown as unarmed and must not crash the service. A name without its own installed model can switch characters only inside an active session; do not simulate idle name wake with continuous SpeechRecognizer. Riya is selected only by the Riya model or an explicit Riya name inside an active session.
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
15. The microphone is opened for user capture only in LISTENING. Wake detection remains on-device; no audio is sent off-device before one of the installed name models detects its exact wake name.

## G. Multi-name wake extension
16. Wake DSP (HPF, peak normalization, log-mel, CMN) is computed once per audio window and shared by all loaded name scorers. Each model retains its own threshold, consecutive-frame count, and refractory interval. When multiple models fire in one window, choose the highest `probability - threshold`; after any wake, enforce a 1.5 second global refractory while retaining the energy gate.
17. `CallEvent(avatarId, source)` is the common entry point for `WAKE_WORD`, `VOICE_NAME`, and `BUTTON`. One Avatar-parameterized path selects and acknowledges only that character.
18. Training exports are validation-gated. The ZIP contains 30 positive recordings per character, shared non-wake negatives, similar-sound/name hard negatives, and the existing owner/other groups. Export reports precision, recall, and estimated false triggers/hour; failed validation must not install or publish the model bundle.

## H. Verification
19. JVM tests cover: IDLE draws nothing; only whitelisted triggers activate; character lock; hide deadline and cancellation; speech interruption; and cloud/offline/silent voice ordering.
20. The PR must list changed files and a Samsung A71 manual test checklist. For every armed name, test idle wake with screen off, locked, and app swiped from recents; read 20 ordinary sentences containing Friday/Jarvis/day names and count false triggers. Do not claim physical-device testing unless it was actually performed.

## Implementation notes
- The in-app mic button and an exact match from an installed on-device character wake model are explicit session entry points.
- The Android app may send post-wake user audio for transcription only after the local wake detector has triggered.
- A locked-screen phone action is rejected before any device API is invoked; unlocked actions must present a confirmation UI.
- No changes to Worker routes, credentials, cloud Voice Studio rows, or bindings are part of this contract.

## I. Samsung Galaxy A71 manual acceptance checklist
- [ ] Enable Wake Word and confirm the persistent microphone notification remains visible.
- [ ] Confirm the armed-name list matches installed model/config pairs; remove one optional ONNX file and verify that only that name becomes unarmed without crashing the service.
- [ ] For each armed name (Nexula, Jarvis, Ultron, Friday, Riya), call it from IDLE with screen ON, screen OFF, keyguard locked, and app swiped away from recents.
- [ ] Verify exactly the called avatar appears, with its own label, orb appearance, personality and saved voice; no second character may appear.
- [ ] Verify the called character gives one short acknowledgement, returns to IDLE, and its overlay is detached after 2500 ms.
- [ ] Verify a new call during the 2500 ms hide window cancels the old removal and displays only the newly called character.
- [ ] Read 20 ordinary sentences containing “Friday”, “Jarvis”, weekday names and similar-sounding words. Count and record every false trigger from the local trigger log.
- [ ] Change each per-name sensitivity independently and verify the other names' thresholds remain unchanged.
- [ ] Verify local trigger entries contain only name, probability and timestamp; no audio recording is created by Wake Test.
- [ ] Verify the detector keeps listening after the app is swiped away while Wake Word remains ON; repeat with the phone locked and screen off.
- [ ] Run the dataset export and Colab pipeline; do not install any model unless precision, recall, false-triggers/hour and tensor shape [1,40,101] validation all pass.
- [ ] Confirm no audio is sent off-device before local wake detection.

Device validation status: not performed as part of repository CI. Record actual A71 results before release.


## J. Explicit call entry points and resilience
21. Call Readiness is a live checklist. Fix actions may open system settings or request a runtime permission, but must never enable Wake Word or display a character automatically.
22. Wake Word recovery may retry only while the persisted user Wake Word toggle is ON. If Android rejects a microphone foreground-service restart, post a tap-to-resume notification. Boot, process creation and screen-on never enable Wake Word.
23. Microphone contention pauses detector capture and exposes a "Mic busy" notification state. Retry only after a delay and only while Wake Word remains ON. Do not fight an active phone call, camera recording, SpeechRecognizer or TTS session.
24. Orb overlays use TYPE_APPLICATION_OVERLAY with NOT_TOUCHABLE and NOT_FOCUSABLE. An addView failure is logged locally and falls back to the full-screen VoiceLockActivity notification path; fallback is reachable only after a valid call event.
25. Tile, notification action and selected digital-assistant gesture are explicit user actions. They use the shared CallEvent flow with source TILE, NOTIFICATION and ASSISTANT. Assistant registration is user-selected in Android settings; passive registration never launches a character.
26. All external call entry points require a deliberate character selection and must not start a listening session or show a character until selection.

## K. Samsung Galaxy A71 manual acceptance checklist — call from anywhere
- [ ] Home screen: test each installed wake name and each explicit Tile/Notification/Assistant entry point; only the selected character appears.
- [ ] YouTube open: invoke wake name and explicit entry points; media remains touchable.
- [ ] WhatsApp open: invoke wake name and explicit entry points; no automatic display.
- [ ] Lock screen: verify VoiceLockActivity only; sensitive phone actions remain blocked until unlock/confirmation.
- [ ] Screen off: wake works only when Wake Word was previously enabled; no startup greeting.
- [ ] App swiped away: service persists only when toggle ON; if Android stops it, recovery notification is shown.
- [ ] During phone call: mic busy is reported, capture is released, and listening resumes after the call.
- [ ] While recording video: camera retains mic; detector does not steal it and resumes after recording.
- [ ] After reboot with Wake Word OFF: remains OFF. With ON: obey Android background FGS restrictions and show tap-to-resume if denied.
- [ ] Deny each permission, use its Fix action, return, and confirm live checklist status.
- [ ] Revoke overlay permission / simulate addView failure; confirm local debug reason and full-screen fallback after explicit call.
- [ ] Select NexolaAI as system assistant, invoke side-key/assistant gesture, select a character, and verify source ASSISTANT.
- [ ] Confirm no character appears from launch, screen-on, unlock, passive notification, timer, reboot, or assistant registration.

Physical Samsung A71 validation: not performed by CI; complete this checklist on-device before release.


## L. YouTube, calendar and local memory voice commands
27. "YouTube pe <query> chalao / search karo / dikhao" opens the official YouTube app search intent. If the app cannot resolve the intent, open the official YouTube results URL in a browser. Do not use YouTube Data API, API keys, audio extraction or background-play workarounds.
28. Calendar read commands query only the on-device CalendarContract Instances provider. Request READ_CALENDAR only after explaining the read-only purpose; denial must produce a graceful response. Calendar read never writes or deletes events and never uses Google OAuth. Keep the existing add-event draft flow unchanged.
29. "bhool jao <fact>" removes one uniquely matched saved fact from the existing on-device SharedPreferences memory. If no fact or multiple facts match, explain or ask for a more precise match; do not clear all memories. "meri memory dikhao" lists the same local saved facts. Existing remember commands remain supported.
30. YouTube, calendar and memory answers use the currently called avatar's name/address and existing voice path. No avatar voice substitution is allowed.

## M. Gemini voice quota block and same-character offline fallback

37. Persist the Cloud voice blocked-until timestamp on-device. Only HTTP 429 responses with code `GEMINI_QUOTA` or `TTS_DAILY_CAP` start a 30-minute block. During the block, every avatar skips the cloud request and uses only its own saved Offline Avatar Voice Studio voice, including that profile's saved pitch and rate.
38. The first reply after the block expires is the single cloud probe. A successful cloud audio response clears the block; either quota code on HTTP 429 starts a fresh 30-minute block. Other errors do not authorize voice substitution: the existing same-avatar offline voice may be used, otherwise remain silent and show the visible error.
39. If the active character has no saved offline voice, show the existing rate-limited visible error and direct the user to Tools → Offline Voice Studio. Never auto-select, auto-save or auto-enable an offline voice. Never use another character's voice or the phone default. DEVICE continues to map to NEXULA.
40. Quick wake, switch and boot-line cache entries remain scoped by the saved voice ID, expire after 30 days, and prefetch every configured wake line. Worker daily quota counts only requests that have a saved voice and are admitted to Gemini, using the IST calendar day and `TTS_DAILY_LIMIT` (default 400).

## M. Samsung Galaxy A71 manual acceptance checklist — quota fallback
- [ ] On a test Worker deployment only, set `TTS_DAILY_LIMIT=1`; verify first Gemini TTS call is admitted and the next receives HTTP 429 with `TTS_DAILY_CAP`.
- [ ] Confirm each configured character switches immediately to its own saved offline voice while the 30-minute block is active.
- [ ] Confirm saved pitch and rate are applied independently for Jarvis, Ultron, Friday, Riya and Nexula.
- [ ] Confirm no other character's voice and no phone-default voice is ever heard.
- [ ] Confirm a character without a saved offline voice remains silent and displays the Tools → Offline Voice Studio setup instruction.
- [ ] Advance the test clock beyond 30 minutes; verify exactly one cloud probe occurs on the next reply.
- [ ] Confirm successful probe restores Cloud voice ON; quota 429 restarts the 30-minute block.
- [ ] Confirm cache files are voice-ID-specific and 30-day freshness is honored.
- [ ] Confirm every configured wake line, switch line and boot line is prefetched.
- [ ] Verify DEVICE speech uses NEXULA's cloud/offline profile.
- [ ] This is a manual checklist; CI cannot claim physical Samsung A71 testing.

## N. Samsung Galaxy A71 manual acceptance checklist — YouTube, Calendar and Memory
- [ ] Say "YouTube pe Arijit Singh songs chalao": installed official YouTube app opens its search results; no YouTube API key/network API request is made.
- [ ] Temporarily disable or uninstall YouTube: command opens the official YouTube search results URL in the browser.
- [ ] Try Hindi/Hinglish query phrases ending in "chalao", "search karo" and "dikhao"; verify the exact query is retained.
- [ ] Say "aaj meri meetings", "kal ka schedule" and "next event"; verify only matching device calendar instances are read in chronological order.
- [ ] Deny READ_CALENDAR: Nexula explains that schedule cannot be read and continues to work; grant it later and retry successfully.
- [ ] Verify the permission rationale is shown before Android's runtime permission dialog.
- [ ] Confirm no calendar event is created, edited or deleted by read commands; test the existing add-event draft flow separately and verify it still requires the user to press Save.
- [ ] Save two local facts, say "meri memory dikhao", then "bhool jao <one fact>"; verify only the uniquely matched fact is removed and the other remains.
- [ ] Try a broad ambiguous memory match; verify Nexula asks for a more precise fact rather than deleting multiple entries.
- [ ] Repeat local replies while each avatar is active and confirm the same character's reply text and saved voice are used.

Meeting Notes is implemented as a separate opt-in mode described below. It remains OFF unless the user explicitly starts a session.


## O. Optional Meeting Notes mode
31. Meeting Notes is OFF by default. It can be invoked by tapping Tools → Meeting Notes → Start a new recording or saying “start meeting notes”; either path opens the participant notice and recording starts only after the user explicitly confirms. It never starts from boot, wake-word detection, or app launch.
32. Before each recording session, tell the user to inform all participants and obtain any required consent. Do not start recording if the user cancels or denies microphone/notification permission.
33. While active, run a microphone foreground service and show a persistent notification with a Stop action. Stop immediately on user request; finish transcription of already captured chunks, then summarize.
34. Capture in short in-memory WAV chunks and send each chunk to the existing /stt route. Do not save raw audio files. Do not record when Meeting Notes mode is inactive.
35. Send the transcript to the existing Worker /chat endpoint with explicit instructions to return SUMMARY, DECISIONS and ACTION ITEMS. The Worker may retain the submitted transcript in the account chat history; disclose this before recording. Save the resulting summary locally on this device; each saved summary has its own Delete action.
36. Do not join or control Google Meet, Zoom or Teams. Do not add automatic recording, call recording, or background capture outside the explicit Meeting Notes session.

## P. Samsung Galaxy A71 manual acceptance checklist — Meeting Notes
- [ ] Fresh install / first launch: verify Meeting Notes is idle and microphone is not opened by the feature.
- [ ] Tools → Meeting Notes → Start: verify participant notice appears before Android microphone permission.
- [ ] Cancel the notice: verify no recording notification appears and no audio is captured.
- [ ] Accept notice and permissions: verify persistent "Nexula Meeting Notes" recording notification with Stop action appears.
- [ ] Record a short test meeting after informing participants; tap Stop from notification and verify final chunk is transcribed through /stt.
- [ ] Verify the Worker summary contains SUMMARY, DECISIONS and ACTION ITEMS sections.
- [ ] Open Tools → Meeting Notes → View saved summaries; verify summary remains after app restart.
- [ ] Delete one saved summary and verify only that summary is removed.
- [ ] While recording, force-close the Activity (not the service) and verify the foreground notification remains with Stop action.
- [ ] Stop recording and verify the previously enabled wake-word service resumes only if it was enabled before Meeting Notes.
- [ ] Confirm no raw audio file is written to shared storage or app files and no recording occurs after Stop.
- [ ] Verify no Meet/Zoom/Teams joining or integration occurs.

## Q. Groq routing test coverage limitation
The current Android branch and the existing Cloudflare Worker have no Groq provider route, Groq client, or Groq key configuration. The existing Worker routes are Claude, OpenAI, Gemini and Cloudflare AI. A meaningful missing-key / timeout / HTTP 429 Groq fallback test cannot be added without introducing a new Groq integration and changing Worker configuration/secrets. Do not add a disconnected fake policy test or silently introduce a new provider as part of this Android-only change.
