//! Stored records to engine state (docs/archive/completed.md, M1 as built).
//!
//! The phone stores `SessionRecord`s and `CheckInRecord`s; the engine reads `Workout`s. This
//! module converts one into the other and replays the result. Everything here is pure: dates are
//! parsed with `time::parse_iso` and an unparseable one is an error, never a silent NaN.
//!
//! Choices beyond the plan doc, all deliberate:
//!
//! - Check-ins are separate records. A check-in is taken before training, so it attaches to the
//!   non-stub lift session whose start is the closest one at or after it, provided the gap is at
//!   most [`CHECKIN_ATTACH_WINDOW_MS`] (3 hours, compared in integer milliseconds, so exactly 3
//!   hours attaches and one millisecond more does not). The plan doc says "closest before"; the
//!   task text reverses it and this module follows the task.
//! - A check-in with no such lift (rest day, only a run nearby, only a stub nearby) is applied
//!   standalone, at its own time, through [`apply_standalone_checkin`]. When two check-ins pick
//!   the same lift, the later one (then the greater id) attaches and the other is standalone.
//! - The replay starts from `initial_state_with(settings.main_lifts)` and drives
//!   `log_session_mut` directly instead of `calibrate`, which would start from the TS default
//!   main lifts. Every entry carries an explicit `is_main`, so main-lift detection never reads
//!   `state.main_lifts`.
//! - Weights in the settings unit pass through untouched. A set in the other unit is converted
//!   with the exact factor 0.45359237 (kg to lb divides, it does not multiply by 2.2046226218 as
//!   `packages/core/units.ts` does) and rounded to 4 decimals.

use crate::engine::decay::decay_all;
use crate::engine::session::{apply_checkin, log_session_mut};
use crate::engine::state::{
    initial_state_with, Checkin, EngineState, GradeSegment, LiftEntry, LiftWorkout, RunWorkout,
    SetLog, Workout,
};
use crate::js::{js_max, js_round};
use crate::muscles::exercise_muscles;
use crate::records::{
    CheckInRecord, LiftEntryRecord, LiftSessionRecord, RunRecord, SessionRecord, SettingsRecord, Unit,
};
use crate::time::{days_between, local_date_key, parse_iso, TimeError};
use std::collections::{BTreeMap, BTreeSet};
use std::fmt;

/// Kilograms per pound, exact by definition.
pub const KG_PER_LB: f64 = 0.45359237;

/// How far ahead of a lift session a check-in may be and still attach to it: 3 hours.
pub const CHECKIN_ATTACH_WINDOW_MS: i64 = 3 * 3_600_000;

/// Converted weights are rounded to this many steps per unit (4 decimals).
const WEIGHT_STEPS: f64 = 10_000.0;

/// Why a record could not be turned into engine input.
#[derive(Debug, Clone, PartialEq)]
pub enum AdapterError {
    /// A record's date did not parse.
    Time(TimeError),
    /// A numeric field was NaN or infinite. Carries `"<record id>: <field>"`.
    NonFinite(String),
}

impl fmt::Display for AdapterError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            AdapterError::Time(e) => e.fmt(f),
            AdapterError::NonFinite(what) => write!(f, "{what} is not a finite number"),
        }
    }
}

impl std::error::Error for AdapterError {}

impl From<TimeError> for AdapterError {
    fn from(e: TimeError) -> Self {
        AdapterError::Time(e)
    }
}

/// The engine state after replaying the history, plus anything the adapter could not map.
#[derive(Debug, Clone, PartialEq)]
pub struct AdapterOutput {
    pub state: EngineState,
    /// One `unknown exercise: <id>` per distinct exercise id missing from the library, in the
    /// order the ids first appear in the history.
    pub warnings: Vec<String>,
}

