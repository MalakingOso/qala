//! End-to-end golden tests: replay every case in `testdata/golden/lspp/`
//! through the Rust port and compare against the recorded output (frozen when the TS oracle was deleted).
//!
//! Comparison rules (see the golden README):
//! - object key order matters (JSON objects compare as ordered key lists),
//!   except objects with `vtype` "set" or "history_entry" and evaluated sets
//!   (`isQuickAddSet`), whose field order depends on how the TS built them and
//!   is not data;
//! - an expected `"<uid>"` accepts any non-empty string;
//! - expected `"NaN"`, `"Infinity"`, `"-Infinity"` strings read as `null`
//!   (what `JSON.stringify` and the Rust serializer write for non-finite numbers);
//! - `liftoscriptNode` keys are dropped on both sides, the dumper's `$error`
//!   class marker is dropped from expected values, and a Rust `stateKeys`
//!   array reads as `{}` (what `JSON.stringify` writes for a JS `Set`);
//! - a `$pruned` output is compared against its `value`, with the actual output
//!   pruned the same way (a `reuse` nested inside another `reuse` is removed).
//!   The SHA-256 of the unpruned output is not checked: it covers real ids the
//!   Rust side cannot reproduce.

use std::fs;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};

use indexmap::IndexMap;
use serde::de::DeserializeOwned;
use serde::Serialize;
use serde_json::{Map, Value};

use qala_lspp::program;
use qala_lspp::runtime::{
    self, CoreProgram, CoreSettings, EngineBindingsInput, FinishDayOpts, LiftEntry, LiftSession, PlannedSet,
    RunAllOpts,
};
use qala_lspp::types::{
    IDayData, IEvaluatedProgram, IExerciseType, IHistoryEntry, IProgramState, IScriptBindings, ISettings, IStats,
};
use qala_lspp::util::generator::SequentialUid;
use qala_lspp::{planner_program, progress};

fn golden_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../testdata/golden/lspp")
}

fn load(path: &Path) -> Value {
    let text = fs::read_to_string(path).unwrap_or_else(|e| panic!("read {}: {e}", path.display()));
    serde_json::from_str(&text).unwrap_or_else(|e| panic!("parse {}: {e}", path.display()))
}

fn files_in(dir: &Path, prefix: &str) -> Vec<PathBuf> {
    let mut v: Vec<PathBuf> = fs::read_dir(dir)
        .unwrap_or_else(|e| panic!("read_dir {}: {e}", dir.display()))
        .filter_map(|e| e.ok().map(|e| e.path()))
        .filter(|p| {
            p.extension().is_some_and(|x| x == "json")
                && p.file_name().is_some_and(|n| n.to_string_lossy().starts_with(prefix))
        })
        .collect();
    v.sort();
    v
}

// ---------------------------------------------------------------------------
// comparison

/// Field order of these objects depends on how the TS built them (and, for
/// evaluated sets, on which scripts later assigned `weight`), not on data.
fn is_unordered_object(m: &Map<String, Value>) -> bool {
    matches!(m.get("vtype").and_then(Value::as_str), Some("set") | Some("history_entry"))
        || (m.contains_key("isQuickAddSet") && m.contains_key("askWeight"))
}

/// Expected side: non-finite number strings become null, lezer nodes and
/// `liftoscriptNode` keys are dropped.
fn norm_expected(v: &Value) -> Value {
    match v {
        Value::String(s) if s == "NaN" || s == "Infinity" || s == "-Infinity" => Value::Null,
        Value::Array(a) => Value::Array(a.iter().map(norm_expected).collect()),
        Value::Object(m) => {
            let mut out = Map::new();
            for (k, x) in m {
                if k == "liftoscriptNode" || k == "$error" {
                    continue;
                }
                out.insert(k.clone(), norm_expected(x));
            }
            Value::Object(out)
        }
        other => other.clone(),
    }
}

fn norm_actual(v: &Value) -> Value {
    match v {
        Value::Array(a) => Value::Array(a.iter().map(norm_actual).collect()),
        Value::Object(m) => {
            let mut out = Map::new();
            for (k, x) in m {
                if k == "liftoscriptNode" {
                    continue;
                }
                if k == "stateKeys" && x.is_array() {
                    out.insert(k.clone(), Value::Object(Map::new()));
                    continue;
                }
                out.insert(k.clone(), norm_actual(x));
            }
            Value::Object(out)
        }
        other => other.clone(),
    }
}

/// Removes every `reuse` that sits inside another `reuse`.
fn prune_reuse(v: &Value, in_reuse: bool) -> Value {
    match v {
        Value::Array(a) => Value::Array(a.iter().map(|x| prune_reuse(x, in_reuse)).collect()),
        Value::Object(m) => {
            let mut out = Map::new();
            for (k, x) in m {
                if k == "reuse" {
                    if in_reuse {
                        continue;
                    }
                    out.insert(k.clone(), prune_reuse(x, true));
                } else {
                    out.insert(k.clone(), prune_reuse(x, in_reuse));
                }
            }
            Value::Object(out)
        }
        other => other.clone(),
    }
}

fn short(v: &Value) -> String {
    let s = v.to_string();
    if s.len() > 160 {
        let mut end = 160;
        while !s.is_char_boundary(end) {
            end -= 1;
        }
        format!("{}...", &s[..end])
    } else {
        s
    }
}

