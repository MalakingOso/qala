package com.qala.design

import android.animation.ValueAnimator
import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape

/**
 * The rail chrome's own colours. They are not in tokens.css (it is generated from the web app, which has no rail),
 * so they live here, as the Light and Dark sets of mockups/m4-core.css (dark is option B, "lifted"). Anything that
 * does have a token (surface, fg, accent, the teal) is read from the palette instead.
 */
@Immutable
class RailColors(
    val scrim: Color,
    val glass: Color,
    val onInk: Color,          // text on the ink and teal fills
) {
    companion object {
        val Light = RailColors(
            scrim = Color(8, 5, 3, 168),                             // the mock's .66
            glass = Color(255, 255, 255, 179),
            onInk = Color.White,
        )

        val Dark = RailColors(
            scrim = Color(8, 5, 3, 168),
            glass = Color(31, 42, 77, 179),
            onInk = Color(0xFF0B1020),
        )
    }
}

@Composable
fun railColors(): RailColors = if (Qala.dark) RailColors.Dark else RailColors.Light

/** CSS `ease-in`, for the motion the web prototype writes with that keyword. */
internal val EaseIn = CubicBezierEasing(0.42f, 0f, 1f, 1f)

/**
 * Whether the system is playing animations: false when the Animator duration scale is 0 (Developer options, or
 * Remove animations in Accessibility, which zeroes all three scales) or when battery saver has switched them off. It
 * reads [ValueAnimator.areAnimatorsEnabled] and `Settings.Global.ANIMATOR_DURATION_SCALE`, each time an animation is
 * about to start, so a toggle made while the screen is open takes effect on the next open.
 *
 * Compose already stretches animation durations by the duration scale (and finishes them at once at 0) for
 * animations started from composition, so a scale above 1 needs nothing here. This check is the explicit snap: the
 * rail's motion is frozen, not merely fast, when animations are off, whatever the Compose version does.
 */
fun animationsEnabled(context: Context): Boolean =
    ValueAnimator.areAnimatorsEnabled() &&
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

/**
 * The glass: the one place the rail's and the preview bar's translucent fill is made, so a backdrop blur (Haze)
 * can replace it later without touching either. Today it is a tint only; native has no cheap backdrop blur.
 */
fun Modifier.glass(tint: Color, shape: Shape = RectangleShape): Modifier = background(tint, shape)
