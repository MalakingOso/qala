//! Port of `models/exercise.ts`: the built-in exercise seed DB and the `Exercise_*` helpers that
//! the evaluation path reaches.
//!
//! The seed DB lives in `data/exercises.json` (exported once from the TS exercise list; the script is deleted, S28) and is
//! parsed once into a `OnceLock`.
//!
//! Known JS divergences: object key order for integer-like custom exercise ids (JS sorts them
//! first, `IndexMap` keeps insertion order), and `toLowerCase` special cases beyond what Rust's
//! `to_lowercase` does for the same code points.

use crate::js::{is_js_whitespace, js_trim};
use crate::types::{IAllCustomExercises, ICustomExercise, IExerciseType, ISettings, IUnit, IWeight};
use indexmap::IndexMap;
use serde::{Deserialize, Serialize};
use std::sync::OnceLock;

// ---------------------------------------------------------------------------------------
// Data types
// ---------------------------------------------------------------------------------------

/// `IMetaExercises`.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MetaExercises {
    #[serde(default)]
    pub body_parts: Vec<String>,
    #[serde(default)]
    pub target_muscles: Vec<String>,
    #[serde(default)]
    pub synergist_muscles: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sorted_equipment: Option<Vec<String>>,
}

/// `IExercise`. Built-in and custom exercises both resolve to this.
#[derive(Debug, Clone, PartialEq)]
pub struct Exercise {
    pub id: String,
    pub name: String,
    pub default_warmup: Option<u32>,
    pub equipment: Option<String>,
    pub default_equipment: Option<String>,
    pub types: Vec<String>,
    pub starting_weight_lb: f64,
    pub starting_weight_kg: f64,
}

// ---------------------------------------------------------------------------------------
// Seed DB
// ---------------------------------------------------------------------------------------

/// One entry of the seed DB: `allExercisesList[id]` merged with `metadata[id]`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BuiltinExercise {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub default_warmup: Option<u32>,
    #[serde(default)]
    pub default_equipment: Option<String>,
    #[serde(default)]
    pub types: Vec<String>,
    pub starting_weight_kg: f64,
    pub starting_weight_lb: f64,
    #[serde(flatten)]
    pub meta: MetaExercises,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct DbFile {
    equipments: Vec<String>,
    equipment_names: IndexMap<String, String>,
    exercises: Vec<BuiltinExercise>,
}

pub struct ExerciseDb {
    pub equipments: Vec<String>,
    pub equipment_names: IndexMap<String, String>,
    pub exercises: Vec<BuiltinExercise>,
    by_id: IndexMap<String, usize>,
    name_to_id: IndexMap<String, String>,
}

impl ExerciseDb {
    fn build(file: DbFile) -> ExerciseDb {
        let mut by_id = IndexMap::new();
        let mut name_to_id = IndexMap::new();
        for (i, e) in file.exercises.iter().enumerate() {
            by_id.insert(e.id.clone(), i);
            // Later entries overwrite earlier ones, like the TS reduce.
            name_to_id.insert(e.name.to_lowercase(), e.id.clone());
        }
        ExerciseDb {
            equipments: file.equipments,
            equipment_names: file.equipment_names,
            exercises: file.exercises,
            by_id,
            name_to_id,
        }
    }

    pub fn get(&self, id: &str) -> Option<&BuiltinExercise> {
        self.by_id.get(id).map(|&i| &self.exercises[i])
    }
}

static DB: OnceLock<ExerciseDb> = OnceLock::new();

/// The parsed seed DB. A malformed embedded file yields an empty DB (a unit test guards it).
pub fn db() -> &'static ExerciseDb {
    DB.get_or_init(|| {
        let file = serde_json::from_str::<DbFile>(include_str!("../data/exercises.json")).unwrap_or(DbFile {
            equipments: Vec::new(),
            equipment_names: IndexMap::new(),
            exercises: Vec::new(),
        });
        ExerciseDb::build(file)
    })
}

fn builtin_to_exercise(b: &BuiltinExercise) -> Exercise {
    Exercise {
        id: b.id.clone(),
        name: b.name.clone(),
        default_warmup: b.default_warmup,
        equipment: None,
        default_equipment: b.default_equipment.clone(),
        types: b.types.clone(),
        starting_weight_lb: b.starting_weight_lb,
        starting_weight_kg: b.starting_weight_kg,
    }
}