/// First difference between actual and expected, as a path plus detail.
fn diff(actual: &Value, expected: &Value, path: &str) -> Option<String> {
    match (actual, expected) {
        (Value::String(a), Value::String(e)) if e == "<uid>" => {
            if a.is_empty() {
                Some(format!("{path}: expected a non-empty id, got empty string"))
            } else {
                None
            }
        }
        (Value::Number(a), Value::Number(e)) => {
            let (a, e) = (a.as_f64(), e.as_f64());
            if a == e {
                None
            } else {
                Some(format!("{path}: actual {a:?}, expected {e:?}"))
            }
        }
        (Value::Array(a), Value::Array(e)) => {
            if a.len() != e.len() {
                return Some(format!("{path}: array length actual {}, expected {}", a.len(), e.len()));
            }
            for (i, (x, y)) in a.iter().zip(e).enumerate() {
                if let Some(d) = diff(x, y, &format!("{path}[{i}]")) {
                    return Some(d);
                }
            }
            None
        }
        (Value::Object(a), Value::Object(e)) => {
            let unordered = is_unordered_object(e);
            if !unordered {
                let ak: Vec<&String> = a.keys().collect();
                let ek: Vec<&String> = e.keys().collect();
                if ak != ek {
                    let missing: Vec<&&String> = ek.iter().filter(|k| !a.contains_key(k.as_str())).collect();
                    let extra: Vec<&&String> = ak.iter().filter(|k| !e.contains_key(k.as_str())).collect();
                    if missing.is_empty() && extra.is_empty() {
                        return Some(format!("{path}: key order actual {ak:?}, expected {ek:?}"));
                    }
                    return Some(format!("{path}: keys missing {missing:?}, extra {extra:?}"));
                }
            } else {
                for k in e.keys() {
                    if !a.contains_key(k) {
                        return Some(format!("{path}: missing key {k}"));
                    }
                }
                for k in a.keys() {
                    if !e.contains_key(k) {
                        return Some(format!("{path}: extra key {k}"));
                    }
                }
            }
            for (k, ev) in e {
                if let Some(av) = a.get(k) {
                    if let Some(d) = diff(av, ev, &format!("{path}.{k}")) {
                        return Some(d);
                    }
                }
            }
            None
        }
        (a, e) if a == e => None,
        (a, e) => Some(format!("{path}: actual {}, expected {}", short(a), short(e))),
    }
}

// ---------------------------------------------------------------------------
// harness

#[derive(Default)]
struct Report {
    lines: Vec<String>,
    failures: Vec<String>,
}

impl Report {
    fn file(&mut self, name: &str, total: usize, failed: usize) {
        self.lines.push(format!("{name}: {}/{} passed", total - failed, total));
    }
    fn finish(self, group: &str) {
        let total_failed = self.failures.len();
        eprintln!("== {group} ==");
        for l in &self.lines {
            eprintln!("{l}");
        }
        for f in self.failures.iter().take(40) {
            eprintln!("FAIL {f}");
        }
        assert!(total_failed == 0, "{group}: {total_failed} golden case(s) failed");
    }
}

fn to_value<T: Serialize>(v: &T) -> Value {
    serde_json::to_value(v).unwrap_or(Value::Null)
}

fn from_value<T: DeserializeOwned>(v: &Value, what: &str) -> Result<T, String> {
    serde_json::from_value(v.clone()).map_err(|e| format!("deserialize {what}: {e}"))
}

/// Runs one case body, turning panics and errors into a failure message.
fn run_case(body: impl FnOnce() -> Result<Value, String>) -> Result<Value, String> {
    match catch_unwind(AssertUnwindSafe(body)) {
        Ok(r) => r,
        Err(p) => {
            let msg = p
                .downcast_ref::<String>()
                .cloned()
                .or_else(|| p.downcast_ref::<&str>().map(|s| s.to_string()))
                .unwrap_or_default();
            Err(format!("panic: {msg}"))
        }
    }
}

fn check(
    report: &mut Report,
    file: &str,
    name: &str,
    expected: &Value,
    actual: Result<Value, String>,
) -> bool {
    let actual = match actual {
        Ok(a) => a,
        Err(e) => {
            report.failures.push(format!("{file} / {name}: {e}"));
            return false;
        }
    };
    let (exp, act) = match expected.get("$pruned") {
        Some(_) => {
            let value = expected.get("value").cloned().unwrap_or(Value::Null);
            (norm_expected(&value), prune_reuse(&norm_actual(&actual), false))
        }
        None => (norm_expected(expected), norm_actual(&actual)),
    };
    match diff(&act, &exp, "$") {
        None => true,
        Some(d) => {
            report.failures.push(format!("{file} / {name}: {d}"));
            false
        }
    }
}

fn cases_of(doc: &Value) -> &[Value] {
    doc.get("cases").and_then(Value::as_array).map(|v| v.as_slice()).unwrap_or(&[])
}

fn str_of<'a>(v: &'a Value, key: &str) -> &'a str {
    v.get(key).and_then(Value::as_str).unwrap_or("")
}

struct Fixtures<'a> {
    doc: &'a Value,
}

impl Fixtures<'_> {
    fn program(&self, name: &str) -> Result<IEvaluatedProgram, String> {
        let v = self.doc.pointer(&format!("/fixtures/programs/{}", name.replace('~', "~0").replace('/', "~1")));
        from_value(v.ok_or_else(|| format!("no program fixture {name}"))?, "program fixture")
    }
    fn settings(&self, name: &str) -> Result<ISettings, String> {
        let v = self.doc.pointer(&format!("/fixtures/settings/{name}"));
        from_value(v.ok_or_else(|| format!("no settings fixture {name}"))?, "settings fixture")
    }
}

