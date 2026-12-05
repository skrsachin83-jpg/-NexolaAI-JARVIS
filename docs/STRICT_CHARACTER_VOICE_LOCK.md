# NexolaAI — Strict Voice & Character Lock Specification

Status: REQUIRED / STRICT
Scope: Android app + Cloudflare Worker TTS pipeline
Applies to the five named speaking personas: JARVIS, ULTRON, FRIDAY, NEXULA and RIYA. The optional DEVICE utility avatar explicitly uses the NEXULA core voice; it is not a sixth persona and must never silently fall back to JARVIS.

These rules are compatibility constraints. Implementations must preserve existing NexolaAI chat, wake-word, microphone permission, background-service, conversation, memory, phone-control and navigation behavior. Do not remove or silently change unrelated features to implement this specification.

## 1. Immutable persona-to-voice mapping
- JARVIS always uses the JARVIS voice profile and its fixed provider voice ID.
- ULTRON always uses the ULTRON voice profile and its fixed provider voice ID.
- FRIDAY always uses the FRIDAY voice profile and its fixed provider voice ID.
- NEXULA always uses the NEXULA voice profile and its fixed provider voice ID.
- RIYA always uses the RIYA voice profile and its fixed provider voice ID.
- The mapping is explicit, stable across app restarts, and may only be changed by an owner-authorized code/configuration update.
- A response's language may change; its persona voice identity must not.

## 2. Explicit voice-engine modes
- Default mode is `Auto`: request the selected persona's saved Voice Studio voice first, then use Free device TTS only if that request fails, times out, reaches quota, or is unavailable.
- `Voice Studio Only` is fail-closed: never initialize or play device TTS after a Voice Studio error.
- `Free TTS Only` bypasses the cloud route and uses the same persona's locally matched voice.
- A fallback must retain the same persona. Never substitute another avatar's voice or identity.
- Unknown persona IDs must still be rejected by the Worker.

## 3. One persona per utterance
- The persona selected for the spoken response is the single source of truth for both the TTS request and the visible avatar.
- Explicit persona overrides must update the visual avatar before playback.
- Never mix voice identity, personality, avatar artwork, or metadata between personas.

## 4. Background appearance lock
- When a persona speaks while the app is backgrounded, show that same persona's Arc Reactor/HUD overlay.
- The overlay must read the active persona from the shared avatar state; it must not show a stale or previously selected persona.
- The overlay must use that persona's assigned color and remain synchronized with the speaking lifecycle.
- Existing user-granted overlay permissions remain required; do not bypass Android permissions.

## 5. Permanent character color lock
- JARVIS: electric cyan.
- ULTRON: distinct red.
- FRIDAY: bright ice-cyan.
- NEXULA: royal/electric blue.
- RIYA: soft rose-pink.
- Color is sourced from the avatar definition and used consistently by the orb, glow, HUD rings, labels and background overlay. Do not borrow another persona's color.

## 6. Automatic character exit
- When speech playback completes, begin hiding the character immediately.
- The background overlay must begin its exit within 1.2 seconds and finish its fade promptly; it must not remain parked on screen.
- In continuous voice sessions, the character stays hidden while waiting for the next user utterance and reappears when the next persona response actually starts.
- A new speaking event cancels any pending exit for the previous event.

## 7. Stable profile/cache behavior
- Cache entries must be namespaced by persona and voice-profile version so old or mismatched audio cannot be reused.
- A cache miss must request the same locked Worker profile; it must not trigger local/default speech.
- Language selection, app restart, foreground/background transitions and repeated utterances must not alter the persona mapping.

## 8. Regression and non-destructive change lock
- Keep existing NexolaAI functionality, wake-word OFF-by-default behavior, explicit microphone controls, foreground microphone notification and permission boundaries intact.
- Do not merge or deploy code automatically as part of a code change.
- Validate Android compilation/tests and inspect the Worker status/route behavior before declaring the lock fully verified.
- If a requirement cannot be satisfied, report the limitation instead of claiming success.