fn custom_to_exercise(c: &ICustomExercise) -> Exercise {
    Exercise {
        id: c.id.clone(),
        name: c.name.clone(),
        default_warmup: Some(45),
        equipment: None,
        default_equipment: c.default_equipment.clone(),
        types: c
            .types
            .iter()
            .flatten()
            .filter_map(|k| serde_json::to_value(k).ok()?.as_str().map(String::from))
            .collect(),
        starting_weight_lb: 0.0,
        starting_weight_kg: 0.0,
    }
}

/// `maybeGetExercise`: a custom exercise (deleted or not) wins over a built-in with the same id.
fn maybe_get_exercise(id: &str, custom: &IAllCustomExercises) -> Option<Exercise> {
    match custom.get(id) {
        Some(c) => Some(custom_to_exercise(c)),
        None => db().get(id).map(builtin_to_exercise),
    }
}

/// `getExercise`: unknown ids fall back to squat.
fn get_exercise(id: &str, custom: &IAllCustomExercises) -> Exercise {
    maybe_get_exercise(id, custom).unwrap_or_else(|| {
        db().get("squat").map(builtin_to_exercise).unwrap_or_else(|| Exercise {
            id: "squat".to_string(),
            name: "Squat".to_string(),
            default_warmup: None,
            equipment: None,
            default_equipment: None,
            types: Vec::new(),
            starting_weight_lb: 0.0,
            starting_weight_kg: 0.0,
        })
    })
}

fn with_equipment(mut e: Exercise, equipment: Option<String>) -> Exercise {
    e.equipment = equipment;
    e
}

/// `name.toLowerCase().replace(/\s*,\s*/g, ",")`.
fn normalize_exercise_name(name: &str) -> String {
    let lower = name.to_lowercase();
    let mut out = String::with_capacity(lower.len());
    let mut pending = String::new();
    let mut after_comma = false;
    for c in lower.chars() {
        if is_js_whitespace(c) {
            if !after_comma {
                pending.push(c);
            }
        } else if c == ',' {
            pending.clear();
            out.push(',');
            after_comma = true;
        } else {
            out.push_str(&pending);
            pending.clear();
            out.push(c);
            after_comma = false;
        }
    }
    out.push_str(&pending);
    out
}

// ---------------------------------------------------------------------------------------
// Equipment names
// ---------------------------------------------------------------------------------------

/// `equipmentName` without settings: the built-in display name, or "" for unknown equipment.
pub fn equipment_name(equipment: Option<&str>) -> String {
    equipment_name_with(equipment, None)
}

/// `equipmentName(equipment, equipmentSettings)`; the settings only supply custom names.
pub fn equipment_name_with(equipment: Option<&str>, settings: Option<&ISettings>) -> String {
    if let (Some(eq), Some(s)) = (equipment, settings) {
        if let Some(n) = crate::equipment::current_equipment(s).and_then(|e| e.get(eq)).and_then(|d| d.name.as_deref()) {
            if !n.is_empty() {
                return js_trim(n).to_string();
            }
        }
    }
    match equipment {
        Some(eq) => db().equipment_names.get(eq).cloned().unwrap_or_default(),
        None => String::new(),
    }
}

// ---------------------------------------------------------------------------------------
// Lookup
// ---------------------------------------------------------------------------------------

/// `Exercise_findById`.
pub fn exercise_find_by_id(id: &str, custom: &IAllCustomExercises) -> Option<Exercise> {
    maybe_get_exercise(id, custom)
}

/// First live and first deleted custom exercise id whose normalized name equals `key`
/// (the TS name index, built lazily per lookup here).
fn custom_name_lookup<'a>(custom: &'a IAllCustomExercises, key: &str) -> (Option<&'a str>, Option<&'a str>) {
    let mut live = None;
    let mut deleted = None;
    for ce in custom.values() {
        if ce.name.is_empty() || ce.id.is_empty() {
            continue;
        }
        if live.is_some() && deleted.is_some() {
            break;
        }
        let slot = if ce.is_deleted { &mut deleted } else { &mut live };
        if slot.is_none() && normalize_exercise_name(&ce.name) == key {
            *slot = Some(ce.id.as_str());
        }
    }
    (live, deleted)
}

