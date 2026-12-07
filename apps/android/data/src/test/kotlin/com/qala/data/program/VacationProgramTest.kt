package com.qala.data.program

import com.qala.data.core.QalaCore
import com.qala.data.core.dayName
import com.qala.data.core.exerciseMuscles
import com.qala.data.model.WeightUnit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the built-in 3-day Full Body A/B/C vacation bodyweight LS++ program evaluates cleanly with zero weights. */
class VacationProgramTest {
    private val engine = ProgramEngine()

    @Test
    fun evaluatesCleanlyWithThreeBodyweightDaysAndNoWeights() {
        val evaluated = engine.evaluate(VacationProgram.TEXT, VacationProgram.NAME, WeightUnit.Lb, JsonObject(emptyMap()))
        val errors = evaluated.program["errors"] as? JsonArray
        assertTrue("expected no LS++ errors, got: $errors", errors == null || errors.isEmpty())
        assertEquals(VacationProgram.DAY_COUNT, evaluated.dayCount)

        for (day in 1..VacationProgram.DAY_COUNT) {
            assertEquals(VacationProgram.dayName(day), QalaCore.dayName(evaluated.program, day))
            val used = engine.usedExercises(evaluated, day)
            assertTrue("day $day should have exercises", used.size >= 6)
            val muscles = QalaCore.exerciseMuscles(used.map { it.exerciseId })
            for (ex in used) {
                assertEquals("day $day ${ex.exerciseId} equipment", "bodyweight", ex.equipment)
                assertNotNull("day $day ${ex.exerciseId} should have muscle mapping", muscles[ex.exerciseId])
            }
            val plan = engine.liftPlan(evaluated, day, VacationProgram.NAME, WeightUnit.Lb)
            assertNotNull("day $day liftPlan", plan)
            for (ex in plan!!.exercises) {
                assertEquals("day $day ${ex.name} equipment", "bodyweight", ex.equipment)
                assertTrue("day $day ${ex.name} should have sets", ex.sets.isNotEmpty())
                for (set in ex.sets) {
                    assertNull("day $day ${ex.name} set should have null weight", set.weight)
                    assertTrue("day $day ${ex.name} reps > 0", set.reps > 0.0)
                }
            }
        }
    }
}
