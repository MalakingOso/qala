//! Liftosaur anatomical muscle names to the engine's short muscle ids.
//!
//! The liftosaur exercise library names muscles anatomically ("Gluteus Maximus", 39 names, the
//! `availableMuscles` list of `qala-lspp`). The engine keeps fatigue per short id (`glutes`,
//! `quads`, ...). An anatomical name that is missing from the table below would silently add no
//! fatigue, so the tests walk the whole library and fail on any name that does not map.

use qala_lspp::exercise;

/// The engine's muscle ids, sorted. Nothing in the table maps to `back`; it stays in the list
/// because the engine and the injury guard accept it as an id.
pub const ENGINE_MUSCLES: [&str; 16] = [
    "abs",
    "back",
    "biceps",
    "calves",
    "chest",
    "forearms",
    "frontdelts",
    "glutes",
    "hamstrings",
    "lats",
    "lowerback",
    "quads",
    "reardelts",
    "sidedelts",
    "triceps",
    "upperback",
];

/// Engine id for one liftosaur anatomical muscle name. Exact match on the library spelling;
/// `None` for a name that is not in the table.
pub fn engine_muscle(anatomical: &str) -> Option<&'static str> {
    let id = match anatomical {
        "Adductor Brevis" | "Adductor Longus" | "Pectineous" | "Quadriceps" | "Sartorius" => {
            "quads"
        }
        "Adductor Magnus" | "Hamstrings" => "hamstrings",
        "Biceps Brachii" | "Brachialis" => "biceps",
        "Brachioradialis" | "Wrist Extensors" | "Wrist Flexors" => "forearms",
        "Deltoid Anterior" => "frontdelts",
        "Deltoid Lateral" => "sidedelts",
        "Deltoid Posterior" | "Infraspinatus" | "Teres Minor" => "reardelts",
        "Erector Spinae" => "lowerback",
        "Gastrocnemius" | "Soleus" | "Tibialis Anterior" => "calves",
        "Gluteus Maximus" | "Gluteus Medius" | "Tensor Fasciae Latae" => "glutes",
        "Iliopsoas" | "Obliques" | "Rectus Abdominis" => "abs",
        "Latissimus Dorsi" | "Teres Major" => "lats",
        "Levator Scapulae"
        | "Splenius"
        | "Sternocleidomastoid"
        | "Trapezius Lower Fibers"
        | "Trapezius Middle Fibers"
        | "Trapezius Upper Fibers" => "upperback",
        "Pectoralis Major Clavicular Head"
        | "Pectoralis Major Sternal Head"
        | "Serratus Anterior" => "chest",
        "Triceps Brachii" => "triceps",
        _ => return None,
    };
    Some(id)
}

/// An exercise's muscles as engine ids. Both lists are deduplicated in first-seen order, and a
/// synergist that is also a target is dropped.
#[derive(Debug, Clone, PartialEq, Eq, Default, serde::Serialize, serde::Deserialize)]
pub struct ExerciseMuscles {
    pub targets: Vec<String>,
    pub synergists: Vec<String>,
}

/// Map anatomical target and synergist lists to engine ids (the pure part of
/// [`exercise_muscles`], also usable for custom exercises). A name that is not in the table is
/// skipped.
pub fn map_muscles<S: AsRef<str>>(targets: &[S], synergists: &[S]) -> ExerciseMuscles {
    let mut out = ExerciseMuscles::default();
    for name in targets {
        if let Some(id) = engine_muscle(name.as_ref()) {
            if !out.targets.iter().any(|t| t == id) {
                out.targets.push(id.to_string());
            }
        }
    }
    for name in synergists {
        if let Some(id) = engine_muscle(name.as_ref()) {
            let is_target = out.targets.iter().any(|t| t == id);
            if !is_target && !out.synergists.iter().any(|s| s == id) {
                out.synergists.push(id.to_string());
            }
        }
    }
    out
}

