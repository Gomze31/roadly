# Roadly Ultimate - consolidated plan (2026-11-23)

Sources: `AUDIT-A1-NAVIGATION.md` (23 findings), `AUDIT-A2-UX.md` (28), `AUDIT-A3-MODES-ALERTES.md` (27), `AUDIT-A4-TRANSVERSE.md` (20), `CONCURRENCE.md`.
Totals as reported by the audit agents: P0 1, P1 19, P2 51, P3 27. The audits are code reading only: nothing was reproduced by a test, and several findings are PLAUSIBLE, not CONFIRMED.

## Rules for the four implementation lots

- Read `BRIEF.md` (hard rules, "Implementation agents") and the audit file(s) of your findings before coding.
- You own the files listed for your lot and nothing else. If a fix needs a file of another lot, do the part in your files and report the rest as NOT DONE.
- Order: P0, then P1, then P2 in the order listed. P3 only if trivial. Stop a finding rather than guess: REFUTED or NOT DONE with the reason is a valid result.
- Thresholds: keep existing constants unless the finding is about them; any new threshold is named, commented as reasoned-not-measured, and tested.
- No new dependency, no Room schema change, no change to permissions or the manifest unless the finding requires it (then say so).
- Tests: failing first when possible. Run only the tests of the modules you touched, with `--max-workers=2` (three other agents build on this PC at the same time). Before your last commit, also run `:app:compileDebugKotlin`.
- Your worktree may lack `local.properties` (ignored by git): copy it from the main folder if Gradle cannot find the SDK. Never commit it.
- First check that your branch contains the commit that added this file (`git log --oneline -1 -- docs/ULTIMATE/PLAN.md`); if not, `git merge ultimate/work`.
- Local commits only, one per finding or coherent group, French conventional messages. Never push.

## Lot I1 - guidance engine and positioning

Files: `core/navigation` except the voice files (`AndroidSpeechService`, `SpeechQueue`, `VoiceArbiter`, `SpeechText`, anything under a `voice`/`speech` package) and except radar glue; `core/location`; `core/model` navigation types.

| Order | Finding | Note |
|---|---|---|
| 1 | A1-03 | unguarded `radarSettings.settings.first()` per fix: guidance must survive a preferences read error |
| 2 | A1-01 | reroute loop far from any road: back-off, no repeated spoken "Recalcul" |
| 3 | A1-02 | wrong-way driving never detected |
| 4 | A1-06 | single jumping fix triggers a reroute: plausibility check against speed and time |
| 5 | A1-04 | tunnel: extrapolation ends without the "now" announcement |
| 6 | A4-03 + A1-11 | resume after process death: keep stops and chosen variant; if feasible store the route itself so resume needs no network |
| 7 | A4-05 | no fused provider: availability check and a platform `LocationManager` fallback |
| 8 | A4-04 | refused foreground start must not crash the process |
| 9 | A4-10 | trip checkpoint rewrites the whole track every 200 m |
| 10 | A1-08, A1-13, A1-15, A1-16, A1-14 | P2, in this order, each only if the fix is small and testable |
| 11 | UX-03 (data part) | expose the raw position and the off-route state next to the snapped position; the screen is lot I3 |

## Lot I2 - routing, network, traffic, ZFE, scooter rules

Files: `core/routing`, `core/network`, `core/geocoding`, `core/scooter`, traffic / incidents / ZFE code in `core/data`.

| Order | Finding | Note |
|---|---|---|
| 1 | A4-02 = A3-03 = A1-07 | closure pass must never delay or discard a valid route: own short budget, remembered failure, first route returned on timeout |
| 2 | A3-05 | incidents served with no age limit: expire, and expose the real age so the UI can say it |
| 3 | A3-06 | scooter: untagged rural roads offered. Product rule: unknown is shown as unknown, never as allowed; do not invent a ban either |
| 4 | A1-05 | multi-leg trips: intermediate arrivals announced as final arrival |
| 5 | A4-06 | call time limit only on one host: bound every host |
| 6 | A4-07 | ZFE GeoJSON parsed on the main thread |
| 7 | A1-17 (routing part), other A3 P2 on closures / truck limits / traffic cache in your files | only if small and testable |
| 8 | A4 P3 in your files (unbounded bodies, stale traffic cache, ZFE re-download loop) | only if trivial |

## Lot I3 - phone screens

Files: `app`, `feature/home`, `feature/search`, `feature/route`, `feature/navigation`, `feature/settings`, `feature/trips`, `feature/onboarding`, `feature/voice`, `core/designsystem`, `core/map`. Not `feature/car`.

| Order | Finding | Note |
|---|---|---|
| 1 | UX-01 (P0) | Back / red X stop guidance at once and erase the resume offer: confirmation or undo, and keep the resume offer when the stop was not a real arrival. If the erase is in `NavigationSession` (lot I1), do the screen part and report the rest |
| 2 | UX-02 = A4-01 | update dialog over a running guidance: never during guidance or free drive, and not at every return |
| 3 | UX-05 | start checks bypassed by Home "Reprendre" and by voice |
| 4 | UX-04 | route panel without scroll: "Rouler" must stay reachable |
| 5 | UX-06 | stop added during guidance: progress shown, failure keeps the stop |
| 6 | UX-13 | "Signaler" opens a sheet of disabled rows: hide or explain when no community server is set, no fake feature |
| 7 | UX-17, UX-18, UX-14, UX-10, UX-12, UX-11, UX-07, UX-09 | P2, in this order, each only if small and testable |
| 8 | wording | settings entry named "Radars": the alerts never say "radar"; align the label with the legal wording used elsewhere in the app. `FEATURES.md` sections 4, 5, 7 contradict section 12: correct the stale statuses from the code, without inventing |

## Lot I4 - danger zones, Android Auto, voice queue

Files: `core/radar`, `feature/car`, voice files of `core/navigation` (`AndroidSpeechService`, `SpeechQueue`, `VoiceArbiter`, `SpeechText` and their tests). Not `NavigationSession.kt`, not `FreeDrive.kt` (lot I1).

| Order | Finding | Note |
|---|---|---|
| 1 | A3-01 | free drive, unknown direction: warning far too late at speed |
| 2 | A3-04 | road-number text mismatch alone rejects a device: normalise, and do not reject on text alone when geometry agrees |
| 3 | A3-08 | speech queue FIFO: a manoeuvre must pass before an information sentence; a flushed zone-entry sentence must not be lost for good |
| 4 | A3-09, A3-11 | Android Auto: alert at zone entry, and "Fausse alerte" needs a confirmation or an undo |
| 5 | A3-02 | LEGAL, do not change zone lengths or the position of the device inside the zone. Only: write the facts in the report (what the code does, what `CONCURRENCE.md` says about R413-15). The decision belongs to the owner |
| 6 | other A3 P2 in your files (beep volume / stream, beeps tied to the voice switch, scooter coherence on the car screen, incidents absent from Android Auto) | each only if small and testable |

Hard legal rule for this lot: never show, speak or log the exact position or the type of an enforcement device. Any change that would make the warning more precise than a zone is refused.

## Kept for the owner (no code)

Offline routing, regional offline maps, traffic speeds, own Valhalla host, Play distribution, legal review of danger-zone lengths, road tests.
