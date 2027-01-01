//! The derived numbers the Today screen needs (docs/archive/completed.md, M1 as built).
//!
//! None of these has a TS source, so every definition below is an assumption written down. The
//! goldens in `testdata/golden/derived/` are worked by hand from these definitions.
//!
//! - [`readiness_summary`]: readiness today, the 28 day mean of check-in scores, and per-muscle
//!   ready dates.
//! - [`session_load`], [`planned_week_load`], [`done_week_load`]: fatigue load per weekday.
//! - [`weight_trend`]: 7 day mean body weight, its week-over-week change and its current run.
//!
//! Pure functions: no clock (the caller passes `now` and `today`), no I/O, no panics. Dates that
//! do not parse are errors.

use crate::adapter::{
    apply_item, build_timeline, iso_local_date_key, parse_checkins, AdapterError, ParsedCheckin,
    TimelineFilter, TimelineItem,
};
use crate::engine::decay::{decay_value, muscle_tau, TAU_DAMAGE};
use crate::engine::readiness::{predict_readiness, Readiness};
use crate::engine::running::{run_set_equivalents, RunZone, ZONE_EASY, ZONE_HARD, ZONE_STEADY};
use crate::engine::session::set_factor;
use crate::engine::state::{Checkin, EngineState, LiftEntry, Workout};
use crate::js::{js_max, ser_opt_num};
use crate::records::{BodyWeightRecord, SessionRecord, SettingsRecord};
use crate::time::{
    days_between, days_from_date_key, local_date_key, parse_iso, weekday_of_days, TimeError,
    MS_PER_DAY,
};
use serde::{Deserialize, Deserializer, Serialize};
use std::collections::{BTreeMap, BTreeSet};
use std::fmt;

/// Why a derived number could not be computed.
#[derive(Debug, Clone, PartialEq)]
pub enum DerivedError {
    /// A date or instant did not parse.
    Time(TimeError),
    /// The history could not be turned into engine input.
    Adapter(AdapterError),
    /// A week start that is not a Monday. Carries the key.
    NotMonday(String),
    /// A number that must be finite was not. Carries what it was.
    NonFinite(String),
    /// A planned entry the math cannot use (negative sets, bad distance).
    Invalid(String),
}

impl fmt::Display for DerivedError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            DerivedError::Time(e) => e.fmt(f),
            DerivedError::Adapter(e) => e.fmt(f),
            DerivedError::NotMonday(key) => write!(f, "week start {key:?} is not a Monday"),
            DerivedError::NonFinite(what) => write!(f, "{what} is not a finite number"),
            DerivedError::Invalid(what) => f.write_str(what),
        }
    }
}

impl std::error::Error for DerivedError {}

impl From<TimeError> for DerivedError {
    fn from(e: TimeError) -> Self {
        DerivedError::Time(e)
    }
}

impl From<AdapterError> for DerivedError {
    fn from(e: AdapterError) -> Self {
        DerivedError::Adapter(e)
    }
}

// ---------------------------------------------------------------------------------------------
// Readiness summary and ready dates
// ---------------------------------------------------------------------------------------------

/// A muscle is ready when its load drops to this many set-equivalents or fewer. 2.0 is
/// `fatigue_local` 0.25 (about 8 hard set-equivalents is 1.0).
pub const READY_THRESHOLD: f64 = 2.0;

/// A muscle still above [`READY_THRESHOLD`] after this many days is reported at this horizon
/// with `capped: true`.
pub const READY_CAP_DAYS: f64 = 21.0;

/// The bisection stops when the bracket is this narrow, in days (about 0.09 seconds).
pub const READY_TOLERANCE_DAYS: f64 = 1e-6;

/// The mean readiness covers check-ins from this many days before `now` up to `now`.
pub const AVERAGE_WINDOW_DAYS: i64 = 28;

/// The recovery (PRS) assumed for the readiness estimate when there is no check-in today and no
/// check-in in the last 28 days either.
pub const NEUTRAL_RECOVERY: f64 = 7.0;

/// With no check-in today the estimate uses the 28 day mean recovery, but never less than this.
/// It is above the PRS flag threshold of 4, so a day without a check-in cannot raise `prs-low`
/// from a check-in the user did not make.
pub const NEUTRAL_RECOVERY_FLOOR: f64 = 5.0;

/// The day a muscle is ready.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ReadyDate {
    /// Engine muscle id.
    pub muscle: String,
    /// Local `YYYY-MM-DD` at the caller's offset: the day the muscle's load crosses
    /// [`READY_THRESHOLD`], or the day of the cap.
    pub date: String,
    /// True when the load was still above the threshold at [`READY_CAP_DAYS`].
    pub capped: bool,
}

