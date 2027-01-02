//! The stored record types: what Room holds on the phone and what the adapter reads
//! (docs/archive/completed.md, M1 as built, "Records").
//!
//! All JSON is camelCase, `Option` fields are omitted when `None`, and unknown fields are
//! ignored on read so a newer client's records still load. Instants are ISO 8601 strings with an
//! explicit offset (`2026-10-02T17:30:00-04:00`); parsing them is `time.rs`'s job. Dates that
//! mean a calendar day (`BodyWeightRecord.date`) are local `YYYY-MM-DD` keys.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

pub use crate::availability::{Availability, DaySkip};
pub use qala_lspp::types::IUnit as Unit;

/// One logged set. Weight is in `unit`; the adapter converts every set to the user's unit.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiftSetRecord {
    pub weight: f64,
    pub unit: Unit,
    /// Half reps are allowed.
    pub reps: f64,
    /// Logged RPE (RIR scale: 10 is zero reps in reserve), half steps allowed.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub rpe: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub target_rpe: Option<f64>,
    /// Defaults to false: a set that does not say it was completed does not count as work.
    #[serde(default)]
    pub completed: bool,
    #[serde(default)]
    pub warmup: bool,
    /// Flagged test or meet attempt.
    #[serde(default, rename = "tested1rm")]
    pub tested_1rm: bool,
    #[serde(default)]
    pub joint_pain: bool,
}

/// One exercise of a lift session. `exercise_id` is a liftosaur library id (`squat`,
/// `benchPress`).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiftEntryRecord {
    pub exercise_id: String,
    #[serde(default)]
    pub sets: Vec<LiftSetRecord>,
    /// `barbell`, `dumbbell`, ...; absent reads as the exercise's default equipment.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub equipment: Option<String>,
}

/// A lifting session. A `stub` session is a "Mark done" placeholder with no sets.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiftSessionRecord {
    pub id: String,
    /// ISO 8601 with offset.
    pub started_at: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub program_day_index: Option<u32>,
    #[serde(default)]
    pub stub: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub minutes: Option<f64>,
    /// Session RPE, CR-10.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub srpe: Option<f64>,
    #[serde(default)]
    pub entries: Vec<LiftEntryRecord>,
}

/// A mean-grade segment of a run: grade as a fraction (0.05 is 5%), length in meters.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct GradeSegment {
    pub grade: f64,
    pub meters: f64,
}

/// A run. A stub run has no distance or times, so those fields default to 0 on read.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RunRecord {
    pub id: String,
    /// ISO 8601 with offset: the run's start.
    pub started_at: String,
    #[serde(default)]
    pub distance_m: f64,
    /// Missing means the watch did not report it; use [`RunRecord::moving_or_elapsed_sec`].
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub moving_sec: Option<f64>,
    #[serde(default)]
    pub elapsed_sec: f64,
    #[serde(default)]
    pub stub: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub srpe: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub minutes: Option<f64>,
    /// Banister TRIMP when heart rate was recorded.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hr_trimp: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub grade_profile: Option<Vec<GradeSegment>>,
    /// Meters descended on grades steeper than -5%.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub descent_m: Option<f64>,
}

impl RunRecord {
    /// Moving time, falling back to elapsed time when the record has none.
    pub fn moving_or_elapsed_sec(&self) -> f64 {
        self.moving_sec.unwrap_or(self.elapsed_sec)
    }
}

/// A stored session of either kind, tagged on `kind` (`"lift"` or `"run"`).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum SessionRecord {
    Lift(LiftSessionRecord),
    Run(RunRecord),
}

impl SessionRecord {
    pub fn id(&self) -> &str {
        match self {
            SessionRecord::Lift(s) => &s.id,
            SessionRecord::Run(r) => &r.id,
        }
    }

    /// ISO 8601 with offset.
    pub fn started_at(&self) -> &str {
        match self {
            SessionRecord::Lift(s) => &s.started_at,
            SessionRecord::Run(r) => &r.started_at,
        }
    }

    pub fn is_stub(&self) -> bool {
        match self {
            SessionRecord::Lift(s) => s.stub,
            SessionRecord::Run(r) => r.stub,
        }
    }
}