fn day_data_of(p: &IEvaluatedProgram, day: i64) -> Result<IDayData, String> {
    let d = program::get_program_day(p, day).ok_or_else(|| format!("no day {day}"))?;
    Ok(IDayData { week: Some(d.day_data.week), day: d.day_data.day, day_in_week: Some(d.day_data.day_in_week) })
}

// ---------------------------------------------------------------------------
// builtins

fn run_builtins(dir: &str) {
    let mut report = Report::default();
    for path in files_in(&golden_dir().join(dir), "") {
        let doc = load(&path);
        let fname = format!("{dir}/{}", path.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default());
        let cases = cases_of(&doc);
        let mut failed = 0;
        for case in cases {
            let name = str_of(case, "name");
            let fnname = str_of(case, "fn");
            let inputs = &case["inputs"];
            let actual = run_case(|| -> Result<Value, String> { match fnname {
                "PlannerProgram_evaluateText" => {
                    let weeks = planner_program::evaluate_text(str_of(inputs, "text"));
                    Ok(to_value(&weeks))
                }
                "forceEvaluateText" => {
                    let settings: ISettings = from_value(&inputs["settings"], "settings")?;
                    let mut uid = SequentialUid::new();
                    let p = runtime::force_evaluate_text(
                        str_of(inputs, "programText"),
                        str_of(inputs, "name"),
                        &settings,
                        &mut uid,
                    );
                    Ok(to_value(&p))
                }
                other => Err(format!("unknown fn {other}")),
            } });
            if !check(&mut report, &fname, name, &case["output"], actual) {
                failed += 1;
            }
        }
        report.file(&fname, cases.len(), failed);
    }
    report.finish(dir);
}

#[test]
fn golden_builtins() {
    run_builtins("builtins");
}

#[test]
fn golden_builtins_kg() {
    run_builtins("builtins_kg");
}

// ---------------------------------------------------------------------------
// next_history_entry.json

#[test]
fn golden_next_history_entry() {
    let mut report = Report::default();
    let path = golden_dir().join("next_history_entry.json");
    let doc = load(&path);
    let fx = Fixtures { doc: &doc };
    let fname = "next_history_entry.json";
    let cases = cases_of(&doc);
    let mut failed = 0;
    for case in cases {
        let name = str_of(case, "name");
        let inputs = &case["inputs"];
        let actual = run_case(|| match str_of(case, "fn") {
            "Program_nextHistoryEntry" => {
                let p = fx.program(str_of(inputs, "programRef"))?;
                let settings = fx.settings(str_of(inputs, "settingsRef"))?;
                let day = inputs["day"].as_i64().ok_or("day")?;
                let key = str_of(inputs, "exerciseKey");
                let index = inputs["index"].as_i64().ok_or("index")?;
                let stats: IStats = from_value(&inputs["stats"], "stats")?;
                let dd = day_data_of(&p, day)?;
                let pe = program::get_program_exercise_for_key_and_day(&p, day, key).ok_or("no program exercise")?;
                let mut uid = SequentialUid::new();
                let entry = program::next_history_entry(&p, &dd, index, &pe, &stats, &settings, &mut uid)
                    .map_err(|e: program::ProgramError| e.to_string())?;
                Ok(to_value(&entry))
            }
            "Program_nextDay" => {
                let p = fx.program(str_of(inputs, "programRef"))?;
                let day = inputs.get("day").and_then(Value::as_i64);
                Ok(Value::from(program::next_day(&p, day)))
            }
            "getDay" => {
                let p = fx.program(str_of(inputs, "programRef"))?;
                let day = inputs["day"].as_i64().ok_or("day")?;
                Ok(to_value(&runtime::get_day(&p, day)))
            }
            other => Err(format!("unknown fn {other}")),
        });
        if !check(&mut report, fname, name, &case["output"], actual) {
            failed += 1;
        }
    }
    report.file(fname, cases.len(), failed);
    report.finish("next_history_entry");
}

// ---------------------------------------------------------------------------
// finish_day*.json

fn engine_from(v: Option<&Value>) -> Result<Option<EngineBindingsInput>, String> {
    match v {
        Some(x) if !x.is_null() => Ok(Some(from_value(x, "engine")?)),
        _ => Ok(None),
    }
}

fn finish_day_files() -> Vec<PathBuf> {
    files_in(&golden_dir(), "finish_day")
}

