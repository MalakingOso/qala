//! Splits: the deleted TS `run/splits.ts`. One boundary per split unit (mile by default, configurable),
//! with the crossing time interpolated linearly between the two fixes straddling it.
//!
//! Split times use the fix clock (elapsed time, pauses included): a split covers the wall time
//! between its boundary crossings. A trailing partial split is included when it reaches
//! `min_partial_m`.

use serde::Deserialize;
use super::{FilteredPoint, Split};

/// Metres per mile (the default split unit).
pub const MILE_M: f64 = 1609.344;
/// Metres per kilometre.
pub const KM_M: f64 = 1000.0;

/// More boundaries than this are not computed (a 100 km run in 1 m splits). TS would loop
/// without bound; the JSON boundary rejects such a unit before it gets here.
pub const MAX_SPLITS: usize = 100_000;

/// Optional overrides; `None` keeps the default.
#[derive(Debug, Clone, Copy, Default, PartialEq, Deserialize)]
#[serde(default, rename_all = "camelCase", deny_unknown_fields)]
pub struct SplitOptions {
    /// Boundary spacing in metres. Default one mile.
    pub split_m: Option<f64>,
    /// Trailing partial splits under this length (m) are dropped. Default 1.
    pub min_partial_m: Option<f64>,
}

/// Reads `t`, `dist_m` and `hr` of each point.
pub fn compute_splits(points: &[FilteredPoint], opts: &SplitOptions) -> Vec<Split> {
    let split_m = opts.split_m.unwrap_or(MILE_M);
    let min_partial_m = opts.min_partial_m.unwrap_or(1.0);
    let (Some(first), Some(last)) = (points.first(), points.last()) else {
        return Vec::new();
    };
    if !(split_m > 0.0) || points.len() < 2 {
        return Vec::new();
    }
    let t0 = first.t;
    let total = last.dist_m;
    let full = (total / split_m).floor();
    let mut splits: Vec<Split> = Vec::new();
    let mut prev_t = t0;
    let mut prev_boundary = 0.0;
    let mut seg: u32 = 1;
    // `distM` of a filtered track never decreases, so each boundary's search can start at the
    // previous crossing (nothing before it can matter); any other input scans from the start, as
    // the TS does.
    let monotone = points.windows(2).all(|w| w[0].dist_m <= w[1].dist_m);
    let mut start = 0usize;
    let mut n = 1.0;
    while n <= full && splits.len() < MAX_SPLITS {
        let boundary = n * split_m;
        let Some(cross) = crossing_at(points, prev_boundary, boundary, start) else {
            break;
        };
        if monotone {
            start = cross.2;
        }
        splits.push(Split {
            index: seg,
            dist_m: split_m,
            sec: cross.0 - prev_t,
            cum_dist_m: boundary,
            cum_sec: cross.0 - t0,
            hr_avg: cross.1,
        });
        seg += 1;
        prev_t = cross.0;
        prev_boundary = boundary;
        n += 1.0;
    }
    let rest = total - full * split_m;
    if rest >= min_partial_m {
        let end_t = last.t;
        let mut count = 0usize;
        let mut sum = 0.0;
        for p in points {
            if p.dist_m > full * split_m {
                if let Some(hr) = p.hr {
                    sum += hr;
                    count += 1;
                }
            }
        }
        splits.push(Split {
            index: seg,
            dist_m: rest,
            sec: end_t - prev_t,
            cum_dist_m: total,
            cum_sec: end_t - t0,
            hr_avg: (count > 0).then(|| sum / count as f64),
        });
    }
    splits
}

/// First crossing of `boundary` and the mean HR of the points since `from_dist`, as TS scans
/// (remembering the previous point), from point `start`. Also returns the index of the crossing
/// point.
fn crossing_at(
    points: &[FilteredPoint],
    from_dist: f64,
    boundary: f64,
    start: usize,
) -> Option<(f64, Option<f64>, usize)> {
    let mut prev: Option<&FilteredPoint> = start.checked_sub(1).and_then(|i| points.get(i));
    let mut hr_sum = 0.0;
    let mut hr_count = 0usize;
    for (i, p) in points.iter().enumerate().skip(start) {
        if p.dist_m > from_dist && p.dist_m < boundary {
            if let Some(hr) = p.hr {
                hr_sum += hr;
                hr_count += 1;
            }
        }
        if let Some(prev) = prev {
            if prev.dist_m < boundary && p.dist_m >= boundary {
                let span = p.dist_m - prev.dist_m;
                let t = if span > 0.0 {
                    prev.t + (p.t - prev.t) * ((boundary - prev.dist_m) / span)
                } else {
                    p.t
                };
                if let Some(hr) = p.hr {
                    hr_sum += hr;
                    hr_count += 1;
                }
                return Some((t, (hr_count > 0).then(|| hr_sum / hr_count as f64), i));
            }
        }
        prev = Some(p);
    }
    None
}

/// True when a split unit is usable by the JSON boundary: finite and at least one metre.
pub fn valid_split_m(split_m: f64) -> bool {
    split_m.is_finite() && split_m >= 1.0
}

#[cfg(test)]
mod tests {
    use super::*;

    fn line(count: usize, speed: f64, dt: f64) -> Vec<FilteredPoint> {
        (0..count)
            .map(|i| FilteredPoint::sample(i as f64 * dt, i as f64 * dt * speed, speed, None))
            .collect()
    }

    #[test]
    fn a_huge_track_is_linear_not_quadratic() {
        let pts = line(20_000, 50.0, 1.0);
        let s = compute_splits(&pts, &SplitOptions { split_m: Some(20.0), min_partial_m: None });
        assert_eq!(s.len(), 49_998);
        assert_eq!(s[49_997].index, 49_998);
        assert_eq!(s[49_997].dist_m, 10.0);
    }

    #[test]
    fn backward_track_and_split_unit_validation() {
        let mut pts = line(30, 100.0, 1.0);
        pts[10].dist_m = 50.0;
        assert!(!compute_splits(&pts, &SplitOptions { split_m: Some(500.0), min_partial_m: None }).is_empty());
        assert!(valid_split_m(1000.0));
        assert!(!valid_split_m(0.5) && !valid_split_m(f64::NAN) && !valid_split_m(f64::INFINITY));
    }
}
