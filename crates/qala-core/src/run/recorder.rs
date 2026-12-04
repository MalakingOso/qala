//! The incremental recorder and the batch pipeline built on it. New in R1: the old TS run package had
//! only the batch `processRun`; a foreground service with the screen locked needs live numbers
//! and cue events one fix at a time (docs/android-native.md 5).
//!
//! `push_fix` feeds one raw fix through the causal pipeline (filter, auto-pause clock, guided
//! machine, periodic cues) and returns the events it produced plus a snapshot of the live
//! numbers. One push appends zero to `reanchor_count` points (a re-anchor flushes the buffered
//! fixes that agreed), and each point is processed in order against the prefix ending at it, so
//! the events are exactly what the batch pass produces at that point. `finish` returns the batch
//! [`ProcessedRun`]; [`process_run`] is "push every fix, then finish", so the two cannot drift.
//!
//! Per-push work is O(1) in the track length apart from two binary searches (the 20 s and 30 s
//! pace windows). `finish` is O(n) once: it recomputes pauses, splits and paces over the stored
//! points with the batch functions, which is what makes the result equal to TS's.
//!
//! The guided clock is the causal moving time at each fix (`autopause::causal_moving_sec`), the
//! one decision that differs from the old batch pass (owner, 2026-11-11): a replay of the stored
//! fixes after a process kill gives the same cues. A manual [`Recorder::advance`] is not in the
//! fixes, so recovery must replay the advances too; the phone persists them (phase A2).

use super::autopause::{compute_pauses, AutoPauseOptions, CausalClock, PauseResult, PauseState};
use super::cues::{CueConfig, CueEvent, CueScheduler};
use super::filter::{FilterOptions, FixFilter};
use super::guided::{ExpandedStep, GuidedEvent, GuidedOptions, GuidedRun, StepRemaining};
use super::pace::{average_pace, cue_pace, current_pace, PaceResult};
use super::splits::{compute_splits, SplitOptions};
use super::{FilteredPoint, Fix, PauseInterval, RunError, RunWorkout, Split};
use crate::js::{ser_num, ser_opt_num};
use serde::Serialize;

/// Everything a recorder or a batch run is configured with. All fields default to the documented
/// values; periodic cues are off by default.
#[derive(Debug, Clone, Default)]
pub struct RecorderConfig {
    pub filter: FilterOptions,
    pub autopause: AutoPauseOptions,
    pub splits: SplitOptions,
    /// When present, the guided machine runs over the track.
    pub workout: Option<RunWorkout>,
    pub guided: GuidedOptions,
    pub cues: CueConfig,
}

/// One event for the phone: a guided-workout event or a periodic cue. Serialized as the bare
/// inner object, which carries its own `type`.
#[derive(Debug, Clone, Copy, PartialEq, Serialize)]
#[serde(untagged)]
pub enum RunEvent {
    Guided(GuidedEvent),
    Cue(CueEvent),
}

/// The step in progress and what is left of it.
#[derive(Debug, Clone, Copy, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveStep {
    pub step: ExpandedStep,
    pub remaining: StepRemaining,
}

/// The numbers the Live screen shows, as of the last accepted fix.
#[derive(Debug, Clone, Copy, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Live {
    /// Accepted points so far.
    pub points: usize,
    /// Cumulative filtered distance in metres.
    #[serde(serialize_with = "ser_num")]
    pub dist_m: f64,
    /// Moving seconds as known now (the causal clock): paused time is already taken out.
    #[serde(serialize_with = "ser_num")]
    pub moving_sec: f64,
    /// Seconds from the first to the last accepted fix, pauses included.
    #[serde(serialize_with = "ser_num")]
    pub elapsed_sec: f64,
    /// 20 s window pace, `None` while the window is too short.
    pub current: Option<PaceResult>,
    /// 30 s window pace, the one the cues use.
    pub cue: Option<PaceResult>,
    /// Distance over moving time.
    pub avg: Option<PaceResult>,
    /// True while an auto-pause is in effect.
    pub paused: bool,
    /// The guided step in progress, when a workout is running.
    pub step: Option<LiveStep>,
    /// True once every step of the workout has ended.
    pub workout_complete: bool,
}

