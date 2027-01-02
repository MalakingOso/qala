package com.qala.design

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

/** The fill of Today's drawer and of pinned bars: the paper. */
@Composable
@ReadOnlyComposable
fun sheetColor(): Color = if (Qala.dark) Kit.PaperNight else Kit.Paper

private val Umber = Color(20, 10, 4)

/** The shadow above the sheet: deepest just over its edge and gone again below it, so it ends on no line. */
private fun DrawScope.sheetShadow(alpha: Float) {
    val from = -34.dp.toPx()
    val to = 12.dp.toPx()
    val deepest = (-6.dp.toPx() - from) / (to - from)
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, deepest to Umber.copy(alpha = alpha), 1f to Color.Transparent, startY = from, endY = to),
        Offset(0f, from), Size(size.width, to - from),
    )
}

/** The warm light along the sheet's top edge. */
private val Horizon = Color(0xFFFFE2AA)

/** How far above the sheet's top its edge reaches, and how far below: what is laid over the sheet thickens across this. */
val SheetRise = 14.dp
val SheetSolid = 24.dp

/** 0 to 1 over 0 to 1, flat at both ends: a fade on this curve shows no line where it begins or ends. */
fun eased(x: Float): Float = x * x * (3f - 2f * x)

/**
 * Today's sheet paint: [fill] on a 20 dp rounded top that fades in the way a horizon does at sunset, a warm glow with no hard line,
 * and a shadow above it that deepens with [shadow] (0 to 1). [shadow] is read when drawn, so a drag moves it without recomposing.
 * [fill] is [sheetColor]. The paint reaches above the bounds, so nothing between here and the screen may clip.
 */
fun Modifier.sheetSurface(fill: Color, shadow: () -> Float = { 0.3f }): Modifier = drawWithCache {
    val d = density
    val radius = 20f * d
    val edge = Path().apply {
        moveTo(0f, radius)
        arcTo(Rect(0f, 0f, 2 * radius, 2 * radius), 180f, 90f, false)
        lineTo(size.width - radius, 0f)
        arcTo(Rect(size.width - 2 * radius, 0f, size.width, 2 * radius), 270f, 90f, false)
    }.asAndroidPath()
    val soft = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = fill.toArgb()
        maskFilter = BlurMaskFilter(5f * d, BlurMaskFilter.Blur.NORMAL)
    }
    val glow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 8f * d
        color = Horizon.copy(alpha = 0.6f).toArgb()
        maskFilter = BlurMaskFilter(9f * d, BlurMaskFilter.Blur.NORMAL)
    }
    // The sides turn solid gradually below the corners; starting all at once left a step at each.
    val sides = Brush.verticalGradient(listOf(fill.copy(alpha = 0f), fill), startY = radius, endY = 3 * radius)
    onDrawBehind {
        val s = shadow()
        if (s > 0f) sheetShadow(0.3f * s)
        drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, soft) }
        drawRect(sides, Offset(0f, radius), Size(size.width, size.height - radius))
        drawIntoCanvas { it.nativeCanvas.drawPath(edge, glow) }
    }
}

/** A card on the cream sheet: a plain surface, the Beamer border and shadow, 14 dp inside and 12 dp of air under it. */
@Composable
fun SheetCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    OnCard {
        Column(modifier.fillMaxWidth().padding(bottom = 12.dp).kitCard().padding(16.dp), content = content)
    }
}
