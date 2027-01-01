package com.qala.data.program

import com.qala.data.core.QalaCore
import com.qala.data.core.finishDay
import com.qala.data.core.loadableFor
import com.qala.data.model.PlateSettings
import com.qala.data.model.WeightUnit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every built-in plan evaluated and stepped through the real Rust LS++ evaluator and finish-day scripts. */
class BuiltinsTest {
    private val engine = ProgramEngine()
    private val sampleEntered = mapOf(
        "squat_barbell" to 300.0,
        "benchPress_barbell" to 225.0,
        "overheadPress_barbell" to 135.0,
        "deadlift_barbell" to 365.0,
        "bentOverRow_barbell" to 185.0,
        "powerClean_barbell" to 185.0,
    )

    private fun startingData(plan: BuiltinPlan, unit: WeightUnit = WeightUnit.Lb): JsonObject {
        val weights = if (unit == WeightUnit.Lb) sampleEntered else sampleEntered.mapValues { Math.round(it.value / 2.2 / 2.5) * 2.5 }
        return StartingWeights.merge(plan, JsonObject(emptyMap()), weights, unit)!!
    }

    private fun finishDay(plan: BuiltinPlan, p: EvaluatedProgram, data: JsonObject, day: Int, unit: WeightUnit): EvaluatedProgram {
        val entries = engine.usedExercises(p, day).map { ex ->
            val entry = engine.entryFor(p, day, ex)
            val completedSets = entry.getValue("sets").jsonArray.map { set ->
                val s = set.jsonObject
                val planned = s.getValue("weight").jsonObject.getValue("value").jsonPrimitive.double
                val logged = QalaCore.loadableFor(planned, unit, entry["exercise"]?.jsonObject?.get("equipment")?.jsonPrimitive?.contentOrNull, PlateSettings())
                val weight = JsonObject(s.getValue("weight").jsonObject + ("value" to JsonPrimitive(logged)))
                JsonObject(s + mapOf("isCompleted" to JsonPrimitive(true), "completedReps" to s.getValue("reps"), "completedWeight" to weight))
            }
            JsonObject(entry + ("sets" to JsonArray(completedSets)))
        }
        val fd = QalaCore.finishDay(p.program, day, entries, p.settings)
        assertEquals("${plan.name} day $day finishDay errors", emptyList<String>(), fd.errors)
        return engine.evaluate(fd.plannerText, plan.programName, unit, JsonObject(data + fd.exerciseData))
    }

    @Test
    fun everyBuiltinPlanEvaluatesAndFinishesCleanlyInLbAndKg() {
        assertTrue(Builtins.all.size >= 8)
        assertEquals(Builtins.all.size, Builtins.all.map { it.id }.toSet().size)
        assertEquals(Builtins.all.size, Builtins.all.map { it.name }.toSet().size)
        assertEquals("GZCLP", Builtins.Gzclp.name)

        val mainLifts = listOf("squat", "benchPress", "deadlift", "overheadPress")
        for (plan in Builtins.all) {
            assertEquals(plan.daysPerWeek, plan.defaultWeekdays.size)
            assertTrue(plan.defaultWeekdays.all { it in 0..6 } && plan.defaultWeekdays == plan.defaultWeekdays.sorted())
            assertTrue(plan.startingLifts.isNotEmpty())
            assertEquals(plan, Builtins.byId(plan.id))

            for (unit in listOf(WeightUnit.Lb, WeightUnit.Kg)) {
                val data = startingData(plan, unit)
                val p = engine.evaluate(plan.text, plan.programName, unit, data)
                assertEquals("${plan.name} ($unit) errors", emptyList<Any>(), p.program.getValue("errors").jsonArray.toList())
                assertTrue(p.dayCount > 0 && p.dayCount % plan.daysPerWeek == 0)

                val allUsedIds = mutableSetOf<String>()
                for (day in 1..p.dayCount) {
                    val used = engine.usedExercises(p, day)
                    assertTrue(used.isNotEmpty())
                    allUsedIds += used.map { it.exerciseId }
                    assertNotNull(engine.liftHero(p, day, mainLifts, plan.programName))
                    assertNotNull(engine.dayOverview(p, day, mainLifts, unit))
                    val next = finishDay(plan, p, data, day, unit)
                    assertEquals("${plan.name} ($unit) day $day post-finish errors", emptyList<Any>(), next.program.getValue("errors").jsonArray.toList())
                }
                for (lift in plan.startingLifts) {
                    assertTrue("${plan.name} starting lift ${lift.key}", lift.key.substringBefore('_') in allUsedIds)
                }
            }
        }
    }

