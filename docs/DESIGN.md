# Qala: design system and screens

The single reference for how Qala looks and behaves on screen. The owner's choices behind it are in `docs/DECISIONS.md` (codes like L4 or U3 below point there). Engine rules the screens display are in `docs/PLAN.md` section 6. The review canvas that shows all of this is `mockups/qala-app-mockups.html` (section 8 below).

Status 2026-11-16: this describes the web app, which is now the landing page and the desktop shell (the phone PWA was deleted, S13). The phone screens in section 7 are the design reference the native app started from. The native Android app takes its tokens, plates and icons from here but departs on type (Recursive for UI text, DECISIONS L19), on Today's fixed day rail with notched cards and glass (S23), and on the Today cards. Those are specified in `docs/archive/completed.md` (Type and rail, as built) and the code, and this file has not been brought in line.

Visual refinement, 2026-09-13: a smoothing pass gave the app responsive
charts, consistent controls, a full-height desktop workspace and a
recomposed Today and Plan. Those stay. Its surface treatment
(1px borders, blurred shadows, 6/10/12px radii, a logo tile) made Qala read as
a generic app rather than a Beamer sibling, and the owner had it reverted the
same day (L8). The review canvas predates both passes.

Phone visual pass, 2026-09-30 (branch `visual-update`): the owner asked for a
visual update of the whole phone app, with plates that look like plates, every
chart reviewed, consistent buttons and one vibe, and said Qala no longer has to
match Beamer (L9). The pass left `tokens.css` alone and spent that freedom on
controls, plates, charts and composition. What it changed is noted per section
below; the decisions are L9 to L11 and U14 to U19.

**The native app now wears Real Kit (DECISIONS S76, 2026-12-31).** For anything visual on the phone, `mockups/gym-punk/` and `apps/android/design/.../Kit.kt` and `KitParts.kt` win over this file. The sections below describe the web app and the earlier phone design.

## 1. Principles

1. **Serious and minimal, Beamer first.** The register is serious and minimal; the playful, cartoon-like direction was weighed and dropped (L18). Qala should look like a sibling of the owner's Beamer app: off-white ground, white surfaces, 2px borders, hard offset shadows with zero blur, 4/6/8px radii, no pills, no logo tile (the Qala Test wordmark is the brand). Cards are flat at rest and lift on hover or press. Each screen still gets one clear reading order (L1, L8).
2. **Light and breezy.** Generous space, one strong element per card, nothing dense or dark by default.
3. **One action color.** Ember marks the one thing to do on a screen: the primary button, the current stage, today's column. Everything else is ink and gray. (L3)
4. **Numbers are the hero.** Big figures in the owner's Qala Test face; everything readable at a glance mid-set with sweaty hands.
5. **Color never works alone.** Plates show their weight, charts carry labels or legends, status colors come with a word or icon.
6. **Runkeeper only where running needs it.** Big stacked numerals and the route line on run screens; nowhere else. (L2)
7. **Explain the machine.** Every adjusted number (rest, load, a planned run turned easy) shows its reason in one line.

## 2. Tokens

Implemented in `apps/web/src/theme/tokens.css`, shared by both shells. Beamer's token names and structure (Beamer `assets/styles.css` lines 13-56), ember in place of Beamer's indigo, borders and shadows derived from the neutral ink. Contrast ratios are WCAG against `--bg`; the calculations and the Runkeeper color study behind them are in `docs/research/RESEARCH-design-and-programming.md` part A (A4 for contrast).

```css
:root {
  /* surfaces */
  --bg:#f5f5f7; --bg-surface:#fff; --bg-hover:#f1f3f9; --bg-active:#e8ebf4; --bg-recessed:#f1f3f9;
  /* ink */
  --fg:#0f152a; /* 16.61 */ --fg-secondary:#4a5578; /* 6.74 */ --fg-muted:#64708b; /* 4.56 */ --fg-faint:#94a0b8; /* 2.42, decorative only */
  /* lines */
  --border:rgba(15,21,42,.10); --border-strong:rgba(15,21,42,.22); --border-width:2px; --grid:#e3e6ee;
  /* action */
  --accent:#c2410c; /* 4.76 as text */ --accent-hover:#9a3412; --accent-subtle:rgba(194,65,12,.08); --on-accent:#fff; /* 5.18 */
  /* running, progress, status */
  --run:#485cc7; --progress:#0a8078; --progress-fill:#08a49c; --danger:#b91c1c; /* 5.94 */ --success:#15803d; /* 4.61 */
  --zone-1:#3a4a9f; --zone-2:#08a49c; --zone-3:#e5c73a; --zone-4:#fb923c; --zone-5:#c2410c;   /* heart-rate zones, run screens only */
  /* notes */
  --note:#fff7e6; --note-border:rgba(180,110,0,.28); --note-ink:#8a5a00;
  /* charts (section 6): categorical, ordinal ramp, emphasis gray, low-readiness zone */
  --viz-1:#c2410c; --viz-2:#485cc7; --viz-3:#08a49c;
  --int-1:#86b6ef; --int-2:#5598e7; --int-3:#2a78d6; --int-4:#1c5cab; --int-5:#104281;
  --mark-gray:#c9ced9; --low-zone:rgba(185,28,28,.34);
  /* bar drawing */
  --bar:#9aa1ad; --bar-collar:#6b7280;
  /* shape and motion */
  --radius:4px; --radius-md:6px; --radius-lg:8px;          /* no pill radius anywhere */
  --shadow-card:2px 4px 0 0 rgba(15,21,42,.10);            /* hover and press; cards are flat at rest, except the Today hero */
  --shadow-cta:2px 4px 0 0 #4a4a4a, 0 0 0 1px #c2410c;     /* :active drops it and translates 1px 2px */
  --shadow-modal:4px 8px 0 0 rgba(15,21,42,.12), 0 0 0 2px var(--border);
  --duration-fast:150ms; --duration:200ms; --ease:cubic-bezier(0.25, 1, 0.5, 1);
}
[data-theme=dark] {
  --bg:#0b1020; --bg-surface:#121a33; --bg-hover:#18213f; --bg-active:#1f2a4d; --bg-recessed:#0f1529;
  --fg:#e8ecf6; /* 16.01 */ --fg-secondary:#aab4cc; /* 9.11 */ --fg-muted:#8a93ab; /* 6.17 */ --fg-faint:#5d6680;
  --border:rgba(232,236,246,.12); --border-strong:rgba(232,236,246,.24); --grid:#232c4a;
  --accent:#fb923c; /* 8.37 */ --accent-hover:#fdba74; --accent-subtle:rgba(251,146,60,.12); --on-accent:#0b1020; /* white would be 2.26 */
  --run:#8e9cf0; --progress:#2dd4bf; --progress-fill:#2dd4bf; --danger:#f87171; --success:#4ade80;
  --note:#2a2412; --note-border:rgba(251,191,36,.30); --note-ink:#fbbf24;
  --viz-1:#e0652b; --viz-2:#6f80e6; --viz-3:#16a390;
  --int-1:#184f95; --int-2:#256abf; --int-3:#3987e5; --int-4:#6da7ec; --int-5:#9ec5f4;
  --mark-gray:#39425f; --low-zone:rgba(248,113,113,.40);
  --bar:#6b7384; --bar-collar:#9aa1ad;
  --shadow-card:2px 4px 0 0 #2a3350; --shadow-cta:2px 4px 0 0 #3a4466, 0 0 0 1px #fb923c;   /* black shadows vanish on the dark ground */
  --shadow-modal:4px 8px 0 0 #2a3350, 0 0 0 2px var(--border);
}
```

Mirror the dark block under `@media (prefers-color-scheme: dark)` for `theme: 'system'`. Beamer's own danger and success colors fail small-text contrast, so these are darker.

## 3. Type

### 3.1 Roles (L4, L5)

