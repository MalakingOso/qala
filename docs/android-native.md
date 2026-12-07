# Native Android app: plan

Status 2026-11-16 (no Android code has changed since 2026-11-13): the Android finish push is done on the emulator (every owner decision is closed). The Kotlin direction (DECISIONS S7) was decided 2026-10-01 and `apps/android` builds. Built: the toolchain (A0, section 11), the design system and shell (A1), the Rust core and FFI, the Room data layer (schema v2), Today with the day rail, check-in, the skip sheet and status, the weekday picker, the plate calculator, the lifting loop (Warm-up, Workout, Rest, Plan, History, All exercises) with its notification, Resume and Appearance polish, the Rust rest and warm-up planners, the Coach screen (A6), run recording (A2), the stats screens (A5 without the map) and release signing. Not built: record sync and accounts (A3, out of the push by the owner's call on 2026-11-13), the route map and the offline map area (A5), and the guided run. Nothing has run on a phone; the checklist is in `docs/ROADMAP.md`.

Sections 5 to 7: the run recorder and the charts are built, sync and the map are decided and not yet built: DECISIONS S9, S10 and S14 to S16, and the decided queue items D07 and D11 to D13. This replaced the Capacitor wrapper (`apps/phone`, DECISIONS S2), which has been deleted. The shared logic comes from the Rust core in `docs/rust-core.md`; the open questions are in its appendix. Decision rows are DECISIONS S6 to S17, plus S18 to S21 for LS++ and S22 for accounts. Revised 2026-09-30: sync is records over HTTP (no Automerge), and LS++ is the Rust port (no quickjs).

## 1. Where things stand

This section describes the starting point on 2026-09-30. The native app has since replaced the Capacitor half (A7), and the React phone shell was deleted from `apps/web` (DECISIONS S13, decided 2026-11-12, out of the tree 2026-11-16). The web app still has no `fetch`, `WebSocket` or IndexedDB call in `apps/web/src` (checked 2026-10-13).

The phone shell was a prototype (deleted 2026-11-16). `apps/web/src/shell-phone` (about 3,300 lines of pages, plus about 2,300 of shared UI and charts) runs entirely on `store/sample.ts`. It calls one `packages/*` module (`core/plates.ts`). There is no `fetch`, `WebSocket` or IndexedDB anywhere in `apps/web/src`, the offline outbox in `localStorage` is write-only, and the run pages are stubs on a fake `setInterval` ticker.

The Android side was thinner still. The Capacitor wrapper's `AndroidManifest.xml` declared `com.qala.app.RunRecordingService`, but that class never existed. `MainActivity.java` was an empty `BridgeActivity`. `apps/phone/src/native/*.ts` were wrappers that no page called. No Gradle project was checked in. The wrapper has been removed; git history keeps the tracked files, and its manifest settings that still matter are in section 5.

So the rewrite is mostly new work on both sides. The React pages are a design reference, not code to transliterate.

## 2. Platform targets

| Setting | Choice | Why |
|---|---|---|
| Device | Nothing Phone (4a) Pro, Android 16 (API 36), Nothing OS 4.1. Sideloaded. | Shipped March 2026. Nothing OS 5.0 on Android 17 is in open beta for it, stable expected from October. |
| minSdk | 34 | One device. Android 14 has the foreground-service type rules the recorder depends on. 33 also works; 34 removes a branch. |
| compileSdk | 37 | Compose 1.12.1 (BOM 2026.09.00) requires it. `compileSdk { version = release(37) }` resolves to the installed `android-37.0` platform. |
| targetSdk | 37, built 2026-11-13 (D14, S36) | Sideloaded apps aren't bound by Play's rules (the August 2026 deadline requires API 36 for Play). Android 17 hardens background audio (a foreground service needs while-in-use access for audio focus, so a background restart skips its cues) and blocks local-network traffic by default (`ACCESS_LOCAL_NETWORK`). Foreground services, exact alarms, notifications, BLE and location have no listed change. Checks run on the `qala-37` AVD (API 37, default image); `qala-test` (API 36) stays for the suites. The Nothing OS 5.0 foreground-service and ducking retest stays on the phone checklist. Found on `qala-37` (2026-11-13): the debug build needs `ACCESS_LOCAL_NETWORK` to reach `10.0.2.2` (debug manifest, granted with `adb shell pm grant`), and the Compose UI test suites cannot run there because Espresso still calls `InputManager.getInstance`. |
| Language and UI | Kotlin, Jetpack Compose on Foundation | No Material 3 defaults. PLAN 3 already says "no component kit"; M3 fights the Beamer look. |
| ABI | `arm64-v8a` only | One phone. Cuts the Rust and MapLibre `.so` sizes. Compose ships a small native library (`libandroidx.graphics.path.so`), so even the empty app is arm64 only and won't install on an x86_64 emulator. `-Pqala.abi=x86_64` builds one that will. |

## 3. Module layout

Few modules. One developer, one device.

```
apps/android/
  app/         MainActivity, navigation, screens, ViewModels
  design/      tokens (generated), fonts, icons, Beamer surface modifiers, chart canvases
  core/        UniFFI bindings (qala-ffi: run, math, engine, LS++), golden-vector tests
  data/        Room (records, fixes), HLC clock state (compare and merge run in `qala-core`), HTTP sync client, blob upload, repositories
  run/         RunRecordingService, FixSource, HR client, CuePlayer, RunRepository
```

KMP and Compose Multiplatform would keep iOS open (PLAN 3 says iOS waits for a friend who wants runs). I'm not adopting it (confirmed by the owner 2026-10-14). The structure keeps `core/`, `data/` and `run/` free of Compose imports, which is the cheap part of keeping the door open. Rust holds the logic that must match across platforms (engine, plates, LS++, run math, sync clocks); Kotlin holds the UI and the platform glue (Room, services, BLE, location) (owner, 2026-10-14).

`app`, `design` and `data` exist (2026-10-13). There is no separate `core/` module: the UniFFI bindings and the Gradle task that builds the Rust library live in `data/` (moved there in M2). `run/` doesn't exist yet. Dependency injection: constructor injection through a hand-written `AppContainer` (built in `MainActivity`, exposed by a CompositionLocal). Navigation: no navigation library. A sealed `Route` held in `rememberSaveable` plus a `BackHandler` covers five tabs and the pushed screens (seven on main on 2026-10-13: History, Settings, Plates, CheckIn, WarmUp, Workout, Run, the last three still stubs). Navigation Compose versus Navigation 3 stays open until A4, where real back stacks and arguments appear. Both are still unverified for September 2026.

Navigation (D20, 2026-11-13, superseded 2026-12-04): the hand-written `Nav` ran out of room (the second Back lost the parent, arguments sat beside the route, a screen lost its state on leaving), so the shell now runs on Navigation 3 1.2.2: serializable `Route` keys on a back stack, `NavDisplay` with per-entry saved state and predictive back, and the stack rules as plain list functions in `Navigation.kt`.

## 4. Design system

The design lives in token values: border width, shadow shape, radii (DECISIONS L8; the visual-refinement pass that softened these was reverted). Port the values exactly and generate them.

- `scripts/tokens_to_kotlin.ts` reads `apps/web/src/theme/tokens.css` and emits `design/.../Tokens.kt`: a light and a dark `QalaPalette` (dark is light with the dark overrides applied), zone, recovery and chart colors, shadows as data, radii, spacing and motion. Plate colors are not in it, because they are sprites and not `tokens.css` values. One source of truth, and the only thing the two UI codebases share (owner, 2026-10-14). The WCAG contrast test (`themeContrast.test.ts`) runs against the same file and a staleness test (`tokensKotlin.test.ts`) fails when the checked-in `Tokens.kt` drifts, so `bun run test` is the gate. `ContrastTest.kt` repeats the 24 pairs on the generated Kotlin.
- Beamer surface: `Modifier.beamerSurface()` draws the 2px border, 4/6/8 radii and the hard offset shadow with `drawBehind`. No elevation, no blur. Built, along with `Card`, `Group`, buttons, the tab bar and the top bar. The tab bar has since become a floating island with no background behind it (S50, DESIGN 5 item 6).
- Fonts need TTF or OTF, not woff2. Local conversion and bundling confirmed 2026-11-13 (D17); no downloadable fonts. Qala Test (700 and 500) and DM Mono (400 and 500) are bundled in `design/src/main/res/font/`. The DM Mono TTFs were converted from the repo woff2 with `scripts/woff2_to_ttf.py` (lossless, no rename needed). Faustina waits for the title-font toggle, which arrives with Settings. Qala Test V2's internal family name is "Qala Test V2", so fonts are resource lookups (`Font(R.font.x, weight)`), never by name. Compose line boxes differ from CSS: DM Mono matches the web exactly, and Qala Test titles come out 3 to 4 dp taller because Compose keeps the font's own ascent above the first line.
- Icons: Lucide as Compose `ImageVector`s, generated by `scripts/lucide_to_kotlin.ts` from the Lucide SVG paths for only the icons DESIGN 4 lists (49 generated; `table-2` waits for A5). Runs use `sport-shoe`. Generated vectors and `sport-shoe` confirmed 2026-11-13 (D17).
- Tabs: Today, Plan, Body, Progress, Coach (DECISIONS U2).

## 5. Run recorder

Decided 2026-11-11 (D11): approve all. This is the hardest part and the owner's original reason for going native, so it is built first (phase A2). All of it follows the research reports; the first four rows are the hard requirements.

| Concern | Design |
|---|---|
| Service | `RunRecordingService`, `foregroundServiceType="location|connectedDevice"`, `START_STICKY`, persistent notification. Started from the visible activity on the Start button, never from the background. |
| Permissions | At first run start, in this order: fine location, `POST_NOTIFICATIONS`, then background location last (it sends the user to Settings). Declare `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` (Android 12+ shows the approximate-location choice and both must be declared), `ACCESS_BACKGROUND_LOCATION`, the base `FOREGROUND_SERVICE` plus `FOREGROUND_SERVICE_LOCATION` and `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_CONNECT`, and `<uses-feature android:name="android.hardware.bluetooth_le" android:required="false" />` so the strap stays optional. |
| Activity | `launchMode="singleTask"`, so tapping the notification returns to the running activity instead of stacking a second one. |
| Notification | Title "Qala is recording your run", text "GPS active. Thanks for leaving the screen locked." |
| Location | `FusedLocationProviderClient`, `PRIORITY_HIGH_ACCURACY`, 1000 ms, no `setMaxUpdateDelayMillis`. One position stream only (PLAN 8a rule 2). A `LocationManager` `GPS_PROVIDER` implementation sits behind the same `FixSource` interface as a fallback. Fixes are timed by `elapsedRealtimeNanos`, not by callback time. |
| Persistence | Each fix is one Room insert, `INSERT OR IGNORE` on `(runId, fixTimeMs)`, on a dedicated single-thread dispatcher. WAL survives process death; at most the last uncommitted row is lost. |
| Pipeline | Fix goes to Room, then to the Rust `RunRecorder.push_fix`, which returns live numbers and cue events. A process-wide `RunRepository` exposes `StateFlow<RunState>` to Compose. No bound service. |
| Cues | `CuePlayer`: `TextToSpeech` plus `AudioFocusRequest(AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)` with `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`. Focus is requested before speaking and abandoned in `onDone` and `onError`. `SoundPool` tones are the fallback and use the same focus request. |
| Heart rate | Native `BluetoothGatt`, not Nordic's Kotlin-BLE-Library v2 (still alpha). `connectGatt(autoConnect = true)`, write the CCCD, parse 0x2A37 (handle both uint8 and uint16 formats), reconnect with backoff, HR-lost event after 30 s. HR samples go to Room with the fixes. Android 16 drops a lost bond with a re-pair dialog and doesn't auto re-pair; handle it. |
| Battery | Request `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, hold a `PARTIAL_WAKE_LOCK` while recording (release in `finally`). Nothing OS is near-stock, and dontkillmyapp.com has no Nothing page, so this is secondary evidence; the 2 h gate is the real test. |
| Recovery | On start, any run with `endedAt IS NULL` is resumed: replay stored fixes into a new `RunRecorder`, mark the gap. Persist each manual `advance()` with the fix it followed and replay it at the same point: it is not in the fixes. The guided clock is causal, so a replay gives the cues the live run gave. |
| Elevation | Server DEM (Copernicus GLO-30) after upload, never GPS altitude (PLAN 3). Unchanged. |

Don't put recording in WorkManager or JobScheduler; Android 16 tightened their runtime quotas, including for jobs alongside a foreground service. WorkManager is fine for blob upload.

**Gates** (PLAN 14, now on the Kotlin app):
1. A 2 h run with the screen locked and the phone in a pocket: no gap over 10 s in raw fixes.
2. Spotify ducks for a cue over the speaker and over Bluetooth headphones. Retest on Nothing OS 5.0.
3. A killed service resumes and marks the gap.

The L5 check (does the phone track L5, about 1176 MHz) was dropped on 2026-11-13 (D15). The 25 m accuracy gate stays. The owner runs the gates when they choose; there is no "owner at gates only" rule. The owner already has an HR strap and tests BLE once the run recorder is on the phone; nothing is bought.

## 6. Data layer

- **Records.** Room holds synced records (sessions, sets, runs, notes, settings) with a hybrid logical clock per field, merged by "higher HLC wins" with the compare and merge in Rust (`qala-core` `hlc.rs`, DECISIONS S11; rust-core.md section 4). Repositories expose typed reads as `Flow`s. The engine call needs JSON, which the repository builds straight from rows; there is no document to hydrate.
- **Engine state.** A derived cache rebuilt from history on the device. Not synced.
- **Tracks.** Room per fix (the `run_fix` table, schema v2, DECISIONS S37), then content-addressed blob upload (rust-core.md section 5).
- **Sync.** `POST /api/sync` over HTTPS to the Qala server on the owner's VPS (DECISIONS S22, no Tailscale; the base URL is a setting, not hard-coded), one round trip sending local changes and receiving everything past the cursor. Runs in the foreground on app open, run end, workout end, and any in-app change such as a history edit. No background sync in v1 (decided 2026-11-11, D06). The web's `offlineQueue.ts` shape (enqueue, acknowledge, backoff 1 s doubling to 60 s) becomes a Room outbox table plus a WorkManager job for blob uploads. Built so far (M2): the outbox, the clock sidecar and the HLC wrapper. There is no HTTP client, and the server has no `/api/sync` yet.
- **Workout flow owner.** A `WorkoutPlanner` in `data/` runs PLAN 10 on the phone: read the check-in, call Rust `predict_readiness`, build the engine bindings, call the Rust LS++ evaluator for today's program, then map the result to screen state and call Rust `recommend_next_session` for the numbers. Phase A4 builds it; nothing else owns the sequence.
- **Hot path.** Rust calls are synchronous and cheap per call. Engine and LS++ calls happen at workout start, set logged, session end and check-in, not per frame, so a JSON boundary is fine. Plates and clock formatting are the only per-render calls and are pure Rust or plain Kotlin.
- **Coach.** A server route builds the prompt and validates the response (S14); the phone sends context and gets a validated, enveloped suggestion. Needs the network, so offline behavior is "coach offline", as PLAN 14 already says. On the VPS the route reaches the model on callisto over an outbound private link (D23, S34). Built 2026-10-14: `POST /api/coach/ask` (`server/coach.ts`, which holds the wire contract) and `app/.../coach/` on the phone (`CoachClient`, an `HttpURLConnection` implementation, the in-memory `CoachStore` and the screen). The base URL is the `COACH_BASE_URL` BuildConfig field (default `http://10.0.2.2:8500`, `-Pqala.serverUrl=` to change it), not yet a setting. The app asks only when the athlete sends a question. The thread lives in memory for the session. "Use coach" records the choice on the card and the workout does not read it yet. "Remember this?" is not built (no memory record on the phone).

Rest and warm-up planning (D32, built 2026-11-13): `crates/qala-core/src/rest.rs` and `warmup.rs` plan, `data/core/QalaCoreRest.kt` calls them, and the app's `RestPlan.kt` and `Warmup.kt` only build the request and word the answer (the Kotlin copies are gone; the cases moved into Rust unit tests). The rest plan carries the learning multiplier, rep drift and the low-readiness adjustment (DECISIONS S39).

## 7. Charts and map

Changed 2026-11-22 (S51): Canvas charts, Vico removed. Every chart in the app is drawn on Compose Canvas in `app/.../charts/QalaCharts.kt`, in board 3's language (a white line over a teal fade, one baseline, a dashed reference line, ember for now, always on a dark ground; DESIGN 6.1 to 6.4), and Vico is out of the build. Board 3's curve needs a custom monotone interpolator whatever draws it, and Canvas already drew the ring, the donut and the run series. The table view and TalkBack sentence of D16 stand, since every numeric chart is still a `ChartCard`. The rest of this section is the 2026-11-12 decision, kept as it was written; where it says Vico, read Canvas.

Decided 2026-11-12 (D13): Vico 3.3.x for the ordinary charts; hand-drawn Compose Canvas for the rest. The owner objected to hand-rolled charts on the web, so the split is explicit and written down (S10): where a library can satisfy DESIGN 6 it is used; where none can, the Canvas code is small and shares the tokens.

| Chart | Where | Why |
|---|---|---|
| e1RM line, readiness line, sets-by-muscle bars, time-split bar | Vico | Per-column fill and stroke, rounded ends, markers, stacked columns, zoom, custom `TextComponent` fonts all exist. |
| Seven-day week strip (U13) | Canvas | Already HTML and CSS on the web, no plotting library. Partial fill, outlined later days, rail colors, today named. |
| Readiness ring | Canvas | `drawArc`, about 40 lines. Vico has no radial chart. |
| Run series (pace, HR, elevation, 7,000+ points, zoom, synced crosshair) | Canvas, in a spike first | Min/max decimation to pixel width, `detectTransformGestures`, a shared `StateFlow<Float>` for the crosshair. Vico is unproven at this size with a live crosshair; if a spike shows 60 fps on 7,000 points it can move into Vico. |

Accessibility (D16, 2026-11-13): the e1RM, readiness line, sets-by-muscle, time-split and run-series charts each get a table view built from the same data (DESIGN 6.2) plus one TalkBack summary sentence; there is no per-point TalkBack stepping. The readiness ring and the week strip get a TalkBack description only (ring: value, the owner's average and the low line; strip: each day's state) and no table, because each is one number or seven labeled days already on screen. That is an Android exception to DESIGN 6.2. No library supplies any of this, and Vico's docs say it isn't supported out of the box, so it is hand-built in all cases. Hit areas of 24 dp or more are enforced in our code. Vico's custom fonts go through a `Typeface` conversion, so Qala Test and DM Mono need a small bridge.

Runner-up for the standard charts: Koala Plot (better-documented zoom, less per-bar styling).

**Map.** Decided 2026-11-12 (D12), built 2026-12-04 (S62): MapLibre Compose 0.21.0 (Beta, pinned) on the native-ffi line (0.202611.0), Vulkan runtime; the 0.18.0-era 13.6.x line is gone. `rememberMapState(baseStyle=...)` carries the style, sources and layers go in the content block. PMTiles is native: the region's `.pmtiles` downloads once to `filesDir/map/` and reads with `pmtiles://file://` (verified in airplane mode, no fallback built). That also removes the reason PLAN 8a pre-caches z/x/y (a service worker can't cache 206s). The Protomaps light style, Noto Sans PBFs and sprites are bundled in `assets/map/`; the server serves neither and needs no glyph/sprite routes, but serves the region archive for download with Range. Run routes are a GeoJSON source plus a `LineLayer`, with split markers colored by pace. Alternatives were rejected: Google Maps breaks the no-Google rule, osmdroid is raster and stale, Mapbox is proprietary. The `.so` files add about 15 MB uncompressed per ABI; compileSdk is 37.2 for the 0.21.0 AAR metadata (targetSdk stays 37).

