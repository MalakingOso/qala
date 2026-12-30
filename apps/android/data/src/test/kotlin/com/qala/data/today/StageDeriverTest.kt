package com.qala.data.today

import com.qala.data.db.LiftStage
import com.qala.data.model.Availability
import com.qala.data.model.AvailabilityStatus
import com.qala.data.model.DaySkip
import com.qala.data.model.RunPlan
import com.qala.data.model.RunPlanDay
import com.qala.data.model.SkipReason
import com.qala.data.program.VacationProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** StageDeriver (rail shapes, doneness/skipping, run-plan inclusion, warmup toggle, skips/injuries) and DayStatuses. */
class StageDeriverTest {
    private val mon = "2026-10-05"; private val tue = "2026-10-06"; private val wed = "2026-10-07"; private val sun = "2026-10-11"
    private val monRun = RunPlan(listOf(RunPlanDay(0, 6437.0)))
    private val tueRun = RunPlan(listOf(RunPlanDay(1, 6437.0)))

    private fun derive(
        today: String,
        records: DayRecords = DayRecords(),
        rules: DayRules = FakeRules(),
        dayCount: Int = 4,
        weekdays: Set<Int> = DefaultWeekdays,
        runPlan: RunPlan = RunPlan(),
        warmupEnabled: Boolean = true,
    ) = StageDeriver.derive(TodayInput(today, weekdays, dayCount, records, rules, runPlan = runPlan, warmupEnabled = warmupEnabled))

    private fun TodayPlan.states() = stages.associate { it.id to it.state }

    @Test
    fun aTwoADayHasASecondLiftAndEitherSessionUsesTheDayUp() {
        // Four program days as two training days, each a morning and an afternoon.
        fun two(today: String, vararg lifts: Int, on: String = mon) = StageDeriver.derive(
            TodayInput(today, DefaultWeekdays, 4, DayRecords(liftSessions = lifts.map { lift(on, day = it) }), FakeRules(), afternoons = setOf(2, 4)),
        )

        val fresh = two(mon)
        assertEquals(listOf(StageId.CHECK_IN, StageId.WARM_UP, StageId.LIFT, StageId.SECOND_LIFT), fresh.stages.map { it.id })
        assertEquals(1 to 2, fresh.programDay to fresh.secondDay)

        val morning = two(mon, 1)
        assertEquals(StageId.SECOND_LIFT, morning.now)
        assertEquals(2, morning.programDay)
        assertNull(two(mon, 1, 2).now)
        // The afternoon alone leaves the morning skipped.
        assertEquals(StageState.SKIPPED, two(mon, 2).states()[StageId.LIFT])

        // The next training day opens the next pair whether or not the afternoon was done.
        assertEquals(3 to 4, two(wed, 1).let { it.programDay to it.secondDay })
        assertEquals(3, two(wed, 1, 2).programDay)
    }

    @Test
    fun railShapesForRestLiftRunWarmupOffAndNoProgram() {
        assertEquals(listOf(StageId.CHECK_IN), derive(tue).stages.map { it.id })
        assertEquals(listOf(StageId.CHECK_IN, StageId.WARM_UP, StageId.LIFT), derive(mon).stages.map { it.id })
        assertEquals(listOf(StageId.CHECK_IN, StageId.WARM_UP, StageId.LIFT, StageId.RUN), derive(mon, runPlan = monRun).stages.map { it.id })
        assertEquals(listOf(StageId.CHECK_IN, StageId.RUN), derive(tue, runPlan = tueRun).stages.map { it.id })
        assertEquals(listOf(StageId.CHECK_IN, StageId.LIFT), derive(mon, warmupEnabled = false).stages.map { it.id })
        assertEquals(listOf(StageId.CHECK_IN, StageId.LIFT, StageId.RUN), derive(mon, runPlan = monRun, warmupEnabled = false).stages.map { it.id })

        // Unscheduled run logged today does not add RUN to rail.
        assertEquals(3, derive(mon, DayRecords(runs = listOf(run(mon)))).stages.size)
        assertEquals(1, derive(tue, DayRecords(runs = listOf(run(tue)))).stages.size)

        // No program -> rest shape with noProgram=true unless a lift was already logged.
        val noProg = derive(mon, dayCount = 0)
        assertTrue(noProg.noProgram && !noProg.liftDay && noProg.stages.map { it.id } == listOf(StageId.CHECK_IN))
        assertTrue(derive(mon, DayRecords(liftSessions = listOf(liftStub(mon, day = null))), dayCount = 0).liftDay)
    }

