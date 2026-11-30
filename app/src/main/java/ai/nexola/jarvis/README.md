# Nexula JARVIS — Android Roadmap

This directory is the roadmap and future modular home for the Nexula JARVIS Android architecture. Existing working app classes remain in the current `ai.nexola` package until each module is migrated and tested.

## Five development phases

1. **Android Foundation** — app lifecycle, navigation, permissions, settings, persistence and reliability.
2. **Voice Intelligence** — speech recognition, text-to-speech, wake word, live conversation and foreground voice service.
3. **AI Brain** — provider routing, prompts/personality, conversation context, local memory, vision and web research.
4. **Android Control** — app discovery, user-approved device actions, intents, notifications and automation safeguards.
5. **Advanced JARVIS** — holographic interface, camera scan, charging desk, sensors, proactive assistance and integrated testing.

## Planned module folders

- `foundation/` — Phase 1
- `voice/` — Phase 2
- `brain/` — Phase 3
- `control/` — Phase 4
- `advanced/` — Phase 5

## Migration rule

Do not move or duplicate production classes into these folders until their dependencies, package declarations, manifest requirements and tests are checked. Migrate one coherent feature at a time, keep the current app buildable, and run JVM tests plus the debug APK build after each integration.

## Current implementation note

The existing app source is currently under `app/src/main/java/ai/nexola/`. This roadmap does not claim that every planned module has already been implemented or migrated.