/// What [`readiness_summary`] returns.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ReadinessSummary {
    /// Readiness at `now`. See [`readiness_summary`] for which check-in it uses.
    pub today: Readiness,
    /// True when `today` used a check-in from today's local date; false when it is a
    /// fatigue-only estimate.
    pub checked_in_today: bool,
    /// Mean of the readiness scores of the check-ins in the 28 days up to `now`; `null` when
    /// there are none.
    #[serde(rename = "average28d", serialize_with = "ser_opt_num")]
    pub average_28d: Option<f64>,
    /// How many check-ins that mean covers.
    #[serde(rename = "checkinCount28d")]
    pub checkin_count_28d: usize,
    /// Muscles not yet ready, sorted by date then muscle id.
    pub ready_dates: Vec<ReadyDate>,
}

/// How long until a muscle's load falls to [`READY_THRESHOLD`].
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ReadyIn {
    /// Days from the moment `g` and `d` were measured; 0 when already ready, and
    /// [`READY_CAP_DAYS`] when capped.
    pub days: f64,
    pub capped: bool,
}

/// `L(t) = G * exp(-t / tau_g) + D * exp(-t / tau_d)`: a muscle's load `t` days after `G` and
/// `D` were measured.
fn load_after(g: f64, d: f64, tau_g: f64, t: f64) -> f64 {
    g * (-t / tau_g).exp() + d * (-t / TAU_DAMAGE).exp()
}

/// The first `t >= 0` with `L(t) <= READY_THRESHOLD`, found by bisection to
/// [`READY_TOLERANCE_DAYS`] (the upper end of the final bracket is reported, so the muscle is
/// ready at the returned time). `L` only falls with `t` for non-negative `g` and `d`.
pub fn ready_in(g: f64, d: f64, tau_g: f64) -> ReadyIn {
    if load_after(g, d, tau_g, 0.0) <= READY_THRESHOLD {
        return ReadyIn {
            days: 0.0,
            capped: false,
        };
    }
    if load_after(g, d, tau_g, READY_CAP_DAYS) > READY_THRESHOLD {
        return ReadyIn {
            days: READY_CAP_DAYS,
            capped: true,
        };
    }
    let (mut lo, mut hi) = (0.0, READY_CAP_DAYS);
    while hi - lo > READY_TOLERANCE_DAYS {
        let mid = 0.5 * (lo + hi);
        if load_after(g, d, tau_g, mid) <= READY_THRESHOLD {
            hi = mid;
        } else {
            lo = mid;
        }
    }
    ReadyIn {
        days: hi,
        capped: false,
    }
}

/// Per-muscle ready dates for `state` as of `now_iso`.
///
/// `G` is `fatigue_muscle` and `D` is `fatigue_damage`, each decayed from `state.updated` to
/// `now_iso` (no decay when `now_iso` is not later). A muscle whose load at `now` is already at
/// or under [`READY_THRESHOLD`] is left out. The date is the local date, at `offset_min`, of the
/// instant the load crosses the threshold (rounded up to the millisecond), or of `now` plus
/// [`READY_CAP_DAYS`] when capped. Sorted by date, then muscle id. `run_fatigue_*` are subsets
/// of `fatigue_*` and are not read.
pub fn ready_dates(
    state: &EngineState,
    now_iso: &str,
    offset_min: i64,
) -> Result<Vec<ReadyDate>, DerivedError> {
    let now_ms = parse_iso(now_iso)?;
    let dt = js_max(0.0, days_between(&state.updated, now_iso)?);
    let muscles: BTreeSet<&String> = state
        .fatigue_muscle
        .keys()
        .chain(state.fatigue_damage.keys())
        .collect();
    let mut out = Vec::new();
    for muscle in muscles {
        let tau = muscle_tau(muscle);
        let g = decay_value(
            state.fatigue_muscle.get(muscle).copied().unwrap_or(0.0),
            dt,
            tau,
        );
        let d = decay_value(
            state.fatigue_damage.get(muscle).copied().unwrap_or(0.0),
            dt,
            TAU_DAMAGE,
        );
        if !(g.is_finite() && d.is_finite()) {
            return Err(DerivedError::NonFinite(format!("fatigue of {muscle}")));
        }
        let r = ready_in(g, d, tau);
        if r.days == 0.0 && !r.capped {
            continue;
        }
        let at_ms = now_ms.saturating_add((r.days * MS_PER_DAY as f64).ceil() as i64);
        out.push(ReadyDate {
            muscle: muscle.clone(),
            date: local_date_key(at_ms, offset_min),
            capped: r.capped,
        });
    }
    out.sort_by(|a, b| (&a.date, &a.muscle).cmp(&(&b.date, &b.muscle)));
    Ok(out)
}

