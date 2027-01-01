package com.qala.app.today

import com.qala.data.IsoTime
import com.qala.data.core.ReadyDate
import com.qala.data.core.TrendDirection
import com.qala.data.core.WeekLoadResult
import com.qala.data.core.WeightTrend
import com.qala.data.engine.EngineSnapshot
import com.qala.data.engine.LatestWeight
import com.qala.data.model.RunZone
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.program.TopSet
import com.qala.data.today.DayKind
import com.qala.data.today.DayPlan
import com.qala.data.today.DayStage
import com.qala.data.today.DayStatus
import com.qala.data.today.NextRun
import com.qala.data.today.StageId
import com.qala.data.today.StageState
import com.qala.data.today.StatusSpan
import com.qala.data.today.TodayPlan
import com.qala.data.today.WeekPlan
import com.qala.design.StageDotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TodayModel: rail stages, hero logic (check-in/warmup/lift/run/resume/preview/skip), readiness/week/weight/run cards, status & feeling-better prompt, empty states, and formatting. */
class TodayModelTest {
    private val today = "2026-10-07"

    private fun hero(snapshot: EngineSnapshot, viewing: Int, now: Int = viewing, resume: Boolean = false) =
        heroFor(snapshot, snapshot.today!!, viewing, now, use24h = false, resume = resume)

    private fun status(reason: SkipReason, span: StatusSpan = StatusSpan.OneDay, muscle: String? = null, note: String? = null) =
        DayStatus(reason, span, muscle, note, shifts = reason == SkipReason.Sick || reason == SkipReason.Vacation)

    @Test
    fun railStagesPreviewRoutingAndHeadEyebrow() {
        assertEquals(listOf("check-in", "warm-up", "lift", "run"), railStages(liftPlan(), false).map { it.id })
        assertEquals(listOf("check-in", "warm-up", "lift"), railStages(liftPlan(hasRun = false), false).map { it.id })
        assertEquals(listOf("check-in", "run"), railStages(runPlan(), false).map { it.id })
        assertEquals(listOf("check-in"), railStages(restPlan(), false).map { it.id })

        val done = railStages(liftPlan(done = mapOf(StageId.CHECK_IN to 6, StageId.WARM_UP to 7)), false)
        assertEquals(listOf(StageDotState.Done, StageDotState.Done, StageDotState.Now, StageDotState.Later), done.map { it.state })
        assertEquals("6:00 a.m." to null, done[0].doneTime to done[2].doneTime)
        assertEquals("06:00", railStages(liftPlan(done = mapOf(StageId.CHECK_IN to 6)), true)[0].doneTime)

        assertEquals(3, viewingIndex(done, 0, "run"))
        assertEquals(0, viewingIndex(railStages(restPlan(), false), 0, "run"))
        assertNull(previewFor(done, 0, 0))
        assertEquals("run", previewFor(done, 0, 3))

        val allDone = liftPlan(done = mapOf(StageId.CHECK_IN to 7, StageId.WARM_UP to 7, StageId.LIFT to 8, StageId.RUN to 18))
        assertEquals(3, TodayModel(fullSnapshot(allDone), allDone, false).nowIndex)
        assertEquals("Wednesday · gzclp day 3", headEyebrow(fullSnapshot(liftPlan()), liftPlan()))
        assertEquals("Tuesday · Run day", headEyebrow(emptySnapshot(runPlan()), runPlan()))
        assertEquals("Wednesday · Rest day, sick", headEyebrow(emptySnapshot(restPlan(today, reason = SkipReason.Sick)), restPlan(today, reason = SkipReason.Sick)))
    }

