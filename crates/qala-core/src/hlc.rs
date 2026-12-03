//! Hybrid logical clock for record sync (docs/rust-core.md section 4, DECISIONS S11).
//!
//! Every field of a synced record carries the clock value of the write that set it, and for two
//! writes to the same field the higher clock wins. The clock is the one from Kulkarni et al.,
//! "Logical Physical Clocks" (2014): wall time in milliseconds plus a counter that breaks ties
//! when the wall time does not advance, plus the writing device's node id so that no two devices
//! ever produce the same value.
//!
//! Nothing here reads a clock. Callers pass `now_ms`, and the sync layer on each platform
//! (Room, IndexedDB, the server) implements the same rules and replays the vectors in
//! `testdata/golden/hlc/` to prove it.
//!
//! # Canonical range
//!
//! The string form `{wall_ms:013}-{counter:05}-{node_id}` sorts as text in the same order as the
//! struct sorts, but only inside this range, which [`Hlc::validate`] enforces and [`tick`] and
//! [`receive`] keep results in:
//!
//! - `wall_ms` in `0..=9_999_999_999_999` (13 digits, up to the year 2286),
//! - `counter` in `0..=99_999` (5 digits),
//! - `node_id` non-empty ASCII graphic characters (no spaces or control characters). Restricting
//!   to ASCII keeps byte order, UTF-16 order and code point order identical on every platform.
//!
//! [`tick`]: Hlc::tick
//! [`receive`]: Hlc::receive

use serde::{Deserialize, Serialize};
use std::cmp::max;
use std::fmt;
use std::str::FromStr;

/// Largest wall time that fits the 13-digit string form.
pub const MAX_WALL_MS: i64 = 9_999_999_999_999;
/// Largest counter that fits the 5-digit string form. One more is a [`HlcError::CounterOverflow`].
pub const MAX_COUNTER: u32 = 99_999;

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Hlc {
    // Field order is the sort order: derived `Ord` compares wall time, then counter, then node.
    pub wall_ms: i64,
    pub counter: u32,
    pub node_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum HlcError {
    /// A string that is not `{13 digits}-{5 digits}-{node id}`.
    InvalidFormat(&'static str),
    /// The node id is empty or has characters outside ASCII graphic.
    InvalidNodeId,
    /// The wall time is outside `0..=MAX_WALL_MS`.
    WallOutOfRange,
    /// The counter would pass [`MAX_COUNTER`].
    CounterOverflow,
    /// The remote wall time is more than the allowed drift ahead of `now_ms`.
    ClockDrift { ahead_ms: i64, max_drift_ms: i64 },
}

impl HlcError {
    /// Stable machine name, used by the golden vectors and the JSON API.
    pub fn kind(&self) -> &'static str {
        match self {
            HlcError::InvalidFormat(_) => "invalid_format",
            HlcError::InvalidNodeId => "invalid_node_id",
            HlcError::WallOutOfRange => "wall_out_of_range",
            HlcError::CounterOverflow => "counter_overflow",
            HlcError::ClockDrift { .. } => "clock_drift",
        }
    }
}

impl fmt::Display for HlcError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            HlcError::InvalidFormat(why) => write!(f, "invalid clock string: {why}"),
            HlcError::InvalidNodeId => f.write_str("node id must be non-empty ASCII graphic"),
            HlcError::WallOutOfRange => write!(f, "wall time outside 0..={MAX_WALL_MS}"),
            HlcError::CounterOverflow => write!(f, "counter would pass {MAX_COUNTER}"),
            HlcError::ClockDrift {
                ahead_ms,
                max_drift_ms,
            } => {
                write!(
                    f,
                    "remote clock is {ahead_ms} ms ahead, more than the allowed {max_drift_ms} ms"
                )
            }
        }
    }
}

impl std::error::Error for HlcError {}

