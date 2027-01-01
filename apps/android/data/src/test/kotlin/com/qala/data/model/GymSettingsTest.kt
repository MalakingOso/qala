package com.qala.data.model

import com.qala.data.QalaJson
import com.qala.data.core.DefaultLbPlates
import com.qala.data.core.PlateEntry
import com.qala.data.core.PlatePairs
import com.qala.data.repo.SettingsGroups
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GymSettings defaults, leaf parsing/clamping/resilience, 55lb row toggling, and equipment flags. */
class GymSettingsTest {
    private fun read(vararg groups: Pair<String, JsonObject>) = GymSettings.from(mapOf(*groups))

    @Test
    fun defaultsAndAllGroupLeavesDecode() {
        val empty = read()
        assertEquals(GymSettings(), empty)
        assertFalse(empty.plates.uses55)
        assertEquals(AppearanceSettings(ThemeMode.Light, TitleFont.QalaTest), empty.appearance)

        val inv = listOf(PlateEntry(55.0, PlatePairs.Count(1.0), "red"), PlateEntry(45.0, PlatePairs.Enough, "blue"))
        val g = read(
            SettingsGroups.PLATES to buildJsonObject {
                put("defaultBar", 35.0); put("ezBar", 18.0); put("trapBar", 58.0)
                put("plates", QalaJson.encodeToJsonElement(ListSerializer(PlateEntry.serializer()), inv))
            },
            SettingsGroups.EQUIPMENT to buildJsonObject { put("foamRoller", false); put("rower", true) },
            SettingsGroups.WARMUP to buildJsonObject { put("enabled", false); put("minutes", 10) },
            SettingsGroups.REST to buildJsonObject { put("auto", false); put("alert", "both") },
            SettingsGroups.APPEARANCE to buildJsonObject { put("theme", "system"); put("titleFont", "faustina") },
        )
        assertEquals(listOf(35.0, 18.0, 58.0), BarKind.entries.map(g.plates::weightOf))
        assertTrue(g.plates.uses55 && g.plates.plates == inv)
        assertTrue(!g.equipment.foamRoller && g.equipment.rower && g.equipment.bike)
        assertEquals(WarmupSettings(enabled = false, minutes = 10), g.warmup)
        assertEquals(RestSettings(auto = false, showPlates = true, alert = RestAlert.Both), g.rest)
        assertEquals(AppearanceSettings(ThemeMode.System, TitleFont.Faustina), g.appearance)
    }

    @Test
    fun badTypesUnknownEnumsAndOutOfRangeValuesFallBackCleanly() {
        val g = read(
            SettingsGroups.PLATES to buildJsonObject { put("defaultBar", "heavy"); put("ezBar", 400.0); put("plates", JsonPrimitive(7)) },
            SettingsGroups.WARMUP to buildJsonObject { put("enabled", "yes"); put("minutes", 600) },
            SettingsGroups.APPEARANCE to buildJsonObject { put("theme", "sepia") },
        )
        assertEquals(45.0, g.plates.defaultBar, 0.0)
        assertEquals(25.0, g.plates.ezBar, 0.0)
        assertEquals(DefaultLbPlates, g.plates.plates)
        assertTrue(g.warmup.enabled)
        assertEquals(60, g.warmup.minutes)
        assertEquals(ThemeMode.Light, g.appearance.theme)
    }

    @Test
    fun plate55RowPairCountsAndEquipmentFlags() {
        val on = PlateSettings().with55(1.0)
        assertTrue(on.uses55 && on.plates.first().weight == 55.0 && on.plates.first().color == "red")
        assertEquals(DefaultLbPlates, on.plates.drop(1))
        val custom = PlateSettings(plates = listOf(PlateEntry(55.0, PlatePairs.Count(1.0), "black")) + DefaultLbPlates).with55(3.0)
        assertEquals(1, custom.plates.count { it.weight == 55.0 })
        assertEquals("black", custom.plates.first().color)
        assertEquals(DefaultLbPlates, on.with55(null).plates)
        assertNull(on.with55(null).pairsOf(55.0))

        val zero10 = PlateSettings().withPairs(10.0, PlatePairs.Count(0.0))
        assertEquals(PlatePairs.Count(0.0), zero10.pairsOf(10.0))
        assertEquals(zero10, zero10.withPairs(99.0, PlatePairs.Count(4.0)))

        for (item in EquipmentItem.entries) {
            val flipped = OwnedEquipment().with(item, !OwnedEquipment().owns(item))
            assertEquals(!OwnedEquipment().owns(item), flipped.owns(item))
            for (other in EquipmentItem.entries - item) assertEquals(OwnedEquipment().owns(other), flipped.owns(other))
        }
    }
}