    @Test
    fun heroStagesResumePreviewSkipAndEveryDayShape() {
        val atWarm = fullSnapshot(liftPlan(done = mapOf(StageId.CHECK_IN to 6)))
        assertEquals(Destination.CheckIn, hero(fullSnapshot(), 0).cta!!.to)
        assertNull(hero(atWarm, 0, now = 1).cta)
        assertEquals(Destination.WarmUp, hero(atWarm, 1).cta!!.to)
        assertEquals(Destination.Plan, hero(emptySnapshot(liftPlan(done = mapOf(StageId.CHECK_IN to 6), programDay = null)), 1).cta!!.to)
        assertEquals("Resume workout", hero(atWarm, 1, resume = true).cta!!.label)
        val atLift = fullSnapshot(liftPlan(done = mapOf(StageId.CHECK_IN to 6, StageId.WARM_UP to 7)))
        assertEquals("Resume workout", hero(atLift, 2, resume = true).cta!!.label)
        assertEquals("112.5 lb × 3+", hero(atLift, 2).figure!!.text)
        assertEquals("12 reps", hero(fullSnapshot(liftPlan(), hero = gzclpHero.copy(topSet = TopSet(null, WeightUnit.Lb, 12.0, false, 3))), 2, now = 0).figure!!.text)

        // Previewing Run on a lift day offers "Run first instead" enabled; previewing Lift before check-in is disabled; run-only day preview is disabled.
        assertTrue(hero(fullSnapshot(), viewing = 3, now = 0).let { it.ctaEnabled && it.cta!!.label == "Run first instead" })
        assertFalse(hero(fullSnapshot(), viewing = 2, now = 0).ctaEnabled)
        assertFalse(hero(fullSnapshot(runPlan(), hero = null, next = NextRun("2026-10-06", easyRun)), viewing = 1, now = 0).ctaEnabled)
        assertEquals("6.4 km", hero(fullSnapshot(next = NextRun(today, easyRun), unit = WeightUnit.Kg), 3, now = 3).figure!!.text)

        // Skip action appears on live lift/run days only, never on previews/rest/already-statused.
        assertEquals(Destination.Skip, TodayModel(fullSnapshot(), liftPlan(), false).hero(0).skip!!.to)
        assertEquals(Destination.Skip, TodayModel(fullSnapshot(runPlan(), hero = null), runPlan(), false).hero(0).skip!!.to)
        assertNull(TodayModel(fullSnapshot(), liftPlan(), false).hero(2).skip)
        assertNull(TodayModel(fullSnapshot(restPlan(), hero = null), restPlan(), false).hero(0).skip)
        assertNull(TodayModel(fullSnapshot().copy(status = status(SkipReason.Injured, muscle = "quads")), liftPlan(), false).hero(0).skip)

        // Every stage across every day shape produces a valid hero.
        for (snap in listOf(fullSnapshot(), emptySnapshot(), emptySnapshot(restPlan()), fullSnapshot(restPlan(), hero = null))) {
            for (i in snap.today!!.stages.indices) assertTrue(hero(snap, i, now = 0).title.isNotBlank())
        }
    }