#[test]
fn golden_finish_day() {
    let mut report = Report::default();
    for path in finish_day_files() {
        let doc = load(&path);
        let fx = Fixtures { doc: &doc };
        let fname = path.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
        let cases = cases_of(&doc);
        let mut failed = 0;
        for case in cases {
            let name = str_of(case, "name");
            let inputs = &case["inputs"];
            let actual = run_case(|| {
                let p = fx.program(str_of(inputs, "programRef"))?;
                let settings = fx.settings(str_of(inputs, "settingsRef"))?;
                let stats: IStats = from_value(&inputs["stats"], "stats")?;
                let day = inputs["day"].as_i64().ok_or("day")?;
                match str_of(case, "fn") {
                    "runAllFinishDayScripts" => {
                        let entries: Vec<IHistoryEntry> = from_value(&inputs["entries"], "entries")?;
                        let opts = inputs.get("opts");
                        let engine_by_key: IndexMap<String, EngineBindingsInput> =
                            match opts.and_then(|o| o.get("engineByKey")) {
                                Some(v) => from_value(v, "engineByKey")?,
                                None => IndexMap::new(),
                            };
                        let prompted: Option<IndexMap<String, IProgramState>> =
                            match opts.and_then(|o| o.get("userPromptedStateVars")) {
                                Some(v) => Some(from_value(v, "userPromptedStateVars")?),
                                None => None,
                            };
                        let engine_for = |e: &IHistoryEntry| -> Option<EngineBindingsInput> {
                            e.program_exercise_id.as_ref().and_then(|id| engine_by_key.get(id).copied())
                        };
                        let mut uid = SequentialUid::new();
                        let result = runtime::run_all_finish_day_scripts(
                            &p,
                            day,
                            &entries,
                            &settings,
                            &stats,
                            RunAllOpts {
                                on_error: None,
                                engine_for: Some(&engine_for),
                                user_prompted_state_vars: prompted.as_ref(),
                            },
                            &mut uid,
                        )
                        .map_err(|e| format!("threw: {}", e.message))?;
                        Ok(to_value(&result))
                    }
                    "runFinishDayScript" => {
                        let key = str_of(inputs, "exerciseKey");
                        let entry: IHistoryEntry = from_value(&inputs["entry"], "entry")?;
                        let pd_data = day_data_of(&p, day)?;
                        let pe = program::get_program_exercise_for_key_and_day(&p, day, key)
                            .ok_or("no program exercise")?;
                        let opts = inputs.get("opts").filter(|o| !o.is_null());
                        let engine = engine_from(opts.and_then(|o| o.get("engine")))?;
                        let prompted: Option<IProgramState> =
                            match opts.and_then(|o| o.get("userPromptedStateVars")) {
                                Some(v) => Some(from_value(v, "userPromptedStateVars")?),
                                None => None,
                            };
                        let result = runtime::run_finish_day_script(
                            &pe,
                            &p,
                            &pd_data,
                            &entry,
                            &settings,
                            &stats,
                            &FinishDayOpts { user_prompted_state_vars: prompted.as_ref(), engine: engine.as_ref() },
                        );
                        Ok(to_value(&result))
                    }
                    "runUpdateScriptForEntry" => {
                        let key = str_of(inputs, "exerciseKey");
                        let entry: IHistoryEntry = from_value(&inputs["entry"], "entry")?;
                        let pd_data = day_data_of(&p, day)?;
                        let pe = program::get_program_exercise_for_key_and_day(&p, day, key)
                            .ok_or("no program exercise")?;
                        let other: IndexMap<String, IProgramState> =
                            from_value(&inputs["otherStates"], "otherStates")?;
                        let set_index = inputs["setIndex"].as_i64().ok_or("setIndex")?;
                        let mut uid = SequentialUid::new();
                        let result = runtime::run_update_script_for_entry(
                            &entry, &pd_data, &pe, &other, set_index, &settings, &stats, &mut uid,
                        )
                        .map_err(|e| format!("threw: {e}"))?;
                        Ok(to_value(&result))
                    }
                    other => Err(format!("unknown fn {other}")),
                }
            });
            if !check(&mut report, &fname, name, &case["output"], actual) {
                failed += 1;
            }
        }
        report.file(&fname, cases.len(), failed);
    }
    report.finish("finish_day");
}

// ---------------------------------------------------------------------------
// bindings.json

fn opt_f64(v: &Value, key: &str) -> Option<f64> {
    v.get(key).and_then(Value::as_f64)
}

