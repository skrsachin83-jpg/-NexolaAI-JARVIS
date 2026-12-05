# NexolaAI integration merge plan

Status: Phase 0 integration plan. No PR has been merged by this work.

## Verified branch and PR graph

| PR | Base -> head | Current state | Integration role |
|---|---|---|---|
| #31 | `main` -> `release/sync-real-apk-mainbase` | Open, mergeable | Release baseline and real six-avatar app tree |
| #34 | `release/sync-real-apk-mainbase` -> `fix/strict-call-rules` | Open, mergeable | Required behavior contract and strict phone/voice safety |
| #35 | `fix/strict-call-rules` -> `feature/multi-name-wake` | Open, mergeable | Multi-name wake models and training pipeline |
| #36 | call-from-anywhere work | Closed as merged | Its resulting commit is the current `feature/multi-name-wake` tip (97c362e); already included in the integration base |
| #37 | `feature/call-from-anywhere` -> `feature/youtube-calendar-local-memory` | Open, mergeable | YouTube search, read-only calendar, local memory and opt-in Meeting Notes |

The verified ancestry is #31 -> #34 -> #35. The current #35 head is commit
`97c362e5b732d6b3f7582c0899cb3b68bd9e3f42`; its commit message records the
#36 call-from-anywhere integration. PR #37 uses a different branch history,
but its base tree SHA is exactly the same as the #35 integration-tip tree:
`faa00a4bb0fb0d8220c00d26132a264b9ac835d5`. Therefore the #37 final tree can
be applied on top of the #35/#36 tip without dropping either feature set.
The resulting one-parent integration commit is
`9853bc824493fe1e4ffd930a421e4095689f0c30`.

## Exact merge order

1. Keep #31 as the root release layer (main -> release/sync-real-apk-mainbase).
2. Layer #34 on #31 (strict behavior rules).
3. Layer #35 on #34 (multi-name wake). The #35 head already contains #36's
   call-from-anywhere work; do not apply #36 a second time.
4. Apply #37's final tree to that exact #35/#36 base on
   `integration/jarvis-v1`.
5. Review and merge only the final PR
   `integration/jarvis-v1 -> main`, after its required CI is green and the
   owner approves. Do not merge the stacked PRs separately while using this
   consolidated route.

## Superseded / already incorporated PRs

- PRs #15-#20: still OPEN, but their older stacked branches are superseded by
  the consolidated release baseline in #31. Do not merge or reintroduce their
  snapshots; leave them open for the owner to close if desired.
- PRs #29 and #30: CLOSED, not merged. Their Voice Studio / mood-tag work is
  represented in #31's release tree; do not stack them again.
- PR #36: already incorporated in the current #35 head; no second cherry-pick.
- PR #37: not superseded; its changes are included once in this integration
  branch.

## Conflict and risk assessment

- #31 — HIGH: large baseline replacement across MainActivity, voice, avatar,
  wake and Worker-source files. Keep the #31 release tree authoritative.
- #34 — HIGH: overlaps #31 in MainActivity, avatar, speech, wake and orb
  lifecycle. Its strict safety behavior is authoritative and covered by
  `docs/BEHAVIOR_RULES.md`.
- #35 — HIGH: overlaps wake service, MainActivity, controller and behavior
  rules. Preserve the shared DSP, per-model thresholds and missing-model
  safety; do not fabricate ONNX assets.
- #36 — MEDIUM/HIGH: adds Android call entry points, boot recovery, mic-busy
  handling and overlay fallback. Already present in the #35 integration tip.
- #37 — HIGH: changes AndroidManifest, MainActivity, PhoneControl,
  NexulaSmartLifeTools, SmartCore, JarvisController, VoiceIntentRouter and
  behavior rules. Its base tree exactly matches the #35/#36 integration base,
  so the tree application itself has no textual merge conflict. Runtime risk
  remains around calendar permission, Meeting Notes microphone consent and
  service lifecycle; use its A71 checklist before release.

## Duplicate filename check

The leading/trailing-space duplicate paths from the earlier release cleanup
are absent from the inherited integration tree. The properly named
`JarvisHUD.kt` and `JarvisVoiceView.kt` are retained. No additional source
file was deleted in this phase. The inherited #31 CI and #35 CI both passed
after the earlier cleanup.

## CI and device status

- Existing #35 head CI: GitHub Actions run 1274 succeeded (JVM tests and
  Android debug build).
- Existing #37 head CI: GitHub Actions runs 1336 and 1337 succeeded
  (JVM tests and Android debug build).
- These are upstream checks, not a CI result for the new integration commit.
  The integration PR must independently pass `testDebugUnitTest` and
  `assembleDebug`.
- Samsung Galaxy A71 physical testing has not been performed. Follow the
  behavior-rule checklist plus PR #37's YouTube, calendar, memory and Meeting
  Notes checks.

No Worker file, secret, binding, Voice Studio row or live deployment was
changed.