    @Test
    fun donenessAdvancementSkippingTimestampsAndMorningRun() {
        val step1 = derive(mon, DayRecords(checkIns = listOf(checkIn(mon, hour = 8))))
        assertEquals(StageId.WARM_UP, step1.now)
        val step2 = derive(mon, DayRecords(checkIns = listOf(checkIn(mon, 8)), liftSessions = listOf(warmup(mon, hour = 16), liftStub(mon, hour = 17))))
        assertNull(step2.now)
        assertEquals(at(mon, 17), step2.stages.first { it.id == StageId.LIFT }.doneAtMs)

        // With scheduled run, lift done -> RUN is now; run done -> all done.
        val withRun = derive(mon, DayRecords(checkIns = listOf(checkIn(mon)), liftSessions = listOf(warmup(mon), liftStub(mon))), runPlan = monRun)
        assertEquals(StageId.RUN, withRun.now)
        val allDone = derive(mon, DayRecords(checkIns = listOf(checkIn(mon)), liftSessions = listOf(warmup(mon), liftStub(mon)), runs = listOf(run(mon, stub = true))), runPlan = monRun)
        assertNull(allDone.now)

        // Non-lift run day: check-in -> RUN; morning run before check-in doesn't skip check-in.
        val runDay = derive(tue, DayRecords(runs = listOf(run(tue))), runPlan = tueRun)
        assertEquals(StageId.CHECK_IN, runDay.now)
        assertEquals(StageState.DONE, runDay.states()[StageId.RUN])

        // Real lift marks warmup DONE; lone lift stub marks prior stages SKIPPED.
        assertEquals(StageState.DONE, derive(mon, DayRecords(liftSessions = listOf(lift(mon)))).states()[StageId.WARM_UP])
        val stubOnly = derive(mon, DayRecords(liftSessions = listOf(liftStub(mon))), runPlan = monRun)
        assertEquals(listOf(StageState.SKIPPED, StageState.SKIPPED, StageState.DONE, StageState.NOW), stubOnly.stages.map { it.state })

        // Morning run on lift day skips nothing; yesterday/late-night offset isolation.
        val amRun = derive(mon, DayRecords(runs = listOf(run(mon))), runPlan = monRun)
        assertEquals(listOf(StageState.NOW, StageState.LATER, StageState.LATER, StageState.DONE), amRun.stages.map { it.state })
        assertEquals(StageId.CHECK_IN, derive(mon, DayRecords(checkIns = listOf(checkIn(sun)), liftSessions = listOf(warmup(sun)))).now)
        assertEquals(StageState.DONE, derive(mon, DayRecords(checkIns = listOf(checkIn(mon, hour = 23)))).states()[StageId.CHECK_IN])
        assertEquals(StageState.NOW, derive(tue, DayRecords(checkIns = listOf(checkIn(mon, hour = 23)))).states()[StageId.CHECK_IN])
    }