| Element | Face | Weight | Size phone / desktop | Figures |
|---|---|---|---|---|
| Page title | Qala Test | 700 | 28-32 / 28-40 | default |
| Card and section title | Qala Test | 700 | 15-22 / 17-24 | default |
| Big static number: weight x reps, stat tiles, readiness, session figures | Qala Test | 700 | 24-64 | default (proportional lining) |
| Ticking number: rest countdown, "of 3:45", workout clock, live run numbers, warm-up timers | Qala Test | 700, 500 for "of 3:45" | 22-150 | `font-variant-numeric: lining-nums tabular-nums` |
| Body, buttons, controls, set rows, table cells | DM Mono | 400, 500 for labels and emphasis | 13-15 / 13-14 | DM Mono's own |
| Desktop shell UI text: nav, labels, table cells, body copy, buttons (L20, replaces L16's DM Sans) | Recursive (`--font-ui` in `theme/fonts.css`, variable wght and slnt, tabular figures; the system stack behind it covers missing glyphs) | 400, 500, 600 for emphasis | 12-13 | tabular for numerals |
| Desktop numerals, chart ticks, code: load and distance columns, axis ticks, times, LS++ | DM Mono | 400, 500 | 10-13 | DM Mono's own, tabular |
| Group labels (uppercase band) | DM Mono | 500, letter-spacing .09em | 11 | |
| Chart text: axis ticks, direct labels, legends | DM Mono | 400, 500 for the labeled value | 10-12 | tabular in axis ticks |

Qala Test has a 700 (V2 Bold) and a 500 (v1 Medium) and no italic yet; don't synthesize italics. Letter-spacing 0 on Qala Test. The dataviz guidance prefers a sans for hero figures; the owner's choice of a serif face overrides it on purpose.

A ticking number must use tabular figures: Qala Test inherits Faustina's proportional default digits (the "1" is narrower than the "0"), so a proportional countdown jiggles every second. Static large numbers keep proportional figures, which look tighter.

### 3.2 Font files

Already in the repo; copy to `apps/web/public/fonts/` at scaffold time and add the OFL texts to NOTICE.

| File | Bytes | sha256 | Source |
|---|---|---|---|
| `assets/fonts/QalaTestV2-Bold.woff2` | 29,596 | `c3cd18662bde7a0ab6d791b654793a6119a4290a3ac091d56f06f78f59f40eea` | The owner's face, made with Muse; renamed OFL fork of Faustina with the lowercase narrowed toward Alegreya and serif wedges unified on n, l, a. Build scripts in `qala-test/work/`. |
| `assets/fonts/QalaTestV2-Bold.ttf` | 75,376 | `8a3292eaa0abcbbc6c7eb789b1a70ea3ecdaa2d00c660f249fd57859010ec5a9` | same |
| `assets/fonts/QalaTest-Medium.ttf` | 75,544 | `0dcf2a16b253c1b6bbbfd9e823f8c9ee6f39f0a2ba6dc25d46c45158233f1463` | v1 Medium, TrueType for Android |
| `assets/fonts/QalaTest-Medium.woff2` | 29,932 | `3348e1e07d4df84488228fc447d9fe93de4b40a45fe94235917e07b01cf9bbf8` | v1 Medium |
| `assets/fonts/QalaTest-Bold.woff2` | 29,500 | `750b88bb25473f76189a9ab48a3baafde0b250a83341db4b6699db656c1fb5e5` | v1 Bold, superseded by V2 |
| `assets/fonts/QalaTest-OFL.txt` | 4,390 | `2d8f6a7be96a15fd2deaa8e6b5320cec6c253216b5a8f7e1becccfc51147b877` | Faustina's OFL 1.1, applies to the fork (Faustina has no Reserved Font Name) |
| `assets/fonts/DMMono-Regular.woff2`, `DMMono-Medium.woff2` | 14,820 / 14,988 | `e1896b13b2b1bb112fac2f9571bd6c40e118746e77a4511edbf43fbb41bf3e1e` / `9964608a849396bd00c4bfd7034afe03486469dcf20b4f6b8cbdfdd310369951` | copied from Beamer |
| `assets/fonts/DMMono-Regular.ttf`, `DMMono-Medium.ttf` | 32,276 / 32,732 | `ded888159a3fb1b13dc82640298ac81be9f06451e6ee63507018bae01b350e1d` / `4f619b305f7ba3d9fb33bc3aaffcae1700899969d804e11f2903b6fb155be3b7` | the two woff2 files above converted for Android with `scripts/woff2_to_ttf.py` (container change only: same 229 glyphs and tables, name table untouched). The DM Mono OFL header names no Reserved Font Name, so no rename. |
| `assets/fonts/DMMono-OFL.txt` | 4,484 | `2bada5ea45c3c63b7f1ea1f88ce9672c9e4f0c42b2c3b7378949084fe55a3066` | google/fonts |
| `apps/web/public/fonts/Recursive-slnt-wght.woff2` | 107,568 | `d091e674ca59a2d19a0206386177a74de1fd22fb9c52cd4da08a365fd59ff5c2` | OFL 1.1, arrowtype/recursive; variable wght 300-1000 and slnt -15 to 0; copied from `mockups/fonts/recursive-slnt-wght.woff2` on 2026-11-23 (L20) |
| `apps/web/public/fonts/Recursive-OFL.txt` | 4,381 | `f1e2252e4bb3f2df36cf2942441189a42082f096105ef5a6f731c76f41d951b5` | copied from the Android licenses directory |
| `assets/fonts/Faustina-qala.woff2`, `Faustina-Italic-qala.woff2` | 25,168 / 26,548 | `0ee13dc9b35cc8677a62ce1c3c545f7e43d6a075685b6aea119dd9d862bec1ac` / `7cf80a7f9a25b5a7751a518701cdde63ca2589b824dc6bad914ac72acd382c9a` | fallback; google/fonts variable wght 300-800, Latin subset with all layout features |
| `assets/fonts/Faustina-OFL.txt` | 4,390 | `2d8f6a7be96a15fd2deaa8e6b5320cec6c253216b5a8f7e1becccfc51147b877` | google/fonts; byte-identical to `QalaTest-OFL.txt` |

The Android app loads TTF, not woff2. `apps/android/design/src/main/res/font/` holds byte-identical copies of `QalaTestV2-Bold.ttf`, `QalaTest-Medium.ttf`, `DMMono-Regular.ttf` and `DMMono-Medium.ttf` as `qalatest_bold.ttf`, `qalatest_medium.ttf`, `dmmono_regular.ttf` and `dmmono_medium.ttf` (Android resource names must be lowercase, so these are copies, not links). Use the resource ids with an explicit weight: Qala Test V2's family name is "Qala Test V2", so a lookup by name would miss. Convert more woff2 files with `uv run --with fonttools --with brotli scripts/woff2_to_ttf.py FILE.woff2`.

`assets/fonts/Recursive-qala.woff2` and `Recursive-OFL.txt` were removed 2026-09-13; the Qala Test files moved up from `assets/fonts/qala-test/` to `assets/fonts/` the same day, leaving only `qala-test/work/` (build scripts) and `README-test.md` behind.

`DMSans-Variable.woff2` and `DMSans-OFL.txt` were removed from `apps/web/public/fonts/` on 2026-11-23 when the desktop moved to Recursive (L20); nothing in the web app loads DM Sans any more.

### 3.3 CSS

```css
@font-face { font-family: "Qala Test"; src: url(/fonts/QalaTestV2-Bold.woff2) format("woff2"); font-weight: 700; font-display: swap; }
@font-face { font-family: "Qala Test"; src: url(/fonts/QalaTest-Medium.woff2) format("woff2"); font-weight: 500; font-display: swap; }
@font-face { font-family: "Faustina"; src: url(/fonts/Faustina-qala.woff2) format("woff2"); font-weight: 300 800; font-display: swap; }
@font-face { font-family: "DM Mono"; src: url(/fonts/DMMono-Regular.woff2) format("woff2"); font-weight: 400; }
@font-face { font-family: "DM Mono"; src: url(/fonts/DMMono-Medium.woff2) format("woff2"); font-weight: 500; }
body { font-family: "DM Mono", ui-monospace, monospace; font-size: 14px; line-height: 1.5; }
.title, .figure { font-family: "Qala Test", "Faustina", Georgia, serif; font-weight: 700; letter-spacing: 0; }
.ticking { font-variant-numeric: lining-nums tabular-nums; }
.group-label { font-family: "DM Mono", monospace; font-size: 11px; font-weight: 500; letter-spacing: .09em; text-transform: uppercase; color: var(--fg-muted); }
```

A Settings row "Title font: Qala Test / Faustina" swaps the family for anyone who prefers Faustina.

### 3.4 Faces tried and rejected (L6)

Recursive (body and titles), Recursive oblique, Archivo condensed italic, DM Mono titles (Beamer's own), News Cycle for Trade Gothic, Alegreya for FF Scala, Noticia Text for PMN Caecilia, and Faustina as the primary. The commercial originals (Trade Gothic, FF Scala, PMN Caecilia, FF Quadraat) would each need a webfont license covering both the PWA and the Android app.

## 4. Icons (S5)

Lucide via `lucide-react` (ISC; add to NOTICE). Stroke 2 at 24px, `currentColor`; `--fg-muted` idle, `--fg` active, ember only on the one primary action. Names verified in `lucide-static`:

| Role | Icons |
|---|---|
| Tabs | `sun` Today, `calendar-range` Plan, `activity` Body, `trending-up` Progress, `message-square-text` Coach |
| Headers | `history`, `settings`, `chevron-left`, `chevron-down`, `ellipsis-vertical` |
| Day types | `dumbbell` lift, **`sport-shoe` run** (never `footprints`), `bed` rest |
| Today stages | `circle-check` check-in, `flame` warm-up, `dumbbell` lift, `sport-shoe` run (`hourglass` recover and `moon` wind down went with those stages, 2026-12-03) |
| Workout | `info`, `arrow-left-right` swap, `sticky-note` note, `pin`, `check` log set, `layout-grid` all exercises, `calculator` plates, `minus`, `plus`, `triangle-alert` joint pain |
| Warm-up | `heart-pulse` (cardio), `footprints` (a walk), `circle-check`; the tools and machines are Blender renders (5.8a), not glyphs |
| Run | `play`, `pause`, `route`, `signal-high` GPS, `volume-2` cues, `zap` guidance, `heart-pulse`, `mountain`, `timer` |
| Data and notices | `gauge`, `list-checks`, `clock`, `x` |
| Skip and status (7.18) | `sunset` break, `tree-palm` vacation, `thermometer` sick, `bandage` injured, `calendar-off` scheduling, `undo-2` Undo, `chevron-right` |

The table lists 48 distinct icons. The Android app has all of them as `QalaIcons.<PascalName>` (`QalaIcons.CalendarRange`, `QalaIcons.SportShoe`), 24 dp `ImageVector`s drawn with a black stroke of 2, round caps and joins, and no fill, so a tint recolours them. They are generated, not drawn: `scripts/lucide_to_kotlin.ts` reads the paths from `lucide-react` in `apps/web/node_modules` (run `npm install` in `apps/web` first), turns circles and rects into path data, and writes `apps/android/design/src/main/kotlin/com/qala/design/Icons.kt`. `bun run gen:android` runs it with the token generator and `--check` reports a stale file. A new icon means adding its name to the list in that script. `table-2` (the week strip's table view) is not in the table above and waits for the stats screens. Twelve of the 48 were Feather icons first and carry Feather's MIT licence as well as Lucide's ISC; both texts ship in the APK (NOTICE).

## 5. Components

Anatomy started from Beamer; phone controls scale up to a 44px minimum touch target. Shared components live in `apps/web/src/shared/ui.tsx` and `shared/plates.tsx`.

1. **Card:** `--bg-surface`, 2px `--border`, `--radius-md`, 20px phone / 24px desktop padding, flat at rest, `--shadow-card` on hover or press; the Today hero carries it at rest.
2. **Group:** one bordered container with a `--bg-recessed` header band holding the group label, optional right-side action, a 2px line under the band and 1px dividers between rows (Beamer's settings groups).
3. **Buttons:** primary is ember fill, `--on-accent` text, `--radius`, `--shadow-cta`, 52px tall on phone; the large primary is 64px with a 22px icon and is what every screen's main action uses. One primary per screen. Secondary is a 2px bordered surface button; `small` is the 40px header variant for Finish, Skip and Edit. Utility actions use neutral ink. Inputs are 2px bordered, `--border-strong` on hover, ember on focus. Both button kinds keep their `onClick` when rendered as links (fixed 2026-09-30: check-in, session finish and run save never queued their ops).
4. **Chips and segmented controls:** 4px radius chips on `--bg-active`; segmented controls (view switchers: Overview / Details, the Live run pages) are one bordered strip with the selected cell on `--bg-active`. A pressed chip fills with ink.
5. **Toggles:** square-cornered, ember when on. `Toggle` is shared.
5a. **Scale picker (U14):** every choice of a value on a scale (recovery 0-10, soreness 1-4, RPE, session effort, muscle performance, bar, theme, title font) is one `ScalePicker`: a single 2px bordered strip of 48px cells, the picked cell filled with ink (`--fg` with `--bg-surface` text), optional anchor words under the ends. Ember is never used as a selected state.
5b. **Stepper:** a big figure with two 48px bordered - / + buttons under it (weight and reps, plate target).
5c. **Tool bar:** secondary per-exercise tools as one bordered strip, each an icon with a word under it (Info, Swap, Note, Joint pain).
5d. **Flow header:** in-session screens (workout, rest, all exercises) share one header: zoom out to all exercises (or back), the session with its ticking clock, and a small Finish.
6. **Tab bar:** 72px plus the device safe area, 2px top border, a 3px ember bar above the active tab's icon. Capped to the phone shell width. Changed 2026-11-21 (S50), native phone: a floating island instead of a bar. It is 56 dp tall and fully rounded, dark, with a hairline and the hard shadow, 10 dp in from each screen edge (a touch wider than the 16 dp the cards keep). The open tab is an ember pill holding its icon and its name; the others are icons alone, and every tab keeps its name as semantics text. Nothing is drawn behind it: the shell lays it over the screen (`Modifier.align(BottomCenter)`) and provides `LocalBarClearance`, the bar's 72 dp zone plus the navigation inset (0 for the lifting flow, which has no bar, or with the keyboard up), which each scrolling screen adds to its bottom padding and the pinned bars lift by. It was dark glass over Today's film and the theme's ink elsewhere; since S51 it is the same dark glass on every screen and in both themes.
7. **Exercise note card:** `--note` fill, `--note-border`, sticky-note icon, date label, Got it / Pin / Resolved.
8. **Plates and bar are rendered in Blender (L10, L12).** After several rounds of hand-drawn SVG that the owner called fake, the plates and bar are real 3D models rendered to sprites. `assets/3d/build_sprites.py` builds the scene from scratch (1 unit = 1 inch) and renders, headless: every bumper (55, 45, 35, 25, 10 lb) in each of the seven named colors, and the 5, 2.5 and 1.25 lb iron plates (the bar was here too until 2026-12-31; see 8a). `assets/3d/pack_sprites.py` trims them to WebP in `apps/web/public/plates/` (about 0.7 MB) and writes `apps/web/src/shared/plateSprites.json`. Run: `blender -b -P assets/3d/build_sprites.py -- --out /tmp/s` then `python3 assets/3d/pack_sprites.py /tmp/s apps/web/public/plates apps/web/src/shared/plateSprites.json`. The plate has the real 17.7" bumper profile and thicknesses by weight: a high outer lip, a narrow recessed groove, a lower middle field, a raised ring round a steel hub, and raised Montserrat Bold lettering (the weight on both sides of the hub, the right one upside down, and QALA curved top and bottom), white on colored plates and dark on white and silver ones. The bar follows a standard bar: a 28 mm shaft, a collar with a seam, a 50 mm polished sleeve, a black end cap with the Q. One orthographic camera made every sprite (52 degrees round from the plate's normal, 12 degrees up), so `PlateDrawing` (`shared/plates.tsx`) places a part by moving it along the bar's axis on screen: plates stack from the collar, the sleeve is a repeated strip (a polished tube lit evenly repeats cleanly) and the sleeve is shortened so the plates stay large, with its tip drawn over the outermost plate. Inner plates show only their rims, so their weights are written beneath, skipped where they would crowd; the caption lists them all. `PlateChips` uses nearly face-on renders with the weight in HTML on the outermost chip. Colors come from `settings.plates`; a color with no render falls back to charcoal. The earlier SVG drawings are gone. Changed 2026-11-29 (S53): the 5, 2.5 and 1.25 lb plates are small bumper-style discs, not iron ones (`small_front` in `build_sprites.py`): the same rubber, rounded corner, lip, groove, field and raised ring at a smaller scale, a steel insert with a full-length bore wall at the 1 in bore so the sleeve comes out of a real hole, the weight either side of the hub (QALA only on the 5, none on the 1.25), and all seven colours, so the inventory colour shows. Sizes are as before. Blender 5.2.2 and the MCP server (`uvx mcp-for-blender`) were installed for this under `~/.local`; Montserrat is OFL (copy in `assets/3d/`).

8a. **Equipment and bar renders (L13, L14).** `assets/3d/build_gear.py` builds the foam roller, the Theragun, the bike, the rower and the treadmill from product photos the owner picked (all five redone or added 2026-12-31), and renders each once, three-quarter and in perspective, with a camera fitted to its bounding box. Soft moulded parts (the Theragun's body, the bike's frame and saddle, the rower's seat) are distance functions meshed with OpenVDB. `pack_gear.py` trims them to about 360 px WebP in `apps/web/public/gear/` and writes `apps/web/src/shared/gearSprites.json`. They are looks-like models: shape, proportions, colors and the features that make each read as itself (the roller's pillowed ribs and pads on a lime tube, the Theragun's triangle body, blue turned disc and cone head, the bike's smoked drive cover, red knob and big screen, the rower's long polished rail, grey seat and round fan, the treadmill's V stands of maple and dark bronze, fluted deck with its light strip, brass hoop and thin screen), with no brand names or logos, as the plates did with the bar maker's. A bright edge light from behind keeps the black and navy ones outlined on the dark theme. `shared/gear.tsx` shows them: `GearImage` scales one to fit a box, `GearSlot` is a fixed 64 x 44 slot so rows line up whatever an item's shape. They sit at the right of each soft tissue row and of the cardio line on the warm-up (a brisk walk shows the `footprints` glyph), beside each item under Equipment you own in Settings, and on the Body page's recovery tools. Run: `blender -b -P assets/3d/build_gear.py -- --out /tmp/g`, then `python3 assets/3d/pack_gear.py /tmp/g apps/web/public/gear apps/web/src/shared/gearSprites.json`, then `bun run gen:android-gear`; `--only treadmill` re-renders one and the pack leaves the others alone. **The bars and dumbbells (2026-12-31)** are `assets/3d/build_bars.py`: the barbell, the EZ bar, the trap bar and a pair of dumbbells, after product photos, with real cut knurling, turned chrome, weld beads and a Q or QALA where the maker's mark was. Each bar comes twice: a picture of the whole thing (`gear/barbell`, `ezbar`, `trapbar`, `dumbbells`, 900 px) and what stands behind the plates from the plates' own camera (`bar_back`, `ez_back`, `trap_back`), so all three load the same way; the EZ bar uses the barbell's chrome sleeve, the trap bar has its own. Each bar also has two finishes, black for a light ground and `NAME_silver` for a dark one (owner, 2026-12-31), and the app picks by the text colour of the palette it is drawn in (`Qala.onDark`). The picture fades in from the left, where it would run off. Dumbbells come in every weight from 5 to 150 lb in fives, `gear/dumbbells_N`, all rendered at one scale with the number on the head, because a real pair grows with its weight (owner, 2026-12-31): the heads scale by its cube root and the handle barely changes. Workout and Rest show the pair for the set's weight (`dumbbellsOf`), the size difference eased a little (`rackShare`) so a light pair still reads; a weight between, or kilograms, gets the nearest of six sizes with only the Q (`dumbbells_qN`). A lift shows the bar or dumbbells it is done with (`gearOf`, by equipment): under the weight on Workout and Rest when there are no plates to draw, on the exercise's page, in the exercise picker, and beside the plates on a Plan day for anything but a barbell. Run: `blender -b -P assets/3d/build_bars.py -- --out /tmp/b`, then `python3 assets/3d/pack_gear.py /tmp/b apps/web/public/gear apps/web/src/shared/gearSprites.json`, `python3 assets/3d/pack_sprites.py /tmp/b/parts apps/web/public/plates apps/web/src/shared/plateSprites.json --merge=bar_,sleeve,ez_,trap_`, `bun run gen:android-gear` and `bun run gen:android`. `build_sprites.py --icon` renders the app icon candidates (plates face on, angled and stacked, and ember plates carrying a route: a lap round the hub with a tail leaving it, so the route is the Q of QALA; and, on a transparent background, the red plate with one raised Montserrat Bold Q whose counter holds the hub, `icon-Q.png` filling the canvas and `icon-Q-maskable.png` inside the safe zone; and the plate itself as the Q, either the whole plate with a tail out of its rim (`Qa`) or a bumper ring with an open counter and a tail (`Qb`)) and `make_icons.py` lays them on contact sheets with the maskable safe zone (a circle of radius 40% of the icon size, per the Web App Manifest spec) drawn on.
8b. **App icon (L15).** The plate with one raised Q: Montserrat ExtraBold, stretched about 6% so its counter is round, scaled so the counter hugs a flat brushed-steel hub (radius 1.8 in against the 2 in bore), the tail left as the font draws it. The brushed look is an anisotropic metal with the grain running round the disc, because a flat mirror seen face on only reflects the studio's dark horizon and goes grey. The full icon adds the plate's own lettering, set as on the plates: QALA on the arc over the top, 45LB each side; QALA along the bottom runs into the Q's tail, so it is left off. Sizes: `icon-32`, `icon-48` and `icon-96` are the plain Q (the lettering is specks under about 128 px); `icon-192` and `icon-512` are the lettered icon on a transparent background filling the canvas; `icon-maskable-512` and `apple-touch-icon` (180) sit inside the 40% safe circle on the light ground, since a mask or iOS fills clear pixels. The old hand-drawn SVG icons are gone; the manifest, `index.html` and the service worker (cache bumped to `qala-v2`) point at the PNGs. The native Kotlin app (S7, `apps/android`) ships an adaptive icon instead of the web maskable PNG, written by `python3 assets/3d/make_icons.py DIR DIR/out --android apps/android/app/src/main/res` from the same `icon_qk_both` render. Foreground: the lettered Qk on a transparent layer, scaled so every opaque pixel sits inside the central 66 dp circle of the 108 dp canvas (about 61%, tighter than the web's 80% safe zone), at 108, 162, 216, 324 and 432 px in `mipmap-{m,h,xh,xxh,xxxh}dpi/ic_launcher_foreground.png`. Background: `#f5f5f7`, the same ground as the web icons, in `values/ic_launcher_background.xml`. Monochrome (themed icons, Android 13 and up): the launcher tints an alpha silhouette, so the layer is a plain Q drawn with PIL from `Montserrat-ExtraBold.ttf` (clean edges, no Blender run), stretched about 6% the way the 3D one is so its counter is round, and scaled to fill the same 66 dp circle (`ic_launcher_monochrome.png`, five densities). `mipmap-anydpi/ic_launcher.xml` and `ic_launcher_round.xml` hold the `<adaptive-icon>`; there is no `-v26` qualifier and there are no legacy PNGs because minSdk is 34. The application id is `com.qala.app`. The owner picked the lettered Qk for the foreground (2026-10-01). The plate lands near 48 dp on screen, where the lettering is specks and the Q carries the icon, as it does on the web under 128 px; checked at 192, 96 and 48 px under circle, squircle and rounded-square masks on light and dark grounds, and the themed layer tinted dark and light. Rebuild: `blender -b -P assets/3d/build_sprites.py -- --out /tmp/qala-icons --icon --only icon_qk_both,icon_q_mont800_snug`, then `python3 assets/3d/make_icons.py /tmp/qala-icons /tmp/qala-icons/out --ship apps/web/public/icons` for the web icons and `--android apps/android/app/src/main/res` for the launcher icon (`--android` needs only `icon_qk_both`). Qb to Qe, the other Q candidates and the ember-on-run-color G stay in `build_sprites.py --icon` as the record of what was tried.
9. **Readiness ring** (section 6.4).
10. **Timeline rail** (section 7.1).

Changed 2026-11-22 (S51), native phone: three carriers and one head, in `apps/android/design/.../Pages.kt` and `Surfaces.kt`. A screen hands one of three page frames its head, its scroll state and its content. `WashPage` puts content straight on the wash, with white cards only where something is read or filled in. `SheetPage` is a wash head over Today's cream sheet: 20 dp under the head, at least one screen high so a short page is cream to the bottom edge, a 20 dp rounded top with a white 2 dp edge, and 26 dp of air before the first row; the sheet is cream in Light and the theme's own background in Dark, 95% opaque. `GlassPage` is a `WashPage` on the glass scrim with its cards 12 dp apart. Each frame lays a `WashScrimLayer` behind the page (Board3, the heavy ramp; Soft, the light one; Glass, which lets the wash show between cards), scrolls the head with the content, keeps 16 dp gutters, and ends with `LocalBarClearance` plus 16 dp so the island floats over empty wash. `ScreenHead` is the one head: on a tab screen the kicker over a 34 sp title with its actions at the right; on a pushed screen a glass Back and a 30 sp title. It is white with a text shadow in both themes, the title may take two lines, and it is the heading TalkBack jumps to. `GlassCard` is the Glass carrier's card: a 10 dp radius and a hairline, no shadow (a hard one would show through the glass) and no blur (the wash is already a blurred still), with a header row, a body, and the chart's night panel running flush to the card's edges so the card reads as one two-tone object. Its fill and ink follow the theme: warm translucent white in Light, umber glass with white text in Dark. `SheetCard` is the card on the cream sheet, the Beamer card as before. `PinnedBar` is a bar fixed to the bottom of a page (a composer, a Save bar): the sheet colour down to the bottom edge with a soft shadow above, its content ending `LocalBarClearance` above the edge so the island floats over the bar's own colour. The other components in this list are unchanged.

## 6. Charts (S4)

### 6.1 Libraries

**visx** for every in-app chart; **uPlot** for dense or zoomable time series. Measured 2026-09-13 (npm and bundlephobia):

| Library | Version, activity | License | Size, gzip | Rendering | Verdict |
|---|---|---|---|---|---|
| visx (`@visx/shape`, `scale`, `axis`, `group`, `grid`, `tooltip`, `responsive`, `event`) | 4.0.0 (June 2026), React 18 and 19 peers | MIT | shape 10 KB, scale 17 KB, axis 15 KB; import only what's used | SVG primitives as React components on d3 scales | **Chosen.** Low-level enough to hit every rule below exactly (outlined planned bars, 2px gaps, rounded data ends, today's highlight band) with CSS variables straight in the SVG, typed, tree-shakable. Avoid `@visx/xychart`, which pulls in react-spring. |
| uPlot | 1.6.32, commits September 2026 | MIT | 21 KB, no dependencies | Canvas | **Chosen for time series** past about 2,000 points or needing zoom and drag: a run's pace, heart rate and elevation at 1 Hz; multi-year e1RM and calibration residuals on the desktop. |
| Observable Plot | 0.6.17 | ISC | 125 KB | SVG grammar, not React | Rejected for the app; fine for one-off analysis. |
| Recharts | 3.10.1 | MIT | 144 KB | SVG component config | Rejected: its defaults fight the mark rules and it is six times the size of what visx needs. |
| ECharts | 6.1.0 | Apache-2.0 | 359 KB | Canvas or SVG with its own theme system | Rejected: size and a second theme system. |
| Chart.js with react-chartjs-2 | 4.5.1 | MIT | not measured | Canvas | Rejected: uPlot covers canvas time series smaller and faster. |
| Nivo, Victory, MUI X Charts, Unovis | current | MIT / Apache-2.0 | | | Not needed; MUI X also requires Emotion. |

Code lives in `apps/web/src/shared/charts/`. The plate drawing and the readiness ring sit there too since they share scales and tokens, though they aren't library charts.

Changed 2026-11-22 (S51), native phone: the Android app draws every chart on Compose Canvas, in `apps/android/app/.../charts/QalaCharts.kt`, and Vico (3.3.x, DECISIONS S10 and S42) is out of the build. The table above is the web's choice and stands for the landing page and the desktop shell, which keep visx and uPlot. Board 3's curve needs a custom monotone interpolator (Fritsch and Carlson) whatever draws it, and Canvas already drew the ring, the donut and the run series, so one drawing path replaces two. The table view and TalkBack sentence of D16 stand: every numeric chart is still a `ChartCard`, which keeps both.

### 6.2 Rules (from the dataviz method)

- Pick the form by the job; a single number is a stat tile, not a chart. No pies except a part-to-whole of at most 6 segments, and prefer a stacked bar.
- Bars at most 24px thick with a 4px rounded data end and a square baseline; a 2px surface gap between touching segments; lines 2px with round joins; markers at least 8px with a 2px surface ring; gridlines 1px solid `--grid`; never dashed, never a second y-axis.
- A legend for two or more series, plus selective direct labels (today, the latest point, the extreme); never a number on every mark. Text uses ink tokens, never the series color.
- **Done versus planned:** done load is filled; planned load is a 2px outline in the same series color. **Today** gets an `--accent-subtle` band, a 2px ember outline and a short ember label.
- Every chart has a table view built from the same data, tap or hover tooltips with at least a 24px hit area, and keyboard focus that shows the same as hover.
- SVG charts use `var(--token)` directly, so theme changes need no re-render. uPlot draws on canvas, so its wrapper resolves the tokens with `getComputedStyle` at mount and re-creates the plot when the theme changes.
- Measure chart width with the shared `Plot` component and draw in CSS pixels.
  Resizing a card must preserve text and stroke sizes. Legends wrap in normal
  document flow outside the SVG; labels get dedicated gutters. Trend lines use
  monotone interpolation through the recorded samples. Dense charts preserve
  missing-value gaps and observe their container's size.
- Palettes are validated with the dataviz script in both themes before use:
  - Categorical (time split: warm-up, lifting, rest): light `#c2410c #485cc7 #08a49c` on `#ffffff` passes every check (worst adjacent CVD delta E 20.6); dark `#e0652b #6f80e6 #16a390` on `#121a33` passes (worst adjacent CVD delta E 15.2).
  - Ordinal (intensity zones): one-hue blue, light `#86b6ef #5598e7 #2a78d6 #1c5cab #104281`, dark `#184f95 #256abf #3987e5 #6da7ec #9ec5f4`, both pass `--ordinal`.
  - Emphasis: `--mark-gray` for context with ember for the point of the chart.

Changed 2026-11-22 (S51), native phone: the Android charts follow board 3's language, and that overrides parts of the rules above. Dashes are allowed for a reference line and for nothing else (this reverses "never dashed"), and the line carries a mono label ("start 282", "avg 76"). A line is white and 2.6 dp over a teal fade, with one baseline, no gridlines and no y-axis; this replaces the 1px `--grid` lines and the 2px line. The value sits on every bar's cap, an exception to "never a number on every mark". The latest point is an ember dot with a white ring and a "now" label; the film's ember (#E0652B) means now and teal means done. A chart always sits on a dark ground: the night card (#1C120C), a glass card's night panel, or the scrim. Chart text is the mono face in white at an alpha, not an ink token, and every chart colour is fixed, so a chart looks the same in Light and Dark and the two-theme palette check above has one case to cover on the phone. The table view, the TalkBack sentence and the Table toggle (44 dp each way at least) stand.

### 6.3 Chart catalog

Changed 2026-11-18 (S46): Session complete's time split is a donut, not a stacked bar or columns: the total in the middle, Warm-up, Lifting and Resting in viz1, viz2 and viz3 with a legend of minutes and percent, and the Table toggle kept. A warm-up that was not measured is left out and the others keep their colours. Ramp-set rests count as Warm-up, not Lifting.

| Chart | Where | Form | Library |
|---|---|---|---|
| This week | Today hero, landing | seven-day strip: one bar per day, height the day's load, fill the part done; done teal, today ember on an `--accent-subtle` band, later outlined, rest a dash; a lift/run/both/rest glyph and the day letter under each; a caption naming the tapped, hovered or focused day (today by default) and a week total line (U13) | HTML/CSS, no plotting library |
| Load zoom | desktop Overview | one chart that zooms Day, Week, Month and Block (U27), flat on the lede card and opening at Month, which is four whole weeks: the one before the focus week, the focus week and the two after. A day stacks teal lift load under muted steel-blue run load (U25); the planned part is a tint inside a hairline, the part done is filled, a week still to come is hatched with nothing filled, rest is a dash. One y-scale from Day to Month; Block rescales to the largest week. No glyphs, no wash columns, no inspector headline, no week totals: today reads through a frosted chip over its column and its letter reversed out of an ember square, and hovering (or tapping, which pins) a slot lifts its bar and shows a frosted tooltip naming the type with labeled numbers. A ruler of week names and dates sits above and its names move the focus; the focus week is at full strength while the others go quiet at Month. Bars are 48px at most at Day and Block, 28px at Week and 18px at Month (wider than 6.2's 24px, which left a lone day or six columns sparse). The picker sits on the Overview title row and the title names the view. The table view follows the level. Motion in 6.5 | hand-built SVG on `Plot`, HTML overlay for the glass |
| Readiness ring | Today hero | ring meter out of 100 with average and low markers (6.4) | visx `Arc` |
| Readiness, last 7 days | Body | line with markers by weekday, today's value as a headline, average and low as hairlines | visx |
| Where the time went | Session complete | one stacked horizontal bar, categorical | visx |
| Sets by muscle | Session complete, Progress | horizontal bars, earlier this week in gray with today in ember, the 10-20 weekly target shaded as a band, each bar ending with its total | visx |
| Main-lift e1RM, recent | Session complete, Progress | 2px line with markers, today's point in ember, tested 1RMs as diamonds, the latest value and its change as a headline, dates or weeks on the axis | visx |
| Main-lift e1RM, full history | Desktop graphs | the same encoding with zoom and drag | uPlot |
| Reps by intensity | Session complete | one stacked bar, ordinal ramp, NL85 as the headline figure with a bracket over the 85%+ segments, counts in the legend | visx |
| Reps at 85%+ vs block target | Progress | bullet bars with an ember target tick | visx |
| Fatigue by muscle | Body | bars split lifting and running | visx |
| Running fitness | Progress | sparkline | visx |
| Splits | Run summary, desktop run detail | each mile as its difference from the run's average pace: a bar right of the center line is faster, left is slower, labeled in seconds next to the pace (U17). Bars from zero made 8:58 and 9:11 look the same and the slowest mile the longest bar | HTML/CSS |
| Pace, heart rate, elevation | Run summary, desktop run detail | synced time series | uPlot |
| Fitness and fatigue curves, calibration residuals | Desktop graphs, calibration | time series | uPlot |

Changed 2026-11-22 (S51), native phone: every chart the app draws is Canvas, in five forms. `LineChart` is the white line over a teal fade with a baseline and the dated labels under it, an optional dashed reference line (the e1RM's start, the readiness 28-day average, the weight's 7-day mean) and the latest point as the ember dot with its "now" label; it draws the main-lift e1RM, readiness over 7 days and body weight. `ColumnChart` is bars with rounded tops from one baseline and the value on each cap, and it can make the latest bar ember so this week stands out among earlier ones; it draws sets by muscle. `Donut` is the time split as a segmented ring: arcs with 4 degree gaps from 12 o'clock, lifting in ember, warm-up in teal and resting in white at 35%, the total in the middle and a legend beside it. These colours replace the viz1 to viz3 of the 2026-11-18 paragraph above; a warm-up that was not measured is still left out. `ReadinessRing` is in 6.4. `RunSeries` is pace, heart rate and elevation as three stacked panels on their own scales, each pixel column keeping its minimum and maximum so a spike survives the thinning, with one crosshair that starts at the middle and moves by touch, its values in each panel's header; pace is drawn faster-is-higher.

### 6.4 Readiness ring

`readiness` (0-1 from PLAN 6.2) x 100, drawn as a ring. The track is `--bg-active`; the low zone from 0 to the low line is a thin `--low-zone` band just outside the track, like the red zone on a gauge (changed 2026-09-30: tinting the track under a slimmer arc showed as pink edges around the value); the value arc fills the track width and is round-capped, `--progress-fill` at or above the low line and `--danger` below it with a "low" word next to the ring. A dark tick marks the owner's 28-day average; a red tick marks the low line at `mean - 1.5 SD` of the same window (the z <= -1.5 flag in PLAN 6.2). A check-in with PRS <= 4 counts as low whatever the number. Until 14 check-ins exist, the average tick is hidden and the low line sits at 50 (assumption). A two-line legend under the ring: "your avg 76", "low under 64".

Changed 2026-11-22 (S51), native phone: the ring is `ReadinessRing`, on Canvas, on a dark ground. It is a white track at 22%, a teal arc from 12 o'clock for the score, the score in the middle with "of 100" under it, and one white tick across the track at the 28-day average, named beside it ("avg 76"); with no average yet the tick is not drawn. It draws no low zone, no red low tick, no danger arc and no "low" word, so the paragraph above describes the web ring only. The ring has a TalkBack description and no table (D16).

### 6.5 Load zoom motion (U27)

The camera is `{z, anchor}`: z is continuous from 0 (Day) to 3 (Block) and every frame is a pure function of the block's 42 days and the camera (`frame()` in `logic/loadZoom.ts`), so there is no path interpolation and piece keys stay stable. A day is up to two pieces, lift under run, and a piece keeps its key from Day to Block.

- **Pieces move, they do not turn into other things.** 0 to 1: a day's lift and run pieces sit 96px apart, slide together and the run rises onto the lift. 1 to 2: the window widens from 7 to 28 days and nothing changes height. 2 to 3: the window widens to 42 days, each week's lift pieces rise into a stack (Monday at the bottom) and its run pieces into a stack above all of that week's lift, and the y-scale grows with them so the stack always fits. Then the stacks slide into the week's column and crossfade into the week's two pieces in the last 10%. A week's column is literally its days added up by type. Pieces rise first and slide second, so no two pieces overlap in flight (a test samples the whole zoom).
- **Top edge.** A piece's top hairline and rounded corners fade out as another piece covers it, so a stack has one rounded top.
- **Glass.** Today's chip and the tooltip are HTML over the SVG (backdrop-filter needs an element). The chip hides when today's week is not the focus week and fades before an edge instead of being clipped. The tooltip aligns to an edge it would otherwise leave.
- **Picker.** About 380 ms per level crossed, 900 ms at most from Day to Block; a jump passes through the levels in between. Easing is `easeOutQuart`, `1 - (1 - t)^4`, which `--ease` (`cubic-bezier(0.25, 1, 0.5, 1)`) closely matches, so JS and CSS motion feel the same. The title changes at once and fades in over 160 ms; it never crossfades, so the heading the page is labelled by is never two things.
- **Gestures.** z follows the fingers with no easing and eases to the nearest level in 240 ms on release. A pinch maps the distance ratio to z (1.8x per level). A retarget mid-tween starts from the current z.
- **Reduced motion.** The global rule in `index.css` does not reach a requestAnimationFrame tween, so the hook asks `matchMedia("(prefers-reduced-motion: reduce)")` itself; with it on, the picker and a pinch snap to a level with no tween. The hover lift, the tooltip and the title fade turn off in CSS.
- **Input.** Two pointers pinch, one pointer swiping horizontally pans (a step is a day at Day, a week at Week and Month, fixed at Block), ctrl-wheel or a trackpad pinch zooms, shift-wheel or horizontal wheel pans, and a plain wheel is never taken. The plot is one focusable stop: left and right move the inspected day (a week at Block), `-` and `+` change level, Escape unpins. The toolbar's week switcher and the ruler's week names move the focus through all six weeks.
- **Screen readers.** The chart's `aria-live` line updates only when a level settles or the inspected slot changes, never per frame.

## 7. Screens

Sample numbers below match the mockups: Sunday, Strength block 2 week 3, Lower A, squat 3 x 4 at 245 lb, reference 1RM 280, quads rated 4, readiness 72.

### 7.0 Navigation (U1, U2)

Today, Plan, Body, Progress, Coach (decided 2026-09-13). Settings and history are header buttons. Starting a lift or run happens from Today or a Plan day; there is no Start tab.

Changed 2026-11-21 (S50): on the phone the tab bar is a floating island (section 5, item 6).

Changed 2026-11-22 (S51), native phone: the tab screens lose the wordmark bar, and History and Settings are reached from Today's two icon buttons instead of a header on every tab. One frosted wash (the S49 still) sits behind every screen except Today's film, and a screen puts its content on one of three carriers by what you do on it (section 5 has the components). Wash, for doing: Check-in (7.3), Warm-up, Workout and Rest (7.4 to 7.6), All exercises (7.7), Session complete (7.8) and the run screens (7.14). Sheet, for reading or asking: Today (7.1), Plan and the Plan picker (7.2), Coach (7.11), Plates (7.12), Settings (7.13) and History, which has no section of its own (Plan's See what you did opens it). Glass, for comparing numbers: Body (7.9) and Progress (7.10). The owner chose Body on Glass, Run summary on Wash and History on Sheet. The wash, the night panel behind a chart, the island and the glass controls are the same in Light and Dark; the sheet, the white cards and the glass follow the theme. Every screen has one head, which scrolls with the content: the kicker over a 34 sp title with its controls at the right on a tab screen, a glass Back and a 30 sp title on a pushed screen. The scrim over the wash has three ramps: the heavy one (board 3's) where a chart or text is drawn straight on the wash and under a sheet head, a light one where only cards and glass controls sit, and a glass one that lets the wash show between cards. The hand-over (7.1) also runs for Check-in, Run, History and Settings when they are pushed from Today, and in a quicker form (200 ms a half) for Back to Today and a tab to or from it; every other move between two wash screens is a fade with a 20 dp rise over the stationary wash, and Back sinks the old screen away (2026-11-24, owner: transitions were jarring).

### 7.1 Today (U3)

Layout: a branded utility header, date and block week above the page title, a
52px timeline rail with a 16px gap, the stage card to its right, and the tab bar.

**Timeline rail.** The day's stages in order: check-in, warm-up, lift, run, each with its planned time. Stages without a planned item are skipped; a rest day shows the check-in alone. Recover and wind down were stages until 2026-12-03 and are on the Roadmap to decide again (DECISIONS U10). Done stages are teal with a check; the current stage is a larger ember node with the CTA shadow; later stages are outlined. A vertical flick on the rail or the card moves between stage cards to preview what's next or look back; small chevrons at the rail's ends show it scrolls. It snaps back to "now" after 10 s idle (decided; DECISIONS U9) and advances on its own when a stage completes (warm-up done, session finished, run saved) or its planned time passes.

**Hand-over (S49).** Start warm-up and Resume workout do not cut. A softened still of the film fades in over Today (325 ms, paint alpha only, no layer above the video), the shell swaps to the flow under it, and the still fades out to the flow's wash (another 325 ms) as its content fades in and rises 20 dp. Each half starts a frame after the last composed, so a heavy screen (the check-in) arrives under the whole still and its fade is not eaten by the frame that built it. With system animations off, the swap is instant.

**Stage cards.** One hero card per stage, with a card shadow so it reads as the thing on screen:

| Stage | Card |
|---|---|
| Before the lift ("Now · warm-up, then lift") | Title from the program day plus a nickname from its first main lift: "Lower A · Squat day". Left: the top set and one reason line ("A little under your average, so squat holds."). Right: the readiness ring and its legend. This week's load with today outlined and labeled. A warm-up and lift time strip. The large Start warm-up button. Below the card: "Then: Easy run · 3.0 mi · 6 pm". |
| After the lift ("Now · recover"; not built, the stage is gone, see the Roadmap) | "Lift done", three figures (58 min, 20,420 lb +6%, 1 PR), this week's load with today's lift now filled and the run still outlined, one recovery line, the large "See session" button, a secondary "Run earlier instead". Below: "Next · in 9 h 40 m · Easy run". |
| During a run | Hands off to the run screens (7.14); the rail shows run as current. |
| Evening ("Now · wind down"; not built, the stage is gone, see the Roadmap) | "Day complete", today's totals (lift minutes, run miles, load), the full week, tomorrow's plan ("Monday · rest day"), the sleep target, the large "See day summary" button. |

The current phone lift/warm-up card refines the original before-lift composition:
day title, top-set figure, readiness score and reason, duration, primary action,
then the next run. The ring and the week strip live in a full-width expandable
"Readiness & weekly load" section beneath the action. This avoids squeezing two
chart columns beside the rail.

Build, 2026-09-30: composition unchanged. Stage cards share one title style and no longer nest a bordered tile grid; after the lift and in the evening they show three figures in a row. The preview label has a Back to now button. The disclosure reads "Readiness and this week" with a chevron. The secondary under the hero is Run first instead. The evening card names tomorrow's actual session (Upper A) rather than a rest day.

Decided 2026-11-13 (D34): when a half-logged workout draft exists, the hero says "Resume workout".

Changed 2026-11-19 (S48): on the phone, Today is a film and a drawer, not a rail beside cards. A muted loop with a 1960s Super 8 look (faded warm colour, soft grain, a faint flicker, a vignette) fills the screen under the status bar and the tab bar, which is dark glass over it. The head (weekday and kind of day, the title, the preview bar) sits on the film with History and Settings as two white icon buttons at the top right. The day is a vertical list of six dots at the left while the drawer is closed, and a row of the same dots once it is open. The hero for the stage being looked at is white on the film: kicker, title, a meta line, and for a lift or a run a big figure with its unit and, for a barbell lift in pounds, the plates of one side with their shorthand. Under it the action block holds the stage's lines and its button. The cream drawer has three stops. Closed shows the top of the next run and readiness cards. Half shrinks the hero above it and pins the action block at its top, with the cards below. Full docks the hero into a dark now card under a day card holding the row, with the action block and the cards following, and the cards scroll. One drag moves everything together; nothing pops. Back closes the drawer in one press. A window under 480 dp high gets one scrolling column instead.

Surface (S51): Sheet, over Today's film. Today is the one screen with no wash. The hand-over above also runs for Check-in, Run, History and Settings when they are pushed from Today (Claude's call), and in a quicker form for Back to Today and a tab to or from it; the move between two wash screens is a fade and rise (2026-11-24).

### 7.2 Plan (U4)

Header: block name and periodization, `< Week 3 of 6 >` with arrows, a thin strip of the block's weeks (done, current in ember, deload lighter). Day tabs Monday to Sunday with the date and a glyph (`dumbbell`, `sport-shoe`, `bed`), the selected day underlined in ember. Below: day title and length including warm-up, the Start workout button, Overview / Details. Overview is a two-column grid of exercise cards (name, sets x reps x load, a note icon when a note is waiting, a chip such as "+1 set"). Details lists the warm-up, every set, and the day's run.

Changed 2026-12-02 (S58): under the day card, when the selected day is today or earlier, two secondary buttons side by side, `+ Workout` and `+ Run` (only `+ Run` with no program). Future days have none. `+ Run` on today goes to the run start; on a past day it opens a sheet (Run: distance and minutes, Save run). `+ Workout` opens a sheet (Workout) listing the program's days, a row each, the name bold; on a past day it opens the lifting screens with no warm-up stage or rests and saves at noon of that day. The sheets sit over the whole page and clear the tab bar. The plan picker's Start step has a Training days strip (the Settings one) with a line saying how many days and which.

Build, 2026-09-30: each day carries its own exercises (the cards used to repeat today's workout on every lift day), and the sample week matches the Today strip's days and statuses. Day tabs show the date and a done check, a skipped day is struck through. The block strip numbers its weeks with D for the deload, and the arrows and strip change the week shown. Start workout is the primary only on today; a done day offers See what you did and a later day Do this today instead. Overview is the exercise grid and Details the set list (they were swapped).

Build, 2026-10-13 (native phone, `apps/android/.../plan/`): the week switcher, a tab for each day (picked tab is ink like every picked cell, today's name in ember, a done check, a skipped day struck through with its reason's glyph), the day's own card and the week summary. Any week is laid out by `PlanCompute` from the same `Schedule` Today's strip reads, so this week matches it day for day; an earlier week is what the records say, a later one (eight ahead) is projected forward. A day not yet lifted shows what the program prescribes now (LS++ moves the loads when a session finishes, so a later day says "loads are what the program holds now"); a done day shows what was lifted. Today's button on Plan is Today's own: whatever stage the day is on (Check in, Start warm-up, Start workout, then Start run), read from `TodayModel`, with a line saying the lift comes after when it is not next. It is the one ember button and only on today; a run-only day has its own Start run. A done day offers See what you did, which opens History. A skipped day names its reason, whether it shifts the plan and which day the lift moved to, and the week line counts done, skipped and shifted days. No block name, week-of-6 strip, deload line or minutes: a program is a rotation of days and nothing supplies a block or a length, so the head says "gzclp, 4-day rotation". Not built: Do this today instead, Skip this day and Undo skip, opening a session in History rather than History itself, per-exercise notes and the "+1 set" chip.

Changed 2026-11-29 (S52): a horizontal swipe on the week area at the top (the week switcher, Back to this week and the day pills) moves one week back or forward. The block follows the finger at a third of the distance and springs back on release; past 48 dp a drag left is the next week and a drag right the one before, and both stop at the ends of the plan. The arrows stay for TalkBack, and the pills still take taps.

Surface (S51): Sheet, a wash head over the cream sheet. The Plan picker (DECISIONS S44), pushed from Change plan, has no section of its own and is a Sheet screen too.

### 7.3 Check-in

Title "How are you walking in?". Recovery 0-10 as a row of buttons with anchors. Soreness 1-4 for each muscle today's session trains, with when it was last trained and the four meanings. A free-text line; the coach turns it into removable chips ("Sleep 6 h", "Left knee: watch"). On a rest day, the card also surfaces a suggested mobility/recovery line (foam roller, Theragun, stretching) drawn from soreness answers and owned equipment — a tip, not a tracked stage (DECISIONS U10; see docs/CONTEXT.md's "mobility" entry for how this differs from the warm-up's mobility block). Continue to warm-up.

Build, 2026-09-30: recovery and soreness use the scale picker; each muscle shows the meaning of the picked value in place of a hover title. On a rest day the button saves the check-in and returns to Today instead of opening the warm-up.

Surface (S51): Wash, with white cards only where something is filled in. It is pushed from Today, so it has a glass Back and takes the hand-over.

### 7.4 Warm-up (T6, T7)

Four numbered groups from PLAN 6.7, each with a duration: General (the machine, pace, a timer, and why it's 10 minutes today), Soft tissue (muscle, tool, time, a check each, and why: "Sore (4): 2 min, no Theragun"), Mobility (drills and reps), Ramp sets (step, load, reps, plates per side as chips, rest; an extra step labeled "extra step: quads sore"), ending with the work sets and their plates. A footnote marks coach-practice rules. Start workout; Skip in the header.

Changed 2026-12-02 (S59): on the Workout page the open warm-up step is the open set. Kicker `WARM-UP SET n OF m · r REPS` in ember, the step's weight as the big figure with no steppers, the loaded sleeve and per-side numbers under it (`Empty bar` for the bar step), the row outlined in ember, and the log button `Log warm-up set n` with a `Finish warm-up` glass button under it. Logging opens Rest like a work set. Finish warm-up, the last step or a tap on a work set returns the page to Set 1 and its logger.

Changed 2026-12-03 (S60): the open warm-up step opens in place inside a dark ramp card (no ember on it, S67) above the work sets, with the big weight, minus and plus and the loaded bar in the row; the other steps are one line each with their plates. `Skip` in the card header replaces the Finish warm-up button. The work set's weight is the hero over the card only when no warm-up step is open; it comes in as the card folds to a `Warm-up sets` line.

Build, 2026-09-30: four numbered step cards with their times. Soft tissue and mobility items are check rows. Ramp sets show load, reps, plate discs and rest per row, the extra step flagged in ember, and a closing work-sets row.

Changed 2026-11-18 (S45, S46): three steps. Easy cardio has a countdown (the planner's minutes, -1 min and +1 min, a Start cardio button, a buzz at zero) that keeps counting when the screen is left; Soft tissue and Mobility are check rows. The Ramp sets step moved into the workout (7.5). Looking at the warm-up opens nothing; the first action opens the draft and the ongoing notification, and the countdown, the ticks and the warm-up clock are kept in it. The Workout header's Warm-up button comes back here and Back returns to the workout.

Changed 2026-11-20 (S49): the screen sits on the frosted wash, white on dark glass. The head is a glass Back, the kicker over "Warm-up", All exercises and Skip. Each step carries its own node on the rail: easy cardio is the open one in ember with the 100 sp clock, "-1 min" and "+1 min" on glass and "of 8:00" beside them, Start cardio under them and what the cardio is under that; Soft tissue and Mobility are white cards with numbered nodes beside their titles, and the rail ends on a Lift node. Start workout sits on the wash with no bar behind it.

Surface (S51): Wash (since S49).

### 7.5 Workout: one exercise (U5, T9, T10)

Top: collapse, day name and the ticking workout clock, Finish. A segmented progress bar, one segment per exercise, filled per completed set, the current one outlined. "Exercise 1 of 6 · Set 3 of 3". A returning note card when one is waiting. The exercise title and last time's sets. The logging card: weight x reps as big figures with -/+ steppers, plate shorthand chips and a calculator button, RPE chips 7-10 in half steps. Actions: Info, Swap, Note, Log set (primary). A rest preview and the next exercise. "All exercises" and a swipe hint.

Build, 2026-09-30: flow header (all exercises, session clock, Finish). Progress segments fill per completed set and are buttons that jump to that exercise. Weight and reps are steppers; the plate discs and shorthand open the calculator; RPE is one scale strip with "3 in the tank" and "max" anchors; Log set is the large primary. The coach banner says "Coach suggests" with Use 240 while pending, and "Coach adjusted today" with Use engine once applied; accepting moves the weight. Info, Swap, Note and Joint pain sit in a labeled tool bar under the card, and Prev / Next buttons name the neighbouring exercise.

Decided 2026-11-13 (D33, D34): prescriptions round to what the saved plate inventory can load (207.5 lb with no 1.25 lb pairs shows 205), lb only. With Automatic rest off, the set row offers a tap-to-start rest. A failed save shows a message and keeps the draft.

Changed 2026-11-18 (S45, S46, S47): the header has a second line, a Warm-up button and, while a rest runs, a "Rest 1:42" pill (then "Rest +0:12") that opens Rest. Each exercise lists its ramp sets, W1 to Wn, above the work sets, lighter: weight, reps, the plates of one side as small faces and the ramp's rest; a tap ticks one and starts that rest. In the open set's logger the loaded sleeve (96 dp, fixed) sits under the weight figure with the per-side numbers on a line beneath it; its plates slide on and to place, the last plates stay until the new ones are ready, and the figure and its unit are separate texts, so stepping the weight moves only the plates. A done set that was edited shows a check and "Saved" for a second after Save (or after moving off it) and the logger goes back to the open set. A set a grind lowered says "lowered after a grind"; a dropped one reads "dropped" and is muted.

Changed 2026-11-20 (S49): the segments and Prev and Next are gone. The rail down the left edge has the warm-up (done) first, then one node per exercise with its name under it; it is the way to another exercise (tap, or drag along it), and each node says "Back Squat, 2 of 3 sets done". The weight is the hero on the wash: glass minus and plus either side of the 76 sp figure, the loaded sleeve with a short stub of bar under it and the plates' numbers under that. They and the exercise's name stay put while the card of ramp rows, set rows and the open set's reps and RPE scrolls beneath; on a page under 560 dp high the hero is the compact one, and under 400 dp the whole page scrolls. The open set's row is outlined in ember. The Rest pill is an ember outline on dark glass.

Changed 2026-11-24 (owner: the card of sets scrolled up into the weight with a hard edge; Claude's calls on how to fit it): the page is one view where it can be. The Warm-up button is the first of three icon buttons in the header (the second line is gone) and the header says the day and the time in, not the program's name. The rest pill sits at the right of the exercise's name. The "Exercise 1 of 3" kicker is gone (the rail says it) and the hero is the compact one under 680 dp of page. The open set's editor is shorter: Reps on one line with its label at the left, one RPE line (what the pick means, or what is asked), then the strip; the joint-pain flag is a 44 dp icon at the right of the open set's row. The ramp folds into one line ("Warm-up sets, 2 of 3 ticked") once a work set is logged, and a tap opens it; rows other than the open one are 40 dp high. What still does not fit scrolls under a fade at the top and bottom of the card, never a hard edge. The weight figure is also a box: a tap selects it and the number is typed (Done keeps it, to a tenth, 0 to 2000).

Changed 2026-11-29 (S52): the Rest pill counts down and is gone at zero (there is no "Rest +0:12"). The loaded sleeve's end is clipped to the bore in the outer plate, so the steel comes out of the hub and is not drawn across the plate. The drawing hangs from the top of its box with the plates at the same size, and its box is as tall as the fullest sleeve needs (the deepest plate at the sleeve's full length along the slope, plus the floor), so the per-side numbers under it start below the lowest point the plates can reach, whatever is on the bar, and stepping the weight moves only the plates. That costs about 14 dp at the 96 dp sleeve and 7 dp at the compact 48 dp.

Surface (S51): Wash (since S49).

### 7.6 Rest (T8, T10)

The workout top bar stays. "Back Squat · set 2 logged: 245 x 4 @ 9". The countdown as a ticking figure with "of 3:45", a progress bar, Ready early and +30 s. The next set's load as the plate drawing ("Same as last set" or the change instruction). "Why 3:45" lists base, pace, effort, readiness adjustments with their seconds. A card for the change to the next exercise ("After squats: RDL 205. Take off 45 and 10, add 35 each side.").

Build, 2026-09-30: the bar runs down as time passes. Ready early is the primary and becomes Start set 3 at zero, with +30 s beside it (the separate Next set button is gone). The next set's load sits on its own card with the loaded bar. Why 3:45 is a ledger: base, each adjustment with its seconds, the total. The plate change after this exercise is its own card with before and after discs.

Decided 2026-11-13 (D34): when a rest ends with the app in the background, a notification fires; the haptic stays for while Rest is showing.

Changed 2026-11-18 (S45, S47): the countdown is the app's, not this screen's. A short buzz and soft tick come at T minus N (Off, 10, 15 or 30 s), the end buzzes, and at zero the app moves to Workout with the next set open while this rest stays open, so the clock reads "+0:12" here and in the pill until the next set is logged. The next set's plates are the loaded sleeve with the per-side numbers under it. The ledger sums its rows against the cap: a row that crosses it shows the part that fit, rows after it are greyed, unsigned and marked "at max", rounding and "Raised to the minimum" are rows of their own, and when a grind lowered or dropped sets a "Load adjusted" card says what changed and why.

Changed 2026-11-20 (S49): the screen sits on the wash. The logged line, the 104 sp clock, "of 3:45" and the 12 dp bar are white on it; the next set, the load adjustment and the ledger are white cards, and +30 s and Ready early sit on the wash with no bar behind them. The rail is a display here, with the hourglass on the open exercise.

Changed 2026-11-29 (S52): the rest ends itself at zero. The figure only counts down and the primary always reads Ready early (the "Start set 3" label and the "+0:12" figure are gone); at zero the buzz and the jump to the workout stay, and Rest goes back to it, also when the app returns to Rest after the zero passed in the background. The rest stays in the draft, unseen, until the next set is logged, and the time past the end then counts as rest, less what that set takes itself (15 s and 4 s a rep). A tap on the ongoing notification opens Rest only while it is still counting down. The next set's sleeve is the one drawing of 7.5 (bore clip, hung from the top, room for the fullest sleeve), with "Per side" and the numbers under it.

Changed 2026-12-02 (S54): a superset. An exercise in a pair has an ember `SUPERSET · ROUND 2 OF 3` kicker above its name and the pair under it (`Lateral Raise ⇄ Bicep Curl`, the open one in bold). The log button reads `Log · then Bicep Curl`; logging goes straight to the partner with no Rest, the hint line says `Now · Bicep Curl` for a moment, and the page slides to it. The rail joins the two nodes with a 5 dp ember bracket where it draws the plain line. After a round Rest shows `Round 2 of 3 done` in ember above `Next · Lateral Raise`, and its length is the plan's own timer. A normal exercise shows none of this. Plan and All exercises are unchanged. S56: the Finish sheet and the end of All exercises offer Add exercise (a sheet with search, equipment, sets and reps).

Surface (S51): Wash (since S49).

Changed 2026-12-31 (S77): the header's Warm-up button is gone. The way back to the warm-up is its card in All exercises, or its stop on the rail.

### 7.7 All exercises

The zoomed-out view: warm-up done, then a two-column grid of exercises with set dots, the current one outlined in ember; tap to jump. Doing them out of order is fine and history keeps the actual order.

Build, 2026-09-30: flow header with a way back, the warm-up line, then numbered cards with a box per set; the current exercise has the ember border.

Surface (S51): Wash. S49 left it in its plain look; S51 puts it on the wash with the same head as the rest of the flow.

Changed 2026-12-31 (S77): the first card is the warm-up, the width of both columns and set like an exercise's: its name in capitals and "Cardio · soft tissue · mobility", no icon. A tap opens the warm-up (7.4). It is left out when "Build a warm-up" is off and for a lift logged for a past day.

### 7.8 Session complete (U6)

Top to bottom: title ("Lower A, done"); four stat tiles (duration, volume, hard sets, PRs, each with a delta against the same session last time); where the time went; sets by muscle this week; the main lift's e1RM over 8 sessions; reps by intensity with NL85; the exercise list with volume delta chips; two quick questions (per-muscle performance, session RPE); the day's run handoff; Finish.

Build, 2026-09-30: exercise rows carry a volume delta badge. The performance question uses words (Beat it, Hit it, Barely, Missed) on the scale picker, session RPE has CR-10 anchors, and the run handoff is the last card with Finish session.

Surface (S51): Wash. Its charts are drawn in the chart language (6.2, 6.3): the time split is the segmented ring with the total in the middle, and each chart is a `ChartCard` on a night card or straight on the wash.

### 7.9 Body

"Legs are still recovering". Readiness over 7 days. The front and back muscle map (liftosaur's SVGs). Fatigue by muscle split lifting and running, with when each is ready. Deload status. Recovery tools owned.

Build, 2026-10-01: the muscle map is built (`shared/bodymap/RecoveryMap.tsx`): front and back figures from liftosaur's SVGs, each muscle tinted by how recovered it is with a label ("Quads, Ready Sat"), and a fatigue curve for the selected muscle with a swipe to the next. An earlier soreness list with a four-step meter per muscle stood in for it until then.

Surface (S51): Glass. The readiness ring and each chart are floating glass cards with the chart in a night panel flush inside the card and titles in sentence case; readiness has its dashed 28-day average and the weight its dashed 7-day mean.

### 7.10 Progress

The block and week, a headline ("Squat is up 4% this block"), squat 1RM with daily best, estimate and tested markers, reps at 85%+ against the block target, sets per muscle, running fitness and weekly miles, recent sessions and "All history".

Build, 2026-09-30: the headline is the page title; reference, estimate and tested 1RM are three figures under it. Recent sessions use the shared session rows with a lift or run glyph.

Surface (S51): Glass. Progress shows one lift at a time: a chip row (Squat, Bench, Deadlift, Press) and an e1RM hero card whose line has a dashed reference at the e1RM's start, instead of a card for every lift (Claude's call, overturnable). The other charts stay as glass cards below it.

### 7.11 Coach (U8)

Open-ended conversation within fitness/training/health/recovery topics (declines unrelated requests); every actionable suggestion still passes through the P3 envelope (decided 2026-09-13; `docs/adr/0001-coach-open-chat.md`). Context chips (today's session, check-in), the conversation, a suggested change card showing engine and coach numbers side by side including plates per side, the limits, Use coach / Keep engine, and "Remember this?" memory proposals. Composer above the tab bar; "Runs on callisto".

Build, 2026-09-30: the thread is coach and you turns (you filled with ink, right aligned). The suggestion card shows engine and coach side by side, the coach's plates as discs (the sample said 45 · 25 · 5 for 240, which loads 195; it is now 45 · 45 · 5 · 2.5), the limits, and Keep engine / Use coach.

Build, 2026-10-14 (native phone, `apps/android/.../coach/`): the title with "Runs on callisto" ("Offline" once a question could not be answered), chips for the day and today's check-in, the thread, the suggestion card with the limits the server enforced, and the composer over the tab bar. An empty thread offers two starter questions that fit the day. The plates under each number are the text lines the set rows use ("per side 45 · 35 · loads 205"), for a barbell lift in pounds and when Settings shows plates. A question that cannot be answered leaves the "Coach is offline" or "Coach is unavailable" card under the thread, with the reason (no connection, the model down, or a 401 because the server did not recognise the phone) and Try again; the thread keeps the question and every other screen keeps working. Not built: "Remember this?" (the phone has no memory record), and Use coach does not change the workout, so after it the card says to change the numbers there.

Surface (S51): Sheet. The composer is a `PinnedBar`, lifted by `LocalBarClearance` so the island floats over its colour.

### 7.12 Plate calculator (T10)

Target weight as a big figure with -/+, the bar choice, the plate drawing for one side, a summary (bar plus plates with counts and the arithmetic), and the owner's plate inventory with counts and an Edit action. Opened from the logging card, the rest screen, or Settings.

Build, 2026-09-30: target as a stepper, bar on the scale picker, the loaded bar, the arithmetic, and the inventory listed with a disc per plate. 55 lb bumpers are optional (owner, 2026-10-01): a switch at the top of the inventory adds them with a pair count, and the plate math uses them once on (245 becomes 55 · 45 a side). Settings are not persisted yet, so this resets on reload like every other setting.

Decided 2026-11-13 (D33): the plate calculator and the workout hints round to the saved inventory, lb only. There is no kg plate inventory for now; kg keeps placeholder rounding.

Surface (S51): Sheet (the Plates screen).

### 7.13 Settings

Groups in order: Units; Bars and plates (default bar, plates, plate colors, collars); Equipment you own (foam roller, Theragun, bike, rower, treadmill); Warm-up (build a warm-up, soft tissue, prefer Theragun, time); Rest timer (automatic, learn from taps, show plates for the next set, alert); Check-ins; Running (audio cues, auto-pause, heart-rate strap, offline map area); Coach (status, limits, memory); Appearance (theme, title font).

Build, 2026-09-30: rows are label left, value right; plate colors show the inventory's discs; theme and title font use the scale picker, with a title-font sample.

Build, 2026-10-13 (native phone, `apps/android/.../settings/`): Training status, Training days, Units, Bars and plates, Your plates, Equipment you own, Warm-up and Rest timer, every row stored in the settings records and read by the lifting flow. Training status shows the sentence ("Sick until Oct 9.") and what it means for the plan (training as usual, plan shifts, plan holds, train around it); Change opens Today's skip sheet over Settings and Set active ends the status as Today's Undo does. Units is lb or kg, with distance and pace following (mi or km). The default bar is a 45 or 35 picker (the calculator's picker sets it too, as on the web), the EZ bar a stepper, and Collars stays a fixed 0 lb. Your plates is the inventory the calculator, the set rows, Rest and the warm-up plan on: a pair stepper for each plate that ends in "plenty", and the 55 lb row with its switch and a pair count; the calculator's Edit plates lands there. Equipment is a switch for each of the five, with the owner's renders. Warm-up has Build a warm-up (off leaves only the ramp sets), Soft tissue, Prefer Theragun and the time in steps of five minutes; the rows that mean nothing under an off switch dim. Rest timer has Automatic rest (off, logging a set moves to the next set and no Rest opens) and Show plates (off hides the plates on set rows, Rest and the warm-up's ramp steps). Left out because nothing sits behind them: Learn from taps, Alert, Check-ins, Running, Coach and Appearance. Switches are the web's square toggle, a whole row that flips one.

Decided 2026-11-13 (D35): with "Build a warm-up" off, the Warm-up stage leaves Today's rail. Collars stay fixed at 0 lb and are not editable. The Appearance group (theme and title font) is next.

Surface (S51): Sheet. Reached from Today's icon button; a pushed screen with a glass Back and the hand-over.

### 7.14 Running

Start (map, GPS status, the planned run, Start run), Live (time, miles largest, current and average pace as ticking figures; pause as a square ember button), Guided (step name in ember, time left, the target pace band with the current pace marker, "Speed up a little", miles and time), Summary (map with mile markers, title, six figures, splits, effort, what it means for tomorrow, Save run). Run glyphs use `sport-shoe`.

Build, 2026-09-30: the map is a drawn stand-in (streets, the loop in the run color, start dot, mile markers on the summary) until MapLibre lands. Start shows GPS and a cues switch. Live switches Numbers / Splits / Map with a segmented control, shows miles largest, and pairs a square ember pause with Finish run (no hold gesture yet). Guided draws the pace band slow to fast with both edges labeled and the current pace as a marker; Back to numbers is secondary. Summary uses the splits chart and the effort scale.

Surface (S51): Wash for Start, Live and Summary (the owner chose Wash over Sheet for Summary). Pace, heart rate and elevation are the run series, three stacked panels with a crosshair, drawn straight on the wash under the heavy ramp. Run is pushed from Today and takes the hand-over.

Outdoor Live (S65) replaces the Live described above on the phone: a full-screen tilted, heading-up map with a cream countdown card on top and a cream figures card at the bottom. Finish run is on the paused card (the pain exit was removed, S78). An auto-pause (S75) keeps the running layout and adds an "Auto-paused until you move" pill over the bottom card, with the time held. The treadmill keeps the numbers screen.

The puck (S66) is a 56 dp cream circle holding a 3D runner 46 dp tall, with an ember tick on the rim for the heading and a soft halo. The runner runs, walks or stands; the sheets are 150 px tall, about the size they are drawn at, so they stay sharp. Settings, Running has a Runner row: the figure as it looks on the map, four outfit chips and seven skin dots. Rebuild the art with `blender -b -P assets/3d/build_runner.py -- --out DIR` (all outfits, one Blender per GPU, plus `--tones` renders for the tint fit) and `python3 assets/3d/pack_runner.py DIR apps/android/app/src/main/assets/runner --heights 150 --quality 82 --still stand`. His body is `runner_body.npz` (made by `build_body.py`) and his run is `runner_motion.json` (measured from video by `capture_run.py`); neither needs remaking to change clothes or colours. The indoor start screen is the same runner and the gear treadmill rendered as one scene (`assets/3d/treadmill_scene.py`, rear three-quarter, no cap or glasses), in three layers: still treadmill, moving belt with his shadow, runner. Rebuild it with `build_runner.py -- --treadmill --size 1000 --out DIR`, again with `--nodeck --outfits ember --frames 0,10,20,30 --tones` for the tint fit, then `pack_runner.py DIR apps/android/app/src/main/assets/runner/treadmill --treadmill`.

### 7.15 Desktop: the refined shell (U11, U20-U23, U25, U27)

The sidebar has two numbered groups, Training (01 Overview, 02 Lifts, 03 Running, 04 Body, 05 History) and Workspace (06 Programs, 07 Exercises, 08 Coach memory, 09 Calibration), with Settings pinned below and the sync status under it. The numbers replace icons: the owner found the icons took away from the look. The mark at the top is the app icon (the Qk plate, L15) beside "Qala." and a small italic "training record".

The toolbar holds a search that jumps to a page, lift, exercise or session (Ctrl or Cmd K), and a week switcher that moves which week is in focus. It has no avatar: Qala has no accounts.

Every page opens on a lede card: a kicker line, the title in Qala Test, an ink rule (2px, `--fg`), then whatever leads the page. Cards below use a serif heading over the same ink rule. Cards are white on the off-white ground with the Beamer border and a resting `--shadow-card`; tokens.css is untouched and every color is a token, so dark mode comes with it. Tables are dense: 10px uppercase headers, 12px cells, a LIFT or RUN tag, DM Mono numerals right-aligned, and PR and note pills; a session's coach flag and note sit under its row.

- Overview opens on the load zoom (6.3, 6.5), which fills the lede card and opens at Month. The kicker is the day and date at the left, with the block name and week ("Strength B2 · Week 3 of 6", just the week at Block) quietly at the right; the deload week is not shown. The Day / Week / Month / Block picker sits at the right of the title row as a soft pill track with a sliding ink thumb (left and right step it), and the title names the view: Today, This week, the month's name (September: the month holding most of the focus week), or the block's name. A day's lift and run share one flat edge with no gap. Edges are drawn on the device pixel grid (hairlines are whole device pixels wide, a future week's hatch is a stair of single pixels, not a rotated tile), so bars stay crisp at 1x, 1.25x, 1.5x and 2x. The estimated 1RMs sit in a card beside the lede (a 320px column that stacks under it below 1100px) with no readiness line, which lives on the phone and the body page, and the sessions with filter chips run full width below.
- Lifts leads with the average e1RM gain and a ranked gain bar per lift, then one card per lift.
- Running leads with VDOT and its trend, then the runs and the latest run's splits against its own average (U17).
- Body leads with the recovery map, front and back side by side with the selected muscle's fatigue curve under them, then readiness by weekday, sets by muscle and the deload status.
- History is one filterable table. Programs shows the block, the single ember action (generate the next block), the LS++ source and the week preview. The source carries the LS++ checks from the wasm build: syntax errors and lint warnings as wavy marks with a gutter dot and a tooltip, and listed under the editor as `line:col`, the message and the fix idea (one per broken line, the first six, each one jumps to its place). A quiet Format button sits at the right of the card heading (it never changes text with syntax errors), and a Dry run card under the split plays the program forward with every set hit and shows the sets still waiting for a weight. If the wasm can't load the editor still edits and the status says the checks are unavailable. Exercises has search, an equipment filter and a Hide action per row. Coach memory shows proposals with Accept and Reject, the profile and the log. Calibration shows observations against the 20 that free theta, the parameters and the squat residuals. Settings flows the phone's groups into two columns.

Below 1100px the two-column rows stack; below 760px the sidebar becomes a menu and the toolbar wraps. Program source and its week preview share a split view. Run detail uses three separate plots for pace, heart rate, and elevation, with synchronized time windows and cursors.

Decided 2026-11-13 (D40): the six leftover look questions are confirmed as built (4px rounded chips; no avatar; toolbar search and week switcher wanted; week 2 past and week 4 dashed as the plan; deload in week 6 everywhere; Muse's invented numbers stay out; the load zoom keeps its "Workouts" title and Table toggle). Where U27's rebuilt load zoom differs, U27 wins.

Built 2026-11-23 (L20, L21): the desktop takes the phone's S51 look. The canvas is the warm cream sheet colour (`--sheet-bg`, navy in dark) and UI text is Recursive; cards keep the Beamer border and take the warm hard shadow, and the sidebar and bar stay on the white card surface. The load zoom's Day / Week / Month / Block picker is the dark floating island with an ember thumb and dark ink on it. TrendPlot (and E1rmLine, ReadinessLine and RunSpark on it), SetsByMuscle and DenseSeries draw on a flush `#1c120c` night panel inside the card (`ChartShell` takes `surface="night"`; the card head and the Table view stay on the card): a 2.5px white line over a teal fade, one baseline, dashed references, teal points, and the latest point as an ember dot with a white ring and a mono "now" callout. LoadZoom (U27 rules unchanged), RecoveryMap, RepsIntensity, the splits and the tables stay light. All of it is in `theme/desktop.css` and `shared/charts/`; `tokens.css` is untouched. The workspace still runs on `store/sample.ts`.

### 7.16 Desktop: coach memory

Dated, sourced facts with Accept / Reject for pending ones, the profile the coach reads, and the coach log including clamped and discarded adjustments.

### 7.17 Landing page (U7)

For people reaching Qala on the tailnet. The page opens with the intro (U26):
a 3.2 s clip, 1080 x 720 at 30 fps, in which the red Qk bumper plate drops
spinning, slaps flat, hops once, wobbles like an Euler's disk and settles with
the Q upright, kicking up a thin sheet of dust at the slap that drifts and
settles by frame 85. It is rendered in Blender (`assets/3d/build_intro.py`,
the plate from `build_sprites.py --icon`) and composited on each theme's
`--bg` by `assets/3d/encode_intro.sh` (H.264 and AV1, with the last frame as
a WebP poster), so the clip has no visible edge on the page; the files live in
`shared/intro/` so Vite hashes them. `IntroHero` picks the clip for the
current theme, plays it once, muted and inline, capped at its own 1080 px, and
fades "Qala." in over the band above the plate (positions from `intro.json`,
sized in container units) once the plate has settled at 2.2 s. Reduced motion
or a refused autoplay shows the poster with the wordmark at once. Two guards
keep the clip invisible as a rectangle: its edges are feathered with a mask,
and because 8-bit limited-range video cannot hold every colour and each
browser's decoder rounds its own way (Chrome lands two levels off on the dark
page), the encode also writes `cal-{light,dark}` clips of the bare page colour
through the same chain, which `IntroHero` reads back from a hidden video and
cancels with a colour matrix on the intro.

The intro is the full first view, not a section you can scroll back to. A
fixed overlay holds the page still while it stands; the first downward scroll
(wheel, touch or key) or the "Scroll to explore" hint hands off: the plate
shrinks and travels onto the nav bar's Q mark — measured at hand-off and
aimed with a transform on the clip, whose own scale is derived from the
plate's bounding box in `intro.json`, so the plate lands exactly on the mark —
while the nav fades in and the content rises, over 900 ms. The intro then
unmounts, so returning to the top never brings it back. Under reduced motion
the hand-off is instant. The nav bar is the Qk icon beside "Qala." (the
desktop lockup, without "training record") and a "Training workspace" link,
on a solid band of the page colour.

Below it: a wide editorial hero, "Train with the
whole picture.", concise supporting copy that says what the engine reads and
moves, a short "no black box" note on the training literature behind it, Open
Qala and How it decides, and a device morph on the right: one frame that
loops phone, laptop, desktop and then the bare app card
(`shared/DeviceMorph.tsx`, CSS keyframes only, static laptop under reduced
motion), to show where Qala runs.

"Made for real life" (`shared/landing/LandingLife.tsx`, 2026-11-21) follows,
between the hero and the literature. Six plain cards that say what Qala
does in ordinary weeks: vacation without losing the thread (vacation and
sick shift the plan out; a break or a scheduling conflict rests in place,
7.18), lifting and running on one readiness score, warm-ups that are part
of the plan (7.4: easy cardio, soft tissue and mobility from soreness and
owned equipment, ramp sets in the workout), a smooth modern app (one
primary action per screen, readable mid set), growth over months (a fixed
reference 1RM per block, the Kalman e1RM and the check-in baseline
learning the lifter), and the roadmap's MCP server for the user's own LLM,
tagged as roadmap because it is not built. The cards use the same top rule
and small tag as the literature cards below them, with no icons and no
nested cards.

"Grounded in the literature" (U28) follows, in two halves. First, what the
engine is built from: six cards covering the fitness-fatigue model, the
Kalman e1RM estimate, the check-in readiness measures, autoregulation on
grinds, per-muscle recovery, and concurrent running and lifting, each with
its key citations (the deload card is gone: reactive deloads are not built).
Second, what you can do with it, as three tabs: Lifting, Running, Coach
(arrow-key navigable, `aria-selected`). Each panel pairs a copy block and a
feature list with a stage: the desktop capture in a light window chrome, and
an Android capture in a CSS device shell (a thin bezel, a punch-hole camera,
side keys and a gesture bar) overlapping its lower corner like a phone on a
desk. The phone captures are the native Android app on an emulator
(2026-11-23: Workout, Run, Coach) and the desktop captures are the built
workspace on sample data (`shared/landing/*.webp`). The panel fades and
rises on tab change; the stage collapses to one column under 900 px. Open
Qala enters the desktop workspace on wide screens and Today on phones. AGPL
and liftosaur credit remain in the footer.

Rebuilt 2026-11-23 (L20, L21, L22): the page runs wash, cream sheet, glass on wash, wash footer. The topbar is a floating dark island with an ember pill; the intro overlay keeps `--bg` so the clips stay seamless, and the hand-off closes an iris onto the plate while the wash shows through. The hero is the baked wash (`shared/wash/flow-wash.webp`) under umber scrims; the cream sheet (the six day-to-day cards and the six literature cards) rises 24px over it; the showcase band holds the three-tab island and the copy in a warm glass card beside the captures; the footer sits on the wash. Text on ember is dark ink (5.4:1), not white. The copy was rewritten to claim only what is built (L22) and the hero says the desktop workspace is a preview on sample data. The new tokens live in `theme/surfaces.css`.

### 7.18 Skipping a day and the training status (U24)

Five reasons, one per skipped day: On a Break (`sunset`, "Taking a few days
off to recover."), On Vacation (`tree-palm`, "Away from training. The plan
shifts out."), Sick (`thermometer`, "Resting to get well. The plan shifts
out."), Injured (`bandage`, "Training around it."), Scheduling
(`calendar-off`, "Could not fit it in today."). Vacation and sick shift the
plan out; a break or a scheduling conflict rests in place; an injured day
names one muscle and trains around it. A skipped day is never a miss: the
copy says what happens (rests, shifts, guards) and nothing counts against
the user.

The skip sheet opens from Today ("Skip today" under the
lift and run heroes) and from any unlogged Plan day ("Skip this day"). It
shows the day, the four reason rows (2px bordered, the picked radio filled
with ink), a muscle picker for injuries, an optional one-line note, and a
span picker (This day only, 3 days, 7 days, Until I say so). One day writes
a `DaySkip`; anything longer sets the persistent `Availability` status
(`packages/core/schema.ts`, resolved by `packages/engine/availability.ts`).

Today shows a status banner naming the reason and what it means, with Undo;
the lift and run heroes trade their Start buttons for a skipped line, a See
plan action and Undo. Plan strikes skipped days like missed ones, labels the
reason and whether the plan shifts, and counts done, skipped and shifted in
the week summary. Settings leads with a Training status group showing the
current state with Change and, while away, Set active. An injured muscle
reads as recovering on Body (soreness pinned to 4, direct work off),
checks in at soreness 4, and leads the rest-day tip; the engine blocks its
direct work and halves synergist work (`INJURED_SKIP`, `INJURED_HALVE`).

From day two of a sick stretch, entering the phone app pops "Feeling
better?", naming when the stretch started, with I am better (clears the
status) and Still sick (dismisses for the session). Day one never asks: the
user just said they were sick.

Build, 2026-10-02 (native phone): the skip sheet is a bottom sheet over Today
with a live "what happens" line, and the status is a notched card at the top of
Today with Undo and Change. "Feeling better?" sits inside that card from the
second sick day, once per app session (an in-memory flag, forgotten with the
process), so it never blocks the screen. An injured day stays a lift day and
trains around the muscle; every other reason gives the rest-day shape. Undo
ends a one-day skip, or ends a longer status the day before it, so the days
already marked keep their mark. A training weekday with no program also takes
the rest-day shape, since there is no warm-up or lift to wait on.

## 8. Mockups

`mockups/build.mjs` generates `mockups/qala-app-mockups.html`, published at https://claude.ai/code/artifact/250bf70f-3bed-4593-ad17-afc44bb14a0c (version 5, 2026-09-13; made private 2026-09-13, `docs/DECISIONS.md` section 7). Pages: Today (your pick), Today options (round 3), Phone, Desktop and web, Foundations. Regenerate with `LUCIDE_JSON=<extracted Lucide paths> node mockups/build.mjs`, then assemble and republish with the design canvas tool. The mockups are hand-drawn HTML and SVG with sample data: they do not use visx or uPlot. Runs show `sport-shoe` since version 5.

Changed 2026-11-22 (S51): the native phone's surfaces and charts have two canvases. https://claude.ai/artifact/PtHVoVR1AikpFsUaKwgZFv is a surface for each screen, the system board and every screen, in Light and Dark. https://claude.ai/artifact/FzpjjBN8uv4ycqMrNwZCKw is its chart kit, which shows the chart language of 6.2 and 6.3 (board 3 is the Today canvas's day curve).
