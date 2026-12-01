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

## 2. Fail-closed voice lock
- Never use random, device-default, Android local, or another persona's voice as an automatic fallback.
- Never silently replace a missing/invalid persona with JARVIS or any other default.
- If the assigned voice provider or playback fails, stop that utterance, report a clear voice-lock error, and do not play a different voice.
- Unknown persona IDs must be rejected by the Worker.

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


## 9. Canonical Gemini voice profiles

The Cloudflare Worker `HUMAN_VOICES` map is the runtime source of truth. The Android Voice Training Studio must expose all five profiles in this order and must send the matching lowercase avatar key to `POST /tts-human`.

| Persona | Fixed Gemini voice | Required audible identity |
|---|---|---|
| JARVIS | `Charon` | Mature British gentleman; rich low-mid baritone, measured, precise, quietly authoritative; natural Hindi pronunciation when speaking Hindi. |
| ULTRON | `Algieba` | Dark commanding masculine baritone; dense low-mid resonance, restrained metallic edge and grit; controlled, never shouting or cartoonish. |
| FRIDAY | `Kore` | Bright, ringing feminine upper-mid voice; graceful, warm, poised and crisp; lively without becoming shrill. |
| NEXULA | `Sadaltager` | Warm, mature, reassuring mid-low assistant voice; natural Hindi/English, smooth conversational rhythm and restrained expression. |
| RIYA | `Aoede` | Adult Indian feminine voice; melodious, warm mid-high register; authentic Indian Hindi/Hinglish pronunciation and affectionate but mature delivery. |

Voice names are fixed provider selections, not guaranteed proof that the provider currently returns playable audio. Keep Strict Voice Lock fail-closed: provider errors must be surfaced, never replaced with a different persona or Android device TTS. A provider/model/voice availability check and real-device playback test are required before declaring audio verified.

The Studio has five persona preview buttons. The voice-training dataset itself intentionally retains four recording groups: wake-positive, non-wake-negative, owner-positive and other-speaker-negative. These are four dataset classes, not four avatar voices.


## 10. Absolute speech fallback ban and zero-haptics policy
- The only permitted spoken output is audio successfully generated by the currently selected persona locked Cloudflare/Gemini TTS profile and played through the locked audio playback path.
- Android `TextToSpeech`, device-default speech engines, offline/local TTS, accessibility speech used as an app fallback, browser speech synthesis, notification speech, and any other substitute voice are prohibited. No fallback voice may be initialized, queued, or played, including after a network/provider error, cache miss, timeout, app resume, or language change.
- If locked TTS audio is unavailable or fails, the utterance must remain silent and the app must show a clear error. Never play a system "tun-tun" cue or another synthetic voice to cover the failure.
- NexolaAI must produce zero app-triggered vibration or haptic feedback: no `VIBRATE` permission, `Vibrator`/`VibratorManager`, `VibrationEffect`, `performHapticFeedback`, Compose haptic feedback, or vibration-enabled notifications. Disable haptic feedback on the app root/decor views. Do not add vibration as a wake, tap, alert, error, or confirmation signal.
- Existing user-controlled microphone, wake-word and foreground-service behavior must remain intact. This policy does not change Android system-wide keyboard or accessibility haptics controlled by the operating system or other apps; the app must not request or trigger them.
- System/recognizer start-stop cue sounds must remain suppressed where Android permits, without muting the locked persona media stream or changing system volume permanently.

### Additional acceptance checks
8. Search the complete Android source and manifest for Android `TextToSpeech`, `VIBRATE`, vibrator APIs, haptic feedback APIs, and alternate speech engines; no executable app path may initialize or invoke them.
9. Force locked TTS failure and verify the app stays silent except for its visible error; no system/default speech fallback is allowed.
10. Verify app taps, wake detection, alerts and error paths trigger no app-generated vibration or haptic feedback.