/// Readiness today, the 28 day mean, and the per-muscle ready dates.
///
/// The history is replayed chronologically through the adapter, using only records at or before
/// `now_iso` (a later record would move the state's clock past `now` and switch decay off).
///
/// - **Each check-in** in `[now - 28 d, now]` is scored with `predict_readiness` on the state
///   just before it (every replay step strictly earlier than the check-in), decayed to the
///   check-in's own instant. Session muscles are the check-in's own soreness keys, which is
///   `predict_readiness`'s default. Scoring before applying keeps the check-in's PRS out of its
///   own z-score window. `average_28d` is the plain mean of those scores.
/// - **Today** uses the latest check-in at or before `now` that falls on the same local date as
///   `now` at `offset_min`. The state is the full replay with that check-in left out (so its PRS
///   is not in its own window) and then decayed to `now`, so a session logged after the check-in
///   counts. `session_muscles` replaces the soreness keys as the muscles that matter today (for
///   example the muscles of the planned session). With no check-in today, `today` is a
///   fatigue-only estimate: a check-in with no soreness and a PRS equal to the mean recovery of
///   the 28 day window, raised to at least [`NEUTRAL_RECOVERY_FLOOR`] ([`NEUTRAL_RECOVERY`] when
///   the window is empty). A PRS at the window mean has a z-score of 0 and one above 4 never
///   raises the PRS flag, so the PRS term adds nothing. `checked_in_today` says which case it
///   is.
/// - **Ready dates** come from the full replay, see [`ready_dates`].
pub fn readiness_summary(
    records: &[SessionRecord],
    checkins: &[crate::records::CheckInRecord],
    settings: &SettingsRecord,
    now_iso: &str,
    offset_min: i64,
    session_muscles: Option<&[String]>,
) -> Result<ReadinessSummary, DerivedError> {
    let now_ms = parse_iso(now_iso)?;
    let today_key = local_date_key(now_ms, offset_min);
    let window_start = now_ms.saturating_sub(AVERAGE_WINDOW_DAYS * MS_PER_DAY);

    let parsed = parse_checkins(checkins)?;
    let in_window: Vec<&ParsedCheckin> = parsed
        .iter()
        .filter(|c| c.ms >= window_start && c.ms <= now_ms)
        .collect();

    // Score every check-in in the window against the state just before it.
    let full = build_timeline(
        records,
        checkins,
        settings,
        &TimelineFilter {
            until_ms: Some(now_ms),
            skip_checkin_id: None,
        },
    )?;
    let mut state = full.initial_state();
    let mut cursor = 0;
    let mut scores: Vec<f64> = Vec::with_capacity(in_window.len());
    for c in &in_window {
        while let Some(entry) = full.entries.get(cursor) {
            if entry.ms >= c.ms {
                break;
            }
            apply_item(&mut state, &entry.item)?;
            cursor += 1;
        }
        scores.push(predict_readiness(&state, &c.checkin, None, &c.at)?.score);
    }
    let average_28d = if scores.is_empty() {
        None
    } else {
        Some(scores.iter().fold(0.0, |a, b| a + b) / scores.len() as f64)
    };

    // Today.
    let today_checkin = parsed
        .iter()
        .rev()
        .filter(|c| c.ms <= now_ms)
        .find(|c| local_date_key(c.ms, offset_min) == today_key);
    let without_today;
    let timeline_now = match today_checkin {
        Some(c) => {
            without_today = build_timeline(
                records,
                checkins,
                settings,
                &TimelineFilter {
                    until_ms: Some(now_ms),
                    skip_checkin_id: Some(&c.id),
                },
            )?;
            &without_today
        }
        None => &full,
    };
    let state_now = timeline_now.replay()?;
    let checkin = match today_checkin {
        Some(c) => c.checkin.clone(),
        None => Checkin {
            prs: if in_window.is_empty() {
                NEUTRAL_RECOVERY
            } else {
                js_max(
                    in_window.iter().fold(0.0, |a, c| a + c.recovery) / in_window.len() as f64,
                    NEUTRAL_RECOVERY_FLOOR,
                )
            },
            soreness: BTreeMap::new(),
        },
    };
    let today = predict_readiness(&state_now, &checkin, session_muscles, now_iso)?;

    Ok(ReadinessSummary {
        today,
        checked_in_today: today_checkin.is_some(),
        average_28d,
        checkin_count_28d: in_window.len(),
        ready_dates: ready_dates(&state_now, now_iso, offset_min)?,
    })
}

// ---------------------------------------------------------------------------------------------
// Session and week load
// ---------------------------------------------------------------------------------------------

