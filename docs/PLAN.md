# Qala: adaptive lifting and running app. Handoff plan for an executing agent

This document is the build plan. It records every decision made with berkley (the owner) in design sessions on 2026-09-13, the environment facts verified on this machine, and the research numbers the engine is built on. Two companion files carry the rest: `docs/DECISIONS.md` is the owner's decision log (what was chosen, what it replaced, what's still open) and wins over older wording anywhere else; `docs/DESIGN.md` is the design system and the screen-by-screen spec behind the mockups. Evidence lives in `docs/research/RESEARCH-*.md`. Do not re-litigate settled decisions; where something is marked "assumption", it was chosen without asking and can be changed cheaply.

Status 2026-12-24: the v1 web build exists and the Android app is built on the emulator; `docs/ROADMAP.md` says where things stand. This file is the 2026-09-13 handoff plan, trimmed 2026-11-11 and condensed again 2026-12-24 (sections 5, 8a, 11, 14 and 16a to 16f shrunk to pointers and constants, full text in git history). Sections 6 (engine rules) and 12 (generator) are still the reference and are kept in full. Superseded sections (2, 3, 4, 5, 7 to 11, 13, 15) are one-paragraph pointers to the living doc that replaced them, with their headings kept so citations like "PLAN 6.3" still land. When this file and `docs/DECISIONS.md` disagree, DECISIONS wins.

Note 2026-11-12 (S28): `packages/liftoscript`, `packages/run` and every `packages/engine` file except `availability.ts` were deleted; the logic they held lives in the Rust crates. `availability.ts` went too on 2026-11-22, with the dead TS in `packages/core` (the package keeps the document types and the bumper color table). The package paths below are history.

## 1. Goal

A self-hosted workout app for lifting and running (strength/powerlifting, hypertrophy/bodybuilding, and Runkeeper-style run recording and run plans, all feeding one fatigue model) built around LS++ (Liftoscript++, section 5; programs as code, edited in the browser, synced to the phone), with an adaptive training engine (fitness/fatigue state, per-muscle soreness check-ins, evidence-based volume and deload rules), a local Gemma model for the conversational and explanatory layer, and a goal-driven program generator like Evolve AI's "engine". Look comes from the owner's Beamer app (off-white ground, 2px borders, hard offset shadows) with an ember accent and a dark variant, DM Mono for text and the owner's own Qala Test face for titles and big numbers, plus a light touch of Runkeeper on the run screens only (big stacked numerals, periwinkle route line). The plan and workout screens take their structure from the Volt app reference (week navigator, a tab per day, one exercise at a time with a zoomed-out overview), drawn in Beamer's style. Served from the machine `callisto` over Tailscale now; several users, some on iOS, later.

Name: **Qala**. Location: `/home/berkley/Programming/qala`. Systemd unit `qala.service`, PWA title "Qala".

## 2. Environment facts (verified 2026-09-13)

Superseded. The 2026-09-13 facts (callisto over Tailscale, the shared llama-server, Beamer tokens) described the starting point. Hosting and auth are now DECISIONS S22 and `docs/plan-accounts-logins.md`; the model hosts are in `docs/rust-core.md` section 12. Do not build from the addresses or ports that were here.

## 3. Decisions (settled; do not reopen)

Superseded as a table. Every row that was here is in `docs/DECISIONS.md`, which wins over this file. The headings below it in git history (runtime, sync, auth, phone, shells) are DECISIONS S1 to S22; LS++ is section 5 of this file and `docs/rust-core.md` section 12.

## 4. Repository layout

Superseded. The layout is in the repo itself and in the root `README.md`. One change from the tree that was here: `docs/` no longer holds the completed milestone plans (see `docs/archive/completed.md`), and LS++ is documented in `docs/rust-core.md` section 12, not in a separate file.

## 5. Milestone M1: vendor liftoscript (`packages/liftoscript`, deleted 2026-11-12, S28)
Superseded. `packages/liftoscript` was deleted 2026-11-12 (S28). The port, its semantics (progress and update scripts, bindings, `lp`/`dp`/`sum`), the Qala engine bindings (`readiness` through `recSets`, all numbers), and the 60 built-in programs live in `docs/rust-core.md` section 12 and the Rust crates. Nothing here is still a build instruction.

## 6. Milestone M2: engine (`packages/engine`, only `availability.ts` is left)

Public API keeps the owner's spec: `logSession(state, workout) -> state`, `predictReadiness(state, checkin) -> Readiness`, `recommendNextSession(state, exercises, targetDate) -> Recommendation`, `calibrate(history) -> state`. Pure functions over an `EngineState` value; persistence belongs to the caller.

### 6.1 Why not the spec's model as written

Research (Hellard 2006; Imbach 2025 Sci Rep doi:10.1038/s41598-025-88153-7; Peng and Swartz; Liversedge/GoldenCheetah): the two time constants correlate 0.99 and the two gains 0.91 in estimation; with informative priors only 1-4 of 10 MCMC chains converge; a fitness-only model predicts held-out data equally well; least squares on ~14 performances gives meaningless confidence intervals. Kolossa 2017 (IJCSS doi:10.1515/ijcss-2017-0010) cut error from 3.35% to 2.31% MAPE by writing the model as a state space and correcting with a Kalman filter even with poorly identified taus. Recovery data (Goulart 2020, Bartolomei 2017) show lower-body volume load back by 48 h and perception by 72 h, so a 7-day per-muscle fatigue tau is too slow (65% left at 72 h); Busso 2003's fast fatigue factor had tau 2.3 d.

### 6.2 State and equations

Discrete-time decay per the spec, `dt` in days from ISO 8601 timestamps:

```
x_t = x_{t-1} * exp(-dt / tau) + k * input_t
```

```
fitness[lift]           F_l, tau 45 d (prior; Imbach 43.3, Busso 40.8, Hellard 38). input = volume load for that lift / current e1RM (dimensionless)
fatigueMuscle[group]    G_m. tau 2.0 d for chest, front/side/rear delts, triceps, biceps, forearms, abs; 2.5 d for lats/upper back, quads, hamstrings, glutes, calves, lower back.
                        input = sum over sets of setFactor, target muscle weight 1.0, synergist 0.5, setFactor = 1 + 0.1*(RPE-8) clamped 0.5..1.5
fatigueSystemic         G_s, tau 10 d. input = sRPE (CR-10) * minutes / 100
kalman[lift]            {p0, k1, theta = k2/k1 (prior 4.0 from Peng/Swartz; fixed until >= 20 observations for that lift), P (3x3 covariance)}
```

Observation per main lift (default main lifts: squat, bench press, deadlift, overhead press; user-editable): `e1RM_obs = p0 + k1*F_l - k1*theta*(G_weighted + G_s)` where `G_weighted` is the target/synergist-weighted sum of `G_m` for that lift and `e1RM_obs` is the best completed set's e1RM by these rules (DECISIONS S83):
1. Reps = 1 at RPE >= 9.5, or a set flagged as a test or meet attempt: e1RM = load, marked **tested 1RM**, observation noise one quarter of an e1RM's.
2. Otherwise `e1RM = load * (1 + (reps + RIR) / 30)`, with `RIR = 10 - logged RPE` when the logged RPE is 7 or more and 0 when it is lower or not logged; if reps + RIR = 1, e1RM = load. The program's target RPE is not used: a prescription isn't a measured effort, so an unlogged set reads as a lower bound.
3. reps + RIR > 10: no observation. Those sets feed rep-range PRs, not the filter.

