package com.qala.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The Beamer surface (DESIGN 1): a flat fill and a border drawn inside the box.
 */
fun Modifier.beamerSurface(
    fill: Color,
    border: Color,
    radius: Dp,
    borderWidth: Dp = QalaTokens.borderWidth,
): Modifier = drawBehind { drawBeamerBox(fill, border, radius, borderWidth) }

private fun DrawScope.drawBeamerBox(fill: Color, border: Color, radius: Dp, borderWidth: Dp) {
    val corner = CornerRadius(radius.toPx())
    drawRoundRect(color = fill, size = size, cornerRadius = corner)
    val w = borderWidth.toPx()
    if (w > 0f) {
        // CSS borders sit inside the box (box-sizing: border-box), so the stroke is inset by half its width.
        drawRoundRect(
            color = border,
            topLeft = Offset(w / 2, w / 2),
            size = Size(size.width - w, size.height - w),
            cornerRadius = CornerRadius((corner.x - w / 2).coerceAtLeast(0f)),
            style = Stroke(w),
        )
    }
}

/** The matte dark card. [contentPadding] is the space inside it: 20 dp on a phone page, less where a control has to be wide. */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    OnCard {
        Column(modifier = modifier.fillMaxWidth().kitCard().padding(contentPadding), content = content)
    }
}

/**
 * A list on a card: a header with a [title] over a cream rule and, at its end, an optional [action] (a link such as Change),
 * then [GroupRow]s.
 */
@Composable
fun Group(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    OnCard {
        Column(modifier = modifier.fillMaxWidth().kitCard().clip(RoundedCornerShape(Kit.CardRadius)).padding(bottom = 4.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp)
                    .defaultMinSize(minHeight = 44.dp)
                    .drawBehind { drawRect(Kit.Cream, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GroupLabel(title, color = Kit.Cream)
                action?.invoke()
            }
            content()
        }
    }
}

/** A 56 dp row in a [Group], with a 1 dp divider unless it is the [last] one. A row of small controls can take a smaller [vertical] padding. */
@Composable
fun GroupRow(
    modifier: Modifier = Modifier,
    last: Boolean = false,
    vertical: Dp = 14.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val c = Qala.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .drawBehind {
                if (!last) drawRect(c.border, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
            }
            .padding(horizontal = 16.dp, vertical = vertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.Start),
        content = content,
    )
}
