package com.qala.app.workout

import com.qala.data.model.BarKind
import com.qala.data.model.BarLoad
import com.qala.data.program.e1rmOf
import com.qala.app.workout.WorkoutFixtures.entry
import com.qala.app.workout.WorkoutFixtures.sets
import com.qala.data.core.ExerciseMuscles
import com.qala.data.model.WeightUnit
import com.qala.data.program.ExerciseClass
import com.qala.data.program.PlannedSet
import com.qala.data.program.plannedSets
import com.qala.data.program.toNewLiftSession
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** WorkoutState state machine: editing, logging, navigation, update-script rewrites, rest, supersets, added exercises, inline warmup ramps, backdating, and draft serialization. */
class WorkoutModelTest {
    private val open = WorkoutFixtures.open()

    private fun planned(w: List<Double>, reps: Double = 3.0) = w.map { PlannedSet(it, WeightUnit.Lb, reps, null, false, null, null) }

    @Test
    fun openSteppingWeightRepsRpeAndSelectedSetIsolation() {
        assertEquals(listOf("Squat", "Bench Press", "Lat Pulldown"), open.exercises.map { it.name })
        assertEquals(11, open.totalSets)
        assertEquals("145 lb: 3 3, 150 lb: 4", open.exercises[0].lastTime)
        assertNull(open.exercises[1].lastTime)

        assertEquals(155.0, open.stepWeight(1).exercise.sets[0].weight!!, 0.0)
        assertEquals(152.5, WorkoutFixtures.open(WeightUnit.Kg).stepWeight(1).exercise.sets[0].weight!!, 0.0)
        assertEquals(227.3, open.setWeight(227.26).exercise.sets[0].weight!!, 0.0)
        assertEquals(0.0, open.setWeight(-5.0).exercise.sets[0].weight!!, 0.0)
        assertEquals(MaxWeight, open.setWeight(99999.0).exercise.sets[0].weight!!, 0.0)
        assertEquals(150.0, open.setWeight(Double.NaN).exercise.sets[0].weight!!, 0.0)
        assertEquals(1.0, (1..10).fold(open) { s, _ -> s.stepReps(-1) }.exercise.sets[0].reps, 0.0)

        val picked = open.pickRpe(8.5)
        assertEquals(8.5, picked.exercise.sets[0].rpe!!, 0.0)
        assertNull(picked.pickRpe(8.5).exercise.sets[0].rpe)

        val s = open.pickSet(2).stepWeight(1).stepReps(1).toggleJointPain()
        assertTrue(s.exercise.sets[2].weight == 155.0 && s.exercise.sets[2].reps == 4.0 && s.exercise.sets[2].jointPain)
        assertTrue(s.exercise.sets[1].weight == 150.0 && !s.exercise.sets[1].jointPain)
    }

    @Test
    fun loggingProgressionOutOfOrderEditsAndNavigation() {
        val first = open.stepReps(1).pickRpe(9.0).log(5_000)!!
        assertTrue(first.first && first.ref == SetRef(0, 0) && first.next == SetRef(0, 1))
        assertEquals(1, first.state.exercise.selected)

        // Editing an already-done set preserves original loggedAtMs and does not trigger rest.
        val edited = first.state.pickSet(0).stepWeight(1).log(9_000)!!
        assertFalse(edited.first)
        assertEquals(SetRef(0, 1), edited.next)
        assertEquals(5_000L, edited.state.exercise.sets[0].loggedAtMs)

        // Skipping ahead returns to earlier open sets before leaving exercise.
        val skipped = open.pickSet(2).log(1)!!.state.log(2)!!.state.log(3)!!
        assertEquals(SetRef(0, 0), skipped.next)

        // Finishing all 11 sets sets allDone and next=null.
        var s = open; var last: Logged? = null
        repeat(11) { last = s.log(it.toLong()); s = last!!.state }
        assertTrue(s.allDone && last!!.next == null)

        // Prev/next/show clamping.
        assertNull(open.prevName)
        assertEquals("Bench Press", open.nextName)
        assertEquals(2, open.show(9).current)
        assertEquals(2, open.show(1, set = 99).exercise.selected)
        assertNull(open.copy(exercises = open.exercises.map { it.copy(sets = emptyList()) }).log(1))
    }

