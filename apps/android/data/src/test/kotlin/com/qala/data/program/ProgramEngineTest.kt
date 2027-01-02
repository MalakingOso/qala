package com.qala.data.program

import com.qala.data.core.QalaCore
import com.qala.data.core.ScriptReadings
import com.qala.data.core.dayName
import com.qala.data.model.PlateSettings
import com.qala.data.model.SettingsRecord
import com.qala.data.model.WeightUnit
import com.qala.data.seed.GzclpProgram
import com.qala.data.seed.SeedOneRepMax
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kotlin ProgramEngine & LiftPlan wrappers over the host LS++ library: caching, hero/overview, 1RM, completion, and session conversion. */
class ProgramEngineTest {
    private val engine = ProgramEngine()
    private val gzclp = engine.evaluate(GzclpProgram.TEXT, GzclpProgram.NAME, WeightUnit.Lb, SeedOneRepMax.ExerciseData)

    @Test
    fun evaluationIsCachedDeterministicAndExposesDayExercises() {
        assertSame(gzclp, engine.evaluate(GzclpProgram.TEXT, GzclpProgram.NAME, WeightUnit.Lb, SeedOneRepMax.ExerciseData))
        assertEquals(gzclp.program, ProgramEngine().evaluate(GzclpProgram.TEXT, GzclpProgram.NAME, WeightUnit.Lb, SeedOneRepMax.ExerciseData).program)
        assertEquals(4, gzclp.dayCount)
        assertEquals(listOf("squat", "benchPress", "latPulldown"), engine.usedExercises(gzclp, 1).map { it.exerciseId })
        assertEquals(listOf(5.0, 3.0, 3.0), engine.planned(gzclp, 1).map { it.sets })
        assertEquals(emptyList<DayExercise>(), engine.usedExercises(gzclp, 99))
        assertEquals("Day 4", QalaCore.dayName(gzclp.program, 4))
        assertNull(QalaCore.dayName(gzclp.program, 99))
    }

    @Test
    fun liftHeroAndDayOverviewSelectMainLiftAndRespectPlateRounding() {
        val hero = engine.liftHero(gzclp, 1, SettingsRecord.DefaultMainLifts, "gzclp.md")!!
        assertEquals(TopSet(150.0, WeightUnit.Lb, 3.0, amrap = true, sets = 5), hero.topSet)
        assertEquals("barbell", hero.equipment)
        assertEquals(11, hero.setCount)
        assertEquals("benchPress", engine.liftHero(gzclp, 1, listOf("benchPress"), "gzclp.md")!!.exerciseId)
        assertEquals("benchPress", engine.liftHero(gzclp, 3, emptyList(), "gzclp.md")!!.exerciseId)
        assertNull(engine.liftHero(gzclp, 99, SettingsRecord.DefaultMainLifts, "gzclp.md"))

        val day = engine.dayOverview(gzclp, 1, SettingsRecord.DefaultMainLifts, WeightUnit.Lb)!!
        assertEquals(listOf(5, 3, 3), day.exercises.map { it.sets.size })
        assertTrue(day.exercises.first().warmups.isNotEmpty())
        assertTrue(engine.dayOverview(gzclp, 2, SettingsRecord.DefaultMainLifts, WeightUnit.Lb, withSets = false)!!.exercises.all { it.sets.isEmpty() })
        assertNull(engine.dayOverview(gzclp, 99, SettingsRecord.DefaultMainLifts, WeightUnit.Lb))

        val setup = PlateSettings()
        fun heroW(unit: WeightUnit, eq: String) = LiftHero("p", "Day 1", "squat", "Squat", TopSet(207.5, unit, 5.0, false, 3), 1, 3, eq)
        assertEquals(205.0, heroW(WeightUnit.Lb, "barbell").roundedTo(setup).topSet.weight!!, 0.0)
        assertEquals(207.5, heroW(WeightUnit.Lb, "dumbbell").roundedTo(setup).topSet.weight!!, 0.0)
        assertEquals(207.5, heroW(WeightUnit.Kg, "barbell").roundedTo(setup).topSet.weight!!, 0.0)
    }