Why one formula and no RPE table: RPE tracks %1RM well (Helms 2017), linear rep equations should stop at 10 reps (Reynolds 2006), and lifters misjudge reps in reserve by about a rep (Halperin 2022), which is more than the gap between the formula and the unvalidated RTS table it replaced.

The rule is `e1rm` in `crates/qala-core/src/engine/e1rm.rs`, used by the engine and, through `qala-ffi`, by every estimate the phone shows. A linear Kalman update on each observation; `calibrate(history)` replays history through `logSession` and the filter. No least squares anywhere.

Readiness at session start (0-1) = weighted combination of: PRS z-score over the athlete's own rolling 4-week window (flag z <= -1.5 or PRS <= 4), soreness grid (any 4 on a muscle the session hits), normalised `G_m` and `G_s`. Readiness is derived from the check-in, not from load; the load-driven fatigue states are inputs to the Kalman observation and to the per-muscle bindings.

### 6.3 Rules (citations inline; the `docs/engine.md` stub is gone, this section is the reference)

Per-muscle weekly set targets (RP landmarks, intermediate lifters; MV / MEV / MAV / MRV, sets per week):

| Muscle | MV | MEV | MAV | MRV |
|---|---|---|---|---|
| Chest | 2-4 | 4-6 | 6-16 | 16-24 |
| Back | 10-12 | 12-14 | 16-22 | 22-30 |
| Quads | 2-4 | 4-6 | 6-14 | 14-18 |
| Hamstrings | 0-2 | 2-4 | 2-8 | 8-14 |
| Glutes | 2-6 | 6-8 | 8-24 | 24-30 |
| Side delts | 2-6 | 6-8 | 8-24 | 24-30 |
| Biceps | 6-8 | 8-10 | 14-20 | 20-26 |
| Triceps | 0-4 | 4-6 | 6-16 | 16-20 |
| Calves | 2-4 | 4-6 | 6-16 | 16-24 |

Muscles without a row use chest's numbers.

Volume counting and the owner's 10-20 band (`docs/research/RESEARCH-design-and-programming.md` B4-B5). RP counts direct sets for intermediates; the 10-20 band comes from studies counting sets per muscle, which fit best with indirect work at half (Pelland 2026, Sports Med 56:481). They measure different things, so track both per muscle per Monday-Sunday week:
- Hard set: completed work set with logged RPE >= 7 (or program target RPE >= 7 if none logged). Main-lift work sets also need load >= 50% of the reference 1RM.
- `directSets_m` = hard sets where m is a target muscle. `fracSets_m` = `directSets_m + 0.5 * hard sets where m is a synergist` (same weighting as the fatigue input).
- The owner's band constrains `fracSets_m`: grow [10, 20], emphasise [14, 20], maintain has no fractional floor and keeps `directSets_m` in [MV hi, MEV hi].
- RP constrains `directSets_m`: at least MEV lo when the muscle is trained, at most MRV lo.
- Conflicts: RP's MRV beats the owner's floor (it is a recovery guard); the owner's 20 beats RP's MAV/MRV (evidence above 20 is thin, Baz-Valle 2022). Hamstrings reach 10 fractional only with hinge and squat credit, else plan fewer and log `VOLUME_CAPPED_BY_MRV`. Back starts at 14.
- Block start `fracSets = max(band lo, MEV hi + indirect credit)`, +2 per week, capped. The RP set-progression rule below can slow or hold the ramp but never pass a cap.
- Strength blocks: MEV to about 10 fractional sets per muscle (1RM gains flatten beyond about 5, Pelland 2026); the time goes to intensity and main-lift practice.
- Running set-equivalents (6.4) never count here.

RP set progression (per muscle, evaluated at the next session that hits the muscle): soreness and performance both 1 -> +2 sets; both <= 2 -> +1 set; any 3, or soreness 3-4 -> hold; performance 4 or PRS <= 4 -> per-muscle reactive deload session (50% sets, +2 RIR, one session), logged with reason code.

Whole-body reactive deload: e1RM observations on two main lifts below their own 4-week median on two consecutive sessions -> deload 5-7 days: sets -40%, load -10%, keep frequency (Bell 2023 Delphi consensus, doi:10.1186/s40798-023-00633-0). Planned deloads come from the program (generator emits them every 5-6 weeks; Bell 2024 survey mean 5.6 wk).

Progression between sessions (double progression, ACSM 2009 increments): when the top of the rep range is hit at or below target RPE on two consecutive sessions, +2.5% or the smallest plate step (5 lb barbell) for upper body, +5% for lower body, rounded to the user's plate settings via `roundWeight`. In-session (Helms 2018, doi:10.3389/fphys.2018.00247): 2% load per 0.5 RPE outside the target range, capped at +/-6%. RPE prescriptions use the RIR scale: 10 = 0 RIR, 9 = 1, 8 = 2, 7 = 3; treat reported RIR > 3 as unreliable.

Double progression is the hypertrophy path. Strength programs (1-6 reps at 80-95%) progress differently. Percentages are of a **reference 1RM** fixed for the block, so intensity-zone counts don't drift when e1RM moves mid-block. It updates at each block boundary to the Kalman e1RM, or to a newer tested 1RM. Within a block, the strength-day top set autoregulates by Helms 2018: more than 0.5 RPE off target moves the next same-type session's load 2% per 0.5 RPE, capped at +/-6%, rounded to plates. Isolation exercises that can't move by a 5 lb step add reps to 15, then 20, before load.

Flags (rule-based, never diagnostic): `recoveryNudge` when weekly monotony (mean/SD of daily sRPE-load) > 2.0, or weekly strain z > 1.5 vs the athlete's 4-week baseline, or >= 4 sessions in 7 days with sRPE >= 8; `injuryRisk` when the same muscle scores soreness 4 on two consecutive check-ins, or an exercise gets the joint-pain tap twice in 7 days.

Weekly summary numbers: sessions, tonnage, sRPE-load (label it "TRIMP" in the UI), composite performance score (mean over main lifts of `p0 + k1*F - k1*theta*G`, each normalised to its 4-week baseline, reported as % change), PRs, per-muscle sets vs target.

The owner's key metrics, computed in `packages/engine/metrics.ts`:
- **1RM progression** (strength): per main lift, daily best e1RM, Kalman estimate, and tested 1RMs, plus % change over the block against the reference 1RM.
- **Volume at >85%** (strength): intensity zones by load / reference 1RM (<70, 70-79.9, 80-84.9, 85-89.9, 90+). Report `NL85` = reps at >= 85% per lift per week, `T85` = tonnage at >= 85%, and the 90+ counts. Also `NL` = reps of work sets and average relative intensity `ARI = T / NL / reference 1RM`. No paper sets an optimal NL85; the block tables in section 12 are the targets and Prilepin's ranges are per-session warnings only.
- **Weekly volume per muscle** (hypertrophy): `directSets_m` and `fracSets_m` against the band and RP caps, plus per-muscle volume load `VL_m = sum(load * reps * w)`, w 1.0 target, 0.5 synergist. Bodyweight movements use `bodyweight * factor + added load` (pull-up 1.0, dip 1.0, push-up 0.65; assumptions).
- **Progressive overload** (hypertrophy): rep PRs at a given load and load PRs at a given rep count per exercise, and volume load per exercise week over week. Sets over 10 reps show rep PRs, never an e1RM.