/// `Exercise_findIdByName`. Live customs beat built-ins, built-ins beat deleted customs.
pub fn exercise_find_id_by_name(name: &str, custom: &IAllCustomExercises) -> Option<String> {
    let key = normalize_exercise_name(name);
    let (live, deleted) = custom_name_lookup(custom, &key);
    if let Some(id) = live {
        return Some(id.to_string());
    }
    if let Some(id) = db().name_to_id.get(&name.to_lowercase()) {
        if !id.is_empty() {
            return Some(id.clone());
        }
    }
    deleted.map(|s| s.to_string())
}

/// `Exercise_get`: unknown ids resolve to squat; equipment comes from `exercise_type`.
pub fn exercise_get(exercise_type: &IExerciseType, custom: &IAllCustomExercises) -> Exercise {
    with_equipment(get_exercise(&exercise_type.id, custom), exercise_type.equipment.clone())
}

/// `Exercise_findByName`: trims, resolves, equipment is the default.
pub fn exercise_find_by_name(name: &str, custom: &IAllCustomExercises) -> Option<Exercise> {
    let id = exercise_find_id_by_name(js_trim(name), custom)?;
    let e = exercise_find_by_id(&id, custom)?;
    let eq = e.default_equipment.clone();
    Some(with_equipment(e, eq))
}

/// `Exercise_findByNameEquipment`: resolves the name and stamps the given equipment on it.
pub fn exercise_find_by_name_equipment(custom: &IAllCustomExercises, name: &str, equipment: Option<&str>) -> Option<Exercise> {
    let id = exercise_find_id_by_name(name, custom)?;
    let e = exercise_find_by_id(&id, custom)?;
    Some(with_equipment(e, equipment.map(|s| s.to_string())))
}

/// `Exercise_findByNameAndEquipment`: parses "Name, Equipment" and resolves custom/built-in
/// collisions the same way the TS does.
pub fn exercise_find_by_name_and_equipment(name_and_equipment: &str, custom: &IAllCustomExercises) -> Option<Exercise> {
    // None: no comma. Some(None): comma but the suffix is not equipment (TS `null`).
    let mut equipment: Option<Option<String>> = None;
    let mut name: Option<String> = None;
    let parts: Vec<&str> = name_and_equipment.split(',').map(js_trim).collect();
    if parts.len() > 1 {
        let last = parts[parts.len() - 1].to_lowercase();
        let found = db()
            .equipments
            .iter()
            // "Dumbbells" is what the app's own settings call dumbbell equipment, so the text LS++ writes back says it for an exercise whose
            // usual equipment is another one ("Lunge, Dumbbells"); it has to read back as the same equipment.
            .find(|e| equipment_name(Some(e.as_str())).to_lowercase() == last || (e.as_str() == "dumbbell" && last == "dumbbells"));
        match found {
            Some(e) => {
                equipment = Some(Some(e.clone()));
                name = Some(parts[..parts.len() - 1].join(", "));
            }
            None => equipment = Some(None),
        }
    }
    let name = name.unwrap_or_else(|| name_and_equipment.to_string());
    let exercise_id = exercise_find_id_by_name(&name, custom);
    let equipment_is_null = matches!(equipment, Some(None));
    match exercise_id {
        Some(id) if !equipment_is_null => {
            if let Some(bare) = custom.get(&id) {
                let full_key = normalize_exercise_name(name_and_equipment);
                let (live, deleted) = custom_name_lookup(custom, &full_key);
                let full_id = live.or(if bare.is_deleted { deleted } else { None });
                if let Some(full_id) = full_id {
                    if full_id != id {
                        if let Some(e) = exercise_find_by_id(full_id, custom) {
                            return Some(e);
                        }
                    }
                }
            }
            let e = exercise_find_by_id(&id, custom)?;
            let eq = match equipment {
                Some(Some(eq)) => Some(eq),
                _ => e.default_equipment.clone(),
            };
            Some(with_equipment(e, eq))
        }
        _ => {
            let id = exercise_find_id_by_name(name_and_equipment, custom)?;
            exercise_find_by_id(&id, custom)
        }
    }
}

// ---------------------------------------------------------------------------------------
// Names
// ---------------------------------------------------------------------------------------