## 8. Screens

Sequence by dependency, not by line count. Line counts are the existing React pages and measure the reference, not the Kotlin effort.

| Phase | Screens | Notes |
|---|---|---|
| A1 shell | Navigation, tabs, Settings (250), All exercises (61), History (32) | Sample data. Proves the design system. |
| A2 run | Start, Live, Guided, Summary (the 358-line `RunPages.tsx`, all stubs) | Real recorder, no sample data. |
| A4 lifting | Today (280, timeline rail, ring, week strip, 10 s snap-back from U9), Check-in (171), Warm-up (103), Workout (311, swipe between exercises with `HorizontalPager`, U5), Rest (88, 1 s timer), Plate calc (103, `PlateDrawing` on Canvas), Plan (185) | The web has no swipe code, so U5's swipe is new. |
| A5 stats | Session complete (145, four charts), Progress (71), Body (66) | Needs charts. |
| A6 coach | Coach (119) | Built 2026-10-14 on the server route. |
| skip | Landing (150) | Marketing page, not part of the phone logger. |

Status 2026-10-13. Built and merged: Today, Check-in and Plate calc (M3, M4 and the plates work), and Settings (Training status, weekdays, Units, bars and the editable plate inventory with the 55 lb row, equipment, warm-up and rest timer; Appearance, Coach, Check-ins and Running are not built). In flight: History and All exercises on `history`, Warm-up, Workout and Rest on `workout`, Plan on `plan`. Not started: the run screens, Session complete, Progress, Body. The Coach screen was built on 2026-10-14.

