# Roadmap

Where Qala stands and what comes next, in one place. Last checked row by row on 2026-12-24. Only open, in-flight and planned work is listed; finished work is in git and `docs/archive/completed.md`.

This file lists work that is decided or underway, by track, and links to the plan that holds the detail. It doesn't copy those plans. The decision queue (Owner decisions, below) has been empty since 2026-11-13. Choices already made are in `docs/DECISIONS.md`. Every plan doc opens with a status line; if one disagrees with this file, fix both. `docs/README.md` indexes the rest of the docs.

## Where we are

The web build (the landing page and the desktop shell; the phone PWA was deleted, S13) is v1 on the S51 surfaces (wash, cream sheet, glass, Recursive) and runs on sample data. The desktop workspace and landing page were rebuilt 2026-11-23 (DECISIONS L20 to L22) and claim only what is built today.

The native Android app is the active work. On main it has the Rust core and FFI, the Room data layer (schema v3), Today with the film, drawer and day timeline (S48), check-in, the plan picker with GZCLP, the Texas Method and Berkley's Exciting Lift (S44, S55), the lifting loop (Warm-up card S60, Workout with supersets S54, add-an-exercise S56, exercise info and swap S61, Rest ending at zero S52), Plan with + Workout / + Run and the training-days strip (S58), History and All exercises, the Coach screen, run recording (Start, Live, Summary), the stats screens (Progress, Body, Session complete) on the three surfaces with Canvas charts (S51), the floating tab island (S50), the rail flow (S49), and run-now from Plan (S57). The day rail, Recover and Wind down are gone (2026-12-03). Sync hasn't started.

Everything on Android has run on the emulator only. The server has no sync route (the Automerge server was deleted in `f1a4553`) and trusts the Tailscale header. Accounts, record sync and blob upload are planned and unbuilt, and the phone stays offline-first on Room: the owner took sync and accounts out of the Android finish push on 2026-11-13.

## Merge queue

Nothing in flight. On main 2026-12-30: two-a-days, the six-day Exciting Lift with its deload week (S70), and rests without the learned pace (S71), checked on the emulator only. Merged 2026-12-03: supersets, add-an-exercise, run-any-day, Berkley's Exciting Lift, training-days strip and Plan logging, warm-up cards, exercise info and swap, and the removal of Recover and Wind down. Merged 2026-11-23: the web redesign (wash, cream sheet, glass, Recursive, night chart panels, landing and desktop copy, six new captures). Merged 2026-11-22: S51 three surfaces and Canvas charts (Vico removed), S50 floating tab bar, S49 rail flow and Today hand-over. Merged 2026-11-19 to 2026-11-20: S48 immersive Today, S45 to S47 workout updates.

## Android app

Plans: `docs/android-native.md` (the app). Only open and planned work is listed here.

