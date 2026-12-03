//! `logSession` and `calibrate`: the deleted TS `engine/mod.ts` lines 72-301 and 475-482.
//!
//! The order of operations and of floating point sums follows the TS line by line, so the
//! doubles match. Dates must parse: where `Date.parse` would give NaN and the TS code would
//! carry on silently, these functions return a [`TimeError`] and leave the input state alone.
//!
//! Differences from TS, all unobservable for valid input:
//! - `clone` is a Rust `clone`, not `JSON.parse(JSON.stringify(s))`. The JSON round trip would
//!   turn a NaN or infinite field into `null`, which TS then reads as 0.
//! - `liftInput` in `applyLift` is written but never read in TS, so it is not computed here.
//! - `calibrate` parses every date up front (an invalid one is an error) and sorts on the
//!   parsed milliseconds with a stable sort, which is what the TS comparator does for valid dates.

use super::decay::{days_between, decay_all};
use super::e1rm::best_observation;
use super::kalman::{init_kalman, kalman_update};
use super::running::{
    critical_speed, descent_damage, intensity_factor, mean_gap_factor, rbe_factor, rtss,
    run_set_equivalents, run_zone, srpe_load_ratio, vdot_from_effort, RunZone, ZONE_STEADY,
};
use super::state::{
    initial_state, is_lower_body_lift, BestEffort, Checkin, DailyLoad, DatedValue, EngineState,
    JointPainEntry, LastCheckin, LastRun, LiftSessionLog, LiftWorkout, ReferenceRm, RunLog,
    RunWorkout, SrpeRtssPair, Workout,
};
use crate::js::{js_max, js_min, js_truthy};
use crate::time::{parse_iso, TimeError};
use std::collections::BTreeMap;

/// Fatigue weight of one working set: `1 + 0.1 * (rpe - 8)` clamped to 0.5..=1.5, with RPE
/// falling back to the target RPE and then to 8.
pub fn set_factor(rpe: Option<f64>, target_rpe: Option<f64>) -> f64 {
    let r = rpe.or(target_rpe).unwrap_or(8.0);
    js_min(1.5, js_max(0.5, 1.0 + 0.1 * (r - 8.0)))
}

/// `rec[key] = (rec[key] ?? 0) + v`.
fn add_to(rec: &mut BTreeMap<String, f64>, key: &str, v: f64) {
    *rec.entry(key.to_string()).or_insert(0.0) += v;
}

/// `Date.parse` as a double: NaN when the text does not parse, so comparisons come out false.
fn ms_or_nan(iso: &str) -> f64 {
    parse_iso(iso).map_or(f64::NAN, |ms| ms as f64)
}

/// The check-in bookkeeping of `applyLift`: PRS history, the two soreness snapshots and
/// `lastCheckin`. The adapter uses it for standalone check-ins on rest days.
pub fn apply_checkin(s: &mut EngineState, date: &str, checkin: &Checkin) {
    s.prs_history.push(DatedValue {
        date: date.to_string(),
        value: checkin.prs,
    });
    s.soreness_prev_prev = s.soreness_prev.take();
    s.soreness_prev = Some(checkin.soreness.clone());
    s.last_checkin = Some(LastCheckin {
        prs: checkin.prs,
        soreness: checkin.soreness.clone(),
        date: date.to_string(),
    });
}

