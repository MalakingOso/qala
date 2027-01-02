package com.qala.app.run

import com.qala.data.core.RunEvent
import com.qala.data.core.RunExpandedStep
import com.qala.data.core.RunStepIntensity
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutSpec
import com.qala.data.core.RunWorkoutStep
import com.qala.data.db.RunFixDao
import com.qala.data.db.RunFixEntity
import com.qala.data.model.CueEvery
import com.qala.data.model.RunningSettings
import com.qala.data.model.WeightUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Run UI/service helpers: CueText, BLE HeartRate parsing, RunOptions mapping, and RunFeed gap cutting. */
class RunTest {
    private val mi = 1609.344

    @Test
    fun cueTextAndSpokenDuration() {
        assertEquals("1 mile. Time 9 minutes 12 seconds. Average pace 9 minutes 12 seconds per mile.", cueText(RunEvent.DistanceCue(1, mi, 552.0, 552.0 / mi), WeightUnit.Lb))
        assertEquals("2 kilometres. Time 10 minutes. Average pace 5 minutes per kilometre.", cueText(RunEvent.DistanceCue(2, 2000.0, 600.0, 0.3), WeightUnit.Kg))
        assertEquals("1 mile. Time 45 seconds.", cueText(RunEvent.DistanceCue(1, mi, 45.0, null), WeightUnit.Lb))
        assertEquals("3 miles. Time 1 hour 2 minutes. Average pace 20 minutes 40 seconds per mile.", cueText(RunEvent.DistanceCue(3, 4828.032, 3720.0, 3720.0 / 4828.032), WeightUnit.Lb))

        fun step(kind: RunStepKind, d: Double? = null, s: Double? = null, mps: Double? = null) =
            RunEvent.StepStart(0, RunExpandedStep(kind, distanceM = d, seconds = s, targetMps = mps, index = 0))
        assertEquals("Work, 0.5 miles, target pace 8 minutes per mile.", cueText(step(RunStepKind.Work, d = mi / 2, mps = mi / 480.0), WeightUnit.Lb))
        assertEquals("Cool-down.", cueText(step(RunStepKind.Cooldown), WeightUnit.Lb))
        assertEquals("Speed up a little.", cueText(RunEvent.SpeedUp(0, 3.0), WeightUnit.Lb))
        assertEquals("Workout complete.", cueText(RunEvent.WorkoutComplete, WeightUnit.Lb))
        assertNull(cueText(RunEvent.StepEnd(0), WeightUnit.Lb))
        assertEquals("1 minute 1 second" to "2 hours 5 minutes", spokenDuration(61.0) to spokenDuration(7500.0))
    }

    @Test
    fun bleHeartRateParsingAndRunOptions() {
        fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        assertEquals(72, parseHeartRate(bytes(0x00, 72)))
        assertEquals(172, parseHeartRate(bytes(0x00, 172)))
        assertEquals(300, parseHeartRate(bytes(0x01, 0x2C, 0x01)))
        assertEquals(150, parseHeartRate(bytes(0x16, 150, 0x10, 0x00)))
        for (bad in listOf(bytes(), bytes(0x00), bytes(0x01, 0x2C), bytes(0x00, 0))) assertNull(parseHeartRate(bad))

        assertEquals(804.672, runOpts(RunningSettings(), WeightUnit.Lb).cues!!.everyDistM!!, 1e-9)
        assertEquals(1000.0, runOpts(RunningSettings(cueEvery = CueEvery.One), WeightUnit.Kg).cues!!.everyDistM!!, 0.0)
        assertEquals(300.0, runOpts(RunningSettings(cueEvery = CueEvery.Time), WeightUnit.Lb).cues!!.everySec!!, 0.0)
        assertNull(runOpts(RunningSettings(cues = false), WeightUnit.Lb).cues)
        assertEquals(1000.0, runOpts(RunningSettings(), WeightUnit.Kg).splitM!!, 0.0)
        assertEquals(0.0, runOpts(RunningSettings(autopause = false), WeightUnit.Lb).autopause!!.lowMps!!, 0.0)
    }

    @Test
    fun runFeedCutsGapsAndIgnoresRefusedFixes() {
        val start = 1_800_000_000_000L
        val stepDeg = 2.7e-5
        fun RunFeed.steady(fromSec: Int, seconds: Int, lat0: Double, firstIsGap: Boolean = false) {
            for (k in 0 until seconds) assertNotNull(push(start + (fromSec + k) * 1000L, lat0 + k * stepDeg, -122.3321, 4.0, null, null, gap = firstIsGap && k == 0))
        }

        RunFeed(null, start).use { feed ->
            feed.steady(1, 60, 47.6)
            feed.steady(181, 60, 47.6 + 59 * stepDeg + 0.0027, firstIsGap = true)
            val live = feed.live!!
            val run = feed.finish()
            assertEquals(120_000L, feed.cutMs)
            assertTrue(run.distanceM in 300.0..400.0 && run.movingSec in 100.0..125.0)
            assertEquals(239.0, feed.elapsedSec(run), 3.0)
            assertTrue(run.points.any { it.gap })
            assertEquals(run.distanceM, live.distM, 1e-6)
        }

        RunFeed(null, start).use { feed ->
            assertNull(feed.push(start + 1000, Double.NaN, 0.0, 4.0, null, null, gap = false))
            assertNotNull(feed.push(start + 2000, 47.6, -122.3321, 4.0, null, null, gap = false))
        }
    }

