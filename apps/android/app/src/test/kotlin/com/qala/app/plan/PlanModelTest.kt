package com.qala.app.plan

import com.qala.app.today.Destination
import com.qala.app.today.TodayModel
import com.qala.app.today.fullSnapshot
import com.qala.app.today.liftPlan
import com.qala.data.IsoTime
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.plan.PlanBounds
import com.qala.data.plan.PlanRun
import com.qala.data.today.DayKind
import com.qala.data.today.DayStatus
import com.qala.data.today.StageId
import com.qala.data.today.StatusSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PlanModel: week navigation & bounds, addDate gating, day tabs & states, card views/CTAs/todayNext sync, skips/summary, and set formatting. */
class PlanModelTest {
    @Test
    fun navigationBoundsWeekLabelsAndAddDate() {
        assertEquals(listOf("This week", "Next week", "Last week", "In 3 weeks", "2 weeks ago"), listOf(0, 1, -1, 3, -2).map(::weekLabel))
        assertEquals("Oct 5 to Oct 11", model().week.range)

        val nav = PlanNav(offset = 0, day = 4)
        assertEquals(2 to 4, nav.next(Bounds).next(Bounds).let { it.offset to it.day })
        assertEquals(PlanNav(offset = 0, day = 2), nav.next(Bounds).thisWeek(todayWeekday = 2))
        assertEquals(-3, PlanNav(offset = -9).within(Bounds).offset)
        assertEquals(8, PlanNav(offset = 20).within(Bounds).offset)
        assertFalse(model(nav = PlanNav(offset = -3)).week.canPrevious)
        assertFalse(model(nav = PlanNav(offset = 8)).week.canNext)
        assertEquals(6, model(nav = PlanNav(day = 9)).selectedDay)

        // addDate is offered only on today and past days, never on future days or future weeks.
        assertEquals("2026-10-05", model(nav = PlanNav(day = 0)).addDate)
        assertEquals("2026-10-07", model(nav = PlanNav(day = 2)).addDate)
        assertNull(model(nav = PlanNav(day = 4)).addDate)
        assertNull(model(week(days = (0..6).map { planDay(IsoTime.addDays("2026-10-12", it.toLong())) }, offset = 1), PlanNav(offset = 1, day = 0)).addDate)
    }

    @Test
    fun dayTabsStatesViewsAndDoneVsPlannedCards() {
        val tabs = model().tabs
        assertEquals(listOf(TabGlyph.Check, TabGlyph.Check, TabGlyph.Lift, TabGlyph.Run, TabGlyph.Lift, TabGlyph.Lift, TabGlyph.Rest), tabs.map { it.glyph })
        assertEquals(listOf(TabState.Done, TabState.Done, TabState.Today, TabState.Later, TabState.Later, TabState.Later, TabState.Rest), tabs.map { it.state })

        // Past unlogged lift day is NotLogged; skipped day is Skipped.
        val unlogged = defaultDays().toMutableList().also { it[0] = planDay(date(0), DayKind.LIFT, 1, planned(1)) }
        assertEquals(TabState.NotLogged, model(week(days = unlogged)).tabs[0].state)

        // Lift day views (Overview / EverySet / WarmUp) + fallback when warmups absent + footnote only on future days.
        val friCard = model(nav = PlanNav(day = 4)).card
        assertEquals(listOf(PlanView.Overview, PlanView.EverySet, PlanView.WarmUp), friCard.views)
        assertNotNull(friCard.footnote)
        assertNull(model(nav = PlanNav(day = 2)).card.footnote)
        val noWarm = defaultDays().toMutableList().also { it[4] = planDay(date(4), DayKind.LIFT, 3, planned(3, listOf(exercise("Bench Press", sets(3))))) }
        assertEquals(PlanView.Overview, model(week(days = noWarm), PlanNav(day = 4, view = PlanView.WarmUp)).card.view)

        // Done day links to History, no primary CTA; stub says no sets logged; rest day has no views/CTA.
        val doneCard = model(nav = PlanNav(day = 0)).card
        assertNull(doneCard.cta)
        assertEquals(Destination.History, doneCard.secondary!!.to)
        val stub = defaultDays().toMutableList().also { it[0] = planDay(date(0), DayKind.LIFT, 1, loggedLift(1, date(0), emptyList(), minutes = null, stub = true), logged = true) }
        assertTrue(model(week(days = stub), PlanNav(day = 0)).card.exercises.isEmpty())
        assertTrue(model(nav = PlanNav(day = 6)).card.let { it.cta == null && it.views.isEmpty() })
    }

