//! Discrete-time decay: the deleted TS `engine/decay.ts`, plus `decayAll` from mod.ts.
//!
//! `x_t = x_{t-1} * exp(-dt/tau) + k*input`, with `dt` in days from ISO 8601 instants (exact
//! milliseconds, so DST and month lengths cannot skew it).

use super::state::EngineState;
use crate::js::is_js_whitespace;
use std::collections::BTreeMap;

pub use crate::time::days_between;

pub const TAU_FITNESS_LIFT: f64 = 45.0;
pub const TAU_SYSTEMIC: f64 = 10.0;
pub const TAU_FITNESS_RUN: f64 = 42.0;
pub const TAU_DAMAGE: f64 = 5.0;

/// `x * exp(-dt/tau)`; unchanged when `dt` is not positive (or NaN).
pub fn decay_value(x: f64, dt_days: f64, tau: f64) -> f64 {
    if dt_days.is_nan() || dt_days <= 0.0 {
        return x;
    }
    x * (-dt_days / tau).exp()
}

/// Decay then add `k * input`.
pub fn apply_input(x: f64, dt_days: f64, tau: f64, k: f64, input: f64) -> f64 {
    decay_value(x, dt_days, tau) + k * input
}

/// Decays every value of a record with a per-key tau.
pub fn decay_record(
    rec: &BTreeMap<String, f64>,
    dt_days: f64,
    tau_for: impl Fn(&str) -> f64,
) -> BTreeMap<String, f64> {
    rec.iter()
        .map(|(k, v)| (k.clone(), decay_value(*v, dt_days, tau_for(k))))
        .collect()
}

/// Muscle ids with the slower 2.5 d fatigue tau, after lowercasing and dropping `_` and spaces.
const TAU_2_5: [&str; 11] = [
    "lats",
    "upperback",
    "upper-back",
    "back",
    "quads",
    "quadriceps",
    "hamstrings",
    "glutes",
    "calves",
    "lowerback",
    "lower-back",
];

/// Per-muscle fatigue tau (PLAN 6.2): 2.0 d default, 2.5 d for posterior and large groups.
pub fn muscle_tau(muscle: &str) -> f64 {
    let key: String = muscle
        .to_lowercase()
        .chars()
        .filter(|c| *c != '_' && !is_js_whitespace(*c))
        .collect();
    if TAU_2_5.contains(&key.as_str()) {
        2.5
    } else {
        2.0
    }
}

/// `decayAll` in mod.ts: decays every fitness and fatigue field of `s` by `dt` days in place.
/// A `dt` that is not positive leaves the state untouched.
pub fn decay_all(s: &mut EngineState, dt: f64) {
    if dt.is_nan() || dt <= 0.0 {
        return;
    }
    for v in s.fitness.values_mut() {
        *v = decay_value(*v, dt, TAU_FITNESS_LIFT);
    }
    s.fatigue_muscle = decay_record(&s.fatigue_muscle, dt, muscle_tau);
    s.run_fatigue_muscle = decay_record(&s.run_fatigue_muscle, dt, muscle_tau);
    for v in s.fatigue_damage.values_mut() {
        *v = decay_value(*v, dt, TAU_DAMAGE);
    }
    for v in s.run_fatigue_damage.values_mut() {
        *v = decay_value(*v, dt, TAU_DAMAGE);
    }
    s.fatigue_systemic = decay_value(s.fatigue_systemic, dt, TAU_SYSTEMIC);
    s.fitness_run = decay_value(s.fitness_run, dt, TAU_FITNESS_RUN);
}

