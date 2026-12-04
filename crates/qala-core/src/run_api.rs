//! JSON boundary for the run pipeline, in the style of `api.rs`: one request string in, the
//! envelope `{"v":1,"result":...}` out. The batch call is stateless; the recorder is the first
//! stateful export (DECISIONS S6 said state in, state out), so these functions take the
//! [`Recorder`] the shim keeps behind a mutex.
//!
//! Requests (camelCase, like the TS options):
//!
//! - `process_run`: `{v, fixes: [Fix], opts?: Opts}` -> `ProcessedRun`.
//! - `recorder_new`: `{v, opts?: Opts}`.
//! - `recorder_push_fix`: `{v, t, lat, lon, acc, hr?, cad?, ele?}` -> `{events, live}`. One fix per
//!   call, so a push costs microseconds and nothing columnar crosses the boundary (recovery
//!   replays fix by fix; add a byte array only if that measures slow).
//! - `recorder_advance`: `{v}` -> `{events, live}`; `recorder_finish`: `{v}` -> `ProcessedRun`.
//!
//! `Opts` is `{filter?, autopause?, splits?, splitM?, workout?, guided?, cues?}`: `filter` is
//! `{accuracyGateM?, speedGateMps?, reanchorCount?, accelNoise?}`, `autopause` is `{lowMps?,
//! lowHoldSec?, highMps?, highHoldSec?}`, `splits` is `{splitM?, minPartialM?}` (`splitM` beside it
//! is the shorthand that wins), `workout` is `{steps: [{kind, distanceM?, seconds?, targetMps?,
//! paceLoMps?, paceHiMps?, hrZone?, repeat?}]}`, `guided` is `{toleranceMps?, promptCooldownSec?}`
//! and `cues` is `{everyDistM?, everySec?}` (metres and moving seconds; the app converts the
//! user's mile setting). Unknown keys in `Opts` and its sections are an error, so a typo cannot
//! silently fall back to a default.
//!
//! Errors: a malformed request or an option the pipeline refuses is `InvalidInput`; a non-finite
//! number in a fix, a bad option value, or a push after `finish` is `Evaluation`. Where TS drops a
//! non-finite fix, this boundary rejects it (docs/rust-core.md 3).

use crate::api::{parse_request, respond, ApiError, ApiResult};
use crate::availability::{Availability, DaySkip};
use crate::engine::running::evaluate_running_flags;
use crate::engine::state::RunLog;
use crate::run::autopause::AutoPauseOptions;
use crate::run::cues::CueConfig;
use crate::run::filter::FilterOptions;
use crate::run::guided::GuidedOptions;
use crate::run::plan::{
    evaluate_run_plan as eval_plan, generate_run_plan as gen_plan, GenerateRunPlanRequest,
    RunPlanLogEntry, RunPlanOutcome, StructuredRunPlan,
};
use crate::run::splits::{valid_split_m, SplitOptions};
use crate::run::{process_run as run_batch, Fix, Recorder, RecorderConfig, RunError, RunWorkout};
use serde::Deserialize;
use std::collections::BTreeMap;

#[derive(Deserialize, Default)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct FilterReq {
    accuracy_gate_m: Option<f64>,
    speed_gate_mps: Option<f64>,
    reanchor_count: Option<u32>,
    accel_noise: Option<f64>,
}

#[derive(Deserialize, Default)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct AutoPauseReq {
    low_mps: Option<f64>,
    low_hold_sec: Option<f64>,
    high_mps: Option<f64>,
    high_hold_sec: Option<f64>,
}

#[derive(Deserialize, Default)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct SplitsReq {
    split_m: Option<f64>,
    min_partial_m: Option<f64>,
}

#[derive(Deserialize, Default)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct GuidedReq {
    tolerance_mps: Option<f64>,
    prompt_cooldown_sec: Option<f64>,
}

#[derive(Deserialize, Default)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct CuesReq {
    every_dist_m: Option<f64>,
    every_sec: Option<f64>,
}

#[derive(Deserialize, Default)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct OptsReq {
    filter: Option<FilterReq>,
    autopause: Option<AutoPauseReq>,
    splits: Option<SplitsReq>,
    split_m: Option<f64>,
    workout: Option<RunWorkout>,
    guided: Option<GuidedReq>,
    cues: Option<CuesReq>,
}

#[derive(Deserialize)]
struct ProcessRunReq {
    fixes: Vec<Fix>,
    #[serde(default)]
    opts: Option<OptsReq>,
}

#[derive(Deserialize)]
struct RecorderNewReq {
    #[serde(default)]
    opts: Option<OptsReq>,
}

fn run_err(e: RunError) -> ApiError {
    match e {
        RunError::InvalidOption(m) => ApiError::InvalidInput(m),
        RunError::Finished => ApiError::Evaluation(e.to_string()),
    }
}

fn finite(name: &str, v: Option<f64>) -> Result<Option<f64>, ApiError> {
    match v {
        Some(x) if !x.is_finite() => Err(ApiError::Evaluation(format!(
            "{name} must be a finite number, got {x}"
        ))),
        other => Ok(other),
    }
}