/// `applyLift`: adds a lift session's fatigue, fitness, Kalman observations and logs to `s`.
/// `s` is assumed to be already decayed to the workout's date.
pub fn apply_lift(s: &mut EngineState, w: &LiftWorkout) {
    let mut quad_set_eq = 0.0;
    let mut heavy_lower = false;
    for e in &w.entries {
        let main = e
            .is_main
            .unwrap_or_else(|| s.main_lifts.iter().any(|m| m == &e.exercise_id));
        // Snapshot the e1RM observation's inputs before this entry's own sets add to
        // fitness and fatigue below: the Kalman filter must be fit against the state the lifter
        // carried into the set, not state already inflated by the sets that produced it.
        let prev_fitness = s.fitness.get(&e.exercise_id).copied().unwrap_or(0.0);
        let prev_gw = if main {
            let targets = e.targets.iter().fold(0.0, |a, t| {
                a + s.fatigue_muscle.get(t).copied().unwrap_or(0.0)
            });
            let synergists = e.synergists.iter().fold(0.0, |a, m| {
                a + 0.5 * s.fatigue_muscle.get(m).copied().unwrap_or(0.0)
            });
            targets + synergists
        } else {
            0.0
        };
        let mut vol_load = 0.0;
        for set in &e.sets {
            if !set.completed || set.warmup {
                continue;
            }
            let f = set_factor(set.rpe, set.target_rpe);
            for t in &e.targets {
                add_to(&mut s.fatigue_muscle, t, f);
            }
            for sy in &e.synergists {
                add_to(&mut s.fatigue_muscle, sy, 0.5 * f);
            }
            vol_load += set.w * set.r;
            if e.targets.iter().any(|t| t.to_lowercase().contains("quad")) {
                quad_set_eq += f;
            }
            if set.joint_pain {
                s.joint_pain_log.push(JointPainEntry {
                    date: w.date.clone(),
                    exercise_id: e.exercise_id.clone(),
                });
            }
        }
        if main {
            // The reference 1RM updates only on a new tested 1RM; the engine has no block
            // boundary concept yet (docs/CONTEXT.md).
            let est = s
                .reference_rm
                .get(&e.exercise_id)
                .map_or(100.0, |r| r.weight);
            s.fitness.insert(
                e.exercise_id.clone(),
                prev_fitness + vol_load / js_max(1.0, est),
            );
            if let Some(obs) = best_observation(&e.sets) {
                // The seed value of p0 is inert: the first observation exact-fits p0 to y.
                let k = s
                    .kalman
                    .entry(e.exercise_id.clone())
                    .or_insert_with(|| init_kalman(est, 0.5, 4.0, 4.0))
                    .clone();
                let noise = if obs.tested { 0.25 } else { 1.0 };
                // `lastRun.date` is the run's start; the gap to the lift is measured from when
                // the run actually ended.
                let run_before_lift = match &s.last_run {
                    Some(lr) => {
                        let last_run_end_ms = ms_or_nan(&lr.date) + lr.minutes * 60_000.0;
                        (ms_or_nan(&w.date) - last_run_end_ms) / 3_600_000.0 < 8.0
                            && lr.minutes >= 30.0
                            && is_lower_body_lift(&e.exercise_id)
                    }
                    None => false,
                };
                let updated = kalman_update(
                    &k,
                    prev_fitness,
                    prev_gw + s.fatigue_systemic,
                    obs.e1rm,
                    if run_before_lift { noise * 2.0 } else { noise },
                );
                s.kalman.insert(e.exercise_id.clone(), updated);
                s.e1rm_obs
                    .entry(e.exercise_id.clone())
                    .or_default()
                    .push(DatedValue {
                        date: w.date.clone(),
                        value: obs.e1rm,
                    });
                if obs.tested {
                    s.reference_rm.insert(
                        e.exercise_id.clone(),
                        ReferenceRm {
                            weight: obs.e1rm,
                            date: w.date.clone(),
                            source: "tested".to_string(),
                        },
                    );
                }
            }
        }
        if is_lower_body_lift(&e.exercise_id) && vol_load > 0.0 {
            heavy_lower = true;
        }
    }
    // `w.srpe !== undefined && w.minutes` is a truthiness test on minutes: 0 skips it.
    let srpe_load = match (w.srpe, w.minutes) {
        (Some(srpe), Some(minutes)) if js_truthy(minutes) => Some((srpe * minutes) / 100.0),
        _ => None,
    };
    if let Some(load) = srpe_load {
        s.fatigue_systemic += load;
    }
    s.lift_sessions.push(LiftSessionLog {
        date: w.date.clone(),
        quad_set_eq,
        heavy_lower,
        srpe: w.srpe,
    });
    if let Some(c) = &w.checkin {
        apply_checkin(s, &w.date, c);
    }
    if let Some(load) = srpe_load {
        s.daily_load.push(DailyLoad {
            date: w.date.clone(),
            load,
        });
    }
}

