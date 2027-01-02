//! The one estimated-1RM rule (docs/PLAN.md 6.2), used by the engine and by the phone's screens.
//!
//! Epley on reps to failure: `load × (1 + (reps + RIR) / 30)`. Only a logged RPE counts; a
//! program's target RPE is a prescription, not a measured effort.

use super::state::SetLog;

/// The 1RM one set implies, or `None` when it says too little about a max: no load, under one rep,
/// or more than ten reps to failure. RIR is `10 - rpe` for a logged RPE of 7 or more and 0
/// otherwise, and a single at RPE 9.5 or more is the load.
pub fn e1rm(load: f64, reps: f64, rpe: Option<f64>) -> Option<f64> {
    if !(load > 0.0 && reps >= 1.0) {
        return None;
    }
    if reps == 1.0 && rpe.is_some_and(|rpe| rpe >= 9.5) {
        return Some(load);
    }
    let rir = rpe.filter(|&rpe| rpe >= 7.0).map_or(0.0, |rpe| (10.0 - rpe).max(0.0));
    let to_failure = reps + rir;
    if to_failure > 10.0 {
        None
    } else if to_failure == 1.0 {
        Some(load)
    } else {
        Some(load * (1.0 + to_failure / 30.0))
    }
}

/// An e1RM taken from one set.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct E1rmObservation {
    pub e1rm: f64,
    /// Tested 1RM: observation noise is one quarter of an e1RM's.
    pub tested: bool,
}

/// [`e1rm`] for a logged set. A test or meet attempt, or a single at RPE 9.5 or more, is a tested 1RM.
pub fn observe_set(s: &SetLog) -> Option<E1rmObservation> {
    if !s.completed {
        return None;
    }
    if s.tested1rm || (s.r == 1.0 && s.rpe.is_some_and(|rpe| rpe >= 9.5)) {
        return Some(E1rmObservation { e1rm: s.w, tested: true });
    }
    e1rm(s.w, s.r, s.rpe).map(|e1rm| E1rmObservation { e1rm, tested: false })
}

/// `bestObservation`: the highest e1RM over the working sets (warmups skipped), ties keep the
/// first. `tested` is that set's flag.
pub fn best_observation(sets: &[SetLog]) -> Option<E1rmObservation> {
    let mut best: Option<E1rmObservation> = None;
    for s in sets {
        if s.warmup {
            continue;
        }
        if let Some(o) = observe_set(s) {
            if best.is_none_or(|b| o.e1rm > b.e1rm) {
                best = Some(o);
            }
        }
    }
    best
}

#[cfg(test)]
mod tests {
    use super::e1rm;

    #[test]
    fn one_rule_from_logged_effort() {
        // 5 reps at RPE 8 is 7 to failure.
        assert_eq!(e1rm(100.0, 5.0, Some(8.0)), Some(100.0 * (1.0 + 7.0 / 30.0)));
        // Unlogged, or logged below 7, counts the reps alone.
        assert_eq!(e1rm(100.0, 5.0, None), e1rm(100.0, 5.0, Some(6.0)));
        assert_eq!(e1rm(150.0, 1.0, None), Some(150.0));
        assert_eq!(e1rm(200.0, 1.0, Some(9.5)), Some(200.0));
        // More than ten to failure says nothing.
        assert_eq!(e1rm(100.0, 9.0, Some(8.0)), None);
        assert_eq!(e1rm(100.0, 11.0, None), None);
    }
}
