package com.qala.app.workout

/**
 * What the rest planner reads about today for one exercise (D32): the worst soreness on its target muscles, today's recovery
 * score and the engine's local fatigue for those muscles.
 */
data class RestContext(
    val soreness: Int? = null,
    val prs: Double? = null,
    val fatigueLocal: Double? = null,
)
