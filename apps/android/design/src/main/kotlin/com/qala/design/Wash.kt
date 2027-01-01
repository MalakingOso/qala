package com.qala.design

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The lifting flow's look over the frosted still (DECISIONS S49): colours that do not follow the theme, because the wash behind them
 * is the same in Light and Dark. White text, an ember for the one thing that is happening, a teal for what is done, dark glass
 * for controls and a near-opaque card for anything that has to be read at length.
 */
object Wash {
    val Ground = Kit.Paper
    val Ember = Kit.Red
    val EmberInk = Color(0xFFFFF6EA)
    val Teal = Kit.Walk
    val TealInk = Color(0xFF0B1B19)

    /** Text and lines follow where they are drawn: ink on the paper, cream on a card. */
    val Text: Color @Composable @ReadOnlyComposable get() = Qala.colors.fg
    val Text2: Color @Composable @ReadOnlyComposable get() = Qala.colors.fgMuted
    val Line: Color @Composable @ReadOnlyComposable get() = Qala.colors.border
    val Cream: Color @Composable @ReadOnlyComposable get() = Qala.colors.fg
    val Sand: Color @Composable @ReadOnlyComposable get() = Qala.colors.fgMuted
    val TealQuiet: Color @Composable @ReadOnlyComposable get() = Qala.colors.progress
    val GlassFill: Color @Composable @ReadOnlyComposable get() = Color.Transparent
    val GlassBorder: Color @Composable @ReadOnlyComposable get() = Qala.colors.borderStrong
    val CardShadow = Kit.CardShadow

    /** No text shadow on paper; the name stays so the styles below read as before. */
    val TextShadow = Shadow(Color.Transparent, Offset.Zero, 0f)
    val Kicker = QalaType.groupLabel
    val Title = QalaType.stageTitle.copy(fontSize = 30.sp, lineHeight = 34.sp)
    val Body = QalaType.log.copy(fontSize = 12.5.sp, lineHeight = 18.sp)
    val Small = QalaType.log.copy(fontSize = 12.sp, lineHeight = 16.sp)

    /** The chart language's fixed colours: red for now, the card under every chart, and its small mono labels. */
    val Night = Kit.Card
    val ChartEmber = Color(0xFFD8483D)
    val ChartLabel = QalaType.log.copy(fontSize = 10.sp, lineHeight = 12.sp, color = Kit.Sand)
}

/**
 * A head or toolbar control on the paper: an ink ring. Round (44 dp) with only an [icon], else a pill with a [label] and an optional icon.
 */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    label: String? = null,
    description: String? = null,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(Kit.PillRadius)
    val square = label == null
    val ink = Qala.colors.fg
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .then(if (square) Modifier.size(size) else Modifier.height(size).widthIn(min = size))
            .border(2.dp, ink.copy(alpha = 0.8f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description ?: label, onClick = onClick)
            .padding(horizontal = if (square) 0.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) QalaIcon(icon, if (square) description else null, size = iconSize, tint = ink)
        if (label != null) QalaText(label, style = QalaType.log.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), color = ink, maxLines = 1)
    }
}

/** A card on the page: the matte dark card. */
@Composable
fun WashCard(modifier: Modifier = Modifier, contentPadding: Dp = 14.dp, content: @Composable ColumnScope.() -> Unit) {
    OnCard {
        Column(modifier.fillMaxWidth().kitCard().padding(contentPadding), content = content)
    }
}