/// `Exercise_buildName`.
pub fn exercise_build_name(name: &str, settings: &ISettings, label: Option<&str>, equipment: Option<&str>) -> String {
    let mut s = name.to_string();
    if let Some(eq) = equipment.filter(|e| !e.is_empty()) {
        s = format!("{}, {}", name, equipment_name_with(Some(eq), Some(settings)));
    }
    if let Some(l) = label.filter(|l| !l.is_empty()) {
        s = format!("{}: {}", l, s);
    }
    s
}

/// `Exercise_fullName`: the equipment is appended only when it differs from the default.
pub fn exercise_full_name(exercise: &Exercise, settings: &ISettings, label: Option<&str>) -> String {
    let equipment = match &exercise.equipment {
        Some(e) if exercise.default_equipment.as_ref() != Some(e) => Some(e.as_str()),
        _ => None,
    };
    exercise_build_name(&exercise.name, settings, label, equipment)
}

// ---------------------------------------------------------------------------------------
// Settings-dependent helpers
// ---------------------------------------------------------------------------------------

/// `Exercise_getIsUnilateral`.
pub fn exercise_get_is_unilateral(t: &IExerciseType, settings: &ISettings) -> bool {
    if let Some(v) = settings.exercise_data.get(&t.to_key()).and_then(|d| d.is_unilateral) {
        return v;
    }
    match t.id.as_str() {
        "bulgarianSplitSquat" | "concentrationCurl" | "reverseGripConcentrationCurl" | "bentOverOneArmRow"
        | "cableKickback" | "cableTwist" | "russianTwist" | "lunge" | "reverseLunge" | "splitSquat" | "stepUp"
        | "pistolSquat" | "singleLegBridge" | "singleLegDeadlift" | "sideBend" | "sideCrunch" | "sideHipAbductor"
        | "sideLyingClam" | "sidePlank" | "singleLegCalfRaise" | "singleLegGluteBridgeBench"
        | "singleLegGluteBridgeStraight" | "singleLegGluteBridgeBentKnee" | "singleLegHipThrust" => true,
        "bicepCurl" | "wristCurl" | "reverseWristCurl" | "seatedPalmsUpWristCurl" | "hammerCurl" | "preacherCurl"
        | "reverseCurl" | "lyingBicepCurl" | "inclineCurl" => t.equipment.as_deref() == Some("dumbbell"),
        _ => false,
    }
}

// Warmups ------------------------------------------------------------------------------

/// One row of `warmupValues(units)`: sets of `reps` at `value` times the working weight, used
/// when the working weight is above `threshold`.
#[derive(Debug, Clone, PartialEq)]
pub struct WarmupSetSpec {
    pub reps: u32,
    pub threshold: IWeight,
    pub value: f64,
}

/// `warmupValues(units)`, keyed by `defaultWarmup` (10, 45, 95).
pub fn warmup_values(units: IUnit) -> IndexMap<u32, Vec<WarmupSetSpec>> {
    // (threshold lb, threshold kg, value) per set, 5 reps each.
    type Row = (f64, f64, f64);
    let table: [(u32, [Row; 3]); 3] = [
        (10, [(60.0, 30.0, 0.3), (30.0, 15.0, 0.5), (10.0, 5.0, 0.8)]),
        (45, [(120.0, 60.0, 0.3), (90.0, 45.0, 0.5), (45.0, 20.0, 0.8)]),
        (95, [(150.0, 70.0, 0.3), (125.0, 60.0, 0.5), (95.0, 40.0, 0.8)]),
    ];
    table
        .iter()
        .map(|(key, rows)| {
            let sets = rows
                .iter()
                .map(|&(lb, kg, value)| WarmupSetSpec {
                    reps: 5,
                    threshold: IWeight { value: if units == IUnit::Lb { lb } else { kg }, unit: units },
                    value,
                })
                .collect();
            (*key, sets)
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn name_normalization_and_dumbbells_alias() {
        assert_eq!(normalize_exercise_name("Bench Press ,  Barbell"), "bench press,barbell");
        assert_eq!(normalize_exercise_name(" A ,B , C "), " a,b,c ");
        assert_eq!(normalize_exercise_name(",,"), ",,");
        assert_eq!(normalize_exercise_name("a  b"), "a  b");
        let e = exercise_find_by_name_and_equipment("Lunge, Dumbbells", &IAllCustomExercises::new()).expect("lunge");
        assert_eq!((e.id.as_str(), e.equipment.as_deref()), ("lunge", Some("dumbbell")));
    }
}
