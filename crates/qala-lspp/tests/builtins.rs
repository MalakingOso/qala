//! Acceptance tests over all built-in programs (lb and kg variants):
//! dry-run, formatter idempotence & evaluation equivalence, and lint cleanliness.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

use qala_lspp::dry_run::{dry_run, DryRunOpts};
use qala_lspp::fmt::format_planner;
use qala_lspp::lint::lint_planner;
use qala_lspp::runtime;
use qala_lspp::types::ISettings;
use qala_lspp::util::generator::SequentialUid;
use serde_json::Value;

struct Program {
    file: String,
    text: String,
    name: String,
    settings: ISettings,
}

fn golden_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../testdata/golden/lspp")
}

fn programs() -> &'static [Program] {
    static PROGS: OnceLock<Vec<Program>> = OnceLock::new();
    PROGS.get_or_init(|| {
        let mut out = vec![];
        for dir in ["builtins", "builtins_kg"] {
            let mut files: Vec<_> = fs::read_dir(golden_dir().join(dir)).unwrap().map(|e| e.unwrap().path()).collect();
            files.sort();
            for f in files {
                let doc: Value = serde_json::from_str(&fs::read_to_string(&f).unwrap()).unwrap();
                let case = doc["cases"].as_array().unwrap().iter().find(|c| c["fn"] == "forceEvaluateText").unwrap();
                let inp = &case["inputs"];
                out.push(Program {
                    file: format!("{dir}/{}", f.file_name().unwrap().to_string_lossy()),
                    text: inp["programText"].as_str().unwrap().to_string(),
                    name: inp["name"].as_str().unwrap().to_string(),
                    settings: serde_json::from_value(inp["settings"].clone()).unwrap(),
                });
            }
        }
        out
    })
}

const KNOWN_BROKEN_SCRIPTS: &[&str] = &["builtins/gzcl-ggbb.json"];
const KNOWN_LINT: &[(&str, &str, usize)] = &[("builtins/arnoldgoldensix.json", "unused-state", 2)];
const STRIPPED: &[&str] = &["exerciseText", "text", "line", "offset", "from", "to"];

fn strip(v: &mut Value) {
    match v {
        Value::Object(m) => {
            for k in STRIPPED {
                m.remove(*k);
            }
            for (_, x) in m.iter_mut() {
                strip(x);
            }
        }
        Value::Array(a) => a.iter_mut().for_each(strip),
        _ => {}
    }
}

fn first_diff(a: &Value, b: &Value, path: &str) -> Option<String> {
    match (a, b) {
        (Value::Object(x), Value::Object(y)) => {
            for (k, v) in x {
                match y.get(k) {
                    None => return Some(format!("{path}.{k} missing after")),
                    Some(w) => if let Some(d) = first_diff(v, w, &format!("{path}.{k}")) { return Some(d); },
                }
            }
            y.keys().find(|k| !x.contains_key(*k)).map(|k| format!("{path}.{k} only after"))
        }
        (Value::Array(x), Value::Array(y)) => {
            if x.len() != y.len() {
                return Some(format!("{path} length {} vs {}", x.len(), y.len()));
            }
            x.iter().zip(y).enumerate().find_map(|(i, (v, w))| first_diff(v, w, &format!("{path}[{i}]")))
        }
        _ if a == b => None,
        _ => Some(format!("{path}: {} vs {}", a.to_string().chars().take(200).collect::<String>(), b.to_string().chars().take(200).collect::<String>())),
    }
}

fn assert_same(file: &str, what: &str, got: &Value, want: &Value) {
    if let Some(d) = first_diff(want, got, "$") {
        panic!("{file}: {what}: {d}");
    }
}

fn eval_json(text: &str, name: &str, settings: &ISettings) -> Value {
    let mut uid = SequentialUid::starting_at(0);
    let p = runtime::force_evaluate_text(text, name, settings, &mut uid);
    let mut v = serde_json::to_value(&p).unwrap();
    strip(&mut v);
    v
}

fn loosen_commas(line: &str) -> String {
    let cs: Vec<char> = line.chars().collect();
    let mut out = String::new();
    let mut i = 0;
    while i < cs.len() {
        let after_value = i > 0
            && (cs[i - 1].is_ascii_digit()
                || "+%".contains(cs[i - 1])
                || line[..line.char_indices().nth(i).map(|x| x.0).unwrap()].ends_with("lb")
                || line[..line.char_indices().nth(i).map(|x| x.0).unwrap()].ends_with("kg"));
        if cs[i] == ',' && cs.get(i + 1) == Some(&' ') && after_value {
            out.push_str(" ,");
            i += 2;
        } else {
            out.push(cs[i]);
            i += 1;
        }
    }
    out
}