Phone authoring (D36, 2026-11-13): one-off sessions first; program edits later through a server route backed by a Rust LS++ authoring port; generated workouts arrive as synced records and work offline once pulled.

## 9. Phases and gates

Sizes are relative (S, M, L), not calendar estimates, except where a research report gave one.

| Phase | Work | Gate | Size |
|---|---|---|---|
| A0 | Provision the Android toolchain (below). Run the spike checks (see `docs/archive/completed.md`). Run the Vico and Canvas run-series spike. | All five spike checks pass, or the documented exit is taken. | M |
| A1 | Design system, tokens generator, fonts, icons, navigation shell on sample data. In parallel with A2. | Contrast test passes on generated tokens; screenshots of Settings and a stub Today against DESIGN. | M |
| A2 | `qala-core` R0 and R1 (run), recorder service, Room, live and summary screens, HR, cues. | The three gates in section 5. | L |
| A3 | `schemaVersion` migration (tracks out), Room records with HLC, `POST /api/sync` and blob routes on the server (both with `requireUser`), web and Kotlin clients. | Phone and desktop converge on edits made offline on both; a conflicting field edit resolves to the higher HLC and drops the loser silently; airplane-mode session syncs on reconnect (PLAN 14). | L |
| R5 (parallel with A2 and A3) | The Rust LS++ port, oracle first (rust-core.md section 8). Not an Android phase; it must land before A4. | 60 built-ins and the GZCLP progression match the oracle. Landed 2026-10-01, merged; A4 consumes it through `qala-lspp-ffi` (now `qala-ffi`, which also exports `qala-core`). | L |
| A4 | R2 and R3 (math, engine), lifting screens wired to the Rust evaluator. | Golden vectors pass on-device; check-in to workout end to end with no network. | L |
| A5 | Charts, map, stats screens. | The five numeric charts have table views and TalkBack summaries, the ring and week strip have TalkBack descriptions (D16); map works with the radio off. | M |
| A6 | Coach route and screen, release signing, sideload build. | Coach offline state; signed APK installs. | S |
| A7 | Retire `apps/phone` and the Capacitor dependencies. Freeze the React phone shell as a PWA (S13). | Done 2026-10-01, ahead of the native run gate, at the owner's request. The frozen PWA was then deleted (S13, 2026-11-12; out of the tree 2026-11-16). | S |