    @Test
    fun oneRepMaxAndCompleteEntry() {
        val day = engine.liftPlan(gzclp, 1, "gzclp.md", WeightUnit.Lb)!!
        val squat = day.exercises.first()
        assertEquals("squat_barbell", squat.oneRepMaxKey)
        assertEquals(200.0, oneRepMax(SeedOneRepMax.ExerciseData, squat, WeightUnit.Lb)!!, 0.0)
        assertEquals(90.7, oneRepMax(SeedOneRepMax.ExerciseData, squat, WeightUnit.Kg)!!, 0.1)
        assertNull(oneRepMax(SeedOneRepMax.ExerciseData, day.exercises.last(), WeightUnit.Lb))

        val done = completeEntry(squat.entry, listOf(LoggedSet(150.0, 3.0, rpe = 8.5), null, LoggedSet(155.0, 2.0)), WeightUnit.Lb)
        val sets = done.getValue("sets").jsonArray.map { it.jsonObject }
        assertTrue(sets[0].getValue("isCompleted").jsonPrimitive.boolean)
        assertEquals(8.5, sets[0].getValue("completedRpe").jsonPrimitive.content.toDouble(), 0.0)
        assertNull(sets[1]["completedReps"])
        assertNotEquals(JsonPrimitive(true), sets[1]["isCompleted"])
        assertEquals(155L, sets[2].getValue("completedWeight").jsonObject.getValue("value").jsonPrimitive.content.toLong())
    }

    @Test
    fun afterSetFinishDayAndToNewLiftSession() {
        val day = engine.liftPlan(gzclp, 1, "gzclp.md", WeightUnit.Lb)!!
        val squat = day.exercises[0]
        val bench = day.exercises[1]

        // Thin smoke through afterSet and finishDay.
        val after = engine.afterSet(gzclp, 1, squat.key, completeEntry(squat.entry, listOf(LoggedSet(150.0, 3.0))), 0)
        assertEquals(squat.sets, plannedSets(after))
        val fd = engine.finishDay(gzclp, 1, day.exercises.map { ex -> completeEntry(ex.entry, ex.sets.map { LoggedSet(it.weight, if (it.amrap) it.reps + 1 else it.reps) }) })
        assertEquals(emptyList<String>(), fd.errors)
        assertEquals(2, fd.nextDay)
        assertNotEquals(GzclpProgram.TEXT, fd.plannerText)

        // Session conversion drops unlogged exercises and sets.
        val lifted = LiftedSession(
            "s-1", "p-1", 1, 1_000_000, 1_000_000 + 47 * 60_000L + 20_000,
            listOf(
                LiftedExercise(squat.exerciseId, squat.key, squat.entry, squat.sets, listOf(LoggedSet(150.0, 3.0, rpe = 8.0), LoggedSet(150.0, 3.0), null, null, null)),
                LiftedExercise(bench.exerciseId, bench.key, bench.entry, bench.sets, bench.sets.map { null }),
            ),
        )
        val saved = lifted.toNewLiftSession(WeightUnit.Lb)
        assertEquals(47.0, saved.minutes!!, 0.0)
        assertEquals(listOf("squat"), saved.entries.map { it.exerciseId })
        assertEquals(2, saved.entries.single().sets.size)
        assertEquals(8.0, saved.entries.single().sets[0].rpe!!, 0.0)
        assertNull(saved.entries.single().sets[1].rpe)
    }

    @Test
    fun finishDayScriptsReadTheCheckIn() {
        val text = "# Week 1\n## Day 1\nSquat / 3x5 100lb / progress: custom() {~\n  weights = prs * 15lb\n~}"
        val p = engine.evaluate(text, "Check-in", WeightUnit.Lb, JsonObject(emptyMap()))
        val squat = engine.liftPlan(p, 1, "check-in.md", WeightUnit.Lb)!!.exercises.single()
        val entry = completeEntry(squat.entry, squat.sets.map { LoggedSet(it.weight, it.reps) })
        val id = entry.getValue("programExerciseId").jsonPrimitive.content
        // Without a check-in the script reads 10.
        assertTrue("150lb" in engine.finishDay(p, 1, listOf(entry)).plannerText)
        assertTrue("45lb" in engine.finishDay(p, 1, listOf(entry), mapOf(id to ScriptReadings(prs = 3.0))).plannerText)
    }
}