fn entry_load(e: &LiftEntry) -> f64 {
    // Each working set adds `set_factor` to every target and half of it to every synergist.
    let muscles = e.targets.len() as f64 + 0.5 * e.synergists.len() as f64;
    e.sets
        .iter()
        .filter(|s| s.completed && !s.warmup)
        .fold(0.0, |a, s| a + set_factor(s.rpe, s.target_rpe) * muscles)
}

/// Load of a run in set-equivalents: `run_set_equivalents(km, z)` summed over quads, calves,
/// glutes and hamstrings.
pub fn run_load(distance_m: f64, z: RunZone) -> f64 {
    let eq = run_set_equivalents(distance_m / 1000.0, z);
    eq.quads + eq.calves + eq.glutes + eq.hamstrings
}

/// The fatigue a workout adds, in set-equivalents, with the engine's accounting (`applyLift`,
/// `applyRun`).
///
/// A lift adds `set_factor(rpe, target_rpe)` for each working set (completed, not a warm-up) to
/// every target muscle and half of it to every synergist. A run adds [`run_load`] at `run_zone`;
/// the zone is ignored for a lift. Left out on purpose: the sRPE systemic load, and the eccentric
/// damage a run adds for its descent. The sum is over muscles, so a set that hits three targets
/// and two synergists weighs 4.
pub fn session_load(workout: &Workout, run_zone: RunZone) -> f64 {
    match workout {
        Workout::Lift(w) => w.entries.iter().fold(0.0, |a, e| a + entry_load(e)),
        Workout::Run(r) => run_load(r.distance_m, run_zone),
    }
}

/// A planned run's zone: easy 0.5, steady 1.0, hard 1.5. In JSON it is the number or its name.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PlannedZone {
    Easy,
    Steady,
    Hard,
}

impl PlannedZone {
    /// The zone weight the engine uses.
    pub fn z(self) -> RunZone {
        match self {
            PlannedZone::Easy => ZONE_EASY,
            PlannedZone::Steady => ZONE_STEADY,
            PlannedZone::Hard => ZONE_HARD,
        }
    }
}

impl<'de> Deserialize<'de> for PlannedZone {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        #[derive(Deserialize)]
        #[serde(untagged)]
        enum Raw {
            Num(f64),
            Name(String),
        }
        let bad = || {
            <D::Error as serde::de::Error>::custom(
                "zone must be 0.5, 1.0, 1.5, \"easy\", \"steady\" or \"hard\"",
            )
        };
        match Raw::deserialize(d)? {
            Raw::Num(x) if x == ZONE_EASY => Ok(PlannedZone::Easy),
            Raw::Num(x) if x == ZONE_STEADY => Ok(PlannedZone::Steady),
            Raw::Num(x) if x == ZONE_HARD => Ok(PlannedZone::Hard),
            Raw::Name(s) => match s.as_str() {
                "easy" => Ok(PlannedZone::Easy),
                "steady" => Ok(PlannedZone::Steady),
                "hard" => Ok(PlannedZone::Hard),
                _ => Err(bad()),
            },
            Raw::Num(_) => Err(bad()),
        }
    }
}

/// One planned exercise: `sets` working sets at `target_rpe` (8 when absent).
#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlannedExercise {
    /// Liftosaur exercise id.
    pub exercise_id: String,
    pub sets: f64,
    #[serde(default)]
    pub target_rpe: Option<f64>,
}

/// What is planned for one weekday.
#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum PlannedDay {
    Rest,
    Lift {
        exercises: Vec<PlannedExercise>,
    },
    #[serde(rename_all = "camelCase")]
    Run {
        distance_m: f64,
        zone: PlannedZone,
    },
}

/// Load per weekday (index 0 is Monday, 6 is Sunday) and what could not be counted.
#[derive(Debug, Clone, PartialEq)]
pub struct WeekLoad {
    pub load: [f64; 7],
    /// One `unknown exercise: <id>` per distinct exercise id that is not in the library; such
    /// an exercise adds no load.
    pub warnings: Vec<String>,
}

fn require_non_negative(what: &str, x: f64) -> Result<f64, DerivedError> {
    if x.is_finite() && x >= 0.0 {
        Ok(x)
    } else {
        Err(DerivedError::Invalid(format!(
            "{what} must be a finite number of at least 0"
        )))
    }
}