#[test]
fn golden_bindings() {
    let mut report = Report::default();
    let doc = load(&golden_dir().join("bindings.json"));
    let fname = "bindings.json";
    let cases = cases_of(&doc);
    let mut failed = 0;
    for case in cases {
        let name = str_of(case, "name");
        let inputs = &case["inputs"];
        let actual = run_case(|| match str_of(case, "fn") {
            "createEngineBindings" => {
                let input = engine_from(inputs.get("input"))?;
                Ok(to_value(&runtime::create_engine_bindings(input.as_ref())))
            }
            "applyEngineBindings" => {
                let settings: ISettings = from_value(&inputs["settings"], "settings")?;
                let dd: IDayData = from_value(&inputs["dayData"], "dayData")?;
                let exercise: Option<IExerciseType> = match inputs.get("exercise") {
                    Some(v) if !v.is_null() => Some(from_value(v, "exercise")?),
                    _ => None,
                };
                let mut b = progress::create_empty_script_bindings(&dd, &settings, exercise.as_ref());
                let input = engine_from(inputs.get("input"))?;
                runtime::apply_engine_bindings(&mut b, input.as_ref());
                Ok(to_value(&b))
            }
            "createScriptBindings" => {
                let settings: ISettings = from_value(&inputs["settings"], "settings")?;
                let dd: IDayData = from_value(&inputs["dayData"], "dayData")?;
                let entry: IHistoryEntry = from_value(&inputs["entry"], "entry")?;
                let bodyweight = match inputs.get("bodyweight") {
                    Some(v) if !v.is_null() => Some(from_value(v, "bodyweight")?),
                    _ => None,
                };
                let engine = engine_from(inputs.get("engine"))?;
                let b: IScriptBindings = runtime::create_script_bindings(
                    &dd,
                    &entry,
                    &settings,
                    opt_f64(inputs, "programNumberOfSets").unwrap_or(0.0),
                    bodyweight,
                    opt_f64(inputs, "setIndex"),
                    opt_f64(inputs, "setVariationIndex"),
                    opt_f64(inputs, "descriptionIndex"),
                    opt_f64(inputs, "exerciseVariationIndex"),
                    engine.as_ref(),
                );
                Ok(to_value(&b))
            }
            "createScriptFunctions" => {
                let settings: ISettings = from_value(&inputs["settings"], "settings")?;
                let _fns = runtime::create_script_functions(&settings);
                Ok(to_value(&runtime::script_function_names()))
            }
            "liftoscriptFnSignatures" => Ok(fn_signatures()),
            "qalaSettingsToLiftoscript" => {
                let core: CoreSettings = from_value(&inputs["coreSettings"], "coreSettings")?;
                Ok(to_value(&runtime::qala_settings_to_liftoscript(&core)))
            }
            "qalaExerciseIdToType" => Ok(to_value(&runtime::qala_exercise_id_to_type(str_of(inputs, "exerciseId")))),
            "qalaLiftEntryToHistoryEntry" => {
                let le: LiftEntry = from_value(&inputs["liftEntry"], "liftEntry")?;
                let planned: Option<Vec<PlannedSet>> = match inputs.get("planned") {
                    Some(v) if !v.is_null() => Some(from_value(v, "planned")?),
                    _ => None,
                };
                let mut uid = SequentialUid::new();
                let e = runtime::qala_lift_entry_to_history_entry(
                    &le,
                    inputs["index"].as_i64().ok_or("index")?,
                    planned.as_deref(),
                    inputs.get("programExerciseKey").and_then(Value::as_str),
                    &mut uid,
                );
                Ok(to_value(&e))
            }
            "qalaLiftSessionToHistoryRecord" => {
                let session: LiftSession = from_value(&inputs["session"], "session")?;
                let prog = match inputs.get("programRef").and_then(Value::as_str) {
                    Some(id) => Some(program_for_bindings(&doc, id)?),
                    None => None,
                };
                let mut uid = SequentialUid::new();
                let r = runtime::qala_lift_session_to_history_record(
                    &session,
                    inputs["day"].as_i64().ok_or("day")?,
                    str_of(inputs, "programName"),
                    prog.as_ref(),
                    &mut uid,
                );
                Ok(to_value(&r))
            }
            "evaluateQalaProgram" => {
                let cp: CoreProgram = from_value(&inputs["coreProgram"], "coreProgram")?;
                let cs: CoreSettings = from_value(&inputs["coreSettings"], "coreSettings")?;
                let mut uid = SequentialUid::new();
                Ok(to_value(&runtime::evaluate_qala_program(&cp, &cs, &mut uid)))
            }
            other => Err(format!("unknown fn {other}")),
        });
        if !check(&mut report, fname, name, &case["output"], actual) {
            failed += 1;
        }
    }
    report.file(fname, cases.len(), failed);
    report.finish("bindings");
}

/// `programRef` in bindings.json names a builtin program that the TS runner
/// evaluated with the default lb settings under the program's own text.
fn program_for_bindings(doc: &Value, id: &str) -> Result<IEvaluatedProgram, String> {
    if let Some(v) = doc.pointer(&format!("/fixtures/programs/{id}")) {
        return from_value(v, "program fixture");
    }
    let builtin = load(&golden_dir().join("builtins").join(format!("{id}.json")));
    let case = cases_of(&builtin)
        .iter()
        .find(|c| str_of(c, "fn") == "forceEvaluateText")
        .ok_or("no evaluated case")?;
    let settings: ISettings = from_value(&case["inputs"]["settings"], "settings")?;
    let mut uid = SequentialUid::new();
    Ok(runtime::force_evaluate_text(
        str_of(&case["inputs"], "programText"),
        str_of(&case["inputs"], "name"),
        &settings,
        &mut uid,
    ))
}

/// `liftoscriptFnSignatures`: argument names and arity per function, built
/// from the Rust signature table.
fn fn_signatures() -> Value {
    use qala_lspp::script_fns::{arg_signature, arity, IScriptFnName};
    let mut out = Map::new();
    for name in IScriptFnName::ALL {
        let a = arity(name);
        let mut entry = Map::new();
        match a.max {
            None => {
                entry.insert("args".to_string(), Value::Null);
                entry.insert("variadic".to_string(), Value::Bool(true));
            }
            Some(max) => {
                let args: Vec<Value> = (0..max)
                    .filter_map(|i| arg_signature(name, i))
                    .map(|s| {
                        let mut m = Map::new();
                        m.insert("name".to_string(), Value::String(s.name.to_string()));
                        m.insert("optional".to_string(), Value::Bool(s.optional));
                        Value::Object(m)
                    })
                    .collect();
                entry.insert("args".to_string(), Value::Array(args));
                entry.insert("variadic".to_string(), Value::Bool(false));
            }
        }
        out.insert(name.name().to_string(), Value::Object(entry));
    }
    Value::Object(out)
}

// ---------------------------------------------------------------------------
// exercise_lookup.json & exercise_functions.json

mod exercise_goldens {
    use super::*;
    use qala_lspp::exercise::*;
    use qala_lspp::muscle::*;
    use serde::Deserialize;
    use serde_json::json;