/// `applyRun`: adds a run's load, fatigue, fitness and logs to `s`, which is assumed to be
/// already decayed to the run's date.
///
/// Errors only when `w.date` does not parse, before `s` is touched.
pub fn apply_run(s: &mut EngineState, w: &RunWorkout) -> Result<(), TimeError> {
    // Snapshot for the Kalman VDOT observation below, before this run's own load contributes
    // to fitnessRun and fatigueSystemic (same reasoning as the lift-side snapshot).
    let prev_fatigue_systemic = s.fatigue_systemic;
    let prev_fitness_run = s.fitness_run;
    let speed = if w.moving_sec > 0.0 {
        w.distance_m / w.moving_sec
    } else {
        0.0
    };
    let gap = mean_gap_factor(w.grade_profile.as_deref());
    let ngp_speed = speed * gap;
    let cs = critical_speed(&s.best_efforts, &w.date)?;
    // `cs ? ... : 1.0` is a truthiness test (0 falls to 1.0) while `cs ?? ...` below is
    // nullish (0 stays 0).
    let z: RunZone = match cs {
        Some(c) if js_truthy(c) => run_zone(ngp_speed, c),
        _ => ZONE_STEADY,
    };
    let threshold = cs.unwrap_or(if speed > 0.0 { speed } else { 1.0 });
    let intensity = intensity_factor(ngp_speed, threshold);
    let hours = w.moving_sec / 3600.0;
    let r_tss = rtss(hours, intensity);
    // Systemic load: same formula as lifting; fall back to the fitted ratio or the prior.
    let minutes = w.minutes.unwrap_or(w.moving_sec / 60.0);
    let sys_load = if let Some(srpe) = w.srpe {
        let load = (srpe * minutes) / 100.0;
        s.srpe_rtss_pairs.push(SrpeRtssPair {
            srpe_load: load,
            r_tss,
        });
        load
    } else {
        (r_tss / 100.0) * srpe_load_ratio(&s.srpe_rtss_pairs)
    };
    s.fatigue_systemic += sys_load;
    s.daily_load.push(DailyLoad {
        date: w.date.clone(),
        load: sys_load,
    });
    // Per-muscle set-equivalents; km after minute 120 go to D_m.
    let km = w.distance_m / 1000.0;
    let frac_damage = if minutes > 120.0 {
        js_min(1.0, (minutes - 120.0) / minutes)
    } else {
        0.0
    };
    let eq = run_set_equivalents(km, z);
    let gm_part = 1.0 - frac_damage;
    let parts = [
        ("quads", eq.quads),
        ("calves", eq.calves),
        ("glutes", eq.glutes),
        ("hamstrings", eq.hamstrings),
    ];
    for (m, v) in parts {
        add_to(&mut s.fatigue_muscle, m, v * gm_part);
        add_to(&mut s.fatigue_damage, m, v * frac_damage);
        add_to(&mut s.run_fatigue_muscle, m, v * gm_part);
        add_to(&mut s.run_fatigue_damage, m, v * frac_damage);
    }
    // Eccentric damage into D_m with the repeated bout effect. The 42 d filter has no lower
    // bound in TS, so a run dated after this one counts too.
    let w_ms = ms_or_nan(&w.date);
    let n = s
        .runs
        .iter()
        .filter(|r| w_ms - ms_or_nan(&r.date) <= 42.0 * 86_400_000.0 && r.descent_m >= 200.0)
        .count();
    let dd = descent_damage(w.descent_m.unwrap_or(0.0), rbe_factor(n as f64));
    add_to(&mut s.fatigue_damage, "quads", dd.quads);
    add_to(&mut s.fatigue_damage, "calves", dd.calves);
    add_to(&mut s.run_fatigue_damage, "quads", dd.quads);
    add_to(&mut s.run_fatigue_damage, "calves", dd.calves);
    // Fitness plus the Kalman VDOT observation (3.5 to 230 min, sRPE >= 8).
    s.fitness_run += r_tss / 100.0;
    let mins = w.moving_sec / 60.0;
    if (3.5..=230.0).contains(&mins) && w.srpe.unwrap_or(0.0) >= 8.0 && w.distance_m > 0.0 {
        let vdot = vdot_from_effort(w.distance_m, w.moving_sec);
        s.kalman_run = kalman_update(
            &s.kalman_run,
            prev_fitness_run,
            prev_fatigue_systemic,
            vdot,
            1.0,
        );
    }
    if w.distance_m > 0.0 {
        s.best_efforts.push(BestEffort {
            distance_m: w.distance_m,
            seconds: w.moving_sec,
            date: w.date.clone(),
        });
    }
    s.runs.push(RunLog {
        date: w.date.clone(),
        distance_m: w.distance_m,
        moving_sec: w.moving_sec,
        descent_m: w.descent_m.unwrap_or(0.0),
        z,
    });
    s.last_run = Some(LastRun {
        date: w.date.clone(),
        minutes,
        distance_m: w.distance_m,
        z,
    });
    Ok(())
}

