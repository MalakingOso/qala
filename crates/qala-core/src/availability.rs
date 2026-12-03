//! Availability: skipped days and training status. Port of `packages/engine/availability.ts`.
//!
//! Pure date-key logic. A day is a local `YYYY-MM-DD` key, spans are inclusive, and keys are
//! compared as strings (which sorts like dates for four-digit years). Skipped days log no
//! session, so fatigue decay and the no-guilt rule (a skip is never a miss) need nothing here.
//!
//! The TS `todayKey(now)` reads the clock and is not ported. [`today_key`] takes the instant and
//! the UTC offset from the caller instead.
//!
//! JS truthiness is kept where the TS relies on it: an empty `since`, `until` or `muscle` string
//! counts as absent, exactly like `""` does in `!a.since` and `a.until &&`.

use serde::{Deserialize, Serialize};

/// Add calendar days to a `YYYY-MM-DD` key (UTC math, DST-safe): `addDaysKey` in TS. A malformed
/// key comes back unchanged; use [`try_add_days_key`] to see the error.
pub use crate::time::{add_days_key, try_add_days_key};

/// The engine's check-in (`prs` 0 to 10, soreness 1 to 4 per muscle id), the type
/// [`apply_injury_to_checkin`] reads and returns.
pub use crate::engine::state::Checkin;

/// Why a training day is off. Vacation and sick shift the plan out; a break or a scheduling
/// conflict rests in place; an injured day guards one muscle.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum SkipReason {
    Break,
    Vacation,
    Sick,
    Injured,
    Scheduling,
}

/// One skipped calendar day (`date` is `YYYY-MM-DD` in the user's timezone).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DaySkip {
    pub date: String,
    pub reason: SkipReason,
    /// Injured target: a lowercase engine muscle id (quads, calves, ...).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub muscle: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
}

/// `"active"` or a [`SkipReason`].
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum AvailabilityStatus {
    #[default]
    Active,
    Break,
    Vacation,
    Sick,
    Injured,
    Scheduling,
}

impl AvailabilityStatus {
    /// The matching skip reason, `None` for `Active`.
    pub fn skip_reason(self) -> Option<SkipReason> {
        match self {
            AvailabilityStatus::Active => None,
            AvailabilityStatus::Break => Some(SkipReason::Break),
            AvailabilityStatus::Vacation => Some(SkipReason::Vacation),
            AvailabilityStatus::Sick => Some(SkipReason::Sick),
            AvailabilityStatus::Injured => Some(SkipReason::Injured),
            AvailabilityStatus::Scheduling => Some(SkipReason::Scheduling),
        }
    }
}

impl From<SkipReason> for AvailabilityStatus {
    fn from(reason: SkipReason) -> Self {
        match reason {
            SkipReason::Break => AvailabilityStatus::Break,
            SkipReason::Vacation => AvailabilityStatus::Vacation,
            SkipReason::Sick => AvailabilityStatus::Sick,
            SkipReason::Injured => AvailabilityStatus::Injured,
            SkipReason::Scheduling => AvailabilityStatus::Scheduling,
        }
    }
}

/// Persistent training status. Active is the default; the rest cover every day from `since`
/// through `until` (inclusive, open when absent).
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Availability {
    pub status: AvailabilityStatus,
    /// `YYYY-MM-DD`, set whenever the status is not active.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub since: Option<String>,
    /// `YYYY-MM-DD` inclusive; absent means until cleared.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub until: Option<String>,
    /// Injured target: a lowercase engine muscle id.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub muscle: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
}

/// How the plan treats a day: training as usual, a rest day in place, or a day the scheduler
/// pushes out.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum DayClass {
    Train,
    Rest,
    Shift,
}

/// What the injured-muscle guard does with one exercise.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum GuardVerdict {
    Train,
    Halve,
    Skip,
}

/// `Some(s)` only for a non-empty string, like JS truthiness on `string | undefined`.
fn present(s: &Option<String>) -> Option<&str> {
    s.as_deref().filter(|v| !v.is_empty())
}

/// Vacation and sick push the plan out; a break or a scheduling conflict rests in place and an
/// injured day trains around the hurt muscle.
pub fn shifts_plan(reason: SkipReason) -> bool {
    matches!(reason, SkipReason::Vacation | SkipReason::Sick)
}

/// Whether a persistent status covers a `YYYY-MM-DD` day.
pub fn covers_day(a: &Availability, date_key: &str) -> bool {
    if a.status == AvailabilityStatus::Active {
        return false;
    }
    let Some(since) = present(&a.since) else {
        return false;
    };
    if date_key < since {
        return false;
    }
    if let Some(until) = present(&a.until) {
        if date_key > until {
            return false;
        }
    }
    true
}

/// Why a day is off, or `None` when it trains. A one-day skip wins over the persistent status
/// (the first skip for that date, like `Array.find`).
pub fn reason_on(
    date_key: &str,
    availability: &Availability,
    skips: &[DaySkip],
) -> Option<SkipReason> {
    if let Some(skip) = skips.iter().find(|s| s.date == date_key) {
        return Some(skip.reason);
    }
    if covers_day(availability, date_key) {
        return availability.status.skip_reason();
    }
    None
}

