package com.qala.app.today

import androidx.compose.ui.platform.LocalContext
import com.qala.design.animationsEnabled
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.qala.design.Kit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The [layoutId] of a row of the river, which piles apart from the full-width cards above it. */
internal const val RiverRow = "river"

/** The room above the pile, where the cards under the front one show their edges, and how far apart those are. */
private val Lips = 18.dp
private val Lip = 9.dp

/** The air every card carries under itself. */
private val Under = 12.dp

/** Where the cards are, in the content of the list, as the last layout left them. */
private class Piled {
    var tops = IntArray(0)
    var heights = IntArray(0)
    var lipsPx = 0
}

/** The top of a card, cut off at [height]. */
private class CutShape(private val height: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { Kit.CardRadius.toPx() }
        return Outline.Rounded(RoundRect(0f, 0f, size.width, height, CornerRadius(r)))
    }
}

/**
 * Today's cards as a fanned stack (S82). A card scrolls up until it has been shown whole, stays there, and the next one slides over it; up to
 * two of those under it show their top edges, a little smaller and lighter. The full-width cards are one pile, which leaves the top when the
 * river's first row gets there, and the river's rows are another. Each card is moved in its own layer from [scroll], so scrolling recomposes
 * nothing. When a drag stops the list comes to rest on a card's top, unless it stopped inside a card too tall to be seen at once.
 * With animations off it is a plain list: no stacking and no coming to rest.
 */
@Composable
internal fun PileColumn(scroll: ScrollState, bottomInset: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val piled = remember { Piled() }
    val density = LocalDensity.current
    val motion = animationsEnabled(LocalContext.current)
    LaunchedEffect(scroll, bottomInset, motion) {
        if (!motion) return@LaunchedEffect
        var dragged = false
        launch { scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) dragged = true } }
        snapshotFlow { scroll.isScrollInProgress }.collectLatest { moving ->
            if (moving || !dragged) return@collectLatest
            delay(80)           // between the finger lifting and the fling starting
            dragged = false
            val view = scroll.viewportSize - with(density) { bottomInset.roundToPx() }
            val at = scroll.value
            val lips = piled.lipsPx
            val inTall = piled.tops.indices.any { at > piled.tops[it] - lips && at < piled.tops[it] + piled.heights[it] - view }
            if (inTall) return@collectLatest
            val rests = piled.tops.indices.flatMap { listOf(piled.tops[it] - lips, piled.tops[it] - min(lips, view - piled.heights[it])) } + scroll.maxValue
            val to = rests.map { it.coerceIn(0, scroll.maxValue) }.minByOrNull { abs(it - at) } ?: return@collectLatest
            // Its own job: a finger that catches the list cancels the move, not the watching.
            if (to != at) launch { scroll.animateScrollTo(to) }
        }
    }
    Layout(content, modifier) { measurables, constraints ->
        val cards = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val river = measurables.map { it.layoutId == RiverRow }
        val lips = Lips.roundToPx()
        val tops = IntArray(cards.size)
        var y = lips
        cards.forEachIndexed { i, card -> tops[i] = y; y += card.height }
        val heights = IntArray(cards.size) { cards[it].height }
        piled.tops = tops
        piled.heights = heights
        piled.lipsPx = lips
        val inset = bottomInset.roundToPx()
        layout(constraints.maxWidth, y) {
            cards.forEachIndexed { i, card ->
                card.placeWithLayer(0, tops[i]) layer@{
                    if (!motion) return@layer
                    val view = scroll.viewportSize - inset
                    fun stuck(j: Int) = min(lips, view - heights[j])
                    fun sticksAt(j: Int) = tops[j] - stuck(j)
                    // The full-width pile stops holding once its last card has stuck, and leaves with it.
                    val lastFull = river.lastIndexOf(false)
                    val cap = if (river[i] || lastFull < 0) Int.MAX_VALUE else sticksAt(lastFull)
                    val held = min(scroll.value, cap)
                    var depth = 0f
                    var bottom = Float.MAX_VALUE
                    for (j in i + 1 until cards.size) {
                        if (river[j] != river[i]) continue
                        val from = sticksAt(j - 1)
                        depth += ((held - from).toFloat() / max(1, tops[j] - lips - from)).coerceIn(0f, 1f)
                        bottom = min(bottom, (max(tops[j] - held, stuck(j)) + heights[j]).toFloat())
                    }
                    var at = max(tops[i] - held, stuck(i)).toFloat()
                    if (depth > 0f) at += (lips - Lip.toPx() * min(depth, 2f) - at) * min(depth, 1f)
                    at -= scroll.value - held
                    translationY = at - (tops[i] - scroll.value)
                    val small = 1f - 0.035f * min(depth, 2.4f)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = small
                    scaleY = small
                    alpha = if (depth >= 3f) 0f else 1f
                    // Under a card it shows no lower than that card does.
                    val cut = (bottom - (at + scroll.value - held) - Under.toPx()) / small
                    clip = depth > 0f && cut < heights[i] - Under.toPx()
                    shape = if (clip) CutShape(max(0f, cut)) else RectangleShape
                    val light = 0.045f * min(depth, 2f)
                    colorFilter = if (depth > 0f) ColorFilter.lighting(Color.White, Color(light, light, light)) else null
                    compositingStrategy = if (depth > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                }
            }
        }
    }
}
