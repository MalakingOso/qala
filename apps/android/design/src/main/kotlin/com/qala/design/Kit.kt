package com.qala.design

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/*
 * Real Kit (DECISIONS S76): tan paper with the film's grain, matte dark cards, and a red pill for the one action. [Qala.colors] is the
 * paper palette on the page and the card palette inside [OnCard], so a screen asks for "the text colour" and gets the right one for
 * where it is being drawn.
 */
object Kit {
    val Paper = Color(0xFFCBBDA4)
    val PaperNight = Color(0xFF1C1714)
    val Ink = Color(0xFF2E2620)
    val Card = Color(0xFF2B2420)
    val Cream = Color(0xFFECE4D6)
    val Sand = Color(0xFFB6A996)
    val Red = Color(0xFFB8342B)

    /** Red bright enough to read as text on a dark card. */
    val RedOnCard = Color(0xFFFF8A6A)
    val Tan = Color(0xFFE4D9C3)
    val Walk = Color(0xFF5EB8AB)

    /** Teal is what is finished: the day's beads and its line, and the day itself. */
    val Done = Color(0xFF2DD4BF)

    val CardRadius = 22.dp
    val PillRadius = 30.dp
    val CardShadow = QalaShadow(dx = 0.dp, dy = 4.dp, color = Color(40, 26, 12, 72), ringWidth = 0.dp, ringColor = Color.Transparent)

    internal val PaperColors = QalaPalette.Light.copy(
        bg = Paper, bgSurface = Tan, bgHover = Color(0xFFDDD0B7), bgActive = Color(0xFFD3C5AA), bgRecessed = Color(0xFFD6C8AE),
        fg = Ink, fgSecondary = Color(0xFF463B31), fgMuted = Color(0xFF5F5346), fgFaint = Color(0xFF857766),
        border = Color(46, 38, 32, 60), borderStrong = Color(46, 38, 32, 130), grid = Color(46, 38, 32, 36),
        accent = Red, accentHover = Color(0xFF962A23), accentSubtle = Color(184, 52, 43, 26), onAccent = Color(0xFFFFF6EA),
        progress = Color(0xFF1F6B5E), progressFill = Color(0xFF08A49C), shadowCard = CardShadow, shadowCta = CardShadow,
    )

    internal val CardColors = QalaPalette.Dark.copy(
        bg = Card, bgSurface = Color(0xFF372F29), bgHover = Color(0xFF3D342D), bgActive = Color(0xFF463C34), bgRecessed = Color(0xFF332B26),
        fg = Cream, fgSecondary = Color(0xFFD8CCB8), fgMuted = Sand, fgFaint = Color(0xFF857766),
        border = Color(236, 228, 214, 44), borderStrong = Color(236, 228, 214, 110), grid = Color(236, 228, 214, 34),
        accent = Color(0xFFD8483D), accentHover = RedOnCard, accentSubtle = Color(216, 72, 61, 40), onAccent = Color(0xFFFFF6EA),
        progress = Walk, progressFill = Done, shadowCard = CardShadow, shadowCta = CardShadow,
    )

    /** The dark theme's page: the same kit under a night gym's light. */
    internal val NightColors = CardColors.copy(bg = PaperNight, bgSurface = Card)
}

/** The matte dark card. */
fun Modifier.kitCard(): Modifier = kitSurface(Kit.Card, Kit.CardRadius)

/** A [fill] with the mock's shade: a soft drop below and a lit top edge (`--shade` in the k-kit skin). */
fun Modifier.kitSurface(fill: Color, radius: Dp, lifted: Boolean = true): Modifier = drawWithCache {
    val r = radius.toPx().coerceAtMost(size.minDimension / 2)
    val shade = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = fill.toArgb()
        if (lifted) setShadowLayer(14.dp.toPx(), 0f, 6.dp.toPx(), android.graphics.Color.argb(82, 40, 26, 12))
    }
    val light = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.14f), 1f to Color.Transparent, startY = 0f, endY = r.coerceAtLeast(2.dp.toPx()))
    onDrawBehind {
        drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, shade) }
        drawRoundRect(light, Offset(0.5.dp.toPx(), 0.5.dp.toPx()), Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()), CornerRadius(r), style = Stroke(1.dp.toPx()))
    }
}

/** What is inside draws in the card's colours. */
@Composable
fun OnCard(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides Kit.CardColors, LocalContentColor provides Kit.Cream, content = content)
}

/** [text] set in capitals. TalkBack and the tests still read it as written. */
@Composable
fun CapsText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = QalaType.body,
    color: Color = Color.Unspecified,
    textAlign: TextAlign = TextAlign.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    isHeading: Boolean = false,
) {
    Box(modifier.clearAndSetSemantics { this.text = AnnotatedString(text); if (isHeading) heading() }) {
        QalaText(text.uppercase(), Modifier, style, color, textAlign, maxLines)
    }
}