    @Test
    fun replayRebuildsProcessedRunFromStoredFixes() = runBlocking {
        val start = 1_800_000_000_000L
        val stepDeg = 2.7e-5
        // 60 steady fixes, a two-minute hole, 60 more: the replay must match the live run exactly.
        val rows = (1..60).map { k ->
            RunFixEntity("r1", start + k * 1000L, 47.6 + (k - 1) * stepDeg, -122.3321, 4.0, null, null, 0, 0)
        } + (181..240).map { k ->
            RunFixEntity("r1", start + k * 1000L, 47.6 + 59 * stepDeg + 0.0027 + (k - 181) * stepDeg, -122.3321, 4.0, null, null, if (k == 181) 1 else 0, if (k == 240) 1 else 0)
        }
        val dao = object : RunFixDao {
            override suspend fun insert(fix: RunFixEntity): Long = 0L
            override suspend fun fixes(runId: String): List<RunFixEntity> = if (runId == "r1") rows else emptyList()
            override suspend fun advanceLast(runId: String) {}
            override suspend fun setEle(runId: String, tMs: Long, ele: Double?) {}
            override suspend fun deleteRun(runId: String) {}
        }
        val expected = RunFeed(null, start).use { feed ->
            for (row in rows) {
                assertNotNull(feed.push(row.tMs, row.lat, row.lon, row.acc, row.hr, row.ele, row.gap == 1))
                repeat(row.advances) { feed.advance() }
            }
            feed.finish()
        }
        val run = replayProcessedRun(dao, "r1", startedAtMs = start)
        assertNotNull(run)
        run!!
        assertEquals(expected.points.size, run.points.size)
        assertEquals(expected.distanceM, run.distanceM, 1e-9)
        assertEquals(expected.movingSec, run.movingSec, 1e-9)
        assertTrue("the resumed segment is marked", run.points.any { it.gap })
        assertNull("no fixes means totals only", replayProcessedRun(dao, "missing", startedAtMs = start))
    }

    @Test
    fun walkRunCuesWalkSafeAutoPauseAndIndoorTick() {
        val walkStep = RunEvent.StepStart(
            1,
            RunExpandedStep(RunStepKind.Walk, seconds = 90.0, intensity = RunStepIntensity.Conversational, index = 1),
        )
        val runStep = RunEvent.StepStart(
            2,
            RunExpandedStep(RunStepKind.Work, seconds = 60.0, intensity = RunStepIntensity.Conversational, index = 2),
        )
        assertEquals("Walk, 1 minute 30 seconds.", cueText(walkStep, WeightUnit.Lb))
        assertEquals("Run, 1 minute, conversational pace.", cueText(runStep, WeightUnit.Lb))

        val workout = RunWorkoutSpec(
            listOf(
                RunWorkoutStep(RunStepKind.Warmup, seconds = 10.0, intensity = RunStepIntensity.Conversational),
                RunWorkoutStep(RunStepKind.Work, seconds = 10.0, intensity = RunStepIntensity.Conversational),
                RunWorkoutStep(RunStepKind.Walk, seconds = 10.0, intensity = RunStepIntensity.Conversational),
            ),
        )
        val walkOpts = runOpts(RunningSettings(), WeightUnit.Lb, workout = workout, indoor = false)
        assertEquals(0.35, walkOpts.autopause!!.lowMps!!, 1e-9)
        assertEquals(0.70, walkOpts.autopause!!.highMps!!, 1e-9)

        val indoorOpts = runOpts(RunningSettings(), WeightUnit.Lb, workout = workout, indoor = true)
        assertEquals(0.0, indoorOpts.autopause!!.lowMps!!, 1e-9)
        assertEquals(300.0, indoorOpts.cues!!.everySec!!, 1e-9)

        val start = 1_800_000_000_000L
        RunFeed(indoorOpts, start).use { feed ->
            val t0 = feed.tick(start, gap = false)!!
            assertEquals(RunStepKind.Warmup, t0.live.step?.step?.kind)
            val t1 = feed.tick(start + 10_000L, gap = false)!!
            assertEquals(RunStepKind.Work, t1.live.step?.step?.kind)
            val t2 = feed.tick(start + 20_000L, gap = false)!!
            assertEquals(RunStepKind.Walk, t2.live.step?.step?.kind)
            val t3 = feed.tick(start + 30_000L, gap = false)!!
            assertTrue(t3.live.workoutComplete)
            val done = feed.finish()
            assertEquals(30.0, done.movingSec, 1e-6)
        }
    }
}
