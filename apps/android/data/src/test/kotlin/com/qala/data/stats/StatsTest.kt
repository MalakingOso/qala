package com.qala.data.stats

import com.qala.data.core.DatedValue
import com.qala.data.core.EngineStateView
import com.qala.data.core.ExerciseMuscles
import com.qala.data.db.BodyWeightEntity
import com.qala.data.db.CheckInEntity
import com.qala.data.db.LiftEntryEntity
import com.qala.data.db.LiftEntryWithSets
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.LiftSetEntity
import com.qala.data.db.RunSessionEntity
import com.qala.data.engine.EngineInput
import com.qala.data.engine.EngineSnapshot
import com.qala.data.engine.lastTrained
import com.qala.data.engine.recentExerciseIds
import com.qala.data.model.WeightUnit
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stats aggregation (setsByMuscle, weeklyRunM, lifts, weights, readiness) and lastTrained/recentExerciseIds. */
class StatsTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(date: String, hour: Int = 9) = LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun set(i: Int, completed: Boolean = true, warmup: Boolean = false) =
        LiftSetEntity("s/$i", "e", i, 100.0, "lb", 5.0, null, null, completed, warmup, false, false)

    private fun session(date: String, vararg exs: Pair<String, List<LiftSetEntity>>, stub: Boolean = false) = LiftSessionWithEntries(
        LiftSessionEntity("id-$date-${exs.firstOrNull()?.first}", at(date), -300, 1, stub, null, null, null, null, false),
        exs.mapIndexed { idx, (ex, sets) -> LiftEntryWithSets(LiftEntryEntity("e/$idx", "id-$date", idx, ex), sets) },
    )

    @Test
    fun setsByMuscleAndLastTrainedIgnoreStubsWarmupsAndOutOfWindowSessions() {
        val muscles = mapOf("squat" to ExerciseMuscles(listOf("quads", "glutes")), "benchPress" to ExerciseMuscles(listOf("chest")), "mystery" to null)
        val sessions = listOf(
            session("2026-11-09", "squat" to listOf(set(0), set(1), set(2, warmup = true), set(3, completed = false))),
            session("2026-11-10", "benchPress" to listOf(set(0), set(1), set(2))),
            session("2026-11-06", "squat" to listOf(set(0))),
            session("2026-11-11", "squat" to listOf(set(0)), stub = true),
        )
        assertEquals(listOf("chest" to 3, "glutes" to 2, "quads" to 2), Stats.setsByMuscle(sessions, muscles, fromDate = "2026-11-09"))

        val today = "2026-10-09"
        val hist = listOf(
            session("2026-09-20", "benchPress" to emptyList()), // 19d back (outside 14d)
            session("2026-09-25", "squat" to emptyList()),      // 14d back (edge)
            session("2026-10-07", "squat" to emptyList(), stub = true),
            session("2026-10-08", "mystery" to emptyList()),
            session("2026-10-10", "benchPress" to emptyList()), // future
        )
        assertEquals(mapOf("quads" to "2026-09-25", "glutes" to "2026-09-25"), lastTrained(hist, today, muscles))
        assertEquals(listOf("squat", "mystery"), recentExerciseIds(hist, today))
    }

    @Test
    fun weeklyRunLiftsWeightsAndReadinessSeries() {
        fun run(date: String, m: Double, stub: Boolean = false) = RunSessionEntity("r-$date", at(date), -300, m, null, 0.0, stub, null, null, null, null, null, null, false)
        assertEquals(
            listOf("2026-10-26" to 0.0, "2026-11-02" to 4000.0, "2026-11-09" to 8000.0),
            Stats.weeklyRunM(listOf(run("2026-11-10", 5000.0), run("2026-11-12", 3000.0), run("2026-11-02", 4000.0), run("2026-11-11", 9999.0, stub = true)), today = "2026-11-13", weeks = 3),
        )

        val obs = (1..20).map { DatedValue("2026-10-%02d".format(it), 200.0 + it) }
        val snap = EngineSnapshot(stateView = EngineStateView(updated = "", mainLifts = listOf("squat", "benchPress", "deadlift"), e1rmObs = mapOf("squat" to obs, "deadlift" to emptyList(), "benchPress" to obs.take(3), "benchPress_dumbbell" to obs.take(2))))
        val lifts = Stats.lifts(snap, limit = 12)
        assertEquals(listOf("Barbell Squat", "Barbell Bench Press", "Dumbbell Bench Press"), lifts.map { it.name })
        assertEquals(12 to 220.0, lifts[0].points.size to lifts[0].points.last().value)

        val wInput = EngineInput(weights = listOf(BodyWeightEntity("b2", "2026-11-02", 80.0, false), BodyWeightEntity("b1", "2026-11-01", 81.0, false), BodyWeightEntity("b3", "2026-11-03", 70.0, true)))
        assertEquals(listOf("2026-11-01", "2026-11-02"), Stats.weights(wInput, WeightUnit.Lb).map { it.date })
        assertEquals(81.0 * 2.2046226218, Stats.weights(wInput, WeightUnit.Lb)[0].value, 1e-9)
        assertEquals(80.0, Stats.weights(wInput, WeightUnit.Kg)[1].value, 0.0)

        val now = ZonedDateTime.of(2026, 11, 13, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val series = Stats.readiness(EngineInput(checkIns = listOf(CheckInEntity("c1", at("2026-11-12", 7), -300, 8.0, "{}", null, false))), "2026-11-13", zone, now)
        assertEquals(7, series.size)
        assertTrue(series.all { it.value in 0.0..100.0 })
    }
}
