package com.qala.app.settings

import com.qala.data.core.PlatePairs
import com.qala.data.model.EquipmentItem
import com.qala.data.model.OwnedEquipment
import com.qala.data.model.PlateSettings
import com.qala.data.model.SettingsRecord
import com.qala.data.model.SkipReason
import com.qala.data.model.AppearanceSettings
import com.qala.data.model.GymSettings
import com.qala.data.model.RestSettings
import com.qala.data.model.RunningSettings
import com.qala.data.model.ThemeMode
import com.qala.data.model.TitleFont
import com.qala.data.model.WarmupSettings
import com.qala.data.model.WeightUnit
import com.qala.data.today.DayStatus
import com.qala.data.today.StatusSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SettingsModel (status lines, units, bars, plate pair steppers, 55lb row, equipment, warmup rows/minutes) and WeekdayModel. */
class SettingsModelTest {
    @Test
    fun statusLinesUnitsAndWeekdayToggles() {
        assertFalse(statusLine(null).set)
        assertEquals("Sick until Oct 9." to "plan shifts", statusLine(DayStatus(SkipReason.Sick, StatusSpan.Range("2026-10-01", "2026-10-09"), shifts = true)).let { it.text to it.hint })
        assertEquals("On a Break today." to "plan holds", statusLine(DayStatus(SkipReason.Break, StatusSpan.OneDay)).let { it.text to it.hint })
        assertEquals("Injured: Front delts until Oct 9." to "train around it", statusLine(DayStatus(SkipReason.Injured, StatusSpan.Range("2026-10-01", "2026-10-09"), "frontdelts", shifts = true)).let { it.text to it.hint })
        assertEquals("On Vacation until Oct 9." to "bodyweight · plan shifts", statusLine(DayStatus(SkipReason.Vacation, StatusSpan.Range("2026-10-01", "2026-10-09"), shifts = true, vacationWorkout = true)).let { it.text to it.hint })

        assertEquals("mi · min/mi" to "km · min/km", distanceAndPace(WeightUnit.Lb) to distanceAndPace(WeightUnit.Kg))
        assertNull(kilogramPlatesNote(WeightUnit.Lb))
        assertTrue(kilogramPlatesNote(WeightUnit.Kg)!!.contains("pounds"))

        val def = SettingsRecord.DefaultTrainingWeekdays
        assertEquals(listOf(0, 1, 2, 4, 5), toggleWeekday(def, 1))
        assertEquals(listOf(0, 2, 5), toggleWeekday(def, 4))
        assertEquals(listOf(5), toggleWeekday(listOf(5), 5)) // cannot turn off last day
        assertEquals("Keep at least one training day.", weekdayWarning(listOf(5)))
        assertNull(weekdayWarning(def))
        assertEquals(def, toggleWeekday(def, 7))
        assertEquals(listOf(0, 2), toggleWeekday(listOf(0, 0, 2, 4), 4))
    }

    @Test
    fun barAndPlateSteppersAnd55Row() {
        assertEquals(0 to 1, defaultBarIndex(45.0) to defaultBarIndex(35.0))
        assertNull(defaultBarIndex(40.0))
        assertEquals(27.5, BarStep.Ez.from(25.0, 1), 0.0)
        assertEquals(10.0, BarStep.Ez.from(10.0, -1), 0.0)
        assertEquals(45.0, BarStep.Ez.from(45.0, 1), 0.0)
        assertEquals(46.0, BarStep.Trap.from(45.0, 1), 0.0)
        assertFalse(BarStep.Ez.can(10.0, -1) || BarStep.Ez.can(45.0, 1))

        assertEquals(PlatePairs.Count(0.0), stepPairs(PlatePairs.Count(0.0), -1))
        assertEquals(PlatePairs.Enough, stepPairs(PlatePairs.Count(12.0), 1))
        assertEquals(PlatePairs.Count(12.0), stepPairs(PlatePairs.Enough, -1))
        assertEquals(PlatePairs.Count(12.0), PlateSettings().stepped(10.0, -1).pairsOf(10.0))
        assertTrue(plateRows(PlateSettings().with55(2.0)).none { it.weight == 55.0 })

        val off = PlateSettings()
        assertFalse(canStep55(off, 1))
        assertEquals(off, off.stepped55(1))
        val on = off.with55(1.0)
        assertFalse(canStep55(on, -1))
        assertEquals(2.0, pairs55(on.stepped55(1))!!, 0.0)
        assertFalse(canStep55(on.with55(12.0), 1))
    }

