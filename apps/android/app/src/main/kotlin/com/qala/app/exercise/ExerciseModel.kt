package com.qala.app.exercise

import com.qala.app.workout.e1rmOf
import com.qala.data.IsoTime
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.model.WeightUnit
import com.qala.data.program.LastSet
import com.qala.data.program.liftKey

/** Which lift the exercise screen shows: a library id on [equipment], null for the exercise's usual one. */
data class ExerciseRef(val id: String, val equipment: String? = null)

/** One session's work sets on a lift, in the lifter's unit. [date] is the local day. */
data class ExerciseSession(val date: String, val sets: List<LastSet>) {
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
    history.asSequence()
        .filter { !it.session.stub && !it.session.deleted }
        .sortedBy { it.session.startedAtMs }
        .mapNotNull { s ->
            val entry = s.entries.sortedBy { it.entry.position }.firstOrNull { it.entry.liftKey() == key } ?: return@mapNotNull null
            val sets = entry.sets.filter { it.completed && !it.warmup }.sortedBy { it.position }
                .map { LastSet(convert(it.weight, if (it.unit == "kg") WeightUnit.Kg else WeightUnit.Lb, unit), unit, it.reps) }
            if (sets.isEmpty()) null else ExerciseSession(IsoTime.localDateKey(s.session.startedAtMs, s.session.offsetMin), sets)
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

/** Keeps an [ExerciseRef] across a rotation. */
val ExerciseRefSaver = androidx.compose.runtime.saveable.listSaver<ExerciseRef, String>(
    save = { listOf(it.id, it.equipment.orEmpty()) },
    restore = { ExerciseRef(it[0], it[1].ifEmpty { null }) },
)
