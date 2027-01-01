package com.qala.app.history

import com.qala.data.db.LiftEntryEntity
import com.qala.data.db.LiftEntryWithSets
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.LiftSetEntity
import com.qala.data.db.RunSessionEntity
import com.qala.data.model.WeightUnit
import com.qala.data.program.VacationProgram
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** HistoryModel: week grouping at session offset, volume/warmup filtering, stubs, unit conversion, and formatting. */
class HistoryModelTest {
    private fun set(id: String, weight: Double, reps: Double, completed: Boolean = true, warmup: Boolean = false) =
        LiftSetEntity(id, "e0", 0, weight, "lb", reps, null, null, completed, warmup, false, false)

    private fun lift(id: String, iso: String, stub: Boolean = false, stage: String? = null, minutes: Double? = 58.0, sets: List<LiftSetEntity> = emptyList()) =
        LiftSessionWithEntries(
            LiftSessionEntity(id, Instant.parse(iso).toEpochMilli(), -240, 1, stub, stage, minutes, null, null, false),
            listOf(LiftEntryWithSets(LiftEntryEntity("$id/e0", id, 0, "squat"), sets)),
        )

    private fun run(id: String, iso: String, distanceM: Double = 11265.0, movingSec: Double? = 3840.0, stub: Boolean = false) =
        RunSessionEntity(id, Instant.parse(iso).toEpochMilli(), -240, distanceM, movingSec, movingSec ?: 0.0, stub, null, null, null, null, null, null, false)

    @Test
    fun weekGroupingLocalOffsetVolumeAndUnitConversion() {
        assertTrue(historyWeeks(emptyList(), emptyList()).isEmpty())
        val lifts = listOf(
            // 02:00 UTC Monday Sep 14 is Sunday evening Sep 13 at UTC-4.
            lift("a", "2026-09-14T02:00:00Z", sets = listOf(set("0", 135.0, 5.0, warmup = true), set("1", 225.0, 5.0), set("2", 225.0, 5.0, completed = false))),
            lift("b", "2026-09-06T21:30:00Z", sets = listOf(set("3", 100.0, 5.0))),
        )
        val weeks = historyWeeks(lifts, listOf(run("r", "2026-09-12T11:30:00Z")), mapOf(1 to "Lower A"))
        assertEquals(listOf("Sep 7–13, 2026", "Aug 31–Sep 6, 2026"), weeks.map { it.label })
        assertEquals(listOf("Lower [A]", "Run"), weeks[0].rows.map { it.title })
        assertEquals("Sun" to "1.1k lb · 58 min", weeks[0].rows[0].let { it.day to it.detail })
        assertEquals("Sat" to "7.0 mi · 1:04", weeks[0].rows[1].let { it.day to it.detail })

        val kgRow = historyWeeks(listOf(lift("k", "2026-09-13T21:30:00Z", minutes = null, sets = listOf(set("k0", 100.0, 10.0)))), emptyList(), unit = WeightUnit.Kg).single().rows.single()
        assertEquals("454 kg", kgRow.detail)
    }

    @Test
    fun stubsDayNamesAndFormatting() {
        val stubLift = lift("w", "2026-09-13T21:30:00Z", stub = true, stage = "lift", minutes = null)
        val stubWarm = lift("v", "2026-09-13T20:00:00Z", stub = true, stage = "warmup", minutes = null)
        val stubRun = run("x", "2026-09-13T12:00:00Z", stub = true)
        val rows = historyWeeks(listOf(stubLift, stubWarm), listOf(stubRun), mapOf(1 to "Lower A")).single().rows
        assertEquals(listOf("Lower [A]", "Lower [A] warm-up", "Run"), rows.map { it.title })
        assertEquals("Marked done · no sets logged", rows[0].detail)
        assertEquals("Marked done · nothing logged", rows[1].detail)
        assertEquals("Marked done · no distance logged", rows[2].detail)
        assertEquals("Workout", historyWeeks(listOf(stubLift), emptyList(), mapOf(2 to "Upper A")).single().rows.single().title)

        assertEquals(listOf("20.4k lb", "850 lb", "1k lb", "9.3k kg"), listOf(volumeText(20400.0, WeightUnit.Lb), volumeText(850.0, WeightUnit.Lb), volumeText(999.6, WeightUnit.Lb), volumeText(9300.0, WeightUnit.Kg)))
        assertEquals(listOf("58 min", "1:04", "2:00"), listOf(durationText(3480.0), durationText(3840.0), durationText(7200.0)))

        // Vacation bodyweight session shows Vacation · Full Body title and set count instead of "0 lb".
        val vacLift = LiftSessionWithEntries(
            LiftSessionEntity("vb1", Instant.parse("2026-09-13T18:00:00Z").toEpochMilli(), -240, 2, false, null, 28.0, null, null, false, programId = VacationProgram.ID),
            listOf(LiftEntryWithSets(LiftEntryEntity("vb1/e0", "vb1", 0, "pushUp", "bodyweight"), listOf(set("0", 0.0, 12.0), set("1", 0.0, 12.0), set("2", 0.0, 10.0)))),
        )
        val vacRow = historyWeeks(listOf(vacLift), emptyList(), mapOf(2 to "Lower A")).single().rows.single()
        assertEquals("Vacation · Full Body B", vacRow.title)
        assertEquals("3 sets · 28 min", vacRow.detail)
    }
}
