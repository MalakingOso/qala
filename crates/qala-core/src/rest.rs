//! How long to rest after a set (PLAN 6.6, DECISIONS D32). Pure: no clock, no storage.
//!
//! The rest is the program's own, or a base for the lift's class and rep range when it names none, plus the adjustments the
//! set earned (effort, a miss, a late set or rep drift, low readiness), rounded to 15 s. A base of ours is kept inside the
//! class's range; a program's rest is never raised to it. The result carries reason codes and numbers, never prose: the app
//! words each row of the "Why" ledger. Nothing is learned from the rests taken (S71).
//!
//! The class's top is a cap the rows are summed against, in order: a row that crosses it counts only the part that fit and the
//! rows after it count nothing (`applied`), so the applied rows always add up to the rest. A program's own rest raises the cap
//! for its lift, up to [HARD_CAP]. The plan also says whether the set was a grind and whether the load should come down.

use serde::{Deserialize, Serialize};

use crate::js::js_round;

/// What a lift is for, which sets its base rest: the lifter's main lifts, one-muscle isolation work, everything else.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RestClass {
    Main,
    Secondary,
    Isolation,
}

/// The first work set of the exercise today, which later sets are compared with for drift.
#[derive(Debug, Clone, Copy, PartialEq, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FirstSet {
    pub reps: f64,
    pub rpe: Option<f64>,
    pub weight: Option<f64>,
}

#[derive(Debug, Clone, PartialEq, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RestInput {
    pub class: RestClass,
    /// The reps the set asked for: at 6 or fewer the lift counts as strength work, above as hypertrophy.
    pub target_reps: f64,
    pub logged_reps: f64,
    pub logged_rpe: Option<f64>,
    pub target_rpe: Option<f64>,
    /// 1-based number of the set just logged.
    #[serde(default = "one")]
    pub set_number: u32,
    #[serde(default)]
    pub amrap: bool,
    /// The bottom of the set's rep range (8 on an 8-12 set), when it has one: fewer reps than this is a miss.
    #[serde(default)]
    pub min_reps: Option<f64>,
    /// The work set before this one in the exercise was a grind, and the exercise's load was already lowered today.
    #[serde(default)]
    pub prev_grind: bool,
    #[serde(default)]
    pub lowered: bool,
    /// The program's own rest for the set, when it names one: it replaces the table's base.
    pub explicit_base: Option<i32>,
    /// The load of the set just logged, and the exercise's first work set today (rep drift needs both at one load).
    pub weight: Option<f64>,
    pub first: Option<FirstSet>,
    /// Today's readiness: the worst soreness (1 to 4) on the lift's target muscles, the check-in's recovery score
    /// (0 to 10), and the engine's local fatigue (0 to 1) for those muscles. Any may be absent.
    pub soreness: Option<u8>,
    pub prs: Option<f64>,
    pub fatigue_local: Option<f64>,
}

fn one() -> u32 {
    1
}

/// Why a row of the ledger is there. The app words each one from its numbers.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum RestCode {
    RestBaseProgram,
    RestBaseMainHeavy,
    RestBaseMain,
    RestBaseSecond,
    RestBaseIsolation,
    /// A grind or a miss at RPE 9.5 and up: `value` is the logged RPE.
    RestFailure,
    /// Effort over or under the target: `value` is the logged RPE, `other` the target.
    RestEffortHigh,
    RestEffortLow,
    /// Reps short of the target: `value` is the target.
    RestRepsShort,
    /// Set 4 or later of a heavy main lift: `value` is the set number.
    RestLateSet,
    /// Reps or RPE slipped against the first set at the same load.
    RestDrift,
    RestLowReadiness,
    /// Rounded to 15 s.
    RestRound,
    /// Raised to the class's shortest rest: `value` is that rest in seconds.
    RestFloor,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct RestRow {
    pub code: RestCode,
    /// What the row asks for.
    pub seconds: i32,
    /// The part of it that fit under the cap: less than `seconds` when the row crossed the cap, 0 when it came after it.
    pub applied: i32,
    pub value: Option<f64>,
    pub other: Option<f64>,
}

/// What a grind asks of the load of the sets still to come.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum AutoregAction {
    /// Lower the remaining sets by `percent`, rounded down to loadable plates.
    Lower,
    /// Drop the remaining sets of the exercise.
    DropRemaining,
}

/// Why the load steps in: the rest would have run past the cap, or two work sets in a row were grinds.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub enum AutoregWhy {
    CapOverflow,
    TwoInARow,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