    @Test
    fun skipsInjuriesRotationAndRustRulesAgreement() {
        val skipped = derive(mon, rules = FakeRules(mapOf(mon to SkipReason.Sick)), runPlan = monRun)
        assertFalse(skipped.liftDay || skipped.hasRun)
        assertEquals(SkipReason.Sick, skipped.skipReason)
        assertEquals(listOf(StageId.CHECK_IN), skipped.stages.map { it.id })
        assertNull(derive(tue, rules = FakeRules(mapOf(tue to SkipReason.Sick))).skipReason)

        // Logged lift beats skip; injury keeps lift + run stages; warmup stub alone doesn't advance rotation.
        assertEquals(2, derive(mon, DayRecords(liftSessions = listOf(liftStub(mon, day = 2))), FakeRules(mapOf(mon to SkipReason.Sick))).programDay)
        assertEquals(4, derive(mon, rules = FakeRules(mapOf(mon to SkipReason.Injured)), runPlan = monRun).stages.size)
        assertEquals(3, derive(mon, DayRecords(liftSessions = listOf(liftStub("2026-10-03", 2), warmup("2026-10-04", 3)))).programDay)
        assertEquals(3, derive(wed, DayRecords(liftSessions = listOf(lift(wed, 3)))).programDay)

        val rustRules = RustDayRules(Availability(AvailabilityStatus.Sick, "2026-10-05", "2026-10-06"), listOf(DaySkip("2026-10-09", SkipReason.Scheduling)))
        assertEquals(SkipReason.Sick, derive(mon, rules = rustRules).skipReason)
        assertEquals(SkipReason.Scheduling, derive("2026-10-09", rules = rustRules).skipReason)
        assertEquals(LiftStage.LIFT, liftStub(mon).stage)
    }

    @Test
    fun dayStatusesPriorityNoteMuscleAndSickSince() {
        val sick = Availability(AvailabilityStatus.Sick, since = "2026-10-04", note = "flu")
        assertNull(DayStatuses.of(mon, sick, emptyList(), null, emptyList(), false))
        val oneDay = DayStatuses.of(mon, sick, listOf(DaySkip(mon, SkipReason.Break, note = "rest")), SkipReason.Break, emptyList(), false)!!
        assertEquals(StatusSpan.OneDay, oneDay.span)
        assertNull(oneDay.sickSince)
        assertNull(DayStatuses.of(mon, Availability(), listOf(DaySkip(mon, SkipReason.Break, note = "  ")), SkipReason.Break, emptyList(), false)!!.note)

        val fromAvail = DayStatuses.of(mon, sick, listOf(DaySkip(tue, SkipReason.Break)), SkipReason.Sick, listOf("quads"), true)!!
        assertEquals(StatusSpan.Range("2026-10-04", null), fromAvail.span)
        assertEquals("2026-10-04", fromAvail.sickSince)
        assertNull(fromAvail.muscle)

        val inj = DayStatuses.of(mon, Availability(AvailabilityStatus.Injured, mon, "2026-10-11", "quads"), emptyList(), SkipReason.Injured, listOf("quads"), false)!!
        assertEquals("quads", inj.muscle)

        // Vacation workout opt-in propagates with one-day skip precedence over availability.
        val vacAvail = Availability(AvailabilityStatus.Vacation, mon, "2026-10-11", vacationWorkout = true)
        assertTrue(DayStatuses.of(mon, vacAvail, emptyList(), SkipReason.Vacation, emptyList(), true)!!.vacationWorkout)
        assertFalse(DayStatuses.of(mon, vacAvail, listOf(DaySkip(mon, SkipReason.Vacation, vacationWorkout = false)), SkipReason.Vacation, emptyList(), true)!!.vacationWorkout)
        assertTrue(DayStatuses.of(mon, Availability(), listOf(DaySkip(mon, SkipReason.Vacation, vacationWorkout = true)), SkipReason.Vacation, emptyList(), true)!!.vacationWorkout)

        // Logging a vacation bodyweight session keeps Today in rest-day rail shape (Approach B).
        val vacSession = lift(mon, day = 1).copy(programId = VacationProgram.ID)
        val vacPlan = derive(mon, DayRecords(liftSessions = listOf(vacSession)), rules = FakeRules(mapOf(mon to SkipReason.Vacation)))
        assertFalse(vacPlan.liftDay)
        assertEquals(listOf(StageId.CHECK_IN), vacPlan.stages.map { it.id })
    }
}