    #[derive(Deserialize)]
    struct GymEquipment {
        name: Option<String>,
        unit: Option<Unit>,
    }
    #[derive(Deserialize)]
    struct Gym {
        id: String,
        equipment: IndexMap<String, GymEquipment>,
    }
    #[derive(Deserialize)]
    struct Planner {
        #[serde(rename = "synergistMultiplier")]
        synergist_multiplier: f64,
    }
    #[derive(Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct TestSettings {
        units: Unit,
        exercises: CustomExercises,
        exercise_data: IndexMap<String, ExerciseData>,
        planner: Planner,
        muscle_groups: MuscleGroupsSettings,
        gyms: Vec<Gym>,
        current_gym_id: Option<String>,
    }
    impl TestSettings {
        fn gym(&self) -> Option<&Gym> {
            self.gyms.iter().find(|g| Some(&g.id) == self.current_gym_id.as_ref()).or_else(|| self.gyms.first())
        }
    }
    impl ExerciseSettings for TestSettings {
        fn units(&self) -> Unit { self.units }
        fn custom_exercises(&self) -> &CustomExercises { &self.exercises }
        fn exercise_data(&self, key: &str) -> Option<&ExerciseData> { self.exercise_data.get(key) }
        fn synergist_multiplier(&self) -> f64 { self.planner.synergist_multiplier }
        fn muscle_groups(&self) -> &MuscleGroupsSettings { &self.muscle_groups }
        fn custom_equipment_name(&self, eq: &str) -> Option<&str> { self.gym()?.equipment.get(eq)?.name.as_deref() }
        fn unit_for_exercise_type(&self, t: &ExerciseType) -> Unit {
            let data = self.exercise_data.get(&exercise_to_key(t));
            let eq = match data {
                Some(d) if d.equipment.is_some() || d.rounding.is_some() => {
                    let gid = self.gym().map(|g| g.id.clone()).unwrap_or_default();
                    d.equipment.as_ref().and_then(|m| m.get(&gid).cloned().flatten())
                }
                _ => t.equipment.clone(),
            };
            eq.filter(|e| !e.is_empty())
                .and_then(|e| self.gym().and_then(|g| g.equipment.get(&e)).and_then(|d| d.unit))
                .unwrap_or(self.units)
        }
    }

    fn jeq(a: &Value, b: &Value) -> bool {
        match (a, b) {
            (Value::Number(x), Value::Number(y)) => x.as_f64() == y.as_f64(),
            (Value::Array(x), Value::Array(y)) => x.len() == y.len() && x.iter().zip(y).all(|(p, q)| jeq(p, q)),
            (Value::Object(x), Value::Object(y)) => x.len() == y.len() && x.iter().all(|(k, v)| y.get(k).is_some_and(|w| jeq(v, w))),
            _ => a == b,
        }
    }
    fn check(what: &str, got: Value, want: &Value) {
        assert!(jeq(&got, want), "{what}\n  got:  {got}\n  want: {want}");
    }
    fn ex_json(e: Option<Exercise>) -> Value {
        match e {
            None => Value::Null,
            Some(e) => json!({
                "id": e.id, "name": e.name, "equipment": e.equipment, "defaultEquipment": e.default_equipment,
                "defaultWarmup": e.default_warmup, "types": e.types,
                "startingWeightKg": e.starting_weight_kg, "startingWeightLb": e.starting_weight_lb,
            }),
        }
    }
    fn etype(v: &Value) -> ExerciseType { serde_json::from_value(v.clone()).expect("type") }

    #[test]
    fn golden_exercise_lookup() {
        let g = load(&golden_dir().join("exercise_lookup.json"));
        let custom: CustomExercises = serde_json::from_value(g["customExercises"].clone()).unwrap();
        let none = CustomExercises::new();
        let results = g["results"].as_array().unwrap();
        assert!(results.len() > 1000);
        for r in results {
            let input = r["input"].as_str().unwrap();
            for (label, cx) in [("builtin", &none), ("custom", &custom)] {
                let want = &r[label];
                let w = format!("{label} {input:?}");
                check(&format!("findIdByName {w}"), json!(exercise_find_id_by_name(input, cx)), &want["findIdByName"]);
                check(&format!("findByName {w}"), ex_json(exercise_find_by_name(input, cx)), &want["findByName"]);
                check(&format!("findByNameAndEquipment {w}"), ex_json(exercise_find_by_name_and_equipment(input, cx)), &want["findByNameAndEquipment"]);
                check(&format!("findByNameEquipment {w}"), ex_json(exercise_find_by_name_equipment(cx, input, Some("cable"))), &want["findByNameEquipment"]);
                check(&format!("exists {w}"), json!(exercise_exists(input, cx)), &want["exists"]);
            }
        }
    }

    #[test]
    fn golden_exercise_functions() {
        let g = load(&golden_dir().join("exercise_functions.json"));
        let s: TestSettings = serde_json::from_value(g["settings"].clone()).unwrap();
        let none = CustomExercises::new();
        let cx = &s.exercises;

        assert!(g["perType"].as_array().unwrap().len() > 1000);
        for r in g["perType"].as_array().unwrap() {
            let t = etype(&r["type"]);
            let w = format!("{:?}", t);
            let e = exercise_get(&t, cx);
            let c = |name: &str, got: Value| check(&format!("{name} {w}"), got, &r[name]);
            c("key", json!(exercise_to_key(&t)));
            c("slug", json!(exercise_to_url_slug(&t)));
            c("externalUrl", json!(exercise_to_external_url(&t)));
            c("isUnilateral", json!(exercise_get_is_unilateral(&t, &s)));
            c("volumeMultiplier", json!(exercise_get_volume_multiplier(&t, &s)));
            c("fullName", json!(exercise_full_name(&e, &s, None)));
            c("fullNameLabel", json!(exercise_full_name(&e, &s, Some("lbl"))));
            c("reverseName", json!(exercise_reverse_name(&e, Some(&s))));
            c("nameWithEquipment", json!(exercise_name_with_equipment(&e, Some(&s))));
            c("get", ex_json(Some(e)));
            c("find", ex_json(exercise_find(&t, cx)));
            let o = exercise_onerm(&t, &s);
            c("onerm", json!({"value": o.value, "unit": o.unit}));
            c("rounding", json!(exercise_default_rounding(&t, &s)));
            c("notes", json!(exercise_get_notes(&t, &s)));
            c("isCustom", json!(exercise_is_custom(&t.id, cx)));
        }

        let mut plain: TestSettings = serde_json::from_value(g["settings"].clone()).unwrap();
        plain.exercises.clear();
        plain.exercise_data.clear();
        plain.muscle_groups.data.clear();
        for r in g["perMuscle"].as_array().unwrap() {
            let t = etype(&r["type"]);
            for (variant, st) in [("custom", &s), ("plain", &plain)] {
                let want = &r[variant];
                let w = format!("{variant} {:?}", t);
                let c = |name: &str, got: Value| check(&format!("{name} {w}"), got, &want[name]);
                c("defaultTarget", json!(exercise_default_target_muscles(&t, st)));
                c("target", json!(exercise_target_muscles(&t, st)));
                c("defaultSynergist", json!(exercise_default_synergist_muscles(&t, st)));
                c("synergist", json!(exercise_synergist_muscles(&t, st)));
                c("synergistMultipliers", json!(exercise_synergist_muscle_multipliers(&t, st)));
                c("targetGroups", json!(exercise_target_muscles_groups(&t, st)));
                c("defaultTargetGroups", json!(exercise_default_target_muscles_groups(&t, st)));
                c("synergistGroups", json!(exercise_synergist_muscles_groups(&t, st)));
                let gm = exercise_synergist_muscles_group_multipliers(&t, st);
                c("groupMultipliers", json!(gm));
                let got_keys: Vec<&String> = gm.keys().collect();
                let want_keys: Vec<&String> = want["groupMultipliers"].as_object().unwrap().keys().collect();
                assert_eq!(got_keys, want_keys, "group multiplier order {w}");
            }
        }

        for r in g["perId"].as_array().unwrap() {
            let id = r["id"].as_str().unwrap();
            let c = |name: &str, got: Value| check(&format!("{name} {id}"), got, &r[name]);
            let m = exercise_get_metadata(id);
            let want = &r["metadata"];
            check(&format!("metadata {id}"),
                json!({"bodyParts": m.body_parts, "targetMuscles": m.target_muscles, "synergistMuscles": m.synergist_muscles}),
                &json!({"bodyParts": want.get("bodyParts").cloned().unwrap_or(json!([])), "targetMuscles": want.get("targetMuscles").cloned().unwrap_or(json!([])), "synergistMuscles": want.get("synergistMuscles").cloned().unwrap_or(json!([]))}));
            assert_eq!(m.sorted_equipment, want.get("sortedEquipment").map(|v| serde_json::from_value(v.clone()).unwrap()));
            c("defaultEquipment", json!(exercise_default_equipment(id, &none)));
            c("defaultEquipmentCustom", json!(exercise_default_equipment(id, cx)));
            c("getById", ex_json(Some(exercise_get_by_id(id, cx))));
            c("findById", ex_json(exercise_find_by_id(id, cx)));
            c("findByIdBuiltin", ex_json(exercise_find_by_id(id, &none)));
        }

        for r in g["fromSlug"].as_array().unwrap() {
            let slug = r["slug"].as_str().unwrap();
            check(&format!("fromSlug {slug:?}"), exercise_from_url_slug(slug).map(|t| json!(t)).unwrap_or(Value::Null), &r["result"]);
        }
        for r in g["fromKey"].as_array().unwrap() {
            let t = exercise_from_key(r["key"].as_str().unwrap());
            check("fromKey id", json!(t.id), &r["id"]);
            check("fromKey equipment", json!(t.equipment), &r["equipment"]);
        }
        for r in g["names"].as_array().unwrap() {
            let n = r["name"].as_str().unwrap();
            check(&format!("nameError {n:?}"), json!(exercise_name_error(n)), &r["error"]);
            check(&format!("sanitize {n:?}"), json!(exercise_sanitize_name(n)), &r["sanitized"]);
        }
        for r in g["buildNames"].as_array().unwrap() {
            check("buildName", json!(exercise_build_name(r["name"].as_str().unwrap(), &s, r["label"].as_str(), r["equipment"].as_str())), &r["result"]);
        }
        for r in g["equipmentNames"].as_array().unwrap() {
            let e = r["equipment"].as_str().unwrap();
            check("equipmentName", json!(equipment_name(Some(e))), &r["plain"]);
            check("barKey", json!(equipment_to_bar_key(Some(e))), &r["barKey"]);
        }
        for r in g["eqSettingsNames"].as_array().unwrap() {
            let e = r["equipment"].as_str().unwrap();
            check("equipmentName settings", json!(equipment_name_with(Some(e), Some(&s))), &r["withSettings"]);
        }
        for r in g["eqCases"].as_array().unwrap() {
            check("eq", json!(exercise_eq(&etype(&r["a"]), &etype(&r["b"]))), &r["result"]);
        }
        assert_eq!((equipment_name(None).as_str(), equipment_to_bar_key(None)), ("", None));

        let all: Vec<Value> = exercise_all(cx).into_iter().map(|e| ex_json(Some(e))).collect();
        check("all", json!(all), &g["allList"]);
        let ids: Vec<String> = db().exercises.iter().take(5).map(|e| e.id.clone()).chain(["nope", "cCurl"].iter().map(|x| x.to_string())).collect();
        let by: Vec<Value> = exercise_get_by_ids(&ids, cx).into_iter().map(|e| ex_json(Some(e))).collect();
        check("getByIds", json!(by), &g["allBuiltin"]);

        for (unit, key) in [(Unit::Lb, "lb"), (Unit::Kg, "kg")] {
            let got: Value = warmup_values(unit).into_iter().map(|(k, sets)| {
                let arr: Vec<Value> = sets.into_iter().map(|s| json!({"reps": s.reps, "threshold": {"value": s.threshold.value, "unit": s.threshold.unit}, "value": s.value})).collect();
                (k.to_string(), Value::Array(arr))
            }).collect::<serde_json::Map<String, Value>>().into();
            check(&format!("warmups {key}"), got, &g["warmups"][key]);
        }

        let plain_mg = MuscleGroupsSettings::default();
        let f = &g["muscleGroupFns"];
        let cg = &s.muscle_groups;
        check("available", json!(muscle_get_available_muscle_groups(cg)), &f["available"]);
        check("availablePlain", json!(muscle_get_available_muscle_groups(&plain_mg)), &f["availablePlain"]);
        check("hidden", json!(muscle_get_hidden_muscle_groups(cg)), &f["hidden"]);
        for r in f["names"].as_array().unwrap() {
            check("group name", json!(muscle_get_muscle_group_name(r["group"].as_str().unwrap(), cg)), &r["name"]);
        }
        for r in f["musclesOf"].as_array().unwrap() {
            let gr = r["group"].as_str().unwrap();
            check("musclesOf custom", json!(muscle_get_muscles_from_screen_muscle(gr, cg)), &r["custom"]);
            check("musclesOf plain", json!(muscle_get_muscles_from_screen_muscle(gr, &plain_mg)), &r["plain"]);
        }
        for r in f["groupsOf"].as_array().unwrap() {
            let m = r["muscle"].as_str().unwrap();
            check("groupsOf custom", json!(muscle_get_screen_muscles_from_muscle(m, cg)), &r["custom"]);
            check("groupsOf plain", json!(muscle_get_screen_muscles_from_muscle(m, &plain_mg)), &r["plain"]);
            check("default table", json!(default_screen_muscles_of_muscle(m)), &r["plain"]);
        }
        for r in f["isDefault"].as_array().unwrap() {
            let ms: Vec<String> = serde_json::from_value(r["muscles"].clone()).unwrap();
            check("isDefault", json!(muscle_is_default_muscles(r["group"].as_str().unwrap(), &ms)), &r["result"]);
        }
        for r in f["imageUrls"].as_array().unwrap() {
            check("imageUrl", json!(muscle_image_url(r["muscle"].as_str().unwrap())), &r["url"]);
        }
        assert_eq!(available_muscles().len(), 39);
    }
}

