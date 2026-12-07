package com.qala.data.today

import com.qala.data.model.RunPlan
import com.qala.data.model.RunPlanDay
import com.qala.data.model.RunZone
import com.qala.data.model.SkipReason
import com.qala.data.program.VacationProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Schedule rotation pointer, skip shifting vs slot-spending, mid-week program start, week projection, and nextRun. */
class ScheduleTest {
    private val prevSat = "2026-10-03"; private val mon = "2026-10-05"; private val wed = "2026-10-07"; private val fri = "2026-10-09"
    private val nextMon = "2026-10-12"
    private val runPlan = RunPlan(listOf(RunPlanDay(1, 6437.0), RunPlanDay(3, 6437.0)))

    private fun schedule(lifts: List<com.qala.data.db.LiftSessionEntity> = emptyList(), rules: DayRules = FakeRules(), dayCount: Int = 4, weekdays: Set<Int> = DefaultWeekdays) =
        Schedule(weekdays, dayCount, lifts, rules)

    @Test
    fun pointerAdvancesWrapsAndUsesLatestLiftBeforeDate() {
        assertEquals(1, schedule().pointerAt(mon))
        assertEquals(3, schedule(listOf(lift(prevSat, day = 2))).pointerAt(mon))
        assertEquals(1, schedule(listOf(lift(prevSat, day = 4))).pointerAt(mon))
        assertEquals(1, schedule(listOf(lift(prevSat, day = 1)), dayCount = 1).pointerAt(mon))
        val s = schedule(listOf(lift("2026-10-01", 1, id = "a"), lift(prevSat, 3, id = "b"), lift(wed, 4, id = "c")))
        assertEquals(4, s.pointerAt(wed))
        assertEquals(1, s.pointerAt(fri))
    }

    @Test
    fun shiftingNonShiftingInjuredAndRestDaySkips() {
        fun ptr(reason: SkipReason) = schedule(listOf(lift(prevSat, 2)), FakeRules(mapOf(mon to reason))).pointerAt(wed)
        assertEquals(3, ptr(SkipReason.Sick))
        assertEquals(3, ptr(SkipReason.Vacation))
        assertEquals(3, ptr(SkipReason.Injured))
        assertEquals(4, ptr(SkipReason.Break))
        assertEquals(4, ptr(SkipReason.Scheduling))
        // Non-training weekdays don't spend slots; multiple spent slots add up; a lift resets prior skips.
        assertEquals(3, schedule(listOf(lift(prevSat, 2)), FakeRules(mapOf("2026-10-04" to SkipReason.Break, "2026-10-06" to SkipReason.Break))).pointerAt(wed))
        assertEquals(1, schedule(listOf(lift(prevSat, 2)), FakeRules(mapOf(mon to SkipReason.Break, wed to SkipReason.Scheduling))).pointerAt(fri))
        assertEquals(4, schedule(listOf(lift(prevSat, 2), lift(wed, 3)), FakeRules(mapOf(mon to SkipReason.Break))).pointerAt(fri))
    }

    @Test
    fun weekAndWeekOnProjectPastCurrentAndFutureWeeks() {
        val lifts = listOf(lift(prevSat, 4), lift(mon, 1))
        val w = schedule(lifts).week(wed, runPlan, listOf(run("2026-10-06")))
        assertEquals(listOf(DayKind.LIFT, DayKind.RUN, DayKind.LIFT, DayKind.RUN, DayKind.LIFT, DayKind.LIFT, DayKind.REST), w.days.map { it.kind })
        assertEquals(listOf(1, null, 2, null, 3, 4, null), w.days.map { it.programDay })
        assertEquals(listOf(true, true, false, false, false, false, false), w.days.map { it.logged })
        assertEquals(w.days, schedule(lifts).weekOn(mon, wed, runPlan, listOf(run("2026-10-06"))).days)

        // Missed Monday repeats on Wednesday, pushing next week to start at day 4.
        val missed = schedule(listOf(lift(prevSat, 4)))
        assertEquals(listOf(1, null, 1, null, 2, 3, null), missed.week(wed, runPlan, emptyList()).days.map { it.programDay })
        assertEquals(listOf(4, null, 1, null, 2, 3, null), missed.weekOn(nextMon, wed, runPlan, emptyList()).days.map { it.programDay })

        // Past week keeps missed day unlogged; vacation shifts into next week; scheduling spends slot.
        val past = schedule(listOf(lift("2026-09-26", 4), lift("2026-09-28", 1), lift("2026-10-02", 2))).weekOn("2026-09-28", wed, runPlan, emptyList())
        assertEquals(listOf(1, null, 2, null, 2, 3, null), past.days.map { it.programDay })
        assertEquals(listOf(4, null, 1, null, 2, 3, null), schedule(lifts, FakeRules(mapOf(wed to SkipReason.Vacation))).weekOn(nextMon, wed, runPlan, emptyList()).days.map { it.programDay })
        assertEquals(listOf(1, null, 2, null, 3, 4, null), schedule(lifts, FakeRules(mapOf(wed to SkipReason.Scheduling))).weekOn(nextMon, wed, runPlan, emptyList()).days.map { it.programDay })

        // Custom training weekdays & lift wins over run on same weekday.
        val custom = schedule(weekdays = setOf(1, 3, 6)).weekOn(mon, mon, runPlan, emptyList())
        assertEquals(listOf(null, 1, null, 2, null, null, 3), custom.days.map { it.programDay })
        assertNull(custom.days[1].run)
    }