Status by phase, 2026-11-13:

| Phase | State |
|---|---|
| A0 | Toolchain installed (section 11). Spike check 1 (arm64 `.so`, size and alignment) and check 5 (LS++ against the oracle) pass. Checks 2 to 4, and the Vico and Canvas run-series spike have not been run (the L5 check was dropped, D15); nothing in the repo does them. The spike is moot since S51: Vico is gone and the run series is Canvas. |
| A1 | Built: tokens generator, fonts, icons, design components, navigation shell. The stub Today was compared against the web at 390 dp on an x86_64 emulator and matches in fonts, spacing, shadows and colors (2026-10-01). Settings has every group a native screen can honour (2026-10-13); the Appearance group waits for its screen. The Coach group (status and limits, both read-only) is left out: the Coach screen shows the status, and the limits come from the server's answer. |
| A2 | Built 2026-11-13, on the emulator: Room schema v2 (S37), `RunRecording` and the service, the fused or GPS fix source, speech cues, the heart-rate strap, Start, Live and Summary, the Running settings, recovery after a kill, and the antimeridian fix (S40). Run on `qala-37` with injected GPS: a full run saved with its effort, and a `kill -9` recovered to the same numbers with the gap marked. The three gates in section 5 are the phone's. Not built: the guided run and the maps (A5). |
| A3 | Not started, and out of the Android finish push (owner, 2026-11-13): the phone stays offline-first on Room. The outbox, clock sidecar and HLC wrapper exist; there is no sync endpoint or client, and the old Automerge server was deleted (`f1a4553`). No open decisions: D06, D07 and D22 are decided (POST for data, a notify-only websocket, per-field rows). |
| R5 | Done 2026-10-01. |
| A4 | Screens built and merged 2026-10-13: Today, Check-in, Warm-up, Workout, Rest, Plate calc, Plan, plus History and All exercises. Check-in to workout end to end with no network is covered by `WorkoutFlowTest` on the emulator; nothing has run on a real phone. Rest and warm-up planning moved to Rust on 2026-11-13 (D32, section 6). | Reworked 2026-11-18 (DECISIONS S45 to S47): app-wide rest timers with a warning and the jump to Workout at zero, one ongoing workout notification (a chronometer, a Live Update on Android 16 and later, no foreground service), the cardio countdown, ramp sets in the workout, the rest cap and ledger, and load lowered on grinds. Polish built 2026-11-13 (D34, D35): the rest-end notification with an exact alarm, Resume workout on Today and Plan, tap-to-start rest with Automatic rest off, a save-failure card on Today, Warm-up off removes the stage, and the Appearance group (theme and title font). Today was redone on 2026-11-19 (DECISIONS S48): a graded film behind the whole screen, the day as a vertical list that becomes a row, and a three-stop drawer that the hero docks into; the day rail and its notched cards are replaced on Today.
| A5 | Charts and the three screens are built (2026-11-13, S42): Vico lines and columns, the Canvas ring and run series, Progress, Body and Session complete, each numeric chart with a table view and a TalkBack sentence. The MapLibre map is not built. Changed 2026-11-22 (S51): Canvas charts, Vico removed; the table views and TalkBack sentences stand. |
| A6 | The Coach screen and the server route are built (2026-10-14). The offline gate is tested on the emulator: a connection refused, a 401, the degraded body and Try again, with Today, Plan and the check-in still opening. The wire contract is checked on both sides against `testdata/golden/coach`. The server route was run against the real model on 2026-10-30 (`docs/ROADMAP.md` Coach row); the phone was not pointed at it, since nothing in front of the emulator adds the identity header. Release signing is built (2026-11-13, S41): a signed arm64 APK verifies with `apksigner`, and a signed x86_64 build installed on the emulator. |
| A7 | Done 2026-10-01. |

