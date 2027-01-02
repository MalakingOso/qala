package com.qala.app.workout

import com.qala.data.db.CheckInEntity
import com.qala.data.model.BarKind
import com.qala.data.model.GymSettings
import com.qala.data.model.OwnedEquipment
import com.qala.data.model.WeightUnit
import com.qala.data.program.VacationProgram
import com.qala.data.program.WorkoutDay
import com.qala.data.program.oneRepMax

/*
 * The warm-up of a program day or of one lift, from what the store has read: today's check-in and the lifter's settings.
 * The planner itself is in Warmup.kt. These call into Rust, so run them off the main thread.
 */

/** The warm-up of [planned]'s exercises, each ramped to its top working weight. */
internal fun buildWarmup(planned: WorkoutDay, checkIn: CheckInEntity?, gym: GymSettings): WarmupPlan {
    val exercises = planned.plan.exercises.map { ex ->
        val top = ex.sets.withIndex().filter { it.value.weight != null }.maxWithOrNull(compareBy({ it.value.weight }, { it.index }))?.value
        WarmupExercise(
            exerciseId = ex.exerciseId,
            name = ex.name,
            cls = ex.cls,
            muscles = planned.muscles[ex.exerciseId]?.targets.orEmpty(),
            weight = top?.weight,
            reps = top?.reps ?: ex.sets.firstOrNull()?.reps ?: 5.0,
            reference = oneRepMax(planned.exerciseData, ex, planned.unit),
            bar = BarKind.of(ex.equipment),
        )
    }
    return planWarmupFor(exercises, planned.unit, checkIn, gym, zeroGear = planned.programId == VacationProgram.ID)
}

/**
 * The warm-up of [exercises]: the [checkIn]'s soreness and recovery, and the lifter's warm-up settings. With [zeroGear] (the
 * vacation routine) it asks for nothing that needs equipment.
 */
internal fun planWarmupFor(exercises: List<WarmupExercise>, unit: WeightUnit, checkIn: CheckInEntity?, gym: GymSettings, zeroGear: Boolean = false): WarmupPlan {
    val used = if (!zeroGear) gym else gym.copy(
        equipment = OwnedEquipment(foamRoller = false, percussion = false, bike = false, rower = false, treadmill = false),
        warmup = gym.warmup.copy(enabled = true, softTissue = false),
    )
    return planWarmup(warmupInput(exercises, unit, checkIn.soreness(), checkIn?.recovery, used))
}

/** The ramp's steps as the sets the workout keeps. */
internal fun Ramp.toSets(): List<RampSetState> = steps.map { RampSetState(it.load, it.reps, it.restSec, it.bar, it.extra) }