    @Test
    fun equipmentRowsAndWarmupSettingsSteppers() {
        assertEquals(EquipmentItem.entries.toSet(), EquipmentRows.map { it.item }.toSet())
        assertEquals(WarmupRows(true, false, true), warmupRows(WarmupSettings(), OwnedEquipment(percussion = false)))
        assertEquals(WarmupRows(true, false, true), warmupRows(WarmupSettings(softTissue = false), OwnedEquipment()))
        assertEquals(WarmupRows(false, false, false), warmupRows(WarmupSettings(enabled = false), OwnedEquipment()))

        assertEquals(listOf(20, 10, 5, 30, 15, 5, 30), listOf(stepWarmupMinutes(15, 1), stepWarmupMinutes(15, -1), stepWarmupMinutes(5, -1), stepWarmupMinutes(30, 1), stepWarmupMinutes(12, 1), stepWarmupMinutes(3, 1), stepWarmupMinutes(60, -1)))
        assertFalse(canStepWarmupMinutes(5, -1) || canStepWarmupMinutes(30, 1))
    }

    @Test
    fun hubCoversEverySectionOnceInThreeCategories() {
        assertEquals(listOf("Training", "Gym & gear", "Running & app"), SettingsHub.map { it.first.title })
        val flat = SettingsHub.flatMap { it.second }
        assertEquals(SettingsSection.entries.toSet(), flat.toSet())
        assertEquals(SettingsSection.entries.size, flat.size)
        assertEquals(
            listOf(SettingsSection.Status, SettingsSection.Days, SettingsSection.Warmup, SettingsSection.Rest),
            SettingsHub.first { it.first == SettingsCategory.Training }.second,
        )
        assertEquals(
            listOf(SettingsSection.Units, SettingsSection.Bars, SettingsSection.Plates, SettingsSection.Equipment),
            SettingsHub.first { it.first == SettingsCategory.Gym }.second,
        )
        assertEquals(
            listOf(SettingsSection.Running, SettingsSection.Appearance, SettingsSection.About),
            SettingsHub.first { it.first == SettingsCategory.RunningApp }.second,
        )
    }

    @Test
    fun hubSummariesReflectStoredValues() {
        val gym = GymSettings()
        val days = SettingsRecord.DefaultTrainingWeekdays
        assertEquals("Active · training as usual", sectionSummary(SettingsSection.Status, statusLine(null), days, WeightUnit.Lb, gym))
        assertEquals("Getting today ready", sectionSummary(SettingsSection.Status, null, days, WeightUnit.Lb, gym))
        assertEquals(weekdaySummary(days), sectionSummary(SettingsSection.Days, null, days, WeightUnit.Lb, gym))
        assertEquals("lb · mi · min/mi", sectionSummary(SettingsSection.Units, null, days, WeightUnit.Lb, gym))
        assertEquals("kg · km · min/km", sectionSummary(SettingsSection.Units, null, days, WeightUnit.Kg, gym))
        assertEquals("45 lb bar · EZ 25 lb · trap 45 lb", sectionSummary(SettingsSection.Bars, null, days, WeightUnit.Lb, gym))
        assertEquals("6 sizes", sectionSummary(SettingsSection.Plates, null, days, WeightUnit.Lb, gym))
        assertEquals("6 sizes · 55 lb on", sectionSummary(SettingsSection.Plates, null, days, WeightUnit.Lb, gym.copy(plates = PlateSettings().with55(1.0))))
        assertEquals("3 of 5 owned", sectionSummary(SettingsSection.Equipment, null, days, WeightUnit.Lb, gym))
        assertEquals("15 min · soft tissue", sectionSummary(SettingsSection.Warmup, null, days, WeightUnit.Lb, gym))
        assertEquals("Off", warmupSummary(WarmupSettings(enabled = false)))
        assertEquals("Automatic · Vibrate", sectionSummary(SettingsSection.Rest, null, days, WeightUnit.Lb, gym))
        assertEquals("By hand · Vibrate", restSummary(RestSettings(auto = false)))
        assertEquals("Every 0.5 mi · auto-pause on", sectionSummary(SettingsSection.Running, null, days, WeightUnit.Lb, gym))
        assertEquals("Cues off", runningSummary(RunningSettings(cues = false, autopause = false), WeightUnit.Lb))
        assertEquals("Light · Qala Test", sectionSummary(SettingsSection.Appearance, null, days, WeightUnit.Lb, gym))
        assertEquals("System · Faustina", appearanceSummary(AppearanceSettings(ThemeMode.System, TitleFont.Faustina)))
    }
}
