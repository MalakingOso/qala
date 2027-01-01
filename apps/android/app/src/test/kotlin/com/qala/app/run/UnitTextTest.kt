package com.qala.app.run

import com.qala.data.model.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class UnitTextTest {
    @Test
    fun planSentencesFollowTheLiftersUnits() {
        val summary = "1.6 km warm-up · 6×800 m hard / 2 min easy · 1.6 km cool-down"
        assertEquals("1.0 mi warm-up · 6×800 m hard / 2 min easy · 1.0 mi cool-down", inUnits(summary, WeightUnit.Lb))
        assertEquals(summary, inUnits(summary, WeightUnit.Kg))
        assertEquals("60 g carbs/hr from 6 km.", inUnits("60 g carbs/hr from mile 4.", WeightUnit.Kg))
        assertEquals("328 ft", heightText(100.0, WeightUnit.Lb))
    }
}
