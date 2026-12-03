package com.qala.data.seed

import com.qala.data.IsoTime
import com.qala.data.engine.EngineCompute
import com.qala.data.model.Availability
import com.qala.data.model.WeightUnit
import com.qala.data.program.ProgramEngine
import com.qala.data.today.DayKind
import com.qala.data.today.RustDayRules
import com.qala.data.today.Schedule
import com.qala.data.today.StageId
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end check of SeedGenerator for a pinned date: determinism, LS++ replay, and EngineCompute snapshot. */
class SeedTest {
    private val today = LocalDate.of(2026, 10, 7)
    private val zone = ZoneId.of("America/New_York")
    private val programs = ProgramEngine()
    private val seed: SeedData = SeedGenerator(programs).generate(today, zone)

    @Test
    fun seedIsDeterministicReplaysCleanlyAndProgressesProgram() {
        val again = SeedGenerator(ProgramEngine()).generate(today, zone)
        assertEquals(seed.programText, again.programText)
        assertEquals(seed.sessions.map { it.bundle }, again.sessions.map { it.bundle })
        assertEquals(11, seed.sessions.size)
        assertEquals(6, seed.runs.size)
        assertEquals(21, seed.checkIns.size)
        assertEquals("2026-09-25", seed.skips.single().date)
        assertTrue(seed.programText != GzclpProgram.TEXT)

        val replayed = programs.evaluate(seed.programText, GzclpProgram.NAME, WeightUnit.Lb, seed.exerciseData)
        assertEquals(emptyList<Any>(), replayed.program.getValue("errors").jsonArray.toList())
        val schedule = Schedule(setOf(0, 2, 4, 5), 4, seed.sessions.map { it.bundle.session }, RustDayRules(Availability(), emptyList()))
        assertEquals(4, schedule.pointerAt(today.toString()))
        assertEquals(seed.sessions.last().nextDay, schedule.pointerAt(today.toString()))

        for (s in seed.sessions) {
            val date = IsoTime.localDateKey(s.bundle.session.startedAtMs, s.bundle.session.offsetMin)
            val c = seed.checkIns.single { IsoTime.localDateKey(it.atMs, it.offsetMin) == date }
            assertEquals(45 * 60_000L, s.bundle.session.startedAtMs - c.atMs)
        }
    }

    @Test
    fun seedProducesValidEngineSnapshotAndTodayPlan() {
        val nowMs = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val snap = EngineCompute(programs).compute(seed.engineInput(), nowMs, zone)
        assertTrue(snap.loaded && snap.error == null && snap.warnings.isEmpty())
        assertTrue(snap.stateView!!.fatigueSystemic > 0.0 && snap.stateView.fitnessRun > 0.0)
        assertEquals(21, snap.readiness!!.checkinCount28d)
        assertNotNull(snap.weightTrend)

        val plan = snap.today!!
        assertEquals("2026-10-07", plan.date)
        assertTrue(plan.liftDay && !plan.hasRun)
        assertEquals(4, plan.programDay)
        assertEquals(3, plan.stages.size)
        assertEquals(StageId.CHECK_IN, plan.now)
        assertEquals(listOf(DayKind.LIFT, DayKind.RUN, DayKind.LIFT, DayKind.RUN, DayKind.LIFT, DayKind.LIFT, DayKind.REST), snap.week!!.days.map { it.kind })
        assertTrue(snap.weekLoad!!.done[0] > 0.0 && snap.weekLoad.done[1] > 0.0 && snap.weekLoad.planned[2] > 0.0 && snap.weekLoad.planned[6] == 0.0)
        assertEquals("2026-10-08", snap.nextRun!!.date)
    }
}