fn check_fix(fix: &Fix) -> Result<(), ApiError> {
    for (name, v) in [
        ("t", fix.t),
        ("lat", fix.lat),
        ("lon", fix.lon),
        ("acc", fix.acc),
    ] {
        if !v.is_finite() {
            return Err(ApiError::Evaluation(format!(
                "fix.{name} must be a finite number, got {v}"
            )));
        }
    }
    finite("fix.hr", fix.hr)?;
    finite("fix.cad", fix.cad)?;
    finite("fix.ele", fix.ele)?;
    Ok(())
}

fn build_config(opts: Option<OptsReq>) -> Result<RecorderConfig, ApiError> {
    let o = opts.unwrap_or_default();
    let f = o.filter.unwrap_or_default();
    let a = o.autopause.unwrap_or_default();
    let s = o.splits.unwrap_or_default();
    let g = o.guided.unwrap_or_default();
    let c = o.cues.unwrap_or_default();
    // `splitM` beside `splits` is the TS shorthand and wins over `splits.splitM`.
    let split_m = finite("splitM", o.split_m.or(s.split_m))?;
    if let Some(m) = split_m {
        if !valid_split_m(m) {
            return Err(ApiError::InvalidInput(format!(
                "splitM must be at least 1 metre, got {m}"
            )));
        }
    }
    let workout = match o.workout {
        Some(w) => {
            for (i, st) in w.steps.iter().enumerate() {
                for (name, v) in [
                    ("distanceM", st.distance_m),
                    ("seconds", st.seconds),
                    ("targetMps", st.target_mps),
                    ("paceLoMps", st.pace_lo_mps),
                    ("paceHiMps", st.pace_hi_mps),
                    ("hrZone", st.hr_zone),
                    ("repeat", st.repeat),
                ] {
                    finite(&format!("workout.steps[{i}].{name}"), v)?;
                }
            }
            Some(w)
        }
        None => None,
    };
    Ok(RecorderConfig {
        filter: FilterOptions {
            accuracy_gate_m: finite("filter.accuracyGateM", f.accuracy_gate_m)?,
            speed_gate_mps: finite("filter.speedGateMps", f.speed_gate_mps)?,
            reanchor_count: f.reanchor_count,
            accel_noise: finite("filter.accelNoise", f.accel_noise)?,
        },
        autopause: AutoPauseOptions {
            low_mps: finite("autopause.lowMps", a.low_mps)?,
            low_hold_sec: finite("autopause.lowHoldSec", a.low_hold_sec)?,
            high_mps: finite("autopause.highMps", a.high_mps)?,
            high_hold_sec: finite("autopause.highHoldSec", a.high_hold_sec)?,
        },
        splits: SplitOptions {
            split_m,
            min_partial_m: finite("splits.minPartialM", s.min_partial_m)?,
        },
        workout,
        guided: GuidedOptions {
            tolerance_mps: finite("guided.toleranceMps", g.tolerance_mps)?,
            prompt_cooldown_sec: finite("guided.promptCooldownSec", g.prompt_cooldown_sec)?,
        },
        cues: CueConfig {
            every_dist_m: finite("cues.everyDistM", c.every_dist_m)?,
            every_sec: finite("cues.everySec", c.every_sec)?,
        },
    })
}

/// `{v, fixes, opts?}` -> the batch `ProcessedRun` (push every fix, then finish).
pub fn process_run(request: &str) -> ApiResult {
    let r: ProcessRunReq = parse_request(request)?;
    for fix in &r.fixes {
        check_fix(fix)?;
    }
    let cfg = build_config(r.opts)?;
    let run = run_batch(&r.fixes, &cfg).map_err(run_err)?;
    respond(&run)
}

/// `{v, opts?}` -> a new recorder.
pub fn recorder_new(request: &str) -> Result<Recorder, ApiError> {
    let r: RecorderNewReq = parse_request(request)?;
    let cfg = build_config(r.opts)?;
    Recorder::new(&cfg).map_err(run_err)
}

/// One raw fix (`{v, t, lat, lon, acc, hr?, cad?, ele?}`) -> `{events, live}`.
pub fn recorder_push_fix(rec: &mut Recorder, request: &str) -> ApiResult {
    let fix: Fix = parse_request(request)?;
    check_fix(&fix)?;
    respond(&rec.push_fix(&fix).map_err(run_err)?)
}

/// End the current guided step by hand: `{events, live}`.
pub fn recorder_advance(rec: &mut Recorder) -> ApiResult {
    respond(&rec.advance().map_err(run_err)?)
}