pub struct Autoreg {
    pub action: AutoregAction,
    /// 5 or 10 for [AutoregAction::Lower], 0 for a drop.
    pub percent: u32,
    pub why: AutoregWhy,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct RestPlan {
    pub seconds: i32,
    pub base: i32,
    /// The sum of the adjustments.
    pub adjust: i32,
    pub rows: Vec<RestRow>,
    /// The set was a grind: RPE 9.5 or more, or reps under the bottom of the range with no lower RPE logged. Never for an AMRAP.
    pub grind: bool,
    pub autoreg: Option<Autoreg>,
}

struct Cell {
    base: i32,
    min: i32,
    max: i32,
}

fn cell(strength: bool, class: RestClass) -> Cell {
    let (base, min, max) = match (class, strength) {
        (RestClass::Main, true) => (180, 120, 300),
        (RestClass::Main, false) => (150, 90, 240),
        (RestClass::Secondary, true) => (150, 90, 240),
        (RestClass::Secondary, false) => (120, 90, 180),
        (RestClass::Isolation, _) => (90, 60, 150),
    };
    Cell { base, min, max }
}

/// Seconds to the nearest 15, halves up.
pub fn round15(seconds: f64) -> i32 {
    (js_round(seconds / 15.0) * 15.0) as i32
}

/// No rest is planned past this, whatever the program asks for.
pub const HARD_CAP: i32 = 300;

fn base_code(class: RestClass, strength: bool, explicit: bool) -> RestCode {
    match (explicit, class, strength) {
        (true, _, _) => RestCode::RestBaseProgram,
        (_, RestClass::Main, true) => RestCode::RestBaseMainHeavy,
        (_, RestClass::Main, false) => RestCode::RestBaseMain,
        (_, RestClass::Secondary, _) => RestCode::RestBaseSecond,
        (_, RestClass::Isolation, _) => RestCode::RestBaseIsolation,
    }
}

/// The rows of the ledger, summed against the cap as they come.
struct Ledger {
    rows: Vec<RestRow>,
    sum: i32,
    cap: i32,
}

impl Ledger {
    /// Adds a row asking for [seconds]; what counts is the part that fits under the cap (a cut is always taken in full).
    /// Returns what counted.
    fn add(&mut self, code: RestCode, seconds: i32, value: Option<f64>, other: Option<f64>) -> i32 {
        let applied = if seconds > 0 { seconds.min((self.cap - self.sum).max(0)) } else { seconds };
        self.sum += applied;
        self.rows.push(RestRow { code, seconds, applied, value, other });
        applied
    }
}

/// Whether the set was a grind, and whether it also missed its reps.
fn grind_of(input: &RestInput) -> (bool, bool) {
    if input.amrap {
        return (false, false);
    }
    let missed = input.logged_reps < input.min_reps.unwrap_or(input.target_reps);
    let hard = input.logged_rpe.is_some_and(|r| r >= 9.5);
    // A miss with no RPE counts as RPE 10; a miss with a lower RPE logged was just a short set.
    (hard || (missed && input.logged_rpe.is_none()), missed)
}

/// The rest after a set.
pub fn plan_rest(input: &RestInput) -> RestPlan {
    let strength = input.target_reps <= 6.0;
    let cell = cell(strength, input.class);
    let cap = input.explicit_base.map_or(cell.max, |e| cell.max.max(e)).min(HARD_CAP);
    let base = input.explicit_base.unwrap_or(cell.base).min(cap);
    let mut ledger = Ledger { rows: vec![], sum: 0, cap };
    ledger.add(base_code(input.class, strength, input.explicit_base.is_some()), base, None, None);

    let mut adjust = 0;
    let rpe = input.logged_rpe;
    let failed = rpe.is_some_and(|r| r >= 10.0 || (input.logged_reps < input.target_reps && !input.amrap && r >= 9.5));
    if failed {
        let a = if input.class == RestClass::Isolation { 30 } else { 60 };
        adjust += ledger.add(RestCode::RestFailure, a, rpe, None);
    } else if let (Some(r), Some(t)) = (rpe, input.target_rpe) {
        let e = (30.0 * (r - t)).clamp(-30.0, 45.0) as i32;
        if e != 0 {
            adjust += ledger.add(if e > 0 { RestCode::RestEffortHigh } else { RestCode::RestEffortLow }, e, Some(r), Some(t));
        }
    }
    if !failed && !input.amrap && input.logged_reps < input.target_reps {
        adjust += ledger.add(RestCode::RestRepsShort, 30, Some(input.target_reps), None);
    }

    // Session fatigue is the larger of a late set on a heavy lift and drift against the first set, not the sum.
    if strength && input.class == RestClass::Main && input.set_number >= 4 {
        adjust += ledger.add(RestCode::RestLateSet, 30, Some(input.set_number as f64), None);
    } else if drifted(input, strength) {
        adjust += ledger.add(RestCode::RestDrift, 30, None, None);
    }

    let tired = input.soreness == Some(4) || input.prs.is_some_and(|p| p <= 4.0) || input.fatigue_local.is_some_and(|f| f >= 0.7);
    if tired {
        adjust += ledger.add(RestCode::RestLowReadiness, 30, None, None);
    }

    let overflow = ledger.rows.iter().any(|r| r.applied < r.seconds);
    let total = ledger.sum;
    // Rounded up past the cap goes back to it; below the shortest rest goes up to that, which a program's shorter rest lowers.
    let rounded = round15(total as f64).min(cap);
    if rounded != total {
        ledger.add(RestCode::RestRound, rounded - total, None, None);
    }
    let floor = input.explicit_base.map_or(cell.min, |e| e.min(cell.min));
    let seconds = rounded.max(floor);
    if seconds != rounded {
        ledger.add(RestCode::RestFloor, seconds - rounded, Some(floor as f64), None);
    }

    let (grind, missed) = grind_of(input);
    let autoreg = (grind && (overflow || input.prev_grind)).then(|| {
        let why = if overflow { AutoregWhy::CapOverflow } else { AutoregWhy::TwoInARow };
        if input.lowered {
            Autoreg { action: AutoregAction::DropRemaining, percent: 0, why }
        } else {
            let hard = missed || rpe.is_none_or(|r| r >= 10.0);
            Autoreg { action: AutoregAction::Lower, percent: if hard { 10 } else { 5 }, why }
        }
    });
    RestPlan { seconds, base, adjust, rows: ledger.rows, grind, autoreg }
}

/// Reps fell 20% or more against the first set at the same load (hypertrophy), or RPE rose a full point (strength).
fn drifted(input: &RestInput, strength: bool) -> bool {
    let Some(first) = input.first else { return false };
    if input.set_number < 2 || first.weight != input.weight {
        return false;
    }
    if strength {
        matches!((input.logged_rpe, first.rpe), (Some(now), Some(then)) if now - then >= 1.0)
    } else {
        // Compared as reps lost, so 8 against 10 is exactly the 20% line, not 0.19999999999999996 of it.
        first.reps > 0.0 && first.reps - input.logged_reps >= 0.20 * first.reps - 1e-9
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn input(class: RestClass, target_reps: f64, logged_reps: f64) -> RestInput {
        RestInput {
            class, target_reps, logged_reps,
            logged_rpe: None, target_rpe: None, set_number: 1, amrap: false, min_reps: None,
            prev_grind: false, lowered: false, explicit_base: None, weight: Some(100.0),
            first: None, soreness: None, prs: None, fatigue_local: None,
        }
    }

    fn codes(p: &RestPlan) -> Vec<RestCode> { p.rows.iter().map(|r| r.code).collect() }

    #[test]
    fn base_effort_failure_and_short_reps() {
        let p = plan_rest(&input(RestClass::Main, 5.0, 5.0));
        assert_eq!((p.seconds, p.base, codes(&p)), (180, 180, vec![RestCode::RestBaseMainHeavy]));
        assert_eq!(plan_rest(&input(RestClass::Secondary, 10.0, 10.0)).seconds, 120);
        assert_eq!(plan_rest(&input(RestClass::Isolation, 12.0, 12.0)).seconds, 90);

        let hard = plan_rest(&RestInput { logged_rpe: Some(9.0), target_rpe: Some(8.0), ..input(RestClass::Main, 5.0, 5.0) });
        assert_eq!((hard.seconds, hard.rows.iter().map(|r| r.applied).sum::<i32>()), (210, 210));
        assert_eq!(plan_rest(&RestInput { logged_rpe: Some(6.0), target_rpe: Some(8.0), ..input(RestClass::Main, 5.0, 5.0) }).seconds, 150);

        let fail = plan_rest(&RestInput { logged_rpe: Some(10.0), target_rpe: Some(8.0), ..input(RestClass::Main, 5.0, 5.0) });
        assert_eq!((fail.seconds, codes(&fail)), (240, vec![RestCode::RestBaseMainHeavy, RestCode::RestFailure]));
        assert_eq!(plan_rest(&RestInput { logged_rpe: Some(10.0), ..input(RestClass::Isolation, 12.0, 12.0) }).seconds, 120);

        let short = input(RestClass::Secondary, 10.0, 8.0);
        assert_eq!(plan_rest(&short).seconds, 150);
        assert!(codes(&plan_rest(&short)).contains(&RestCode::RestRepsShort));
        assert_eq!(plan_rest(&RestInput { amrap: true, ..short }).seconds, 120);
        let grind = RestInput { logged_rpe: Some(10.0), set_number: 5, ..input(RestClass::Main, 3.0, 3.0) };
        assert_eq!(plan_rest(&grind).seconds, 270);
        assert_eq!(plan_rest(&RestInput { soreness: Some(4), ..grind }).seconds, 300);
    }

    #[test]
    fn late_set_drift_and_low_readiness() {
        assert_eq!(plan_rest(&RestInput { set_number: 4, ..input(RestClass::Main, 5.0, 5.0) }).seconds, 210);
        let first = FirstSet { reps: 10.0, rpe: Some(7.0), weight: Some(100.0) };
        assert!(codes(&plan_rest(&RestInput { first: Some(first), set_number: 3, ..input(RestClass::Secondary, 10.0, 8.0) })).contains(&RestCode::RestDrift));
        assert!(codes(&plan_rest(&RestInput { logged_rpe: Some(8.0), first: Some(FirstSet { reps: 5.0, rpe: Some(7.0), weight: Some(100.0) }), set_number: 3, ..input(RestClass::Secondary, 5.0, 5.0) })).contains(&RestCode::RestDrift));
        assert!(!codes(&plan_rest(&RestInput { first: Some(FirstSet { weight: Some(90.0), ..first }), set_number: 3, ..input(RestClass::Secondary, 10.0, 8.0) })).contains(&RestCode::RestDrift));
        let both = plan_rest(&RestInput { set_number: 4, first: Some(FirstSet { reps: 5.0, rpe: Some(7.0), weight: Some(100.0) }), logged_rpe: Some(8.5), target_rpe: Some(8.5), ..input(RestClass::Main, 5.0, 5.0) });
        assert_eq!((both.adjust, codes(&both)), (30, vec![RestCode::RestBaseMainHeavy, RestCode::RestLateSet]));

        let base = input(RestClass::Secondary, 10.0, 10.0);
        for tired in [
            RestInput { soreness: Some(4), ..base.clone() },
            RestInput { prs: Some(4.0), ..base.clone() },
            RestInput { fatigue_local: Some(0.7), ..base.clone() },
        ] {
            let p = plan_rest(&tired);
            assert_eq!(p.seconds, 150);
            assert!(codes(&p).contains(&RestCode::RestLowReadiness));
        }
        assert_eq!(plan_rest(&RestInput { soreness: Some(3), prs: Some(7.0), fatigue_local: Some(0.69), ..base }).seconds, 120);
    }

    #[test]
    fn program_rest_ceiling_floor_and_autoregulation() {
        let iso = plan_rest(&RestInput { explicit_base: Some(240), ..input(RestClass::Isolation, 12.0, 12.0) });
        assert_eq!((iso.seconds, iso.base, codes(&iso)), (240, 240, vec![RestCode::RestBaseProgram]));
        let top = plan_rest(&RestInput { explicit_base: Some(300), logged_rpe: Some(10.0), ..input(RestClass::Main, 5.0, 5.0) });
        assert_eq!(top.seconds, 300);
        assert_eq!(top.rows.iter().map(|r| (r.seconds, r.applied)).collect::<Vec<_>>(), vec![(300, 300), (60, 0)]);
        assert_eq!(top.autoreg.map(|a| (a.action, a.percent, a.why)), Some((AutoregAction::Lower, 10, AutoregWhy::CapOverflow)));
        assert_eq!(plan_rest(&RestInput { explicit_base: Some(270), logged_rpe: Some(10.0), ..input(RestClass::Main, 5.0, 5.0) }).rows[1].applied, 30);
        let short = plan_rest(&RestInput { explicit_base: Some(60), ..input(RestClass::Main, 5.0, 5.0) });
        assert_eq!((short.seconds, codes(&short)), (60, vec![RestCode::RestBaseProgram]));

        let rpe = |r: f64| RestInput { logged_rpe: Some(r), ..input(RestClass::Main, 5.0, 5.0) };
        let again = |r: RestInput| RestInput { prev_grind: true, ..r };
        assert!(plan_rest(&rpe(10.0)).autoreg.is_none() && plan_rest(&rpe(10.0)).grind);
        assert_eq!(plan_rest(&again(rpe(9.5))).autoreg.map(|a| a.percent), Some(5));
        assert_eq!(plan_rest(&again(rpe(10.0))).autoreg.map(|a| a.percent), Some(10));
        let miss = RestInput { min_reps: Some(5.0), ..input(RestClass::Main, 5.0, 4.0) };
        assert!(plan_rest(&miss).grind && plan_rest(&again(miss.clone())).autoreg.map(|a| a.percent) == Some(10));
        assert_eq!(plan_rest(&RestInput { lowered: true, ..again(rpe(10.0)) }).autoreg.map(|a| (a.action, a.percent)), Some((AutoregAction::DropRemaining, 0)));
        assert!(!plan_rest(&RestInput { min_reps: Some(8.0), ..input(RestClass::Secondary, 12.0, 10.0) }).grind);
        assert!(!plan_rest(&RestInput { logged_rpe: Some(8.0), ..miss.clone() }).grind);
        assert!(!plan_rest(&RestInput { amrap: true, logged_rpe: Some(10.0), ..miss }).grind);
    }

}
