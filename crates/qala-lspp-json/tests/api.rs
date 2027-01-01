//! JSON API boundary tests for `qala-lspp-json`: golden smoke per endpoint, UID options,
//! malformed input / error envelope contracts, and wire shapes for tools & catalog.

use std::fs;
use std::path::Path;

use qala_lspp_json as api;
use serde_json::{json, Map, Value};

fn load(rel: &str) -> Value {
    let path = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../testdata/golden/lspp").join(rel);
    serde_json::from_str(&fs::read_to_string(&path).unwrap()).unwrap()
}

fn case<'a>(doc: &'a Value, fn_name: &str) -> &'a Value {
    doc["cases"].as_array().unwrap().iter().find(|c| c["fn"] == fn_name).unwrap()
}

fn request_from(doc: &Value, case: &Value) -> String {
    let mut m = Map::new();
    m.insert("v".into(), Value::from(1));
    for (k, v) in case["inputs"].as_object().unwrap() {
        match k.as_str() {
            "programRef" => { m.insert("program".into(), doc["fixtures"]["programs"][v.as_str().unwrap()].clone()); }
            "settingsRef" => { m.insert("settings".into(), doc["fixtures"]["settings"][v.as_str().unwrap()].clone()); }
            _ => { m.insert(k.clone(), v.clone()); }
        }
    }
    Value::Object(m).to_string()
}

fn result_of(envelope: &str) -> Value {
    let v: Value = serde_json::from_str(envelope).expect("envelope JSON");
    assert_eq!(v["v"], 1, "{envelope}");
    assert!(v.get("error").is_none(), "unexpected error: {envelope}");
    v["result"].clone()
}

fn error_of(envelope: &str) -> (String, String) {
    let v: Value = serde_json::from_str(envelope).expect("envelope JSON");
    assert_eq!(v["v"], 1);
    let e = v.get("error").expect("error envelope");
    (e["kind"].as_str().unwrap_or("").into(), e["message"].as_str().unwrap_or("").into())
}

#[test]
fn golden_endpoints_smoke() {
    let gzclp = load("builtins/gzclp.json");
    let bindings = load("bindings.json");
    let nhe = load("next_history_entry.json");
    let fd1 = load("finish_day.json");
    let fd3 = load("finish_day_3.json");
    let fd4 = load("finish_day_4.json");

    let r = result_of(&api::force_evaluate_text(&request_from(&gzclp, case(&gzclp, "forceEvaluateText"))).unwrap());
    assert_eq!(r["name"], case(&gzclp, "forceEvaluateText")["output"]["name"]);
    let r = result_of(&api::evaluate_qala_program(&request_from(&bindings, case(&bindings, "evaluateQalaProgram"))).unwrap());
    assert!(r["weeks"].is_array());
    let r = result_of(&api::qala_settings_to_liftoscript(&request_from(&bindings, case(&bindings, "qalaSettingsToLiftoscript"))).unwrap());
    assert_eq!(r["units"], case(&bindings, "qalaSettingsToLiftoscript")["output"]["units"]);
    let r = result_of(&api::create_engine_bindings(&request_from(&bindings, case(&bindings, "createEngineBindings"))).unwrap());
    assert_eq!(r, case(&bindings, "createEngineBindings")["output"]);
    let r = result_of(&api::next_history_entry(&request_from(&nhe, case(&nhe, "Program_nextHistoryEntry"))).unwrap());
    assert_eq!(r["programExerciseId"], case(&nhe, "Program_nextHistoryEntry")["output"]["programExerciseId"]);
    let r = result_of(&api::get_day(&request_from(&nhe, case(&nhe, "getDay"))).unwrap());
    assert_eq!(r["day"], case(&nhe, "getDay")["output"]["day"]);
    let r = result_of(&api::run_all_finish_day_scripts(&request_from(&fd1, case(&fd1, "runAllFinishDayScripts"))).unwrap());
    assert_eq!(r["plannerText"], case(&fd1, "runAllFinishDayScripts")["output"]["plannerText"]);
    let r = result_of(&api::run_finish_day_script(&request_from(&fd3, case(&fd3, "runFinishDayScript"))).unwrap());
    assert!(r.is_object());
    let r = result_of(&api::run_update_script_for_entry(&request_from(&fd4, case(&fd4, "runUpdateScriptForEntry"))).unwrap());
    assert!(r.is_object());
}

#[test]
fn uid_arguments_and_determinism() {
    let doc = load("builtins/gzclp.json");
    let mut req: Value = serde_json::from_str(&request_from(&doc, case(&doc, "forceEvaluateText"))).unwrap();
    let a = api::force_evaluate_text(&req.to_string()).unwrap();
    assert_eq!(a, api::force_evaluate_text(&req.to_string()).unwrap());
    let id_with = |req: &Value| result_of(&api::force_evaluate_text(&req.to_string()).unwrap())["id"].as_str().unwrap().to_string();
    assert_eq!(id_with(&req), "aaaaaaaa");
    req["uidSeed"] = json!(26);
    assert_eq!(id_with(&req), "aaaaaaba");
    req["uids"] = json!(["fixedid1"]);
    assert_eq!(id_with(&req), "fixedid1");
}

