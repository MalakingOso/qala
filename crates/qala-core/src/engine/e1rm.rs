//! e1RM observation rules: the deleted TS `engine/e1rm.ts` and `rtsTable.ts`.
//!
//! Epley tracks the RTS RPE table within 2% from 2 to 10 reps; Brzycki runs away above 10.
//! The RTS table is an unverified third-party reproduction (see the TS header); no cell is
//! flagged for the rule-3 fallback yet.

use super::state::SetLog;
use crate::js::js_is_integer;

/// Cells that failed the 1 point spot-check and must use rule 3, as `"rpe:reps"` keys. Empty
/// until the pre-ship check is done.
const RTS_FLAGGED_CELLS: [&str; 0] = [];

/// Rows: RPE 10 down to 6 in 0.5 steps; columns: reps 1..=6.
const ROWS: [(f64, [f64; 6]); 9] = [
    (10.0, [100.0, 95.5, 92.2, 89.2, 86.3, 83.7]),
    (9.5, [97.8, 93.9, 90.7, 87.8, 85.0, 82.4]),
    (9.0, [95.5, 92.2, 89.2, 86.3, 83.7, 81.1]),
    (8.5, [93.9, 90.7, 87.8, 85.0, 82.4, 79.9]),
    (8.0, [92.2, 89.2, 86.3, 83.7, 81.1, 78.6]),
    (7.5, [90.7, 87.8, 85.0, 82.4, 79.9, 77.4]),
    (7.0, [89.2, 86.3, 83.7, 81.1, 78.6, 76.2]),
    (6.5, [87.8, 85.0, 82.4, 79.9, 77.4, 75.1]),
    (6.0, [86.3, 83.7, 81.1, 78.6, 76.2, 73.9]),
];

/// `isRtsCellFlagged`: whether `(rpe, reps)` is on the flagged list.
pub fn is_rts_cell_flagged(rpe: f64, reps: f64) -> bool {
    let key = format!("{rpe}:{reps}");
    RTS_FLAGGED_CELLS.contains(&key.as_str())
}

/// Result of an RTS table lookup.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct RtsLookup {
    /// %1RM value, or `None` when reps or RPE are outside the table.
    pub pct: Option<f64>,
    /// False for every cell until the pre-ship second-source check passes.
    pub verified: bool,
    /// True when the caller must use rule 3 (Epley) instead of this cell.
    pub use_rule3_fallback: bool,
}

/// `rtsLookup`: %1RM for whole reps 1..=6 and an RPE on the table (6 to 10 in halves).
pub fn rts_lookup(reps: f64, rpe: f64) -> RtsLookup {
    let off_table = RtsLookup {
        pct: None,
        verified: false,
        use_rule3_fallback: true,
    };
    if !js_is_integer(reps) || !(1.0..=6.0).contains(&reps) {
        return off_table;
    }
    let Some((_, pcts)) = ROWS.iter().find(|(r, _)| (r - rpe).abs() < 1e-9) else {
        return off_table;
    };
    let pct = pcts[reps as usize - 1];
    RtsLookup {
        pct: Some(pct),
        verified: false,
        use_rule3_fallback: is_rts_cell_flagged(rpe, reps),
    }
}

/// An e1RM taken from one set.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct E1rmObservation {
    pub e1rm: f64,
    /// Tested 1RM: observation noise is one quarter of an e1RM's.
    pub tested: bool,
}

fn rir_of(rpe: f64) -> f64 {
    10.0 - rpe
}

/// `observeSet`: the e1RM implied by one set, or `None` when the set carries no usable signal.
pub fn observe_set(s: &SetLog) -> Option<E1rmObservation> {
    if !s.completed {
        return None;
    }
    // Rule 1: singles at RPE >= 9.5, or a flagged test or meet attempt.
    if s.tested1rm || (s.r == 1.0 && s.rpe.is_some_and(|rpe| rpe >= 9.5)) {
        return Some(E1rmObservation {
            e1rm: s.w,
            tested: true,
        });
    }
    // Rule 2: RPE logged and reps + RIR <= 10.
    if let Some(rpe) = s.rpe {
        let total = s.r + rir_of(rpe);
        if total <= 10.0 {
            let look = rts_lookup(s.r, rpe);
            if let Some(pct) = look.pct {
                if !look.use_rule3_fallback {
                    return Some(E1rmObservation {
                        e1rm: (s.w / pct) * 100.0,
                        tested: false,
                    });
                }
            }
            // Flagged cell or off-table RPE: fall through to rule 3 (PLAN 6.2).
        } else {
            // reps + RIR > 10 with an RPE: no observation (rule 4 logic). Written as an else
            // branch so a NaN total lands here, as in TS.
            return None;
        }
        if s.r > 10.0 {
            return None;
        }
        let rir_est = rir_of(rpe);
        if s.r + rir_est == 1.0 {
            return Some(E1rmObservation {
                e1rm: s.w,
                tested: false,
            });
        }
        return Some(E1rmObservation {
            e1rm: s.w * (1.0 + (s.r + rir_est) / 30.0),
            tested: false,
        });
    }
    // Rule 3: no RPE, reps <= 10.
    if s.r <= 10.0 {
        let rir_est = match s.target_rpe {
            Some(t) => 10.0 - t,
            None => 0.0,
        };
        if s.r + rir_est == 1.0 {
            return Some(E1rmObservation {
                e1rm: s.w,
                tested: false,
            });
        }
        return Some(E1rmObservation {
            e1rm: s.w * (1.0 + (s.r + rir_est) / 30.0),
            tested: false,
        });
    }
    // Rule 4: reps > 10 gives no observation (rep-range PRs only).
    None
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

