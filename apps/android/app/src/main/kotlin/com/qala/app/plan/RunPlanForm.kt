package com.qala.app.plan

import com.qala.app.oneDecimal
import com.qala.app.unitMeters
import com.qala.data.IsoTime
import com.qala.data.core.BeginnerAbility
import com.qala.data.core.GenerateRunPlanInput
import com.qala.data.core.RunPlanTrack
import com.qala.data.model.WeightUnit
import java.io.Serializable
import java.time.LocalDate

/** A logged run as the form reads it: when it started and how far it went. */
data class PastRun(val startedAtMs: Long, val distanceM: Double)

/**
 * What the run plan form holds for one track, the numbers as typed (in miles, or kilometres when the lifter uses kilograms).
 * [toInput] is what the core writes a plan from. Serializable, so the form survives a rotation.
 */
data class RunPlanForm(
    val track: RunPlanTrack,
    val runsPerWeek: Int,
    val runDays: List<Int>,
    val weeksOut: Int,
    val recentRace: String,
    val easyPace: String,
    val longest: String,
    val weekly: String,
    val ability: BeginnerAbility = BeginnerAbility.Fresh,
    val raceSunday: Boolean = true,
    val useRecentRace: Boolean = false,
    val recentRaceMin: String = "28",
    val hybridPriority: String = "lifting",
) : Serializable {
    val beginner: Boolean get() = track == RunPlanTrack.BeginnerWalkRun

    /** The plan lengths a race block may have. */
    val weekChoices: IntRange get() = if (track == RunPlanTrack.RaceMarathon) 12..16 else 6..10

    /** The two numbers of runs a week the track offers. */
    val runChoices: List<Int>
        get() = when (track) {
            RunPlanTrack.BeginnerWalkRun -> listOf(2, 3)
            RunPlanTrack.Race10k -> listOf(3, 4)
            RunPlanTrack.RaceMarathon -> listOf(4, 5)
        }

    /** [count] runs a week, on days spaced around the [lifting] ones. */
    fun withRuns(count: Int, lifting: List<Int>): RunPlanForm = copy(runsPerWeek = count, runDays = defaultRunWeekdays(count, lifting))

    /** The Saturday or Sunday [weeksOut] weeks from [today]'s week, which is the first. */
    fun raceDate(today: String): String =
        LocalDate.parse(IsoTime.weekStart(today)).plusWeeks((weeksOut - 1).toLong()).plusDays(if (raceSunday) 6L else 5L).toString()

    fun toInput(today: String, lifting: List<Int>, unit: WeightUnit): GenerateRunPlanInput {
        val unitM = unitMeters(unit)
        fun typed(text: String, zeroToo: Boolean = false) = text.toDoubleOrNull()?.takeIf { it > 0 || (zeroToo && it == 0.0) }
        return GenerateRunPlanInput(
            track = track,
            startDate = today,
            runsPerWeek = runsPerWeek,
            runWeekdays = runDays.takeIf { it.size == runsPerWeek },
            liftingWeekdays = lifting,
            hybridPriority = hybridPriority,
            beginnerAbility = ability.takeIf { beginner },
            raceDate = if (beginner) null else raceDate(today),
            recentRaceDistanceM = if (!beginner && useRecentRace) typed(recentRace)?.times(unitM) else null,
            recentRaceSec = if (!beginner && useRecentRace) typed(recentRaceMin)?.times(60.0) else null,
            comfortableEasyMps = if (!beginner && !useRecentRace) typed(easyPace)?.let { unitM / (it * 60.0) } else null,
            currentWeeklyM = if (beginner) null else typed(weekly, zeroToo = true)?.times(unitM),
            currentLongestM = if (beginner) null else typed(longest, zeroToo = true)?.times(unitM),
            canRunContinuousMin = if (track == RunPlanTrack.Race10k) 30 else null,
        )
    }

    companion object {
        /** The form as it opens. The running base comes from the logged [runs], else from a usual one for the track. */
        fun start(track: RunPlanTrack, unit: WeightUnit, lifting: List<Int>, runs: List<PastRun>, nowMs: Long): RunPlanForm {
            val marathon = track == RunPlanTrack.RaceMarathon
            val unitM = unitMeters(unit)
            val kg = unit == WeightUnit.Kg
            val runsPerWeek = if (marathon) 4 else 3
            val longest = runs.maxOfOrNull { it.distanceM }
            // The last four weeks only: all of history over four would grow without end.
            val weekly = runs.filter { it.startedAtMs >= nowMs - 28L * 24 * 60 * 60 * 1000 }.sumOf { it.distanceM } / 4.0
            return RunPlanForm(
                track = track,
                runsPerWeek = runsPerWeek,
                runDays = defaultRunWeekdays(runsPerWeek, lifting),
                weeksOut = if (marathon) 14 else 8,
                recentRace = if (kg) "5" else "3.1",
                easyPace = if (kg) "6.5" else "10.5",
                longest = longest?.let { oneDecimal(it / unitM) } ?: if (marathon) { if (kg) "14" else "8" } else { if (kg) "5" else "3" },
                weekly = weekly.takeIf { it > 0 }?.let { oneDecimal(it / unitM) } ?: if (marathon) { if (kg) "32" else "20" } else { if (kg) "15" else "10" },
            )
        }

        private fun defaultRunWeekdays(count: Int, lifting: List<Int>): List<Int> {
            val candidates = when (count) {
                2 -> listOf(listOf(1, 4), listOf(0, 3), listOf(2, 5), listOf(1, 6))
                3 -> listOf(listOf(1, 3, 6), listOf(0, 2, 4), listOf(1, 3, 5))
                4 -> listOf(listOf(1, 3, 5, 6), listOf(0, 2, 4, 6))
                else -> listOf(listOf(1, 2, 3, 5, 6), listOf(0, 1, 3, 4, 6))
            }
            return candidates.maxBy { c -> c.count { it !in lifting } }
        }
    }
}
