package com.qala.app.skip

import com.qala.data.model.AvailabilityStatus
import com.qala.data.model.SkipReason
import com.qala.data.today.DayStatus
import com.qala.data.today.StatusSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** SkipModel: draft validation, initial span recovery, confirmWrites & undoWrites state transitions, and copy helpers. */
class SkipModelTest {
    private val today = "2026-10-07"
    private fun shifts(r: SkipReason) = r == SkipReason.Vacation || r == SkipReason.Sick
    private fun status(reason: SkipReason, span: StatusSpan, muscle: String? = null, note: String? = null) = DayStatus(reason, span, muscle, note, shifts(reason))

    @Test
    fun draftValidationInjuryMusclesAndInitialSpanRecovery() {
        val injured = SkipDraft().withReason(SkipReason.Injured)
        assertFalse(injured.valid)
        val picked = injured.withMuscle("calves")
        assertTrue(picked.valid)
        assertEquals(null, picked.withReason(SkipReason.Sick).muscle)

        assertEquals(15, InjuryMuscles.size)
        assertFalse("back" in InjuryMuscles || "shoulders" in InjuryMuscles)

        assertEquals(SkipMode.New, skipRequest(today, null).mode)
        val change = skipRequest(today, status(SkipReason.Injured, StatusSpan.Range("2026-10-06", "2026-10-12"), "quads", "left knee"))
        assertEquals(SkipMode.Change to SkipDraft(SkipReason.Injured, "quads", SkipSpan.Seven, "left knee"), change.mode to change.draft)
        assertEquals(SkipSpan.Open, initialDraft(status(SkipReason.Break, StatusSpan.Range("2026-10-01", null)), today).span)
        assertEquals(SkipSpan.Day, initialDraft(status(SkipReason.Break, StatusSpan.Range("2026-10-05", today)), today).span)
        assertEquals(SkipSpan.Three, initialDraft(status(SkipReason.Break, StatusSpan.Range(today, "2026-10-09")), today).span)
    }

    @Test
    fun confirmWritesAndUndoWritesTransitions() {
        assertThrows(IllegalArgumentException::class.java) { confirmWrites(SkipDraft(SkipReason.Injured), today, null) }
        assertEquals(listOf<SkipWrite>(SkipWrite.SkipDay(today, SkipReason.Sick, null, "flu")), confirmWrites(SkipDraft(SkipReason.Sick, note = "  flu  "), today, null))
        assertEquals(listOf<SkipWrite>(SkipWrite.SetStatus(AvailabilityStatus.Injured, today, "2026-10-13", "quads", "knee")), confirmWrites(SkipDraft(SkipReason.Injured, "quads", SkipSpan.Seven, "knee"), today, null))
        assertEquals(listOf<SkipWrite>(SkipWrite.SetStatus(AvailabilityStatus.Break, today, null, null, null)), confirmWrites(SkipDraft(SkipReason.Break, span = SkipSpan.Open), today, null))

        // Span over a one-day skip undoes the skip first; same-reason span keeps original start; shortening ends yesterday or clears if started today.
        val overOneDay = confirmWrites(SkipDraft(SkipReason.Sick, span = SkipSpan.Three), today, status(SkipReason.Break, StatusSpan.OneDay))
        assertTrue(overOneDay.size == 2 && overOneDay[0] == SkipWrite.UndoSkip(today) && overOneDay[1] is SkipWrite.SetStatus)

        val running = status(SkipReason.Sick, StatusSpan.Range("2026-10-05", null), note = "flu")
        assertEquals("2026-10-05", (confirmWrites(SkipDraft(SkipReason.Sick, span = SkipSpan.Three), today, running).single() as SkipWrite.SetStatus).since)
        assertEquals(today, (confirmWrites(SkipDraft(SkipReason.Break, span = SkipSpan.Three), today, running).single() as SkipWrite.SetStatus).since)
        assertEquals(listOf(SkipWrite.SetStatus(AvailabilityStatus.Sick, "2026-10-05", "2026-10-06", null, "flu"), SkipWrite.SkipDay(today, SkipReason.Break, null, null)), confirmWrites(SkipDraft(SkipReason.Break), today, running))
        assertEquals(listOf(SkipWrite.ClearStatus, SkipWrite.SkipDay(today, SkipReason.Break, null, null)), confirmWrites(SkipDraft(SkipReason.Break), today, status(SkipReason.Sick, StatusSpan.Range(today, "2026-10-09"))))

        // Undo writes: one-day -> UndoSkip; started today -> ClearStatus; started earlier -> end yesterday.
        assertEquals(listOf<SkipWrite>(SkipWrite.UndoSkip(today)), undoWrites(status(SkipReason.Sick, StatusSpan.OneDay), today))
        assertEquals(listOf<SkipWrite>(SkipWrite.ClearStatus), undoWrites(status(SkipReason.Sick, StatusSpan.Range(today, null)), today))
        assertEquals(listOf<SkipWrite>(SkipWrite.SetStatus(AvailabilityStatus.Injured, "2026-10-05", "2026-10-06", "quads", "knee")), undoWrites(status(SkipReason.Injured, StatusSpan.Range("2026-10-05", "2026-10-12"), "quads", "knee"), today))
    }

    @Test
    fun whatHappensAndSpanLineCopy() {
        assertTrue("pushes back" in whatHappens(SkipReason.Vacation, null, SkipSpan.Seven, shifts = true))
        assertEquals("Today's workout is skipped.", whatHappens(SkipReason.Break, null, SkipSpan.Day, shifts = false))
        assertTrue("front delts" in whatHappens(SkipReason.Injured, "frontdelts", SkipSpan.Day, shifts = false))
        assertEquals("Today only", spanLine(status(SkipReason.Sick, StatusSpan.OneDay), today))
        assertEquals("Since Monday, until you say so", spanLine(status(SkipReason.Sick, StatusSpan.Range("2026-10-05", null)), today))
        assertEquals("Since yesterday, until tomorrow", spanLine(status(SkipReason.Break, StatusSpan.Range("2026-10-06", "2026-10-08")), today))
    }

    @Test
    fun vacationWorkoutOptInDraftWritesAndCopy() {
        val vac = SkipDraft().withReason(SkipReason.Vacation).withVacationWorkout(true)
        assertTrue(vac.vacationWorkout)
        assertFalse(vac.withReason(SkipReason.Sick).vacationWorkout)
        assertFalse(SkipDraft().withReason(SkipReason.Break).withVacationWorkout(true).vacationWorkout)

        assertTrue("Bodyweight workouts" in whatHappens(SkipReason.Vacation, null, SkipSpan.Seven, shifts = true, vacationWorkout = true))
        assertEquals(
            listOf<SkipWrite>(SkipWrite.SkipDay(today, SkipReason.Vacation, null, null, vacationWorkout = true)),
            confirmWrites(vac, today, null),
        )
        assertEquals(
            listOf<SkipWrite>(SkipWrite.SetStatus(AvailabilityStatus.Vacation, today, "2026-10-13", null, null, vacationWorkout = true)),
            confirmWrites(vac.withSpan(SkipSpan.Seven), today, null),
        )
        val existing = DayStatus(SkipReason.Vacation, StatusSpan.Range("2026-10-05", "2026-10-11"), shifts = true, vacationWorkout = true)
        assertTrue(initialDraft(existing, today).vacationWorkout)
        assertEquals(
            listOf<SkipWrite>(SkipWrite.SetStatus(AvailabilityStatus.Vacation, "2026-10-05", "2026-10-06", null, null, vacationWorkout = true)),
            undoWrites(existing, today),
        )
    }
}