Nothing has run on the owner's phone. Every check so far used the `qala-test` (API 36) and `qala-37` (API 37) emulators.

## 10. Server changes

The existing server needs additions, not rewrites. Auth is the Tailscale identity header today (`server/auth.ts`); S22 replaces it with session cookies, which `docs/plan-accounts-logins.md` plans and nothing builds yet. New routes call `requireUser` either way.

- `POST /api/sync` (records, cursor, idempotent on record, field and HLC) with per-user SQLite storage, a new route (the Automerge `server/sync.ts` and `server/ws.ts` were deleted in `f1a4553`); a notify-only channel is built beside it, authenticated by cookie at upgrade, so open clients learn a newer cursor exists and then POST (D22, 2026-11-13). The server rejects writes more than a day ahead of its own clock.
- Content-addressed blob upload and download for tracks: resumable, immutable, keyed by hash under the user. Both new routes must call `requireUser`; today only `/api/coach/ask` does, and `/api/llm/chat`, `/api/import/*`, `/api/transcribe`, `/api/elevation` and `/tiles` rely on the tailnet.
- Glyph and sprite routes for the map style (or bundle them in the app).
- A Coach route that builds the prompt and validates the response. Built 2026-10-14 as `POST /api/coach/ask` (`server/coach.ts`), which calls `requireUser`; the JSON bodies of it and of `/api/import/text` are read with a byte cap (`server/body.ts`).
- Serving the region `.pmtiles` file for download (the route already supports Range requests).