    @Test
    fun midWeekProgramStartAndNextRun() {
        val tue = "2026-10-06"
        val s = Schedule(setOf(0, 2, 4), 6, listOf(lift(mon, 2)), FakeRules(), ProgramStart(at(tue, 12), tue))
        val thisWeek = s.week(tue, RunPlan(), emptyList())
        assertTrue(thisWeek.days[0].logged && !thisWeek.days[0].inProgram)
        assertEquals(2, s.pointerAt(wed))
        assertEquals(4, s.weekOn(nextMon, tue, RunPlan(), emptyList()).days[0].programDay)

        val base = schedule()
        assertEquals("2026-10-06", base.nextRun("2026-10-06", runPlan, emptyList())!!.date)
        assertEquals("2026-10-08", base.nextRun("2026-10-06", runPlan, listOf(run("2026-10-06")))!!.date)
        assertEquals("2026-10-13", base.nextRun(fri, runPlan, emptyList())!!.date)
        assertNull(base.nextRun(mon, RunPlan(), emptyList()))
        assertEquals("2026-10-08", schedule(rules = FakeRules(mapOf("2026-10-06" to SkipReason.Sick))).nextRun("2026-10-06", runPlan, emptyList())!!.date)
        assertEquals("2026-10-06", schedule(rules = FakeRules(mapOf("2026-10-06" to SkipReason.Injured))).nextRun("2026-10-06", runPlan, emptyList())!!.date)
        assertEquals(RunZone.Easy, base.nextRun("2026-10-06", runPlan, emptyList())!!.plan.zone)
    }

    @Test
    fun vacationSessionsDoNotAdvanceMainProgramAndRotateSeparately() {
        val mainMon = lift(mon, day = 1, id = "m1")
        val vacWed = lift(wed, day = 1, id = "v1").copy(programId = VacationProgram.ID)
        val rules = FakeRules(mapOf(wed to SkipReason.Vacation))
        val s = schedule(listOf(mainMon, vacWed), rules = rules)

        // Logging Full Body A on Wednesday vacation must leave Friday on main day 2 (shifted, not advanced to 3).
        val thisWeek = s.week(wed, runPlan, emptyList())
        assertTrue(thisWeek.days[2].logged && thisWeek.days[2].vacation && !thisWeek.days[2].inProgram)
        assertEquals(2, thisWeek.days[4].programDay)
        assertEquals(2, s.pointerAt(fri))
        // Next week continues cleanly from day 4.
        assertEquals(listOf(4, null, 1, null, 2, 3, null), s.weekOn(nextMon, wed, runPlan, emptyList()).days.map { it.programDay })

        // Vacation rotation cycles 1 -> 2 -> 3 -> 1 and ignores warmup stubs.
        assertEquals(1, Schedule.nextVacationDay(emptyList()))
        assertEquals(1, Schedule.nextVacationDay(listOf(warmup(mon, 1).copy(programId = VacationProgram.ID))))
        assertEquals(2, Schedule.nextVacationDay(listOf(vacWed)))
        val vacFri = lift(fri, day = 2, id = "v2").copy(programId = VacationProgram.ID)
        assertEquals(3, Schedule.nextVacationDay(listOf(vacWed, vacFri)))
        val vacSat = lift("2026-10-10", day = 3, id = "v3").copy(programId = VacationProgram.ID)
        assertEquals(1, Schedule.nextVacationDay(listOf(vacWed, vacFri, vacSat)))
        assertEquals(2, Schedule.nextVacationDay(listOf(vacWed, vacFri), beforeDate = fri))
    }
}
