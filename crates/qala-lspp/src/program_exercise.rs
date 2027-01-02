//! Port of `models/programExercise.ts`.
//!

use crate::planner_program_exercise as ppe;
use crate::program_set;
use crate::types::{
    IEvaluatedProgram, IExerciseType, ILiftoscriptEvaluatorUpdate, IPlannerProgramExercise,
    IPlannerProgramExerciseEvaluatedSet,     ISettings, ITargetIndex, IUnit, ScriptValue, WeightOrPct,
};
use crate::util::math::{self, IAssignmentOp};
use crate::weight;

/// `target[i] === "*" || target[i] === n`; a missing or `"_"` entry never matches.
fn target_matches(target: &[ITargetIndex], i: usize, n: usize) -> bool {
    match target.get(i) {
        Some(ITargetIndex::Wildcard) => true,
        Some(ITargetIndex::Index(x)) => *x == n as f64,
        _ => false,
    }
}

/// JS `Array.prototype.splice(start)` start clamp.
fn splice_start(len: usize, start: f64) -> usize {
    let rel = if start.is_nan() { 0.0 } else { start.trunc() };
    if rel < 0.0 {
        let from_end = len as f64 + rel;
        if from_end < 0.0 {
            0
        } else {
            from_end as usize
        }
    } else if rel > len as f64 {
        len
    } else {
        rel as usize
    }
}

/// `arr[index]` for a JS number index: `Some` only for an integer in range.
fn js_index(index: f64, len: usize) -> Option<usize> {
    if index.is_nan() || index != index.trunc() || index < 0.0 || index >= len as f64 {
        None
    } else {
        Some(index as usize)
    }
}

fn update_parts(
    update: &ILiftoscriptEvaluatorUpdate,
) -> (&'static str, ScriptValue, IAssignmentOp, &[ITargetIndex]) {
    use ILiftoscriptEvaluatorUpdate as U;
    let num = |v: &crate::types::ILiftoscriptVariableValue<crate::types::JsNumber>| {
        ScriptValue::Number(v.value.0)
    };
    match update {
        U::SetVariationIndex(v) => ("setVariationIndex", num(v), v.op, &v.target),
        U::ExerciseVariationIndex(v) => ("exerciseVariationIndex", num(v), v.op, &v.target),
        U::DescriptionIndex(v) => ("descriptionIndex", num(v), v.op, &v.target),
        U::Reps(v) => ("reps", num(v), v.op, &v.target),
        U::MinReps(v) => ("minReps", num(v), v.op, &v.target),
        U::Weights(v) => ("weights", v.value, v.op, &v.target),
        U::Timers(v) => ("timers", num(v), v.op, &v.target),
        U::SetTime(v) => ("setTime", num(v), v.op, &v.target),
        U::Rpe(v) => ("RPE", num(v), v.op, &v.target),
        U::Logrpes(v) => ("logrpes", num(v), v.op, &v.target),
        U::Amraps(v) => ("amraps", num(v), v.op, &v.target),
        U::Askweights(v) => ("askweights", num(v), v.op, &v.target),
        U::NumberOfSets(v) => ("numberOfSets", num(v), v.op, &v.target),
    }
}

