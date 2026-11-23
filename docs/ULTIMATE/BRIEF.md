# Roadly Ultimate - brief for agents (2026-11-23)

Project: Roadly, Android GPS navigation app (Kotlin, Compose, MapLibre, Valhalla routing, Room), France-focused.
Worktree: this folder (GPS-integration). Never touch the sibling folder `GPS`.
Owner goal: a commercial-grade navigation app. Audit everything, then fix. Reliability before new features.

## Hard rules for every agent

- No phone, no adb, no emulator install, no DHU, no road test.
- No `git push`, no pull request, no merge into `main`, no release, no publication. Local commits only where the brief says so.
- No request to public services (Valhalla, Overpass, BAN, Photon, Open-Meteo...). Tests use fakes and fixtures. Web research only for the competition agent.
- No secret, key or personal data in any file. Do not print environment variables.
- Never present a simulation as a real test. Say exactly what ran. A failing test is reported, never hidden or deleted.
- Code and comments in French, test names in English, like the existing code. Follow existing patterns. No unrelated refactoring.
- Product rule: no fictional feature, no invented data. Without a real source, the UI says the data is missing.
- Respect `SILLAXE_PARITY.md` and `FEATURES.md`.
- French markdown: edit with the file tools, never sed/perl; check for mojibake after writing.
- Windows machine. Gradle: `./gradlew.bat`. A hook may refuse the first write of each file and ask for facts: state them, retry once.

## Read first, do not redo

`docs/ROADLY-1.0/AUDIT.md` (audit of 2026-11-22, IDs NAV-*, VAL-*, SEC-*, TST-*, AA-*, REL-*), `task_plan.md` (what was fixed since, open points), `docs/ROADLY-1.0/{RELEASE-CHECKLIST,PERFORMANCE,GPS-LAB-RESULTS,ANDROID-AUTO,DECISIONS}.md`, `docs/COMPARATIF.md`, `docs/BENCHMARK-GPS.md`, `FEATURES.md`, `ARCHITECTURE.md`, `docs/SERVICES.md`, `PRIVACY.md`, `SECURITY.md`.
Tests: about 1450 JVM tests, green on `main`. CI command:
`./gradlew.bat testDebugUnitTest :core:model:test :core:common:test :core:scooter:test :core:radar:test`

## Severity

P0: driver safety, crash, data loss or corruption, security hole, dead end. P1: major feature broken or unreliable, navigation quality. P2: important improvement. P3: polish, comfort, optimisation.

## Audit agents

Read-only on the code. Write exactly ONE file, named in your section, in English:

1. Scope read.
2. Findings table: ID | severity | file:line | what is wrong | concrete failing scenario | minimal fix | CONFIRMED (code path traced) or PLAUSIBLE.
3. Verified as correct (short).
4. Not verifiable here.

Findings must be new compared with `docs/ROADLY-1.0/AUDIT.md` and `task_plan.md`, or show that a "fixed" item is not fixed. No style nits, no praise. At most 40 findings, most severe first. Final message: at most 25 lines, counts per severity and the 8 most important findings, one line each.

### A1 - navigation engine and positioning -> `docs/ULTIMATE/AUDIT-A1-NAVIGATION.md`

Modules: `core/navigation`, `core/location`, `core/routing`, `core/model`, view models of `feature/navigation`.
Look for: wrong or late instructions, announcement timing versus speed, close successive maneuvers, roundabouts, exits, forks, lanes, missed exit, U-turn, arrival; off-route detection and reroute loops; GPS lost, imprecise, jumping, tunnel, underground car park, urban canyon, parallel roads, stop detection, speed, matching latency; reroute failure, network loss, server error, timeout, invalid response; intermediate stops; inconsistent state; threading and cancellation; anything leaving the driver without knowing where to go.

### A2 - screens, UX, map and camera -> `docs/ULTIMATE/AUDIT-A2-UX.md`

Modules: `app`, `feature/{home,search,route,navigation,settings,trips,onboarding,voice,assistant}`, `core/map`, `core/designsystem`.
Look for: buttons without action, incomplete screens, placeholders, TODO, simulated behaviour, fake data outside tests, unused components, features that look present but do not work; friction in open -> search -> choose route -> start -> follow -> modify -> add stop -> stop -> resume; panels hiding the map, touch targets too small for driving, contrast, text size, accessibility; abrupt camera changes, zoom, tilt, rotation, route line and alternatives legibility; state lost on rotation or process death; errors not shown.

### A3 - modes, alerts, traffic, voice, Android Auto -> `docs/ULTIMATE/AUDIT-A3-MODES-ALERTES.md`

Modules: `core/scooter`, `core/radar`, `feature/car`, `core/assistant`, voice code in `core/navigation` (`AndroidSpeechService`, `SpeechQueue`, `VoiceArbiter`, `SpeechText`), incidents and ZFE in `core/data`, scooter and bicycle paths in `core/routing` and `feature/route`.
Look for: car, scooter and bicycle differing only cosmetically; unsafe roads offered to scooter or bicycle; alert spam, repetition, simultaneous alerts, false positives, anticipation versus speed; French law on speed-camera warnings (danger zones, never exact positions) respected everywhere including Android Auto and voice; traffic or incidents presented as real time when they are not; French TTS of street names and distances, audio focus, Bluetooth, calls; Android Auto screens, restrictions, disconnection and reconnection, coherence with the phone.

### A4 - performance, battery, offline, resilience, security, tests -> `docs/ULTIMATE/AUDIT-A4-TRANSVERSE.md`

Whole project. Look for: main-thread work, allocations per GPS fix, recomposition storms, map redraw cost, wake locks, foreground service lifecycle, leaks, unbounded caches and tables, network calls without timeout or back-off; what works with no network, what collapses, what should be stored locally; process death, phone reboot; permissions really needed; logs, exported components, intents, backup rules; dependency versions; test and CI gaps on critical paths. Do not repeat `PERFORMANCE.md` or `SECURITY.md`.

### A5 - competition (web research allowed) -> `docs/ULTIMATE/CONCURRENCE.md`

Compare Google Maps, Waze, TomTom GO, Sygic, HERE WeGo, Apple Maps (concepts), Garmin, Organic Maps, OsmAnd, Magic Earth, Coyote. Start from `docs/COMPARATIF.md`, `docs/BENCHMARK-GPS.md`, `FEATURES.md`. For each feature worth it: problem solved, how the competitor solves it, whether Roadly has it (cite repo file or `FEATURES.md`), quality gap, whether Roadly can do better with open data and no account. Mark every competitor claim VERIFIED (URL read today) or FROM MEMORY. End with: 10 differentiators Roadly should own, 10 gaps to close ordered by value for a daily driver in France, features to refuse with the reason, and the legal note on speed-camera warnings in France with its source. Final message: at most 25 lines.

## Implementation agents

You get finding IDs and a list of modules. You work in your own git worktree and branch. For each finding: failing test first when a test is possible, fix, run the tests of the touched modules, commit locally with a French conventional message. Never push. Touch only your modules. If a finding is wrong or not reproducible, say so and change nothing for it. Final message, at most 30 lines: per finding DONE / NOT DONE / REFUTED, tests added, exact Gradle command and result, branch and last commit, what was not verified.
