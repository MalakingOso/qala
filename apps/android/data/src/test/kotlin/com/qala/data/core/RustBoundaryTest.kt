package com.qala.data.core

import com.qala.data.IsoTime
import com.qala.data.model.Availability
import com.qala.data.model.AvailabilityStatus
import com.qala.data.model.BodyWeightRecord
import com.qala.data.model.CheckInRecord
import com.qala.data.model.DayClass
import com.qala.data.model.DaySkip
import com.qala.data.model.LiftEntryRecord
import com.qala.data.model.LiftSessionRecord
import com.qala.data.model.LiftSetRecord
import com.qala.data.model.RunRecord
import com.qala.data.model.RunZone
import com.qala.data.model.SettingsRecord
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.sync.ClockedField
import com.qala.data.sync.Hlc
import com.qala.data.sync.RecordWriter
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.qala_ffi.QalaException
import uniffi.qala_ffi.apiVersion
import uniffi.qala_ffi.dryRun
import uniffi.qala_ffi.formatPlanner
import uniffi.qala_ffi.lintPlanner
import uniffi.qala_ffi.qalaSettingsToLiftoscript
import uniffi.qala_ffi.unresolvedSets

/** Thin FFI boundary smoke tests verifying Kotlin DTO marshalling, envelopes, and error mapping across libqala_ffi. */
class RustBoundaryTest {
    private fun set(weight: Double, reps: Double, rpe: Double? = 8.0) =
        LiftSetRecord(weight, WeightUnit.Lb, reps, rpe = rpe, completed = true)

    private fun squatSession(id: String = "s1", at: String = "2026-10-01T17:30:00-04:00", stub: Boolean = false) =
        LiftSessionRecord(id, at, programDayIndex = 1, stub = stub, entries = if (stub) emptyList() else listOf(LiftEntryRecord("squat", List(3) { set(225.0, 5.0) })))

    @Test
    fun libraryVersionEngineReadinessWeekLoadAndWeightTrend() {
        assertEquals(1u, apiVersion())
        assertTrue(QalaCore.libraryMatches())

        val req = BuildEngineStateRequest(
            records = listOf(squatSession(), RunRecord("r1", "2026-10-02T07:05:00-04:00", 8046.7, 2580.0, 2711.5, srpe = 6.0, minutes = 45.0)),
            checkins = listOf(CheckInRecord("c1", "2026-10-01T16:45:00-04:00", 7.0, mapOf("quads" to 2))),
            settings = SettingsRecord(),
        )
        val res = QalaCore.buildEngineState(req)
        assertEquals(emptyList<String>(), res.warnings)
        val view = QalaCore.stateView(res.state)
        assertTrue(view.fatigueMuscle.getValue("quads") > 0.0 && view.fatigueSystemic > 0.0 && view.fitness.isNotEmpty())
        assertEquals("2026-10-02", view.updated.take(10))

        // A main lift keeps an e1RM line per kind of equipment; none recorded is the usual one.
        fun bench(on: String?, weight: Double) = LiftEntryRecord("benchPress", listOf(set(weight, 5.0)), on)
        val benches = squatSession().copy(entries = listOf(bench(null, 185.0), bench("barbell", 190.0), bench("dumbbell", 120.0)))
        val obs = QalaCore.stateView(QalaCore.buildEngineState(BuildEngineStateRequest(listOf(benches), emptyList(), SettingsRecord())).state).e1rmObs
        assertEquals(mapOf("benchPress" to 2, "benchPress_dumbbell" to 1), obs.mapValues { it.value.size })

        // Stub dropped, unknown exercise warns, bad date throws Evaluation.
        val empty = QalaCore.buildEngineState(BuildEngineStateRequest(emptyList(), emptyList(), SettingsRecord()))
        assertEquals(empty.state, QalaCore.buildEngineState(BuildEngineStateRequest(listOf(squatSession(stub = true)), emptyList(), SettingsRecord())).state)
        val unk = squatSession().copy(entries = listOf(LiftEntryRecord("zzz", listOf(set(100.0, 5.0)))))
        assertEquals(listOf("unknown exercise: zzz"), QalaCore.buildEngineState(BuildEngineStateRequest(listOf(unk), emptyList(), SettingsRecord())).warnings)
        assertThrows(QalaException.Evaluation::class.java) {
            QalaCore.buildEngineState(BuildEngineStateRequest(listOf(squatSession(at = "2026-02-30T17:30:00-04:00")), emptyList(), SettingsRecord()))
        }

        val summary = QalaCore.readinessSummary(
            ReadinessSummaryRequest(listOf(squatSession()), listOf(CheckInRecord("c", "2026-10-02T08:00:00-04:00", 5.0, mapOf("quads" to 4))), SettingsRecord(), "2026-10-02T13:00:00-04:00", -240, listOf("quads")),
        )
        assertTrue(summary.checkedInToday && summary.average28d != null && summary.today.soreBlockedMuscles == listOf("quads"))

        val planned = listOf(PlannedDay.Lift(listOf(PlannedExercise("squat", 5.0))), PlannedDay.Run(8000.0, RunZone.Easy), PlannedDay.Rest, PlannedDay.Rest, PlannedDay.Rest, PlannedDay.Rest, PlannedDay.Rest)
        val wl = QalaCore.weekLoad(WeekLoadRequest(planned, listOf(squatSession(at = "2026-09-28T17:30:00-04:00")), SettingsRecord(), "2026-09-28"))
        assertTrue(wl.planned[0] > 0 && wl.planned[1] > 0 && wl.planned[2] == 0.0 && wl.done[0] > 0)
        assertThrows(QalaException::class.java) { QalaCore.weekLoad(WeekLoadRequest(List(7) { PlannedDay.Rest }, emptyList(), SettingsRecord(), "2026-09-29")) }

        assertNull(QalaCore.weightTrend(WeightTrendRequest(List(2) { BodyWeightRecord("w$it", IsoTime.addDays("2026-10-01", it.toLong()), 80.0) }, "2026-10-02")))
        assertNotNull(QalaCore.weightTrend(WeightTrendRequest(List(8) { BodyWeightRecord("w$it", IsoTime.addDays("2026-09-24", it.toLong()), 82.0 - it * 0.2) }, "2026-10-01")))
    }