`Recommendation = {action: 'progression'|'maintenance'|'deload', lifts: [{exerciseId, targetWeight, targetSets, targetReps, targetRpe}], envelope: {weightPctMin: -10, weightPctMax: 2.5, setsMin: -2, setsMax: 1}, reasons: ReasonCode[]}`. Reason codes are enumerated so the LLM narrates them and the UI can show them without the LLM.

### 6.4 Running in the engine

Evidence and derivations are in `docs/research/RESEARCH-running.md`. Engine internals use metres and seconds; the UI converts to miles. `logSession(state, workout)` accepts both history kinds (section 7) and replays them in date order, so a run's leg fatigue decays into the next lift and vice versa.

What the research says to protect. Concurrent running barely touches maximal strength (pooled SMD -0.06) or hypertrophy (-0.01); explosive strength takes a small hit (-0.28), and trained lifters doing both in one session a larger one (-0.66). Frequency and duration of running are the only dose variables with evidence. No running-versus-cycling penalty (the meta-analyses disagree). So the engine protects lower-body strength and power, not muscle size.

New and changed states:

```
fitnessRun              F_run, tau 42 d (Morton's runners fit 40 and 50 d). input = rTSS / 100
fatigueMuscleDamage[m]  D_m for quads, calves, hamstrings, glutes; tau 5 d. Added into G_weighted with G_m.
kalmanRun               observation = VDOT (Daniels) from any GPS effort of 3.5-230 min rated sRPE >= 8.
                        theta prior 2.0 (Morton k2/k1), fixed until 20 observations. Same filter as kalman[lift].
criticalSpeed           CS, slope of distance vs time through the best grade-adjusted 400, 800 and 5000 m efforts in the last 90 d.
```

Inputs per run:
- Systemic: `G_s += sRPE * minutes / 100`, the same formula as lifting, from one sRPE tap after the run. With no tap, use a per-user sRPE-load / rTSS ratio fitted after 10 paired runs; prior 3.6 per 100 rTSS (derived).
- External load: grade-adjusted speed with Minetti's energy-cost ratio uphill and `max(Minetti, 0.88)` downhill (1.0 below -18%); normalised graded pace NGP; `IF = NGP / thresholdPace`; `rTSS = hours * IF^2 * 100`. `thresholdPace` = CS once three qualifying efforts exist; before that, from a recent race time the user enters, converted by Riegel (assumption). Banister TRIMP only when HR is recorded; otherwise rTSS and sRPE-load carry it and HR-zone charts are hidden.
- Per-muscle, in lifting set-equivalents (all derived, anchored on knee-extensor force loss after runs compared with a scored squat session; mark as assumptions in the code). Per km, intensity factor `z = 0.5` below 0.78 CS, `1.0` at 0.78-1.0 CS, `1.5` above CS; `q = 0.18 * z`. Into `G_m`: quads q, calves 0.8q, glutes 0.5q, hamstrings 0.4q (0.8q at z 1.5). Kilometres after minute 120 go into `D_m` instead.
- Eccentric damage: per 100 m descended on grades steeper than -5%, quads 0.4 and calves 0.25 into `D_m`, times the repeated bout factor `RBE = max(0.65, 1 - 0.035 * n)` where n = runs with >= 200 m descent in the last 42 d.
- Running set-equivalents are fatigue only. They never count toward MEV/MRV targets or the RP set progression. Run sRPE-load does join the monotony and strain flags.
- Held-out check as in 6.1: after 20 VDOT observations, compare F_run-only prediction against F_run with the fatigue term; keep the simpler model if it predicts as well (Imbach 2025 logic).

Cross-modal rules (each emits a `ReasonCode`; each tagged [expert] or derived):

| Condition | Action |
|---|---|
| Run >= 30 min ended < 8 h before a session with squat, deadlift, lunge or leg press | Expected reps -1 per set on those lifts; doubled observation noise for their e1RM in the Kalman update |
| >= 8 quad set-equivalents lifted in the previous 24 h | Planned run at z 1.5 or > 90 min becomes easy; reason shown on the Start screen |
| Run and lift on the same day | Lift first. Warn if the gap is < 6 h, or < 24 h when the active program's approach is `strength` |
| Running-derived quad or calf fatigue (G_m + D_m from runs) above one typical lifting session for that muscle | No load increase on lower-body lifts that session |
| Run >= 21 km at z >= 1 | No heavy lower body for 48 h |
| Run >= 42 km | No heavy lower body for 5 d, then one lower-body session at 50% sets |
| Heavy lower-body session in the previous 24 h | Next planned hard run is suggested as easy (running economy stays impaired ~24 h) |

Running flags (rule-based, never diagnostic): a single run longer than 1.10 x the longest run in the previous 30 days (HRR 1.64); weekly distance up more than 30% across two weeks (HR 1.59, CI crosses 1); both weighted up when the user has logged a running injury. No acute:chronic workload ratio anywhere, computed or displayed (Impellizzeri and Lolli critiques); the UI shows acute and chronic load side by side instead. The 10% weekly rule is not used (it failed its only trial, Buist 2008).

Weekly summary adds: run count, distance, moving time, rTSS, VDOT trend, and lifting plus running sRPE-load as one TRIMP number with the split shown.

### 6.5 Tests

- The spec's validation test: simulate 3 weeks, weeks 1-2 moderate load and normal RPE, week 3 heavy load and high RPE; assert per-muscle and systemic fatigue spike in week 3 and decay over simulated rest days; assert fitness accumulates monotonically across the 3 weeks.
- Hybrid week: a 10 km tempo run the evening before squat day lowers expected squat reps and quad readiness; the same run 30 h earlier does not trigger the < 8 h rule; a 400 m-descent trail run adds to `D_m` and a repeat within 42 d adds less.
- Running inputs: rTSS equals 100 for one hour at threshold pace on flat ground; grade adjustment is monotonic uphill and floored downhill; VDOT from a synthetic 5 km at known time matches Daniels' table within 0.5.
- Cross-modal table: each row fires on its boundary and not just below it; running set-equivalents never change a muscle's weekly set count.
- Kalman: synthetic e1RM series from known `p0, k1, theta` plus noise; the filter recovers `p0` and `k1` within 10% after 30 observations; `theta` stays at prior until observation 20.
- RP rule table, both deload triggers, in-session RPE adjustment cap, envelope clamping, plate rounding to 5 lb, `dt` across DST and month boundaries.

### 6.6 Automatic rest timer (`packages/engine/rest.ts`)

