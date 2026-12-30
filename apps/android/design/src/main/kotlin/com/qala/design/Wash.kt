package com.qala.design

import androidx.compose.foundation.background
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
    /** Under the wash image, so a decode that is late never flashes light. */
    val Ground = Color(0xFF140A04)
    val Ember = Color(0xFFFB923C)
    val EmberInk = Color(0xFF1B0E05)
    val Teal = Color(0xFF2DD4BF)
    val TealInk = Color(0xFF0B1B19)

    /** The quiet rail and card of the workout (S67), which leave ember to the log button. */
    val Cream = Color(0xFFF7F0E5)
    val Sand = Color(0xFFE8D9C4)
    val TealQuiet = Color(0xFF8FBFB6)
    val Text = Color.White
    val Text2 = Color.White.copy(alpha = 0.92f)
    val Line = Color.White.copy(alpha = 0.34f)
    val GlassFill = Color(24, 14, 8, 128)
    val GlassBorder = Color.White.copy(alpha = 0.24f)
    val NodeFill = Color(24, 14, 8, 153)
    val NodeRing = Color.White.copy(alpha = 0.7f)
    val CardShadow = QalaShadow(dx = 2.dp, dy = 4.dp, color = Color(0, 0, 0, 71), ringWidth = 0.dp, ringColor = Color.Transparent)

    /** text-shadow: 0 2px 10px rgba(0,0,0,.5), what keeps white text readable over the lightest part of the wash. */
    val TextShadow = Shadow(Color(0x80000000), Offset(0f, 2f), 10f)
    val Kicker = QalaType.groupLabel.copy(shadow = TextShadow)
    val Title = QalaType.stageTitle.copy(fontSize = 30.sp, lineHeight = 34.sp, shadow = TextShadow)
    val Body = QalaType.log.copy(fontSize = 12.5.sp, lineHeight = 18.sp, shadow = TextShadow)
    val Small = QalaType.log.copy(fontSize = 12.sp, lineHeight = 16.sp, shadow = TextShadow)

    /** The chart language's fixed colours (S51): the film's ember for now, the night card under every chart, and its small mono labels. */
    val Night = Color(0xFF1C120C)
    val ChartEmber = Color(0xFFE0652B)
    val ChartLabel = QalaType.log.copy(fontSize = 10.sp, lineHeight = 12.sp, color = Color.White.copy(alpha = 0.7f))
}

/**
 * A translucent dark control for the wash: a flat fill and a hairline, 8 dp radius. Square (44 dp) with only an [icon], else a pill with
 * a [label] and an optional icon. It carries no shadow, which would show through the glass, and no blur.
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
    val shape = RoundedCornerShape(QalaTokens.radiusLg)
    val square = label == null
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .then(if (square) Modifier.size(size) else Modifier.height(size).widthIn(min = size))
            .background(Wash.GlassFill, shape)
            .border(1.dp, Wash.GlassBorder, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description ?: label, onClick = onClick)
            .padding(horizontal = if (square) 0.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) QalaIcon(icon, if (square) description else null, size = iconSize, tint = Wash.Text)
        if (label != null) QalaText(label, style = QalaType.log.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), color = Wash.Text, maxLines = 1)
    }
}

/** A white card over the wash: 95% of the theme's surface, a hairline, an 8 dp radius and a hard shadow dark enough to read on the wash. */
@Composable
fun WashCard(modifier: Modifier = Modifier, contentPadding: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    val c = Qala.colors
    Column(
        modifier
            .fillMaxWidth()
            .beamerSurface(c.bgSurface.copy(alpha = 0.95f), c.border, QalaTokens.radiusLg, Wash.CardShadow)
            .padding(QalaTokens.borderWidth + contentPadding),
        content = content,
    )
}
