package com.qala.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp

/*
 * The three carriers (DECISIONS S51). One wash sits behind every screen but Today's film, and a screen puts its content on one of three
 * surfaces by what you do there: the Wash (doing: content straight on it, white cards only to read), the Sheet (reading or asking:
 * Today's cream sheet over a wash head) or the Glass (comparing: floating glass cards, each chart in a night panel flush inside its card).
 * The wash, the night panel and the tab island look the same in Light and Dark. The sheet and the glass follow the theme, through the
 * colours below.
 */

/** The fill of Today's drawer and of pinned bars: the paper. */
@Composable
@ReadOnlyComposable
fun sheetColor(): Color = if (Qala.dark) Kit.PaperNight else Kit.Paper

/** Text on a [GlassCard] and its quiet lines, for content composed outside the card's own scope. */
@Composable
@ReadOnlyComposable
fun glassFill(): Color = Kit.Card

@Composable
@ReadOnlyComposable
fun glassInk(): Color = Kit.Cream

@Composable
@ReadOnlyComposable
fun glassMuted(): Color = Kit.Sand

@Composable
@ReadOnlyComposable
fun glassLine(): Color = Kit.Cream.copy(alpha = 0.16f)

/**
 * A card to compare things in: the matte dark card. [header] is the title row, [body] a plain block of content and [panel] a chart,
 * all on the one surface, with a rule under the header.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    header: (@Composable RowScope.() -> Unit)? = null,
    body: (@Composable ColumnScope.() -> Unit)? = null,
    panel: (@Composable ColumnScope.() -> Unit)? = null,
) {
    OnCard {
        Column(modifier.fillMaxWidth().kitCard().clip(RoundedCornerShape(Kit.CardRadius))) {
            if (header != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp)
                        .drawBehind { drawRect(Kit.Cream, Offset(0f, size.height - 2.dp.toPx()), size.copy(height = 2.dp.toPx())) }
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                    content = header,
                )
            }
            if (body != null) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), content = body)
            if (panel != null) Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp), content = panel)
        }
    }
}
