package com.qala.app.plates

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.qala.data.core.PlateEntry
import com.qala.data.model.BarLoad
import com.qala.data.model.PlateSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The plates of one side as a row of small faces, heaviest first, next to a prescribed weight (Today, Plan, the ramp rows). Nothing
 * for an empty side: "bar only" has no plate to draw.
 */
@Composable
fun PlateFaces(perSide: List<Double>, inventory: List<PlateEntry>, modifier: Modifier = Modifier, height: Float = SmallFaceDp) {
    if (perSide.isEmpty()) return
    // A stack too long for the room it is given wraps, rather than squeezing what sits beside it.
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        perSide.forEach { PlateFace(it, inventory, height) }
    }
}

/** The height of a face beside a figure or a line of text. */
const val SmallFaceDp = 16f

/**
 * The plates of one side for each of [loads], from the Rust plate math on [setup], worked out off the main thread (so a load
 * is missing from the map for a moment). Empty while [enabled] is false: Settings hides plates, or the lift has none.
 */
@Composable
fun rememberPerSide(loads: List<BarLoad>, setup: PlateSettings, enabled: Boolean): Map<BarLoad, List<Double>> {
    val answers by produceState(emptyMap<BarLoad, List<Double>>(), loads, setup, enabled) {
        value = if (!enabled || loads.isEmpty()) {
            emptyMap()
        } else {
            withContext(Dispatchers.Default) { loads.distinct().mapNotNull { l -> lookUp(l, setup)?.let { l to it.perSide } }.toMap() }
        }
    }
    return answers
}

/**
 * The plates of one side of [load] and their shorthand ("45 · 45 · 10"), from the same Rust plate math, worked out off the main
 * thread. Null for a moment, and while [enabled] is false (Settings hides plates, or the lift has none).
 */
@Composable
fun rememberPlateHint(load: BarLoad?, setup: PlateSettings, enabled: Boolean): PlateHint? {
    // What was worked out before is there on the first frame, so a screen coming back arrives with its plates on.
    val key = load?.let { it to setup }
    val hint by produceState(if (enabled) key?.let(Hints::get) else null, load, setup, enabled) {
        value = if (!enabled || load == null) {
            null
        } else {
            Hints.get(load to setup) ?: withContext(Dispatchers.Default) { lookUp(load, setup) }
        }
    }
    return hint
}

private val Hints = LruCache<Pair<BarLoad, PlateSettings>, PlateHint>(64)

/** The hint for [load] on [setup], worked out once and kept. Working one out is Rust plate math, so call it off the main thread. */
private fun lookUp(load: BarLoad, setup: PlateSettings): PlateHint? =
    Hints.get(load to setup) ?: PlateMath.hint(load.weight, setup, load.bar)?.also { Hints.put(load to setup, it) }

/** One plate face at inventory-row size, whatever its weight, in the colour [inventory] gives it. */
@Composable
fun PlateFace(weight: Double, inventory: List<PlateEntry>, height: Float = FaceChipDp) {
    val sprite = plateSprite("face", weight, inventory)
    val bitmaps by rememberSprites(listOfNotNull(sprite?.file))
    val bitmap = sprite?.let { bitmaps[it.file] }
    if (sprite != null && bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier.size(width = (height * sprite.w / sprite.h).dp, height = height.dp),
            contentScale = ContentScale.FillBounds,
        )
    } else if (sprite != null) {
        // Hold the face's own width while it decodes, so the row does not jump when the image arrives.
        Spacer(Modifier.size(width = (height * sprite.w / sprite.h).dp, height = height.dp))
    } else {
        Spacer(Modifier.size(height.dp))
    }
}