## 11. Toolchain (milestone A0)

Installed 2026-10-01, all under the home directory with no system-wide changes. `source scripts/android-env.sh` puts it on PATH.

| Piece | Version | Location |
|---|---|---|
| JDK | Temurin 21.0.12 | `~/.local/jdk21` |
| Gradle | 9.8.0 (8.14.3 also kept) | `~/.local/gradle-9.8.0` |
| Android SDK | platforms 36 and 37.0, build-tools 36.1.0, platform-tools 37.0.1 (adb), cmdline-tools 16111833 | `~/Android/Sdk` |
| NDK | r29 (29.0.14206865) | `~/Android/Sdk/ndk/` |
| Rust target and tool | `aarch64-linux-android`, `cargo-ndk` 4.1.2 | `~/.cargo` |
| Emulator | 37.2.12, system image `android-36` default `x86_64`, AVD `qala-test` (Pixel 8) | `~/Android/Sdk/emulator`, `~/.android/avd` |

Verified: Gradle 9.8.0 reports Kotlin 2.4.10; `cargo ndk -t arm64-v8a build -p qala-lspp-ffi --release` produces a 1.8 MB stripped `.so` (771 KB gzipped) whose LOAD segments are 16 KB aligned (spike check 1, size and alignment; call latency still untested). The first app build, also 2026-10-01: AGP 9.4.1, Gradle 9.8.0, the Compose BOM 2026.09.00, the Kotlin Compose plugin 2.4.20 and `compileSdk 37` build `apps/android` with `assembleDebug`, `lintDebug` and `testDebugUnitTest` all green and no patches (the debug APK is about 24 MB). The abandoned smoke project failed because it used `compileSdk 36`. `android.builder.sdkDownload=false` is set, so a build can't quietly fetch a platform; `release(37)` found the installed `android-37.0` and nothing downloaded. Two lint warnings are switched off on purpose (`OldTargetApi`, `ChromeOsAbiSupport`), both decisions recorded above.

