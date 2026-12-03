package com.qala.app.workout

import com.qala.data.core.RestFirstSet
import com.qala.data.core.RestObservation
import com.qala.data.db.LiftEntryEntity
import com.qala.data.db.LiftEntryWithSets
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.LiftSetEntity
import com.qala.data.program.ExerciseClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RestTimer countdown math, restSamples extraction from Room history, and thin FFI smoke for restPlan ledger. */
class RestPlanTest {
    private fun set(i: Int, rpe: Double? = 8.0, target: Double? = 8.0, taken: Int? = null, warmup: Boolean = false) = LiftSetEntity(
        "e/$i", "e", i, 100.0, "lb", 5.0, rpe, target, true, warmup, false, false,
        restTakenSec = taken, restBaseSec = taken?.let { 120 }, restAdjustSec = taken?.let { 0 }, restPlannedSec = taken?.let { 120 },
    )

    private fun session(id: String, at: Long, vararg sets: LiftSetEntity, stub: Boolean = false) = LiftSessionWithEntries(
        LiftSessionEntity(id, at, 0, 1, stub, null, null, null, null, false),
        listOf(LiftEntryWithSets(LiftEntryEntity("$id/0", id, 0, "squat"), sets.toList())),
    )

    @Test
    fun restTimerCountsDownClampsAndAddsTime() {
        val t = RestTimer(100_000, 60)
        assertEquals(60, t.remainingSec(50_000))
        assertEquals(0, t.elapsedSec(50_000))
        assertEquals(30, t.remainingSec(130_000))
        assertEquals(0.5f, t.fraction(130_000), 1e-4f)
        assertFalse(t.isUp(159_999))
        assertTrue(t.isUp(160_000))
        assertEquals(0, t.remainingSec(900_000))
        assertFalse(t.plus(30).isUp(160_000))
        assertTrue(RestTimer(0, 0).isUp(0))
    }

    @Test
    fun restSamplesFiltersWarmupsStubsAndOutliersOldestFirst() {
        val samples = restSamples(listOf(session("s", 1, set(0, taken = 90), set(1, rpe = 8.5), set(2, rpe = 9.5, taken = 100), set(3, rpe = 9.5))))
        assertEquals(listOf(true, false), samples.map { it.second.hit })
        assertEquals(RestObservation(90.0, 120.0, 0.0, 120.0, true), samples[0].second)
        assertTrue(restSamples(listOf(session("one", 1, set(0, taken = 90)))).isEmpty())

        val ordered = restSamples(listOf(session("b", 2, set(0, taken = 70), set(1)), session("a", 1, set(0, taken = 60), set(1))))
        assertEquals(listOf(60.0, 70.0), ordered.map { it.second.taken })
        assertTrue(restSamples(listOf(session("w", 1, set(0, taken = 60, warmup = true), set(1)))).isEmpty())
        assertTrue(restSamples(listOf(session("st", 1, set(0, taken = 60), set(1), stub = true))).isEmpty())
        assertTrue(restSamples(listOf(session("lg", 1, set(0, taken = 1200), set(1)))).isEmpty())
    }

    @Test
    fun restPlanFfiSmokeCoversLedgerLabelsAndSumInvariant() {
        val base = RestInput(ExerciseClass.Secondary, 10.0, 10.0)
        val paced = restPlan(base.copy(context = RestContext(cls = List(10) { RestObservation(90.0, 120.0, 0.0, 120.0, true) })))
        assertEquals(paced.seconds, paced.rows.sumOf { it.seconds })
        assertTrue(paced.rows[1].label.contains("Your pace"))

        val tired = restPlan(base.copy(context = RestContext(soreness = 4)))
        assertEquals(150, tired.seconds)
        val drift = restPlan(base.copy(loggedReps = 8.0, setNumber = 3, weight = 100.0, first = RestFirstSet(10.0, null, 100.0)))
        assertTrue(drift.rows.any { it.label == "Reps or effort slipped since the first set" })
    }
}
