package com.qala.design

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/* What happens at the edges of the window and of a scrolling list, so that no text is sliced or lies under a system icon. */

/** The umber of the wash, which the shades behind the system bars are made of. */
internal val ShadeUmber = Color(0xFF1C110A)          // the shade under Today's film

/** Fades a scrolling column into what is behind it at whichever edge still has more past it. Put it before `verticalScroll`. */
fun Modifier.fadeEdges(scroll: ScrollState, length: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val len = length.toPx()
        val top = (scroll.value / len).coerceIn(0f, 1f)
        val bottom = ((scroll.maxValue - scroll.value) / len).coerceIn(0f, 1f)
        if (top > 0f) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 1f - top), Color.Black), startY = 0f, endY = len),
                size = Size(size.width, len),
                blendMode = BlendMode.DstIn,
            )
        }
        if (bottom > 0f) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - bottom)), startY = size.height - len, endY = size.height),
                topLeft = Offset(0f, size.height - len),
                size = Size(size.width, len),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/**
 * Umber behind the system's navigation buttons. Their icons are light on every screen, so over a cream sheet or a white card they
 * vanished and the page's text ran through them. Nothing is drawn where the window has no navigation inset at the bottom.
 */
@Composable
fun NavShade(modifier: Modifier = Modifier) {
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    if (inset <= 0.dp) return
    val paper = sheetColor()
    Box(
        modifier.fillMaxWidth().height(inset + 8.dp).drawBehind {
            val solidFrom = (1f - inset.toPx() * 0.8f / size.height).coerceIn(0f, 1f)
            drawRect(Brush.verticalGradient(0f to paper.copy(alpha = 0f), solidFrom to paper.copy(alpha = 0.94f), 1f to paper))
        },
    )
}
