package com.qala.data.model

import com.qala.data.core.PlannedRunDayDto
import com.qala.data.core.RunWorkoutSpec
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The effort zone of a planned run, as `week_load` reads it (easy 0.5, steady 1.0, hard 1.5). */
@Serializable
enum class RunZone {
    @SerialName("easy") Easy,
    @SerialName("steady") Steady,
    @SerialName("hard") Hard,
}

/** One planned run: a weekday (0 is Monday, like `trainingWeekdays`), a distance (or duration for walk-run) and a zone. */
@Serializable
data class RunPlanDay(
    val dayOfWeek: Int,
    val distanceM: Double,
    val zone: RunZone = RunZone.Easy,
    /** What the Next run card calls it. */
    val label: String = "Easy run",
    /** Target total duration in seconds (set for walk-run and structured race workouts). */
    val targetSec: Int? = null,
    /** Structured guided steps for the run recorder. */
    val workout: RunWorkoutSpec? = null,
    /** Concise human-readable breakdown of the workout. */
    val summary: String? = null,
    val planWeek: Int? = null,
    val totalWeeks: Int? = null,
    val weekNote: String? = null,
    val fueling: String? = null,
    val hybridNote: String? = null,
    val paceCaveat: String? = null,
    val isWalkRun: Boolean = false,
)

/** Converts a Rust-resolved [PlannedRunDayDto] into the UI/schedule [RunPlanDay]. */
fun PlannedRunDayDto.toRunPlanDay(
    planWeek: Int? = null,
    totalWeeks: Int? = null,
    weekNote: String? = null,
    paceCaveat: String? = null,
): RunPlanDay = RunPlanDay(
    dayOfWeek = dayOfWeek,
    distanceM = distanceM,
    zone = zone,
    label = label,
    targetSec = targetSec,
    workout = if (steps.isNotEmpty()) RunWorkoutSpec(steps) else null,
    summary = summary,
    planWeek = planWeek,
    totalWeeks = totalWeeks,
    weekNote = weekNote,
    fueling = fueling,
    hybridNote = hybridNote,
    paceCaveat = paceCaveat,
    isWalkRun = isWalkRun,
)

/** The run plan: the weekdays that carry a run. The settings group `runPlan` holds it as the leaf `days`. */
@Serializable
data class RunPlan(val days: List<RunPlanDay> = emptyList()) {
    fun on(dayOfWeek: Int): RunPlanDay? = days.firstOrNull { it.dayOfWeek == dayOfWeek }
}
