//! Beginner walk-run (Track 1) and race-distance (Track 2: 10K & Marathon) run plan generator,
//! week-advancement evaluator, and hybrid calendar rules (PLAN 16c, DECISIONS R7 & D25).
//!
//! Pure and clockless: callers pass `start_date` and `today` as local `YYYY-MM-DD` keys.
//! Weekdays throughout use `0` = Monday .. `6` = Sunday (matching `SettingsRecord.training_weekdays`).

use super::{StepIntensity, WorkoutStep, WorkoutStepKind};
use crate::availability::{reason_on, shifts_plan, Availability, DaySkip};
use crate::engine::running::threshold_pace_from_race;
use crate::time::{date_key_from_days, days_from_date_key, weekday_of_days, TimeError};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

/// Which run plan track to generate.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RunPlanTrack {
    BeginnerWalkRun,
    Race10k,
    RaceMarathon,
}

/// Starting ability for Track 1 (personalized per person, DECISIONS D25).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum BeginnerAbility {
    /// New to running: 9-week ramp starting at 60 s run / 90 s walk.
    #[default]
    Fresh,
    /// Can already jog 3-5 min comfortably: 6-week ramp starting around week 4.
    SomeJogging,
    /// Can already jog 10 min continuously: 4-week bridge to 30 min continuous.
    TenMin,
}

/// Provenance of the paces in a race plan (PLAN 16c #6).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "camelCase", rename_all_fields = "camelCase")]
pub enum PaceSource {
    /// Track 1 walk-run plans prescribe no paces at all.
    None,
    CriticalSpeed {
        threshold_mps: f64,
    },
    RecentRace {
        distance_m: f64,
        seconds: f64,
        threshold_mps: f64,
        caveat: String,
    },
    ComfortablePace {
        easy_mps: f64,
        threshold_mps: f64,
        caveat: String,
    },
}

impl PaceSource {
    pub fn caveat(&self) -> Option<&str> {
        match self {
            PaceSource::RecentRace { caveat, .. } | PaceSource::ComfortablePace { caveat, .. } => {
                Some(caveat.as_str())
            }
            PaceSource::None | PaceSource::CriticalSpeed { .. } => None,
        }
    }
}

/// When a plan week advances to the next week (PLAN 16c #3).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "when", rename_all = "camelCase", rename_all_fields = "camelCase")]
pub enum WeekAdvanceRule {
    Completed { required_runs: u8 },
    ContinuousRun { seconds: u32, required_runs: u8 },
}

impl WeekAdvanceRule {
    pub fn required_runs(&self) -> u8 {
        match self {
            WeekAdvanceRule::Completed { required_runs }
            | WeekAdvanceRule::ContinuousRun { required_runs, .. } => *required_runs,
        }
    }
}

/// Kind of planned run session.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RunWorkoutKind {
    WalkRun,
    Easy,
    Long,
    Tempo,
    Intervals,
    Surges,
    Race,
}

/// Effort zone matching Android's `RunZone` and `derived::PlannedZone`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum PlannedRunZone {
    Easy,
    Steady,
    Hard,
}

/// One planned run session inside a week.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlannedRunDay {
    /// `0` = Monday .. `6` = Sunday.
    pub day_of_week: u8,
    pub label: String,
    pub workout_type: RunWorkoutKind,
    pub zone: PlannedRunZone,
    /// Target distance in metres (`0.0` for Track 1 walk-run sessions).
    pub distance_m: f64,
    /// Target total duration in seconds (warm-up + intervals + cool-down).
    pub target_sec: u32,
    pub is_walk_run: bool,
    pub steps: Vec<WorkoutStep>,
    /// Concise human-readable summary of the session.
    pub summary: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub fueling: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hybrid_note: Option<String>,
    /// Days after this run where heavy lower-body lifting is held (2 for >=21 km, 5 for marathon).
    #[serde(default)]
    pub no_heavy_lower_days_after: u8,
}

/// One week of a structured run plan.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RunPlanWeek {
    /// 1-based week number.
    pub week: u8,
    pub title: String,
    pub down_week: bool,
    pub taper_week: bool,
    pub advance: WeekAdvanceRule,
    pub days: Vec<PlannedRunDay>,
}

/// A full multi-week run plan stored in settings (`settings-runPlan`, leaf `active`).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StructuredRunPlan {
    pub id: String,
    pub name: String,
    pub track: RunPlanTrack,
    /// Local `YYYY-MM-DD` date the plan started.
    pub start_date: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub race_date: Option<String>,
    pub pace_source: PaceSource,
    pub runs_per_week: u8,
    pub run_weekdays: Vec<u8>,
    pub hybrid_priority: String,
    pub weeks: Vec<RunPlanWeek>,
    #[serde(default)]
    pub assumptions: Vec<String>,
    #[serde(default)]
    pub hybrid_notes: Vec<String>,
}

/// Request to generate a run plan.
#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct GenerateRunPlanRequest {
    pub track: RunPlanTrack,
    /// Local `YYYY-MM-DD` start date.
    pub start_date: String,
    #[serde(default)]
    pub runs_per_week: Option<u8>,
    #[serde(default)]
    pub run_weekdays: Option<Vec<u8>>,
    #[serde(default)]
    pub lifting_weekdays: Vec<u8>,
    #[serde(default)]
    pub hybrid_priority: Option<String>,
    // Track 1
    #[serde(default)]
    pub beginner_ability: Option<BeginnerAbility>,
    // Track 2
    #[serde(default)]
    pub race_date: Option<String>,
    #[serde(default)]
    pub critical_speed_mps: Option<f64>,
    #[serde(default)]
    pub recent_race_distance_m: Option<f64>,
    #[serde(default)]
    pub recent_race_sec: Option<f64>,
    #[serde(default)]
    pub comfortable_easy_mps: Option<f64>,
    #[serde(default)]
    pub current_weekly_m: Option<f64>,
    #[serde(default)]
    pub current_longest_m: Option<f64>,
    #[serde(default)]
    pub can_run_continuous_min: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "status", rename_all = "camelCase", rename_all_fields = "camelCase")]
pub enum GenerateRunPlanResult {
    Generated {
        plan: StructuredRunPlan,
    },
    Refused {
        code: String,
        reason: String,
        recommendation: String,
    },
}

/// User or automatic outcome recorded for a logged plan run.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RunPlanOutcome {
    Passed,
    Repeat,
    PainExit,
}

/// A logged run summary passed into `evaluate_run_plan`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RunPlanLogEntry {
    pub id: String,
    /// Local `YYYY-MM-DD` date of the run.
    pub date: String,
    #[serde(default)]
    pub distance_m: f64,
    #[serde(default)]
    pub moving_sec: f64,
    #[serde(default)]
    pub stub: bool,
    #[serde(default)]
    pub completed_steps_all: bool,
    #[serde(default)]
    pub continuous_run_sec: f64,
}

/// Next scheduled run from `today` forward.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ResolvedNextRun {
    pub date: String,
    pub plan_week: u8,
    pub total_weeks: u8,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub week_note: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub pace_caveat: Option<String>,
    pub day: PlannedRunDay,
}

/// Result of evaluating a structured run plan against logged runs, skips, availability, and outcomes.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RunPlanStatus {
    /// 1-based current plan week (clamped to `total_weeks`).
    pub current_week: u8,
    pub total_weeks: u8,
    pub repeating: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub repeat_reason: Option<String>,
    pub plan_complete: bool,
    /// 1-based plan week shown for the requested `week_offset`, or `None` if before start or past end.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub viewed_week: Option<u8>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub viewed_week_note: Option<String>,
    pub resolved_days: Vec<PlannedRunDay>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub next_run: Option<ResolvedNextRun>,
}

// ---------------------------------------------------------------------------
// Calendar helpers (Monday = 0 .. Sunday = 6)
// ---------------------------------------------------------------------------

fn monday_weekday(days: i64) -> u8 {
    // `weekday_of_days`: 0 = Sunday, 1 = Monday .. 6 = Saturday.
    (weekday_of_days(days) + 6) % 7
}

fn week_start_days(days: i64) -> i64 {
    days - i64::from(monday_weekday(days))
}

fn fmt_mmss(sec: u32) -> String {
    if sec >= 60 && sec % 60 == 0 {
        format!("{} min", sec / 60)
    } else if sec >= 60 {
        format!("{}:{:02}", sec / 60, sec % 60)
    } else {
        format!("{sec} s")
    }
}

fn bare_step(kind: WorkoutStepKind, seconds: Option<f64>, intensity: Option<StepIntensity>) -> WorkoutStep {
    WorkoutStep {
        kind,
        distance_m: None,
        seconds,
        target_mps: None,
        pace_lo_mps: None,
        pace_hi_mps: None,
        hr_zone: None,
        repeat: None,
        intensity,
    }
}

