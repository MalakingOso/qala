package com.qala.design

import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Content is never wider than this, however wide the screen (the web's `.page` max-width). */
val ContentMaxWidth = 560.dp

class TabItem(val label: String, val icon: ImageVector)

/** The tab bar without the navigation inset: Today's sheet stops are measured against it. */
val TabBarHeight = 72.dp

/**
 * How much of the bottom of the screen the floating tab bar covers (its zone plus the navigation inset), 0 where there is no bar or a keyboard is up.
 * The bar floats over the screen and paints nothing behind it, so a screen that scrolls adds this under its last row, and one that pins a bar of
 * its own to the bottom lifts that bar by it.
 */
val LocalBarClearance = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** What the tab bar blurs, provided by whoever marks the content under it with `hazeSource`; null leaves the bar as plain tinted glass. */
val LocalHaze = androidx.compose.runtime.staticCompositionLocalOf<HazeState?> { null }

/** Acrylic (S82): the card colour let through by a quarter, a blur of what is behind, grain, and a thin white edge. */
private val GlassFill = Kit.Card.copy(alpha = 0.75f)
private val GlassEdge = Color.White.copy(alpha = 0.35f)
private val GlassBlur = HazeBlurStyle {
    blurRadius(22.dp)
    noiseFactor(0.08f)
}

/** The island's shadow, cast around it only: under glass it would show through. */
private fun Modifier.islandShadow(): Modifier = drawWithCache {
    val r = size.height / 2
    val pill = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Kit.Card.toArgb()
        setShadowLayer(14.dp.toPx(), 0f, 6.dp.toPx(), android.graphics.Color.argb(82, 40, 26, 12))
    }
    onDrawBehind {
        clipPath(pill, ClipOp.Difference) { drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, paint) } }
    }
}
private val GlassInactive = Kit.Sand
private val GlassEmber = Kit.Red
private val IslandShadow = QalaShadow(dx = 2.dp, dy = 4.dp, color = Color(0, 0, 0, 80), ringWidth = 0.dp, ringColor = Color.Transparent)

private val TabLabel = QalaType.button.copy(fontSize = 13.sp, lineHeight = 16.sp)

/** The island's own height: the rest of [TabBarHeight] is the 8 dp of air above and below it. */
private val IslandHeight = 50.dp

/** The page left either side of the island: less than the 16 dp the cards keep, so the bar reads a touch wider than the cards above it. */
private val IslandMargin = 14.dp

/**
 * The bottom tab bar, a dark island that floats in the [TabBarHeight] zone above the navigation inset (S50): 56 dp tall, fully rounded,
 * a hairline and a hard shadow, with 10 dp of page either side. The open tab is an ember pill that holds its icon and its name; the
 * others are icons alone and share what is left. The pill slides between tabs (it snaps with system animations off). Every tab still
 * answers to its name for TalkBack and for tests. It is the same dark glass on every screen and in both themes (S51), because the wash
 * and the film behind it are dark in both.
 */
@Composable
fun TabBar(
    items: List<TabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val animate = animationsEnabled(LocalContext.current)
    val haze = LocalHaze.current
    Box(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).height(TabBarHeight),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = IslandMargin)
                .height(IslandHeight)
                .islandShadow()
                .clip(CircleShape)
                .then(if (haze != null) Modifier.hazeBlur(input = HazeInput.Sources(haze), style = GlassBlur) else Modifier)
                .background(GlassFill)
                .border(1.dp, GlassEdge, CircleShape)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { i, item ->
                val active = i == selectedIndex
                // 1 for the open tab, 0 for the rest; the weight and the label's colour follow it, so the pill grows and its name comes in with it.
                val open by animateFloatAsState(if (active) 1f else 0f, tween(if (animate) 260 else 0, easing = QalaTokens.ease), label = "tab")
                Row(
                    Modifier
                        .weight(1f + 1.3f * open)
                        .fillMaxHeight()
                        .background(Kit.Red.copy(alpha = open), CircleShape)
                        .selectable(
                            selected = active,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(i) },
                        )
                        .semantics { text = AnnotatedString(item.label) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QalaIcon(item.icon, null, size = 22.dp, tint = if (active) Color.White else GlassInactive)
                    // Paint alpha, not a layer: this bar sits over Today's video surface.
                    if (open > 0.01f) {
                        QalaText(
                            item.label,
                            Modifier.clearAndSetSemantics { },
                            KitType.title(13, 1.2f),
                            Color.White.copy(alpha = open),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