impl Hlc {
    /// The clock a node starts from: wall 0, counter 0. Any real `now_ms` ticks past it.
    pub fn zero(node_id: &str) -> Hlc {
        Hlc {
            wall_ms: 0,
            counter: 0,
            node_id: node_id.to_string(),
        }
    }

    /// Check the canonical range (see the module docs).
    pub fn validate(&self) -> Result<(), HlcError> {
        if self.node_id.is_empty() || !self.node_id.bytes().all(|b| b.is_ascii_graphic()) {
            return Err(HlcError::InvalidNodeId);
        }
        if !(0..=MAX_WALL_MS).contains(&self.wall_ms) {
            return Err(HlcError::WallOutOfRange);
        }
        if self.counter > MAX_COUNTER {
            return Err(HlcError::CounterOverflow);
        }
        Ok(())
    }

    /// Parse the string form. Strict: exactly 13 digits, a hyphen, exactly 5 digits, a hyphen,
    /// then the node id (which may itself contain hyphens). Everything `parse` accepts prints
    /// back to the same string.
    pub fn parse(s: &str) -> Result<Hlc, HlcError> {
        let mut parts = s.splitn(3, '-');
        let (Some(wall), Some(counter), Some(node)) = (parts.next(), parts.next(), parts.next())
        else {
            return Err(HlcError::InvalidFormat("expected wall-counter-node"));
        };
        let digits =
            |text: &str, len: usize| text.len() == len && text.bytes().all(|b| b.is_ascii_digit());
        if !digits(wall, 13) {
            return Err(HlcError::InvalidFormat("wall time must be 13 digits"));
        }
        if !digits(counter, 5) {
            return Err(HlcError::InvalidFormat("counter must be 5 digits"));
        }
        let wall_ms: i64 = wall
            .parse()
            .map_err(|_| HlcError::InvalidFormat("wall time must be 13 digits"))?;
        let counter: u32 = counter
            .parse()
            .map_err(|_| HlcError::InvalidFormat("counter must be 5 digits"))?;
        let hlc = Hlc {
            wall_ms,
            counter,
            node_id: node.to_string(),
        };
        hlc.validate()?;
        Ok(hlc)
    }

    /// The clock value for a local event (a write, or a send) at physical time `now_ms`.
    ///
    /// The wall time is `max(self.wall_ms, now_ms)`. The counter increments when the wall time
    /// did not advance (including when the physical clock went backwards) and resets to 0 when
    /// it did. The result is always greater than `self`.
    pub fn tick(&self, now_ms: i64) -> Result<Hlc, HlcError> {
        self.validate()?;
        let wall = max(self.wall_ms, now_ms);
        let counter = if wall == self.wall_ms {
            bump(self.counter)?
        } else {
            0
        };
        self.next(wall, counter)
    }

    /// The clock value after receiving a write stamped `remote`, at physical time `now_ms`.
    ///
    /// The wall time is `max(self, remote, now)`. The counter follows the three tie cases of the
    /// paper: all of local, remote and now tie (counter is `max` of both plus 1), only local
    /// ties (local plus 1), only remote ties (remote plus 1), and neither (0). The result is
    /// greater than both `self` and `remote` and keeps the local node id.
    ///
    /// Fails with [`HlcError::ClockDrift`] when `remote.wall_ms - now_ms > max_drift_ms` (a
    /// remote exactly `max_drift_ms` ahead is accepted), so a device with a wrong clock cannot
    /// win every later conflict. Sync uses one day for `max_drift_ms`.
    pub fn receive(&self, remote: &Hlc, now_ms: i64, max_drift_ms: i64) -> Result<Hlc, HlcError> {
        self.validate()?;
        remote.validate()?;
        let ahead_ms = remote.wall_ms.saturating_sub(now_ms);
        if ahead_ms > max_drift_ms {
            return Err(HlcError::ClockDrift {
                ahead_ms,
                max_drift_ms,
            });
        }
        let wall = max(max(self.wall_ms, remote.wall_ms), now_ms);
        let counter = match (wall == self.wall_ms, wall == remote.wall_ms) {
            (true, true) => bump(max(self.counter, remote.counter))?,
            (true, false) => bump(self.counter)?,
            (false, true) => bump(remote.counter)?,
            (false, false) => 0,
        };
        self.next(wall, counter)
    }