/// What one `push_fix` or `advance` returns.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct PushResult {
    pub events: Vec<RunEvent>,
    pub live: Live,
}

/// The processed run: everything the Summary and the engine handoff need.
#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ProcessedRun {
    /// Total filtered distance in metres.
    #[serde(serialize_with = "ser_num")]
    pub distance_m: f64,
    /// Seconds excluding paused intervals.
    #[serde(serialize_with = "ser_num")]
    pub moving_sec: f64,
    /// Seconds from the first to the last accepted fix, pauses included.
    #[serde(serialize_with = "ser_num")]
    pub elapsed_sec: f64,
    /// Mean speed over moving time in m/s (0 when there is none).
    #[serde(serialize_with = "ser_num")]
    pub avg_speed_mps: f64,
    /// 20 s window speed at the last fix, `None` when the window is too short.
    #[serde(serialize_with = "ser_opt_num")]
    pub current_speed_mps: Option<f64>,
    /// 30 s window speed at the last fix.
    #[serde(serialize_with = "ser_opt_num")]
    pub cue_speed_mps: Option<f64>,
    pub splits: Vec<Split>,
    pub paused: Vec<PauseInterval>,
    pub points: Vec<FilteredPoint>,
    /// Guided events in track order (only when a workout was given).
    pub guided_events: Vec<GuidedEvent>,
}

/// The batch summary of a track: pauses, splits, paces. The one place both `process_run` and
/// `Recorder::finish` get their numbers from.
fn summarize(
    points: Vec<FilteredPoint>,
    guided_events: Vec<GuidedEvent>,
    autopause: &AutoPauseOptions,
    splits: &SplitOptions,
) -> ProcessedRun {
    let pauses = if points.len() >= 2 {
        compute_pauses(&points, autopause)
    } else {
        PauseResult {
            paused: Vec::new(),
            moving_sec: 0.0,
            elapsed_sec: 0.0,
        }
    };
    let split_list = compute_splits(&points, splits);
    let cur = current_pace(&points, None);
    let cue = cue_pace(&points, None);
    let avg = match points.last() {
        Some(last) if points.len() >= 2 => average_pace(last.dist_m, pauses.moving_sec),
        _ => None,
    };
    ProcessedRun {
        distance_m: points.last().map_or(0.0, |p| p.dist_m),
        moving_sec: pauses.moving_sec,
        elapsed_sec: pauses.elapsed_sec,
        avg_speed_mps: avg.map_or(0.0, |a| a.speed_mps),
        current_speed_mps: cur.map(|c| c.speed_mps),
        cue_speed_mps: cue.map(|c| c.speed_mps),
        splits: split_list,
        paused: pauses.paused,
        points,
        guided_events,
    }
}

#[derive(Debug, Clone)]
pub struct Recorder {
    filter: FixFilter,
    clock: CausalClock,
    guided: Option<GuidedRun>,
    cues: CueScheduler,
    autopause: AutoPauseOptions,
    splits: SplitOptions,
    /// Every guided event so far, for `finish`.
    guided_events: Vec<GuidedEvent>,
    /// The causal moving clock at the last accepted point.
    last_clock: f64,
    /// When set, the recorder is advancing on an indoor/treadmill timer with no GPS fixes.
    indoor_elapsed: Option<f64>,
    finished: bool,
}