/// `ProgramExercise_applyVariables`: applies the updates a script produced to
/// every matching exercise of the evaluated program, in place.
pub fn apply_variables(
    program_exercise_key: &str,
    program: &mut IEvaluatedProgram,
    updates: &[ILiftoscriptEvaluatorUpdate],
    settings: &ISettings,
) {
    for update in updates {
        let (key, value, op, target) = update_parts(update);
        for week_index in 0..program.weeks.len() {
            for day_in_week_index in 0..program.weeks[week_index].days.len() {
                for exercise_pos in 0..program.weeks[week_index].days[day_in_week_index]
                    .exercises
                    .len()
                {
                    let exercise = &mut program.weeks[week_index].days[day_in_week_index].exercises
                        [exercise_pos];
                    if exercise.exercise_type.is_none() || exercise.key != program_exercise_key {
                        continue;
                    }
                    apply_to_exercise(
                        exercise,
                        key,
                        value,
                        op,
                        target,
                        week_index,
                        day_in_week_index,
                        settings,
                    );
                }
            }
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn apply_to_exercise(
    exercise: &mut IPlannerProgramExercise,
    key: &str,
    value: ScriptValue,
    op: IAssignmentOp,
    target: &[ITargetIndex],
    week_index: usize,
    day_in_week_index: usize,
    settings: &ISettings,
) {
    let exercise_type = exercise.exercise_type.clone().unwrap_or_default();
    let week_day_match = target_matches(target, 0, week_index + 1)
        && target_matches(target, 1, day_in_week_index + 1);
    for variation_index in 0..exercise.evaluated_set_variations.len() {
        let variation_match = week_day_match && target_matches(target, 2, variation_index + 1);
        let sets = &mut exercise.evaluated_set_variations[variation_index].sets;
        if variation_match && key == "numberOfSets" {
            if let ScriptValue::Number(v) = value {
                let new_value = math::apply_op(sets.len() as f64, v, op);
                let default_set = IPlannerProgramExerciseEvaluatedSet {
                    maxrep: Some(1.0),
                    weight: Some(WeightOrPct::Weight(weight::build(100.0, IUnit::Lb))),
                    log_rpe: false,
                    is_amrap: false,
                    is_quick_add_set: false,
                    ask_weight: false,
                    ..Default::default()
                };
                let last_set = sets.last().cloned().unwrap_or(default_set);
                sets.truncate(splice_start(sets.len(), new_value));
                let mut i = sets.len() as f64;
                while i < new_value {
                    sets.push(last_set.clone());
                    i += 1.0;
                }
            }
        }
        for (set_index, set) in sets.iter_mut().enumerate() {
            if variation_match && target_matches(target, 3, set_index + 1) {
                let set_key = match key {
                    "RPE" => Some(SetKey::Rpe),
                    "reps" => Some(SetKey::Maxrep),
                    "minReps" => Some(SetKey::Minrep),
                    "timers" => Some(SetKey::Timer),
                    "setTime" => Some(SetKey::SetTimer),
                    "weights" => Some(SetKey::Weight),
                    "amraps" => Some(SetKey::IsAmrap),
                    "logrpes" => Some(SetKey::LogRpe),
                    "askweights" => Some(SetKey::AskWeight),
                    _ => None,
                };
                if let Some(k) = set_key {
                    operation(&exercise_type, set, settings, k, value, op);
                }
            }
        }
    }
    if !week_day_match {
        return;
    }
    let ScriptValue::Number(v) = value else {
        return;
    };
    match key {
        "setVariationIndex" => {
            let mut index_value = if op == IAssignmentOp::Assign {
                v - 1.0
            } else {
                let current = ppe::current_evaluated_set_variation_index(exercise) as f64;
                weight::apply_op(
                    None,
                    ScriptValue::Number(current),
                    ScriptValue::Number(v),
                    op,
                )
                .value()
            };
            index_value %= exercise.evaluated_set_variations.len() as f64;
            for s in exercise.evaluated_set_variations.iter_mut() {
                s.is_current = false;
            }
            if let Some(i) = js_index(index_value, exercise.evaluated_set_variations.len()) {
                exercise.evaluated_set_variations[i].is_current = true;
            }
        }
        "exerciseVariationIndex" => {
            let len = exercise.exercise_variations.len();
            if len > 0 {
                let mut index_value = if op == IAssignmentOp::Assign {
                    v - 1.0
                } else {
                    let current = ppe::current_exercise_variation_index(exercise) as f64;
                    weight::apply_op(
                        None,
                        ScriptValue::Number(current),
                        ScriptValue::Number(v),
                        op,
                    )
                    .value()
                };
                let l = len as f64;
                index_value = ((index_value % l) + l) % l;
                for var in exercise.exercise_variations.iter_mut() {
                    var.is_current = false;
                }
                if let Some(i) = js_index(index_value, len) {
                    exercise.exercise_variations[i].is_current = true;
                    if let Some(t) = exercise.exercise_variations[i].exercise_type.clone() {
                        exercise.exercise_type = Some(t);
                    }
                }
            }
        }
        "descriptionIndex" => {
            let mut index_value = if op == IAssignmentOp::Assign {
                v - 1.0
            } else {
                let current = ppe::current_description_index(exercise) as f64;
                weight::apply_op(
                    None,
                    ScriptValue::Number(current),
                    ScriptValue::Number(v),
                    op,
                )
                .value()
            };
            index_value %= exercise.descriptions.values.len() as f64;
            for d in exercise.descriptions.values.iter_mut() {
                d.is_current = false;
            }
            if let Some(i) = js_index(index_value, exercise.descriptions.values.len()) {
                exercise.descriptions.values[i].is_current = true;
            }
        }
        _ => {}
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum SetKey {
    Maxrep,
    Minrep,
    Weight,
    Rpe,
    Timer,
    SetTimer,
    LogRpe,
    IsAmrap,
    AskWeight,
}

/// Writes `value` into the set field the way the TS `operation` does: a weight
/// or percentage goes to `weight`, a number to the numeric keys, and a number
/// to the boolean keys as `value !== 0`. Anything else is ignored.
fn assign(set: &mut IPlannerProgramExerciseEvaluatedSet, key: SetKey, value: ScriptValue) {
    match (key, value) {
        (SetKey::Weight, ScriptValue::Weight(w)) => set.weight = Some(WeightOrPct::Weight(w)),
        (SetKey::Weight, ScriptValue::Percentage(p)) => {
            set.weight = Some(WeightOrPct::Percentage(p))
        }
        (SetKey::Maxrep, ScriptValue::Number(n)) => set.maxrep = Some(n),
        (SetKey::Minrep, ScriptValue::Number(n)) => set.minrep = Some(n),
        (SetKey::Timer, ScriptValue::Number(n)) => set.timer = Some(n),
        (SetKey::SetTimer, ScriptValue::Number(n)) => set.set_timer = Some(n),
        (SetKey::Rpe, ScriptValue::Number(n)) => set.rpe = Some(n),
        (SetKey::AskWeight, ScriptValue::Number(n)) => set.ask_weight = n != 0.0,
        (SetKey::IsAmrap, ScriptValue::Number(n)) => set.is_amrap = n != 0.0,
        (SetKey::LogRpe, ScriptValue::Number(n)) => set.log_rpe = n != 0.0,
        _ => {}
    }
}

fn operation(
    exercise_type: &IExerciseType,
    set: &mut IPlannerProgramExerciseEvaluatedSet,
    settings: &ISettings,
    key: SetKey,
    value: ScriptValue,
    op: IAssignmentOp,
) {
    if op == IAssignmentOp::Assign {
        assign(set, key, value);
        return;
    }
    let onerm = weight::onerm(exercise_type, settings);
    let mut old_value: Option<ScriptValue> = match key {
        SetKey::Maxrep => set.maxrep.map(ScriptValue::Number),
        SetKey::Minrep => set.minrep.map(ScriptValue::Number),
        SetKey::Timer => set.timer.map(ScriptValue::Number),
        SetKey::SetTimer => set.set_timer.map(ScriptValue::Number),
        SetKey::Rpe => set.rpe.map(ScriptValue::Number),
        SetKey::Weight => set.weight.map(ScriptValue::from),
        SetKey::LogRpe => Some(ScriptValue::Number(if set.log_rpe { 1.0 } else { 0.0 })),
        SetKey::IsAmrap => Some(ScriptValue::Number(if set.is_amrap { 1.0 } else { 0.0 })),
        SetKey::AskWeight => Some(ScriptValue::Number(if set.ask_weight { 1.0 } else { 0.0 })),
    };
    if old_value.is_none() && program_set::is_eligible_for_inferred_weight(set) {
        old_value = program_set::get_evaluated_weight(set, exercise_type, settings).map(ScriptValue::Weight);
    }
    let new_value = weight::apply_op(
        Some(onerm),
        old_value.unwrap_or(ScriptValue::Number(0.0)),
        value,
        op,
    );
    assign(set, key, new_value);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn splice_and_index_helpers_follow_js() {
        assert_eq!((splice_start(5, -2.0), splice_start(5, -9.0), splice_start(5, 9.0), splice_start(5, f64::NAN), splice_start(5, 2.7)), (3, 0, 5, 0, 2));
        assert_eq!((js_index(-0.0, 3), js_index(1.5, 3), js_index(-1.0, 3), js_index(f64::NAN, 3), js_index(3.0, 3)), (Some(0), None, None, None, None));
    }
}