/// `logSession` on a state in place: decay to the workout's date (never backwards), apply the
/// workout, stamp `updated`. Errors, with `s` untouched, when `s.updated` or the workout date
/// does not parse.
pub fn log_session_mut(s: &mut EngineState, workout: &Workout) -> Result<(), TimeError> {
    let dt = days_between(&s.updated, workout.date())?;
    decay_all(s, js_max(0.0, dt));
    match workout {
        Workout::Lift(w) => apply_lift(s, w),
        // The only error is an unparseable date, which `days_between` already ruled out.
        Workout::Run(w) => apply_run(s, w)?,
    }
    s.updated = workout.date().to_string();
    Ok(())
}

/// `logSession(state, workout)`: a pure update. Clones `state`, decays it to the workout date,
/// applies the workout and sets `updated` to the workout date (kept verbatim).
pub fn log_session(state: &EngineState, workout: &Workout) -> Result<EngineState, TimeError> {
    let mut s = state.clone();
    log_session_mut(&mut s, workout)?;
    Ok(s)
}

/// `calibrate(history)`: replays a history in chronological order from the initial state. The
/// sort is stable, so workouts at the same instant keep their input order.
pub fn calibrate(history: &[Workout]) -> Result<EngineState, TimeError> {
    let mut ordered: Vec<(i64, &Workout)> = Vec::with_capacity(history.len());
    for w in history {
        ordered.push((parse_iso(w.date())?, w));
    }
    ordered.sort_by_key(|(ms, _)| *ms);
    let mut s = initial_state();
    for (_, w) in ordered {
        log_session_mut(&mut s, w)?;
    }
    Ok(s)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::engine::state::initial_state;

    #[test]
    fn invalid_dates_are_errors_and_leave_the_state_alone() {
        let s = initial_state();
        let bad = Workout::Lift(LiftWorkout {
            id: "b".into(), date: "not a date".into(), entries: vec![],
            checkin: None, perf: None, srpe: None, minutes: None,
        });
        let ok = Workout::Lift(LiftWorkout {
            id: "o".into(), date: "2026-01-05T10:00:00Z".into(), entries: vec![],
            checkin: None, perf: None, srpe: None, minutes: None,
        });
        assert!(log_session(&s, &bad).is_err());
        let mut broken = s.clone();
        broken.updated = "nope".into();
        assert!(log_session(&broken, &ok).is_err());
        let bad_run = Workout::Run(RunWorkout {
            id: "r".into(), date: "2026-13-01T00:00:00Z".into(),
            distance_m: 5000.0, moving_sec: 1500.0, elapsed_sec: 1500.0,
            grade_profile: None, descent_m: None, hr_trimp: None, srpe: None, minutes: None,
        });
        assert!(log_session(&s, &bad_run).is_err());
        let mut m = s.clone();
        assert!(log_session_mut(&mut m, &bad).is_err());
        assert_eq!(m, s);
        assert!(calibrate(&[ok, bad]).is_err());
    }
}