impl Recorder {
    /// Errors on an option the pipeline refuses (`reanchor_count` 0, a workout that expands to
    /// too many steps, a non-positive cue interval).
    pub fn new(cfg: &RecorderConfig) -> Result<Self, RunError> {
        if !cfg.cues.is_valid() {
            return Err(RunError::InvalidOption(
                "cue intervals must be finite and positive".into(),
            ));
        }
        let guided = match &cfg.workout {
            Some(w) => Some(GuidedRun::new(w, &cfg.guided)?),
            None => None,
        };
        Ok(Recorder {
            filter: FixFilter::new(&cfg.filter)?,
            clock: CausalClock::new(&cfg.autopause),
            guided,
            cues: CueScheduler::new(cfg.cues),
            autopause: cfg.autopause,
            splits: cfg.splits,
            guided_events: Vec::new(),
            last_clock: 0.0,
            indoor_elapsed: None,
            finished: false,
        })
    }

    /// Accepted points so far.
    pub fn points(&self) -> &[FilteredPoint] {
        self.filter.points()
    }

    /// The causal moving clock at the last accepted point (0 before the first).
    pub fn moving_sec(&self) -> f64 {
        self.last_clock
    }

    /// Feeds one raw fix and returns the events it produced and the live numbers.
    pub fn push_fix(&mut self, fix: &Fix) -> Result<PushResult, RunError> {
        let mut events = Vec::new();
        self.push_inner(fix, &mut events)?;
        Ok(PushResult {
            events,
            live: self.live(),
        })
    }

    fn push_inner(&mut self, fix: &Fix, events: &mut Vec<RunEvent>) -> Result<(), RunError> {
        if self.finished {
            return Err(RunError::Finished);
        }
        let added = self.filter.push(fix);
        let total = self.filter.points().len();
        for i in total - added..total {
            let points = self.filter.points();
            let p = points[i];
            let moving = self.clock.push(p.t, p.speed_mps);
            self.last_clock = moving;
            if let Some(guided) = self.guided.as_mut() {
                // The 30 s pace as of this point: the prefix ending here, never the future.
                let cue = cue_pace(&points[..=i], Some(p.t));
                for e in guided.update(cue.map(|c| c.speed_mps), p.dist_m, moving) {
                    self.guided_events.push(e);
                    events.push(RunEvent::Guided(e));
                }
            }
            for c in self.cues.update(p.dist_m, moving) {
                events.push(RunEvent::Cue(c));
            }
        }
        Ok(())
    }

    /// Advances an indoor/treadmill run on a monotonic timer (`elapsed_sec` moving seconds,
    /// excluding manual pauses) with no GPS fixes. Runs the guided step machine and periodic time
    /// cues so indoor walk-run and race workouts behave identically to outdoor ones.
    pub fn tick(&mut self, elapsed_sec: f64) -> Result<PushResult, RunError> {
        if self.finished {
            return Err(RunError::Finished);
        }
        if !elapsed_sec.is_finite() || elapsed_sec < 0.0 {
            return Err(RunError::InvalidOption(
                "elapsed_sec must be finite and non-negative".into(),
            ));
        }
        let mut events = Vec::new();
        self.last_clock = self.last_clock.max(elapsed_sec);
        self.indoor_elapsed = Some(self.last_clock);
        if let Some(guided) = self.guided.as_mut() {
            for e in guided.update(None, 0.0, self.last_clock) {
                self.guided_events.push(e);
                events.push(RunEvent::Guided(e));
            }
        }
        for c in self.cues.update(0.0, self.last_clock) {
            events.push(RunEvent::Cue(c));
        }
        Ok(PushResult {
            events,
            live: self.live(),
        })
    }

    /// Ends the current guided step by hand (a step with no distance or time, or a skip). Uses
    /// the last point's distance and the causal clock, never wall time. Before the first accepted
    /// fix (or first indoor tick), with no workout, or after the workout is complete, it does
    /// nothing.
    pub fn advance(&mut self) -> Result<PushResult, RunError> {
        if self.finished {
            return Err(RunError::Finished);
        }
        let mut events = Vec::new();
        let dist_m = self
            .filter
            .points()
            .last()
            .map(|p| p.dist_m)
            .or_else(|| self.indoor_elapsed.map(|_| 0.0));
        if let (Some(guided), Some(d)) = (self.guided.as_mut(), dist_m) {
            for e in guided.advance(d, self.last_clock) {
                self.guided_events.push(e);
                events.push(RunEvent::Guided(e));
            }
        }
        Ok(PushResult {
            events,
            live: self.live(),
        })
    }