    /// A result with this node id, after checking the wall time stayed in range.
    fn next(&self, wall_ms: i64, counter: u32) -> Result<Hlc, HlcError> {
        if !(0..=MAX_WALL_MS).contains(&wall_ms) {
            return Err(HlcError::WallOutOfRange);
        }
        Ok(Hlc {
            wall_ms,
            counter,
            node_id: self.node_id.clone(),
        })
    }
}

/// `counter + 1`, or an error rather than a wrap past [`MAX_COUNTER`].
fn bump(counter: u32) -> Result<u32, HlcError> {
    match counter.checked_add(1) {
        Some(next) if next <= MAX_COUNTER => Ok(next),
        _ => Err(HlcError::CounterOverflow),
    }
}

impl fmt::Display for Hlc {
    /// `{wall_ms:013}-{counter:05}-{node_id}`. Canonical (sortable, parseable) for values that
    /// pass [`Hlc::validate`].
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "{:013}-{:05}-{}",
            self.wall_ms, self.counter, self.node_id
        )
    }
}

impl FromStr for Hlc {
    type Err = HlcError;

    fn from_str(s: &str) -> Result<Hlc, HlcError> {
        Hlc::parse(s)
    }
}

/// One synced field: its value and the clock of the write that set it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Field<T> {
    pub value: T,
    pub hlc: Hlc,
}

/// Merge two copies of one field: the higher clock wins. Equal clocks keep `local`, which makes
/// merging idempotent.
///
/// Merging is also commutative and associative as long as equal clocks mean equal values. That
/// holds for real writes, because a clock includes the node id and a node never issues the same
/// clock twice. Two different values under one clock are a protocol violation, and this rule
/// only fixes which one a replica keeps.
pub fn merge_field<T: Clone>(local: &Field<T>, remote: &Field<T>) -> Field<T> {
    if remote.hlc > local.hlc {
        remote.clone()
    } else {
        local.clone()
    }
}

/// The clocked `deleted` flag of a record. Records are never removed: a delete is a write of
/// `true`, a restore is a later write of `false`, and the record stays so the delete can sync.
pub type Tombstone = Field<bool>;

/// [`merge_field`] for a tombstone, with one extra rule: equal clocks with different values
/// resolve to deleted. That makes the merge commutative even for a bad pair of equal clocks, so
/// a record that was deleted anywhere stays deleted until a strictly later write restores it.
pub fn merge_tombstone(local: &Tombstone, remote: &Tombstone) -> Tombstone {
    if remote.hlc == local.hlc {
        return Field {
            value: local.value || remote.value,
            hlc: local.hlc.clone(),
        };
    }
    merge_field(local, remote)
}

#[cfg(test)]
mod tests {
    use super::*;

    const W: i64 = 1_790_911_800_000;
    const DAY: i64 = 86_400_000;

    fn h(wall_ms: i64, counter: u32, node: &str) -> Hlc {
        Hlc { wall_ms, counter, node_id: node.to_string() }
    }

    fn f<T>(value: T, hlc: Hlc) -> Field<T> {
        Field { value, hlc }
    }

    fn domain() -> Vec<Hlc> {
        let mut out = Vec::new();
        for wall in [W, W + 1] {
            for c in [0, 1] {
                for n in ["n1", "n2"] {
                    out.push(h(wall, c, n));
                }
            }
        }
        out
    }

