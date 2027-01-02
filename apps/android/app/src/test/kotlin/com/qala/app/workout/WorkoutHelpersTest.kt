package com.qala.app.workout

import com.qala.app.exercise.dumbbellsOf
import com.qala.app.formatWeight
import com.qala.app.plates.PlateMath
import com.qala.app.plates.plateChangeLine
import com.qala.app.plates.plateLine
import com.qala.app.plates.plateLoadsNote
import com.qala.data.model.BarKind
import com.qala.data.model.GymSettings
import com.qala.data.model.OwnedEquipment
import com.qala.data.model.PlateSettings
import com.qala.data.model.WarmupSettings
import com.qala.data.model.WeightUnit
import com.qala.data.program.ExerciseClass
import com.qala.data.program.LastSet
import com.qala.design.QalaGear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure Kotlin workout helpers: warmup settings mapping, plate UI lines, formatting, and HandOverCurve. */
class WorkoutHelpersTest {
    private val squat = WarmupExercise("squat", "Squat", ExerciseClass.Main, listOf("quads", "glutes"), 150.0, 3.0, 200.0)

    @Test
    fun dumbbellsShowTheWeightOnlyWhenTheRackHasIt() {
        assertEquals(
            listOf(QalaGear.Dumbbells_5, QalaGear.Dumbbells_150, QalaGear.Dumbbells_q25, QalaGear.Dumbbells_q140, QalaGear.Dumbbells_q45),
            listOf(5.0, 150.0, 22.5, 200.0).map { dumbbellsOf(it, WeightUnit.Lb) } + dumbbellsOf(20.0, WeightUnit.Kg),
        )
    }

    @Test
    fun warmupSettingsMappingAndFfiSmoke() {
        assertEquals(Equipment.Owner, OwnedEquipment().toEquipment())
        val hardCoded = planWarmup(WarmupInput(listOf(squat), WeightUnit.Lb, mapOf("quads" to 4), 8.0))
        assertEquals(hardCoded, planWarmup(warmupInput(listOf(squat), WeightUnit.Lb, mapOf("quads" to 4), 8.0, GymSettings())))
        assertEquals(20.0, emptyBar(BarKind.Straight, WeightUnit.Kg, PlateSettings(defaultBar = 35.0)), 0.0)
        // Each lift ramps up from its own bar.
        val bars = GymSettings(plates = PlateSettings(defaultBar = 35.0, ezBar = 20.0, trapBar = 60.0))
        val ramps = planWarmup(warmupInput(BarKind.entries.map { squat.copy(weight = 40.0, reference = 53.0, bar = it) }, WeightUnit.Lb, emptyMap(), null, bars)).ramps
        assertEquals(listOf(35.0, 20.0, 60.0), ramps.map { r -> r.steps.first { it.bar }.load })

        fun cardio(owned: OwnedEquipment) = planWarmup(warmupInput(listOf(squat), WeightUnit.Lb, emptyMap(), null, GymSettings(equipment = owned))).block(BlockKind.General)!!.items.single().let { it.title to it.gear }
        assertEquals("Bike, easy pace" to QalaGear.Bike, cardio(OwnedEquipment(bike = true, rower = true, treadmill = true)))
        assertEquals("Rower, easy pace" to QalaGear.Rower, cardio(OwnedEquipment(bike = false, rower = true, treadmill = true)))
        assertEquals("Treadmill, easy walk or jog" to QalaGear.Treadmill, cardio(OwnedEquipment(bike = false, treadmill = true)))
        assertEquals("Brisk walk, then bodyweight squats" to null, cardio(OwnedEquipment(bike = false)))

        val off = planWarmup(warmupInput(listOf(squat), WeightUnit.Lb, emptyMap(), null, GymSettings(warmup = WarmupSettings(enabled = false))))
        assertTrue(off.minutes == 0 && off.block(BlockKind.General) == null && off.ramps[0].steps.isNotEmpty())
        assertNull(planWarmup(warmupInput(listOf(squat), WeightUnit.Lb, emptyMap(), null, GymSettings(warmup = WarmupSettings(softTissue = false)))).block(BlockKind.SoftTissue))
    }

