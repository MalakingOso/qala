package com.qala.design

import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A press moves the element 1 dp right and 2 dp down, the way the web's :active does (eased, 150 ms). */
@Composable
private fun Modifier.pressed(pressed: Boolean): Modifier {
    val t by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(QalaTokens.durationFast, easing = QalaTokens.ease),
        label = "press",
    )
    return graphicsLayer {
        translationX = 1.dp.toPx() * t
        translationY = 2.dp.toPx() * t
    }
}

/** The red pill: [large] is the 64 dp one for the screen's main step. A long label is set smaller so it stays on its line. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    /** The 50 dp, 15 sp pill of Today, which shares its row with Skip. */
    compact: Boolean = false,
) {
    val c = Qala.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val long = compact || text.length > 20
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .pressed(pressed)
            .kitSurface(if (pressed) Color(0xFF962A23) else Kit.Red, Kit.PillRadius, lifted = !pressed)
            .defaultMinSize(minHeight = if (compact) 50.dp else 56.dp)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(if (long) 8.dp else 10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            if (icon != null) QalaIcon(icon, null, size = 22.dp)
            val size = if (long) 15 else 24
            CapsText(text, style = KitType.title(size, 1.1f).copy(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, -2f))), maxLines = 1)
        }
    }
}

/**
 * The add action: ink fill with an ember dot carrying an ink plus, then the [icon] and [text]. It stands out on the cream sheet without
 * spending the screen's one ember fill. Ink is the foreground colour, so it turns light on the dark theme.
 */
@Composable
fun InkButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Qala.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = modifier
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .pressed(pressed)
            .beamerSurface(
                fill = c.fg,
                border = Color.Transparent,
                radius = Kit.PillRadius,
                shadow = if (pressed) null else Kit.CardShadow,
                borderWidth = 0.dp,
            )
            .defaultMinSize(minHeight = 60.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides c.bg) {
            Box(Modifier.size(26.dp).background(Wash.Ember, CircleShape), contentAlignment = Alignment.Center) {
                QalaIcon(QalaIcons.Plus, null, size = 16.dp, tint = Wash.EmberInk)
            }
            QalaIcon(icon, null, size = 20.dp)
            QalaText(text, style = QalaType.button, maxLines = 1)
        }
    }
}

/** The quiet action: an outlined pill. [small] is the 40 dp inline one. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val c = Qala.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = modifier
            .then(if (small) Modifier else Modifier.fillMaxWidth())
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .pressed(pressed)
            .beamerSurface(fill = if (pressed) c.bgActive else Color.Transparent, border = c.rule, radius = Kit.PillRadius, borderWidth = 2.dp)
            .defaultMinSize(minHeight = if (small) 40.dp else 44.dp)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides c.fg) {
            if (icon != null) QalaIcon(icon, null, size = 18.dp)
            QalaText(text, style = KitType.title(14, 1.3f), maxLines = 1)
        }
    }
}

/** A 44 dp square with a [size] icon: the header and toolbar button. [tint] fixes the icon's colour (Today's buttons are white over the film). */
@Composable
fun IconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    tint: Color? = null,
) {
    val c = Qala.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = modifier
            .clickable(interaction, indication = null, role = Role.Button, onClickLabel = null, onClick = onClick)
            .pressed(pressed)
            .beamerSurface(
                fill = if (pressed) c.bgHover else Color.Transparent,
                border = if (pressed) c.border else Color.Transparent,
                radius = QalaTokens.radius,
            )
            .defaultMinSize(44.dp, 44.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QalaIcon(icon, contentDescription, size = size, tint = tint ?: if (pressed) c.fg else c.fgSecondary)
    }
}