## Acceptance checks
1. Trigger each of the five personas repeatedly and verify the same fixed provider voice is requested every time.
2. Force a Worker/TTS failure and verify that no alternate/local voice plays.
3. Trigger each persona while the app is backgrounded and verify its own avatar and color appear.
4. Verify ULTRON is red, FRIDAY ice-cyan, JARVIS cyan, NEXULA blue and RIYA rose-pink.
5. Verify the character exits within the specified interval after each completed response, including during a continuous listening session.
6. Restart the app and verify the persona-to-voice mapping remains unchanged.
7. Run the Android CI build/tests and test on a real Android device; CI alone does not verify the actual sound.


## 9. Voice Studio is the sole voice source

When the selected mode uses Voice Studio (Auto or Voice Studio Only), the Cloudflare Worker’s saved per-avatar Voice Studio assignment is the cloud source of voice identity. The Android app must send the selected avatar's lowercase key to `POST /tts-human/{avatar}`; the Worker must resolve that avatar's saved Voice Studio voice ID and reject missing or mismatched assignments. Free TTS is a separate, explicitly selected or Auto-authorized device engine and must keep the same avatar's gender preference, language preference, pitch and rate.

- JARVIS uses only the Voice Studio voice ID saved for JARVIS.
- ULTRON uses only the Voice Studio voice ID saved for ULTRON.
- FRIDAY uses only the Voice Studio voice ID saved for FRIDAY.
- NEXULA uses only the Voice Studio voice ID saved for NEXULA.
- RIYA uses only the Voice Studio voice ID saved for RIYA.
- DEVICE uses the NEXULA assignment; it is not a separate voice profile.

Do not hardcode, display, request, or silently substitute legacy stock/prebuilt voice names or IDs in Android or Worker runtime code. The Android Voice Studio preview buttons must call the same locked per-avatar Worker route used for normal speech. Preview must not bypass Strict Voice Lock.

Voice identity and speaking style are separate. Keep each avatar's existing persona prompt, manner, and conversational behavior unchanged. Voice provider errors must be surfaced; never replace them with another avatar's voice or Android device TTS.

The voice-training dataset intentionally retains four recording groups: wake-positive, non-wake-negative, owner-positive and other-speaker-negative. These are four dataset classes, not four avatar voices.

## 10. Free TTS identity lock and zero-haptics policy
- Free TTS is allowed only in `Auto` after a Voice Studio failure or when `Free TTS Only` is explicitly selected. `Voice Studio Only` must remain silent and report an error if cloud speech fails.
- Free TTS must use an offline-capable Android `TextToSpeech.Voice`; do not select a network-required voice or silently use the engine default.
- Match the same avatar's preferred gender hints and the response language where the device exposes usable metadata. Android's `TextToSpeech.Voice` has no standard gender property, so do not claim reliable gender detection; when metadata is absent, rank by locale and preserve character distinction with pitch/rate.
- Never use another avatar's saved voice profile. DEVICE maps to NEXULA.
- Per-avatar Free TTS defaults: NEXULA female, rate 1.00/pitch 1.12; RIYA female, 0.98/1.22; JARVIS male, 0.92/0.88; FRIDAY female, 1.12/1.15; ULTRON male, 0.85/0.72.
- NexolaAI must produce zero app-triggered vibration or haptic feedback: no `VIBRATE` permission, `Vibrator`/`VibratorManager`, `VibrationEffect`, `performHapticFeedback`, Compose haptic feedback, or vibration-enabled notifications. Disable haptic feedback on the app root/decor views.
- Existing user-controlled microphone, wake-word and foreground-service behavior must remain intact. System/recognizer cue sounds must remain suppressed where Android permits, without muting persona audio or changing system volume permanently.

### Additional acceptance checks
8. Verify Auto tries Voice Studio first, then speaks with the same avatar's Free TTS after quota, timeout, network or provider failure.
9. Verify Voice Studio Only never falls back and Free TTS Only makes no cloud TTS request.
10. Verify each avatar's Free TTS profile keeps its own gender preference, language preference, pitch and rate; verify no cross-avatar voice is used.
11. Verify app taps, wake detection, alerts and error paths trigger no app-generated vibration or haptic feedback.