Version notes found on the way, so the real project starts right: Compose BOM 2026.09.00 (Compose 1.12.1) requires Android Gradle Plugin 9.1 or newer, which needs Gradle 9.x. AGP 9.4.1 has built-in Kotlin, so do not apply `org.jetbrains.kotlin.android`; the `org.jetbrains.kotlin.plugin.compose` plugin is still needed (latest Kotlin plugin 2.4.20). AGP 8.13.2 works only with an older Compose BOM.

Still manual, needs sudo: adb access to the phone over USB. Wireless debugging (`adb pair`, no udev rules or sudo) is the other route and hasn't been tried here. No Nothing phone is attached now and no android udev rules exist. Run `sudo apt install android-sdk-platform-tools-common` (it ships the udev rules), replug the phone, enable USB debugging, and check `adb devices`. Wireless debugging is the alternative.

Decisions: the Gradle wrapper jar is checked in (the old "no Gradle binaries in the repo" rule cost more than it saved). The signing keystore stays outside the repo. The `build:android` script in `package.json` used to run the Capacitor flow; it now runs `assembleDebug` for `apps/android`. An x86_64 emulator with KVM works on this machine: `source scripts/android-env.sh`, then `emulator -avd qala-test -no-window -gpu swiftshader_indirect`, build with `-Pqala.abi=x86_64`, and install with `adb install -r`. For a layout that matches the web at 390 dp, `adb shell wm size 1024x2200` and `wm density 420`.

