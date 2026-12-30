package com.qala.app

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene

/** `--ease` from the web (DESIGN 7.15), the curve the rest of the app's motion uses. */
private val Ease = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

/** The metadata key under which an entry carries its [Route], so a transition can read the screens it moves between. */
internal const val RouteMeta = "route"

internal val Scene<NavKey>.route: Route get() = entries.last().metadata.getValue(RouteMeta) as Route

/**
 * A move between two screens. Tab to tab crossfades; a push fades the new screen in as it rises into place over the old one, which clears
 * quickly; Back lets the old one sink away as the one under it comes up. A move into or out of Today is a plain swap: the veil does that work,
 * since Today's film is a SurfaceView and nothing over it may be an alpha layer. That includes a back gesture into Today: sliding the screen away
 * showed Today's controls over the bare wash (the film is behind the window, under the wash), so the gesture shows nothing and commits into the
 * veil. With animations off every move is a swap.
 */
internal fun routeTransition(from: Route, to: Route, pop: Boolean, motion: Boolean, risePx: Int): ContentTransform {
    // No size transform: both screens fill the same box, and the default one would clip it for nothing.
    fun move(enter: EnterTransition, exit: ExitTransition) = ContentTransform(enter, exit, sizeTransform = null)
    if (!motion) return move(EnterTransition.None, ExitTransition.None)
    return when {
        from == Route.Today || to == Route.Today -> move(EnterTransition.None, ExitTransition.None)
        from in Route.tabs && to in Route.tabs -> move(fadeIn(tween(220, easing = Ease)), fadeOut(tween(140, easing = Ease)))
        !pop ->
            move(fadeIn(tween(240, delayMillis = 60, easing = Ease)) + slideInVertically(tween<IntOffset>(300, easing = Ease)) { risePx }, fadeOut(tween(120, easing = Ease)))
        else ->
            move(fadeIn(tween(240, easing = Ease)), fadeOut(tween(180, easing = Ease)) + slideOutVertically(tween<IntOffset>(240, easing = Ease)) { risePx })
    }
}
