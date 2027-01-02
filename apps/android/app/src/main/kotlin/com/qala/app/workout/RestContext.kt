package com.qala.app.workout

import com.qala.data.QalaJson
import com.qala.data.core.QalaCore
import com.qala.data.core.exerciseMuscles
import com.qala.data.db.CheckInEntity
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * What the rest planner reads about today for one exercise (D32): the worst soreness on its target muscles, today's recovery
 * score and the engine's local fatigue for those muscles.
 */
data class RestContext(
    val soreness: Int? = null,
    val prs: Double? = null,
    val fatigueLocal: Double? = null,
)

/** Soreness by engine muscle id, empty without a check-in. */
internal fun CheckInEntity?.soreness(): Map<String, Int> =
    this?.let { QalaJson.decodeFromString(MapSerializer(String.serializer(), Int.serializer()), it.sorenessJson) }.orEmpty()

/**
 * The [RestContext] of each exercise of [s], by exercise key: today's [checkIn] and the engine's G_m per muscle ([fatigue]).
 * It calls into Rust, so run it off the main thread.
 */
internal fun restContexts(s: WorkoutState, checkIn: CheckInEntity?, fatigue: Map<String, Double>): Map<String, RestContext> {
    val muscles = QalaCore.exerciseMuscles(s.exercises.map { it.exerciseId }.distinct())
    val soreness = checkIn.soreness()
    return s.exercises.associate { ex ->
        val targets = muscles[ex.exerciseId]?.targets.orEmpty()
        ex.key to RestContext(
            soreness = targets.maxOfOrNull { soreness[it] ?: 0 }?.takeIf { it > 0 },
            prs = checkIn?.recovery,
            // G_m over 8 hard set-equivalents is 1, as the engine reads it (readiness.rs fatigue_local); G_m is as of the last build.
            fatigueLocal = targets.mapNotNull { fatigue[it] }.maxOrNull()?.let { (it / 8.0).coerceIn(0.0, 1.0) },
        )
    }
}