fn paced_step(
    kind: WorkoutStepKind,
    distance_m: Option<f64>,
    seconds: Option<f64>,
    target_mps: f64,
    lo_mps: f64,
    hi_mps: f64,
    intensity: StepIntensity,
) -> WorkoutStep {
    WorkoutStep {
        kind,
        distance_m,
        seconds,
        target_mps: Some(target_mps),
        pace_lo_mps: Some(lo_mps),
        pace_hi_mps: Some(hi_mps),
        hr_zone: None,
        repeat: None,
        intensity: Some(intensity),
    }
}

/// Choose `count` weekdays (`0..=6`) spaced with at least one rest day between runs when `count <= 3`,
/// preferring days not in `lifting_weekdays`.
fn pick_run_weekdays(
    requested: Option<&[u8]>,
    count: u8,
    lifting: &[u8],
    require_rest_between: bool,
    race_weekday: Option<u8>,
) -> Vec<u8> {
    let n = count.clamp(2, 5) as usize;
    if let Some(req) = requested {
        let mut clean: Vec<u8> = req.iter().copied().filter(|&d| d <= 6).collect();
        clean.sort_unstable();
        clean.dedup();
        if clean.len() == n {
            if !require_rest_between || !has_adjacent_days(&clean) {
                return clean;
            }
        }
    }

    // Candidate layouts per run count, ordered to prefer non-lifting days and include race_weekday if set.
    let templates: &[&[u8]] = match n {
        2 => &[&[1, 4], &[0, 3], &[2, 5], &[1, 5], &[2, 6], &[0, 4]],
        3 => &[&[1, 3, 6], &[0, 2, 4], &[1, 3, 5], &[0, 2, 5], &[0, 3, 5]],
        4 => &[&[1, 3, 5, 6], &[0, 2, 4, 6], &[1, 2, 4, 6], &[0, 1, 3, 5]],
        _ => &[&[1, 2, 3, 5, 6], &[0, 1, 3, 4, 6], &[0, 2, 3, 4, 6]],
    };

    let mut best: Vec<u8> = templates[0].to_vec();
    let mut best_score = i32::MIN;
    for cand in templates {
        let mut score = 0i32;
        if let Some(rw) = race_weekday {
            if cand.contains(&rw) {
                score += 100;
            }
        }
        for &d in *cand {
            if !lifting.contains(&d) {
                score += 10;
            }
        }
        if !has_adjacent_days(cand) {
            score += 5;
        }
        if score > best_score {
            best_score = score;
            best = cand.to_vec();
        }
    }
    if let Some(rw) = race_weekday {
        if !best.contains(&rw) {
            // Replace the last weekday with race_weekday so race day always lands on the right day.
            best.pop();
            best.push(rw);
            best.sort_unstable();
        }
    }
    best
}

fn has_adjacent_days(days: &[u8]) -> bool {
    if days.len() < 2 {
        return false;
    }
    for i in 0..days.len() {
        let a = days[i];
        let b = days[(i + 1) % days.len()];
        let gap = (b + 7 - a) % 7;
        if gap == 1 {
            return true;
        }
    }
    false
}

// ---------------------------------------------------------------------------
// Public entry point: generate_run_plan
// ---------------------------------------------------------------------------

pub fn generate_run_plan(req: &GenerateRunPlanRequest) -> Result<GenerateRunPlanResult, TimeError> {
    // Validate start_date up front.
    let _ = days_from_date_key(&req.start_date)?;
    match req.track {
        RunPlanTrack::BeginnerWalkRun => Ok(GenerateRunPlanResult::Generated {
            plan: generate_walk_run_plan(req),
        }),
        RunPlanTrack::Race10k => generate_race_plan(req, false),
        RunPlanTrack::RaceMarathon => generate_race_plan(req, true),
    }
}

// ---------------------------------------------------------------------------
// Track 1: Beginner Walk-Run (NHS C25K-shaped, personalized per person)
// ---------------------------------------------------------------------------

fn walk_run_day(
    day_of_week: u8,
    label: &str,
    intervals: &[(u32, u32)],
    summary: String,
) -> PlannedRunDay {
    let mut steps = Vec::new();
    let mut total_sec: u32 = 300;
    steps.push(bare_step(
        WorkoutStepKind::Warmup,
        Some(300.0),
        Some(StepIntensity::Conversational),
    ));
    for &(run_s, walk_s) in intervals {
        if run_s > 0 {
            steps.push(bare_step(
                WorkoutStepKind::Work,
                Some(f64::from(run_s)),
                Some(StepIntensity::Conversational),
            ));
            total_sec += run_s;
        }
        if walk_s > 0 {
            steps.push(bare_step(
                WorkoutStepKind::Walk,
                Some(f64::from(walk_s)),
                Some(StepIntensity::Conversational),
            ));
            total_sec += walk_s;
        }
    }
    steps.push(bare_step(
        WorkoutStepKind::Cooldown,
        Some(300.0),
        Some(StepIntensity::Conversational),
    ));
    total_sec += 300;

    PlannedRunDay {
        day_of_week,
        label: label.to_string(),
        workout_type: RunWorkoutKind::WalkRun,
        zone: PlannedRunZone::Easy,
        distance_m: 0.0,
        target_sec: total_sec,
        is_walk_run: true,
        steps,
        summary,
        fueling: None,
        hybrid_note: None,
        no_heavy_lower_days_after: 0,
    }
}

