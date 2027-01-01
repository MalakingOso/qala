package com.qala.data.engine

import com.qala.data.db.BodyWeightEntity
import com.qala.data.db.DaySkipEntity
import com.qala.data.db.ProgramEntity
import com.qala.data.model.Availability
import com.qala.data.model.AvailabilityStatus
import com.qala.data.model.RunPlan
import com.qala.data.model.RunPlanDay
import com.qala.data.model.RunZone
import com.qala.data.model.SettingsRecord
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.seed.GzclpProgram
import com.qala.data.seed.SeedOneRepMax
import com.qala.data.today.DayKind
import com.qala.data.today.StageId
import com.qala.data.today.StatusSpan
import com.qala.data.today.checkIn
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** EngineCompute snapshots: empty app, fresh program + run plan, local timezone, statuses/skips/injuries. */
class EngineComputeTest {
    private val zone = ZoneId.of("America/New_York")
    private val compute = EngineCompute()
    private val program = ProgramEntity("p", GzclpProgram.NAME, GzclpProgram.TEXT, false)

    private fun ms(date: String, hour: Int, minute: Int = 0) =
        LocalDate.parse(date).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun emptyAppAndFreshProgramWithRunPlan() {
        val empty = compute.compute(EngineInput(), ms("2026-10-05", 12), zone)
        val emptyToday = empty.today!!
        assertTrue(empty.loaded && empty.error == null && emptyToday.noProgram && !emptyToday.liftDay)
        assertEquals(listOf(StageId.CHECK_IN), emptyToday.stages.map { it.id })
        assertNull(empty.liftHero)

        val input = EngineInput(
            program = program,
            exerciseData = SeedOneRepMax.ExerciseData,
            runPlan = RunPlan(listOf(RunPlanDay(1, 6437.0, RunZone.Steady))),
            weights = listOf(BodyWeightEntity("w1", "2026-10-02", 81.0, false), BodyWeightEntity("w2", "2026-10-03", 80.5, false)),
        )
        val mon = compute.compute(input, ms("2026-10-05", 12), zone)
        assertEquals(1, mon.today!!.programDay)
        assertEquals("Barbell Squat", mon.liftHero!!.exerciseName)
        assertEquals(listOf(StageId.CHECK_IN, StageId.WARM_UP, StageId.LIFT), mon.today.stages.map { it.id })
        assertTrue("quads" in mon.sessionMuscles && mon.weekLoad!!.planned[0] > 0 && mon.weekLoad.planned[1] > 0 && mon.weekLoad.planned[6] == 0.0)
        assertEquals("2026-10-06", mon.nextRun!!.date)
        assertNull(mon.weightTrend)
        assertEquals(LatestWeight("2026-10-03", 80.5), mon.latestWeight)

        val tue = compute.compute(input, ms("2026-10-06", 12), zone)
        assertNull(tue.liftHero)
        assertEquals(listOf(StageId.CHECK_IN, StageId.RUN), tue.today!!.stages.map { it.id })
    }

    @Test
    fun localTimezoneAndTodaysCheckIn() {
        val input = EngineInput(checkIns = listOf(checkIn("2026-10-05", hour = 8)), program = program, exerciseData = SeedOneRepMax.ExerciseData, settings = SettingsRecord(unit = WeightUnit.Kg))
        val late = compute.compute(input, ms("2026-10-05", 22, 30), zone)
        assertEquals("2026-10-05", late.date)
        assertTrue(late.readiness!!.checkedInToday && late.readiness.average28d != null)
        assertEquals(StageId.WARM_UP, late.today!!.now)
        assertEquals(WeightUnit.Kg, late.unit)
        assertEquals("2026-10-06", compute.compute(input, ms("2026-10-05", 22, 30), ZoneId.of("UTC")).date)
    }

    @Test
    fun skipSickAndInjuredStatuses() {
        val skip = DaySkipEntity("skip-2026-10-05", "2026-10-05", "sick", null, "flu", false)
        val skipped = compute.compute(EngineInput(program = program, exerciseData = SeedOneRepMax.ExerciseData, skips = listOf(skip)), ms("2026-10-05", 12), zone)
        assertEquals(SkipReason.Sick, skipped.status!!.reason)
        assertEquals(StatusSpan.OneDay, skipped.status.span)
        val skippedToday = skipped.today!!
        assertTrue(skipped.status.shifts && !skippedToday.liftDay && skipped.sessionMuscles.isEmpty())
        assertEquals(listOf(StageId.CHECK_IN), skippedToday.stages.map { it.id })
        assertEquals(DayKind.REST, skipped.week!!.days[0].kind)
        assertNull(skipped.liftHero)

        val inj = Availability(AvailabilityStatus.Injured, since = "2026-10-05", until = "2026-10-11", muscle = "quads")
        val injured = compute.compute(EngineInput(program = program, exerciseData = SeedOneRepMax.ExerciseData, availability = inj), ms("2026-10-05", 12), zone)
        assertEquals(StatusSpan.Range("2026-10-05", "2026-10-11"), injured.status!!.span)
        assertFalse(injured.status.shifts)
        assertEquals(listOf("quads"), injured.injured)
        val injuredToday = injured.today!!
        assertTrue(injuredToday.liftDay && injuredToday.stages.size == 3 && injured.liftHero != null)

        val ended = Availability(AvailabilityStatus.Sick, since = "2026-10-01", until = "2026-10-04")
        assertNull(compute.compute(EngineInput(program = program, exerciseData = SeedOneRepMax.ExerciseData, availability = ended), ms("2026-10-05", 12), zone).status)
    }
}
