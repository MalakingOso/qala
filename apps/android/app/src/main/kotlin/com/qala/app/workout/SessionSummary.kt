package com.qala.app.workout

import com.qala.data.program.e1rmOf
import com.qala.data.core.ExerciseMuscles
import com.qala.data.model.WeightUnit

/** A lift's best estimated one-rep max from this session's sets. */
data class LiftE1rm(val name: String, val e1rm: Double)

/**
 * What Session complete shows (DESIGN 7.5): the time split, the sets each muscle got and each lift's e1RM. Built from the workout
 * at the moment it is finished, so the screen has it while the save is still running (or has failed).
 */
data class SessionSummary(
    val dayName: String,
    val unit: WeightUnit,
    val elapsedSec: Int,
    val warmupSec: Int?,
    val liftSec: Int,
    val restSec: Int,
    val sets: Int,
    val setsByMuscle: List<Pair<String, Int>>,
    val e1rms: List<LiftE1rm>,
    /** Weight times reps over every logged set. */
    val moved: Double = 0.0,
    val next: List<NextLift> = emptyList(),
)

/** What a lift with a rep target asks for next time: [up] when every set reached it. */
data class NextLift(val name: String, val weight: Double, val up: Boolean)

/** The seconds actually rested, as the rests were kept on the sets they followed. */
fun WorkoutState.restSeconds(): Int = exercises.sumOf { ex -> ex.sets.sumOf { if (it.done) it.restTakenSec ?: 0 else 0 } }

/**
 * The summary of this workout finished at [finishedAtMs]. The warm-up's slice is the time its screen took (when it was measured)
 * plus the rests between ramp sets; the lifting time is what is left of the workout once the rests and the ramp rests are taken
 * out, so the three parts never add up to more than it.
 */
fun WorkoutState.summary(finishedAtMs: Long, muscles: Map<String, ExerciseMuscles?>): SessionSummary {
    val elapsed = ((finishedAtMs - startedAtMs).coerceAtLeast(0) / 1000).toInt()
    val rest = restSeconds()
    val ramp = rampRestSeconds()
    val perMuscle = HashMap<String, Int>()
    for (ex in exercises) {
        if (ex.doneCount == 0) continue
        for (m in muscles[ex.exerciseId]?.targets.orEmpty()) perMuscle.merge(m, ex.doneCount, Int::plus)
    }
    val lifts = exercises.mapNotNull { ex ->
        val best = ex.sets.filter { it.done && it.weight != null }.mapNotNull { e1rmOf(it.weight!!, it.reps, it.rpe) }.maxOrNull()
        best?.let { LiftE1rm(ex.name, it) }
    }
    return SessionSummary(
        dayName = dayName,
        unit = exercises.firstOrNull()?.unit ?: WeightUnit.Lb,
        elapsedSec = elapsed,
        warmupSec = if (warmupSec == null && ramp == 0) null else (warmupSec ?: 0) + ramp,
        liftSec = (elapsed - rest - ramp).coerceAtLeast(0),
        restSec = rest,
        sets = loggedSets,
        setsByMuscle = perMuscle.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value },
        e1rms = lifts,
        moved = movedWeight(),
        next = exercises.mapNotNull { ex ->
            val top = ex.topReps ?: return@mapNotNull null
            val step = ex.step ?: return@mapNotNull null
            val weight = ex.sets.firstOrNull { it.done }?.weight ?: return@mapNotNull null
            val up = ex.sets.all { it.skipped || (it.done && it.reps >= top) }
            NextLift(ex.name, if (up) weight + step else weight, up)
        },
    )
}