    @Test
    fun plateHintsUiLinesAndGating() {
        assertEquals(listOf(BarKind.Straight, BarKind.Ez, BarKind.Trap, null, null), listOf("barbell", "ezbar", "trapbar", "dumbbell", null).map { PlateMath.barOf(WeightUnit.Lb, it) })
        assertNull(PlateMath.barOf(WeightUnit.Kg, "barbell"))
        // The same total takes different plates on a lighter bar.
        assertEquals(listOf(10.0), PlateMath.hint(65.0)!!.perSide)
        assertEquals(20.0, PlateMath.hint(65.0, bar = BarKind.Ez)!!.perSide.sum(), 0.0)
        assertEquals(60.0, PlateMath.floor(50.0, PlateSettings(trapBar = 60.0), BarKind.Trap), 0.0)

        val h245 = PlateMath.hint(245.0)!!
        val h207 = PlateMath.hint(207.5)!!
        assertEquals("per side 45 · 45 · 10", plateLine(245.0, h245))
        assertEquals("per side 45 · 35 · loads 205", plateLine(207.5, h207))
        assertEquals("loads 205", plateLoadsNote(207.5, 205.0))
        assertNull(plateLoadsNote(205.0, 205.0))
        assertNull(plateLoadsNote(null, 205.0))
        assertEquals("Same as last set", plateChangeLine("no change"))
        assertEquals("Take off 5, add 25 each side.", plateChangeLine("take off 5, add 25 each side"))

        val rest = RestState(SetRef(0, 0), SetRef(0, 1), 0L, 180, emptyList(), perSide = listOf(45.0, 45.0, 10.0), plateInstruction = "take off 5, add 25 each side", plateTotal = 245.0)
        val next = RestNext("Squat", false, 2, 5, 245.0, WeightUnit.Lb, "3", sameWeight = false)
        assertEquals("Take off 5, add 25 each side.", restPlatesView(true, rest, next)!!.changeLine)
        assertEquals("Same as last set", restPlatesView(true, rest.copy(plateInstruction = null), next.copy(sameWeight = true))!!.changeLine)
        assertEquals("loads 205", restPlatesView(true, rest.copy(plateTotal = 205.0), next.copy(weight = 207.5))!!.loadsNote)
        assertNull(restPlatesView(false, rest, next))
        assertNotNull(PlateMath.change(h245.perSide, 255.0))
    }

    @Test
    fun workoutFormattingAndHandOverCurve() {
        assertEquals(listOf("150", "152.5", "0"), listOf(150.0, 152.5, 0.0).map(::formatWeight))
        assertEquals(listOf("3", "3+", "8-12", "12"), listOf(repsTarget(3.0, null, false), repsTarget(3.0, null, true), repsTarget(12.0, 8.0, false), repsTarget(12.0, 12.0, false)))
        assertEquals(listOf("0:00", "0:09", "3:45", "62:10", "0:00"), listOf(0, 9, 225, 3730, -4).map(::formatClock))
        assertEquals("+0:30" to "−0:15", formatSigned(30) to formatSigned(-15))
        assertEquals("145 lb: 3 3, 150 lb: 4", lastTimeLine(listOf(LastSet(145.0, WeightUnit.Lb, 3.0), LastSet(145.0, WeightUnit.Lb, 3.0), LastSet(150.0, WeightUnit.Lb, 4.0))))
        assertNull(lastTimeLine(emptyList()))

        assertEquals(0f, HandOverCurve.veil(0f), 1e-6f)
        assertEquals(1f, HandOverCurve.veil(HandOverCurve.Swap), 1e-6f)
        assertEquals(0f, HandOverCurve.veil(1f), 1e-6f)
        assertEquals(1f, HandOverCurve.content(0f), 1e-6f)
        assertEquals(0f, HandOverCurve.content(HandOverCurve.Swap), 1e-6f)
        assertEquals(1f, HandOverCurve.content(1f), 1e-6f)
        assertTrue((0..10).map { HandOverCurve.veil(it / 20f) }.zipWithNext().all { (a, b) -> b >= a })
        assertTrue((10..20).map { HandOverCurve.content(it / 20f) }.zipWithNext().all { (a, b) -> b >= a })
    }
}