    @Test
    fun restAccountingSettleModesAndSummary() {
        val rested = open.log(1_000L)!!.state.startRest(SetRef(0, 0), SetRef(0, 1), 1_000L)
        val plan = rested.rest!!
        assertEquals(180, plan.seconds)
        assertEquals(210, rested.addRest(30).rest!!.seconds)
        val ended = rested.endRest(1_000L + 95_000)
        assertEquals(listOf(95, plan.base, plan.adjust, plan.seconds), ended.exercises[0].sets[0].let { listOf(it.restTakenSec, it.restBaseSec, it.restAdjustSec, it.restPlannedSec) })

        // Logging next set settles running/overrun rest minus setSeconds, clamped >= 0.
        val reps = open.exercises[0].sets[1].reps
        assertEquals(40 - setSeconds(reps), rested.log(1_000L + 40_000)!!.state.exercises[0].sets[0].restTakenSec)
        assertEquals(0, rested.log(1_000L + 5_000)!!.state.exercises[0].sets[0].restTakenSec)

        // settle autoRest on vs off, saved, finish.
        assertEquals(AfterLog.Rest, open.log(10_000)!!.settle(10_000, autoRest = true).after)
        assertEquals(AfterLog.Next, open.log(10_000)!!.settle(10_000, autoRest = false).after)
        assertEquals(AfterLog.Saved, open.log(1)!!.state.pickSet(0).log(2)!!.settle(2, autoRest = true).after)
        var ten = open; repeat(10) { ten = ten.log(1)!!.state }
        assertEquals(AfterLog.Finish, ten.log(1)!!.settle(1, autoRest = true).after)

        // Summary time split, muscle counts, Epley e1RM.
        val t0 = open.startedAtMs
        val two = open.log(t0)!!.state.startRest(SetRef(0, 0), SetRef(0, 1), t0).endRest(t0 + 60_000L).log(t0 + 70_000L)!!.state.copy(warmupSec = 420)
        val summary = two.summary(t0 + 600_000L, muscles = mapOf("squat" to ExerciseMuscles(listOf("quads", "glutes"))))
        assertEquals(listOf(600, 60, 540, 420), listOf(summary.elapsedSec, summary.restSec, summary.liftSec, summary.warmupSec))
        assertEquals(listOf("glutes" to 2, "quads" to 2), summary.setsByMuscle)
        assertEquals(110.0, e1rmOf(100.0, 3.0)!!, 1e-9)
        assertNull(e1rmOf(100.0, 13.0))
    }

    @Test
    fun updateScriptsRoundedPrescriptionsAndPlateWeights() {
        val rounded = WorkoutState.open(WorkoutFixtures.day(), "s", 0L, prescribed = { ex -> ex.sets.map { it.copy(weight = it.weight?.minus(2.5)) } })
        assertEquals(147.5, rounded.exercises[0].sets[0].targetWeight!!, 0.0)
        assertEquals(rounded.exercises[0].sets.map { it.targetWeight }, plannedSets(rounded.exercises[0].scriptEntry(), WeightUnit.Lb).map { it.weight })

        // Script rewrites target, preserves user edits on untouched sets, can grow, never drops logged sets.
        val edited = open.pickSet(1).stepWeight(1)
        val rewritten = edited.withUpdatedEntry(0, entry(planned(listOf(150.0, 140.0, 150.0, 150.0, 105.0))))
        assertEquals(140.0, rewritten.exercises[0].sets[1].weight!!, 0.0)
        assertEquals(4, open.withUpdatedEntry(1, entry(planned(listOf(100.0, 100.0, 100.0, 100.0), 10.0))).exercises[1].sets.size)
        val shrunk = open.pickSet(4).log(1)!!.state.withUpdatedEntry(0, entry(planned(listOf(150.0, 150.0, 150.0))))
        assertTrue(shrunk.exercises[0].sets.size == 4 && shrunk.exercises[0].sets.last().done)

        // Plates only for lifts on a bar in lb; rest plate attachment ignores stale refs.
        assertEquals(listOf(BarLoad(BarKind.Straight, 150.0), BarLoad(BarKind.Straight, 100.0)), open.plateLoads(reach = 0))
        assertEquals(emptyList<BarLoad>(), WorkoutFixtures.open(WeightUnit.Kg).plateLoads(reach = 0))
        val logged = open.log(1)!!
        val withPlates = logged.state.startRest(logged.ref, logged.next, 1).withRestPlates(logged.ref, listOf(45.0, 35.0), "add 10", total = 205.0)
        assertEquals(205.0, withPlates.rest?.plateTotal)
        assertEquals(withPlates, withPlates.withRestPlates(SetRef(1, 1), listOf(45.0), null))
    }

