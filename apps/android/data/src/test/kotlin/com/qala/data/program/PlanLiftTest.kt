package com.qala.data.program

import com.qala.data.core.QalaCore
import com.qala.data.core.exerciseCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanLiftTest {
    private val catalog = QalaCore.exerciseCatalog()
    private val bench = catalog.exercises.first { it.id == "benchPress" }
    private fun lift(equipment: String) = PlanLift(bench, equipment, catalog.equipmentNames)

    /** A finished day rewrites the plan with "Dumbbells", and "Rest of plan" has to still find the line. */
    @Test
    fun findsTheLinesAFinishedDayRewrote() {
        val text = "Bench Press, Dumbbells / 3x11 / 100% 120s\nheavy: Bench Press, Dumbbell / 3x5\nIncline Bench Press / 4x7"
        assertEquals(setOf("Bench Press, Dumbbells", "heavy: Bench Press, Dumbbell"), lift("dumbbell").writtenIn(text))
    }

    /** A barbell lift taking a dumbbell slot gets its warm-up back; other lines keep what they say. */
    @Test
    fun takesWarmupNoneOffTheSwappedLinesOnly() {
        val text = "Bench Press, Dumbbell / 3x11 / warmup: none / 120s\nCurl / 3x8 / warmup: none"
        assertEquals("Bench Press, Dumbbell / 3x11 / 120s\nCurl / 3x8 / warmup: none", withWarmups(text, setOf("Bench Press, Dumbbell")))
    }
}
