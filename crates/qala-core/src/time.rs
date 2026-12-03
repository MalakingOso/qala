//! Calendar and instant arithmetic by hand (no chrono, no clock).
//!
//! Instants are ISO 8601 strings with an explicit offset and become epoch milliseconds here.
//! Local calendar days are `YYYY-MM-DD` keys. Everything is pure integer math on the proleptic
//! Gregorian calendar (Howard Hinnant's civil-from-days), so DST never enters: a DST day is a
//! 23 or 25 hour span between two instants that each carry their own offset.
//!
//! TS reference: `Date.parse` and `daysBetween` in the deleted TS `engine/decay.ts`, `addDaysKey` in
//! `packages/engine/availability.ts`. Where `Date.parse` yields NaN the TS code silently carries
//! NaN along; the Rust port returns a [`TimeError`] instead.

use std::fmt;

/// An unparseable instant or date key.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TimeError {
    /// The text that failed to parse.
    pub input: String,
    /// What was wrong with it.
    pub reason: &'static str,
}

impl TimeError {
    fn new(input: &str, reason: &'static str) -> Self {
        TimeError {
            input: input.to_string(),
            reason,
        }
    }
}

impl fmt::Display for TimeError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "invalid date {:?}: {}", self.input, self.reason)
    }
}

impl std::error::Error for TimeError {}

/// Milliseconds in a day.
pub const MS_PER_DAY: i64 = 86_400_000;

/// Day counts are clamped to this magnitude (about 2.7e8 years) before calendar math.
const MAX_DAYS: i64 = 100_000_000_000_000;