/// A weight converted between units: `lb` to `kg` multiplies by [`KG_PER_LB`], `kg` to `lb`
/// divides by it, and the result is rounded to 4 decimals with `js_round`. The same unit on both
/// sides returns the weight unchanged.
pub fn convert_weight(weight: f64, from: Unit, to: Unit) -> f64 {
    let converted = match (from, to) {
        (Unit::Lb, Unit::Kg) => weight * KG_PER_LB,
        (Unit::Kg, Unit::Lb) => weight / KG_PER_LB,
        _ => return weight,
    };
    js_round(converted * WEIGHT_STEPS) / WEIGHT_STEPS
}

fn finite(id: &str, field: &str, x: f64) -> Result<f64, AdapterError> {
    if x.is_finite() {
        Ok(x)
    } else {
        Err(AdapterError::NonFinite(format!("{id}: {field}")))
    }
}

fn finite_opt(id: &str, field: &str, x: Option<f64>) -> Result<Option<f64>, AdapterError> {
    x.map(|v| finite(id, field, v)).transpose()
}

/// The UTC offset in minutes written in an ISO instant: `Z` and a bare date are 0, `-04:00` is
/// -240. Errors when the instant does not parse.
pub fn iso_offset_minutes(iso: &str) -> Result<i64, TimeError> {
    parse_iso(iso)?;
    let b = iso.as_bytes();
    // A validated instant ends in `Z`, `+HH:MM` or `-HH:MM` after its `T`; a bare date has none.
    if !b.contains(&b'T') {
        return Ok(0);
    }
    let n = b.len();
    if b.last() == Some(&b'Z') {
        return Ok(0);
    }
    let digit = |i: usize| b.get(i).map(|c| i64::from(c.wrapping_sub(b'0')));
    let tail = n.checked_sub(6).and_then(|s| {
        let sign = *b.get(s)?;
        let minutes =
            (digit(s + 1)? * 10 + digit(s + 2)?) * 60 + digit(s + 4)? * 10 + digit(s + 5)?;
        Some(if sign == b'-' { -minutes } else { minutes })
    });
    // `None` cannot happen after `parse_iso` succeeded; it is an error rather than a guess.
    tail.ok_or_else(|| TimeError {
        input: iso.to_string(),
        reason: "unreadable UTC offset",
    })
}

/// The local `YYYY-MM-DD` date of an ISO instant in the offset the string itself carries.
pub fn iso_local_date_key(iso: &str) -> Result<String, TimeError> {
    let ms = parse_iso(iso)?;
    Ok(local_date_key(ms, iso_offset_minutes(iso)?))
}

/// A check-in applied on its own because no lift session claimed it.
#[derive(Debug, Clone, PartialEq)]
pub struct StandaloneCheckin {
    pub id: String,
    /// The check-in's own instant, kept verbatim.
    pub at: String,
    pub checkin: Checkin,
}

/// One step of the replay.
#[derive(Debug, Clone, PartialEq)]
pub enum TimelineItem {
    Workout(Workout),
    Checkin(StandaloneCheckin),
}

/// A replay step and its instant (epoch milliseconds).
#[derive(Debug, Clone, PartialEq)]
pub struct TimelineEntry {
    pub ms: i64,
    pub item: TimelineItem,
}

/// The history as a chronological list of replay steps.
///
/// Order: by instant; at equal instants a standalone check-in comes before a workout (a check-in
/// is taken before training), then by record id.
#[derive(Debug, Clone, PartialEq)]
pub struct Timeline {
    pub entries: Vec<TimelineEntry>,
    pub warnings: Vec<String>,
    /// `settings.main_lifts`, the starting point of every replay.
    pub main_lifts: Vec<String>,
}

/// Narrows the history before the timeline is built.
#[derive(Debug, Clone, Copy, Default)]
pub struct TimelineFilter<'a> {
    /// Drop sessions and check-ins that start after this instant.
    pub until_ms: Option<i64>,
    /// Drop the check-in with this id, as if it had never been recorded.
    pub skip_checkin_id: Option<&'a str>,
}

/// A parsed check-in record.
#[derive(Debug, Clone, PartialEq)]
pub struct ParsedCheckin {
    pub ms: i64,
    pub id: String,
    pub at: String,
    pub recovery: f64,
    pub checkin: Checkin,
}

