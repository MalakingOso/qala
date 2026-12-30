package com.qala.app.workout

import com.qala.data.core.RestFirstSet
import com.qala.data.program.ExerciseClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RestTimer countdown math and thin FFI smoke for restPlan ledger. */
class RestPlanTest {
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
    fun restPlanFfiSmokeCoversLedgerLabelsAndSumInvariant() {
        val base = RestInput(ExerciseClass.Secondary, 10.0, 10.0)
        // The plan's rest is the rest: a minute stays a minute, though this class of lift would start at two.
        val planned = restPlan(base.copy(explicitBase = 60))
        assertEquals(60, planned.seconds)
        assertEquals(listOf("Your plan's rest"), planned.rows.map { it.label })

        val tired = restPlan(base.copy(context = RestContext(soreness = 4)))
        assertEquals(150, tired.seconds)
        val drift = restPlan(base.copy(loggedReps = 8.0, setNumber = 3, weight = 100.0, first = RestFirstSet(10.0, null, 100.0)))
        assertTrue(drift.rows.any { it.label == "Reps or effort slipped since the first set" })
    }
}
