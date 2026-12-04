package com.qala.data.core

import com.qala.data.model.Availability
import com.qala.data.model.DaySkip
import com.qala.data.model.SkipReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FFI round-trip tests for Beginner & Race run plans, week advancement, running flags, and indoor ticks. */
class RunPlanTest {
    @Test
    fun track1WalkRunGeneratesEvaluatesAndAdvances() {
        val res = QalaCore.generateRunPlan(
            GenerateRunPlanInput(
                track = RunPlanTrack.BeginnerWalkRun,
                startDate = "2026-10-05",
                runsPerWeek = 3,
                liftingWeekdays = listOf(0, 2, 4),
                beginnerAbility = BeginnerAbility.Fresh,
            ),
        )
        assertTrue(res is GenerateRunPlanResult.Generated)
        val plan = (res as GenerateRunPlanResult.Generated).plan
        assertEquals(9, plan.weeks.size)
        assertTrue(plan.weeks.all { w -> w.days.all { d -> d.isWalkRun && d.distanceM == 0.0 && d.steps.none { it.kind == RunStepKind.Recover } } })

        // Repeat week 1 if marked repeat; advance once passed.
        val week1Runs = listOf(
            RunPlanLogEntry("r1", "2026-10-06", movingSec = 1600.0),
            RunPlanLogEntry("r2", "2026-10-08", movingSec = 1600.0),
            RunPlanLogEntry("r3", "2026-10-11", movingSec = 1600.0),
        )
        val held = QalaCore.evaluateRunPlan(
            plan, week1Runs, emptyList(), Availability(), mapOf("r2" to RunPlanOutcome.Repeat), "2026-10-12", 0,
        )
        assertEquals(1, held.currentWeek)
        assertTrue(held.repeating)

        val advanced = QalaCore.evaluateRunPlan(
            plan, week1Runs, emptyList(), Availability(), mapOf("r2" to RunPlanOutcome.Passed), "2026-10-12", 0,
        )
        assertEquals(2, advanced.currentWeek)
        assertFalse(advanced.repeating)

        // Vacation skip shifts without re-running week 1.
        val skips = (12..18).map { DaySkip("2026-10-$it", SkipReason.Vacation) }
        val shifted = QalaCore.evaluateRunPlan(
            plan, week1Runs, skips, Availability(), mapOf("r2" to RunPlanOutcome.Passed), "2026-10-19", 0,
        )
        assertEquals(2, shifted.currentWeek)
    }

    @Test
    fun track2RacePlansAndRunningFlags() {
        val refused = QalaCore.generateRunPlan(
            GenerateRunPlanInput(
                track = RunPlanTrack.RaceMarathon,
                startDate = "2026-10-05",
                raceDate = "2027-01-10",
                recentRaceDistanceM = 10_000.0,
                recentRaceSec = 3000.0,
                currentWeeklyM = 8_000.0,
                currentLongestM = 4_000.0,
            ),
        )
        assertTrue(refused is GenerateRunPlanResult.Refused)

        val ok10k = QalaCore.generateRunPlan(
            GenerateRunPlanInput(
                track = RunPlanTrack.Race10k,
                startDate = "2026-10-05",
                raceDate = "2026-11-29",
                comfortableEasyMps = 2.6,
                canRunContinuousMin = 30,
            ),
        )
        assertTrue(ok10k is GenerateRunPlanResult.Generated)
        val plan = (ok10k as GenerateRunPlanResult.Generated).plan
        assertEquals(8, plan.weeks.size)

        val flags = QalaCore.runningFlags(emptyList(), 5000.0, "2026-10-15T08:00:00Z")
        assertTrue(flags.isHeuristic)
        assertTrue(flags.longRunSpike is RunningFlagStatus.NoBaseline)
        assertTrue(flags.twoWeekVolumeJump is RunningFlagStatus.NoBaseline)
    }

    @Test
    fun indoorRecorderTickAdvancesGuidedWalkRunSteps() {
        val workout = RunWorkoutSpec(
            listOf(
                RunWorkoutStep(RunStepKind.Warmup, seconds = 10.0, intensity = RunStepIntensity.Conversational),
                RunWorkoutStep(RunStepKind.Work, seconds = 10.0, intensity = RunStepIntensity.Conversational),
                RunWorkoutStep(RunStepKind.Walk, seconds = 10.0, intensity = RunStepIntensity.Conversational),
            ),
        )
        RunRecorder(RunOpts(workout = workout)).use { rec ->
            val t0 = rec.tick(0.0)
            assertEquals(RunStepKind.Warmup, t0.live.step?.step?.kind)
            val t1 = rec.tick(10.0)
            assertEquals(RunStepKind.Work, t1.live.step?.step?.kind)
            val t2 = rec.tick(20.0)
            assertEquals(RunStepKind.Walk, t2.live.step?.step?.kind)
            val t3 = rec.tick(30.0)
            assertTrue(t3.live.workoutComplete)
            val finished = rec.finish()
            assertEquals(30.0, finished.movingSec, 1e-6)
        }
    }
}
