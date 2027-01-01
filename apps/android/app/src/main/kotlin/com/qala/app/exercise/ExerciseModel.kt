package com.qala.app.exercise

import com.qala.data.model.BarKind
import com.qala.data.program.e1rmOf
import com.qala.data.IsoTime
import com.qala.data.db.LiftEntryEntity
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.model.WeightUnit
import com.qala.data.program.LastSet
import com.qala.data.program.liftKey
import com.qala.design.QalaGear
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.serialization.Serializable

/**
 * Which lift the exercise screen shows: a library id on [equipment], null for the exercise's usual one. [from] is the small line over the
 * lift's name when the screen says where it was opened from; with none it names the equipment.
 */
@Serializable
data class ExerciseRef(val id: String, val equipment: String? = null, val from: String? = null)

/** The picture of what a lift on [equipment] is done with, null for the kinds that have none. */
fun gearOf(equipment: String?): QalaGear? = when (equipment) {
    "dumbbell" -> QalaGear.Dumbbells
    BarKind.Straight.equipment -> QalaGear.Barbell
    BarKind.Ez.equipment -> QalaGear.Ezbar
    BarKind.Trap.equipment -> QalaGear.Trapbar
    else -> null
}

/**
 * The pair of dumbbells of [weight]: they grow with it, and each has its number on the head. A weight the rack has no pair of (22.5 lb, or
 * kilograms) gets the nearest size with only the Q, so the picture never says another number.
 */
fun dumbbellsOf(weight: Double, unit: WeightUnit): QalaGear {
    val lb = if (unit == WeightUnit.Kg) weight * LbPerKg else weight
    if (unit == WeightUnit.Lb) Numbered[weight]?.let { return it }
    return Unnumbered.minBy { (at, _) -> abs(at - lb) }.second
}

/** How tall this pair of dumbbells is drawn beside the heaviest: they are rendered to one scale, eased here so a light pair is not a speck. */
val QalaGear.rackShare: Float get() = (height.toFloat() / QalaGear.Dumbbells_150.height).pow(0.6f)

private const val LbPerKg = 2.2046226218
private val Numbered: Map<Double, QalaGear> = (5..150 step 5).associate { it.toDouble() to QalaGear.valueOf("Dumbbells_$it") }
private val Unnumbered: List<Pair<Int, QalaGear>> = listOf(10, 25, 45, 70, 100, 140).map { it to QalaGear.valueOf("Dumbbells_q$it") }

/** One session's work sets on a lift, in the lifter's unit. [date] is the local day, [startedAt] the stamp the engine keys the session by. */
data class ExerciseSession(val date: String, val sets: List<LastSet>, val startedAt: String = "") {
    /** The best estimated 1RM any set gave, null when no set has a weight and a rep count that say anything about a max. */
    val e1rm: Double? get() = sets.mapNotNull { e1rmOf(it.weight, it.reps) }.maxOrNull()
    val heaviest: LastSet? get() = sets.filter { it.weight > 0 }.maxWithOrNull(compareBy({ it.weight }, { it.reps }))
    val mostReps: Double get() = sets.maxOfOrNull { it.reps } ?: 0.0
}

/**
 * The sessions that lifted [key] (an id and its equipment), oldest first: only completed work sets count, and stub or deleted sessions
 * are left out. Weights are converted to [unit].
 */
fun exerciseSessions(history: List<LiftSessionWithEntries>, key: String, unit: WeightUnit): List<ExerciseSession> =
    liftSessions(history, unit) { it.liftKey() == key }

/** [exerciseSessions] over whichever entries [matches] picks. */
fun liftSessions(history: List<LiftSessionWithEntries>, unit: WeightUnit, matches: (LiftEntryEntity) -> Boolean): List<ExerciseSession> =
    history.asSequence()
        .filter { !it.session.stub && !it.session.deleted }
        .sortedBy { it.session.startedAtMs }
        .mapNotNull { s ->
            val sets = s.entries.filter { matches(it.entry) }.sortedBy { it.entry.position }
                .flatMap { e -> e.sets.filter { it.completed && !it.warmup }.sortedBy { it.position } }
                .map { LastSet(convert(it.weight, if (it.unit == "kg") WeightUnit.Kg else WeightUnit.Lb, unit), unit, it.reps) }
            if (sets.isEmpty()) return@mapNotNull null
            val at = s.session.startedAtMs
            ExerciseSession(IsoTime.localDateKey(at, s.session.offsetMin), sets, IsoTime.format(at, s.session.offsetMin))
        }
        .toList()

private fun convert(weight: Double, from: WeightUnit, to: WeightUnit): Double = when {
    from == to -> weight
    from == WeightUnit.Kg -> Math.round(weight * 2.2046226218 * 2) / 2.0
    else -> Math.round(weight / 2.2046226218 * 2) / 2.0
}

/** The search the Watch videos button opens: the name and equipment, and what to look for. */
fun videoSearchUrl(name: String, equipmentName: String?): String {
    val query = listOfNotNull(name, equipmentName, "exercise form").joinToString(" ")
    return "https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(query, "UTF-8")
}
