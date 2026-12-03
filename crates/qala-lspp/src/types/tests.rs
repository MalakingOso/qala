//! Serde shape unit tests and shared `settings_named` fixture.

use serde_json::{json, Value};
use super::*;

#[test]
fn serde_shapes_numbers_values_vtypes_and_timers() {
    assert_eq!(serde_json::to_string(&IWeight { value: 135.0, unit: IUnit::Lb }).unwrap(), r#"{"value":135,"unit":"lb"}"#);
    assert_eq!(serde_json::to_string(&IWeight { value: 2.5, unit: IUnit::Kg }).unwrap(), r#"{"value":2.5,"unit":"kg"}"#);
    assert_eq!(serde_json::to_string(&IWeight { value: -0.0, unit: IUnit::Kg }).unwrap(), r#"{"value":0,"unit":"kg"}"#);

    assert_eq!(serde_json::from_value::<ScriptValue>(json!(5)).unwrap(), ScriptValue::Number(5.0));
    assert!(serde_json::from_value::<ScriptValue>(json!({"value": 100, "unit": "lb"})).unwrap().is_weight());
    assert!(serde_json::from_value::<ScriptValue>(json!({"value": 85, "unit": "%"})).unwrap().is_percentage());
    assert!(serde_json::from_value::<ScriptValue>(json!({"value": 1, "unit": "stone"})).is_err());

    assert!(serde_json::from_value::<ISet>(json!({"vtype": "history_entry", "id": "x", "index": 0})).is_err());
    let ok = json!({"vtype": "set", "id": "x", "index": 0});
    assert_eq!(serde_json::to_value(&serde_json::from_value::<ISet>(ok.clone()).unwrap()).unwrap(), ok);

    let t: ISettingsTimers = serde_json::from_value(json!({"warmup": null, "workout": 90})).unwrap();
    assert_eq!((t.warmup, t.workout), (Some(None), Some(Some(90.0))));
    assert_eq!(serde_json::to_value(&t).unwrap(), json!({"warmup": null, "workout": 90}));
    assert_eq!(serde_json::to_value(&serde_json::from_value::<ISettingsTimers>(json!({})).unwrap()).unwrap(), json!({}));

    let iv = json!([[1700000000000i64, null], [5, 7]]);
    let i: IIntervals = serde_json::from_value(iv.clone()).unwrap();
    assert_eq!(i[0].1, None);
    assert_eq!(serde_json::to_value(&i).unwrap(), iv);
}

#[test]
fn error_either_bindings_and_updates_shapes() {
    for v in [
        json!({"type": "unknownVariable", "data": {"name": "foo"}, "subject": "Squat"}),
        json!({"type": "parse"}),
        json!({"type": "fnArity", "data": {"fn": "round", "expected": "1-2", "got": 3}}),
        json!({"type": "reuseSelf", "data": {"section": "progress"}}),
    ] {
        let d: IErrorDetails = serde_json::from_value(v.clone()).unwrap();
        assert_eq!(serde_json::to_value(&d).unwrap(), v);
    }

    let p = IPlannerSyntaxPointer { line: 3, offset: 4, from: 10, to: 12 };
    let e = PlannerSyntaxError::from_point(Some("Squat"), "bad", p, IErrorKind::Parse.into());
    assert_eq!((e.message.as_str(), e.details.subject.as_deref()), ("Squat: bad (3:4)", Some("Squat")));
    assert_eq!(PlannerSyntaxError::from_point(None, "bad", p, IErrorKind::Parse.into()).to_string(), "bad (3:4)");

    let ok: IEither<Vec<i64>, String> = serde_json::from_value(json!({"success": true, "data": [1, 2]})).unwrap();
    assert_eq!(ok, IEither::Success(vec![1, 2]));
    let err: IEither<Vec<i64>, String> = serde_json::from_value(json!({"success": false, "error": "no"})).unwrap();
    assert_eq!(err.error().map(String::as_str), Some("no"));
    assert!(serde_json::from_value::<IEither<i64, i64>>(json!({"success": true})).is_err());

    let bv = json!({
        "day": 1, "week": 1, "dayInWeek": 1, "originalWeights": [], "weights": [], "completedWeights": [],
        "rm1": {"value": 100, "unit": "lb"}, "reps": [5, null], "minReps": [], "amraps": [], "askweights": [],
        "logrpes": [], "timers": [], "setTime": [], "completedSetTime": [], "completedSetTimeLeft": [],
        "RPE": [], "completedRPE": [], "completedReps": [null], "completedRepsLeft": [], "isCompleted": [0, 1],
        "w": [], "r": [], "mr": [], "cr": [], "cw": [], "ns": 0, "programNumberOfSets": 0, "numberOfSets": 0,
        "completedNumberOfSets": 0, "setVariationIndex": 1, "exerciseVariationIndex": 1,
        "bodyweight": {"value": 0, "unit": "lb"}, "descriptionIndex": 1, "setIndex": 0
    });
    let b: IScriptBindings = serde_json::from_value(bv).unwrap();
    assert_eq!((b.reps.as_slice(), b.readiness, b.soreness, b.deload), (&[Some(5.0), None][..], 1.0, 1.0, 0.0));

    let uv = json!({"type": "weights", "value": {"value": {"value": 5, "unit": "lb"}, "op": "+=", "target": ["*", 1, "_"]}});
    let u: ILiftoscriptEvaluatorUpdate = serde_json::from_value(uv.clone()).unwrap();
    assert_eq!(serde_json::to_value(&u).unwrap(), uv);
}

/// The shared settings fixture (`testdata/unit/settings.json`) for the unit tests.
pub(crate) fn settings_named(name: &str) -> ISettings {
    let mut v: Value = serde_json::from_str(include_str!("../../testdata/unit/settings.json")).expect("settings json");
    match name {
        "other" => v["currentGymId"] = json!("other"),
        "kg" => v["units"] = json!("kg"),
        _ => {}
    }
    serde_json::from_value(v).expect("settings")
}