/// The planned load for each weekday of a week (Monday first), in the same units as
/// [`session_load`].
///
/// A lift day adds, per exercise, `sets * set_factor(None, target_rpe) * (targets + 0.5 *
/// synergists)` with the muscles from the exercise library (`muscles::exercise_muscles`); a
/// missing target RPE counts as 8, which is a factor of 1. A run day adds [`run_load`] at the
/// planned zone. A rest day is 0. Errors with [`DerivedError::Invalid`] on negative or non-finite
/// sets, target RPE or distance.
pub fn planned_week_load(days: &[PlannedDay; 7]) -> Result<WeekLoad, DerivedError> {
    let mut load = [0.0; 7];
    let mut warnings = Vec::new();
    let mut unknown_seen = BTreeSet::new();
    for (i, day) in days.iter().enumerate() {
        match day {
            PlannedDay::Rest => {}
            PlannedDay::Run { distance_m, zone } => {
                load[i] = run_load(require_non_negative("distanceM", *distance_m)?, zone.z());
            }
            PlannedDay::Lift { exercises } => {
                for e in exercises {
                    let sets = require_non_negative("sets", e.sets)?;
                    if let Some(r) = e.target_rpe {
                        if !r.is_finite() {
                            return Err(DerivedError::Invalid(
                                "targetRpe must be a finite number".to_string(),
                            ));
                        }
                    }
                    match crate::muscles::exercise_muscles(&e.exercise_id) {
                        Some(m) => {
                            let muscles = m.targets.len() as f64 + 0.5 * m.synergists.len() as f64;
                            load[i] += sets * set_factor(None, e.target_rpe) * muscles;
                        }
                        None => {
                            if unknown_seen.insert(e.exercise_id.clone()) {
                                warnings.push(format!("unknown exercise: {}", e.exercise_id));
                            }
                        }
                    }
                }
            }
        }
    }
    Ok(WeekLoad { load, warnings })
}

/// The load actually logged for each weekday of the week starting at `week_start` (Monday first).
///
/// `week_start` is a local `YYYY-MM-DD` key and must be a Monday ([`DerivedError::NotMonday`]
/// otherwise). The whole history is replayed through the adapter so a run gets the zone the
/// engine assigns it (from critical speed); each non-stub record then adds [`session_load`] to
/// the weekday of its local start date, taken in the offset the record's own `started_at`
/// carries. Records outside the week add nothing. Stubs add nothing. Check-ins play no part.
pub fn done_week_load(
    week_start: &str,
    records: &[SessionRecord],
    settings: &SettingsRecord,
) -> Result<WeekLoad, DerivedError> {
    let start_days = days_from_date_key(week_start)?;
    // `weekday_of_days` counts Sunday as 0, so Monday is 1.
    if weekday_of_days(start_days) != 1 {
        return Err(DerivedError::NotMonday(week_start.to_string()));
    }
    let timeline = build_timeline(records, &[], settings, &TimelineFilter::default())?;
    let mut state = timeline.initial_state();
    let mut load = [0.0; 7];
    for entry in &timeline.entries {
        apply_item(&mut state, &entry.item)?;
        let TimelineItem::Workout(w) = &entry.item else {
            continue;
        };
        let offset = days_from_date_key(&iso_local_date_key(w.date())?)? - start_days;
        if !(0..7).contains(&offset) {
            continue;
        }
        // The run just applied is the last entry of the run log.
        let z = state.runs.last().map_or(ZONE_STEADY, |r| r.z);
        load[offset as usize] += session_load(w, z);
    }
    Ok(WeekLoad {
        load,
        warnings: timeline.warnings,
    })
}

// ---------------------------------------------------------------------------------------------
// Weight trend
// ---------------------------------------------------------------------------------------------

/// Days in a trend window.
pub const TREND_WINDOW_DAYS: i64 = 7;

/// The latest 7 day window needs at least this many distinct days with a weight.
pub const TREND_MIN_DAYS: usize = 3;

/// A move of the rolling mean smaller than this, in kg, counts as flat.
pub const TREND_FLAT_KG: f64 = 0.05;

/// How far back the run of same-direction days is followed, in days.
pub const TREND_RUN_LOOKBACK_DAYS: i64 = 365;

/// Direction of the 7 day mean's latest daily move.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum TrendDirection {
    Up,
    Down,
    Flat,
}

fn classify_move(delta_kg: f64) -> TrendDirection {
    if delta_kg.abs() < TREND_FLAT_KG {
        TrendDirection::Flat
    } else if delta_kg > 0.0 {
        TrendDirection::Up
    } else {
        TrendDirection::Down
    }
}

