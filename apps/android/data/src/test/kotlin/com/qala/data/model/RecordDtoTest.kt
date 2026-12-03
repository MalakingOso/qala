package com.qala.data.model

import com.qala.data.IsoTime
import com.qala.data.QalaJson
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DTO serde quirks (tags, sparse decoding, enum wire spellings) and IsoTime offset/date math. */
class RecordDtoTest {
    @Test
    fun sessionAndEnumWireShapesAndSparseDecode() {
        val lift = LiftSessionRecord(
            "s1", "2026-10-02T17:30:00-04:00", 2,
            entries = listOf(LiftEntryRecord("squat", listOf(LiftSetRecord(102.5, WeightUnit.Kg, 1.0, rpe = 10.0, completed = true, tested1rm = true, jointPain = true)))),
        )
        val lj = QalaJson.encodeToJsonElement(SessionRecord.serializer(), lift).jsonObject
        assertEquals("lift", lj.getValue("kind").jsonPrimitive.content)
        val setJson = lj.getValue("entries").jsonArray[0].jsonObject.getValue("sets").jsonArray[0].jsonObject
        assertTrue("tested1rm" in setJson && "targetRpe" !in setJson)

        val rj = QalaJson.encodeToJsonElement(SessionRecord.serializer(), RunRecord("r1", "2026-10-03T07:05:00-04:00", 8046.7, elapsedSec = 2711.5)).jsonObject
        assertEquals(setOf("kind", "id", "startedAt", "distanceM", "elapsedSec", "stub"), rj.keys)

        val stub = QalaJson.decodeFromString(SessionRecord.serializer(), """{"kind":"lift","id":"s1","startedAt":"2026-10-02T17:30:00-04:00","programDayIndex":0,"stub":true,"futureField":{"a":1}}""") as LiftSessionRecord
        assertTrue(stub.stub && stub.entries.isEmpty())
        val sparseSet = QalaJson.decodeFromString(LiftSetRecord.serializer(), """{"weight":100,"unit":"kg","reps":5}""")
        assertFalse(sparseSet.completed || sparseSet.warmup || sparseSet.tested1rm || sparseSet.jointPain)
        assertNull(sparseSet.rpe)
        assertEquals(SettingsRecord(), QalaJson.decodeFromString(SettingsRecord.serializer(), "{}"))

        for (r in SkipReason.entries) assertEquals(r.wire(), QalaJson.encodeToJsonElement(SkipReason.serializer(), r).jsonPrimitive.content)
        assertEquals(SkipReason.Vacation, AvailabilityStatus.Vacation.skipReason)
        assertNull(AvailabilityStatus.Active.skipReason)
    }

    @Test
    fun isoTimeFormatsOffsetsAndComputesLocalCalendarKeys() {
        val ms = 1_790_976_600_000 // 2026-10-02T21:30:00Z
        assertEquals("2026-10-02T17:30:00-04:00", IsoTime.format(ms, -240))
        assertEquals("2026-10-02T21:30:00Z", IsoTime.format(ms, 0))
        assertEquals("2026-10-03T03:00:00+05:30", IsoTime.format(ms, 330))
        assertEquals("2026-10-02T17:30:00.123-04:00", IsoTime.format(ms + 123, -240))
        assertEquals("2026-10-02", IsoTime.localDateKey(ms, -240))
        assertEquals("2026-10-03", IsoTime.localDateKey(ms, 330))
        assertEquals("2026-10-03", IsoTime.addDays("2026-10-02", 1))
        assertEquals(4, IsoTime.weekdayIndex("2026-10-02"))
        assertEquals("2026-09-28", IsoTime.weekStart("2026-10-02"))
        assertEquals("2026-09-28", IsoTime.weekStart("2026-10-04"))
    }
}
