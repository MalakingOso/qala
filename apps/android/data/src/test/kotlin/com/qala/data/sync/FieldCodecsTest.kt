package com.qala.data.sync

import com.qala.data.db.AvailabilityEntity
import com.qala.data.db.BodyWeightEntity
import com.qala.data.db.CheckInEntity
import com.qala.data.db.DaySkipEntity
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.ProgramEntity
import com.qala.data.db.RunSessionEntity
import com.qala.data.db.SettingsEntity
import com.qala.data.model.LiftEntryRecord
import com.qala.data.model.LiftSetRecord
import com.qala.data.model.WeightUnit
import com.qala.data.program.VacationProgram
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FieldCodec round-trips for every entity type, Settings leaf merging, unknown fields, and null clearing. */
class FieldCodecsTest {
    private fun <E> roundTrips(codec: FieldCodec<E>, id: String, entity: E) {
        val fields = codec.toFields(entity)
        if (codec.fields.isNotEmpty()) assertEquals(codec.fields, fields.keys.toList())
        assertEquals(DELETED, fields.keys.last())
        var rebuilt = codec.blank(id)
        for ((field, value) in fields) rebuilt = codec.withField(rebuilt, field, value)
        assertEquals(entity, rebuilt)
        assertEquals(fields, codec.toFields(rebuilt))
    }

    @Test
    fun everyEntityCodecRoundTripsAndNamesItsFields() {
        roundTrips(CheckInCodec, "c1", CheckInEntity("c1", 1_790_000_000_000, -240, 7.5, """{"quads":2}""", "slept badly", false))
        roundTrips(CheckInCodec, "c2", CheckInEntity("c2", 5, 0, 4.0, "{}", null, true))
        roundTrips(BodyWeightCodec, "w1", BodyWeightEntity("w1", "2026-10-02", 81.35, false))
        roundTrips(DaySkipCodec, "skip-2026-10-04", DaySkipEntity("skip-2026-10-04", "2026-10-04", "injured", "calves", "tight", false))
        roundTrips(DaySkipCodec, "skip-2026-10-05", DaySkipEntity("skip-2026-10-05", "2026-10-05", "vacation", null, "cabin", false, vacationWorkout = true))
        roundTrips(AvailabilityCodec, "availability", AvailabilityEntity("availability", "vacation", "2026-10-05", "2026-10-12", null, "beach", false, vacationWorkout = true))
        roundTrips(ProgramCodec, "p1", ProgramEntity("p1", "gzclp.md", "# Week 1\n## Day 1\nSquat / 3x5\n", false))
        roundTrips(RunSessionCodec, "r1", RunSessionEntity("r1", 1_790_000_000_000, -240, 8046.7, 2580.0, 2711.5, false, 6.0, 45.2, 71.3, """[{"grade":0.012,"meters":4000.0}]""", 90.03, "ok", false))
        roundTrips(RunSessionCodec, "r2", RunSessionEntity("r2", 1_790_000_000_000, -240, 0.0, null, 0.0, true, null, null, null, null, null, null, false))

        val bundle = LiftSessionBundle(
            LiftSessionEntity("s1", 1_790_000_000_000, -240, 2, false, null, 74.5, 7.5, "heavy", false, warmupSec = 300, liftSec = 2400, restSec = 900),
            listOf(LiftEntryRecord("squat", listOf(LiftSetRecord(135.0, WeightUnit.Lb, 5.0, completed = true, warmup = true), LiftSetRecord(225.5, WeightUnit.Lb, 4.5, rpe = 8.5, targetRpe = 8.0, completed = true, restTakenSec = 95, restBaseSec = 120, restAdjustSec = 30, restPlannedSec = 150)))),
        )
        roundTrips(LiftSessionCodec, "s1", bundle)
        roundTrips(LiftSessionCodec, "s2", LiftSessionBundle(LiftSessionEntity("s2", 1_790_000_000_000, -240, 1, true, "warmup", null, null, null, false), emptyList()))
        roundTrips(LiftSessionCodec, "s3", LiftSessionBundle(LiftSessionEntity("s3", 1_790_000_000_000, -240, 2, false, null, 28.0, null, null, false, programId = VacationProgram.ID), emptyList()))

        for (type in RecordType.entries) {
            val known = knownFields(type)
            if (type == RecordType.SETTINGS) assertNull(known) else assertEquals(DELETED, known!!.last())
        }
    }

    @Test
    fun settingsLeavesUnknownFieldsAndNullClearing() {
        var row = SettingsCodec.blank("settings-training")
        row = SettingsCodec.withField(row, "unit", JsonPrimitive("kg"))
        row = SettingsCodec.withField(row, "trainingWeekdays", JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(3))))
        row = SettingsCodec.withField(row, "unit", JsonPrimitive("lb"))
        assertEquals(SettingsEntity("settings-training", """{"unit":"lb","trainingWeekdays":[1,3]}""", false), row)

        val c = CheckInEntity("c1", 1, 0, 5.0, "{}", null, false)
        assertEquals(c, CheckInCodec.withField(c, "futureField", JsonPrimitive(1)))
        assertTrue(CheckInCodec.isKnown("note") && !CheckInCodec.isKnown("futureField") && SettingsCodec.isKnown("anything"))

        val s = LiftSessionBundle(LiftSessionEntity("s", 1, 0, 3, false, "lift", 60.0, 7.0, "n", false), emptyList())
        val cleared = LiftSessionCodec.withField(LiftSessionCodec.withField(s, "notes", JsonNull), "programDayIndex", JsonNull)
        assertNull(cleared.session.notes)
        assertNull(cleared.session.programDayIndex)
    }
}