    @Test
    fun availabilityPlatesAndSessionMusclesFfi() {
        val sick = Availability(AvailabilityStatus.Sick, since = "2026-10-01")
        assertEquals(DayClass.Shift, QalaCore.classifyDay("2026-10-03", sick, emptyList()))
        assertEquals(SkipReason.Sick, QalaCore.reasonOn("2026-10-03", sick, emptyList()))
        assertEquals(DayClass.Rest, QalaCore.classifyDay("2026-10-04", Availability(), listOf(DaySkip("2026-10-04", SkipReason.Break))))
        assertTrue(QalaCore.shiftsPlan(SkipReason.Vacation) && !QalaCore.shiftsPlan(SkipReason.Injured))

        val plan = QalaCore.planPlates(245.0, 45.0, DefaultLbPlates)
        assertEquals(listOf(45.0, 45.0, 10.0), plan.exact?.perSide)
        assertEquals("per side 45 · 45 · 10", QalaCore.platesShorthand(listOf(45.0, 45.0, 10.0)))
        assertEquals(245.0, QalaCore.roundWeight(243.0, 45.0, DefaultLbPlates), 0.0)
        assertEquals("take off 5, add 25 each side", QalaCore.describeChange(listOf(45.0, 5.0), listOf(45.0, 25.0)))
        assertEquals(1, QalaCore.chooseNextPlates(listOf(45.0, 25.0), 215.0, 45.0, DefaultLbPlates)?.keptInner)

        val squat = QalaCore.exerciseMuscles(listOf("squat")).getValue("squat")!!.targets
        val bench = QalaCore.exerciseMuscles(listOf("benchPress")).getValue("benchPress")!!.targets
        assertEquals((squat + bench).distinct(), QalaCore.sessionMuscles(listOf("squat", "benchPress", "squat")))
        assertNull(QalaCore.exerciseMuscles(listOf("zzz")).getValue("zzz"))
        assertEquals(emptyList<String>(), QalaCore.sessionMuscles(emptyList()))
    }

    @Test
    fun runRecorderLifecycleBatchAndErrors() {
        val opts = RunOpts(workout = RunWorkoutSpec(listOf(RunWorkoutStep(RunStepKind.Warmup, seconds = 20.0), RunWorkoutStep(RunStepKind.Cooldown))), cues = RunCueOptions(everyDistM = 100.0))
        val fixes = (0..40).map { i -> RunFix(i.toDouble(), 47.6062 + 3.0 * i / 111319.49, -122.3321, 3.0) }
        val recorded = RunRecorder(opts).use { rec ->
            fixes.forEach { rec.pushFix(it) }
            assertTrue(rec.advance().live.workoutComplete)
            val run = rec.finish()
            assertEquals(run, rec.finish())
            assertThrows(QalaException.Evaluation::class.java) { rec.pushFix(RunFix(99.0, 47.6, -122.3, 4.0)) }
            assertThrows(QalaException.Evaluation::class.java) { rec.advance() }
            run
        }
        assertTrue(recorded.distanceM > 100.0 && recorded.points.isNotEmpty())
        assertEquals(QalaCore.processRun(fixes).distanceM, RunRecorder().use { r -> fixes.forEach(r::pushFix); r.finish() }.distanceM, 1e-6)
        assertThrows(QalaException.InvalidInput::class.java) { RunRecorder(RunOpts(splitM = 0.5)) }
        assertThrows(SerializationException::class.java) { RunRecorder().use { it.pushFix(RunFix(Double.NaN, 47.6, -122.3, 4.0)) } }
    }