    @Test
    fun readinessWeekWeightAndNextRunCardsAndEmptyStates() {
        val rCard = readinessCard(fullSnapshot(readiness = readiness(ready = listOf(ReadyDate("quads", "2026-10-09", false)))))
        assertEquals("Readiness", rCard.kicker)
        assertEquals("72 / 100", rCard.title)
        assertTrue(rCard.lines.any { "Quads ready Friday" in it })
        assertTrue(readinessCard(fullSnapshot(readiness = readiness(checkedIn = false))).kicker.contains("estimate"))
        assertEquals("In line with your average", againstAverage(72, 74))
        assertEquals("Well under your average", againstAverage(60, 76))
        assertEquals("Well above your average", againstAverage(90, 75))

        val wCard = weekCard(fullSnapshot())
        assertEquals(listOf(false, false, true, false, false, false, false), wCard.cells.map { it.today })
        assertEquals("46 of 160 load done", wCard.title)

        val bw = weightCard(fullSnapshot())
        assertEquals("176.6 lb", bw.title)
        assertEquals("80.1 kg", weightCard(fullSnapshot(unit = WeightUnit.Kg)).title)
        val diverged = weightCard(fullSnapshot(trend = WeightTrend(80.1, 80.4, 80.9, -0.5, TrendDirection.Up, 1))).lines
        assertTrue("lower than the week before" in diverged[1] && "up today" in diverged[2])
        assertEquals("Body weight · Monday", weightCard(fullSnapshot(trend = null, latest = LatestWeight("2026-10-05", 80.0))).kicker)

        val runCard = nextRunCard(fullSnapshot(next = NextRun("2026-10-08", easyRun.copy(zone = RunZone.Hard, label = "Intervals", distanceM = 8046.7))))
        assertEquals("Next run · tomorrow" to "Intervals · 5.0 mi", runCard.kicker to runCard.title)
        val paused = nextRunCard(fullSnapshot(next = null).copy(hasRunPlan = true, status = status(SkipReason.Sick, StatusSpan.Range("2026-10-05", null))))
        assertEquals("Paused" to false, paused.title to paused.empty)

        // Fresh install empty states + no-program pointer + todayLoad states.
        val emptyModel = TodayModel(emptySnapshot(), emptySnapshot().today!!, false)
        assertTrue(listOf(emptyModel.nextRun, emptyModel.readiness, emptyModel.weight).all { it.empty } && emptyModel.week.empty)
        assertEquals(Destination.Plan, emptyModel.hero(0).link!!.to)
        assertNull(TodayModel(emptySnapshot(restPlan("2026-10-08")), restPlan("2026-10-08"), false).hero(0).link)
        assertTrue(todayLoad(EngineSnapshot(), false) is TodayLoad.Loading)
        assertTrue(todayLoad(EngineSnapshot(loaded = true), false) is TodayLoad.Failed)
        assertTrue(todayLoad(fullSnapshot(), false) is TodayLoad.Ready)
    }

