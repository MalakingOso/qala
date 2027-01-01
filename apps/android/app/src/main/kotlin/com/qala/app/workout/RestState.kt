package com.qala.app.workout

import com.qala.data.core.AutoregAction
import com.qala.data.core.AutoregWhy
import com.qala.data.model.BarKind
import com.qala.data.model.WeightUnit
import kotlinx.serialization.Serializable

/** The ledger line of a rest that is the program's own timer, as the rest planner words it too. */
const val ProgramRestLabel = "The program's rest"

/** The ledger line of a ramp rest. */
const val WarmupRestLabel = "Rest between warm-up sets"

/** The rest running after a set. [next] is the set it is resting for, null when the workout is done. */
@Serializable
data class RestState(
    val logged: SetRef,
    val next: SetRef?,
    val startedAtMs: Long,
    val seconds: Int,
    /** The "Why" ledger: base first, then each adjustment, in signed seconds. */
    val rows: List<RestRow>,
    /** The plan's base and the sum of its adjustments, saved with the set once the rest has ended (D32). */
    val base: Int = 0,
    val adjust: Int = 0,
    /** The plates for each side of the next set, heaviest first, once the plate math has answered; null for a lift with no plates. */
    val perSide: List<Double>? = null,
    /** What to take off and put on to get there from the set just done ("take off 5, add 25 each side"), when both are plate-loaded. */
    val plateInstruction: String? = null,
    /** What those plates add up to, bar included: it differs from the next set's weight when that weight cannot be loaded exactly. */
    val plateTotal: Double? = null,
    /** The ramp step this rest follows, when it is a warm-up rest: [logged] then only names the exercise. */
    val ramp: Int? = null,
    /** What the autoregulation did after the set just logged, for the ledger to say (S47). */
    val autoreg: AutoregNote? = null,
) {
    val timer: RestTimer get() = RestTimer(startedAtMs, seconds)
    val endsAtMs: Long get() = startedAtMs + seconds * 1000L
    fun plus(extra: Int): RestState = copy(seconds = seconds + extra)
}

/** What the plates of a rest are worked out from ([WorkoutState.platesKey]): [nextWeight] on the next set, [fromWeight] on the set before it. */
data class PlatesKey(
    val logged: SetRef,
    val next: SetRef,
    val startedAtMs: Long,
    val nextWeight: Double?,
    val nextBar: BarKind?,
    val fromWeight: Double?,
    val fromBar: BarKind?,
)

/** What a grind changed: the load of the [sets] still to do went down by [percent] (to [weight] on the next of them) or they were dropped. */
@Serializable
data class AutoregNote(val action: AutoregAction, val percent: Int, val why: AutoregWhy, val sets: Int, val weight: Double? = null)

/** What the rest screen says it is resting from: "Back squat, set 2 logged, 150 lb x 3 at RPE 9". [warmup] is a ramp step, which has no RPE. */
data class RestLogged(
    val exerciseName: String,
    val setNumber: Int,
    val weight: Double?,
    val reps: Double,
    val unit: WeightUnit,
    val rpe: Double?,
    val warmup: Boolean = false,
    /** "Round 2 of 3 done": the round just finished and how many there are, for the exercises of a superset. */
    val round: Pair<Int, Int>? = null,
)

/** What the rest-end notification says is next: "Back squat, set 3"; the end of the workout when there is no set after. */
fun WorkoutState.restAlarmText(): String = restNext()?.let { "Next: ${it.exerciseName}, set ${it.setNumber}" } ?: "That was the last set"

/** The set a rest is for. [newExercise] is true when the next set is the first of another exercise. */
data class RestNext(
    val exerciseName: String,
    val newExercise: Boolean,
    val setNumber: Int,
    val setCount: Int,
    val weight: Double?,
    val unit: WeightUnit,
    val reps: String,
    /** The same exercise at the same weight as the set just done: the plates stay on. */
    val sameWeight: Boolean,
)