/// Parses and orders check-in records by instant, then id. `recovery` becomes `Checkin.prs` and
/// the u8 soreness grades become f64.
pub fn parse_checkins(checkins: &[CheckInRecord]) -> Result<Vec<ParsedCheckin>, AdapterError> {
    let mut out = Vec::with_capacity(checkins.len());
    for c in checkins {
        let ms = parse_iso(&c.at)?;
        let prs = finite(&c.id, "recovery", c.recovery)?;
        out.push(ParsedCheckin {
            ms,
            id: c.id.clone(),
            at: c.at.clone(),
            recovery: prs,
            checkin: Checkin {
                prs,
                soreness: c
                    .soreness
                    .iter()
                    .map(|(m, v)| (m.clone(), f64::from(*v)))
                    .collect::<BTreeMap<_, _>>(),
            },
        });
    }
    out.sort_by(|a, b| (a.ms, &a.id).cmp(&(b.ms, &b.id)));
    Ok(out)
}

/// What the engine files a lift's strength under: the library id on its default equipment, `benchPress_dumbbell` on any
/// other, so a barbell and a dumbbell bench never share an e1RM.
fn lift_key(e: &LiftEntryRecord) -> String {
    let default = qala_lspp::exercise::db().get(&e.exercise_id).and_then(|x| x.default_equipment.as_deref());
    match e.equipment.as_deref() {
        Some(eq) if Some(eq) != default => format!("{}_{eq}", e.exercise_id),
        _ => e.exercise_id.clone(),
    }
}

fn lift_to_workout(
    rec: &LiftSessionRecord,
    settings: &SettingsRecord,
    warnings: &mut Vec<String>,
    unknown_seen: &mut BTreeSet<String>,
) -> Result<LiftWorkout, AdapterError> {
    let mut entries = Vec::with_capacity(rec.entries.len());
    for e in &rec.entries {
        let muscles = match exercise_muscles(&e.exercise_id) {
            Some(m) => m,
            None => {
                if unknown_seen.insert(e.exercise_id.clone()) {
                    warnings.push(format!("unknown exercise: {}", e.exercise_id));
                }
                Default::default()
            }
        };
        let mut sets = Vec::with_capacity(e.sets.len());
        for s in &e.sets {
            let weight = finite(&rec.id, "weight", s.weight)?;
            sets.push(SetLog {
                w: convert_weight(weight, s.unit, settings.unit),
                r: finite(&rec.id, "reps", s.reps)?,
                rpe: finite_opt(&rec.id, "rpe", s.rpe)?,
                target_rpe: finite_opt(&rec.id, "targetRpe", s.target_rpe)?,
                target_reps_min: None,
                target_reps_max: None,
                completed: s.completed,
                warmup: s.warmup,
                tested1rm: s.tested_1rm,
                joint_pain: s.joint_pain,
            });
        }
        entries.push(LiftEntry {
            exercise_id: lift_key(e),
            targets: muscles.targets,
            synergists: muscles.synergists,
            sets,
            is_main: Some(settings.main_lifts.iter().any(|m| m == &e.exercise_id)),
        });
    }
    Ok(LiftWorkout {
        id: rec.id.clone(),
        date: rec.started_at.clone(),
        entries,
        checkin: None,
        perf: None,
        srpe: finite_opt(&rec.id, "srpe", rec.srpe)?,
        minutes: finite_opt(&rec.id, "minutes", rec.minutes)?,
    })
}

