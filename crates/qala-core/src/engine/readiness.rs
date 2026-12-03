//! Readiness at session start: the deleted TS `engine/readiness.ts` (PLAN 6.2).
//!
//! A 0-1 score from the PRS z-score (own rolling 4-week window), the soreness grid and the
//! normalised local and systemic fatigue. Load-driven fatigue feeds the Kalman observation and
//! per-muscle bindings, not readiness directly.
//!
//! DELIBERATE DIVERGENCE from TS (docs/archive/completed.md, M1 as built): TS `predictReadiness` reads
//! fatigue as of `state.updated`. [`predict_readiness`] first decays every fatigue field from
//! `state.updated` to an explicit `now`, with the constants and the no-decay-when-`dt <= 0`
//! rule of `decayAll`, and uses `now` as the reference time of the PRS window. For
//! `now == state.updated` the result equals TS. The decay is applied value by value as each
//! fatigue number is read, which gives the same doubles as decaying a clone first.
//!
//! Dates must parse; where TS would carry NaN along these functions return a [`TimeError`].

use super::decay::{decay_value, muscle_tau, TAU_DAMAGE, TAU_SYSTEMIC};
use super::state::{Checkin, DatedValue, EngineState};
use crate::js::{js_max, js_min, ser_num, ser_opt_num};
use crate::time::{days_between, parse_iso, TimeError};
use serde::{Deserialize, Serialize};

const WINDOW_MS: i64 = 28 * 86_400_000;

/// The readiness result. `prs_z` is `null` (not omitted) before enough history exists.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Readiness {
    /// 0 to 1.
    #[serde(serialize_with = "ser_num")]
    pub score: f64,
    /// `None` before enough history.
    #[serde(default, serialize_with = "ser_opt_num")]
    pub prs_z: Option<f64>,
    /// z <= -1.5 or PRS <= 4.
    pub prs_flag: bool,
    pub sore_blocked_muscles: Vec<String>,
    pub reasons: Vec<String>,
}

fn mean(xs: &[f64]) -> f64 {
    xs.iter().fold(0.0, |a, b| a + b) / xs.len() as f64
}

fn sd(xs: &[f64], m: f64) -> f64 {
    if xs.len() < 2 {
        return 0.0;
    }
    (xs.iter().fold(0.0, |a, b| a + (b - m) * (b - m)) / (xs.len() - 1) as f64).sqrt()
}

/// `prsZScore`: where `prs` sits against the check-ins of the 28 days up to `now_iso`, or `None`
/// with fewer than two of them. A zero spread gives 0.
///
/// Errors only when `now_iso` does not parse. A history entry whose own date does not parse is
/// left out, as TS leaves it out when `NaN >= cutoff` is false.
pub fn prs_z_score(
    history: &[DatedValue],
    now_iso: &str,
    prs: f64,
) -> Result<Option<f64>, TimeError> {
    let cutoff = parse_iso(now_iso)? - WINDOW_MS;
    let vals: Vec<f64> = history
        .iter()
        .filter(|h| parse_iso(&h.date).is_ok_and(|ms| ms >= cutoff))
        .map(|h| h.value)
        .collect();
    if vals.len() < 2 {
        return Ok(None);
    }
    let m = mean(&vals);
    let s = sd(&vals, m);
    if s < 1e-9 {
        return Ok(Some(0.0));
    }
    Ok(Some((prs - m) / s))
}

/// Normalised local fatigue 0-1 for bindings and rest (calibrated scale): about 8 hard
/// set-equivalents is 1.0, clamped to `[0, 1]`.
pub fn fatigue_local(gm: f64) -> f64 {
    js_min(1.0, js_max(0.0, gm / 8.0))
}