/// Body weight trend. No verdict and no goal: numbers only.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct WeightTrend {
    /// The most recent weight on or before `today` (the mean of that day's weights).
    pub latest_kg: f64,
    /// Mean of the day values in `[today - 6, today]`.
    #[serde(rename = "avg7Kg")]
    pub avg7_kg: f64,
    /// Mean of the day values in `[today - 13, today - 7]`; absent when that window is empty.
    #[serde(rename = "prevAvg7Kg", skip_serializing_if = "Option::is_none")]
    pub prev_avg7_kg: Option<f64>,
    /// `avg7_kg - prev_avg7_kg`. The two windows are 7 days apart, so this is kg per week.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub delta_per_week_kg: Option<f64>,
    /// Direction of the 7 day mean's move from yesterday to today ([`TREND_FLAT_KG`] threshold).
    pub direction: TrendDirection,
    /// How many consecutive days, ending today, the 7 day mean has moved in `direction`; 0 when
    /// `direction` is flat.
    pub run_days: u32,
}

/// Mean of the day values in `[end - 6, end]`, or `None` when fewer than `min_days` days have
/// one. Summed in date order.
fn window_mean(day_values: &BTreeMap<i64, f64>, end: i64, min_days: usize) -> Option<f64> {
    let (sum, n) = day_values
        .range(end - (TREND_WINDOW_DAYS - 1)..=end)
        .fold((0.0, 0usize), |(s, n), (_, v)| (s + v, n + 1));
    if n == 0 || n < min_days {
        None
    } else {
        Some(sum / n as f64)
    }
}