    @Test
    fun excitingLiftIsSixTwoADaysAndADeload() {
        val plan = Builtins.ExcitingLift
        assertTrue(plan.startsOptional)
        assertEquals(plan.startingLifts.size, plan.startingLifts.map { it.name }.toSet().size)
        assertNull(StartingWeights.merge(plan, JsonObject(emptyMap()), emptyMap(), WeightUnit.Lb))

        val data60 = StartingWeights.merge(plan, JsonObject(emptyMap()), plan.startingLifts.associate { it.key to 60.0 }, WeightUnit.Lb)!!
        val p = engine.evaluate(plan.text, plan.programName, WeightUnit.Lb, data60)
        assertEquals(72, p.dayCount)
        assertEquals((2..72 step 2).toSet(), p.afternoons)
        assertEquals(61..72, p.weekOf(61))
        fun day(d: Int, of: EvaluatedProgram = p) = engine.liftPlan(of, d, plan.programName, WeightUnit.Lb)!!
        assertEquals("Pull [A] A.M.", day(1).dayName)
        assertEquals("Legs [B] P.M. (deload)", day(72).dayName)

        // 105 working sets a week and three of pass-throughs; the deload halves each exercise, rounding up.
        fun sets(d: Int) = day(d).exercises.map { it.sets.size }
        assertEquals(108, (1..12).sumOf { sets(it).sum() })
        (1..12).forEach { assertEquals(sets(it).map { n -> (n + 1) / 2 }, sets(it + 60)) }
        val dbs = (1..12).flatMap { day(it).exercises }.filter { it.equipment == "dumbbell" }
        assertTrue(dbs.isNotEmpty() && dbs.all { kotlin.math.abs(it.sets.first().weight!! - 60.0) < 0.01 })

        // Week 1's progress reaches the deload, and finishing a deload day moves nothing.
        val moved = finishDay(plan, p, data60, 1, WeightUnit.Lb)
        assertTrue(day(61, moved).exercises.first { it.name == "Barbell Bent Over Row" }.sets.first().reps > day(61).exercises.first { it.name == "Barbell Bent Over Row" }.sets.first().reps)
        val rested = finishDay(plan, p, data60, 61, WeightUnit.Lb)
        assertEquals((1..12).map { d -> day(d).exercises.map { it.sets } }, (1..12).map { d -> day(d, rested).exercises.map { it.sets } })
    }

    @Test
    fun aLoadNeverJumpsPastWhatWasLifted() {
        val plan = Builtins.ExcitingLift
        val data = StartingWeights.merge(plan, JsonObject(emptyMap()), mapOf("squat_barbell" to 285.0), WeightUnit.Lb)!!
        val p = engine.evaluate(plan.text, plan.programName, WeightUnit.Lb, data)
        val day = (1..p.dayCount).first { d -> engine.usedExercises(p, d).any { it.exerciseId == "squat" } }
        fun squat(of: EvaluatedProgram, lifted: Double, on: Int = day) =
            engine.liftPlan(of, on, plan.programName, WeightUnit.Lb, { listOf(LastSet(lifted, WeightUnit.Lb, 8.0)) })!!.exercises.first { it.exerciseId == "squat" }
        fun load(of: EvaluatedProgram, lifted: Double, on: Int = day) = squat(of, lifted, on).sets.map { it.weight }.distinct().single()

        assertEquals(230.0, load(p, 230.0)!!, 0.01)
        // An earned step stays, and a heavier lift than asked is taken up.
        assertEquals(285.0, load(p, 275.0)!!, 0.01)
        assertEquals(295.0, load(p, 295.0)!!, 0.01)
        // A deload states no progression and still does not jump.
        assertEquals(230.0, load(p, 230.0, on = day + 60)!!, 0.01)

        // Every set of 230 at the top of the range: the next session asks 240.
        val held = squat(p, 230.0).entry
        val own = engine.entryFor(p, day, engine.usedExercises(p, day).first { it.exerciseId == "squat" })
        val done = withProgramWeights(completeEntry(held, held.getValue("sets").jsonArray.map { LoggedSet(230.0, 8.0) }), own)
        val fd = QalaCore.finishDay(p.program, day, listOf(done), p.settings)
        assertEquals(emptyList<String>(), fd.errors)
        val next = engine.evaluate(fd.plannerText, plan.programName, WeightUnit.Lb, JsonObject(data + fd.exerciseData))
        assertEquals(240.0, load(next, 230.0)!!, 0.01)
    }

    @Test
    fun theFourDayPlanHandsItsWeightsToTheSixDayOne() {
        val old = engine.evaluate(
            "# Week 1\n## Upper A\nBent Over Row, Barbell / 4x9 / 135lb / 90s / progress: dp(5lb, 8, 10)\n## Lower A\nLeg Press / 3x10 / 270lb / 60s\n",
            "old.md", WeightUnit.Lb, JsonObject(emptyMap()),
        )
        assertTrue(isFourDay("## Upper A"))
        val data = carryWeights(engine, old, JsonObject(emptyMap()))
        // The row carries its weight; the leg press left the plan.
        assertEquals(setOf("bentOverRow_barbell"), data.keys)
        val six = engine.evaluate(Builtins.ExcitingLift.text, Builtins.ExcitingLift.programName, WeightUnit.Lb, data)
        val row = engine.liftPlan(six, 1, "x", WeightUnit.Lb)!!.exercises.first { it.name == "Barbell Bent Over Row" }
        assertEquals(135.0, row.sets.first().weight!!, 0.01)
    }
}
