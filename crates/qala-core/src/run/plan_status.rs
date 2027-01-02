//! Progress through a structured run plan: which week is current given the logged runs, skips,
//! availability and outcomes, and the next scheduled run.

use super::plan::{monday_weekday, week_start_days, PlannedRunDay, StructuredRunPlan, WeekAdvanceRule};
use crate::availability::{reason_on, shifts_plan, Availability, DaySkip};
use crate::time::{date_key_from_days, days_from_date_key, TimeError};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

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
        let Some(day) = week.days.iter().find(|r| r.day_of_week == wd) else {
            continue;
        };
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