#[test]
fn dry_run_matches_rotation_golden() {
    use qala_lspp::dry_run::{dry_run, DryRunOpts};
    let doc = load(&golden_dir().join("finish_day_rotation_gzclp.json"));
    let program: IEvaluatedProgram = from_value(&doc["fixtures"]["programs"]["gzclp"], "program").unwrap();
    let settings: ISettings = from_value(&doc["fixtures"]["settings"]["gzclp_settings"], "settings").unwrap();
    let cases = cases_of(&doc);
    let mut uid = SequentialUid::new();
    let res = dry_run(&program, &settings, &DryRunOpts { from_day: Some(1), sessions: Some(cases.len()), ..Default::default() }, &mut uid).unwrap();
    assert_eq!((res.sessions.len(), res.blank_sets), (cases.len(), 0));
    for (s, c) in res.sessions.iter().zip(cases) {
        assert_eq!(s.day, c["inputs"]["day"].as_i64().unwrap());
        let golden_entries = c["inputs"]["entries"].as_array().unwrap();
        assert_eq!(s.exercises.len(), golden_entries.len());
        for (ex, ge) in s.exercises.iter().zip(golden_entries) {
            assert_eq!(ex.key, ge["programExerciseId"].as_str().unwrap());
            let want_weights: Vec<f64> = ge["sets"].as_array().unwrap().iter().map(|x| x["weight"]["value"].as_f64().unwrap()).collect();
            let got_weights: Vec<f64> = ex.sets.iter().map(|x| x.weight.unwrap().value).collect();
            assert_eq!(got_weights, want_weights);
        }
    }
    assert_eq!(res.final_text, cases.last().unwrap()["output"]["plannerText"].as_str().unwrap());
}