/// How the plan treats a day.
pub fn classify_day(date_key: &str, availability: &Availability, skips: &[DaySkip]) -> DayClass {
    match reason_on(date_key, availability, skips) {
        None => DayClass::Train,
        Some(reason) if shifts_plan(reason) => DayClass::Shift,
        Some(_) => DayClass::Rest,
    }
}

/// Muscles under the injured guard on a day (at most one: the skip's target wins, else the
/// status target). A skip for the date ends the lookup even when it names no muscle.
pub fn injured_on(date_key: &str, availability: &Availability, skips: &[DaySkip]) -> Vec<String> {
    if let Some(skip) = skips.iter().find(|s| s.date == date_key) {
        return match (skip.reason, present(&skip.muscle)) {
            (SkipReason::Injured, Some(muscle)) => vec![muscle.to_string()],
            _ => Vec::new(),
        };
    }
    if availability.status == AvailabilityStatus::Injured && covers_day(availability, date_key) {
        if let Some(muscle) = present(&availability.muscle) {
            return vec![muscle.to_string()];
        }
    }
    Vec::new()
}

/// JS `\s`: the characters `String.prototype.trim` strips. Not `char::is_whitespace`, which
/// includes U+0085 and leaves out U+FEFF.
fn is_js_whitespace(c: char) -> bool {
    matches!(
        c,
        '\u{9}'
            | '\u{a}'
            | '\u{b}'
            | '\u{c}'
            | '\u{d}'
            | '\u{20}'
            | '\u{a0}'
            | '\u{1680}'
            | '\u{2028}'
            | '\u{2029}'
            | '\u{202f}'
            | '\u{205f}'
            | '\u{3000}'
            | '\u{feff}'
    ) || ('\u{2000}'..='\u{200a}').contains(&c)
}

/// Canonical muscle compare form: lowercase, no whitespace, underscores or hyphens, known
/// aliases (`quadriceps` is the body-map id for the engine's `quads`).
pub fn norm_muscle(muscle: &str) -> String {
    let norm: String = muscle
        .to_lowercase()
        .chars()
        .filter(|&c| !(is_js_whitespace(c) || c == '_' || c == '-'))
        .collect();
    if norm == "quadriceps" {
        return "quads".to_string();
    }
    norm
}

/// Injured-muscle guard for one exercise: an injured direct target takes the exercise out, an
/// injured synergist halves its sets, anything else trains. `synergists` is `None` where TS has
/// `undefined`; it behaves like an empty list.
pub fn guard_exercise(
    targets: &[String],
    synergists: Option<&[String]>,
    injured: &[String],
) -> GuardVerdict {
    if injured.is_empty() {
        return GuardVerdict::Train;
    }
    let hurt: Vec<String> = injured.iter().map(|m| norm_muscle(m)).collect();
    let is_hurt = |m: &String| hurt.contains(&norm_muscle(m));
    if targets.iter().any(is_hurt) {
        return GuardVerdict::Skip;
    }
    if synergists.unwrap_or(&[]).iter().any(is_hurt) {
        return GuardVerdict::Halve;
    }
    GuardVerdict::Train
}

/// Injured muscles check in at soreness 4 (still sore now), so readiness blocks them and the
/// warm-up treats them as sore. Keys are written in [`norm_muscle`] form. Never lowers a rating.
pub fn apply_injury_to_checkin(checkin: &Checkin, injured: &[String]) -> Checkin {
    let mut out = checkin.clone();
    for muscle in injured {
        out.soreness.insert(norm_muscle(muscle), 4.0);
    }
    out
}

// ---------------------------------------------------------------------------------------
// Date keys. The calendar math lives in `time.rs`.
// ---------------------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rust_only_empty_strings_conversions_and_serde() {
        let mk = |status, since: Option<&str>, until: Option<&str>, muscle: Option<&str>| Availability {
            status,
            since: since.map(String::from),
            until: until.map(String::from),
            muscle: muscle.map(String::from),
            note: None,
        };
        assert!(!covers_day(&mk(AvailabilityStatus::Sick, Some(""), None, None), "2026-09-11"));
        assert!(covers_day(&mk(AvailabilityStatus::Sick, Some("2026-09-10"), Some(""), None), "2030-01-01"));
        assert!(injured_on("2026-09-11", &mk(AvailabilityStatus::Injured, Some("2026-09-10"), None, Some("")), &[]).is_empty());

        for r in [SkipReason::Break, SkipReason::Vacation, SkipReason::Sick, SkipReason::Injured, SkipReason::Scheduling] {
            assert_eq!(AvailabilityStatus::from(r).skip_reason(), Some(r));
        }
        assert_eq!(AvailabilityStatus::Active.skip_reason(), None);

        let a: Availability = serde_json::from_str(r#"{"status":"injured","since":"2026-09-10","muscle":"calves","extra":1}"#).unwrap();
        assert_eq!(serde_json::to_value(&a).unwrap(), serde_json::json!({"status":"injured","since":"2026-09-10","muscle":"calves"}));
        assert!(serde_json::from_str::<DaySkip>(r#"{"date":"2026-09-13","reason":"active"}"#).is_err());
        assert!(serde_json::from_str::<Availability>(r#"{"status":"Sick"}"#).is_err());
    }
}