#[test]
fn malformed_requests_and_error_envelopes() {
    let every: [fn(&str) -> api::ApiResult; 10] = [
        api::force_evaluate_text,
        api::evaluate_qala_program,
        api::qala_settings_to_liftoscript,
        api::create_engine_bindings,
        api::get_day,
        api::exercise_catalog,
        api::next_history_entry,
        api::run_update_script_for_entry,
        api::run_finish_day_script,
        api::run_all_finish_day_scripts,
    ];
    let bad = ["", "not json", "{", "null", "[]", "{}", r#"{"v":2}"#, r#"{"v":1}"#, r#"{"v":1,"day":"x"}"#, "\u{0}\u{ff}"];
    for f in every {
        for b in bad {
            match f(b) {
                Err(api::ApiError::InvalidInput(_)) => {}
                // createEngineBindings and exerciseCatalog have no required fields beyond v:1.
                Ok(s) if b.starts_with("{\"v\":1") => assert!(result_of(&s).is_object()),
                other => panic!("request {b:?}: {other:?}"),
            }
        }
    }

    let (kind, msg) = error_of(&api::envelope(api::force_evaluate_text("not json")));
    assert_eq!(kind, "invalidInput");
    assert!(msg.contains("not valid JSON"), "{msg}");
    let (kind, msg) = error_of(&api::envelope(api::get_day(r#"{"v":3}"#)));
    assert_eq!(kind, "invalidInput");
    assert!(msg.contains("unsupported request version 3"), "{msg}");

    let nhe = load("next_history_entry.json");
    let mut req: Value = serde_json::from_str(&request_from(&nhe, case(&nhe, "Program_nextHistoryEntry"))).unwrap();
    req["exerciseKey"] = json!("nope");
    assert!(matches!(api::next_history_entry(&req.to_string()), Err(api::ApiError::Evaluation(m)) if m.contains("nope")));
    req["day"] = json!(9999);
    assert!(matches!(api::next_history_entry(&req.to_string()), Err(api::ApiError::Evaluation(_))));
    let mut get: Value = serde_json::from_str(&request_from(&nhe, case(&nhe, "getDay"))).unwrap();
    get["day"] = json!(9999);
    assert_eq!(result_of(&api::get_day(&get.to_string()).unwrap()), Value::Null);
}

#[test]
fn tools_and_catalog_wire_shapes() {
    let cat = result_of(&api::exercise_catalog(r#"{"v":1}"#).unwrap());
    assert!(cat["equipmentNames"].is_object());
    let exs = cat["exercises"].as_array().unwrap();
    assert!(exs.len() >= 200);
    assert!(exs.iter().all(|e| e["description"].as_str().is_some_and(|d| !d.is_empty())), "every exercise has a description");
    for e in exs.iter().filter(|e| e["defaultEquipment"].is_string()) {
        for k in e["equipment"].as_array().unwrap().iter().filter(|k| **k != e["defaultEquipment"]) {
            assert!(e["descriptions"][k.as_str().unwrap()].is_string(), "{} has no description for {k}", e["id"]);
        }
    }
    assert!(exs.iter().any(|e| e["id"] == "squat" && e["equipment"].is_array() && e["startingWeightLb"].is_number()));

    assert_eq!(result_of(&api::diagnose_planner("# Week 1\n## Day 1\nSquat / 3x5 100lb\n").unwrap()), json!([]));
    let bad = result_of(&api::diagnose_planner("\u{1F3CB} Squat / 3x").unwrap());
    let d = bad.as_array().unwrap();
    assert!(!d.is_empty() && d[0]["to"].as_u64().unwrap() as usize <= "\u{1F3CB} Squat / 3x".encode_utf16().count());
    assert_eq!(d[0]["suggestion"], "put a rep count after the x, for example 3x5");
    assert_eq!(result_of(&api::diagnose_script("if (completedReps >= reps) { weights += 5lb }").unwrap()), json!([]));
    assert!(!result_of(&api::diagnose_script("if (completedReps >= ) { weights += }").unwrap()).as_array().unwrap().is_empty());

    let doc = load("finish_day_rotation_gzclp.json");
    let settings = doc["fixtures"]["settings"]["gzclp_settings"].clone();
    let dr = result_of(&api::dry_run(&json!({
        "v": 1, "programText": "# Week 1\n## Day 1\nSplit Squat / 2x8 ?+\n", "name": "t",
        "settings": settings, "sessions": 1
    }).to_string()).unwrap());
    assert_eq!((dr["blankSets"].as_u64(), dr["sessions"][0]["exercises"][0]["sets"][0]["blank"].as_bool()), (Some(2), Some(true)));
    assert_eq!(api::dry_run(&json!({"v": 1, "settings": settings}).to_string()).unwrap_err().kind(), "invalidInput");

    let unres = result_of(&api::unresolved_sets(&json!({
        "v": 1, "programText": "# Week 1\n## Day 1\nSplit Squat / 2x8 ?+\n", "settings": settings
    }).to_string()).unwrap());
    assert_eq!((unres.as_array().unwrap().len(), unres[0]["state"].as_str()), (2, Some("blank")));
    assert_eq!(api::unresolved_sets(&json!({"v": 1, "programText": "x"}).to_string()).unwrap_err().kind(), "invalidInput");

    let lint = result_of(&api::lint_planner("# Week 1\n## Day 1\nSquat / 3x5 100lb / progress: custom(spare: 1) {~ ~}\n").unwrap());
    assert_eq!(lint[0]["code"], "unused-state");
    let fmt = result_of(&api::format_planner("# Week 1\n## Day 1\nSquat /3x5,  1x5+ 100lb\n").unwrap());
    assert_eq!((fmt["ok"].as_bool(), fmt["changed"].as_bool()), (Some(true), Some(true)));
    assert_eq!(result_of(&api::format_planner(fmt["text"].as_str().unwrap()).unwrap())["changed"], false);
    assert_eq!(result_of(&api::format_planner("Squat / 3x").unwrap())["reason"], "syntax");
}
