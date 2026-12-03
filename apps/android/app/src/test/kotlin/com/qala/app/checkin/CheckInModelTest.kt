package com.qala.app.checkin

import androidx.compose.runtime.saveable.SaverScope
import com.qala.app.today.emptySnapshot
import com.qala.app.today.fullSnapshot
import com.qala.app.today.liftPlan
import com.qala.app.today.restPlan
import com.qala.data.model.SkipReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CheckInModel: muscle selection/ordering, snapshot plan & initial soreness, rest-day tip, draft clamping, and Saver. */
class CheckInModelTest {
    @Test
    fun muscleSelectionPlanAndInjuredPreFill() {
        assertEquals(listOf("calves", "quads", "glutes"), checkInMuscles(true, listOf("quads", "glutes"), listOf("calves")))
        assertEquals(listOf("quads", "glutes"), checkInMuscles(true, listOf("quads", "glutes"), listOf("quads")))
        assertEquals(FixedMuscles, checkInMuscles(false, listOf("chest"), emptyList()))
        assertEquals(FixedMuscles, checkInMuscles(true, emptyList(), emptyList()))

        val snap = fullSnapshot().copy(sessionMuscles = listOf("quads", "glutes"), injured = listOf("quads"), lastTrained = mapOf("quads" to "2026-10-05", "glutes" to "2026-10-06"))
        val lift = checkInPlan(snap, liftPlan("2026-10-07"))
        assertTrue(lift.liftDay && !lift.showTip)
        assertEquals(mapOf("quads" to 4), lift.initialSoreness)
        assertEquals(listOf("trained Mon", "trained yesterday"), lift.muscles.map { it.lastTrained })

        val sick = emptySnapshot(restPlan("2026-10-06", reason = SkipReason.Sick))
        val rest = checkInPlan(sick, sick.today!!)
        assertTrue(!rest.liftDay && rest.showTip && rest.muscles.map { it.id } == FixedMuscles)
    }

    @Test
    fun hintsRestDayTipDraftClampingAndSaver() {
        val quads = CheckInMuscle("quads", "Quads", "trained Mon", injured = false)
        assertEquals("trained Mon", muscleHint(quads, null))
        assertEquals("injured, still sore now", muscleHint(CheckInMuscle("quads", "Quads", "trained Mon", injured = true), 4))
        assertEquals("Easy hips: 90 s foam roller each side, then a short walk.", restDayTip(mapOf("quads" to 2), emptyList()))
        assertEquals("Easy front delts + quads: 90 s foam roller each side, then a short walk.", restDayTip(mapOf("quads" to 3, "frontdelts" to 4), listOf("frontdelts")))

        val draft = CheckInDraft().withRecovery(11).withSoreness("quads", 9).withNote("  knee achy  ")
        assertEquals(CheckInSave(10.0, mapOf("quads" to 4), "knee achy"), draft.toSave())
        assertEquals(0 to mapOf("quads" to 1), CheckInDraft().withRecovery(-1).recovery to CheckInDraft().withSoreness("quads", 0).soreness)
        assertNull(draft.withNote("   ").toSave().note)

        val toSave = CheckInDraft(3, mapOf("quads" to 4, "upperback" to 1), "short")
        assertEquals(toSave, CheckInDraft.Saver.restore(with(CheckInDraft.Saver) { SaverScope { true }.save(toSave) }!!))
    }
}