    #[test]
    fn domain_order_monotonicity_and_crdt_laws() {
        let dom = domain();
        for a in &dom {
            for b in &dom {
                assert_eq!(a.to_string().cmp(&b.to_string()), a.cmp(b));
            }
            for now in [-1, 0, W - 1, W, W + 1, W + 2] {
                let out = a.tick(now).unwrap();
                assert!(out > *a && out.wall_ms == a.wall_ms.max(now));
            }
            for b in &dom {
                for now in [W - 1, W, W + 1, W + 2] {
                    let out = a.receive(b, now, DAY).unwrap();
                    assert!(out > *a && out > *b && out.node_id == a.node_id);
                    assert_eq!(out.wall_ms, a.wall_ms.max(b.wall_ms).max(now));
                }
            }
        }

        let fields: Vec<Field<String>> = dom.iter().map(|c| f(c.to_string(), c.clone())).collect();
        for a in &fields {
            assert_eq!(&merge_field(a, a), a);
            for b in &fields {
                assert_eq!(merge_field(a, b), merge_field(b, a));
                for c in &fields {
                    assert_eq!(merge_field(&merge_field(a, b), c), merge_field(a, &merge_field(b, c)));
                }
            }
        }

        let mut tombs = Vec::new();
        for c in dom {
            tombs.push(f(false, c.clone()));
            tombs.push(f(true, c));
        }
        for a in &tombs {
            assert_eq!(&merge_tombstone(a, a), a);
            for b in &tombs {
                assert_eq!(merge_tombstone(a, b), merge_tombstone(b, a));
                for c in &tombs {
                    assert_eq!(
                        merge_tombstone(&merge_tombstone(a, b), c),
                        merge_tombstone(a, &merge_tombstone(b, c))
                    );
                }
            }
        }
    }

    #[test]
    fn two_devices_exchanging_writes_never_issue_the_same_clock() {
        let (mut phone, mut web) = (Hlc::zero("phone"), Hlc::zero("web"));
        let (mut phone_log, mut web_log) = (vec![phone.clone()], vec![web.clone()]);
        let mut now = W;
        for step in 0..40 {
            if step % 3 == 0 { now += 1; }
            phone = phone.tick(now).unwrap();
            phone_log.push(phone.clone());
            web = web.receive(&phone, now - 3_000, DAY).unwrap();
            assert!(web > phone);
            web = web.tick(now - 3_000).unwrap();
            web_log.push(web.clone());
            phone = phone.receive(&web, now, DAY).unwrap();
            assert!(phone > web);
            phone_log.push(phone.clone());
        }
        for log in [&phone_log, &web_log] {
            assert!(log.windows(2).all(|w| w[0] < w[1]));
        }
        let mut all: Vec<Hlc> = phone_log.into_iter().chain(web_log).collect();
        let issued = all.len();
        all.sort();
        all.dedup();
        assert_eq!(all.len(), issued);
    }

    #[test]
    fn validate_and_integer_saturation_edges() {
        assert_eq!(h(-1, 0, "n1").validate(), Err(HlcError::WallOutOfRange));
        assert_eq!(h(MAX_WALL_MS + 1, 0, "n1").validate(), Err(HlcError::WallOutOfRange));
        assert_eq!(h(0, MAX_COUNTER + 1, "n1").validate(), Err(HlcError::CounterOverflow));
        assert_eq!(h(0, 0, "").validate(), Err(HlcError::InvalidNodeId));
        assert_eq!(h(0, 0, "n1").tick(i64::MAX), Err(HlcError::WallOutOfRange));
        assert!(matches!(h(W, 0, "n1").receive(&h(W, 0, "n2"), i64::MIN, DAY), Err(HlcError::ClockDrift { .. })));
        assert!(matches!(h(W, 0, "n1").receive(&h(W + 1, 0, "n2"), W, -1), Err(HlcError::ClockDrift { .. })));
        assert_eq!(h(W, u32::MAX, "n1").tick(W), Err(HlcError::CounterOverflow));
    }
}
