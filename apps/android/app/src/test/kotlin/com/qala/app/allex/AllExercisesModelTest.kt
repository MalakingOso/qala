package com.qala.app.allex

import com.qala.app.workout.WorkoutFixtures
import com.qala.data.model.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class AllExercisesModelTest {
    private val open = WorkoutFixtures.open()

    @Test
    fun detailLinesSummaryAndCurrentCardTracking() {
        assertEquals(listOf("5 × 3 @ 150 lb", "3 × 10 @ 100 lb", "3 × 15 @ 80 lb"), open.exercises.map { detailLine(it) })
        val bw = open.exercises[0].let { ex -> ex.copy(sets = List(3) { ex.sets[0].copy(targetWeight = null, weight = null, targetReps = 12.0) }) }
        assertEquals("3 × 12", detailLine(bw))
        assertEquals("no sets", detailLine(open.exercises[0].copy(sets = emptyList())))
        assertEquals("5 × 3+ @ 150 lb", detailLine(open.exercises[0].let { ex -> ex.copy(sets = ex.sets.map { it.copy(amrap = true) }) }))
        assertEquals("4 × 8 @ 60 kg", detailLine(WorkoutFixtures.open(WeightUnit.Kg).exercises[0].let { ex -> ex.copy(sets = List(4) { ex.sets[0].copy(targetReps = 8.0, targetWeight = 60.0) }) }))

        val onBench = open.log(1)!!.state.log(2)!!.state.show(1)
        val cards = allExCards(onBench)
        assertEquals(listOf(2, 0, 0), cards.map { it.doneCount })
        assertEquals(listOf(false, true, false), cards.map { it.current })
        assertEquals("Day 1 · 3 exercises · 2 of 11 sets", allExSummary(onBench))
        assertEquals("1, Squat, 5 × 3 @ 150 lb, 2 of 5 sets done", allExDescription(cards[0]))

        val one = open.copy(exercises = listOf(open.exercises[0].let { ex -> ex.copy(sets = ex.sets.take(1)) }))
        assertEquals("Day 1 · 1 exercise · 1 set", allExSummary(one))
    }
}
