//! JavaScript number semantics the TS engine relies on, and serde helpers that make the JSON
//! text match what `JSON.stringify` writes for numbers.
//!
//! The engine was written in TS, so the port keeps JS behaviour wherever a result can differ:
//! `Math.round` rounds halves toward +infinity, `Math.min` and `Math.max` propagate NaN, and
//! `JSON.stringify` writes an integral double without a fraction (`4`, never `4.0`).

use serde::ser::{SerializeMap, SerializeSeq, Serializer};
use std::collections::BTreeMap;

pub use qala_lspp::js::{is_js_whitespace, js_max, js_min, js_round, js_truthy_num as js_truthy};

// ---------------------------------------------------------------------------
// serde helpers: write numbers the way JSON.stringify does
// ---------------------------------------------------------------------------

/// Integral values below 2^53 are written as integers (`-0` as `0`), everything else as an f64.
/// Non-finite values become `null`, as in `JSON.stringify`.
pub fn ser_num<S: Serializer>(x: &f64, s: S) -> Result<S::Ok, S::Error> {
    if x.is_finite() && x.fract() == 0.0 && x.abs() < 9_007_199_254_740_992.0 {
        s.serialize_i64(*x as i64)
    } else {
        s.serialize_f64(*x)
    }
}

/// [`ser_num`] for an `Option<f64>` field that is also skipped when `None`.
pub fn ser_opt_num<S: Serializer>(x: &Option<f64>, s: S) -> Result<S::Ok, S::Error> {
    match x {
        Some(v) => ser_num(v, s),
        None => s.serialize_none(),
    }
}

struct Num<'a>(&'a f64);

impl serde::Serialize for Num<'_> {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        ser_num(self.0, s)
    }
}

/// [`ser_num`] for every element of a `Vec<f64>`.
pub fn ser_num_vec<S: Serializer>(xs: &[f64], s: S) -> Result<S::Ok, S::Error> {
    let mut seq = s.serialize_seq(Some(xs.len()))?;
    for x in xs {
        seq.serialize_element(&Num(x))?;
    }
    seq.end()
}

/// [`ser_num`] for every value of a `BTreeMap<String, f64>`.
pub fn ser_num_map<S: Serializer>(m: &BTreeMap<String, f64>, s: S) -> Result<S::Ok, S::Error> {
    let mut map = s.serialize_map(Some(m.len()))?;
    for (k, v) in m {
        map.serialize_entry(k, &Num(v))?;
    }
    map.end()
}

/// [`ser_num_map`] for an optional map that is skipped when `None`.
pub fn ser_opt_num_map<S: Serializer>(
    m: &Option<BTreeMap<String, f64>>,
    s: S,
) -> Result<S::Ok, S::Error> {
    match m {
        Some(m) => ser_num_map(m, s),
        None => s.serialize_none(),
    }
}

/// [`ser_num`] for a 3x3 matrix.
pub fn ser_matrix3<S: Serializer>(m: &[[f64; 3]; 3], s: S) -> Result<S::Ok, S::Error> {
    let mut seq = s.serialize_seq(Some(3))?;
    for row in m {
        seq.serialize_element(&Row3(row))?;
    }
    seq.end()
}

struct Row3<'a>(&'a [f64; 3]);

impl serde::Serialize for Row3<'_> {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        ser_num_vec(self.0, s)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ser_num_format() {
        #[derive(serde::Serialize)]
        struct Probe {
            #[serde(serialize_with = "ser_num")] a: f64,
            #[serde(serialize_with = "ser_num")] b: f64,
            #[serde(serialize_with = "ser_num")] c: f64,
            #[serde(serialize_with = "ser_num")] d: f64,
            #[serde(serialize_with = "ser_num_vec")] v: Vec<f64>,
            #[serde(serialize_with = "ser_num_map")] m: BTreeMap<String, f64>,
            #[serde(serialize_with = "ser_matrix3")] p: [[f64; 3]; 3],
        }
        let m = BTreeMap::from([("x".into(), 3.0), ("y".into(), 0.25)]);
        let probe = Probe {
            a: 4.0, b: -0.0, c: 1.5, d: f64::NAN,
            v: vec![1.0, 2.5], m,
            p: [[10000.0, 0.0, 0.0], [0.0, 1000.0, 0.0], [0.0, 0.0, 1.0]],
        };
        assert_eq!(
            serde_json::to_string(&probe).unwrap(),
            r#"{"a":4,"b":0,"c":1.5,"d":null,"v":[1,2.5],"m":{"x":3,"y":0.25},"p":[[10000,0,0],[0,1000,0],[0,0,1]]}"#
        );
    }
}
