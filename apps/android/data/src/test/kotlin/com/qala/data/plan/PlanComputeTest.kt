package com.qala.data.plan

import com.qala.data.db.DaySkipEntity
import com.qala.data.db.LiftEntryEntity
import com.qala.data.db.LiftEntryWithSets
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.LiftSetEntity
import com.qala.data.db.ProgramEntity
import com.qala.data.engine.EngineCompute
import com.qala.data.engine.EngineInput
import com.qala.data.model.Availability
import com.qala.data.model.AvailabilityStatus
import com.qala.data.model.RunPlan
import com.qala.data.model.RunPlanDay
import com.qala.data.model.SettingsRecord
import com.qala.data.model.SkipReason
import com.qala.data.model.wire
import com.qala.data.seed.GzclpProgram
import com.qala.data.seed.SeedOneRepMax
import com.qala.data.sync.DaySkipIds
import com.qala.data.today.DayKind
import com.qala.data.today.StatusSpan
import com.qala.data.today.lift
import com.qala.data.today.run
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PlanCompute week projection: agreement with EngineCompute, logged vs planned days, skips/movesTo, runs, and bounds. */
class PlanComputeTest {
    private val zone = ZoneId.of("America/New_York")
    private val plan = PlanCompute()
    private val program = ProgramEntity("p", GzclpProgram.NAME, GzclpProgram.TEXT, false)
    private val prevSat = "2026-10-03"; private val mon = "2026-10-05"; private val wed = "2026-10-07"; private val fri = "2026-10-09"

    private fun ms(date: String, hour: Int = 12) = LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun input(
        sessions: List<LiftSessionWithEntries> = emptyList(),
        skips: List<DaySkipEntity> = emptyList(),
        availability: Availability = Availability(),
        settings: SettingsRecord = SettingsRecord(),
        runPlan: RunPlan = RunPlan(listOf(RunPlanDay(1, 6437.0), RunPlanDay(3, 6437.0))),
        withProgram: Boolean = true,
    ) = EngineInput(liftSessions = sessions, skips = skips, availability = availability, settings = settings, runPlan = runPlan, exerciseData = SeedOneRepMax.ExerciseData, program = if (withProgram) program else null)

    private fun squat(date: String, day: Int, sets: Int = 3, weight: Double = 150.0): LiftSessionWithEntries {
        val s = lift(date, day)
        val e = LiftEntryEntity("${s.id}/0", s.id, 0, "squat")
        val rows = (0 until sets).map { LiftSetEntity("${e.id}/$it", e.id, it, weight, "lb", 5.0, null, null, true, false, false, false) }
        return LiftSessionWithEntries(s, listOf(LiftEntryWithSets(e, rows)))
    }

    private fun skip(date: String, reason: SkipReason, note: String? = null) =
        DaySkipEntity(DaySkipIds.of(date), date, reason.wire(), null, note, false)

    @Test
    fun thisWeekAgreesWithEngineAndShowsLoggedVsPlannedDays() {
        val noted = squat(mon, 1, weight = 140.0).let { it.copy(session = it.session.copy(notes = "  Left knee tight  ", minutes = 58.0)) }
        val case = input(sessions = listOf(squat(prevSat, 4), noted), skips = listOf(skip("2026-10-08", SkipReason.Break))).copy(runs = listOf(run("2026-10-06")))
        val snap = EngineCompute().compute(case, ms(wed), zone)
        val week = plan.week(case, ms(wed), zone, 0)
        assertEquals(snap.week!!.days, week.days.map { it.day })
        assertEquals("gzclp", week.programName)

        val done = week.days[0].lift!!
        assertEquals(LiftSource.LOGGED, done.source)
        assertEquals("Left knee tight", done.notes)
        assertEquals(58.0, done.minutes!!, 0.0)
        assertEquals(List(3) { 140.0 }, done.exercises.single().sets.map { it.weight })
        assertTrue(week.days[1].run!!.logged)
        assertEquals(LiftSource.PLANNED, week.days[2].lift!!.source)
        assertEquals(2, week.days[2].lift!!.programDay)

        val noProg = plan.week(input(withProgram = false), ms(wed), zone, 0)
        assertNull(noProg.programName)
        assertNull(noProg.days[0].lift)
    }

    @Test
    fun skipsStatusesMovesToInjuriesAndSharedRunDays() {
        val vac = plan.week(input(skips = listOf(skip(wed, SkipReason.Vacation, "Cabin"))), ms(mon), zone, 0)
        assertEquals(fri, vac.days[2].movesTo)
        assertEquals("Cabin", vac.days[2].status!!.note)
        assertEquals(2, vac.days[4].lift!!.programDay)

        val brk = plan.week(input(skips = listOf(skip(wed, SkipReason.Break))), ms(mon), zone, 0)
        assertNull(brk.days[2].movesTo)
        assertEquals(3, brk.days[4].lift!!.programDay)

        val sick = Availability(AvailabilityStatus.Sick, since = wed, until = "2026-10-12")
        val sickWeek = plan.week(input(availability = sick), ms(mon), zone, 0)
        assertEquals(StatusSpan.Range(wed, "2026-10-12"), sickWeek.days[2].status!!.span)
        assertEquals("2026-10-14", sickWeek.days[2].movesTo)
        assertNull(plan.week(input(availability = Availability(AvailabilityStatus.Sick, since = wed)), ms(mon), zone, 0).days[2].movesTo)

        val hurt = plan.week(input(availability = Availability(AvailabilityStatus.Injured, since = mon, muscle = "quads")), ms(mon), zone, 0)
        assertEquals(DayKind.LIFT, hurt.days[0].day.kind)
        assertEquals(listOf("quads"), hurt.days[0].injured)

        val shared = plan.week(input(runPlan = RunPlan(listOf(RunPlanDay(0, 5000.0)))), ms(mon), zone, 0)
        assertEquals(5000.0, shared.days[0].run!!.plan.distanceM, 0.0)
        val skippedRun = plan.week(input(skips = listOf(skip("2026-10-06", SkipReason.Sick))), ms(mon), zone, 0)
        assertTrue(skippedRun.days[1].run!!.off)
    }

    @Test
    fun otherWeeksAndNavigationBounds() {
        val case = input(sessions = listOf(squat("2026-09-26", 4), squat("2026-09-28", 1), squat("2026-09-30", 2)))
        val prev = plan.week(case, ms(wed), zone, -1)
        assertEquals(LiftSource.LOGGED, prev.days[0].lift!!.source)
        assertEquals(DayKind.LIFT, prev.days[4].day.kind)

        val next = plan.week(input(sessions = listOf(squat(prevSat, 4), squat(mon, 1))), ms(wed), zone, 1)
        assertTrue(next.days.mapNotNull { it.lift }.all { it.source == LiftSource.PLANNED })

        assertEquals(PlanBounds(0, MaxWeeksAhead), plan.bounds(input(), ms(wed), zone))
        assertEquals(PlanBounds(-3, MaxWeeksAhead), plan.bounds(input(sessions = listOf(squat("2026-09-15", 1))), ms(wed), zone))
        assertEquals(PlanBounds(-MaxWeeksBack, MaxWeeksAhead), plan.bounds(input(sessions = listOf(squat("2025-01-06", 1))), ms(wed), zone))
    }
}