    @Test
    fun statusCardFeelingBetterAndSkippedWeekCaption() {
        assertNull(statusCard(null, today))
        for (reason in SkipReason.entries) {
            val card = statusCard(status(reason, muscle = if (reason == SkipReason.Injured) "frontdelts" else null), today)!!
            assertTrue(card.head.isNotBlank() && card.line.isNotBlank())
        }
        assertEquals("Injured: front delts", statusCard(status(SkipReason.Injured, muscle = "frontdelts"), today)!!.head)
        assertEquals("Since Monday, until Sunday", statusCard(status(SkipReason.Vacation, StatusSpan.Range("2026-10-05", "2026-10-11")), today)!!.whenLine)

        // "Feeling better?" fires from day 2 of a sick span, once per session, never on one-day/vacation/injury.
        val day1 = statusCard(status(SkipReason.Sick, StatusSpan.Range(today, null)), today)!!
        val day2 = statusCard(status(SkipReason.Sick, StatusSpan.Range("2026-10-06", null)), today)!!
        assertFalse(feelingBetterDue(day1, answeredThisSession = false))
        assertTrue(feelingBetterDue(day2, answeredThisSession = false))
        assertFalse(feelingBetterDue(day2, answeredThisSession = true))
        assertNull(statusCard(status(SkipReason.Sick), today)!!.ask)
        assertNull(statusCard(status(SkipReason.Vacation, StatusSpan.Range("2026-10-01", null)), today)!!.ask)

        val allSkippedDays = (0..6).map { i -> DayPlan(IsoTime.addDays("2026-10-05", i.toLong()), i, DayKind.REST, null, null, if (i in setOf(0, 2, 4, 5)) SkipReason.Sick else null, false) }
        val skippedWeek = weekCard(fullSnapshot(restPlan(today, reason = SkipReason.Sick), hero = null).copy(week = WeekPlan("2026-10-05", allSkippedDays), weekLoad = WeekLoadResult(List(7) { 0.0 }, List(7) { 0.0 }), status = status(SkipReason.Sick, StatusSpan.Range("2026-10-05", null))))
        assertTrue(skippedWeek.empty && skippedWeek.action == null && "skipped (sick)" in skippedWeek.caption!!)

        // Vacation bodyweight opt-in: StatusCard action states + Today hero surfacing after check-in on a training weekday.
        val vacStatus = DayStatus(SkipReason.Vacation, StatusSpan.Range("2026-10-05", "2026-10-11"), shifts = true, vacationWorkout = true)
        val checkedInRest = TodayPlan(today, liftDay = false, skipReason = SkipReason.Vacation, programDay = null, stages = listOf(DayStage(StageId.CHECK_IN, StageState.DONE, at(today, 8), Offset)), now = null)
        val vacSnap = fullSnapshot(checkedInRest, hero = null).copy(status = vacStatus, vacationNextDay = 2, vacationTrainingWeekday = true)
        val vacModel = TodayModel(vacSnap, checkedInRest, use24h = false)
        assertEquals("Start Full Body B", vacModel.status!!.vacationWorkout!!.startLabel)
        assertTrue(vacModel.status!!.vacationWorkout!!.showWarmup)
        assertEquals("Start Full Body B", vacModel.hero(0).cta!!.label)
        assertEquals(Destination.WarmUp, vacModel.hero(0).link!!.to)

        // Resuming a vacation warm-up or workout updates the label.
        val resWarm = TodayModel(vacSnap, checkedInRest, use24h = false, resume = true, resumeWarmup = true, isVacationDraft = true)
        assertEquals("Resume warm-up", resWarm.status!!.vacationWorkout!!.startLabel)
        assertEquals(Destination.WarmUp, resWarm.hero(0).cta!!.to)

        val resLift = TodayModel(vacSnap, checkedInRest, use24h = false, resume = true, resumeWarmup = false, isVacationDraft = true)
        assertEquals("Resume Full Body B", resLift.status!!.vacationWorkout!!.startLabel)
        assertEquals(Destination.Workout, resLift.hero(0).cta!!.to)
    }

    @Test
    fun todayFormattingHelpers() {
        val ms = at(today, 7, 12, offsetMin = -240)
        assertEquals("7:12 a.m." to "07:12", formatClock(ms, -240, false) to formatClock(ms, -240, true))
        assertEquals("4:42 p.m.", formatClock(ms, 330, false))
        assertEquals("12:05 a.m." to "12:00 p.m.", formatClock(at(today, 0, 5), Offset, false) to formatClock(at(today, 12), Offset, false))
        assertEquals(listOf("today", "tomorrow", "yesterday", "Sunday", "Oct 14"), listOf(today, "2026-10-08", "2026-10-06", "2026-10-11", "2026-10-14").map { dayWord(today, it) })
        assertEquals("176.4" to "80.0", weightIn(WeightUnit.Lb, 80.0) to weightIn(WeightUnit.Kg, 80.0))
        assertEquals(listOf(80.0, 80.0, null, null, null), listOf(parseBodyWeightKg("80", WeightUnit.Kg), parseBodyWeightKg(" 80,0 ", WeightUnit.Kg), parseBodyWeightKg("", WeightUnit.Kg), parseBodyWeightKg("abc", WeightUnit.Kg), parseBodyWeightKg("5", WeightUnit.Kg)))
        assertEquals(80.0, parseBodyWeightKg("176.37", WeightUnit.Lb)!!, 0.01)
        assertEquals("4.0" to "6.4", distanceIn(WeightUnit.Lb, 6437.4) to distanceIn(WeightUnit.Kg, 6437.4))
        assertEquals("1,204", loadUnits(1203.9))
        assertEquals("front delts" to "quads, glutes and lats", muscleName("frontdelts") to joinWords(listOf("quads", "glutes", "lats")))
    }
}