Owner request 2026-09-13: rest should set itself from how the lifter is doing. Evidence and every derivation: `docs/research/RESEARCH-rest-and-warmup.md` part 1. Tags: [meta] [RCT] [obs] are sourced; [derived] numbers are assumptions to tune.

Exercise class: `main` = on the main-lift list; `isolation` = one target muscle group and no synergists from another body part (DB `bodyParts`); `secondary` = everything else. Derived, overridable per exercise in the overlay.

Base rest `B` (s, end of set to start of next) and clamps:

| approach | main | secondary | isolation |
|---|---|---|---|
| strength (1-6 reps) | 180 [120, 300] | 150 [90, 240] | 90 [60, 150] |
| hypertrophy (8-15), maintenance | 150 [90, 240] | 120 [90, 180] | 90 [60, 150] |

When the LS++ entry sets `timers` explicitly, that value is `B` for the exercise; the clamps, the adjustments below and the personal multiplier still apply (assumption; keeps a program author's intent without losing the adaptive part). Programs without `timers` use the table.

Changed 2026-12-30 (DECISIONS S71): the personal multiplier `m` (adjustment 6, and `B * m` in the formula) is removed, and a program's rest is never raised to the class floor. The paragraphs below that mention `m` describe the old build.

Changed 2026-11-18 (DECISIONS S47): a program's explicit rest becomes that lift's cap (the larger of it and the table's top), up to a hard 5:00 (300 s); the table's bottom is a floor. The rows (base, pace, then each adjustment) are summed against the cap in order: a row that crosses it counts only the part that fit, and rows after it count nothing, so the rows that count always add up to the rest. Rounding to 15 s (kept at or under the cap) and the floor are rows of their own and appear only when they change the rest; there is no negative "clamp" row. The learned pace sees the applied adjustments, not the asked ones.

Autoregulation on grinds. A set is a grind at RPE 9.5 or more, or with reps under the bottom of its range and no RPE under 9.5 logged (a miss with no RPE counts as RPE 10); an AMRAP set never is. The plan, worked out when a set is first logged (never on an edit), says the load steps in when the set was a grind and either the next rest would have run past the cap or the set before it in the exercise was also a grind (rest first, then load). RPE 9.5 with every rep lowers the sets still to do by 5%; RPE 10 or missed reps lower them by 10%; a grind after a lowering drops them. Weights round down to loadable plates (the dumbbell step off a bar), the change applies at once with no undo, and Rest says what happened. A lowered or shortened exercise counts as a miss for progression: its lowered sets reach the finish-day scripts with `completedReps` 0 and its dropped sets as not done, while History keeps what was lifted. Settings: Rest timer, "Adjust load on grinds" (default on).

Sources: strength main 180 (Grgic 2018 [meta], Senna 2016 [obs], Ratamess 2007 [RCT]); hypertrophy secondary 120 (Rosa 2023, Kassiano 2020 [RCT]); isolation 90 and the 60/90 floors (Singer 2024 [meta]: benefit above 60 s, plateau above 90 s); strength floor 120 (Scudese 2015, Willardson and Burkett 2008 [RCT]); 300 cap (de Salles 2009 [secondary]). The other cells are midpoints [derived].

Adjustments after each logged work set, `d = RPE_logged - RPE_target` (top of a range):
1. Effort: `A_effort = clamp(30 * d, -30, +45)` (15 s per 0.5 RPE) if RPE logged and no failure [derived; direction from Scudese 2015, Ratamess 2007, Santos 2021].
2. Failure: RPE >= 10, or reps short with RPE >= 9.5: `+60` main and secondary, `+30` isolation, replacing A_effort [derived; Fonseca 2020, Santos 2021].
3. Reps below the bottom of the range without failure: `+30` [derived].
4. Session fatigue, the larger of: set 4 or later of a strength main lift `+30` (Ratamess 2007: sets 4-5 fell ~21% at 3 min [RCT]); rep drift `1 - reps_this / reps_first >= 0.20` at the same load (hypertrophy, maintenance) or `RPE_this - RPE_first >= 1` (strength) `+30` [derived].
5. Readiness: `+30` if soreness 4 on the exercise's target muscles, `prs <= 4`, or `fatigueLocal >= 0.7` (0.7 to calibrate). Never negative [derived, no study].
6. Personal multiplier `m` per (approach, class), start 1.0, bounds [0.75, 1.5].

`R = clamp(round_to_15(B * m + A_effort_or_fail + A_short + A_cum + A_ready), min, max)`. Antagonist supersets: 90 s inside the pair (60 s when more than 10% over time budget), 120 s after it (Paz 2019, Behenck 2022 [obs]); strength main lifts never pair. Not built (S54): the app pairs only what the plan text pairs, and rests exactly the plan's own timer after a round; the 90 s and 120 s rule above is unbuilt.

Taps: "Ready early" starts the next set any time (below the min clamp on a strength main lift, one warning line); "+30 s" extends; from the min clamp an optional "ready?" prompt (Wolfe 2024 [obs, small]). Learning `m` (alpha 0.1, about 10 rests of memory) [derived]: after the next set, `m_obs = clamp((actual - adjustments) / B, 0.75, 1.5)`; if that set hit target (reps in range, RPE <= target + 0.5) `m += 0.1 * (m_obs - m)`; if it missed after an early start, no update; if it missed after resting the full R, `m += 0.1 * (min(1.5, 1.15 * m) - m)`. Warm-up sets never update `m`. After 20 rests on one exercise, a per-exercise `m` overrides the class value. Stored in `restProfile` (section 7).

The rest row always says why: "3:15 · base 3:00, your pace -15 s, last set RPE 9 vs 8 +30 s". Reason codes: `REST_FAILURE`, `REST_EFFORT_HIGH`, `REST_EFFORT_LOW`, `REST_REPS_SHORT`, `REST_LATE_SET`, `REST_DRIFT`, `REST_LOW_READINESS`, `REST_SUPERSET`.

Tests: every table cell and clamp; the failure rule replaces effort; an early start that fails never lowers `m`; `m` after 10 on-target early taps at 90 s with B 120 equals 0.75 + 0.25 x 0.9^10 (0.837) within 0.001; warm-up sets don't touch `m`.

### 6.7 Warm-up generator (`packages/engine/warmup.ts`)

Owner request 2026-09-13: warm-ups are key, using the owner's foam roller and Theragun plus cardio before lifting. Evidence: `docs/research/RESEARCH-rest-and-warmup.md` part 2. Inputs: today's exercises in order with class, muscles, working load W and reference 1RM or e1RM; approach; check-in soreness and PRS; `equipment` (section 7); a run finished within 15 min; time budget T for blocks 1-3 (default 8 min, 15 min when block 1 is 10 min). Output, in order:

1. **General** (RAMP "raise" [expert]; Barroso 2013 [RCT], Abad 2011 [obs]): 5 min easy on hypertrophy and maintenance days (skippable); 10 min easy when the first main lift's top set is >= 85% of reference 1RM. Easy = conversational, about 60% HRmax. Owned bike, rower or treadmill; with none, 3 min brisk walking or marching plus bodyweight squats. Skipped when an easy run of <= 15 min or <= 3 km (below 0.78 CS) ended within 15 min (Ribeiro 2018: 3 km at 90% threshold cost no leg-press volume, 5 km cost 12% [obs]).
2. **Soft tissue** (optional; only with a tool owned and T >= 8 min): target muscles of the first two exercises plus any trained-today muscle with soreness >= 3, capped at 4. Foam roller 90 s per muscle or side, 120 s at soreness >= 3 (Nakamura 2021 [RCT]; the soreness bump is [expert]). Percussion 60 s per muscle, never on sore muscles (Leabeater 2024 [obs]: slightly more soreness), never on prime movers before a top set >= 85% [weak]. One tool per muscle. Research default gives percussion only the muscles the roller can't reach; the owner likes the Theragun, so Settings has "Prefer Theragun where allowed", which moves any non-excluded muscle to percussion.
3. **Dynamic mobility** (no static or PNF holds before lifting; Behm 2016 [review]): 2 drills x 8-10 reps for up to 3 muscle groups, about 1 min each. Quads and glutes: bodyweight squats, walking lunges, front-to-back leg swings. Hamstrings, glutes, lower back: bodyweight good mornings, glute bridges, straight-leg kicks. Calves and ankles: knee-to-wall ankle rocks, calf raises, low pogo hops. Chest, front delts, triceps: incline push-ups, scapular push-ups, band pass-throughs. Lats, upper back, biceps, rear delts: band pull-aparts, scapular pulls, thoracic open-books. Overhead days: wall slides, band pass-throughs, prone Y-T-W. Trunk: dead bugs, bird dogs.
4. **Ramp sets** per exercise, counted in lifting time, never cut. Tier by `I = W / reference 1RM` (or e1RM; with neither, `1 / (1 + (reps + RIR) / 30)`):

| Tier | I of top work set | Ramp, % of W x reps | Rest after each step |
|---|---|---|---|
| T0 | < 0.60, or isolation | none; first exercise for a muscle group today: 1 x 10 @ 50% | 45 s |
| T1 | 0.60-0.749 | 50% x 8, 80% x 4 | 45, 90 s |
| T2 | 0.75-0.849 | 45% x 6, 65% x 4, 85% x 2 | 45, 60, 90 s |
| T3 | 0.85-0.919 | 40% x 5, 60% x 3, 75% x 2, 88% x 1 | 45, 60, 90, 120 s |
| T4 | >= 0.92 | 40% x 5, 55% x 3, 70% x 2, 82% x 1, 91% x 1 | 45, 60, 90, 120, 120 s |

The last step near 80-90% of W is anchored on crossover trials (Ribeiro 2020, Viveiros 2024 [obs]); earlier steps and rests are coach practice [expert]. Rules [derived]: round to 5 lb (.5 up); steps under the 45 lb bar become "bar x 8" and merge; drop a step equal to the previous one or to W; a secondary compound whose muscles were already trained today gets 1 x 4 @ 80% W; soreness 4 on the lift's target muscles or `prs <= 4` inserts an extra step at the mean of the first two loads x 5 [expert, no study]; a lower-body main lift after upper-body work gets its full ramp (Neves 2025).

When time is short, cut soft tissue first, then mobility to 1 drill per group, then general to 3 min. Before runs: easy runs need no warm-up beyond a slower first 5 min; tempo, interval and race efforts get 10-15 min easy, 3 min dynamic drills, then a few strides (Mortimer 2026 protocol [obs]). The UI labels soft-tissue dosing and check-in-driven changes as coach-practice rules.

Tests: the worked examples in the research file (strength squat 225 x 5 at 1RM 265 ramps 100 x 6, 145 x 4, 190 x 2; bench 240 at 1RM 250 ramps 95/130/170/195/220; overhead press 95 x 8 at e1RM 125 gives bar x 8, 60 x 4, 80 x 2); soreness 4 inserts the extra step; a 12 min easy run 10 min before lifting removes block 1; cut order under T = 5 min.

### 6.8 Plate calculator (`packages/core/plates.ts`)

Owner request 2026-09-13: show what goes on each side, color-coded, during rest for the next set, with a shorthand on the logging screen. Reference screenshots the owner shared: a barbell drawing with color plates and a per-side summary.

**Inventory** (`settings.plates`, per user, editable on first barbell exercise and in Settings): the unit; bars `[ { id, name, weight, default } ]` (default a 45 lb bar; the owner adds others such as a 35 lb bar, a trap bar or an EZ bar, weights unknown until entered); plates `[ { weight, pairs, color } ]` where `pairs` may be "enough"; optional collar weight (default 0). An exercise's bar comes from `exercises.overrides[id].bar`, defaulting to the default bar for DB equipment `barbell` and asking once for trap and EZ bars. Dumbbell and machine exercises get no calculator.

**Algorithm.** Per-side target `t = (W - bar - 2 * collar) / 2`. A bounded knapsack over plate pairs, in 0.25 lb (or 0.25 kg) units, picks the multiset that minimizes, in order: `|achieved - t|`, plate count, then prefers heavier plates. Greedy is wrong once pair counts are limited (for example no 45s left). If `t` can't be hit exactly, show the nearest loadable weight below and above, with one tap to switch the logged weight. The engine's `roundWeight` uses the same inventory, so a prescribed weight is always loadable, and `barbellStep` defaults to twice the smallest plate pair (2 x 2.5 = 5 lb). Plates go heaviest innermost.

**Between sets.** Given what's on the bar now, choose the next set's configuration that keeps the longest shared run of inner plates, then minimizes plates moved (ties broken as above). Show it as an instruction, for example "add 10 + 2.5 each side" or "take off 5, add 25". This matters most on warm-up ramps: 100 -> 125 -> 145 -> 185 -> 215 -> 245 with a 45 lb bar is 25+2.5 -> 35+5 -> 45+5 -> 45+25 -> 45+35+5 -> 45+45+10 per side.

**Colors** (the plate always carries its number; color is never the only cue):

| Plate | Default color | Basis |
|---|---|---|
| 25 kg / 55 lb | red | IWF kg colors; lb color bumpers mirror them (Vulcan Strength) [convention] |
| 20 kg / 45 lb | blue | same |
| 15 kg / 35 lb | yellow | same |
| 10 kg / 25 lb | green | same |
| 5 kg | white | IWF [convention] |
| 10 lb | white | no fixed lb convention; follows the 5 kg slot [assumption] |
| 2.5 kg, 2 kg, 1.5 kg, 1 kg, 0.5 kg | red, blue, yellow, green, white | IWF change plates [convention] |
| 5 lb, 2.5 lb, 1.25 lb | charcoal, silver, silver | no convention [assumption] |

Plates the owner actually owns may be black iron or another scheme, so each plate's color is editable; "iron" sets every plate to charcoal. Plate height in the drawing steps down with weight (full height for 25/20/15/10 kg and 55-25 lb, then smaller), as on a real bar.

**Where it shows:** (1) the logging screen, a one-line shorthand under the weight, "per side 45 · 45 · 10", as small colored plate chips, tap to open the full calculator; (2) the rest screen, the barbell drawing for the next set plus the change instruction; (3) warm-up ramp rows, shorthand chips per step; (4) a standalone calculator sheet with a weight field and the inventory.

Tests: 245 lb on a 45 lb bar gives 45+45+10 per side; with only one pair of 45s it gives 45+35+10+10 or the nearest loadable; an unreachable target returns the nearest below and above; the between-set chooser keeps inner plates across the example ramp; `roundWeight` never prescribes an unloadable weight.

## 7. Milestone M3: core data model, server, sync

Superseded. The Automerge document and WebSocket sync that were specified here are replaced by record sync: DECISIONS S11, `docs/rust-core.md` sections 4 and 5, and `docs/android-native.md` section 6. The server still runs the old code; the ROADMAP Server and sync table says what is built.

## 8. Milestone M4: phone shell (logger)

Superseded. The React phone shell was deleted (DECISIONS S13) and the phone app is native Kotlin: `docs/android-native.md`. The screens this section specified are the design reference in `docs/DESIGN.md` section 7.

## 8a. Milestone M4a: run recorder (`packages/run` + Android phone app)
Superseded as a build spec. The Capacitor shell was replaced by native Kotlin (S7, deleted) and the pipeline lives in Rust (`docs/rust-core.md` section 7, `docs/android-native.md` section 5; DECISIONS S9, S15, D11). The constants still hold: fixes written to Room one per fix and synced at run end or app open; accuracy gate 25 m; speed gate 7 m/s unless 3 consecutive fixes agree; dedupe by fix timestamp; fix timestamps only, never callback wall clock; constant-velocity Kalman with measurement noise = accuracy squared; Vincenty distance on the filtered track; pace over 20 s (30 s for audio cues); auto-pause under 0.6 m/s held 5 s, resume over 1.0 m/s held 3 s; splits at each mile interpolated; no cap on stored points; guided step machine with hysteresis; GPX and TCX export (no FIT, AGPL); elevation from terrain models on the server, never GPS altitude (USGS 3DEP 1 arc-second, else Copernicus GLO-30), averaged over about 100 m with one grade per 100 m stretch and descent counted only below -5% (DECISIONS S84). Gates still open on the real phone (ROADMAP): a 2 h locked-screen recording, TTS ducking over Spotify, replay tests within 1% of a known route length.

## 9. Milestone M5: desktop shell (stats-first, revised 2026-09-13 per DECISIONS U11)

Built. The desktop shell is DECISIONS U11 and `docs/DESIGN.md` 7.15, with the refined look (U21) and the load zoom (U27) on top. Sample data still drives it; see the ROADMAP Web and desktop table.

## 10. Milestone M6: wire check-in, engine, and the default adaptive program

Built on Android, not on the web. The phone sequence (check-in, readiness, engine bindings, LS++ evaluation, workout) is `docs/android-native.md` section 6. The web app still runs on sample data.

## 11. Milestone M7: LLM layer
Built in `server/llm.ts` and `server/coach.ts` (DECISIONS S14, U8; `docs/adr/0001-coach-open-chat.md`): structured calls are JSON-schema completions at temperature 0 with a 60 s timeout, and every feature works without the model, which only adds words or a bounded nudge inside fixed limits. Prompts draw on coach memory, the computed profile, the last 4 weeks, and today's engine output and envelope. Features: check-in free text to structured fields; envelope adjustment (validated, clamped, logged, shown beside the engine value); prescription explanation from reason codes, cross-modal ones included (6.4); recovery nudges and injury flags from engine flag codes; weekly summary from computed numbers only; goal parsing for the generator; coach-memory proposals shown for accept/reject before saving. The Coach tab wraps these in open conversation within fitness, training, health and recovery, and anything actionable still resolves to a feature above through the same validated envelope. Calls and outputs land in `llmLog` with `accepted`. Not built (section 16): speech input.

## 12. Milestone M8: generator (`packages/generator`)

Inputs: goal (hypertrophy | strength | meetPrep with date | athleticMaintenance), daysPerWeek, sessionMinutes, experience, equipment (matched against the DB's `sortedEquipment`), musclePriorities (emphasise | grow | maintain), exclusions/injuries, blockWeeks 4-6 with the last week a deload. Rules: split by days (2-3 full body, 4 upper/lower, 5-6 push/pull/legs); exercise selection from the tagged DB honouring equipment and exclusions, stable across the block, main lifts first; per-muscle weekly sets by the 6.3 volume rules (fractional-set band inside RP caps, +2 per week, deload x0.5) scaled by priority and fitted to the time budget (per work set: base rest B from 6.6 plus 40 s of set time for hypertrophy and maintenance or 30 s for strength, which lands near the old 2.5 min per set and 4 min per main-lift set; plus the warm-up from 6.7); rep ranges by goal from the owner's numbers (strength 1-6 at 80-95%; hypertrophy 8-15 at 60-80%, compounds 8-12 and isolation 12-15; maintenance 6-10); per-week parameters from the templates below; meet prep tapers per the taper table below. Output is planner text with `progress:` scripts (double progression by default), so it opens in the editor as a normal program. Tests: every generated program parses and evaluates; sets per muscle within MEV..MRV; time budget respected within 10%; meet prep ends on the date.

Splits and blocks as Evolve structures them (evolvetrainingapp.com "What are training splits" and "What is a training block", read 2026-09-13; neither cites studies, so treat as [expert/product practice] and prefer the cited rules above where they conflict):
- A **split** (microcycle) is the weekly layout; a **block** (mesocycle) sets the programming characteristics; several blocks form a **macrocycle**. Splits and blocks are chosen independently, and each block may carry its own split (Evolve's example: higher-frequency splits in strength blocks, lower frequency in hypertrophy blocks). `runPlans` weeks line up with the same block calendar.
- **Main-lift frequency** (times per week a lift or close variation is trained) by experience: beginner 2-3x; intermediate 2-4x; advanced same as intermediate by default, with two alternatives the generator may offer: 3-5x at lower per-session volume, or 1-2x at higher per-session volume. The generator's split choice must satisfy this per main lift, not only per muscle.
- **Slots.** A day is a list of slots. Movement slots are the user's main lifts (squat, bench, deadlift, or others they mark); muscle slots are accessory groups by primary muscle (upper back, biceps...). Each slot has a programming type: `strength` (lower reps, heavier; the default for main-lift slots), `accessoryLow` (moderate reps and load), `accessoryHigh` (higher reps, lower load), and `equipped` (out of scope for v1). When the goal is a main lift, add accessory work as extra main-lift slots (variations) before adding muscle slots; add muscle slots only when the goal isn't served by the main lift. Slots map onto LS++ exercises, so the generated text stays a normal program.
- **Block types:** `workCapacity` (build tolerance for training while keeping squat/bench/deadlift skill), `hypertrophy` (moderate-rep accessories, low-moderate-rep strength work), `strength` (heavy, specific), `peaking` (strength-like programming with fatigue managed into one final session; this is the meet-prep taper above). `athleticMaintenance` stays a Qala addition. Block length **2-7 weeks**, set by the distance to the goal date; with no date, the generator sequences blocks for long-term development (default order workCapacity -> hypertrophy -> strength, repeat; peaking only with a date).
- **Volume across blocks.** Evolve holds weekly volume roughly constant across blocks and changes rep ranges and proximity to failure (RPE/RIR) between them. That conflicts with the within-block +2 sets/week ramp in 6.3. Resolution (decided 2026-09-13; `docs/DECISIONS.md` T5): across blocks, volume carries over at the level the per-muscle rules reached rather than resetting to MEV; within a block, the ramp applies only in hypertrophy blocks, while strength and peaking blocks hold volume and move intensity and RPE.

Periodization choice (`docs/research/RESEARCH-design-and-programming.md` B1-B3): novices get linear (Moesgaard 2022 meta: undulating vs linear ES 0.06 untrained, 0.61 trained); trained lifters on a strength goal get DUP in hypertrophy-power-strength day order (Zourdos 2016, doi:10.1519/JSC.0000000000001165); meet prep gets blocks ending in the taper. For hypertrophy the model doesn't matter (ES 0.05), so default to linear RIR ramps. The user can override with `periodization`.

Linear strength template, squat and bench (% of reference 1RM):

| Week | Sets x reps @ load | NL85 |
|---|---|---|
| 1 | 4x5 @ 80% | 0 |
| 2 | 4x4 @ 83% | 0 |
| 3 | 5x3 @ 86% | 15 |
| 4 | 5x2 @ 89% | 10 |
| 5 | 1 @ 95% + 5x1 @ 92% | 6 |
| 6 | deload 3x3 @ 75% | 0 |

DUP strength template, per main lift (strength day capped by RPE rather than sets to failure, a Qala change from Zourdos's protocol):

| Week | Hypertrophy day | Power day | Strength day | NL85 |
|---|---|---|---|---|
| 1 | 4x8 @ 72.5% | 5x2 @ 80% | 3x5 @ 82% | 0 |
| 2 | 4x8 @ 75% | 5x2 @ 82% | 3x4 @ 85% | 12 |
| 3 | 4x7 @ 77% | 5x1 @ 85% | 3x3 @ 88% | 14 |
| 4 | 3x6 @ 79% | 4x1 @ 88% | 3x2 @ 91% | 10 |
| 5 | 3x6 @ 80% | 3x1 @ 90% | 1 @ 95% + 2x2 @ 87% | 8 |

Alternative DUP (`dupScheme: '5-3-1'`): 4x5 @ 80%, 5x3 @ 85%, 6x1 @ 90%, +2% per week. The hypertrophy day sits below the owner's 80% floor on purpose; it's a variation day inside a strength block.

Hypertrophy template (loads from inverse Epley on effective max, `pct = 100 / (1 + (reps + RIR) / 30)`, within 1.5 points of the NSCA chart):

| Week | fracSets target | RIR (RPE) compound | RIR (RPE) isolation | Compound reps (~%1RM) | Isolation reps (~%1RM) |
|---|---|---|---|---|---|
| 1 | block start (10-14) | 3 (7) | 3 (7) | 8-12 (67-73%) | 12-15 (62-67%) |
| 2 | +2 | 2-3 (7.5) | 2 (8) | 8-12 (68-75%) | 12-15 (64-68%) |
| 3 | +2 | 2 (8) | 1-2 (8.5) | 8-12 (68-75%) | 12-15 (64-70%) |
| 4 | +2 | 1-2 (8.5) | 1 (9) | 8-12 (69-77%) | 12-15 (65-70%) |
| 5 | +2, capped | 1 (9) | 0-1 (9-10) | 8-12 (70-77%) | 12-15 (65-71%) |
| 6 deload | x0.5 | 4 (6) | 4 (6) | same reps, load -10% | same |

Meet-prep taper (Pritchard 2016 doi:10.1519/JSC.0000000000001292, Travis 2020 doi:10.3390/sports8090125, Travis 2021 survey doi:10.1519/JSC.0000000000004177): one 7-10 day step with volume cut 40-50% and intensity held at 85%+ until the last heavy session. Last heavy session before the meet: deadlift 8-10 d, squat 7-9 d, bench 5-7 d. Last session of any kind: deadlift 6 d, squat 4-5 d, bench 3-4 d (typical final schemes squat 3x2, bench 3x3, deadlift 3x1). Then 2-3 days of full rest (3.5 vs 5.5 days' cessation made no difference, Pritchard 2018). This replaces the earlier Bell 2025 lift-specific rest numbers.

Generator tests add: linear and DUP output matches the tables for a given reference 1RM after plate rounding; every hypertrophy week's `fracSets_m` stays inside the band and RP caps or carries `VOLUME_CAPPED_BY_MRV`; the taper's last heavy and last sessions fall on the right days before a meet date.

Running plans (`goal: base | distance | race`, evidence in `docs/research/RESEARCH-running.md` section 6). Inputs: runs per week, current weekly distance and longest run (from history, or asked), race distance and date, optional recent race time. Rules: most running easy (below 0.78 CS; polarized or pyramidal distributions are both acceptable, default roughly 80% of time easy); one quality session per week for 3 runs/wk, two for 4+ (tempo near CS, intervals above CS, surges as the entry workout); the long run grows gradually and never exceeds 1.10 x the longest run of the previous 30 days (the same threshold the engine flags); weekly distance never grows more than 30% across two weeks; a down week every 3-4 weeks; race taper two weeks with volume cut 41-60% and intensity kept. No 10% rule. Output is a `runPlans` entry of typed `RunWorkout`s with paces derived from CS or VDOT, recomputed when `kalmanRun` updates. Tests: every generated plan satisfies both growth limits, tapers into the race date, and keeps the easy share at or above the target.

Hybrid scheduler (runs whenever both `activeProgramId` and `activeRunPlanId` are set). Takes the lifting program and the run plan for the same weeks and places runs against lifting days using the section 6.4 table: intervals and tempo on lower-body days with the run at least 6 h after lifting (24 h apart when strength is the priority), easy runs on upper-body or rest days, no hard run in the 24 h after a heavy lower-body day, no heavy lower body within 48 h of a half marathon or 5 d of a marathon. When the week can't satisfy every constraint, the user's stated priority (lifting or running) wins and the violated rule is shown as a reason. Tests: generated hybrid weeks satisfy the spacing rules or report exactly which rule was traded and why.

## 13. Milestone M9: polish, deploy, docs

Superseded by the ROADMAP. Deploy is `deploy/qala.service` plus `docs/plan-accounts-logins.md` section 7 for the VPS move; nothing in the checklist that was here is still the reference.

## 14. Verification
- `bun run test`; Rust tests only through `scripts/cargo-test-safe.sh` (a bare `cargo test` has OOM-killed the terminal twice; ROADMAP Tooling).
- Engine and LS++: the 3-week validation spec and Kalman recovery at the tolerances in `testdata/golden/`; all 60 built-ins evaluate in Rust and match the frozen goldens; GZCLP simulation matches documented progression.
- Run recording on the real phone (ROADMAP gates): a long locked-screen run with no raw-fix gap over 10 s, known-route distance within 2%, a cue heard over playing music, auto-pause at a stoplight, and the summary correct after airplane mode (sync itself is not built; ROADMAP Server and sync).
- LLM: with the model running, check-in text yields valid JSON and an in-envelope adjustment; with it stopped, logging still works and the UI says the coach is offline.
- Look: the WCAG contrast gate over `tokens.css` pairs (4.5, or 3.0 for large figures) and the dataviz validator over chart palettes, with every chart rendering its table view (DESIGN 6.2, DECISIONS S4).

## 15. Assumptions made without asking (cheap to change)

Folded into `docs/DECISIONS.md`, where each one carries its status (decided, recommended, assumption or open). Anything still genuinely open is in `docs/ROADMAP.md` (Owner decisions).

## 15a. Mockups (owner review before any build)

Done. The mockup rounds and what the owner picked in each are recorded in `docs/DECISIONS.md` section 8. The canvas is private and the files are not in this repo's docs.

## 16. Later (explicitly out of v1)

Accounts (now planned on the VPS with no Tailscale at all, `docs/DECISIONS.md` S22 and `docs/adr/0002-friends-family-auth.md`; the Tailscale Funnel idea is dropped); speech check-in; exercise illustrations (draw, license, or generate); importers (GymRun CSV, liftosaur JSON, GPX/TCX run import; PDF and voice import are `docs/rust-core.md` section 12); watch app (owner said no). Date-range controls with previous-period comparisons on the desktop workspace, and matching empty, loading and offline states for new screens (kept from the retired visual-refinement notes). Running extras: iOS native build (waits for a friend who wants runs), Runkeeper-style Feed and Challenges (social; v1 has one user), Strava upload (new API apps start at 1 connected athlete, self-upgradable to 10), Health Connect / HealthKit write-back, weather on runs, shoe mileage.

## 16a. Roadmap: run additions from the Stride review (added 2026-09-30)
From the Stride review (2026-09-30); DECISIONS R5 and R6. Route library (R5): a `Route` record with a simplified polyline, runs matched on the server over raw fixes at about 80% overlap inside a 50 m corridor (Frechet distance as fallback for out-and-back routes), a prompt to save an unmatched run as a route, and run count plus pace history per route. HR-zone coaching (R6): built once in the Rust guided machine (`run/guided.rs`), rolling HR average with the same hysteresis as pace, quiet mode cueing only on leaving the zone, HR-lost alert when the strap drops (D19); tonal cues wait on the Spotify ducking gate. The rest of Stride was already covered or conflicts with a settled decision (ACWR rejected, Flutter/Rust/Dioxus, Claude SDK, no dark mode, the Happier look). Thresholds are validated on real GPS as V01 (ROADMAP Owner decisions).

## 16b. Roadmap: bar renders (added 2026-10-01)
EZ-curl bar rendered and drawable (`bar="ez"`, DESIGN 5.8a, DECISIONS L13); it weighs 25 lb (`settings.ezBar`) and the plate picker offers it. The barbell and the trap bar (45 lb, `trapBar` in the phone's plate settings, editable) were added 2026-12-31, and each lift plans, warms up and loads with the bar of its equipment. Owed (D24, 2026-11-13): overriding the bar for one exercise. The scenes are scripts; there are no `.blend` files.

## 16c. Roadmap: run plans for beginners and for race distances
Added 2026-10-02; DECISIONS R7; evidence in `docs/research/BRIEFS.md` brief 4. Track 1 ships first (D25): the NHS Couch to 5K shape (9 weeks, 3 runs a week, walk-run intervals, repeat a week until it is passed) generated per person, with a fixed program only as fallback. It needs a `walk` step kind (a walk break is not a `recover` step), a week advance rule (completed, or a continuous-run target) instead of duplicated weeks, and defined no-baseline behaviour for the 1.10x long-run and 30% two-week growth rules, since a beginner has no threshold pace and no 30 days of history; beginner steps prescribe durations and run:walk ratios, not paces. Adherence is a requirement (Relph 2023 links non-completion to injury): planned skips that survive a bad week, a "couldn't make it" tap that costs nothing, and a quiet exit on joint pain; a manual got-through-it tap stands in until auto-pause is trusted at walk pace. Track 2 follows: 10K on coach consensus and marathon on Knopp 2024's pool of 92 sub-elite 12-week plans, the taper written for someone without a base; with no recent race the generator asks for a time or a comfortable pace and states the Riegel caveat; long-run units, fuelling, and race-week spacing from 6.4 are decided once at build. Tests: a week does not advance on a walk-break run, a skipped week shifts without repeating, growth rules report no-baseline, and a plan refuses an insufficient base.

## 16d. Roadmap: starting strength, for people who have never lifted
Added 2026-10-02; DECISIONS T12; brief 1 in `docs/research/BRIEFS.md`. A beginner path is not the intermediate program turned down; in three specific ways: there is no reference 1RM to freeze, 6.3's volume table should be RP's novice column (and the generator should use `experience` beyond main-lift frequency), and a cold lifter needs load going up often, not a deload on schedule. Split and frequency follow Faigenbaum (novice 2-3 days/week whole body, with its own slot composition). Progression stays open until the brief resolves it (double progression vs add load every session for the first block; RPE recorded and not steering at first, since a novice may not judge it). Starting weights with no 1RM are the product work: self-reported best, percentage of bodyweight, a fixed load climbing at +5 lb, or a work-up-to-a-good-set first session, with `referenceRm` gaining a fourth source. Every 6.3/6.6 rule that needs history (reactive deload median, readiness z-scores) states its cold-start behaviour. Placement decided (D27): in-app one-liners and the Coach in session, long exposition in the podcast and blog (16f), novice path ships first. Nutrition numbers reach the Coach only from sourced brief lines. Tests: generated program parses, weekly sets inside the novice column, no-baseline reported rather than violated on a fresh state.

## 16e. Roadmap: mindfulness at the start of a workout
Added 2026-10-02; DECISIONS R8; brief 3 in `docs/research/BRIEFS.md`. A recommendation, not a feature: Headspace and Waking Up (Sam Harris's app), one tap to open each on the pre-workout screen, no new rail stage, no curriculum, and nothing wired into `readiness`, `prs` or any 6.2 binding. No affiliate or referral links without an owner decision, and the copy claims nothing injury, sleep or speed related that the brief does not source. Decided (D26): links only in v1; the optional 60-second breathing fallback waits on the brief's breath-work read.

## 16f. Roadmap: the beginner podcast, body composition, and the blog
Added 2026-10-02; DECISIONS P7 and P8; decided 2026-11-13 (D28, D29, D30). Podcast: scripts before audio and sources before scripts (every claim markered to a sourced brief line in `docs/research/`, recording blocked on unresolved markers; format and episode list in `docs/podcast/`); audio from the owner's existing local TTS (Kokoro, one narrator voice pinned by name) served by the Bun server from outside the working tree, never in git, and no in-app player until episodes exist. Body composition is a product thread beside it: `bodyScans` and `bodyMeasures` records with no photos for now, weight shown as a 7-day rolling mean, and nothing fed into the engine. Blog: the owner writes it and the agent researches and edits, drafts in `docs/blog/` (format and voice rules in its README), published later as a /blog section on the Qala public site once the domain is live, about one post a month with no promise. The blog and podcast share one brief per topic.