    @Test
    fun supersetsAddedExercisesBackdatingAndLiftedExport() {
        var s = WorkoutState.open(WorkoutFixtures.supersetDay(curlSets = 3), "s", 0).show(1)
        val order = mutableListOf<SetRef>()
        val afters = mutableListOf<AfterLog>()
        repeat(6) { i ->
            val l = s.log(i.toLong())!!
            order += l.ref
            val settled = l.settle(i.toLong(), autoRest = true)
            afters += settled.after
            s = settled.state
        }
        assertEquals(listOf(SetRef(1, 0), SetRef(2, 0), SetRef(1, 1), SetRef(2, 1), SetRef(1, 2), SetRef(2, 2)), order)
        assertEquals(listOf(AfterLog.Next, AfterLog.Rest, AfterLog.Next, AfterLog.Rest, AfterLog.Next, AfterLog.Rest), afters)
        assertEquals(3, s.current)

        val curlRest = WorkoutState.open(WorkoutFixtures.supersetDay(), "s", 0).show(1).log(1)!!.state.log(2)!!.settle(2, autoRest = true).state
        assertEquals(60, curlRest.rest!!.seconds)
        assertEquals(1 to 3, curlRest.restLogged()!!.round)

        // Added exercises get unique keys, marked added=true, saved to repo but excluded from scripts.
        val added = open.addExercise("bicepCurl", "Bicep Curl", "dumbbell", WeightUnit.Lb, ExerciseClass.Isolation, 20.0, 3, 10)
            .addExercise("bicepCurl", "Bicep Curl", "dumbbell", WeightUnit.Lb, ExerciseClass.Isolation, 20.0, 2, 12)
        assertEquals(listOf("added-bicepCurl-1", "added-bicepCurl-2"), added.exercises.drop(3).map { it.key })
        val lifted = added.log(5)!!.state.toLifted(9)
        assertEquals(listOf(false, false, false, true, true), lifted.exercises.map { it.added })
        assertEquals(1, lifted.toNewLiftSession(WeightUnit.Lb).entries.size)

        // Backdated workout saves with no timing.
        val noon = 1_700_000_000_000L
        val backdated = open.copy(picked = true, backdatedMs = noon).log(9)!!.state.toLifted(noon + 99_000_000L)
        assertTrue(backdated.startedAtMs == noon && backdated.finishedAtMs == noon && backdated.liftSec == null)
        assertEquals(0.0, backdated.toNewLiftSession(WeightUnit.Lb).minutes!!, 0.0)

        // CompletedEntry marks done sets only.
        val ce = (open.log(1)!!.state.exercises[0].completedEntry()["sets"] as JsonArray).map { it as JsonObject }
        assertTrue(ce[0]["completedReps"] != null && ce[1]["completedReps"] == null)
    }

    @Test
    fun inlineWarmupRampsAndDraftJsonRoundTrip() {
        val warm = WorkoutState.open(
            WorkoutFixtures.day(WeightUnit.Lb), "s", 1_000_000L,
            ramps = { listOf(RampSetState(45.0, 5, 60, bar = true), RampSetState(95.0, 3, 60), RampSetState(135.0, 1, 90)) },
        )
        assertEquals(0, warm.exercise.rampOpen)
        val picked = warm.pickRamp(2)
        assertEquals(140.0, picked.stepRamp(1).exercise.ramps[2].load, 0.0)
        assertEquals(45.0, warm.stepRamp(1).exercise.ramps[0].load, 0.0) // bar unchanged
        assertEquals(0, picked.tickRamp(0, 2, 2_000_000L).exercise.rampOpen)

        val one = warm.tickRamp(0, 0, 2_000_000L)
        assertEquals(1, one.exercise.rampOpen)
        assertEquals(0, one.rest?.ramp)
        val finished = one.finishRamp(0, 2_010_000L)
        assertTrue(finished.exercise.ramps.all { it.done } && finished.exercise.rampOpen == null && finished.rest == null)
        assertNull(warm.pickSet(1).exercise.rampOpen)

        // Full JSON round-trip + backward-compat / damaged draft handling.
        val draft = open.pickRpe(8.5).log(7)!!.let { it.state.startRest(it.ref, it.next, 7) }.copy(picked = true, backdatedMs = 1_700_000_000_000L).show(1, 1)
        assertEquals(draft, WorkoutState.fromJson(draft.toJson()))
        val noEquip = open.toJson().replace(Regex(",\"equipment\":\"[a-z]*\""), "")
        assertTrue(WorkoutState.fromJson(noEquip)!!.exercises.all { it.bar == null })
        assertNull(WorkoutState.fromJson(""))
        assertNull(WorkoutState.fromJson("{bad"))
        assertNull(WorkoutState.fromJson(open.copy(exercises = emptyList()).toJson()))
    }
}