/// The body weight trend at local date `today`, or `None` when there is not enough data.
///
/// - **Day values.** Several weights on one date are averaged into one value for that date.
///   Weights dated after `today` are ignored. Windows are calendar days, `today` included:
///   the last window is `[today - 6, today]`, the previous one `[today - 13, today - 7]`.
/// - **Enough data.** The last window needs at least [`TREND_MIN_DAYS`] days with a value
///   (7 is not required); with fewer the result is `None`.
/// - **Means.** `avg7_kg` is the mean of the day values in the last window. `prev_avg7_kg` is
///   the mean of the previous window when at least one day in it has a value; without one,
///   `prev_avg7_kg` and `delta_per_week_kg` are absent and `latest_kg` and `avg7_kg` stay.
/// - **Rolling series.** For every date `d` the rolling mean is the window mean over
///   `[d - 6, d]`, defined when that window has at least [`TREND_MIN_DAYS`] days. `direction`
///   is the sign of today's rolling mean minus yesterday's, flat when its size is under
///   [`TREND_FLAT_KG`] or when either is undefined. `run_days` counts back from today while
///   each daily move has that same direction; a flat or undefined move ends the run, so a flat
///   direction gives 0. The count looks back at most [`TREND_RUN_LOOKBACK_DAYS`] days.
pub fn weight_trend(
    weights: &[BodyWeightRecord],
    today: &str,
) -> Result<Option<WeightTrend>, DerivedError> {
    let today_day = days_from_date_key(today)?;
    let mut sums: BTreeMap<i64, (f64, u32)> = BTreeMap::new();
    for w in weights {
        let day = days_from_date_key(&w.date)?;
        if !w.kg.is_finite() {
            return Err(DerivedError::NonFinite(format!("weight {}", w.id)));
        }
        if day <= today_day {
            let e = sums.entry(day).or_insert((0.0, 0));
            e.0 += w.kg;
            e.1 += 1;
        }
    }
    let day_values: BTreeMap<i64, f64> = sums
        .into_iter()
        .map(|(day, (sum, n))| (day, sum / f64::from(n)))
        .collect();

    let Some(avg7_kg) = window_mean(&day_values, today_day, TREND_MIN_DAYS) else {
        return Ok(None);
    };
    let Some((_, &latest_kg)) = day_values.range(..=today_day).next_back() else {
        return Ok(None);
    };
    let prev_avg7_kg = window_mean(&day_values, today_day - TREND_WINDOW_DAYS, 1);
    let delta_per_week_kg = prev_avg7_kg.map(|p| avg7_kg - p);

    let rolling = |d: i64| window_mean(&day_values, d, TREND_MIN_DAYS);
    let move_on = |d: i64| match (rolling(d), rolling(d - 1)) {
        (Some(now), Some(before)) => classify_move(now - before),
        _ => TrendDirection::Flat,
    };
    let direction = move_on(today_day);
    let mut run_days = 0u32;
    if direction != TrendDirection::Flat {
        for back in 0..TREND_RUN_LOOKBACK_DAYS {
            if move_on(today_day - back) != direction {
                break;
            }
            run_days += 1;
        }
    }
    Ok(Some(WeightTrend {
        latest_kg,
        avg7_kg,
        prev_avg7_kg,
        delta_per_week_kg,
        direction,
        run_days,
    }))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::records::{CheckInRecord, LiftEntryRecord, LiftSessionRecord, LiftSetRecord, RunRecord, Unit};

    fn close(a: f64, e: f64, tol: f64) -> bool {
        (a - e).abs() <= tol
    }

    fn working_set(rpe: f64) -> LiftSetRecord {
        LiftSetRecord {
            weight: 225.0, unit: Unit::Lb, reps: 5.0, rpe: Some(rpe), target_rpe: None,
            completed: true, warmup: false, joint_pain: false, tested_1rm: false,
        }
    }

    fn squats(id: &str, at: &str, sets: usize) -> SessionRecord {
        SessionRecord::Lift(LiftSessionRecord {
            id: id.into(), started_at: at.into(), program_day_index: Some(0), stub: false,
            minutes: None, srpe: None,
            entries: vec![LiftEntryRecord {
                exercise_id: "squat".into(),
                equipment: None,
                sets: (0..sets).map(|_| working_set(8.0)).collect(),
            }],
        })
    }

    fn run(id: &str, at: &str, distance_m: f64, moving_sec: f64) -> SessionRecord {
        SessionRecord::Run(RunRecord {
            id: id.into(), started_at: at.into(), distance_m,
            moving_sec: Some(moving_sec), elapsed_sec: moving_sec,
            stub: false, srpe: None, minutes: None, hr_trimp: None, grade_profile: None, descent_m: None,
        })
    }

    fn checkin(id: &str, at: &str, recovery: f64, soreness: &[(&str, u8)]) -> CheckInRecord {
        CheckInRecord {
            id: id.into(), at: at.into(), recovery,
            soreness: soreness.iter().map(|(k, v)| ((*k).to_string(), *v)).collect(),
            note: None,
        }
    }

    fn lb() -> SettingsRecord {
        SettingsRecord { unit: Unit::Lb, ..SettingsRecord::default() }
    }

    fn planned_lift(exercises: &[(&str, f64, Option<f64>)]) -> PlannedDay {
        PlannedDay::Lift {
            exercises: exercises.iter().map(|(id, sets, rpe)| PlannedExercise {
                exercise_id: (*id).to_string(), sets: *sets, target_rpe: *rpe,
            }).collect(),
        }
    }

    #[test]
    fn ready_in_bisection_cap_and_ready_dates_never_decay_backwards() {
        let r = ready_in(8.0, 0.0, 2.5);
        assert!(!r.capped && close(r.days, 2.5 * 4f64.ln(), 2e-6) && r.days >= 2.5 * 4f64.ln());
        let two = ready_in(6.0, 5.0, 2.5);
        assert!(!two.capped && load_after(6.0, 5.0, 2.5, two.days) <= READY_THRESHOLD);
        assert!(load_after(6.0, 5.0, 2.5, two.days - 2.0 * READY_TOLERANCE_DAYS) > READY_THRESHOLD);
        assert_eq!(ready_in(2.0, 0.0, 2.5), ReadyIn { days: 0.0, capped: false });
        assert_eq!(ready_in(1e4, 0.0, 2.5), ReadyIn { days: READY_CAP_DAYS, capped: true });
        assert!(ready_in(0.0, 200.0, 2.0).capped);

        let mut s = crate::engine::state::initial_state();
        s.updated = "2026-10-01T12:00:00Z".into();
        s.fatigue_muscle.insert("quads".into(), 8.0);
        assert_eq!(ready_dates(&s, "2026-09-30T12:00:00Z", 0).unwrap()[0].date, "2026-10-03");
        assert!(ready_dates(&s, "2026-10-09T12:00:00Z", 0).unwrap().is_empty());
        assert!(ready_dates(&s, "soon", 0).is_err());
    }

    #[test]
    fn readiness_summary_z_score_exclusion_pre_lift_scoring_and_local_date() {
        let now = "2026-10-02T17:30:00-04:00";
        let c = vec![
            checkin("a", "2026-09-28T08:00:00-04:00", 7.0, &[]),
            checkin("b", "2026-09-29T08:00:00-04:00", 7.0, &[]),
            checkin("c", "2026-09-30T08:00:00-04:00", 7.0, &[]),
            checkin("d", "2026-10-02T08:00:00-04:00", 9.0, &[]),
        ];
        let s = readiness_summary(&[], &c, &lb(), now, -240, None).unwrap();
        assert!(s.checked_in_today && s.today.prs_z == Some(0.0));

        let records = vec![
            squats("w1", "2026-09-30T17:30:00-04:00", 8),
            squats("w2", "2026-10-02T17:30:00-04:00", 8),
        ];
        let pre = vec![checkin("c", "2026-10-02T17:00:00-04:00", 8.0, &[("quads", 1)])];
        let s = readiness_summary(&records, &pre, &lb(), "2026-10-02T18:30:00-04:00", -240, None).unwrap();
        let g_before = 8.0 * (-(2.0 - 0.5 / 24.0) / 2.5f64).exp();
        assert!(close(s.average_28d.unwrap(), 1.0 - 0.2 * (g_before / 8.0), 1e-9));
        assert!(s.today.score < s.average_28d.unwrap());

        let tz = vec![checkin("c", "2026-10-01T10:00:00-04:00", 7.0, &[])];
        assert!(readiness_summary(&[], &tz, &lb(), "2026-10-02T02:00:00Z", -240, None).unwrap().checked_in_today);
        assert!(!readiness_summary(&[], &tz, &lb(), "2026-10-02T02:00:00Z", 0, None).unwrap().checked_in_today);
    }

    #[test]
    fn done_runs_use_the_zone_the_engine_assigned() {
        let records = vec![
            run("r1", "2026-09-14T06:00:00-04:00", 400.0, 80.0),
            run("r2", "2026-09-15T06:00:00-04:00", 800.0, 170.0),
            run("r3", "2026-09-16T06:00:00-04:00", 5000.0, 1200.0),
            run("r4", "2026-09-17T06:00:00-04:00", 8000.0, 4000.0),
            run("r5", "2026-09-18T06:00:00-04:00", 3000.0, 480.0),
        ];
        let out = done_week_load("2026-09-14", &records, &lb()).unwrap();
        let expected = [
            run_load(400.0, ZONE_STEADY), run_load(800.0, ZONE_STEADY),
            run_load(5000.0, ZONE_STEADY), run_load(8000.0, ZONE_EASY),
            run_load(3000.0, ZONE_HARD), 0.0, 0.0,
        ];
        for (a, e) in out.load.iter().zip(expected) {
            assert!(close(*a, e, 1e-12), "{:?}", out.load);
        }
    }

    #[test]
    fn session_load_matches_engine_fatigue_sum() {
        let records = vec![squats("w", "2026-09-14T17:30:00-04:00", 3)];
        let state = build_timeline(&records, &[], &lb(), &TimelineFilter::default()).unwrap().replay().unwrap();
        let sum: f64 = state.fatigue_muscle.values().sum();
        let done = done_week_load("2026-09-14", &records, &lb()).unwrap();
        assert!(close(done.load[0], sum, 1e-12));
    }

    #[test]
    fn planned_json_shapes_and_non_finite_rejections() {
        let days: Vec<PlannedDay> = serde_json::from_str(
            r#"[{"kind":"rest"},
                {"kind":"lift","exercises":[{"exerciseId":"squat","sets":3,"targetRpe":8.5},{"exerciseId":"benchPress","sets":4}]},
                {"kind":"run","distanceM":5000,"zone":0.5},
                {"kind":"run","distanceM":5000,"zone":1.0},
                {"kind":"run","distanceM":5000,"zone":"hard","extra":true}]"#,
        ).unwrap();
        assert_eq!(days[0], PlannedDay::Rest);
        assert!(matches!(days[2], PlannedDay::Run { zone: PlannedZone::Easy, .. }));
        assert!(matches!(days[4], PlannedDay::Run { zone: PlannedZone::Hard, .. }));
        for bad in [
            r#"{"kind":"run","distanceM":5000,"zone":2.0}"#,
            r#"{"kind":"run","distanceM":5000,"zone":"fast"}"#,
            r#"{"kind":"swim"}"#,
            r#"{"kind":"lift"}"#,
        ] {
            assert!(serde_json::from_str::<PlannedDay>(bad).is_err(), "{bad}");
        }

        let check_day = |d: PlannedDay| {
            let mut week = [PlannedDay::Rest, PlannedDay::Rest, PlannedDay::Rest, d, PlannedDay::Rest, PlannedDay::Rest, PlannedDay::Rest];
            week.rotate_right(0);
            planned_week_load(&week)
        };
        assert!(matches!(check_day(planned_lift(&[("squat", f64::NAN, None)])), Err(DerivedError::Invalid(_))));
        assert!(matches!(check_day(planned_lift(&[("squat", 3.0, Some(f64::INFINITY))])), Err(DerivedError::Invalid(_))));
        assert!(matches!(check_day(PlannedDay::Run { distance_m: -5.0, zone: PlannedZone::Easy }), Err(DerivedError::Invalid(_))));

        let nan_w = vec![
            BodyWeightRecord { id: "a".into(), date: "2026-10-01".into(), kg: f64::NAN },
            BodyWeightRecord { id: "b".into(), date: "2026-10-02".into(), kg: 80.0 },
            BodyWeightRecord { id: "c".into(), date: "2026-10-03".into(), kg: 80.0 },
        ];
        assert!(weight_trend(&nan_w, "2026-10-03").is_err());
    }
}