    @Test
    fun lsppToolsAndExerciseCatalogFfi() {
        val cat = QalaCore.exerciseCatalog()
        assertTrue(cat.exercises.size >= 200 && cat.equipmentNames.isNotEmpty())
        assertTrue(cat.exercises.any { it.id == "squat" && it.equipment.isNotEmpty() })
        fun title(id: String, on: String? = null) = cat.exercises.first { it.id == id }.title(on)
        assertEquals(
            listOf("Barbell Bench Press", "Dumbbell Bench Press", "Lat Pulldown", "Pull Up", "Machine Chest Press", "Trap Bar Deadlift", "Safety Squat Bar Squat", "Dumbbell Swing", "Jumping Jack"),
            listOf(title("benchPress"), title("benchPress", "dumbbell"), title("latPulldown"), title("pullUp"), title("chestPress", "leverageMachine"), title("trapBarDeadlift"), title("safetySquatBarSquat"), title("kettlebellSwing", "dumbbell"), title("jumpingJack", "bodyweight")),
        )
        val bench = cat.exercises.first { it.id == "benchPress" }
        assertEquals(bench.description, bench.describe("barbell"))
        assertTrue("dumbbell" in bench.describe("dumbbell"))

        val settings = JSONObject(qalaSettingsToLiftoscript("""{"v":1,"coreSettings":{"units":{"weight":"lb","distance":"mi"}}}""")).getJSONObject("result")
        val dr = JSONObject(dryRun(JSONObject().put("v", 1).put("programText", "# Week 1\n## Day 1\nSquat / 3x5 100lb / progress: lp(5lb)\n").put("name", "t").put("settings", settings).put("sessions", 2).toString())).getJSONObject("result")
        assertTrue(dr.getJSONArray("sessions").length() == 2 && dr.getString("finalText").contains("110lb"))
        assertThrows(QalaException.InvalidInput::class.java) { dryRun("{}") }

        val unres = JSONObject(unresolvedSets(JSONObject().put("v", 1).put("programText", "# Week 1\n## Day 1\nSplit Squat / 2x8 ?+\n").put("settings", settings).toString())).getJSONArray("result")
        assertEquals(2, unres.length())
        assertEquals("too-many-sets", JSONObject(lintPlanner("# Week 1\n## Day 1\nSquat / 31x5 100lb\n")).getJSONArray("result").getJSONObject(0).getString("code"))
        assertEquals("Squat / 3x5 100lb\n", JSONObject(formatPlanner("Squat/3x5   100lb")).getJSONObject("result").getString("text"))
    }

    @Test
    fun hlcFormattingParsingAndRustOperations() {
        val w = 1_790_000_000_000L
        val h = Hlc(w, 7, "node-a")
        assertEquals("1790000000000-00007-node-a", h.toString())
        assertEquals(h, Hlc.parse(h.toString()))
        assertEquals(Hlc(5, 0, "a-b-c"), Hlc.parse(Hlc(5, 0, "a-b-c").toString()))
        for (bad in listOf("", "1-2-3", "1790000000000-007-n", "1790000000000-00007-", "1790000000000-00007-n o")) assertNull(bad, Hlc.parse(bad))

        val ticked = QalaCore.hlcTick(Hlc.zero("node-a"), w)
        val remote = Hlc(w + 5_000, 2, "node-b")
        val recv = QalaCore.hlcReceive(ticked, remote, w, RecordWriter.MAX_DRIFT_MS)
        assertTrue(QalaCore.hlcCompare(recv, remote) > 0 && recv.nodeId == "node-a")
        assertThrows(QalaException.Evaluation::class.java) { QalaCore.hlcReceive(ticked, Hlc(w + RecordWriter.MAX_DRIFT_MS + 1, 0, "b"), w, RecordWriter.MAX_DRIFT_MS) }
        assertThrows(QalaException.Evaluation::class.java) { QalaCore.hlcTick(Hlc(w, 0, "has space"), w) }

        val older = ClockedField<JsonElement>(JsonPrimitive(1), Hlc(w, 0, "node-a"))
        val newer = ClockedField<JsonElement>(JsonPrimitive(2), Hlc(w, 1, "node-a"))
        assertEquals(newer, QalaCore.hlcMergeField(older, newer))
    }
}
