package com.qala.app.workout

import com.qala.app.plates.PlateMath
import com.qala.data.model.BarKind
import com.qala.data.model.WeightUnit
import com.qala.data.program.ExerciseClass
import com.qala.data.program.LoggedRest
import com.qala.data.program.LoggedSet
import com.qala.data.program.PlannedSet
import com.qala.data.program.completeEntry
import com.qala.data.program.e1rmOf
import com.qala.data.program.jsonNumber
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** One set of an exercise. [weight] and [reps] are what the steppers show: the target until the set is logged, then what was done. */
@Serializable
data class SetState(
    /** Null for a set with no weight (bodyweight work). */
    val weight: Double?,
    val reps: Double,
    val targetWeight: Double? = weight,
    val targetReps: Double = reps,
    val minReps: Double? = null,
    val amrap: Boolean = false,
    val targetRpe: Double? = null,
    /** The program's rest after this set, in seconds. */
    val timerSec: Int? = null,
    /** The RPE picked on the strip; null until one is. */
    val rpe: Double? = null,
    val done: Boolean = false,
    val jointPain: Boolean = false,
    val loggedAtMs: Long? = null,
    /** The rest that followed this set, filled in when it ends (D32): seconds taken, the plan's base, its adjustments, the rest asked for. */
    val restTakenSec: Int? = null,
    val restBaseSec: Int? = null,
    val restAdjustSec: Int? = null,
    val restPlannedSec: Int? = null,
    /** The first logging judged this set a grind (RPE 9.5 or more, or reps under the range): what "two in a row" reads (S47). */
    val grind: Boolean = false,
    /** Dropped by the autoregulation after a grind: it stays in the list (the scripts are positional) but is not part of the workout. */
    val skipped: Boolean = false,
    /** Its [weight] was lowered after a grind; [targetWeight] stays the program's, so the scripts compare with what they asked for. */
    val adjusted: Boolean = false,
) {
    /** Still to do: neither done nor dropped. */
    val open: Boolean get() = !done && !skipped

    /** The prescription this set came from, for telling an edit of the numbers from a rewrite by the program. */
    fun sameTarget(other: PlannedSet): Boolean =
        targetWeight == other.weight && targetReps == other.reps && minReps == other.minReps && amrap == other.amrap &&
            targetRpe == other.rpe && timerSec == other.timerSec

    /** [miss] marks a set done at a lowered load as a miss for the finish-day scripts; the stored history keeps the real reps. */
    fun asLogged(miss: Boolean = false): LoggedSet? = if (done) LoggedSet(weight, reps, rpe, jointPain, rest(), asMiss = miss && adjusted) else null

    private fun rest(): LoggedRest? =
        if (restTakenSec != null && restBaseSec != null && restPlannedSec != null) LoggedRest(restTakenSec, restBaseSec, restAdjustSec ?: 0, restPlannedSec) else null

    companion object {
        fun of(p: PlannedSet) = SetState(p.weight, p.reps, p.weight, p.reps, p.minReps, p.amrap, p.rpe, p.timerSec)
    }
}

/** A set's estimated 1RM and the best it beat. */
class NewBest(val estimate: Double, val was: Double)

