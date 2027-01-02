//! wasm-bindgen shim over `qala-lspp-json`. Every export takes a JSON string
//! and returns a JSON envelope string: `{"v":1,"result":...}` or
//! `{"v":1,"error":{"kind","message"}}`. Errors are values, never exceptions.
//! Request shapes and the uid arguments (`uids`, `uidSeed`) are documented in
//! `qala-lspp-json`. The exports are plain functions, so native tests call them directly.

use qala_lspp_json as api;
use wasm_bindgen::prelude::*;

#[wasm_bindgen(js_name = forceEvaluateText)]
pub fn force_evaluate_text(request: &str) -> String {
    api::envelope(api::force_evaluate_text(request))
}

#[wasm_bindgen(js_name = qalaSettingsToLiftoscript)]
pub fn qala_settings_to_liftoscript(request: &str) -> String {
    api::envelope(api::qala_settings_to_liftoscript(request))
}

#[wasm_bindgen(js_name = diagnosePlanner)]
pub fn diagnose_planner(request: &str) -> String {
    api::envelope(api::diagnose_planner(request))
}

#[wasm_bindgen(js_name = dryRun)]
pub fn dry_run(request: &str) -> String {
    api::envelope(api::dry_run(request))
}

#[wasm_bindgen(js_name = unresolvedSets)]
pub fn unresolved_sets(request: &str) -> String {
    api::envelope(api::unresolved_sets(request))
}

#[wasm_bindgen(js_name = lintPlanner)]
pub fn lint_planner(request: &str) -> String {
    api::envelope(api::lint_planner(request))
}

#[wasm_bindgen(js_name = formatPlanner)]
pub fn format_planner(request: &str) -> String {
    api::envelope(api::format_planner(request))
}

