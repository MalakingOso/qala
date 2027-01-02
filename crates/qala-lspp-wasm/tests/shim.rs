//! Native smoke tests for the wasm-bindgen shim exports: verifies every export
//! delegates cleanly and returns the `{"v":1,"result":...}` / `{"v":1,"error":...}` envelope.

use qala_lspp_wasm as w;
use serde_json::{json, Value};

fn result_of(env: &str) -> Value {
    let v: Value = serde_json::from_str(env).expect("envelope JSON");
    assert_eq!(v["v"], 1, "{env}");
    assert!(v.get("error").is_none(), "unexpected error: {env}");
    v["result"].clone()
}

fn error_kind(env: &str) -> String {
    let v: Value = serde_json::from_str(env).expect("envelope JSON");
    assert_eq!(v["v"], 1, "{env}");
    v["error"]["kind"].as_str().expect("error.kind").to_string()
}

#[test]
fn wasm_exports_return_envelopes_and_errors_are_values() {
    let core_settings = json!({"units": {"weight": "lb", "distance": "mi"}});
    let settings = result_of(&w::qala_settings_to_liftoscript(
        &json!({"v": 1, "coreSettings": core_settings}).to_string(),
    ));
    let text = "# Week 1\n## Day 1\nSquat / 1x5 100lb / progress: lp(5lb)\nSplit Squat / 1x8 ?+\n";
    let prog = result_of(&w::force_evaluate_text(
        &json!({"v": 1, "programText": text, "name": "t", "settings": settings}).to_string(),
    ));
    assert_eq!(result_of(&w::diagnose_planner(text)), json!([]));
    assert!(!result_of(&w::diagnose_planner("Squat / 3x")).as_array().unwrap().is_empty());
    assert_eq!(result_of(&w::dry_run(&json!({"v": 1, "program": prog, "settings": settings, "fromDay": 1, "sessions": 1}).to_string()))["sessions"][0]["day"], 1);
    assert_eq!(result_of(&w::unresolved_sets(&json!({"v": 1, "programText": text, "settings": settings}).to_string()))[0]["state"], "blank");
    assert_eq!(result_of(&w::lint_planner("# Week 1\n## Day 1\nSquat / 31x5 100lb\n"))[0]["code"], "too-many-sets");
    assert_eq!(result_of(&w::format_planner("Squat/3x5   100lb")), json!({"ok": true, "text": "Squat / 3x5 100lb\n", "changed": true}));

    for bad in ["", "nope", "{}", r#"{"v":9}"#] {
        assert_eq!(error_kind(&w::force_evaluate_text(bad)), "invalidInput");
        assert_eq!(error_kind(&w::dry_run(bad)), "invalidInput");
    }
}
