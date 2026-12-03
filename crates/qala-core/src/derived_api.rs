//! JSON entry points for the adapter and the derived numbers (docs/archive/completed.md, M1 as built, API
//! table). `api.rs` re-exports the four functions.
//!
//! Every request is a JSON object with `"v": 1` and camelCase fields; unknown fields are
//! ignored. Every success is the envelope `{"v":1,"result":...}`. A request that is not JSON,
//! has a missing or wrong `v`, or lacks a field is `ApiError::InvalidInput`; so is a planned
//! value the math cannot use (a negative number of sets). A date or instant that does not parse,
//! a week start that is not a Monday, or a non-finite number anywhere in a result is
//! `ApiError::Evaluation`.
//!
//! Record shapes (`SessionRecord`, `CheckInRecord`, `SettingsRecord`, `BodyWeightRecord`) are the
//! serde types in `records.rs`. A session record is `{"kind":"lift", ...}` or `{"kind":"run",
//! ...}`.
//!
//! | function | request | result |
//! |---|---|---|
//! | `build_engine_state` | `{records, checkins, settings}` | `{state, warnings}` |
//! | `readiness_summary` | `{records, checkins, settings, now, offsetMin, sessionMuscles?}` | `{today, checkedInToday, average28d, checkinCount28d, readyDates}` |
//! | `week_load` | `{planned, records, settings, weekStart}` | `{planned, done, warnings}` |
//! | `weight_trend` | `{weights, today}` | the trend object, or `null` |
//!
//! `build_engine_state`: `state` is the TS-shaped `EngineState`; `warnings` is a list of
//! `unknown exercise: <id>` strings.
//!
//! `readiness_summary`: `now` is an ISO instant with offset, `offsetMin` the caller's UTC offset
//! in minutes (`-240` for EDT) used to turn instants into local dates. `today` is a `Readiness`
//! (`score`, `prsZ` or `null`, `prsFlag`, `soreBlockedMuscles`, `reasons`); `average28d` is a
//! number or `null`; `readyDates` is `[{muscle, date, capped}]` with `date` a local
//! `YYYY-MM-DD` key.
//!
//! `week_load` planned input: `planned` is an array of exactly 7 entries, Monday first. Each
//! entry is one of
//!
//! ```json
//! {"kind":"rest"}
//! {"kind":"lift","exercises":[{"exerciseId":"squat","sets":3,"targetRpe":8}]}
//! {"kind":"run","distanceM":8000,"zone":1.0}
//! ```
//!
//! `targetRpe` is optional (8 when absent). `zone` is `0.5`, `1.0` or `1.5`, or the string
//! `"easy"`, `"steady"` or `"hard"`. `weekStart` is a local `YYYY-MM-DD` Monday. The result's
//! `planned` and `done` are arrays of 7 numbers (Monday first); `warnings` lists
//! `unknown exercise: <id>` for exercise ids that are not in the library.
//!
//! `weight_trend` result (when not `null`): `{latestKg, avg7Kg, prevAvg7Kg?, deltaPerWeekKg?,
//! direction: "up"|"down"|"flat", runDays}`; the two optional fields are omitted when the
//! previous window has no weights.

use crate::adapter::{self, AdapterError};
use crate::api::{ok, ApiError, ApiResult, VERSION};
use crate::derived::{self, DerivedError, PlannedDay};
use crate::records::{BodyWeightRecord, CheckInRecord, SessionRecord, SettingsRecord};
use serde::de::DeserializeOwned;
use serde::Deserialize;
use serde_json::{json, Value};

/// Parses a request, checking `"v"` first so a version mismatch reads clearly.
fn parse_request<T: DeserializeOwned>(request: &str) -> Result<T, ApiError> {
    let value: Value = serde_json::from_str(request)
        .map_err(|e| ApiError::InvalidInput(format!("request is not valid JSON: {e}")))?;
    match value.get("v").and_then(Value::as_u64) {
        Some(v) if v == u64::from(VERSION) => {}
        Some(v) => {
            return Err(ApiError::InvalidInput(format!(
                "unsupported request version {v}, expected {VERSION}"
            )))
        }
        None => {
            return Err(ApiError::InvalidInput(
                "request needs a numeric \"v\" field".to_string(),
            ))
        }
    }
    serde_json::from_value(value).map_err(|e| ApiError::InvalidInput(format!("bad request: {e}")))
}