/// A morning check-in. The engine's `Checkin.prs` is this record's `recovery`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CheckInRecord {
    pub id: String,
    /// ISO 8601 with offset.
    pub at: String,
    /// 0 to 10.
    pub recovery: f64,
    /// Muscle id to soreness, 1 to 4.
    #[serde(default)]
    pub soreness: BTreeMap<String, u8>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BodyWeightRecord {
    pub id: String,
    /// Local `YYYY-MM-DD` key.
    pub date: String,
    pub kg: f64,
}

/// The settings the core reads. Missing fields take the defaults below, so `{}` is valid.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct SettingsRecord {
    /// Display and engine weight unit.
    pub unit: Unit,
    /// Liftosaur ids of the lifts the engine tracks as main lifts.
    pub main_lifts: Vec<String>,
    /// 0 is Monday, 6 is Sunday.
    pub training_weekdays: Vec<u8>,
}

impl Default for SettingsRecord {
    fn default() -> Self {
        SettingsRecord {
            unit: Unit::Lb,
            main_lifts: ["squat", "benchPress", "deadlift", "overheadPress"]
                .iter()
                .map(|s| s.to_string())
                .collect(),
            training_weekdays: vec![0, 2, 4, 5],
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn record_types_round_trip() {
        let lift: SessionRecord = serde_json::from_value(json!({
            "kind": "lift", "id": "s1", "startedAt": "2026-10-02T17:00:00-04:00",
            "entries": [{"exerciseId": "squat", "sets": [{"weight": 225, "unit": "lb", "reps": 5, "rpe": 8, "completed": true}]}],
            "stub": false
        })).unwrap();
        assert_eq!(serde_json::to_value(&lift).unwrap()["kind"], "lift");

        let run: SessionRecord = serde_json::from_value(json!({
            "kind": "run", "id": "r1", "startedAt": "2026-10-02T07:00:00Z",
            "distanceM": 5000, "elapsedSec": 1500, "stub": false
        })).unwrap();
        assert_eq!(serde_json::to_value(&run).unwrap(), json!({
            "kind": "run", "id": "r1", "startedAt": "2026-10-02T07:00:00Z",
            "distanceM": 5000.0, "elapsedSec": 1500.0, "stub": false
        }));

        let ci: CheckInRecord = serde_json::from_value(json!({
            "id": "c1", "at": "2026-10-02T07:00:00Z", "recovery": 7, "soreness": {"quads": 2}
        })).unwrap();
        assert_eq!(ci.id, "c1");
        let bw: BodyWeightRecord = serde_json::from_value(json!({
            "id": "w1", "date": "2026-10-02", "kg": 80.5
        })).unwrap();
        assert_eq!(bw.kg, 80.5);
    }

    #[test]
    fn defaults_unknown_fields_and_rejections() {
        let s: SettingsRecord = serde_json::from_str(r#"{"unit":"kg","theme":"dark"}"#).unwrap();
        assert_eq!(s.unit, Unit::Kg);
        assert_eq!(s.main_lifts, SettingsRecord::default().main_lifts);

        let rec: SessionRecord = serde_json::from_value(json!({
            "kind": "run", "id": "r", "startedAt": "2026-10-02T07:00:00Z", "distanceM": 1000, "futureField": 1
        })).unwrap();
        assert_eq!(rec.id(), "r");

        for bad in [
            json!({"kind": "swim", "id": "x", "startedAt": "t"}),
            json!({"id": "x", "startedAt": "t"}),
            json!({"kind": "lift", "id": "x", "startedAt": "t", "entries": [{"sets": []}]}),
            json!({"kind": "lift", "id": "x", "startedAt": "t", "entries": [{"exerciseId": "squat", "sets": [{"weight": 1, "unit": "stone", "reps": 1}]}]}),
            json!({"kind": "run", "id": "x", "startedAt": "t", "distanceM": "far"}),
        ] {
            assert!(serde_json::from_value::<SessionRecord>(bad.clone()).is_err(), "{bad}");
        }
        assert!(serde_json::from_str::<SettingsRecord>(r#"{"unit":"stone"}"#).is_err());
        assert!(serde_json::from_str::<SettingsRecord>(r#"{"trainingWeekdays":[300]}"#).is_err());
    }
}