fn run_to_workout(rec: &RunRecord) -> Result<RunWorkout, AdapterError> {
    let id = &rec.id;
    Ok(RunWorkout {
        id: id.clone(),
        date: rec.started_at.clone(),
        distance_m: finite(id, "distanceM", rec.distance_m)?,
        moving_sec: finite(id, "movingSec", rec.moving_or_elapsed_sec())?,
        elapsed_sec: finite(id, "elapsedSec", rec.elapsed_sec)?,
        grade_profile: match &rec.grade_profile {
            Some(profile) => {
                let mut out = Vec::with_capacity(profile.len());
                for g in profile {
                    out.push(GradeSegment {
                        grade: finite(id, "gradeProfile.grade", g.grade)?,
                        meters: finite(id, "gradeProfile.meters", g.meters)?,
                    });
                }
                Some(out)
            }
            None => None,
        },
        descent_m: finite_opt(id, "descentM", rec.descent_m)?,
        srpe: finite_opt(id, "srpe", rec.srpe)?,
        minutes: finite_opt(id, "minutes", rec.minutes)?,
        hr_trimp: finite_opt(id, "hrTrimp", rec.hr_trimp)?,
    })
}

/// Builds the replay timeline: converts the non-stub sessions, attaches or frees each check-in,
/// and merges the two in chronological order. See the module docs for the rules.
pub fn build_timeline(
    records: &[SessionRecord],
    checkins: &[CheckInRecord],
    settings: &SettingsRecord,
    filter: &TimelineFilter<'_>,
) -> Result<Timeline, AdapterError> {
    // Stubs add nothing to the engine, so their dates are never read.
    let mut sessions: Vec<(i64, &SessionRecord)> = Vec::new();
    for r in records.iter().filter(|r| !r.is_stub()) {
        let ms = parse_iso(r.started_at())?;
        if filter.until_ms.is_none_or(|limit| ms <= limit) {
            sessions.push((ms, r));
        }
    }
    sessions.sort_by(|a, b| (a.0, a.1.id()).cmp(&(b.0, b.1.id())));

    let mut warnings = Vec::new();
    let mut unknown_seen = BTreeSet::new();
    let mut workouts: Vec<(i64, Workout)> = Vec::with_capacity(sessions.len());
    for (ms, r) in sessions {
        let w = match r {
            SessionRecord::Lift(l) => Workout::Lift(lift_to_workout(
                l,
                settings,
                &mut warnings,
                &mut unknown_seen,
            )?),
            SessionRecord::Run(run) => Workout::Run(run_to_workout(run)?),
        };
        workouts.push((ms, w));
    }

    let parsed: Vec<ParsedCheckin> = parse_checkins(checkins)?
        .into_iter()
        .filter(|c| filter.until_ms.is_none_or(|limit| c.ms <= limit))
        .filter(|c| filter.skip_checkin_id != Some(c.id.as_str()))
        .collect();

    // Lift sessions in order, as positions into `workouts`, for the attach search.
    let lifts: Vec<usize> = workouts
        .iter()
        .enumerate()
        .filter(|(_, (_, w))| matches!(w, Workout::Lift(_)))
        .map(|(i, _)| i)
        .collect();
    // workout position -> check-in position. Check-ins arrive in ascending order, so a later
    // claim is closer (or equal and later by id) and replaces the earlier one.
    let mut claims: BTreeMap<usize, usize> = BTreeMap::new();
    for (ci, c) in parsed.iter().enumerate() {
        let first = lifts.partition_point(|&wi| workouts[wi].0 < c.ms);
        if let Some(&wi) = lifts.get(first) {
            if workouts[wi].0 - c.ms <= CHECKIN_ATTACH_WINDOW_MS {
                claims.insert(wi, ci);
            }
        }
    }
    let attached: BTreeSet<usize> = claims.values().copied().collect();
    for (wi, ci) in &claims {
        if let Workout::Lift(l) = &mut workouts[*wi].1 {
            l.checkin = Some(parsed[*ci].checkin.clone());
        }
    }

    // Rank 0 for a standalone check-in, 1 for a workout: at one instant the check-in goes first.
    let mut keyed: Vec<(i64, u8, String, TimelineItem)> = Vec::new();
    for (ms, w) in workouts {
        keyed.push((ms, 1, w.id().to_string(), TimelineItem::Workout(w)));
    }
    for (ci, c) in parsed.into_iter().enumerate() {
        if attached.contains(&ci) {
            continue;
        }
        keyed.push((
            c.ms,
            0,
            c.id.clone(),
            TimelineItem::Checkin(StandaloneCheckin {
                id: c.id,
                at: c.at,
                checkin: c.checkin,
            }),
        ));
    }
    keyed.sort_by(|a, b| (a.0, a.1, &a.2).cmp(&(b.0, b.1, &b.2)));

    Ok(Timeline {
        entries: keyed
            .into_iter()
            .map(|(ms, _, _, item)| TimelineEntry { ms, item })
            .collect(),
        warnings,
        main_lifts: settings.main_lifts.clone(),
    })
}