fn adapter_err(e: AdapterError) -> ApiError {
    ApiError::Evaluation(e.to_string())
}

fn derived_err(e: DerivedError) -> ApiError {
    match e {
        DerivedError::Invalid(m) => ApiError::InvalidInput(m),
        other => ApiError::Evaluation(other.to_string()),
    }
}

fn require_finite(x: f64, what: &str) -> Result<(), ApiError> {
    if x.is_finite() {
        Ok(())
    } else {
        Err(ApiError::Evaluation(format!(
            "{what} is not a finite number"
        )))
    }
}

/// `serde_json` writes a non-finite `f64` as `null`, and an `EngineState` has no legitimate
/// `null` (absent optionals are omitted), so any `null` in it is a non-finite number.
fn reject_nulls(v: &Value, path: &str) -> Result<(), ApiError> {
    match v {
        Value::Null => Err(ApiError::Evaluation(format!("non-finite number at {path}"))),
        Value::Array(items) => items
            .iter()
            .enumerate()
            .try_for_each(|(i, x)| reject_nulls(x, &format!("{path}[{i}]"))),
        Value::Object(map) => map
            .iter()
            .try_for_each(|(k, x)| reject_nulls(x, &format!("{path}.{k}"))),
        _ => Ok(()),
    }
}

fn to_value<T: serde::Serialize>(v: &T) -> Result<Value, ApiError> {
    serde_json::to_value(v).map_err(|e| ApiError::Internal(format!("cannot write result: {e}")))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct BuildEngineStateRequest {
    records: Vec<SessionRecord>,
    checkins: Vec<CheckInRecord>,
    settings: SettingsRecord,
}

/// `{records, checkins, settings}` to `{state, warnings}`: see [`adapter::build_engine_state`].
pub fn build_engine_state(request: &str) -> ApiResult {
    let req: BuildEngineStateRequest = parse_request(request)?;
    let out = adapter::build_engine_state(&req.records, &req.checkins, &req.settings)
        .map_err(adapter_err)?;
    let state = to_value(&out.state)?;
    reject_nulls(&state, "state")?;
    ok(json!({ "state": state, "warnings": out.warnings }))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct ReadinessSummaryRequest {
    records: Vec<SessionRecord>,
    checkins: Vec<CheckInRecord>,
    settings: SettingsRecord,
    now: String,
    offset_min: i32,
    #[serde(default)]
    session_muscles: Option<Vec<String>>,
}

/// UTC offsets are within a day either way.
const MAX_OFFSET_MIN: i32 = 24 * 60;

/// `{records, checkins, settings, now, offsetMin, sessionMuscles?}` to the readiness summary:
/// see [`derived::readiness_summary`].
pub fn readiness_summary(request: &str) -> ApiResult {
    let req: ReadinessSummaryRequest = parse_request(request)?;
    if req.offset_min.abs() > MAX_OFFSET_MIN {
        return Err(ApiError::InvalidInput(format!(
            "offsetMin {} is out of range",
            req.offset_min
        )));
    }
    let summary = derived::readiness_summary(
        &req.records,
        &req.checkins,
        &req.settings,
        &req.now,
        i64::from(req.offset_min),
        req.session_muscles.as_deref(),
    )
    .map_err(derived_err)?;
    require_finite(summary.today.score, "today.score")?;
    if let Some(z) = summary.today.prs_z {
        require_finite(z, "today.prsZ")?;
    }
    if let Some(a) = summary.average_28d {
        require_finite(a, "average28d")?;
    }
    ok(to_value(&summary)?)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct WeekLoadRequest {
    planned: [PlannedDay; 7],
    records: Vec<SessionRecord>,
    settings: SettingsRecord,
    week_start: String,
}

/// `{planned, records, settings, weekStart}` to `{planned, done, warnings}`: see
/// [`derived::planned_week_load`] and [`derived::done_week_load`].
pub fn week_load(request: &str) -> ApiResult {
    let req: WeekLoadRequest = parse_request(request)?;
    let planned = derived::planned_week_load(&req.planned).map_err(derived_err)?;
    let done = derived::done_week_load(&req.week_start, &req.records, &req.settings)
        .map_err(derived_err)?;
    for (name, load) in [("planned", &planned.load), ("done", &done.load)] {
        for (i, x) in load.iter().enumerate() {
            require_finite(*x, &format!("{name}[{i}]"))?;
        }
    }
    let mut warnings = planned.warnings;
    for w in done.warnings {
        if !warnings.contains(&w) {
            warnings.push(w);
        }
    }
    ok(json!({ "planned": planned.load, "done": done.load, "warnings": warnings }))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct WeightTrendRequest {
    weights: Vec<BodyWeightRecord>,
    today: String,
}

/// `{weights, today}` to the weight trend or `null`: see [`derived::weight_trend`].
pub fn weight_trend(request: &str) -> ApiResult {
    let req: WeightTrendRequest = parse_request(request)?;
    match derived::weight_trend(&req.weights, &req.today).map_err(derived_err)? {
        None => ok(Value::Null),
        Some(t) => {
            require_finite(t.latest_kg, "latestKg")?;
            require_finite(t.avg7_kg, "avg7Kg")?;
            if let Some(p) = t.prev_avg7_kg {
                require_finite(p, "prevAvg7Kg")?;
            }
            if let Some(d) = t.delta_per_week_kg {
                require_finite(d, "deltaPerWeekKg")?;
            }
            ok(to_value(&t)?)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn kind(out: ApiResult) -> &'static str {
        match out {
            Ok(_) => "ok",
            Err(ApiError::InvalidInput(_)) => "invalid_input",
            Err(ApiError::Evaluation(_)) => "evaluation",
            Err(ApiError::Internal(_)) => "internal",
        }
    }

    #[test]
    fn every_function_rejects_bad_json_versions_and_offset() {
        for f in [build_engine_state, readiness_summary, week_load, weight_trend] {
            for bad in ["", "not json", "[]", "{}", r#"{"v":"1"}"#, r#"{"v":1.5}"#, r#"{"v":2}"#] {
                assert_eq!(kind(f(bad)), "invalid_input", "{bad}");
            }
        }
        let req = json!({
            "v": 1, "records": [], "checkins": [],
            "settings": {"unit": "lb", "mainLifts": ["squat"], "extra": true},
            "now": "2026-10-02T08:00:00Z", "offsetMin": 5000
        });
        assert_eq!(kind(readiness_summary(&req.to_string())), "invalid_input");
        let req = json!({
            "v": 1, "records": [], "checkins": [],
            "settings": {"unit": "lb", "mainLifts": ["squat"], "extra": true},
            "now": "2026-10-02T08:00:00Z", "offsetMin": 0, "sessionMuscles": ["quads"]
        });
        assert_eq!(kind(readiness_summary(&req.to_string())), "ok");
    }

    #[test]
    fn non_finite_overflow_is_evaluation_error() {
        let huge_lift = json!({
            "v": 1,
            "records": [{
                "kind": "lift", "id": "l1", "startedAt": "2026-10-01T10:00:00Z",
                "entries": [{"exerciseId": "squat", "sets": [{"weight": 1e300, "unit": "lb", "reps": 1e300, "completed": true}]}]
            }],
            "checkins": [], "settings": {"unit": "lb", "mainLifts": ["squat"]}
        });
        assert_eq!(kind(build_engine_state(&huge_lift.to_string())), "evaluation");

        let huge_weights = json!({
            "v": 1,
            "weights": [
                {"id": "w0", "date": "2026-10-01", "kg": 1.7e308},
                {"id": "w1", "date": "2026-10-02", "kg": 1.7e308},
                {"id": "w2", "date": "2026-10-03", "kg": 1.7e308}
            ],
            "today": "2026-10-03"
        });
        assert_eq!(kind(weight_trend(&huge_weights.to_string())), "evaluation");
    }
}