struct WalkRunWeekTemplate {
    title: &'static str,
    advance: WeekAdvanceRule,
    /// Up to 3 distinct sessions for the week; if only 1 is given it repeats across the week's run days.
    sessions: Vec<(&'static str, Vec<(u32, u32)>, String)>,
}

fn c25k_templates() -> Vec<WalkRunWeekTemplate> {
    let rep = |n: usize, r: u32, w: u32| -> Vec<(u32, u32)> {
        (0..n)
            .map(|i| (r, if i + 1 == n { 0 } else { w }))
            .collect()
    };
    vec![
        WalkRunWeekTemplate {
            title: "Week 1 · 1 min runs",
            advance: WeekAdvanceRule::Completed { required_runs: 3 },
            sessions: vec![(
                "Walk-run",
                rep(8, 60, 90),
                "5 min walk · 8×(1 min run / 1:30 walk) · 5 min walk".into(),
            )],
        },
        WalkRunWeekTemplate {
            title: "Week 2 · 90 s runs",
            advance: WeekAdvanceRule::Completed { required_runs: 3 },
            sessions: vec![(
                "Walk-run",
                rep(6, 90, 120),
                "5 min walk · 6×(1:30 run / 2 min walk) · 5 min walk".into(),
            )],
        },
        WalkRunWeekTemplate {
            title: "Week 3 · 90 s and 3 min",
            advance: WeekAdvanceRule::Completed { required_runs: 3 },
            sessions: vec![(
                "Walk-run",
                vec![(90, 90), (180, 180), (90, 90), (180, 0)],
                "5 min walk · 2×(1:30/1:30, 3 min/3 min) · 5 min walk".into(),
            )],
        },
        WalkRunWeekTemplate {
            title: "Week 4 · 3 and 5 min",
            advance: WeekAdvanceRule::Completed { required_runs: 3 },
            sessions: vec![(
                "Walk-run",
                vec![(180, 90), (300, 150), (180, 90), (300, 0)],
                "5 min walk · 3m/1:30, 5m/2:30, 3m/1:30, 5m · 5 min walk".into(),
            )],
        },
        WalkRunWeekTemplate {
            title: "Week 5 · First 20 min run",
            advance: WeekAdvanceRule::ContinuousRun {
                seconds: 1200,
                required_runs: 3,
            },
            sessions: vec![
                (
                    "Walk-run",
                    rep(3, 300, 180),
                    "5 min walk · 3×(5 min run / 3 min walk) · 5 min walk".into(),
                ),
                (
                    "Walk-run",
                    rep(2, 480, 300),
                    "5 min walk · 2×(8 min run / 5 min walk) · 5 min walk".into(),
                ),
                (
                    "Continuous run",
                    vec![(1200, 0)],
                    "5 min walk · 20 min easy run · 5 min walk".into(),
                ),
            ],
        },
        WalkRunWeekTemplate {
            title: "Week 6 · Building to 25 min",
            advance: WeekAdvanceRule::ContinuousRun {
                seconds: 1500,
                required_runs: 3,
            },
            sessions: vec![
                (
                    "Walk-run",
                    vec![(300, 180), (480, 180), (300, 0)],
                    "5 min walk · 5m/3m, 8m/3m, 5m · 5 min walk".into(),
                ),
                (
                    "Walk-run",
                    rep(2, 600, 180),
                    "5 min walk · 2×(10 min run / 3 min walk) · 5 min walk".into(),
                ),
                (
                    "Continuous run",
                    vec![(1500, 0)],
                    "5 min walk · 25 min easy run · 5 min walk".into(),
                ),
            ],
        },
        WalkRunWeekTemplate {
            title: "Week 7 · 25 min continuous",
            advance: WeekAdvanceRule::ContinuousRun {
                seconds: 1500,
                required_runs: 3,
            },
            sessions: vec![(
                "Continuous run",
                vec![(1500, 0)],
                "5 min walk · 25 min easy run · 5 min walk".into(),
            )],
        },
        WalkRunWeekTemplate {
            title: "Week 8 · 28 min continuous",
            advance: WeekAdvanceRule::ContinuousRun {
                seconds: 1680,
                required_runs: 3,
            },
            sessions: vec![(
                "Continuous run",
                vec![(1680, 0)],
                "5 min walk · 28 min easy run · 5 min walk".into(),
            )],
        },
        WalkRunWeekTemplate {
            title: "Week 9 · 30 min continuous",
            advance: WeekAdvanceRule::ContinuousRun {
                seconds: 1800,
                required_runs: 3,
            },
            sessions: vec![(
                "Continuous run",
                vec![(1800, 0)],
                "5 min walk · 30 min easy run · 5 min walk".into(),
            )],
        },
    ]
}

fn generate_walk_run_plan(req: &GenerateRunPlanRequest) -> StructuredRunPlan {
    let ability = req.beginner_ability.unwrap_or_default();
    let runs_per_week = req.runs_per_week.unwrap_or(3).clamp(2, 3);
    let priority = req
        .hybrid_priority
        .clone()
        .unwrap_or_else(|| "lifting".to_string());
    let run_weekdays = pick_run_weekdays(
        req.run_weekdays.as_deref(),
        runs_per_week,
        &req.lifting_weekdays,
        true,
        None,
    );

    let all = c25k_templates();
    let start_idx = match ability {
        BeginnerAbility::Fresh => 0,
        BeginnerAbility::SomeJogging => 3, // Week 4 (3 & 5 min)
        BeginnerAbility::TenMin => 5,      // Week 6 (10 min -> 25 -> 30 min)
    };
    let slice = &all[start_idx..];

    let mut weeks = Vec::new();
    let mut week_num: u8 = 1;
    for tmpl in slice {
        if runs_per_week == 2 && tmpl.sessions.len() == 3 {
            // Split 3-distinct-session milestone weeks across two 2-day weeks so nothing is skipped.
            let (l0, i0, s0) = &tmpl.sessions[0];
            let (l1, i1, s1) = &tmpl.sessions[1];
            let (l2, i2, s2) = &tmpl.sessions[2];
            let mut d1 = vec![
                walk_run_day(run_weekdays[0], l0, i0, s0.clone()),
                walk_run_day(run_weekdays[1], l1, i1, s1.clone()),
            ];
            annotate_hybrid_days(&mut d1, &req.lifting_weekdays, &priority, false);
            weeks.push(RunPlanWeek {
                week: week_num,
                title: format!("Week {week_num} · Build"),
                down_week: false,
                taper_week: false,
                advance: WeekAdvanceRule::Completed { required_runs: 2 },
                days: d1,
            });
            week_num += 1;

            let mut d2 = vec![
                walk_run_day(run_weekdays[0], l1, i1, s1.clone()),
                walk_run_day(run_weekdays[1], l2, i2, s2.clone()),
            ];
            annotate_hybrid_days(&mut d2, &req.lifting_weekdays, &priority, false);
            let adv = match tmpl.advance {
                WeekAdvanceRule::Completed { .. } => WeekAdvanceRule::Completed { required_runs: 2 },
                WeekAdvanceRule::ContinuousRun { seconds, .. } => WeekAdvanceRule::ContinuousRun {
                    seconds,
                    required_runs: 2,
                },
            };
            weeks.push(RunPlanWeek {
                week: week_num,
                title: format!("Week {week_num} · Milestone"),
                down_week: false,
                taper_week: false,
                advance: adv,
                days: d2,
            });
            week_num += 1;
        } else {
            let mut days = Vec::with_capacity(run_weekdays.len());
            for (i, &wd) in run_weekdays.iter().enumerate() {
                let (label, intervals, summary) =
                    &tmpl.sessions[i.min(tmpl.sessions.len() - 1)];
                days.push(walk_run_day(wd, label, intervals, summary.clone()));
            }
            annotate_hybrid_days(&mut days, &req.lifting_weekdays, &priority, false);
            let adv = match tmpl.advance {
                WeekAdvanceRule::Completed { .. } => WeekAdvanceRule::Completed {
                    required_runs: runs_per_week,
                },
                WeekAdvanceRule::ContinuousRun { seconds, .. } => WeekAdvanceRule::ContinuousRun {
                    seconds,
                    required_runs: runs_per_week,
                },
            };
            let suffix = tmpl.title.split('·').nth(1).map(str::trim).unwrap_or("Walk-run");
            weeks.push(RunPlanWeek {
                week: week_num,
                title: format!("Week {week_num} · {suffix}"),
                down_week: false,
                taper_week: false,
                advance: adv,
                days,
            });
            week_num += 1;
        }
    }

    let hybrid_notes = collect_hybrid_notes(&weeks, &req.lifting_weekdays, &priority, None);
    let assumptions = vec![
        "Prescribed by run:walk durations and conversational effort (talk test), with no pace targets.".into(),
        "Any week can be repeated until it feels manageable; skips shift the plan without penalty.".into(),
    ];

    StructuredRunPlan {
        id: "run-plan-beginner-walk-run".to_string(),
        name: "Walk-Run to 5K".to_string(),
        track: RunPlanTrack::BeginnerWalkRun,
        start_date: req.start_date.clone(),
        race_date: None,
        pace_source: PaceSource::None,
        runs_per_week,
        run_weekdays,
        hybrid_priority: priority,
        weeks,
        assumptions,
        hybrid_notes,
    }
}

// ---------------------------------------------------------------------------
// Track 2: 10K Prep & Marathon Prep
// ---------------------------------------------------------------------------

const FUELING_NOTE: &str =
    "Practice race fuelling: 30-60 g carbs/hr and fluids every 20 min.";
const FUELING_THRESHOLD_SEC: u32 = 4500; // 75 min

fn resolve_pace_source(req: &GenerateRunPlanRequest) -> Option<(f64, PaceSource)> {
    if let Some(cs) = req.critical_speed_mps {
        if cs.is_finite() && cs > 0.5 {
            return Some((cs, PaceSource::CriticalSpeed { threshold_mps: cs }));
        }
    }
    if let (Some(d), Some(s)) = (req.recent_race_distance_m, req.recent_race_sec) {
        if d.is_finite() && s.is_finite() && d > 0.0 && s > 0.0 {
            let t = threshold_pace_from_race(d, s);
            if t > 0.5 {
                let caveat = if d < 10_000.0 {
                    "Built from your recent race using Riegel's formula (an estimate; short races can overpredict longer race pace)."
                } else {
                    "Built from your recent race using Riegel's formula (an estimate until critical speed has 3 qualifying efforts)."
                };
                return Some((
                    t,
                    PaceSource::RecentRace {
                        distance_m: d,
                        seconds: s,
                        threshold_mps: t,
                        caveat: caveat.to_string(),
                    },
                ));
            }
        }
    }
    if let Some(easy) = req.comfortable_easy_mps {
        if easy.is_finite() && easy > 0.5 {
            let t = easy / 0.74;
            return Some((
                t,
                PaceSource::ComfortablePace {
                    easy_mps: easy,
                    threshold_mps: t,
                    caveat: "Built from your comfortable easy pace (an estimate until you log a race or time trial).".to_string(),
                },
            ));
        }
    }
    None
}

fn easy_run_day(day_of_week: u8, label: &str, distance_m: f64, easy_mps: f64, threshold_mps: f64, kind: RunWorkoutKind) -> PlannedRunDay {
    let dist = (distance_m / 100.0).round().max(10.0) * 100.0;
    let sec = (dist / easy_mps).round().max(600.0) as u32;
    let step = paced_step(
        WorkoutStepKind::Work,
        Some(dist),
        None,
        easy_mps,
        threshold_mps * 0.66,
        threshold_mps * 0.78,
        StepIntensity::Easy,
    );
    let fueling = (sec >= FUELING_THRESHOLD_SEC).then(|| FUELING_NOTE.to_string());
    let no_heavy = if dist >= 42_000.0 {
        5
    } else if dist >= 21_000.0 {
        2
    } else {
        0
    };
    PlannedRunDay {
        day_of_week,
        label: label.to_string(),
        workout_type: kind,
        zone: PlannedRunZone::Easy,
        distance_m: dist,
        target_sec: sec,
        is_walk_run: false,
        steps: vec![step],
        summary: format!("{} easy (~{})", fmt_km(dist), fmt_mmss(sec)),
        fueling,
        hybrid_note: None,
        no_heavy_lower_days_after: no_heavy,
    }
}

fn quality_run_day(
    day_of_week: u8,
    distance_m: f64,
    threshold_mps: f64,
    easy_mps: f64,
    week_idx: usize,
    is_marathon: bool,
    taper: bool,
) -> PlannedRunDay {
    let dist = (distance_m / 100.0).round().max(30.0) * 100.0;
    let warm_m = (dist * 0.25).clamp(1000.0, 2000.0);
    let cool_m = (dist * 0.20).clamp(800.0, 1600.0);
    let work_m = (dist - warm_m - cool_m).max(1200.0);

    let (label, kind, zone, steps, summary) = if taper {
        let mp = threshold_mps * if is_marathon { 0.85 } else { 0.94 };
        let steps = vec![
            paced_step(WorkoutStepKind::Warmup, Some(warm_m), None, easy_mps, threshold_mps * 0.66, threshold_mps * 0.78, StepIntensity::Easy),
            paced_step(WorkoutStepKind::Work, Some(work_m), None, mp, mp * 0.96, mp * 1.04, StepIntensity::Steady),
            paced_step(WorkoutStepKind::Cooldown, Some(cool_m), None, easy_mps, threshold_mps * 0.66, threshold_mps * 0.78, StepIntensity::Easy),
        ];
        (
            "Race-pace touch",
            RunWorkoutKind::Tempo,
            PlannedRunZone::Steady,
            steps,
            format!("{} warm-up · {} race pace · {} cool-down", fmt_km(warm_m), fmt_km(work_m), fmt_km(cool_m)),
        )
    } else if is_marathon && week_idx % 2 == 0 {
        let mp = threshold_mps * 0.84;
        let steps = vec![
            paced_step(WorkoutStepKind::Warmup, Some(warm_m), None, easy_mps, threshold_mps * 0.66, threshold_mps * 0.78, StepIntensity::Easy),
            paced_step(WorkoutStepKind::Work, Some(work_m), None, mp, threshold_mps * 0.80, threshold_mps * 0.88, StepIntensity::Steady),
            paced_step(WorkoutStepKind::Cooldown, Some(cool_m), None, easy_mps, threshold_mps * 0.66, threshold_mps * 0.78, StepIntensity::Easy),
        ];
        (
            "Marathon-pace run",
            RunWorkoutKind::Tempo,
            PlannedRunZone::Steady,
            steps,
            format!("{} warm-up · {} steady MP · {} cool-down", fmt_km(warm_m), fmt_km(work_m), fmt_km(cool_m)),
        )
    } else if week_idx < 2 {
        // Early weeks: gentle surges (PLAN 12).
        let reps = ((work_m / 400.0).round() as usize).clamp(4, 8);
        let mut steps = vec![paced_step(
            WorkoutStepKind::Warmup,
            Some(warm_m),
            None,
            easy_mps,
            threshold_mps * 0.66,
            threshold_mps * 0.78,
            StepIntensity::Easy,
        )];
        for i in 0..reps {
            steps.push(paced_step(
                WorkoutStepKind::Work,
                None,
                Some(60.0),
                threshold_mps * 0.98,
                threshold_mps * 0.93,
                threshold_mps * 1.03,
                StepIntensity::Threshold,
            ));
            if i + 1 < reps {
                steps.push(paced_step(
                    WorkoutStepKind::Recover,
                    None,
                    Some(120.0),
                    easy_mps,
                    threshold_mps * 0.62,
                    threshold_mps * 0.76,
                    StepIntensity::Easy,
                ));
            }
        }
        steps.push(paced_step(
            WorkoutStepKind::Cooldown,
            Some(cool_m),
            None,
            easy_mps,
            threshold_mps * 0.66,
            threshold_mps * 0.78,
            StepIntensity::Easy,
        ));
        (
            "Surges",
            RunWorkoutKind::Surges,
            PlannedRunZone::Steady,
            steps,
            format!("{} warm-up · {reps}×(1 min surge / 2 min easy) · {} cool-down", fmt_km(warm_m), fmt_km(cool_m)),
        )
    } else if week_idx % 2 == 1 {
        let tempo_mps = threshold_mps * 0.96;
        let steps = vec![
            paced_step(WorkoutStepKind::Warmup, Some(warm_m), None, easy_mps, threshold_mps * 0.66, threshold_mps * 0.78, StepIntensity::Easy),
            paced_step(WorkoutStepKind::Work, Some(work_m), None, tempo_mps, threshold_mps * 0.92, threshold_mps * 1.00, StepIntensity::Threshold),
            paced_step(WorkoutStepKind::Cooldown, Some(cool_m), None, easy_mps, threshold_mps * 0.66, threshold_mps * 0.78, StepIntensity::Easy),
        ];
        (
            "Tempo run",
            RunWorkoutKind::Tempo,
            PlannedRunZone::Hard,
            steps,
            format!("{} warm-up · {} tempo · {} cool-down", fmt_km(warm_m), fmt_km(work_m), fmt_km(cool_m)),
        )
    } else {
        let rep_m = 800.0;
        let reps = ((work_m / rep_m).round() as usize).clamp(3, 6);
        let iv_mps = threshold_mps * 1.05;
        let mut steps = vec![paced_step(
            WorkoutStepKind::Warmup,
            Some(warm_m),
            None,
            easy_mps,
            threshold_mps * 0.66,
            threshold_mps * 0.78,
            StepIntensity::Easy,
        )];
        for i in 0..reps {
            steps.push(paced_step(
                WorkoutStepKind::Work,
                Some(rep_m),
                None,
                iv_mps,
                threshold_mps * 1.01,
                threshold_mps * 1.10,
                StepIntensity::Interval,
            ));
            if i + 1 < reps {
                steps.push(paced_step(
                    WorkoutStepKind::Recover,
                    None,
                    Some(120.0),
                    easy_mps,
                    threshold_mps * 0.62,
                    threshold_mps * 0.76,
                    StepIntensity::Easy,
                ));
            }
        }
        steps.push(paced_step(
            WorkoutStepKind::Cooldown,
            Some(cool_m),
            None,
            easy_mps,
            threshold_mps * 0.66,
            threshold_mps * 0.78,
            StepIntensity::Easy,
        ));
        (
            "Intervals",
            RunWorkoutKind::Intervals,
            PlannedRunZone::Hard,
            steps,
            format!("{} warm-up · {reps}×800 m hard / 2 min easy · {} cool-down", fmt_km(warm_m), fmt_km(cool_m)),
        )
    };

    let sec = (dist / (easy_mps * 1.08)).round().max(1200.0) as u32;
    let fueling = (sec >= FUELING_THRESHOLD_SEC).then(|| FUELING_NOTE.to_string());
    PlannedRunDay {
        day_of_week,
        label: label.to_string(),
        workout_type: kind,
        zone,
        distance_m: dist,
        target_sec: sec,
        is_walk_run: false,
        steps,
        summary,
        fueling,
        hybrid_note: None,
        no_heavy_lower_days_after: 0,
    }
}

fn race_day(day_of_week: u8, is_marathon: bool, threshold_mps: f64) -> PlannedRunDay {
    let dist = if is_marathon { 42_195.0 } else { 10_000.0 };
    let race_mps = threshold_mps * if is_marathon { 0.84 } else { 0.96 };
    let sec = (dist / race_mps).round() as u32;
    let step = paced_step(
        WorkoutStepKind::Work,
        Some(dist),
        None,
        race_mps,
        race_mps * 0.96,
        race_mps * 1.04,
        if is_marathon { StepIntensity::Steady } else { StepIntensity::Threshold },
    );
    PlannedRunDay {
        day_of_week,
        label: if is_marathon { "Marathon" } else { "10K Race" }.to_string(),
        workout_type: RunWorkoutKind::Race,
        zone: PlannedRunZone::Hard,
        distance_m: dist,
        target_sec: sec,
        is_walk_run: false,
        steps: vec![step],
        summary: if is_marathon {
            format!("42.2 km race day (~{})", fmt_mmss(sec))
        } else {
            format!("10.0 km race day (~{})", fmt_mmss(sec))
        },
        fueling: if is_marathon {
            Some("Race fuelling: 60 g carbs/hr from mile 4, fluids at every aid station.".to_string())
        } else {
            None
        },
        hybrid_note: if is_marathon {
            Some("Race week: keep lower-body lifting light in the 5 days before, and take 5 days off heavy lower body after.".to_string())
        } else {
            Some("Race week: keep lower-body lifting light in the final 3 days before the race.".to_string())
        },
        no_heavy_lower_days_after: if is_marathon { 5 } else { 0 },
    }
}

fn fmt_km(m: f64) -> String {
    format!("{:.1} km", m / 1000.0)
}

fn generate_race_plan(
    req: &GenerateRunPlanRequest,
    is_marathon: bool,
) -> Result<GenerateRunPlanResult, TimeError> {
    let Some(ref race_date_str) = req.race_date else {
        return Ok(GenerateRunPlanResult::Refused {
            code: "MISSING_RACE_DATE".into(),
            reason: "A race plan needs a target race date.".into(),
            recommendation: "Pick a race date at least 6 weeks out for a 10K or 12 weeks out for a marathon.".into(),
        });
    };

    let start_days = days_from_date_key(&req.start_date)?;
    let race_days = days_from_date_key(race_date_str)?;
    if race_days <= start_days {
        return Ok(GenerateRunPlanResult::Refused {
            code: "RACE_DATE_IN_PAST".into(),
            reason: "The race date must be after the plan start date.".into(),
            recommendation: "Pick a future race date.".into(),
        });
    }

    let start_wk = week_start_days(start_days);
    let race_wk = week_start_days(race_days);
    let weeks_to_race = ((race_wk - start_wk) / 7 + 1) as usize;
    let race_wd = monday_weekday(race_days);

    // Base-sufficiency & timeline guards (PLAN 16c #10).
    let min_weeks = if is_marathon { 12 } else { 6 };
    if weeks_to_race < min_weeks {
        return Ok(GenerateRunPlanResult::Refused {
            code: "INSUFFICIENT_TIME".into(),
            reason: format!(
                "Only {weeks_to_race} weeks until {race_date_str}; a safe {} plan needs at least {min_weeks} weeks.",
                if is_marathon { "marathon" } else { "10K" }
            ),
            recommendation: if is_marathon {
                "Pick a race at least 12 weeks away, or train for a 10K first.".into()
            } else {
                "Pick a race at least 6 weeks away, or run easy base weeks until then.".into()
            },
        });
    }

    let cur_longest = req.current_longest_m.unwrap_or(0.0).max(0.0);
    let cur_weekly = req.current_weekly_m.unwrap_or(0.0).max(0.0);

    if is_marathon {
        if cur_longest < 10_000.0 && cur_weekly < 25_000.0 {
            return Ok(GenerateRunPlanResult::Refused {
                code: "INSUFFICIENT_BASE".into(),
                reason: "A 12-16 week marathon plan needs an existing base (at least a 10 km / 6 mi recent long run or 25 km / 15 mi per week).".into(),
                recommendation: "Build your base with the 10K Prep plan (or Walk-Run to 5K if new to running) before starting marathon prep.".into(),
            });
        }
    } else if req.can_run_continuous_min.is_some_and(|m| m < 20) && cur_longest < 3_000.0 {
        return Ok(GenerateRunPlanResult::Refused {
            code: "INSUFFICIENT_BASE".into(),
            reason: "10K Prep expects you can run continuously for about 20 minutes first.".into(),
            recommendation: "Start with Walk-Run to 5K to build up to a comfortable 30-minute continuous run, then move to 10K Prep.".into(),
        });
    }

    let Some((threshold_mps, pace_source)) = resolve_pace_source(req) else {
        return Ok(GenerateRunPlanResult::Refused {
            code: "NO_PACE_INPUT".into(),
            reason: "No pace baseline is available yet.".into(),
            recommendation: "Enter a recent race time or a comfortable easy pace so the plan can compute honest training zones.".into(),
        });
    };

    let easy_mps = threshold_mps * 0.72;
    let total_weeks = if is_marathon {
        weeks_to_race.clamp(12, 16)
    } else {
        weeks_to_race.clamp(6, 10)
    };
    let runs_per_week = if is_marathon {
        req.runs_per_week.unwrap_or(4).clamp(4, 5)
    } else {
        req.runs_per_week.unwrap_or(3).clamp(3, 4)
    };
    let priority = req
        .hybrid_priority
        .clone()
        .unwrap_or_else(|| "lifting".to_string());
    let run_weekdays = pick_run_weekdays(
        req.run_weekdays.as_deref(),
        runs_per_week,
        &req.lifting_weekdays,
        false,
        Some(race_wd),
    );

    // Determine starting and peak long-run & weekly distances, respecting 1.10x and <=30%/2wk bounds.
    let start_long_m = if is_marathon {
        cur_longest.clamp(10_000.0, 18_000.0)
    } else {
        cur_longest.clamp(4_000.0, 7_000.0)
    };
    // Time-on-feet cap for marathon: min(32 km, 180 min at easy pace) (PLAN 16c #7).
    let peak_long_cap_m = if is_marathon {
        32_000.0_f64.min(10_800.0 * easy_mps)
    } else {
        let est_10k_sec = 10_000.0 / (threshold_mps * 0.96);
        10_000.0_f64.min((0.80 * est_10k_sec * easy_mps).max(7_500.0))
    };
    let start_weekly_m = if is_marathon {
        cur_weekly.max(start_long_m * 2.5).clamp(28_000.0, 48_000.0)
    } else {
        cur_weekly.max(start_long_m * 2.4).clamp(12_000.0, 24_000.0)
    };
    let peak_weekly_target_m = if is_marathon {
        (start_weekly_m * 1.65).min(72_000.0).max(peak_long_cap_m * 2.15)
    } else {
        (start_weekly_m * 1.45).min(36_000.0).max(peak_long_cap_m * 2.5)
    };

    let build_weeks = total_weeks - 2; // Final 2 weeks are taper.
    let mut weeks = Vec::with_capacity(total_weeks);
    let mut max_long_30d = start_long_m;
    let mut prev_two_week_vols: Vec<f64> = vec![start_weekly_m, start_weekly_m];
    let mut last_build_vol = start_weekly_m;
    let mut last_build_long = start_long_m;

    for w in 0..total_weeks {
        let week_num = (w + 1) as u8;
        let is_race_week = w + 1 == total_weeks;
        let is_taper_1 = w + 2 == total_weeks;
        let taper_week = is_taper_1 || is_race_week;
        let down_week = !taper_week && w > 0 && (w + 1) % 4 == 0 && w + 1 < build_weeks;

        let (week_vol, long_m) = if is_race_week {
            // Race week: -55% (10K) or -60% (Marathon) training volume before race day (Bosquet 2007).
            let cut = if is_marathon { 0.40 } else { 0.45 };
            (last_build_vol * cut, 0.0)
        } else if is_taper_1 {
            // Week -2 taper: -30% (10K) or -40% (Marathon).
            let cut = if is_marathon { 0.60 } else { 0.70 };
            let vol = last_build_vol * cut;
            let lr = (last_build_long * cut).max(if is_marathon { 14_000.0 } else { 5_000.0 });
            (vol, lr)
        } else if down_week {
            // Cutback week: -25% volume.
            (last_build_vol * 0.75, (last_build_long * 0.78).max(start_long_m * 0.85))
        } else {
            let frac = if build_weeks <= 1 {
                1.0
            } else {
                w as f64 / (build_weeks - 1) as f64
            };
            let desired_vol = start_weekly_m + (peak_weekly_target_m - start_weekly_m) * frac;
            // Enforce <= 30% growth across 2 weeks.
            let prior_2w = prev_two_week_vols[prev_two_week_vols.len() - 2]
                + prev_two_week_vols[prev_two_week_vols.len() - 1];
            let max_this_week = (prior_2w * 1.30 - prev_two_week_vols[prev_two_week_vols.len() - 1])
                .max(last_build_vol * 1.05);
            let vol = desired_vol.min(max_this_week);

            let desired_long = start_long_m + (peak_long_cap_m - start_long_m) * frac;
            // Enforce <= 1.10x longest run in prior 30 days.
            let lr = desired_long.min(max_long_30d * 1.10).min(peak_long_cap_m).min(vol * 0.48);
            last_build_vol = vol;
            last_build_long = lr;
            max_long_30d = max_long_30d.max(lr);
            (vol, lr)
        };
        prev_two_week_vols.push(week_vol);

        let mut days = Vec::with_capacity(run_weekdays.len());
        if is_race_week {
            // Place race on exact race_wd; remaining days before it are short easy shakeouts.
            let pre_days: Vec<u8> = run_weekdays
                .iter()
                .copied()
                .filter(|&d| d < race_wd)
                .collect();
            let shakeout_count = pre_days.len().max(1);
            let each_m = (week_vol / shakeout_count as f64).clamp(3_000.0, 6_000.0);
            for (i, wd) in pre_days.into_iter().enumerate() {
                if i == 0 && pre_days_allow_touch(wd, race_wd) {
                    days.push(quality_run_day(
                        wd,
                        each_m,
                        threshold_mps,
                        easy_mps,
                        w,
                        is_marathon,
                        true,
                    ));
                } else {
                    days.push(easy_run_day(
                        wd,
                        "Shakeout run",
                        each_m,
                        easy_mps,
                        threshold_mps,
                        RunWorkoutKind::Easy,
                    ));
                }
            }
            days.push(race_day(race_wd, is_marathon, threshold_mps));
        } else {
            // Quality day is index 1 (mid-week), Long run is the last weekday (typically weekend).
            let long_idx = run_weekdays.len() - 1;
            let quality_idx = choose_quality_slot(&run_weekdays, &req.lifting_weekdays, long_idx);
            // Keep quality <= 20% of weekly distance so easy share stays ~80%.
            let quality_m = if down_week {
                0.0
            } else {
                (week_vol * 0.20).clamp(4_000.0, if is_marathon { 13_000.0 } else { 7_000.0 })
            };
            let easy_slots = run_weekdays.len() - 1 - usize::from(quality_m > 0.0);
            let rem_easy = (week_vol - long_m - quality_m).max(3_000.0 * easy_slots as f64);
            let each_easy = rem_easy / easy_slots.max(1) as f64;

            for (i, &wd) in run_weekdays.iter().enumerate() {
                if i == long_idx {
                    days.push(easy_run_day(
                        wd,
                        "Long run",
                        long_m,
                        easy_mps,
                        threshold_mps,
                        RunWorkoutKind::Long,
                    ));
                } else if i == quality_idx && quality_m > 0.0 {
                    days.push(quality_run_day(
                        wd,
                        quality_m,
                        threshold_mps,
                        easy_mps,
                        w,
                        is_marathon,
                        taper_week,
                    ));
                } else {
                    days.push(easy_run_day(
                        wd,
                        "Easy run",
                        each_easy,
                        easy_mps,
                        threshold_mps,
                        RunWorkoutKind::Easy,
                    ));
                }
            }
        }

        annotate_hybrid_days(&mut days, &req.lifting_weekdays, &priority, is_race_week && is_marathon);

        let title = if is_race_week {
            format!("Week {week_num} · Race week")
        } else if taper_week {
            format!("Week {week_num} · Taper")
        } else if down_week {
            format!("Week {week_num} · Cutback")
        } else {
            format!("Week {week_num} · Build")
        };

        let required = (days.len() as u8).saturating_sub(1).max(1);
        weeks.push(RunPlanWeek {
            week: week_num,
            title,
            down_week,
            taper_week,
            advance: WeekAdvanceRule::Completed {
                required_runs: required,
            },
            days,
        });
    }

    let mut assumptions = Vec::new();
    if let Some(caveat) = pace_source.caveat() {
        assumptions.push(caveat.to_string());
    }
    if is_marathon {
        assumptions.push(
            "Final 12 weeks follow the Knopp 2024 pooled marathon consensus (~80% easy, cutback every 4th week, 2-week taper, peak long run capped at 32 km / 3 h).".into(),
        );
    } else {
        assumptions.push(
            "~80% easy volume, one quality session per week, cutback every 4th week, and a 2-week taper into race day.".into(),
        );
    }

    let hybrid_notes = collect_hybrid_notes(&weeks, &req.lifting_weekdays, &priority, Some(is_marathon));

    Ok(GenerateRunPlanResult::Generated {
        plan: StructuredRunPlan {
            id: if is_marathon {
                "run-plan-marathon".into()
            } else {
                "run-plan-10k".into()
            },
            name: if is_marathon {
                "Marathon Prep".into()
            } else {
                "10K Prep".into()
            },
            track: req.track,
            start_date: req.start_date.clone(),
            race_date: Some(race_date_str.clone()),
            pace_source,
            runs_per_week,
            run_weekdays,
            hybrid_priority: priority,
            weeks,
            assumptions,
            hybrid_notes,
        },
    })
}

fn pre_days_allow_touch(wd: u8, race_wd: u8) -> bool {
    race_wd.saturating_sub(wd) >= 3
}

/// Prefer a mid-week slot for quality that is NOT the day right after a lifting day.
fn choose_quality_slot(run_weekdays: &[u8], lifting: &[u8], long_idx: usize) -> usize {
    let mut best = 1.min(long_idx.saturating_sub(1));
    let mut best_score = i32::MIN;
    for (i, &wd) in run_weekdays.iter().enumerate() {
        if i == long_idx {
            continue;
        }
        let prev = (wd + 6) % 7;
        let mut score = 0;
        if !lifting.contains(&prev) {
            score += 20;
        }
        if !lifting.contains(&wd) {
            score += 5;
        }
        if i == 1 {
            score += 3;
        }
        if score > best_score {
            best_score = score;
            best = i;
        }
    }
    best
}

fn annotate_hybrid_days(
    days: &mut [PlannedRunDay],
    lifting: &[u8],
    priority: &str,
    is_marathon_race_week: bool,
) {
    if lifting.is_empty() {
        return;
    }
    for d in days.iter_mut() {
        if d.hybrid_note.is_some() {
            continue;
        }
        let hard = matches!(d.zone, PlannedRunZone::Hard)
            || matches!(
                d.workout_type,
                RunWorkoutKind::Tempo | RunWorkoutKind::Intervals | RunWorkoutKind::Race
            );
        let prev = (d.day_of_week + 6) % 7;
        if is_marathon_race_week {
            d.hybrid_note = Some("Race week: keep lower-body lifting light or off.".into());
        } else if lifting.contains(&d.day_of_week) {
            if hard && priority == "lifting" {
                d.hybrid_note = Some(
                    "Same day as lifting: lift first and leave 24 h if strength is your priority (at least 6 h minimum).".into(),
                );
            } else {
                d.hybrid_note = Some("Same day as lifting: lift first, run at least 6 h later.".into());
            }
        } else if hard && lifting.contains(&prev) {
            d.hybrid_note = Some(
                "Day after lifting: if your legs feel heavy from lower-body work, swap this quality run to easy.".into(),
            );
        }
    }
}

fn collect_hybrid_notes(
    weeks: &[RunPlanWeek],
    lifting: &[u8],
    priority: &str,
    is_marathon: Option<bool>,
) -> Vec<String> {
    if lifting.is_empty() {
        return Vec::new();
    }
    let mut notes = Vec::new();
    let any_same_day = weeks
        .iter()
        .flat_map(|w| &w.days)
        .any(|d| lifting.contains(&d.day_of_week));
    if any_same_day {
        if priority == "lifting" {
            notes.push("Hybrid spacing (lifting priority): on shared days, lift first and separate hard runs by 6-24 h.".into());
        } else {
            notes.push("Hybrid spacing (running priority): on shared days, keep easy runs separate from lifting by at least 6 h.".into());
        }
    }
    if is_marathon == Some(true) {
        notes.push("Marathon recovery rule: no heavy lower-body lifting for 5 days after race day, then one 50% deload session.".into());
    }
    notes
}

// ---------------------------------------------------------------------------
// Week progression & skip-shift evaluator
// ---------------------------------------------------------------------------

pub fn evaluate_run_plan(
    plan: &StructuredRunPlan,
    runs: &[RunPlanLogEntry],
    skips: &[DaySkip],
    availability: &Availability,
    outcomes: &BTreeMap<String, RunPlanOutcome>,
    today: &str,
    week_offset: i32,
) -> Result<RunPlanStatus, TimeError> {
    let total_weeks = plan.weeks.len() as u8;
    if total_weeks == 0 {
        return Ok(RunPlanStatus {
            current_week: 1,
            total_weeks: 0,
            repeating: false,
            repeat_reason: None,
            plan_complete: true,
            viewed_week: None,
            viewed_week_note: None,
            resolved_days: Vec::new(),
            next_run: None,
        });
    }

    let start_d = days_from_date_key(&plan.start_date)?;
    let today_d = days_from_date_key(today)?;
    let start_wk = week_start_days(start_d);
    let today_wk = week_start_days(today_d);

    // Group logged runs by their calendar week start.
    let mut runs_by_week: BTreeMap<i64, Vec<&RunPlanLogEntry>> = BTreeMap::new();
    for r in runs {
        if let Ok(rd) = days_from_date_key(&r.date) {
            if rd >= start_d {
                runs_by_week.entry(week_start_days(rd)).or_default().push(r);
            }
        }
    }

    let mut active_idx: usize = 0; // 0-based index into plan.weeks
    let mut plan_complete = false;
    let mut repeating = false;
    let mut repeat_reason: Option<String> = None;
    // Track which plan week was active on each historical calendar week.
    let mut calendar_to_week: BTreeMap<i64, (usize, Option<String>)> = BTreeMap::new();

    let mut cal_wk = start_wk;
    while cal_wk <= today_wk {
        let week_spec = &plan.weeks[active_idx];
        let is_current_cal = cal_wk == today_wk;

        // Check whether every planned run day in this calendar week is covered by a shifting skip (vacation/sick).
        let all_shifted = !week_spec.days.is_empty()
            && week_spec.days.iter().all(|d| {
                let date = date_key_from_days(cal_wk + i64::from(d.day_of_week));
                reason_on(&date, availability, skips).is_some_and(shifts_plan)
            });

        let note = if all_shifted {
            Some("Shifted for time off".to_string())
        } else if repeating {
            repeat_reason.clone()
        } else if week_spec.taper_week {
            Some("Taper week".to_string())
        } else if week_spec.down_week {
            Some("Cutback week".to_string())
        } else {
            None
        };
        calendar_to_week.insert(cal_wk, (active_idx, note));

        if all_shifted {
            // Skipped week shifts forward: never advances and never re-runs an already-passed week.
            cal_wk += 7;
            continue;
        }

        let week_runs = runs_by_week.get(&cal_wk).map(Vec::as_slice).unwrap_or(&[]);
        let mut passed_count: u8 = 0;
        let mut saw_pain = false;
        let mut saw_repeat = false;

        for r in week_runs {
            match outcomes.get(&r.id).copied() {
                Some(RunPlanOutcome::Passed) => passed_count = passed_count.saturating_add(1),
                Some(RunPlanOutcome::PainExit) => saw_pain = true,
                Some(RunPlanOutcome::Repeat) => saw_repeat = true,
                None => {
                    if r.stub {
                        continue;
                    }
                    let qualifies = match week_spec.advance {
                        WeekAdvanceRule::Completed { .. } => true,
                        WeekAdvanceRule::ContinuousRun { seconds, .. } => {
                            r.completed_steps_all
                                || r.continuous_run_sec >= f64::from(seconds) * 0.95
                                || (r.continuous_run_sec == 0.0
                                    && r.moving_sec >= f64::from(seconds) * 0.95)
                        }
                    };
                    if qualifies {
                        passed_count = passed_count.saturating_add(1);
                    }
                }
            }
        }

        let required = week_spec.advance.required_runs();
        let week_passed = !saw_pain && !saw_repeat && passed_count >= required;

        if week_passed {
            repeating = false;
            repeat_reason = None;
            if active_idx + 1 < plan.weeks.len() {
                // Only move to the next week once this calendar week ends (so current week stays visible until Monday),
                // or if we're processing a past calendar week.
                if !is_current_cal {
                    active_idx += 1;
                }
            } else {
                plan_complete = true;
            }
        } else if !is_current_cal {
            // Past calendar week did not pass -> hold on this week and explain why.
            repeating = true;
            repeat_reason = Some(if saw_pain {
                format!("Stopped early for pain — repeating Week {}.", week_spec.week)
            } else if saw_repeat {
                format!("Repeating Week {} until it feels ready.", week_spec.week)
            } else {
                format!("Repeating Week {} until completed.", week_spec.week)
            });
        } else if saw_pain || saw_repeat {
            repeating = true;
            repeat_reason = Some(if saw_pain {
                format!("Stopped early for pain — repeating Week {}.", week_spec.week)
            } else {
                format!("Repeating Week {} until it feels ready.", week_spec.week)
            });
        }

        cal_wk += 7;
    }

    // Resolve the requested week_offset.
    let target_wk = today_wk + i64::from(week_offset) * 7;
    let (viewed_idx, viewed_note) = if target_wk < start_wk {
        (None, None)
    } else if target_wk <= today_wk {
        match calendar_to_week.get(&target_wk) {
            Some((idx, note)) => (Some(*idx), note.clone()),
            None => (Some(active_idx), None),
        }
    } else {
        let proj = active_idx + week_offset.max(0) as usize;
        if proj < plan.weeks.len() {
            let w = &plan.weeks[proj];
            let note = if w.taper_week {
                Some("Taper week".to_string())
            } else if w.down_week {
                Some("Cutback week".to_string())
            } else {
                None
            };
            (Some(proj), note)
        } else {
            (None, None)
        }
    };

    let resolved_days = viewed_idx
        .map(|i| plan.weeks[i].days.clone())
        .unwrap_or_default();

    // Compute next_run over the next 14 days starting from `today`.
    let next_run = find_next_run(
        plan,
        active_idx,
        today_d,
        today_wk,
        runs,
        skips,
        availability,
        repeating,
        repeat_reason.as_deref(),
    );

    Ok(RunPlanStatus {
        current_week: (active_idx + 1) as u8,
        total_weeks,
        repeating,
        repeat_reason,
        plan_complete,
        viewed_week: viewed_idx.map(|i| (i + 1) as u8),
        viewed_week_note: viewed_note,
        resolved_days,
        next_run,
    })
}

#[allow(clippy::too_many_arguments)]
fn find_next_run(
    plan: &StructuredRunPlan,
    active_idx: usize,
    today_d: i64,
    today_wk: i64,
    runs: &[RunPlanLogEntry],
    skips: &[DaySkip],
    availability: &Availability,
    repeating: bool,
    repeat_reason: Option<&str>,
) -> Option<ResolvedNextRun> {
    for offset in 0..14i64 {
        let d = today_d + offset;
        let date = date_key_from_days(d);
        let wd = monday_weekday(d);
        let wk_diff = ((week_start_days(d) - today_wk) / 7).max(0) as usize;
        let idx = active_idx + wk_diff;
        let week = plan.weeks.get(idx)?;
        let day = week.days.iter().find(|r| r.day_of_week == wd)?;
        if reason_on(&date, availability, skips).is_some() {
            continue;
        }
        if runs.iter().any(|r| r.date == date) {
            continue;
        }
        let week_note = if wk_diff == 0 && repeating {
            repeat_reason.map(str::to_string)
        } else if week.taper_week {
            Some("Taper week".to_string())
        } else if week.down_week {
            Some("Cutback week".to_string())
        } else {
            None
        };
        return Some(ResolvedNextRun {
            date,
            plan_week: week.week,
            total_weeks: plan.weeks.len() as u8,
            week_note,
            pace_caveat: plan.pace_source.caveat().map(str::to_string),
            day: day.clone(),
        });
    }
    None
}

// ---------------------------------------------------------------------------
// Tests
// ---------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;
    use crate::availability::SkipReason;
    use crate::engine::running::{evaluate_running_flags, RunningFlagStatus};
    use crate::engine::state::RunLog;