/// Days since 1970-01-01 for a civil date. `month` is 1..=12 and `day` is 1..=31; the caller
/// validates.
pub fn days_from_civil(year: i64, month: i64, day: i64) -> i64 {
    let y = if month <= 2 { year - 1 } else { year };
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let mp = if month > 2 { month - 3 } else { month + 9 };
    let doy = (153 * mp + 2) / 5 + day - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

/// Civil `(year, month, day)` for days since 1970-01-01.
pub fn civil_from_days(days: i64) -> (i64, i64, i64) {
    // Far beyond any real date; the clamp only keeps the arithmetic below from overflowing.
    let z = days.clamp(-MAX_DAYS, MAX_DAYS) + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    (if m <= 2 { y + 1 } else { y }, m, d)
}

/// Gregorian leap year rule.
pub fn is_leap_year(year: i64) -> bool {
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}

/// Days in a month (1..=12); 0 for anything else.
pub fn days_in_month(year: i64, month: i64) -> i64 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap_year(year) {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

/// Reads exactly `n` ASCII digits starting at `*pos`, advancing `*pos`.
fn digits(b: &[u8], pos: &mut usize, n: usize) -> Option<i64> {
    let end = pos.checked_add(n)?;
    let slice = b.get(*pos..end)?;
    let mut v: i64 = 0;
    for &c in slice {
        if !c.is_ascii_digit() {
            return None;
        }
        v = v * 10 + i64::from(c - b'0');
    }
    *pos = end;
    Some(v)
}

fn expect(b: &[u8], pos: &mut usize, c: u8) -> bool {
    if b.get(*pos) == Some(&c) {
        *pos += 1;
        true
    } else {
        false
    }
}

/// Parses `YYYY-MM-DD` into `(year, month, day)` with range checks, consuming all of `b`.
fn parse_ymd(b: &[u8], pos: &mut usize) -> Option<(i64, i64, i64)> {
    let y = digits(b, pos, 4)?;
    if !expect(b, pos, b'-') {
        return None;
    }
    let m = digits(b, pos, 2)?;
    if !expect(b, pos, b'-') {
        return None;
    }
    let d = digits(b, pos, 2)?;
    if !(1..=12).contains(&m) || d < 1 || d > days_in_month(y, m) {
        return None;
    }
    Some((y, m, d))
}

/// Days since the epoch for a `YYYY-MM-DD` key. Errors on a malformed key or a day that does
/// not exist (`2026-02-30`).
pub fn days_from_date_key(key: &str) -> Result<i64, TimeError> {
    let b = key.as_bytes();
    let mut pos = 0;
    match parse_ymd(b, &mut pos) {
        Some((y, m, d)) if pos == b.len() => Ok(days_from_civil(y, m, d)),
        Some(_) => Err(TimeError::new(key, "trailing characters after the date")),
        None => Err(TimeError::new(key, "expected a valid YYYY-MM-DD date")),
    }
}

/// `YYYY-MM-DD` for days since the epoch. Years outside 0..=9999 use the signed six digit form
/// `Date.prototype.toISOString` uses.
pub fn date_key_from_days(days: i64) -> String {
    let (y, m, d) = civil_from_days(days);
    if (0..=9999).contains(&y) {
        format!("{y:04}-{m:02}-{d:02}")
    } else {
        let sign = if y < 0 { '-' } else { '+' };
        format!("{sign}{:06}-{m:02}-{d:02}", y.abs())
    }
}

/// Day of week for days since the epoch, 0 = Sunday (same as `Date.getUTCDay`).
pub fn weekday_of_days(days: i64) -> u8 {
    // 1970-01-01 was a Thursday (4).
    ((days.rem_euclid(7) + 4) % 7) as u8
}

/// Parses an ISO 8601 instant to epoch milliseconds.
///
/// Accepts `YYYY-MM-DDTHH:MM[:SS[.f+]]` followed by `Z`, `+HH:MM` or `-HH:MM`, and a bare
/// `YYYY-MM-DD` (UTC midnight, as `Date.parse` reads it). Fractions longer than three digits are
/// truncated to milliseconds. A date-time without an offset is an error: `Date.parse` would
/// read it in the host's local zone, and the core has no zone. `24:00:00` is accepted as the
/// end of the day, as in JS. The epoch string `1970-01-01T00:00:00.000Z` parses to 0.
pub fn parse_iso(s: &str) -> Result<i64, TimeError> {
    let b = s.as_bytes();
    let mut pos = 0;
    let (y, mo, d) =
        parse_ymd(b, &mut pos).ok_or_else(|| TimeError::new(s, "bad calendar date"))?;
    let day_ms = days_from_civil(y, mo, d) * MS_PER_DAY;
    if pos == b.len() {
        return Ok(day_ms);
    }
    if !expect(b, &mut pos, b'T') {
        return Err(TimeError::new(s, "expected T after the date"));
    }
    let hh = digits(b, &mut pos, 2).ok_or_else(|| TimeError::new(s, "bad hour"))?;
    if !expect(b, &mut pos, b':') {
        return Err(TimeError::new(s, "expected : after the hour"));
    }
    let mm = digits(b, &mut pos, 2).ok_or_else(|| TimeError::new(s, "bad minute"))?;
    let mut ss = 0;
    let mut frac_ms = 0;
    if expect(b, &mut pos, b':') {
        ss = digits(b, &mut pos, 2).ok_or_else(|| TimeError::new(s, "bad second"))?;
        if expect(b, &mut pos, b'.') {
            let start = pos;
            let mut scale = 100;
            while let Some(&c) = b.get(pos) {
                if !c.is_ascii_digit() {
                    break;
                }
                frac_ms += i64::from(c - b'0') * scale;
                scale /= 10;
                pos += 1;
            }
            if pos == start {
                return Err(TimeError::new(s, "empty fraction"));
            }
        }
    }
    if mm > 59 || ss > 59 || hh > 24 || (hh == 24 && (mm != 0 || ss != 0 || frac_ms != 0)) {
        return Err(TimeError::new(s, "time of day out of range"));
    }
    // Digits past the third decimal made `scale` hit 0; they contribute nothing.
    let offset_min = match b.get(pos) {
        Some(b'Z') => {
            pos += 1;
            0
        }
        Some(&sign @ (b'+' | b'-')) => {
            pos += 1;
            let oh = digits(b, &mut pos, 2).ok_or_else(|| TimeError::new(s, "bad offset"))?;
            if !expect(b, &mut pos, b':') {
                return Err(TimeError::new(s, "expected HH:MM offset"));
            }
            let om = digits(b, &mut pos, 2).ok_or_else(|| TimeError::new(s, "bad offset"))?;
            if oh > 23 || om > 59 {
                return Err(TimeError::new(s, "offset out of range"));
            }
            let total = oh * 60 + om;
            if sign == b'-' {
                -total
            } else {
                total
            }
        }
        _ => return Err(TimeError::new(s, "missing UTC offset")),
    };
    if pos != b.len() {
        return Err(TimeError::new(s, "trailing characters"));
    }
    let local_ms = day_ms + ((hh * 60 + mm) * 60 + ss) * 1000 + frac_ms;
    Ok(local_ms - offset_min * 60_000)
}

/// `(b - a)` in days, from two ISO instants: `daysBetween` in decay.ts. The subtraction is done
/// on integer milliseconds, which is exact where TS subtracts doubles of the same value.
pub fn days_between(a_iso: &str, b_iso: &str) -> Result<f64, TimeError> {
    let a = parse_iso(a_iso)?;
    let b = parse_iso(b_iso)?;
    Ok((b - a) as f64 / 86_400_000.0)
}

/// The local `YYYY-MM-DD` key of an instant for a UTC offset in minutes (`-240` for EDT).
pub fn local_date_key(epoch_ms: i64, offset_min: impl Into<i64>) -> String {
    let local = epoch_ms.saturating_add(offset_min.into().saturating_mul(60_000));
    date_key_from_days(local.div_euclid(MS_PER_DAY))
}

/// Adds calendar days to a `YYYY-MM-DD` key using UTC math, so DST cannot move the result.
/// Errors on a malformed key. Day counts that overflow saturate.
pub fn try_add_days_key(key: &str, days: i64) -> Result<String, TimeError> {
    let base = days_from_date_key(key)?;
    Ok(date_key_from_days(base.saturating_add(days)))
}

/// `addDaysKey` in availability.ts. TS throws a RangeError on a malformed key
/// (`toISOString` of an invalid Date); this returns the key unchanged instead, so it cannot
/// panic. Use [`try_add_days_key`] to see the error.
pub fn add_days_key(key: &str, days: i64) -> String {
    try_add_days_key(key, days).unwrap_or_else(|_| key.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_iso_valid_offsets_fractions_and_leap_years() {
        for (s, want) in [
            ("1970-01-01T00:00:00.000Z", 0),
            ("1970-01-01", 0),
            ("2026-10-02T17:30:00-04:00", 1_790_976_600_000),
            ("2026-10-02T21:30:00Z", 1_790_976_600_000),
            ("2024-02-29T12:00:00Z", 1_709_208_000_000),
            ("1969-12-31T23:59:59Z", -1000),
            ("9999-12-31T23:59:59Z", 253_402_300_799_000),
            ("0000-01-01T00:00:00Z", -62_167_219_200_000),
        ] {
            assert_eq!(parse_iso(s), Ok(want), "{s}");
        }
        let z = parse_iso("2026-06-01T12:00:00Z").unwrap();
        assert_eq!(parse_iso("2026-06-01T12:00:00+05:45").unwrap(), z - (5 * 60 + 45) * 60_000);
        assert_eq!(parse_iso("2026-06-01T12:00:00-00:00").unwrap(), z);
        assert_eq!(parse_iso("2026-06-01T12:00:00.5Z").unwrap(), z + 500);
        assert_eq!(parse_iso("2026-06-01T12:00:00.123999Z").unwrap(), z + 123);
        assert_eq!(parse_iso("2026-06-01T12:00Z").unwrap(), z);
        assert_eq!(parse_iso("2026-06-01T24:00:00Z").unwrap(), parse_iso("2026-06-02T00:00:00Z").unwrap());
        assert!(is_leap_year(2024) && is_leap_year(2000) && !is_leap_year(1900) && !is_leap_year(2100));
        assert_eq!((days_in_month(2024, 2), days_in_month(2026, 2), days_in_month(2026, 13)), (29, 28, 0));
    }

    #[test]
    fn rejects_invalid_iso_and_days_between_errors() {
        for bad in [
            "", "2026-6-1", "2026-13-01T00:00:00Z", "2023-02-29T00:00:00Z",
            "1900-02-29T00:00:00Z", "2026-04-31T00:00:00Z", "2026-06-01T24:00:01Z",
            "2026-06-01T12:00:00", "2026-06-01T12:00:00+0100", "2026-06-01T12:00:00+24:00",
            "2026-06-01T12:00:00Zjunk", "2026-06-01 12:00:00Z", "2026-06-01Té", "é026-06-01",
        ] {
            assert!(parse_iso(bad).is_err(), "{bad:?}");
        }
        assert!(days_between("nope", "2026-03-07T12:00:00Z").is_err());
        assert!(days_between("2026-03-07T12:00:00Z", "nope").is_err());
    }

    #[test]
    fn local_date_key_dst_and_negative_epochs() {
        let est = parse_iso("2026-03-08T00:00:00-05:00").unwrap();
        assert_eq!(local_date_key(est - 1, -300), "2026-03-07");
        assert_eq!(local_date_key(est, -300), "2026-03-08");
        let edt = parse_iso("2026-03-09T00:00:00-04:00").unwrap();
        assert_eq!(edt - est, 23 * 3_600_000);
        assert_eq!(local_date_key(edt - 1, -240), "2026-03-08");
        assert_eq!(local_date_key(parse_iso("2026-01-31T19:00:00Z").unwrap(), 330), "2026-02-01");
        assert_eq!(local_date_key(-1, 0), "1969-12-31");
        assert_eq!(local_date_key(-MS_PER_DAY - 1, 0), "1969-12-30");
        assert_eq!(local_date_key(i64::MIN, i32::MIN), date_key_from_days(i64::MIN.div_euclid(MS_PER_DAY)));
        assert!(!local_date_key(i64::MAX, 0).is_empty());
    }

    #[test]
    fn civil_400y_bijection_and_date_key_edges() {
        let mut prev = civil_from_days(0);
        for z in 1..146_097 {
            let c = civil_from_days(z);
            assert_eq!(days_from_civil(c.0, c.1, c.2), z);
            assert!(c > prev);
            prev = c;
        }
        for key in ["0000-01-01", "1970-01-01", "2024-02-29", "9999-12-31"] {
            assert_eq!(date_key_from_days(days_from_date_key(key).unwrap()), key);
        }
        assert_eq!(date_key_from_days(days_from_civil(10_000, 1, 1)), "+010000-01-01");
        assert_eq!(date_key_from_days(days_from_civil(-1, 12, 31)), "-000001-12-31");
        assert_eq!(add_days_key("garbage", 3), "garbage");
        assert!(try_add_days_key("garbage", 3).is_err());
        let _ = add_days_key("2026-10-02", i64::MAX);
        let _ = add_days_key("2026-10-02", i64::MIN);
        assert!(days_from_date_key("2026-02-29").is_err() && days_from_date_key("").is_err());
    }
}