/// Engine muscles of a built-in liftosaur exercise (`squat`, `benchPress`, ...). `None` for an
/// id that is not in the compiled library. A library exercise with no target muscles (the
/// elliptical machine) yields empty `targets`.
pub fn exercise_muscles(exercise_id: &str) -> Option<ExerciseMuscles> {
    let ex = exercise::db().get(exercise_id)?;
    Some(map_muscles(
        &ex.meta.target_muscles,
        &ex.meta.synergist_muscles,
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    use qala_lspp::muscle;

    fn v(items: &[&str]) -> Vec<String> {
        items.iter().map(|s| s.to_string()).collect()
    }

    #[test]
    fn full_library_and_engine_muscle_invariants() {
        let available = muscle::available_muscles();
        assert_eq!(available.len(), 39);
        let mut seen = std::collections::BTreeSet::new();
        for m in available {
            let id = engine_muscle(m).unwrap_or_else(|| panic!("unmapped {m}"));
            assert!(ENGINE_MUSCLES.contains(&id), "{m} -> {id}");
            seen.insert(id);
        }
        for id in ENGINE_MUSCLES {
            if id != "back" {
                assert!(seen.contains(id), "{id} never produced");
            }
        }
        let mut sorted = ENGINE_MUSCLES;
        sorted.sort_unstable();
        assert_eq!(sorted, ENGINE_MUSCLES);

        let db = exercise::db();
        assert!(db.exercises.len() > 200);
        let mut without_target = Vec::new();
        for ex in &db.exercises {
            let m = exercise_muscles(&ex.id).expect("library id resolves");
            if m.targets.is_empty() { without_target.push(ex.id.as_str()); }
            for id in m.targets.iter().chain(m.synergists.iter()) {
                assert!(ENGINE_MUSCLES.contains(&id.as_str()), "{}: {id}", ex.id);
            }
            for s in &m.synergists {
                assert!(!m.targets.contains(s), "{}: {s} in both", ex.id);
            }
            for name in ex.meta.target_muscles.iter().chain(ex.meta.synergist_muscles.iter()) {
                assert!(engine_muscle(name).is_some(), "{}: unmapped {name}", ex.id);
            }
        }
        assert_eq!(without_target, ["ellipticalMachine", "shoulderPassThrough"]);
        assert!(!exercise_muscles("ellipticalMachine").unwrap().synergists.is_empty());
    }

    #[test]
    fn map_muscles_dedup_unknowns_and_core_lifts() {
        assert_eq!(engine_muscle(""), None);
        assert_eq!(engine_muscle("quadriceps"), None);
        assert_eq!(exercise_muscles("noSuchExercise"), None);
        assert_eq!(exercise_muscles("bench"), None);

        let m = map_muscles(
            &["Gluteus Medius", "Quadriceps", "Gluteus Maximus"],
            &["Soleus", "Quadriceps", "Gastrocnemius", "Hamstrings", "Unknown"],
        );
        assert_eq!(m, ExerciseMuscles { targets: v(&["glutes", "quads"]), synergists: v(&["calves", "hamstrings"]) });
        assert_eq!(map_muscles::<&str>(&[], &[]), ExerciseMuscles::default());

        for (id, t, s) in [
            ("squat", &["quads"][..], &["hamstrings", "glutes", "calves"][..]),
            ("benchPress", &["chest"], &["frontdelts", "triceps"]),
            ("deadlift", &["glutes"], &["hamstrings", "quads", "calves"]),
            ("overheadPress", &["frontdelts"], &["sidedelts", "chest", "upperback", "triceps"]),
            ("bentOverRow", &["lats", "upperback"], &["biceps", "forearms", "reardelts", "chest"]),
        ] {
            assert_eq!(exercise_muscles(id), Some(ExerciseMuscles { targets: v(t), synergists: v(s) }), "{id}");
        }
    }
}
