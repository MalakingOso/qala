//! Grade profile and descent from terrain heights along a run.
//!
//! Heights are resampled every 10 m of distance and averaged over about 100 m, then each 100 m
//! stretch gets one grade. Only stretches steeper than -5% count towards the descent, which is
//! what the engine's `descent_m` means. A break in the track (a pause, a lost signal) counts no
//! distance, so the height step across it is taken out too.

use crate::engine::state::GradeSegment;
use serde::{Deserialize, Serialize};

const STEP_M: f64 = 10.0;
/// Samples in one stretch (100 m), and half of that on each side for the height average.
const STRETCH: usize = 10;
const HALF: usize = STRETCH / 2;
const STEEP_GRADE: f64 = -0.05;

/// One point of the track: cumulative distance and terrain height, `None` where unknown.
#[derive(Debug, Clone, Copy, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HeightPoint {
    pub dist_m: f64,
    #[serde(default)]
    pub ele: Option<f64>,
    /// The track broke before this point: no distance was counted up to it.
    #[serde(default)]
    pub gap: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Grades {
    pub grade_profile: Vec<GradeSegment>,
    pub descent_m: f64,
}

/// `points` in running order. Too short a track with heights gives an empty profile.
pub fn grades(points: &[HeightPoint]) -> Grades {
    let (mut offset, mut broken, mut last) = (0.0, false, None);
    let known: Vec<(f64, f64)> = points
        .iter()
        .filter_map(|p| {
            broken |= p.gap;
            let ele = p.ele?;
            if std::mem::take(&mut broken) {
                offset = last.map_or(offset, |h| h - ele);
            }
            last = Some(ele + offset);
            Some((p.dist_m, ele + offset))
        })
        .collect();
    let mut out = Grades { grade_profile: Vec::new(), descent_m: 0.0 };
    let (Some(&(start, _)), Some(&(end, _))) = (known.first(), known.last()) else {
        return out;
    };
    let count = ((end - start) / STEP_M).floor() as usize;
    if count < HALF {
        return out;
    }

    let mut next = 1;
    let samples: Vec<f64> = (0..=count)
        .map(|i| {
            let d = start + i as f64 * STEP_M;
            while next + 1 < known.len() && known[next].0 < d {
                next += 1;
            }
            let ((d0, h0), (d1, h1)) = (known[next - 1], known[next]);
            if d1 > d0 {
                h0 + (h1 - h0) * ((d - d0) / (d1 - d0)).clamp(0.0, 1.0)
            } else {
                h1
            }
        })
        .collect();
    // The window shrinks evenly at the ends, so a steady slope keeps its grade there.
    let height = |i: usize| {
        let half = HALF.min(i).min(count - i);
        let window = &samples[i - half..=i + half];
        window.iter().sum::<f64>() / window.len() as f64
    };

    let mut from = 0;
    while from < count {
        // A tail shorter than half a stretch joins the stretch before it.
        let to = if count - from < STRETCH + HALF { count } else { from + STRETCH };
        let meters = (to - from) as f64 * STEP_M;
        let rise = height(to) - height(from);
        let grade = rise / meters;
        if grade < STEEP_GRADE {
            out.descent_m -= rise;
        }
        out.grade_profile.push(GradeSegment { grade, meters });
        from = to;
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn track(metres: usize, ele: impl Fn(f64) -> f64) -> Vec<HeightPoint> {
        (0..=metres / 5).map(|i| i as f64 * 5.0).map(|d| HeightPoint { dist_m: d, ele: Some(ele(d)), gap: false }).collect()
    }

    #[test]
    fn a_hill_has_grades_and_descent_and_a_noisy_flat_has_none() {
        // Up 8% for 500 m, down 8% for 500 m.
        let hill = grades(&track(1000, |d| 200.0 + 0.08 * (500.0 - (d - 500.0).abs())));
        assert_eq!(hill.grade_profile.len(), 10);
        assert!((hill.grade_profile[1].grade - 0.08).abs() < 0.001);
        assert!((hill.grade_profile[8].grade + 0.08).abs() < 0.001);
        assert!((hill.descent_m - 40.0).abs() < 3.0, "{}", hill.descent_m);

        // A metre of jitter on level ground stays far under the steep threshold.
        let flat = grades(&track(1000, |d| 200.0 + if (d / 5.0) as i64 % 2 == 0 { 1.0 } else { -1.0 }));
        assert!(flat.grade_profile.iter().all(|s| s.grade.abs() < 0.02), "{flat:?}");
        assert_eq!(flat.descent_m, 0.0);

        // Resumed 40 m higher without covering distance: no climb.
        let mut moved = track(500, |_| 200.0);
        moved.extend(track(500, |_| 240.0).iter().map(|p| HeightPoint { dist_m: p.dist_m + 500.0, gap: p.dist_m == 0.0, ..*p }));
        assert!(grades(&moved).grade_profile.iter().all(|s| s.grade == 0.0));

        assert!(grades(&[]).grade_profile.is_empty());
        let unknown = |dist_m| HeightPoint { dist_m, ele: None, gap: false };
        assert!(grades(&[unknown(0.0), unknown(900.0)]).grade_profile.is_empty());
    }
}
