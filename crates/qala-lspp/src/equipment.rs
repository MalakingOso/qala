//! Port of `models/equipment.ts`.
//!
//! Where TS would throw on an empty `settings.gyms` (it indexes `gyms[0]`),
//! these return `None` instead.


use crate::types::{
    EquipmentDataVtype, IAllEquipment, IEquipmentBar, IEquipmentData, IExerciseType, IGym, IPlate,
    ISettings, IUnit, IWeight, };
use crate::util::collection::{sort};
use crate::weight::{build as weight_build, compare as weight_compare};

/// `Equipment_build`: a fresh equipment entry with the default plates.
pub fn build(name: &str) -> IEquipmentData {
    IEquipmentData {
        vtype: EquipmentDataVtype,
        name: Some(name.to_string()),
        multiplier: 1.0,
        bar: IEquipmentBar { lb: weight_build(0.0, IUnit::Lb), kg: weight_build(0.0, IUnit::Kg) },
        plates: vec![
            IPlate { weight: weight_build(10.0, IUnit::Lb), num: 4.0 },
            IPlate { weight: weight_build(5.0, IUnit::Kg), num: 4.0 },
        ],
        fixed: vec![],
        is_fixed: false,
        unit: None,
        similar_to: None,
        is_deleted: None,
        use_bodyweight_for_bar: None,
        is_assisting: None,
        notes: None,
    }
}

/// `Equipment_getGymByIdOrCurrent`
pub fn get_gym_by_id_or_current<'a>(settings: &'a ISettings, gym_id: Option<&str>) -> Option<&'a IGym> {
    let wanted = gym_id.or(settings.current_gym_id.as_deref());
    settings
        .gyms
        .iter()
        .find(|g| Some(g.id.as_str()) == wanted)
        .or_else(|| settings.gyms.first())
}

/// `Equipment_getCurrentGym`
pub fn get_current_gym(settings: &ISettings) -> Option<&IGym> {
    settings
        .gyms
        .iter()
        .find(|g| Some(g.id.as_str()) == settings.current_gym_id.as_deref())
        .or_else(|| settings.gyms.first())
}

/// `Equipment_getEquipmentIdForExerciseType`
pub fn get_equipment_id_for_exercise_type(
    settings: &ISettings,
    exercise_type: Option<&IExerciseType>,
    gym_id: Option<&str>,
) -> Option<String> {
    let exercise_type = exercise_type?;
    let key = exercise_type.to_key();
    let data = match settings.exercise_data.get(&key) {
        Some(d) if d.equipment.is_some() || d.rounding.is_some() => d,
        _ => return exercise_type.equipment.clone(),
    };
    let exercise_equipment = data.equipment.as_ref()?;
    let current_gym = get_gym_by_id_or_current(settings, gym_id)?;
    exercise_equipment.get(&current_gym.id).cloned()
}

/// `Equipment_getEquipmentDataForExerciseType`
pub fn get_equipment_data_for_exercise_type<'a>(
    settings: &'a ISettings,
    exercise_type: Option<&IExerciseType>,
) -> Option<&'a IEquipmentData> {
    let equipment = get_equipment_id_for_exercise_type(settings, exercise_type, None);
    let current_gym = get_current_gym(settings)?;
    match equipment {
        Some(e) if !e.is_empty() => current_gym.equipment.get(&e),
        _ => None,
    }
}

/// `Equipment_getUnitOrDefaultForExerciseType`
pub fn get_unit_or_default_for_exercise_type(
    settings: &ISettings,
    exercise_type: Option<&IExerciseType>,
) -> IUnit {
    get_equipment_data_for_exercise_type(settings, exercise_type)
        .and_then(|e| e.unit)
        .unwrap_or(settings.units)
}

/// `Equipment_getUnitForExerciseType`: the equipment unit when it differs from `settings.units`.
pub fn get_unit_for_exercise_type(settings: &ISettings, exercise_type: Option<&IExerciseType>) -> Option<IUnit> {
    let unit = get_equipment_data_for_exercise_type(settings, exercise_type)?.unit?;
    if unit == settings.units {
        None
    } else {
        Some(unit)
    }
}

/// `Equipment_currentEquipment`
pub fn current_equipment(settings: &ISettings) -> Option<&IAllEquipment> {
    get_current_gym(settings).map(|g| &g.equipment)
}

/// `Equipment_smallestPlate`: smallest plate in `unit`, else a 1 `unit` weight.
pub fn smallest_plate(equipment_data: &IEquipmentData, unit: IUnit) -> IWeight {
    let plates: Vec<IPlate> = equipment_data.plates.iter().filter(|p| p.weight.unit == unit).cloned().collect();
    sort(&plates, |a, b| weight_compare(a.weight, b.weight))
        .first()
        .map(|p| p.weight)
        .unwrap_or_else(|| weight_build(1.0, unit))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::types::tests::settings_named;

    #[test]
    fn empty_gyms_do_not_panic() {
        let mut s = settings_named("lb");
        s.gyms.clear();
        assert!(get_current_gym(&s).is_none());
        assert!(current_equipment(&s).is_none());
        let t = IExerciseType::new("squat", Some("barbell"));
        assert!(get_equipment_data_for_exercise_type(&s, Some(&t)).is_none());
        assert_eq!(get_unit_or_default_for_exercise_type(&s, Some(&t)), IUnit::Lb);
    }
}
