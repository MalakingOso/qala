//! Port of `models/programSet.ts`.

use crate::equipment::get_unit_or_default_for_exercise_type;
use crate::types::{IExerciseType, IPlannerProgramExerciseEvaluatedSet, ISettings, IWeight};
use crate::weight;

/// `ProgramSet_isEligibleForInferredWeight`
pub fn is_eligible_for_inferred_weight(set: &IPlannerProgramExerciseEvaluatedSet) -> bool {
    set.weight.is_none() && set.maxrep.is_some() && set.rpe.is_some()
}

/// `ProgramSet_getEvaluatedWeight`
pub fn get_evaluated_weight(
    program_set: &IPlannerProgramExerciseEvaluatedSet,
    exercise_type: &IExerciseType,
    settings: &ISettings,
) -> Option<IWeight> {
    let unit = get_unit_or_default_for_exercise_type(settings, Some(exercise_type));
    let evaluated = match program_set.weight {
        Some(w) => Some(weight::evaluate_weight(w, exercise_type, settings)),
        None => match (
            is_eligible_for_inferred_weight(program_set),
            program_set.maxrep,
            program_set.rpe,
        ) {
            (true, Some(maxrep), Some(rpe)) => Some(weight::evaluate_weight(
                weight::rpe_pct(maxrep, rpe),
                exercise_type,
                settings,
            )),
            _ => None,
        },
    };
    evaluated.map(|w| weight::round_convert_to(w, settings, unit, Some(exercise_type)))
}