    /// The live numbers as of the last accepted fix (or last indoor tick).
    pub fn live(&self) -> Live {
        let points = self.filter.points();
        let (Some(first), Some(last)) = (points.first(), points.last()) else {
            if let Some(t) = self.indoor_elapsed {
                let step = self.guided.as_ref().and_then(|g| {
                    let step = *g.current_step()?;
                    let remaining = g.remaining(0.0, t)?;
                    Some(LiveStep { step, remaining })
                });
                return Live {
                    points: 0,
                    dist_m: 0.0,
                    moving_sec: t,
                    elapsed_sec: t,
                    current: None,
                    cue: None,
                    avg: None,
                    paused: false,
                    step,
                    workout_complete: self.guided.as_ref().is_some_and(GuidedRun::complete),
                };
            }
            return Live {
                points: 0,
                dist_m: 0.0,
                moving_sec: 0.0,
                elapsed_sec: 0.0,
                current: None,
                cue: None,
                avg: None,
                paused: false,
                step: None,
                workout_complete: self.guided.as_ref().is_some_and(GuidedRun::complete),
            };
        };
        let step = self.guided.as_ref().and_then(|g| {
            let step = *g.current_step()?;
            let remaining = g.remaining(last.dist_m, self.last_clock)?;
            Some(LiveStep { step, remaining })
        });
        Live {
            points: points.len(),
            dist_m: last.dist_m,
            moving_sec: self.last_clock,
            elapsed_sec: last.t - first.t,
            current: current_pace(points, None),
            cue: cue_pace(points, None),
            avg: average_pace(last.dist_m, self.last_clock),
            paused: self.clock.state() == PauseState::Paused,
            step,
            workout_complete: self.guided.as_ref().is_some_and(GuidedRun::complete),
        }
    }

    /// Closes the run and returns the batch result over everything pushed. Calling it again gives
    /// the same result; pushing after it is an error.
    pub fn finish(&mut self) -> Result<ProcessedRun, RunError> {
        self.finished = true;
        if self.filter.points().is_empty() {
            if let Some(t) = self.indoor_elapsed {
                return Ok(ProcessedRun {
                    distance_m: 0.0,
                    moving_sec: t,
                    elapsed_sec: t,
                    avg_speed_mps: 0.0,
                    current_speed_mps: None,
                    cue_speed_mps: None,
                    splits: Vec::new(),
                    paused: Vec::new(),
                    points: Vec::new(),
                    guided_events: self.guided_events.clone(),
                });
            }
        }
        Ok(summarize(
            self.filter.points().to_vec(),
            self.guided_events.clone(),
            &self.autopause,
            &self.splits,
        ))
    }
}