    fn fresh_walk_run_req() -> GenerateRunPlanRequest {
        GenerateRunPlanRequest {
            track: RunPlanTrack::BeginnerWalkRun,
            start_date: "2026-10-05".into(),
            runs_per_week: Some(3),
            run_weekdays: None,
            lifting_weekdays: vec![0, 2, 4],
            hybrid_priority: Some("lifting".into()),
            beginner_ability: Some(BeginnerAbility::Fresh),
            race_date: None,
            critical_speed_mps: None,
            recent_race_distance_m: None,
            recent_race_sec: None,
            comfortable_easy_mps: None,
            current_weekly_m: None,
            current_longest_m: None,
            can_run_continuous_min: None,
        }
    }

    #[test]
    fn track1_has_no_recover_steps_no_paces_and_spaces_rest_days() {
        for ability in [
            BeginnerAbility::Fresh,
            BeginnerAbility::SomeJogging,
            BeginnerAbility::TenMin,
        ] {
            for rpw in [2u8, 3] {
                let mut req = fresh_walk_run_req();
                req.beginner_ability = Some(ability);
                req.runs_per_week = Some(rpw);
                let GenerateRunPlanResult::Generated { plan } = generate_run_plan(&req).unwrap()
                else {
                    panic!("walk-run should always generate");
                };
                assert_eq!(plan.pace_source, PaceSource::None);
                assert!(!has_adjacent_days(&plan.run_weekdays));
                for w in &plan.weeks {
                    for d in &w.days {
                        assert!(d.is_walk_run);
                        assert_eq!(d.distance_m, 0.0);
                        for st in &d.steps {
                            assert_ne!(st.kind, WorkoutStepKind::Recover);
                            assert!(st.target_mps.is_none());
                            assert!(st.pace_lo_mps.is_none());
                            assert!(st.pace_hi_mps.is_none());
                            assert_eq!(st.intensity, Some(StepIntensity::Conversational));
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn track1_repeat_rule_and_skip_shift_never_rerun_passed_week() {
        let GenerateRunPlanResult::Generated { plan } =
            generate_run_plan(&fresh_walk_run_req()).unwrap()
        else {
            unreachable!();
        };
        let avail = Availability::default();
        let mut outcomes = BTreeMap::new();

        // Pass week 1 (2026-10-05 week: runs on Tue/Thu/Sun -> 3 runs).
        let mut runs = vec![
            RunPlanLogEntry { id: "r1".into(), date: "2026-10-06".into(), distance_m: 0.0, moving_sec: 1600.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
            RunPlanLogEntry { id: "r2".into(), date: "2026-10-08".into(), distance_m: 0.0, moving_sec: 1600.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
            RunPlanLogEntry { id: "r3".into(), date: "2026-10-11".into(), distance_m: 0.0, moving_sec: 1600.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
        ];
        // Week 2 (2026-10-12): passed.
        runs.extend([
            RunPlanLogEntry { id: "r4".into(), date: "2026-10-13".into(), distance_m: 0.0, moving_sec: 1700.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
            RunPlanLogEntry { id: "r5".into(), date: "2026-10-15".into(), distance_m: 0.0, moving_sec: 1700.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
            RunPlanLogEntry { id: "r6".into(), date: "2026-10-18".into(), distance_m: 0.0, moving_sec: 1700.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
        ]);
        // Week 3 (2026-10-19): one run had a walk break / repeat outcome -> Week 3 must NOT advance.
        runs.extend([
            RunPlanLogEntry { id: "r7".into(), date: "2026-10-20".into(), distance_m: 0.0, moving_sec: 1600.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
            RunPlanLogEntry { id: "r8".into(), date: "2026-10-22".into(), distance_m: 0.0, moving_sec: 1600.0, stub: false, completed_steps_all: false, continuous_run_sec: 0.0 },
            RunPlanLogEntry { id: "r9".into(), date: "2026-10-25".into(), distance_m: 0.0, moving_sec: 1600.0, stub: false, completed_steps_all: true, continuous_run_sec: 0.0 },
        ]);
        outcomes.insert("r8".into(), RunPlanOutcome::Repeat);

        let st = evaluate_run_plan(&plan, &runs, &[], &avail, &outcomes, "2026-10-26", 0).unwrap();
        assert_eq!(st.current_week, 3);
        assert!(st.repeating);

        // Now mark r8 as Passed -> advances to Week 4!
        outcomes.insert("r8".into(), RunPlanOutcome::Passed);
        let st2 = evaluate_run_plan(&plan, &runs, &[], &avail, &outcomes, "2026-10-26", 0).unwrap();
        assert_eq!(st2.current_week, 4);
        assert!(!st2.repeating);

        // Skip Week of 2026-10-26 with vacation -> shifts Week 4 forward to 2026-11-02 and NEVER re-runs Week 3!
        let skips: Vec<DaySkip> = (26..=31)
            .map(|d| DaySkip { date: format!("2026-10-{d:02}"), reason: SkipReason::Vacation, muscle: None, note: None })
            .chain(std::iter::once(DaySkip { date: "2026-11-01".into(), reason: SkipReason::Vacation, muscle: None, note: None }))
            .collect();
        let st3 = evaluate_run_plan(&plan, &runs, &skips, &avail, &outcomes, "2026-11-02", 0).unwrap();
        assert_eq!(st3.current_week, 4);
        assert!(!st3.repeating);
    }

    #[test]
    fn running_flags_report_no_baseline_on_fresh_state_and_fire_with_history() {
        let fresh = evaluate_running_flags(&[], 5000.0, "2026-10-15T08:00:00Z", false).unwrap();
        assert!(fresh.is_heuristic);
        assert!(matches!(fresh.long_run_spike, RunningFlagStatus::NoBaseline { .. }));
        assert!(matches!(fresh.two_week_volume_jump, RunningFlagStatus::NoBaseline { .. }));

        let runs = vec![
            RunLog { date: "2026-09-20T08:00:00Z".into(), distance_m: 10_000.0, moving_sec: 3600.0, descent_m: 0.0, z: 0.5 },
            RunLog { date: "2026-10-05T08:00:00Z".into(), distance_m: 10_000.0, moving_sec: 3600.0, descent_m: 0.0, z: 0.5 },
        ];
        // 10.5 km <= 1.10 * 10 km -> Ok; 14d total = 10 + 10.5 = 20.5 vs prior 10 -> +105% -> Flagged.
        let ok_spike = evaluate_running_flags(&runs, 10_500.0, "2026-10-15T08:00:00Z", false).unwrap();
        assert!(matches!(ok_spike.long_run_spike, RunningFlagStatus::Ok { .. }));
        assert!(matches!(ok_spike.two_week_volume_jump, RunningFlagStatus::Flagged { .. }));

        // 12 km > 1.10 * 10 km -> Flagged with prior injury weighting.
        let flagged = evaluate_running_flags(&runs, 12_000.0, "2026-10-15T08:00:00Z", true).unwrap();
        assert!(matches!(
            flagged.long_run_spike,
            RunningFlagStatus::Flagged { prior_injury_weighted: true, .. }
        ));
    }

    #[test]
    fn track2_10k_builds_from_comfortable_pace_with_assumption_and_lands_on_race_date() {
        let req = GenerateRunPlanRequest {
            track: RunPlanTrack::Race10k,
            start_date: "2026-10-05".into(),
            runs_per_week: Some(3),
            run_weekdays: None,
            lifting_weekdays: vec![0, 2, 4],
            hybrid_priority: Some("lifting".into()),
            beginner_ability: None,
            race_date: Some("2026-11-29".into()), // Sunday, 8 weeks out
            critical_speed_mps: None,
            recent_race_distance_m: None,
            recent_race_sec: None,
            comfortable_easy_mps: Some(2.6),
            current_weekly_m: None,
            current_longest_m: None,
            can_run_continuous_min: Some(30),
        };
        let GenerateRunPlanResult::Generated { plan } = generate_run_plan(&req).unwrap() else {
            panic!("10K plan should generate");
        };
        assert_eq!(plan.weeks.len(), 8);
        assert!(matches!(plan.pace_source, PaceSource::ComfortablePace { .. }));
        assert!(!plan.assumptions.is_empty());
        let last_week = plan.weeks.last().unwrap();
        assert!(last_week.taper_week);
        let race = last_week.days.iter().find(|d| d.workout_type == RunWorkoutKind::Race).unwrap();
        assert_eq!(race.day_of_week, 6); // Sunday 2026-11-29
        assert_eq!(race.distance_m, 10_000.0);
    }

    #[test]
    fn track2_marathon_refuses_insufficient_base_and_builds_consensus_when_ready() {
        let mut req = GenerateRunPlanRequest {
            track: RunPlanTrack::RaceMarathon,
            start_date: "2026-10-05".into(),
            runs_per_week: Some(4),
            run_weekdays: None,
            lifting_weekdays: vec![0, 2, 4],
            hybrid_priority: Some("lifting".into()),
            beginner_ability: None,
            race_date: Some("2027-01-10".into()), // Sunday, 14 weeks out
            critical_speed_mps: None,
            recent_race_distance_m: Some(10_000.0),
            recent_race_sec: Some(3000.0),
            comfortable_easy_mps: None,
            current_weekly_m: Some(10_000.0),
            current_longest_m: Some(5_000.0),
            can_run_continuous_min: Some(30),
        };
        // Insufficient base -> refused!
        let refused = generate_run_plan(&req).unwrap();
        assert!(matches!(refused, GenerateRunPlanResult::Refused { code, .. } if code == "INSUFFICIENT_BASE"));

        // With sufficient base -> generates 14-week plan with fueling notes, taper, and 5d post-race rule.
        req.current_weekly_m = Some(32_000.0);
        req.current_longest_m = Some(14_000.0);
        let GenerateRunPlanResult::Generated { plan } = generate_run_plan(&req).unwrap() else {
            panic!("marathon plan should generate with base");
        };
        assert_eq!(plan.weeks.len(), 14);
        assert!(plan.weeks.iter().any(|w| w.down_week));
        assert!(plan.weeks[12].taper_week && plan.weeks[13].taper_week);
        // Long runs >= 75 min carry fueling notes and respect <= 32 km / 3h cap.
        let any_fueling = plan.weeks.iter().flat_map(|w| &w.days).any(|d| d.fueling.is_some());
        assert!(any_fueling);
        for d in plan.weeks.iter().flat_map(|w| &w.days) {
            if d.workout_type == RunWorkoutKind::Long {
                assert!(d.distance_m <= 32_100.0);
                assert!(d.target_sec <= 10_900);
            }
        }
        let race = plan.weeks.last().unwrap().days.iter().find(|d| d.workout_type == RunWorkoutKind::Race).unwrap();
        assert_eq!(race.day_of_week, 6);
        assert_eq!(race.no_heavy_lower_days_after, 5);
    }
}