## 12. Testing

- Rust: `cargo test` over the frozen golden vectors.
- Kotlin unit tests for ViewModels and repositories.
- Instrumented tests on the phone for golden vectors through the FFI, and for a 2 h track replay through the recorder.
- Compose UI tests for the logging flow. Screenshot tool, decided 2026-11-13 (D20): none yet; one-off emulator screenshots until a tool proves itself on `compileSdk 37`. Why: Roborazzi needs Robolectric and Paparazzi needs layoutlib, both tend to trail the newest SDK, and this project is on `compileSdk 37`. A1 used one-off emulator screenshots (`adb exec-out screencap -p`) instead.
- Device gates are manual and listed in section 5 and PLAN 14; the owner runs them when they choose.

## 13. Risks

| Risk | Mitigation |
|---|---|
| R2 and R3 (math, engine) slip and A4 waits on them | Golden vectors first, in parallel with A2 and A3. The LS++ port already landed ahead of A4, so no stopgap is needed for it. |
| Concurrent edits to one field lose a write | Acceptable for one person; add a history table later if it matters. |
| Spotify ignores or inconsistently honors ducking, especially over Bluetooth | Test early; tones plus the same focus request as fallback. |
| Android 17 changes background audio and foreground-service behavior | Test on Nothing OS 5.0 beta now and again after the October stable release. |
| Nothing OS kills the service around 2 h | Battery exemption, wake lock, `START_STICKY`, Room replay, the 2 h gate. |
| No L5 band, so poorer urban accuracy | Not checked (D15); keep the 25 m accuracy gate. |
| Vico can't meet DESIGN 6 or the run series | Canvas fallbacks cost about 100 lines per bar chart and about 300 for the run series. Taken 2026-11-22 (S51): every chart is Canvas and Vico is removed. |
| `maplibre-compose` is Beta; two MapLibre native lines | Pin versions. |
| Native `.so` sizes (Rust, MapLibre) add up | `arm64-v8a` only; measure at A0 and A5. |
| Two UI codebases drift | One generated token file and the shared validation script; nothing else shared. |
| Accessibility is hand-built regardless of library | Budgeted in A5; table view per chart. |