/// The full pipeline over raw fixes in arrival order: push every fix, then finish. Distance sums
/// Vincenty segments on the filtered track; moving time excludes auto-paused intervals; splits
/// interpolate boundary crossings on the fix clock; guided steps advance on the causal moving
/// clock with the 30 s cue pace.
pub fn process_run(fixes: &[Fix], cfg: &RecorderConfig) -> Result<ProcessedRun, RunError> {
    let mut rec = Recorder::new(cfg)?;
    let mut sink = Vec::new();
    for fix in fixes {
        sink.clear();
        rec.push_inner(fix, &mut sink)?;
    }
    rec.finish()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::run::{WorkoutStep, WorkoutStepKind};

    fn fix(i: usize, speed: f64) -> Fix {
        Fix {
            t: i as f64,
            lat: 47.6062 + (speed * i as f64) / 111319.49,
            lon: -122.3321,
            acc: 3.0,
            hr: None,
            cad: None,
            ele: None,
        }
    }

    #[test]
    fn lifecycle_edges_and_config_validation() {
        let mut rec = Recorder::new(&RecorderConfig::default()).unwrap();
        let live = rec.live();
        assert_eq!((live.points, live.dist_m, live.moving_sec), (0, 0.0, 0.0));
        assert!(live.current.is_none() && live.step.is_none() && !live.paused);
        assert!(rec.advance().unwrap().events.is_empty());

        rec.push_fix(&fix(0, 3.0)).unwrap();
        let run = rec.finish().unwrap();
        assert_eq!(rec.finish().unwrap(), run);
        assert_eq!(rec.push_fix(&fix(1, 3.0)), Err(RunError::Finished));
        assert_eq!(rec.advance(), Err(RunError::Finished));

        assert!(Recorder::new(&RecorderConfig {
            filter: FilterOptions { reanchor_count: Some(0), ..Default::default() },
            ..Default::default()
        }).is_err());
        assert!(Recorder::new(&RecorderConfig {
            cues: CueConfig { every_dist_m: Some(-1.0), every_sec: None },
            ..Default::default()
        }).is_err());
    }

    #[test]
    fn periodic_cues_do_not_change_process_run() {
        let step = |kind, seconds| WorkoutStep {
            kind, distance_m: None, seconds, target_mps: None,
            pace_lo_mps: None, pace_hi_mps: None, hr_zone: None, repeat: None, intensity: None,
        };
        let workout = RunWorkout { steps: vec![step(WorkoutStepKind::Warmup, Some(20.0)), step(WorkoutStepKind::Cooldown, None)] };
        let cfg = RecorderConfig {
            workout: Some(workout.clone()),
            cues: CueConfig { every_dist_m: Some(100.0), every_sec: Some(40.0) },
            ..Default::default()
        };
        let plain = RecorderConfig { workout: Some(workout), ..Default::default() };
        let fixes: Vec<Fix> = (0..120).map(|i| fix(i, 3.0)).collect();
        assert_eq!(process_run(&fixes, &cfg).unwrap(), process_run(&fixes, &plain).unwrap());
        let mut rec = Recorder::new(&cfg).unwrap();
        let cues: usize = fixes.iter().map(|f| {
            rec.push_fix(f).unwrap().events.iter().filter(|e| matches!(e, RunEvent::Cue(_))).count()
        }).sum();
        assert_eq!(cues, 5);
    }

    #[test]
    fn indoor_tick_drives_walk_run_without_gps_fixes() {
        use crate::run::StepIntensity;
        let step = |kind, seconds| WorkoutStep {
            kind,
            distance_m: None,
            seconds: Some(seconds),
            target_mps: None,
            pace_lo_mps: None,
            pace_hi_mps: None,
            hr_zone: None,
            repeat: None,
            intensity: Some(StepIntensity::Conversational),
        };
        let workout = RunWorkout {
            steps: vec![
                step(WorkoutStepKind::Warmup, 10.0),
                step(WorkoutStepKind::Work, 10.0),
                step(WorkoutStepKind::Walk, 10.0),
            ],
        };
        let mut rec = Recorder::new(&RecorderConfig {
            workout: Some(workout),
            ..Default::default()
        })
        .unwrap();
        let r0 = rec.tick(0.0).unwrap();
        assert_eq!(r0.live.step.unwrap().step.step.kind, WorkoutStepKind::Warmup);
        let r1 = rec.tick(10.0).unwrap();
        assert_eq!(r1.live.step.unwrap().step.step.kind, WorkoutStepKind::Work);
        let r2 = rec.tick(20.0).unwrap();
        assert_eq!(r2.live.step.unwrap().step.step.kind, WorkoutStepKind::Walk);
        let r3 = rec.tick(30.0).unwrap();
        assert!(r3.live.workout_complete);
        let done = rec.finish().unwrap();
        assert_eq!(done.moving_sec, 30.0);
        assert_eq!(done.elapsed_sec, 30.0);
        assert_eq!(done.distance_m, 0.0);
        assert!(done.points.is_empty());
        assert!(done.guided_events.iter().any(|e| matches!(e, GuidedEvent::WorkoutComplete)));
    }
}