/** One exercise of the day. [entry] is the LS++ history entry the scripts want back; [selected] is the set the logger shows. */
@Serializable
data class ExerciseState(
    val key: String,
    val exerciseId: String,
    val name: String,
    val unit: WeightUnit,
    val cls: ExerciseClass,
    val entry: JsonObject,
    val sets: List<SetState>,
    val selected: Int = 0,
    /** Last time's work sets on one line, null when this exercise has not been lifted before. */
    val lastTime: String? = null,
    /** `barbell`, `dumbbell`, `cable`... as the LS++ entry names it; null when it does not say (an older draft). */
    val equipment: String? = null,
    /** The warm-up ramp up to the first work set, shown above the sets. Ticking a row starts its short rest; none of it is logged. */
    val ramps: List<RampSetState> = emptyList(),
    /** The seconds rested between ramp sets: warm-up time, not lifting or resting time, in the split. */
    val rampRestSec: Int = 0,
    /** The warm-up is the open part of this exercise: its first ramp step not yet done takes the weight and sleeve, and the log button logs it. Off once the lifter moves to a work set, finishes the warm-up or ticks the last step. */
    val rampMode: Boolean = false,
    /** A ramp step the lifter opened ahead of its turn, to see its plates or change its weight; null while the open step is simply the first one not done. */
    val rampPick: Int? = null,
    /** A grind lowered or dropped sets of this exercise: the finish-day scripts count it as a miss (S47). */
    val autoregulated: Boolean = false,
    /** The plan's superset group for this exercise (`superset: A`), null for a normal one. Exercises sharing a name alternate set by set. */
    val superset: String? = null,
    /** The plan says `warmup: none` for this place in the day, which a lift swapped in for today keeps. */
    val noWarmup: Boolean = false,
    /** Added by the lifter at the end of the day: not in the plan, so the program's scripts never see it, but the session saves it. */
    val added: Boolean = false,
    /** The planned exercise this one stands in for today (S61), whole, so swapping back restores it; null when this is not a swap. The program's scripts never see either. */
    val swappedOut: ExerciseState? = null,
    /** The reps every set has to reach for the next weight increase; null for a lift with no rep target. */
    val topReps: Int? = null,
    /** What the weight goes up by once every set reaches [topReps]; null when the plan does not say. */
    val step: Double? = null,
    /** The heaviest set of the last few sessions, oldest first, for the bars beside "Last time". */
    val past: List<Double> = emptyList(),
    /** The best estimated 1RM this lift had given before today; null when it has never been lifted. */
    val best: Double? = null,
) {
    /** The done sets that beat every one before them, in history and today, by set index: what gets the "New best" stamp. */
    fun newBests(): Map<Int, NewBest> {
        var top = best ?: return emptyMap()
        return buildMap {
            sets.forEachIndexed { i, set ->
                if (!set.done || set.skipped) return@forEachIndexed
                val estimate = set.weight?.let { e1rmOf(it, set.reps, set.rpe) } ?: return@forEachIndexed
                // Whole pounds or kilos, as it is read out: a rounding crumb is no record.
                if (Math.round(estimate) > Math.round(top)) {
                    put(i, NewBest(estimate, top))
                    top = estimate
                }
            }
        }
    }

    /** The name of the planned lift this one replaces today. */
    val swappedFrom: String? get() = swappedOut?.name

    /** The bar the lift is loaded on, which is what plate hints are for; null for a dumbbell, a cable and anything in kilograms. */
    val bar: BarKind? get() = PlateMath.barOf(unit, equipment)

    val doneCount: Int get() = sets.count { it.done }

    /** The ramp step the logger is on while the warm-up is open, null when it is not. */
    val rampOpen: Int? get() = if (rampMode) rampPick?.takeIf { ramps.getOrNull(it)?.done == false } ?: ramps.indexOfFirst { !it.done }.takeIf { it >= 0 } else null

    /** The sets that are part of the workout: all but the ones a grind dropped. */
    val setCount: Int get() = sets.count { !it.skipped }
    val complete: Boolean get() = setCount > 0 && sets.all { it.done || it.skipped }

    /** The set to do next: the first one still open, or the last one that counts when none is. */
    val firstOpen: Int get() = sets.indexOfFirst { it.open }.takeIf { it >= 0 } ?: sets.indexOfLast { !it.skipped }.coerceAtLeast(0)

    /**
     * The entry with each set's weight at the number the lifter was shown (the program's weight rounded to the plates, D33).
     * Scripts compare what was lifted with what was planned (`completedWeights > weights` in the Westside autoreg), so the
     * two have to be the same number when the lifter loaded what the screen said.
     */
    fun scriptEntry(): JsonObject {
        val planned = entry["sets"]?.jsonArray.orEmpty().mapIndexed { i, el ->
            val set = el.jsonObject
            val target = sets.getOrNull(i)?.targetWeight
            val weight = set["weight"] as? JsonObject
            if (target == null || weight == null) el else JsonObject(set + ("weight" to JsonObject(weight + ("value" to jsonNumber(target)))))
        }
        return JsonObject(entry + ("sets" to JsonArray(planned)))
    }

    /** The entry with the sets done so far marked completed: what the update and finish-day scripts read. */
    fun completedEntry(): JsonObject = completeEntry(scriptEntry(), sets.map { it.asLogged() }, unit)
}

/** One step of the warm-up ramp as the workout carries it: [done] once it was ticked. [bar] means the empty bar. */
@Serializable
data class RampSetState(val load: Double, val reps: Int, val restSec: Int, val bar: Boolean = false, val extra: Boolean = false, val done: Boolean = false)

/** A set of an exercise, by position. */
@Serializable
data class SetRef(val exercise: Int, val set: Int)
