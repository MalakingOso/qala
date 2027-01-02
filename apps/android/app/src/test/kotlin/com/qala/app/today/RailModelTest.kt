package com.qala.app.today

import com.qala.design.StageDotState
import com.qala.design.StageDotState.Done
import com.qala.design.StageDotState.Later
import com.qala.design.StageDotState.Now
import com.qala.design.StageDotState.Skipped
import org.junit.Assert.assertEquals
import org.junit.Test

class RailModelTest {
    private fun stage(id: String, state: StageDotState, doneTime: String? = null) =
        RailStage(id, id.replaceFirstChar { it.uppercase() }, state, doneTime)

    private val liftDay = listOf(stage("check-in", Done, "6:52"), stage("warm-up", Done, "7:12"), stage("lift", Now), stage("run", Later))
    private val restDay = listOf(stage("check-in", Now))

    @Test
    fun nextStageStepsClampsAndHandlesEmpty() {
        assertEquals(3, nextStage(liftDay, 2, +1))
        assertEquals(1, nextStage(liftDay, 2, -1))
        assertEquals(0, nextStage(liftDay, 0, -1))
        assertEquals(3, nextStage(liftDay, 3, +1))
        assertEquals(0, nextStage(restDay, 0, +1))
        assertEquals(0, nextStage(emptyList(), 0, +1))
    }

    @Test
    fun nowIndexAndRailDescription() {
        assertEquals(2, nowIndex(liftDay))
        assertEquals(0, nowIndex(restDay))
        assertEquals(1, nowIndex(listOf(stage("check-in", Done), stage("lift", Later))))
        assertEquals(3, nowIndex(liftDay.map { it.copy(state = Done) }))
        assertEquals(0, nowIndex(listOf(stage("check-in", Skipped), stage("lift", Later))))
        assertEquals(0, nowIndex(emptyList()))

        assertEquals("Day stages: lift now, 2 of 4 done", railDescription(liftDay))
        assertEquals("Day stages: check-in now, 0 of 1 done", railDescription(restDay))
        assertEquals("Day stages: 4 of 4 done", railDescription(liftDay.map { it.copy(state = Done) }))
        assertEquals("Day stages", railDescription(emptyList()))
    }
}
