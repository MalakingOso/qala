package com.qala.app.plates

import com.qala.data.core.DefaultLbPlates
import com.qala.data.core.PlateEntry
import com.qala.data.core.PlateLoad
import com.qala.data.core.PlatePairs
import com.qala.data.model.PlateSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PlatesModel UI helpers: stepping, formatting, bar options, sprite/color resolution, and sleeve layout geometry invariants. */
class PlatesModelTest {
    private val bars = barOptions(PlateSettings())

    @Test
    fun steppingFormattingBarOptionsAndSummaryCaption() {
        assertEquals(250.0, stepTarget(245.0, 1, 45.0), 0.0)
        assertEquals(45.0, stepTarget(50.0, -2, 45.0), 0.0)
        assertEquals(25.0, stepTarget(30.0, -2, EzBarWeight), 0.0)
        assertEquals(listOf("45", "2.5", "1.25", "0"), listOf(45.0, 2.5, 1.25, 0.0).map(::fmtWeight))
        assertEquals(listOf("plenty", "1 pair", "0 pairs", "3 pairs"), listOf(PlatePairs.Enough, PlatePairs.Count(1.0), PlatePairs.Count(0.0), PlatePairs.Count(3.0)).map(::pairsText))

        val exact = PlateLoad(listOf(45.0, 45.0, 10.0), 100.0, 245.0, 45.0, 0.0)
        assertEquals("45 bar + 2 × 100 = 245" to null, calcSummary(bars[0], exact, 245.0).let { it.main to it.hint })
        assertEquals("nearest you can load to 243", calcSummary(bars[0], exact, 243.0).hint)
        assertEquals("45 bar + 2 × 0 = —", calcSummary(bars[0], null, 245.0).main)
        assertEquals("45 lb bar, no plates.", calcCaption(bars[0], emptyList(), 0.0))
        assertEquals("EZ bar, no plates.", calcCaption(bars[2], emptyList(), 0.0))

        // Bar picker options + custom default/EZ bars.
        val odd = PlateSettings(defaultBar = 40.0, ezBar = 18.0)
        val oddOpts = barOptions(odd)
        assertEquals(listOf("45", "35", "40", "EZ 18"), oddOpts.map { it.label })
        assertEquals(40.0, oddOpts[selectedBarIndex(oddOpts, odd, ez = false)].weight, 0.0)
        assertEquals(18.0, oddOpts[selectedBarIndex(oddOpts, odd, ez = true)].weight, 0.0)
    }

    @Test
    fun spriteColorsAndSleeveLayoutGeometryInvariants() {
        assertEquals("blue" to "charcoal", colorName(45.0, DefaultLbPlates) to colorName(99.0, DefaultLbPlates))
        val black45 = listOf(PlateEntry(45.0, PlatePairs.Enough, "black")) + DefaultLbPlates.drop(1)
        assertEquals("plate_45_charcoal.webp", plateSprite("plate", 45.0, black45)?.file)
        assertEquals("face_55_red.webp", plateSprite("face", 55.0, PlateSettings().with55(1.0).plates)?.file)
        assertTrue(plateLayout(listOf(45.0), ez = true, width = 350f).draws.any { it.sprite.file == "ez_back.webp" })

        val loads = listOf(emptyList(), listOf(45.0), listOf(45.0, 45.0, 10.0), listOf(55.0, 55.0, 45.0, 45.0, 25.0), listOf(25.0, 10.0, 5.0, 2.5, 1.25))
        val sizes = listOf(listOf(300f, 48f, false, 56f), listOf(300f, 96f, false, 56f), listOf(220f, 96f, false, 56f), listOf(360f, 226f, true, null))
        for (sz in sizes) {
            val (w, h, labelled, barDp) = listOf(sz[0] as Float, sz[1] as Float, sz[2] as Boolean, sz[3] as Float?)
            val depths = loads.map { load ->
                val layout = plateLayout(load, ez = false, width = w as Float, height = h as Float, labelled = labelled as Boolean, barDp = barDp as Float?)
                for (d in layout.draws) assertTrue(d.top + d.height <= layout.depth + 0.01f)
                layout.floor?.let { assertTrue(it.cy + it.ry <= layout.depth + 0.01f) }
                if (load.isEmpty()) assertNull(layout.bore) else {
                    val outer = layout.draws.filter { it.sprite.file.startsWith("plate_") }.maxByOrNull { it.z }!!
                    val bore = layout.bore!!
                    val s = outer.width / outer.sprite.w
                    val thick = PlateThick.getValue(sizeKey(load.last()))
                    assertEquals(outer.left + outer.sprite.ox * s + thick * PlateSprites.AXIS_X * s, bore.cx, 0.01f)
                    assertEquals(outer.top + outer.sprite.oy * s + thick * PlateSprites.AXIS_Y * s, bore.cy, 0.01f)
                    assertTrue(bore.rx < bore.ry && bore.rx > 0.5f * bore.ry)
                }
                layout.depth
            }
            assertEquals(1, depths.distinct().size)
            assertEquals(sleeveDepth(h as Float, labelled as Boolean), depths.first(), 0f)
        }
    }
}