/// The readiness math with every fatigue value decayed by `dt` days as it is read (`dt <= 0`
/// reads the stored values) and `now_iso` as the reference time of the PRS window.
fn readiness_at(
    state: &EngineState,
    checkin: &Checkin,
    session_muscles: &[String],
    now_iso: &str,
    dt: f64,
) -> Result<Readiness, TimeError> {
    let fatigue_muscle = |m: &str| {
        state
            .fatigue_muscle
            .get(m)
            .map_or(0.0, |v| decay_value(*v, dt, muscle_tau(m)))
    };
    let fatigue_damage = |m: &str| {
        state
            .fatigue_damage
            .get(m)
            .map_or(0.0, |v| decay_value(*v, dt, TAU_DAMAGE))
    };
    let fatigue_systemic = decay_value(state.fatigue_systemic, dt, TAU_SYSTEMIC);

    let mut reasons: Vec<String> = Vec::new();
    let mut score = 1.0;
    let prs_z = prs_z_score(&state.prs_history, now_iso, checkin.prs)?;
    let prs_flag = prs_z.is_some_and(|z| z <= -1.5) || checkin.prs <= 4.0;
    if prs_flag {
        score -= 0.3;
        reasons.push(
            if checkin.prs <= 4.0 {
                "prs-low"
            } else {
                "prs-z-low"
            }
            .to_string(),
        );
    } else if prs_z.is_some_and(|z| z < -1.0) {
        score -= 0.15;
        reasons.push("prs-dipping".to_string());
    }
    let soreness_is = |m: &str, level: f64| checkin.soreness.get(m) == Some(&level);
    let sore_blocked: Vec<String> = session_muscles
        .iter()
        .filter(|m| soreness_is(m, 4.0))
        .cloned()
        .collect();
    if !sore_blocked.is_empty() {
        score -= 0.2;
        reasons.push(format!("sore-blocked:{}", sore_blocked.join(",")));
    } else if session_muscles.iter().any(|m| soreness_is(m, 3.0)) {
        score -= 0.05;
        reasons.push("sore-healing".to_string());
    }
    let g_session = if session_muscles.is_empty() {
        0.0
    } else {
        session_muscles
            .iter()
            .fold(0.0, |a, m| a + fatigue_muscle(m) + fatigue_damage(m))
            / session_muscles.len() as f64
    };
    let local_penalty = js_min(0.2, 0.2 * fatigue_local(g_session));
    if local_penalty > 0.01 {
        score -= local_penalty;
        reasons.push("local-fatigue".to_string());
    }
    let sys_penalty = js_min(0.15, 0.15 * js_min(1.0, fatigue_systemic / 6.0));
    if sys_penalty > 0.01 {
        score -= sys_penalty;
        reasons.push("systemic-fatigue".to_string());
    }
    Ok(Readiness {
        score: js_min(1.0, js_max(0.0, score)),
        prs_z,
        prs_flag,
        sore_blocked_muscles: sore_blocked,
        reasons,
    })
}

/// Readiness at `now_iso`: decays the state from `state.updated` to `now_iso` first (see the
/// module docs), then runs the readiness math. `session_muscles` defaults to the check-in's
/// soreness keys in sorted order (TS uses insertion order; the order only affects the
/// `sore-blocked:` reason text and the last bits of the fatigue average). Errors when
/// `state.updated` or `now_iso` does not parse.
pub fn predict_readiness(
    state: &EngineState,
    checkin: &Checkin,
    session_muscles: Option<&[String]>,
    now_iso: &str,
) -> Result<Readiness, TimeError> {
    let dt = days_between(&state.updated, now_iso)?;
    match session_muscles {
        Some(muscles) => readiness_at(state, checkin, muscles, now_iso, dt),
        None => {
            let muscles: Vec<String> = checkin.soreness.keys().cloned().collect();
            readiness_at(state, checkin, &muscles, now_iso, dt)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::engine::state::initial_state;

    #[test]
    fn bad_dates_are_errors_and_corrupt_history_date_is_skipped() {
        let mut s = initial_state();
        let c = Checkin { prs: 8.0, soreness: Default::default() };
        assert!(predict_readiness(&s, &c, None, "oops").is_err());
        s.updated = "oops".into();
        assert!(predict_readiness(&s, &c, None, "2026-03-01T12:00:00Z").is_err());

        let hist = vec![
            DatedValue { date: "2026-02-01T12:00:00Z".into(), value: 6.0 },
            DatedValue { date: "2026-02-20T12:00:00Z".into(), value: 10.0 },
            DatedValue { date: "oops".into(), value: 99.0 },
        ];
        assert!(prs_z_score(&hist, "2026-03-01T12:00:00Z", 4.0).unwrap().is_some());
        assert!(prs_z_score(&hist, "oops", 4.0).is_err());
    }
}