fn mangle(text: &str) -> String {
    let mut out = String::new();
    let mut in_script = false;
    let pieces: Vec<&str> = text.split('\n').collect();
    for (idx, line) in pieces.iter().enumerate() {
        let last = idx + 1 == pieces.len();
        let opens = line.matches("{~").count();
        let closes = line.matches("~}").count();
        let plain = !in_script && !line.starts_with("//") && !line.starts_with('#') && opens == 0 && closes == 0;
        if plain && !line.trim().is_empty() {
            let mut l = loosen_commas(&line.replace(" / ", " \t/   "));
            if !l.starts_with(' ') && !l.starts_with('\t') {
                l = format!("  {l}");
            }
            out.push_str(&l);
            out.push_str("  \t");
            if !last {
                out.push_str("\r\n");
            }
        } else {
            out.push_str(line);
            if !last {
                out.push('\n');
            }
        }
        if opens > closes {
            in_script = true;
        } else if closes > opens {
            in_script = false;
        }
    }
    out
}

#[test]
fn every_builtin_dry_runs_without_changing_its_input() {
    let progs = programs();
    assert!(progs.len() >= 60);
    let mut script_errors = vec![];
    let mut known_seen = 0;
    for p in progs {
        let mut uid = SequentialUid::starting_at(0);
        let program = runtime::force_evaluate_text(&p.text, &p.name, &p.settings, &mut uid);
        let before = serde_json::to_string(&program).unwrap();
        let opts = DryRunOpts { through_week: Some(1), ..Default::default() };
        let mut uid = SequentialUid::starting_at(0);
        let res = dry_run(&program, &p.settings, &opts, &mut uid).unwrap_or_else(|e| panic!("{}: {e}", p.file));
        assert_eq!(serde_json::to_string(&program).unwrap(), before, "{}: input changed", p.file);
        assert!(!res.sessions.is_empty(), "{}: no sessions", p.file);
        for s in &res.sessions {
            for e in &s.errors {
                if KNOWN_BROKEN_SCRIPTS.contains(&p.file.as_str()) {
                    known_seen += 1;
                } else {
                    script_errors.push(format!("{} session {}: {e}", p.file, s.session));
                }
            }
        }
    }
    assert!(script_errors.is_empty(), "{} finish-day errors:\n{}", script_errors.len(), script_errors.join("\n"));
    assert!(known_seen > 0, "gzcl-ggbb no longer fails; drop it from KNOWN_BROKEN_SCRIPTS");
}

#[test]
fn fmt_is_idempotent_and_preserves_evaluation_on_builtins() {
    let progs = programs();
    assert!(progs.len() >= 60);
    let mut changed_by_mangle = 0;
    for p in progs {
        let (file, text, name, settings) = (&p.file, &p.text, &p.name, &p.settings);
        let base = eval_json(text, name, settings);
        let f1 = format_planner(text).unwrap_or_else(|e| panic!("{file}: {e}"));
        let f2 = format_planner(&f1).unwrap_or_else(|e| panic!("{file}: second pass: {e}"));
        assert_eq!(f1, f2, "{file}: fmt is not idempotent");
        assert_same(file, "evaluation changed after fmt", &eval_json(&f1, name, settings), &base);

        let ugly = mangle(text);
        if ugly != *text {
            changed_by_mangle += 1;
        }
        let g1 = format_planner(&ugly).unwrap_or_else(|e| panic!("{file}: mangled: {e}"));
        assert_eq!(format_planner(&g1).unwrap(), g1, "{file}: not idempotent on mangled input");
        assert_same(file, "mangle itself changed the evaluation", &eval_json(&ugly, name, settings), &base);
        assert_same(file, "evaluation changed after fmt of mangled text", &eval_json(&g1, name, settings), &base);
        assert_eq!(g1, f1, "{file}: fmt(mangle(x)) != fmt(x)");
    }
    assert!(changed_by_mangle >= 60);
}

#[test]
fn builtins_lint_clean_apart_from_known_hits() {
    let progs = programs();
    assert!(progs.len() >= 60);
    let mut unexpected = vec![];
    let mut seen: Vec<(String, &str, usize)> = vec![];
    for p in progs {
        for l in lint_planner(&p.text) {
            match seen.iter_mut().find(|s| s.0 == p.file && s.1 == l.code) {
                Some(s) => s.2 += 1,
                None => seen.push((p.file.clone(), l.code, 1)),
            }
            if !KNOWN_LINT.iter().any(|k| k.0 == p.file && k.1 == l.code) {
                unexpected.push(format!("{}:{}:{} {} {}", p.file, l.line, l.col, l.code, l.message));
            }
        }
    }
    assert!(unexpected.is_empty(), "{} unexpected lint hits on built-ins:\n{}", unexpected.len(), unexpected.join("\n"));
    for (file, code, count) in KNOWN_LINT {
        let got = seen.iter().find(|s| s.0 == *file && s.1 == *code).map(|s| s.2).unwrap_or(0);
        assert_eq!(got, *count, "{file} {code}");
    }
}
