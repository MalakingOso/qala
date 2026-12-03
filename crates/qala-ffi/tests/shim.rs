//! Native tests of the exported UniFFI boundary (error mapping, smoke dispatch, RunRecorder concurrency).
use qala_ffi as w;
use serde_json::{json, Value};
use w::QalaError;

fn result_of(out: &str) -> Value {
    let v: Value = serde_json::from_str(out).unwrap();
    assert_eq!(v["v"], 1);
    v["result"].clone()
}

#[test]
fn uniffi_smoke_and_error_mapping() {
    assert_eq!(w::api_version(), 1);
    assert_eq!(result_of(&w::diagnose_planner("# Week 1\n## Day 1\nSquat / 3x5\n".into()).unwrap()), json!([]));
    assert!(!result_of(&w::exercise_catalog(r#"{"v":1}"#.into()).unwrap())["exercises"].as_array().unwrap().is_empty());
    assert_eq!(result_of(&w::calibrate(r#"{"v":1,"history":[]}"#.into()).unwrap())["fatigueSystemic"], 0);

    for bad in ["", "nope", "{}", r#"{"v":9}"#] {
        assert!(matches!(w::force_evaluate_text(bad.into()), Err(QalaError::InvalidInput(_))), "{bad}");
        assert!(matches!(w::calibrate(bad.into()), Err(QalaError::InvalidInput(_))), "{bad}");
    }
    let bad_date = r#"{"v":1,"state":{},"checkin":{"prs":8,"soreness":{}},"now":"yesterday"}"#;
    assert!(matches!(w::predict_readiness(bad_date.into()), Err(QalaError::Evaluation(_))));
}

#[test]
fn run_recorder_lifecycle_and_errors() {
    for bad in ["", "nope", "{}", r#"{"v":9}"#, r#"{"v":1,"opts":{"nope":1}}"#] {
        assert!(matches!(w::RunRecorder::new(bad.into()), Err(QalaError::InvalidInput(_))), "{bad}");
    }
    let rec = w::RunRecorder::new(r#"{"v":1}"#.into()).unwrap();
    assert!(matches!(rec.push_fix(r#"{"v":1}"#.into()), Err(QalaError::InvalidInput(_))));
    for i in 0..5 {
        let fix = json!({"v": 1, "t": i as f64, "lat": 47.6 + i as f64 * 2e-5, "lon": -122.3, "acc": 4.0}).to_string();
        assert_eq!(result_of(&rec.push_fix(fix).unwrap())["live"]["points"], json!(i + 1));
    }
    assert_eq!(result_of(&rec.advance().unwrap())["events"], json!([]));
    assert_eq!(result_of(&rec.finish().unwrap())["points"].as_array().unwrap().len(), 5);
    assert!(rec.finish().is_ok());
    let extra = json!({"v": 1, "t": 9.0, "lat": 47.6, "lon": -122.3, "acc": 4.0}).to_string();
    assert!(matches!(rec.push_fix(extra), Err(QalaError::Evaluation(_))));
    assert!(matches!(rec.advance(), Err(QalaError::Evaluation(_))));
}

#[test]
fn run_recorders_are_independent_and_thread_safe() {
    let a = w::RunRecorder::new(r#"{"v":1}"#.into()).unwrap();
    let b = w::RunRecorder::new(r#"{"v":1}"#.into()).unwrap();
    let fix = |t: f64| json!({"v": 1, "t": t, "lat": 47.6 + t * 2e-5, "lon": -122.3, "acc": 4.0}).to_string();
    let a2 = a.clone();
    let h = std::thread::spawn(move || {
        for t in 0..50 {
            a2.push_fix(fix(t as f64)).unwrap();
        }
    });
    b.push_fix(fix(0.0)).unwrap();
    h.join().unwrap();
    assert_eq!(result_of(&a.finish().unwrap())["points"].as_array().unwrap().len(), 50);
    assert_eq!(result_of(&b.finish().unwrap())["points"].as_array().unwrap().len(), 1);
}
