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
    fun excitingLiftSupersetsLabelsAndOptionalStartingWeights() {
        val plan = Builtins.ExcitingLift
        assertTrue(plan.startsOptional)
        assertEquals(plan.startingLifts.size, plan.startingLifts.map { it.name }.toSet().size)
        assertNull(StartingWeights.merge(plan, JsonObject(emptyMap()), emptyMap(), WeightUnit.Lb))

        val data60 = StartingWeights.merge(plan, JsonObject(emptyMap()), plan.startingLifts.associate { it.key to 60.0 }, WeightUnit.Lb)!!
        val p = engine.evaluate(plan.text, plan.programName, WeightUnit.Lb, data60)
        assertEquals(listOf("Upper A", "Lower A", "Upper B", "Lower B"), (1..4).map { engine.liftPlan(p, it, plan.programName, WeightUnit.Lb)!!.dayName })
        for (d in 1..4) {
            val ex = engine.liftPlan(p, d, plan.programName, WeightUnit.Lb)!!.exercises
            assertEquals(6, ex.size)
            assertEquals(listOf("A", "A"), ex.takeLast(2).map { it.superset })
            assertEquals(emptyList<String?>(), ex.dropLast(2).mapNotNull { it.superset })
            assertEquals(listOf(60, 60), ex.takeLast(2).map { it.sets.last().timerSec })
        }
        // Labels name exercises (e.g., Supinated Row), dumbbell starts above 40lb aren't capped, partial entry leaves defaults positive.
        assertEquals("Supinated Row", engine.liftPlan(p, 3, plan.programName, WeightUnit.Lb)!!.exercises[1].name)
        val dbs = (1..4).flatMap { engine.liftPlan(p, it, plan.programName, WeightUnit.Lb)!!.exercises }.filter { it.equipment == "dumbbell" }
        assertTrue(dbs.isNotEmpty() && dbs.all { kotlin.math.abs(it.sets.first().weight!! - 60.0) < 0.01 })

        val partial = StartingWeights.merge(plan, JsonObject(emptyMap()), mapOf("squat_barbell" to 200.0), WeightUnit.Lb)!!
        val lower = engine.liftPlan(engine.evaluate(plan.text, plan.programName, WeightUnit.Lb, partial), 2, plan.programName, WeightUnit.Lb)!!.exercises
        assertEquals(200.0, lower.first().sets.first().weight!!, 2.5)
        assertTrue(lower.drop(1).all { (it.sets.first().weight ?: 0.0) > 0.0 })
    }
}