/// Close the run: the batch `ProcessedRun` over everything pushed. Pushing afterwards is an error.
pub fn recorder_finish(rec: &mut Recorder) -> ApiResult {
    respond(&rec.finish().map_err(run_err)?)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct TickReq {
    elapsed_sec: f64,
}

/// Advance an indoor/treadmill recorder by elapsed moving seconds (`{v, elapsedSec}`) -> `{events, live}`.
pub fn recorder_tick(rec: &mut Recorder, request: &str) -> ApiResult {
    let r: TickReq = parse_request(request)?;
    finite("elapsedSec", Some(r.elapsed_sec))?;
    respond(&rec.tick(r.elapsed_sec).map_err(run_err)?)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct GenerateRunPlanEnvelope {
    request: GenerateRunPlanRequest,
}

/// `{v, request}` -> `GenerateRunPlanResult` (`Generated` or `Refused`).
pub fn generate_run_plan(request: &str) -> ApiResult {
    let r: GenerateRunPlanEnvelope = parse_request(request)?;
    let out = gen_plan(&r.request).map_err(|e| ApiError::Evaluation(e.to_string()))?;
    respond(&out)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct EvaluateRunPlanReq {
    plan: StructuredRunPlan,
    #[serde(default)]
    runs: Vec<RunPlanLogEntry>,
    #[serde(default)]
    skips: Vec<DaySkip>,
    #[serde(default)]
    availability: Availability,
    #[serde(default)]
    outcomes: BTreeMap<String, RunPlanOutcome>,
    today: String,
    #[serde(default)]
    week_offset: i32,
}

/// `{v, plan, runs?, skips?, availability?, outcomes?, today, weekOffset?}` -> `RunPlanStatus`.
pub fn evaluate_run_plan(request: &str) -> ApiResult {
    let r: EvaluateRunPlanReq = parse_request(request)?;
    let out = eval_plan(
        &r.plan,
        &r.runs,
        &r.skips,
        &r.availability,
        &r.outcomes,
        &r.today,
        r.week_offset,
    )
    .map_err(|e| ApiError::Evaluation(e.to_string()))?;
    respond(&out)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct RunningFlagsReq {
    #[serde(default)]
    runs: Vec<RunLog>,
    candidate_distance_m: f64,
    now_iso: String,
    #[serde(default)]
    prior_running_injury: bool,
}

/// `{v, runs?, candidateDistanceM, nowIso, priorRunningInjury?}` -> `RunningFlags`.
pub fn running_flags(request: &str) -> ApiResult {
    let r: RunningFlagsReq = parse_request(request)?;
    finite("candidateDistanceM", Some(r.candidate_distance_m))?;
    let out = evaluate_running_flags(
        &r.runs,
        r.candidate_distance_m,
        &r.now_iso,
        r.prior_running_injury,
    )
    .map_err(|e| ApiError::Evaluation(e.to_string()))?;
    respond(&out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::{json, Value};

    fn result(s: &str) -> Value {
        let v: Value = serde_json::from_str(s).unwrap();
        assert_eq!(v["v"], 1);
        v["result"].clone()
    }

    #[test]
    fn json_smoke_batch_and_recorder() {
        let fx: Vec<Value> = (0..10)
            .map(|i| json!({"t": i as f64, "lat": 47.6062 + (3.0 * i as f64) / 111319.49, "lon": -122.3321, "acc": 3.0}))
            .collect();
        let batch = result(&process_run(&json!({"v": 1, "fixes": fx}).to_string()).unwrap());
        let mut rec = recorder_new(r#"{"v":1}"#).unwrap();
        for f in &fx {
            let mut req = f.clone();
            req["v"] = json!(1);
            recorder_push_fix(&mut rec, &req.to_string()).unwrap();
        }
        let run = result(&recorder_finish(&mut rec).unwrap());
        assert_eq!(batch["points"], run["points"]);
        assert!(recorder_push_fix(&mut rec, &json!({"v":1,"t":99,"lat":1,"lon":1,"acc":1}).to_string()).is_err());
    }

    #[test]
    fn typed_errors_and_non_finite_rejections() {
        for bad in ["", "nope", "{}", r#"{"v":9}"#, r#"{"v":1}"#, r#"{"v":1,"fixes":[{"t":1e999,"lat":1,"lon":1,"acc":1}]}"#] {
            assert!(matches!(process_run(bad), Err(ApiError::InvalidInput(_))), "{bad}");
        }
        for opts in [
            json!({"fliter": {}}),
            json!({"filter": {"reanchorCount": 0}}),
            json!({"splitM": 0.5}),
            json!({"workout": {"steps": [{"kind": "work", "repeat": 1e9}]}}),
            json!({"workout": {"steps": [{"kind": "jog"}]}}),
            json!({"cues": {"everySec": -5}}),
        ] {
            let req = json!({"v": 1, "fixes": [], "opts": opts}).to_string();
            assert!(matches!(process_run(&req), Err(ApiError::InvalidInput(_))), "{opts}");
        }
        assert!(matches!(
            check_fix(&Fix { t: f64::NAN, lat: 1.0, lon: 1.0, acc: 1.0, hr: None, cad: None, ele: None }),
            Err(ApiError::Evaluation(_))
        ));
        assert!(matches!(finite("x", Some(f64::INFINITY)), Err(ApiError::Evaluation(_))));
    }
}