/// A check-in that no lift session claimed: decay the state to the check-in's instant (never
/// backwards) exactly like a workout does, record the check-in, and stamp `updated`. Errors, with
/// `s` untouched, when `s.updated` or `at` does not parse.
pub fn apply_standalone_checkin(
    s: &mut EngineState,
    at: &str,
    checkin: &Checkin,
) -> Result<(), TimeError> {
    let dt = days_between(&s.updated, at)?;
    decay_all(s, js_max(0.0, dt));
    apply_checkin(s, at, checkin);
    s.updated = at.to_string();
    Ok(())
}

/// Applies one replay step to `s`.
pub fn apply_item(s: &mut EngineState, item: &TimelineItem) -> Result<(), AdapterError> {
    match item {
        TimelineItem::Workout(w) => log_session_mut(s, w)?,
        TimelineItem::Checkin(c) => apply_standalone_checkin(s, &c.at, &c.checkin)?,
    }
    Ok(())
}

impl Timeline {
    /// The state a replay starts from: `initial_state_with(main_lifts)`.
    pub fn initial_state(&self) -> EngineState {
        initial_state_with(&self.main_lifts)
    }

    /// Replays every step from the initial state.
    pub fn replay(&self) -> Result<EngineState, AdapterError> {
        let mut s = self.initial_state();
        for entry in &self.entries {
            apply_item(&mut s, &entry.item)?;
        }
        Ok(s)
    }
}