    @Test
    fun todayNextSyncAndSingleStartButtonRule() {
        assertEquals(Destination.CheckIn, model(next = checkInNext).card.cta!!.to)
        assertEquals(Destination.WarmUp, model(next = warmUpNext).card.cta!!.to)
        assertEquals(Destination.Workout, model(next = liftNext).card.cta!!.to)
        assertNull(model(next = liftNext).card.ctaNote)
        assertNull(model(next = null).card.cta)
        // Non-today days and future weeks never show a Start CTA.
        for (d in listOf(0, 1, 3, 4, 5, 6)) assertNull(model(nav = PlanNav(day = d), next = liftNext).card.cta)
        val ahead = week(offset = 1, days = (0..6).map { planDay(IsoTime.addDays("2026-10-12", it.toLong()), DayKind.LIFT, 1, planned(1)) })
        assertNull(model(ahead, PlanNav(offset = 1, day = 2)).card.cta)

        // todayNext reads directly from TodayModel.
        val atLift = liftPlan(done = mapOf(StageId.CHECK_IN to 7, StageId.WARM_UP to 7))
        assertEquals(StageId.LIFT, todayNext(TodayModel(fullSnapshot(atLift), atLift, false))!!.stage)
        val allDone = liftPlan(done = mapOf(StageId.CHECK_IN to 7, StageId.WARM_UP to 7, StageId.LIFT to 8, StageId.RUN to 18))
        assertNull(todayNext(TodayModel(fullSnapshot(allDone), allDone, false)))

        // Run-only today starts Run; lift+run today starts lift first then run.
        val runOnly = defaultDays().toMutableList().also { it[2] = planDay(date(2), DayKind.RUN, run = PlanRun(easyRun.copy(dayOfWeek = 2), logged = false)) }
        assertEquals(Destination.Run, model(week(days = runOnly), PlanNav(day = 2)).card.cta!!.to)
        assertEquals("6.4 km · conversational pace", model(week(days = runOnly, unit = WeightUnit.Kg), PlanNav(day = 2)).card.subtitle)
        val liftedWithRun = defaultDays().toMutableList().also { it[2] = planDay(date(2), DayKind.LIFT, 2, loggedLift(2, date(2), listOf(exercise("Squat", sets(3)))), run = PlanRun(easyRun.copy(dayOfWeek = 2), logged = false), logged = true) }
        assertEquals(Destination.Run, model(week(days = liftedWithRun), PlanNav(day = 2), next = runNext).card.cta!!.to)
    }

    @Test
    fun skippedDaysSummaryAndSetFormatting() {
        val days = defaultDays().toMutableList()
        days[2] = planDay(date(2), reason = SkipReason.Vacation, status = vacationStatus("Cabin"), movesTo = date(4), training = true)
        days[3] = planDay(date(3), reason = SkipReason.Vacation, status = vacationStatus(), run = PlanRun(easyRun.copy(dayOfWeek = 3), logged = false, off = true), training = false)
        days[5] = planDay(date(5), reason = SkipReason.Break, status = breakStatus(), training = true)
        val m = model(week(days = days), PlanNav(day = 2))
        assertEquals(TabState.Skipped, m.tabs[2].state)
        assertEquals("Cabin", m.card.note)
        assertNull(m.card.cta)
        assertEquals("2 done · 1 skipped · 2 shifted", m.summary.went)
        assertEquals("2 lifts · 1 run", m.summary.holds)

        val noProg = model(week(programName = null, dayCount = 0, days = defaultDays().toMutableList().also { it[2] = planDay(date(2), DayKind.LIFT, 1) }), PlanNav(day = 2))
        assertEquals("No program yet", noProg.eyebrow)
        assertNull(noProg.card.cta)

        // Set scheme & text formatting.
        assertEquals("4 × 3, 1 × 3+ @ 150 lb", setScheme(sets(5, 3.0, 150.0, last = ps(150.0, 3.0, amrap = true))))
        assertEquals("1 × 5 @ 100 lb, 2 × 5 @ 120 lb", setScheme(listOf(ps(100.0, 5.0), ps(120.0, 5.0), ps(120.0, 5.0))))
        assertEquals("3 × 8", setScheme(sets(3, 8.0, null)))
        assertEquals("12 reps", setText(ps(null, 12.0)))
        assertEquals("3 × 8-12 @ 60 kg", setScheme(List(3) { ps(60.0, 12.0, WeightUnit.Kg, minReps = 8.0) }))
        assertEquals("No sets", setScheme(emptyList()))
    }
}