| Item | State | Detail | Waiting on |
|---|---|---|---|
| Recover and Wind down stages | taken out 2026-12-03; owner's call | The day now ends on its last real stage. Open: is a stage the right shape, or should the after-lift and evening summaries be cards; what content would they carry. Bringing them back is two `StageId` entries plus a skip flag. | the owner |
| Fix: Plan's scroll depends on a static cache | open, 2026-12-04 | A freshly composed Plan starts on a short loading page, which clamps the scroll position the entry was given back. `LastWeek` in `PlanScreen.kt` hides it by drawing the last week at once, keyed on the snapshot instance, so it misses after any engine refresh. A proper fix keeps the week where the entry's state lives, or lets the loading page keep the old height. | none |
| Back gesture into Today shows no peek | by design for now, 2026-12-04 | A gesture from `[Today, X]` leaves the screen still until it commits into the veil: sliding it away showed Today's controls over the bare wash, because the film is a SurfaceView behind the window. A real peek needs the film under the wash or a Today snapshot. | none |
| Unexplained: Workout pick did not navigate once | not reproduced, 2026-12-04 | On the emulator, picking a day in Plan's + Workout sheet opened the draft but stayed on Plan once, with Plan oddly scrolled. Four repeats navigated correctly. Watch for it; if it comes back, log `navigate` and `handOver.running` at that tap. | none |
| Record sync client (A3) | not started, out of the finish push (owner, 2026-11-13) | The outbox, clock sidecar and HLC wrapper exist; no HTTP client, and the server has no `/api/sync`. The phone stays offline-first on Room until built. | none |
| Charts, map, stats screens (A5) | charts built 2026-11-13, map built 2026-12-04 | Canvas charts (S51), table views and TalkBack sentences (D16), Progress/Body/Session complete, lift time split saved on the session (S42). Map: RunMap on the Summary, the Live screen (swipe to a Map page) and a run detail screen off History rows, plus the offline map area row (S62). | none |
| Video capture for form review | idea, 2026-12-24 (owner), not designed | Record a lift or set in the app and keep the clip with that set, session and exercise, with playback, scrub and slow motion and retake or delete. Starts on-device; sharing or sync rides the blob routes when they exist. Open: capture in Workout or from the exercise screen (S61's Watch videos is a YouTube search today), import from the gallery, clip length and size limits, audio on or off. | none on-device; blob routes and accounts for sharing |
| Set a video as the background | idea, 2026-12-24 (owner), not designed | Make a video, a form-review take or a picked clip, into the background that is set up today: Today's film (`today_film.mp4`, graded and looped by `apps/android/scripts/grade-today-film.sh`) and the flow wash baked from it (`FlowBackdrop`, `bake-flow-backdrop.py`). A swap runs the same pipeline, regenerates the poster and the wash, and keeps the film overlays and the reduced-motion poster; the shipped film stays restorable. Open: in-app pick and crop, or the desktop scripts only; what source footage qualifies. | video capture (above), or gallery import |

## Rust core and LS++

Plans: `docs/rust-core.md` (the core, and section 12 for the LS++ language).

| Item | State | Detail | Waiting on |
|---|---|---|---|
| R1 follow-up: HR-zone coaching (R6) | not built | Extends the guided machine in `run/guided.rs`: build it there once, add vectors then, do not build in both languages. | none (D19 decided) |
| R1 follow-up: server and web legs | not started | `qala-core` has no wasm shim, so the round-trip acceptance in rust-core 7 R0/R1 has only cargo and Kotlin legs; nothing on the web calls the run code. | |
| R1 follow-up: run vector tolerances | note | Loosened in four places (1e-9 absolute floor, `2e-8` over metres for short Vincenty, 1e-7 near antipode, 1e-6 in emulator) and the 4 h vector is a generator; in `testdata/golden/run/README.md`. If a target exceeds 1e-9, change `run/trig.rs` only. | |
| R3 remainder: volume, `recommend_next_session` | not in Rust | rust-core 7 still puts them in Rust; rest and warm-up moved 2026-11-13 (D32). Volume's `roundWeight` and `doubleProgression` are not ported. | |
| Import picks each lift's default equipment | decided 2026-11-13 (D38), build owed | A bare catalog name evaluates with the catalog default: "RDL 3x8 at 185" dry-runs at 40 lb. Nothing warns. | none (D38 decided) |
| A blank weight with an RPE gets a guessed weight | decided 2026-11-13 (D39), emitter change owed | `?+ @8` evaluates from 1RM and the RPE table instead of staying blank. The generator writes `?+` alone now; the import emitter does not. | none (D39 decided) |
| Upload and import routes skip `requireUser` | open | `/api/import/text`, `/api/import/pdf`, `/api/transcribe` rely on the tailnet, while android-native 10 says new routes call `requireUser`. Uploads are capped by size, time and slots. | D21 |
| Generator port (R4) | deferred 2026-10-14 (owner) | The phone will pull generated workouts from the server instead. | |

## Server and sync

Plans: `docs/android-native.md` 10, `docs/rust-core.md` 4 and 5, `docs/plan-accounts-logins.md`, `docs/adr/0002-friends-family-auth.md`.

| Item | State | Detail | Waiting on |
|---|---|---|---|
| Record sync: `POST /api/sync`, per-user SQLite, notify-only channel | not started | rust-core 4. The old Automerge server was deleted; there is no sync route. `server/ws.ts` to be rewritten as notify-only (D22). | none |
| Blob routes for tracks, and the `schemaVersion` migration that moves tracks out of `RunSession` | not started | rust-core 5. | none |
| Accounts: passwords, passkeys, invites, sessions in place of the Tailscale header | planned, not started | plan-accounts-logins; no branch exists. | D21 |
| How the Coach model is reached from the VPS | decided 2026-11-13 (D23, S34), not built | Models stay on callisto; the VPS reaches them over an outbound reverse tunnel; Elixir gateway later. | none |
| MCP server for LLM choice | planned, not started | A Model Context Protocol server over the training data in the repo, beside the Coach route; auth via `requireUser`. | none |
| Connect your own AI (Muse, OpenAI, Claude and others) | idea, 2026-12-03, not designed | Inbound MCP (above) is the recommended fit; outbound Coach via an OpenAI-compatible base URL, model name and key as a setting through the `LLM_GATEWAY_URL` seam; replies through the same validated Coach envelope. Open: auth for a remote MCP client, key storage, data leaving the box, keeping the Coach optional. | accounts (S22) for anything remote |
| Glyph and sprite routes for the map style, or bundle them in the app | bundled 2026-12-04 | `assets/map` holds the style, the Noto Sans 0-255 PBFs and the v4 light sprites (S62); no server routes. | none |
| Serve the region `.pmtiles` for download | serving `tiles/annarbor.pmtiles` | The route supports Range and the app downloads with resume (S62). | A5 |

## Web and desktop

| Item | State | Detail | Waiting on |
|---|---|---|---|
| Real data in the web app | not started | `apps/web` runs on `store/sample.ts`; the desktop load zoom reads `sampleBlockWeeks`. | a sync client (D06) |
| Plan picker (desktop) | not started | Programs screen should offer the same built-ins with a starting-weights step and share template texts with Android (move from `Builtins.kt` to one `.lspp` file both read). | |
| Desktop leftovers | partly done 2026-10-30, customs still open | Done: Generate-next-block wiring, valid LS++ emit, catalog names, dy names, `?+` handling, main lifts first. Open: customs aren't stored and the Rust settings bridge doesn't carry them, so only the TS merge does. | D37; customs: a sync client (D06) |

## Content

| Item | State | Detail | Waiting on |
|---|---|---|---|
| Blog | no drafts yet | `docs/blog/` has the README and a template. | none (D29 decided) |
| Podcast | one script, no audio | `docs/podcast/`; recording waits on source markers resolving. | none (D28 decided) |
| Research briefs (beginner lifting, body composition, mindfulness, run plans) | written 2026-10-02 | `docs/research/BRIEFS.md`; sources still need reading in full. | |
| Starting-strength path (T12) | planned, nothing built | PLAN 16d. | none (D27 decided) |
| Beginner and race run plans (R7) | planned, nothing built | PLAN 16c. | none (D25 decided: track 1 first) |
| Mindfulness recommendation (R8) | planned | PLAN 16e. | none (D26 decided: links only) |
| Body composition records (P7) | planned | PLAN 16f. | none (D30 decided: no photos) |
| Route library (R5), HR-zone coaching (R6) | planned, not built | PLAN 16a. | V01 |
| More bar renders, per-exercise bar (L13) | done 2026-12-31: barbell, EZ and trap bar, each lift on the bar of its equipment; overriding the bar for one exercise is not built | PLAN 16b. | none |
| Plan screen polish (+Workout / +Run buttons & "This week") | planned | Update the +Workout/+Run view and "This week" on Plan. | owner |
| Settings screen organization | planned | Rethink grouping and layout. | owner |

## Tooling

| Item | State | Detail | Waiting on |
|---|---|---|---|
| Elixir model gateway | later | `server/llm.ts` reads `LLM_GATEWAY_URL` for coach, import and chat (2026-10-30); `X-Qala-*` not passed yet; transcription keeps its own URLs. | queue waits over a couple of seconds, a second model host, or several people streaming coach chat |

List Rust tests only through `scripts/cargo-test-safe.sh -p <crate>`. A bare `cargo test` has OOM-killed the terminal twice.

## Owner decisions

The decision queue has nothing open as of 2026-11-13. The owner closed the last items that day by taking each default, with one exception: D39's default (change the evaluator so `?+` stays blank) was not taken, because a built-in program uses `?+ @8` and S21 gates on the 60 built-ins evaluating unchanged. D21, D24 and D29 had no default and D26's default was only "decide after the brief", so Claude answered those at the owner's request. D23 follows the owner's own words (the AI runs on the home computer first), with the tunnel and per-user caps as Claude's picks. Claude's picks are overturnable and sit in DECISIONS S33 to S35 and the notes on L13, R8, P8 and S21. Two real-data checks stay beside the queue: V01 (route-matching thresholds: about 80% overlap inside a 50 m corridor, validated against real GPS drift and out-and-back routes, then confirmed or retuned in DECISIONS R5 and PLAN 16a) and V02 (voice recheck: E4B against whisper on the owner's real voice in gym noise, then confirmed in DECISIONS S20 and rust-core section 12).

How a deciding session runs: one item at a time. Present its question, options, default and what it blocks, short. The owner answers; "go with the default" or "your call" counts as an explicit answer, silence or a skipped item never decides. The moment the owner answers, before the next item, write it into the DECISIONS row (status decided, dated; adjust the text if the default was overturned), into the named spec sections (rewrite the old default, do not leave it standing beside a contradicting row), and into the rust-core appendix. Then read back the changed lines. A session changes docs only: code the answer needs goes on the owed list below and is built after. If an answer contradicts an earlier decided row, stop and say so before writing anything. A new choice with no item gets the next free D number. If the session ends with items open, say how many remain and which is next. The queue is for open questions and real disputes; rows Claude writes count as decided when written (D18).

Code owed by decided rows, beyond what the tables above already track: D37, make the generator emitter write `custom()` progress scripts for RPE-gated double progression and Helms percent autoregulation in place of the `// progress:` comments (S32). D21, once the domain is registered: DNS for `app.qala.fit` and the apex at the VPS, the apex Caddy block serving `assetlinks.json`, RP ID set to the registrable domain (plan-accounts phase 0). The desktop look update's seven questions are settled: question 1 as DM Sans (D02, L16) and the other six as built (D40).