/// Replays the stored history into an engine state.
///
/// Sessions are ordered by start instant (ties by id), stubs are dropped, check-ins are attached
/// to the lift they precede or applied standalone, and the result is the state after the last
/// step. An empty history gives `initial_state_with(settings.main_lifts)`.
pub fn build_engine_state(
    records: &[SessionRecord],
    checkins: &[CheckInRecord],
    settings: &SettingsRecord,
) -> Result<AdapterOutput, AdapterError> {
    let timeline = build_timeline(records, checkins, settings, &TimelineFilter::default())?;
    let state = timeline.replay()?;
    Ok(AdapterOutput {
        state,
        warnings: timeline.warnings,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::engine::session::calibrate;
    use crate::records::{GradeSegment as RecordGrade, LiftSessionRecord, LiftSetRecord, RunRecord};

    fn set(weight: f64, unit: Unit, reps: f64, rpe: Option<f64>) -> LiftSetRecord {
        LiftSetRecord {
            weight, unit, reps, rpe, target_rpe: None, completed: true, warmup: false,
            joint_pain: false, tested_1rm: false,
        }
    }

    fn lift(id: &str, at: &str, entries: Vec<LiftEntryRecord>) -> SessionRecord {
        SessionRecord::Lift(LiftSessionRecord {
            id: id.into(), started_at: at.into(), program_day_index: Some(0),
            stub: false, minutes: Some(45.0), srpe: Some(7.0), entries,
        })
    }

    fn squat_session(id: &str, at: &str) -> SessionRecord {
        lift(id, at, vec![LiftEntryRecord { exercise_id: "squat".into(), equipment: None, sets: vec![set(225.0, Unit::Lb, 5.0, Some(8.0))] }])
    }

    fn run(id: &str, at: &str, distance_m: f64) -> RunRecord {
        RunRecord {
            id: id.into(), started_at: at.into(), distance_m, moving_sec: Some(1500.0),
            elapsed_sec: 1550.0, stub: false, srpe: None, minutes: None,
            hr_trimp: None, grade_profile: None, descent_m: None,
        }
    }

    fn checkin(id: &str, at: &str, recovery: f64, soreness: &[(&str, u8)]) -> CheckInRecord {
        CheckInRecord {
            id: id.into(), at: at.into(), recovery,
            soreness: soreness.iter().map(|(k, v)| ((*k).to_string(), *v)).collect(),
            note: None,
        }
    }

    fn lb() -> SettingsRecord { SettingsRecord { unit: Unit::Lb, ..SettingsRecord::default() } }

    fn tl(records: &[SessionRecord], checkins: &[CheckInRecord]) -> Timeline {
        build_timeline(records, checkins, &lb(), &TimelineFilter::default()).unwrap()
    }

    fn workout_of(t: &Timeline, id: &str) -> LiftWorkout {
        t.entries.iter().find_map(|e| match &e.item {
            TimelineItem::Workout(Workout::Lift(w)) if w.id == id => Some(w.clone()),
            _ => None,
        }).unwrap()
    }

    fn standalone_ids(t: &Timeline) -> Vec<String> {
        t.entries.iter().filter_map(|e| match &e.item {
            TimelineItem::Checkin(c) => Some(c.id.clone()),
            _ => None,
        }).collect()
    }

    #[test]
    fn checkin_attachment_window_and_priority_edges() {
        let at = "2026-09-14T10:00:00-04:00";
        for (ci_at, attached) in [
            ("2026-09-14T07:00:00-04:00", true),
            ("2026-09-14T06:59:59.999-04:00", false),
            ("2026-09-14T14:00:00Z", true),
            ("2026-09-14T10:00:00.001-04:00", false),
        ] {
            let t = tl(&[squat_session("w", at)], &[checkin("c", ci_at, 7.0, &[])]);
            assert_eq!(workout_of(&t, "w").checkin.is_some(), attached, "{ci_at}");
            assert_eq!(standalone_ids(&t).is_empty(), attached, "{ci_at}");
        }

        // Stub/run ignored; run between check-in and lift does not block attachment.
        let stub = SessionRecord::Lift(LiftSessionRecord {
            id: "stub".into(), started_at: at.into(), program_day_index: Some(1),
            stub: true, minutes: None, srpe: None, entries: vec![],
        });
        let c = [checkin("c", "2026-09-14T09:00:00-04:00", 7.0, &[])];
        assert_eq!(standalone_ids(&tl(&[stub], &c)), vec!["c"]);
        assert_eq!(standalone_ids(&tl(&[SessionRecord::Run(run("r", at, 5000.0))], &c)), vec!["c"]);
        let t = tl(&[SessionRecord::Run(run("r", "2026-09-14T09:30:00-04:00", 5000.0)), squat_session("w", "2026-09-14T11:00:00-04:00")], &c);
        assert!(workout_of(&t, "w").checkin.is_some() && standalone_ids(&t).is_empty());

        // Two check-ins: later attaches, earlier is standalone.
        let t = tl(
            &[squat_session("w", at)],
            &[checkin("late", "2026-09-14T09:30:00-04:00", 8.0, &[]), checkin("early", "2026-09-14T08:00:00-04:00", 5.0, &[])],
        );
        assert_eq!(workout_of(&t, "w").checkin.unwrap().prs, 8.0);
        assert_eq!(standalone_ids(&t), vec!["early"]);

        // Equal instant: check-in before run.
        let t = tl(&[SessionRecord::Run(run("a-run", at, 5000.0))], &[checkin("z-ci", at, 7.0, &[])]);
        assert!(matches!(t.entries[0].item, TimelineItem::Checkin(_)));
    }

    #[test]
    fn equal_instants_tie_break_by_id_and_order_invariance() {
        let at = "2026-09-14T17:30:00-04:00";
        let a = squat_session("a", at);
        let b = lift("b", at, vec![LiftEntryRecord { exercise_id: "benchPress".into(), equipment: None, sets: vec![set(135.0, Unit::Lb, 5.0, Some(8.0))] }]);
        let r = SessionRecord::Run(run("a-run", at, 5000.0));
        let forward = vec![a.clone(), b.clone(), r.clone()];
        let backward = vec![r, b, a];
        let t = tl(&forward, &[]);
        let ids: Vec<&str> = t.entries.iter().map(|e| match &e.item {
            TimelineItem::Workout(w) => w.id(),
            TimelineItem::Checkin(c) => c.id.as_str(),
        }).collect();
        assert_eq!(ids, vec!["a", "a-run", "b"]);
        assert_eq!(build_engine_state(&forward, &[], &lb()).unwrap(), build_engine_state(&backward, &[], &lb()).unwrap());
    }

    #[test]
    fn standalone_checkin_decay_semigroup_invariance() {
        let l = vec![squat_session("w1", "2026-09-14T12:00:00Z"), squat_session("w2", "2026-09-18T12:00:00Z")];
        let with = build_engine_state(&l, &[checkin("c", "2026-09-16T12:00:00Z", 7.0, &[])], &lb()).unwrap().state;
        let without = build_engine_state(&l, &[], &lb()).unwrap().state;
        assert!((with.fatigue_muscle["quads"] - without.fatigue_muscle["quads"]).abs() < 1e-12);
    }

    #[test]
    fn run_moving_time_fallback_and_non_finite_and_iso_helpers() {
        let mut r = run("r", "2026-09-14T07:00:00-04:00", 10_000.0);
        r.moving_sec = None;
        r.elapsed_sec = 3200.0;
        r.srpe = Some(6.0);
        r.minutes = Some(54.0);
        r.descent_m = Some(120.0);
        r.grade_profile = Some(vec![RecordGrade { grade: 0.02, meters: 10_000.0 }]);
        let out = build_engine_state(&[SessionRecord::Run(r)], &[], &lb()).unwrap();
        assert_eq!(out.state.runs[0].moving_sec, 3200.0);
        assert_eq!(out.state.srpe_rtss_pairs.len(), 1);

        let nan = vec![lift("n", "2026-09-14T17:30:00-04:00", vec![LiftEntryRecord { exercise_id: "squat".into(), equipment: None, sets: vec![set(f64::NAN, Unit::Lb, 5.0, None)] }])];
        assert_eq!(build_engine_state(&nan, &[], &lb()), Err(AdapterError::NonFinite("n: weight".into())));
        assert!(matches!(build_engine_state(&[], &[checkin("i", "2026-09-14T08:00:00-04:00", f64::INFINITY, &[])], &lb()), Err(AdapterError::NonFinite(_))));

        assert_eq!(iso_offset_minutes("2026-10-02T17:30:00-04:00"), Ok(-240));
        assert_eq!(iso_offset_minutes("2026-10-02T17:30:00+05:30"), Ok(330));
        assert!(iso_offset_minutes("2026-10-02T17:30:00").is_err());
        assert_eq!(iso_local_date_key("2026-10-02T23:30:00-04:00").unwrap(), "2026-10-02");
        assert_eq!(iso_local_date_key("2026-10-02T00:30:00+05:30").unwrap(), "2026-10-02");
    }

    #[test]
    fn build_engine_state_matches_direct_calibrate() {
        let records = vec![
            squat_session("w1", "2026-09-14T17:30:00-04:00"),
            SessionRecord::Run(run("r1", "2026-09-15T07:00:00-04:00", 5000.0)),
            squat_session("w2", "2026-09-17T17:30:00-04:00"),
        ];
        let checkins = vec![checkin("c1", "2026-09-14T16:30:00-04:00", 7.0, &[("quads", 2)])];
        let t = tl(&records, &checkins);
        let direct: Vec<Workout> = t.entries.iter().filter_map(|e| match &e.item {
            TimelineItem::Workout(w) => Some(w.clone()),
            _ => None,
        }).collect();
        let mut cal = calibrate(&direct).unwrap();
        cal.main_lifts = lb().main_lifts;
        assert_eq!(build_engine_state(&records, &checkins, &lb()).unwrap().state, cal);
    }
}
