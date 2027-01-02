package com.qala.app

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.IntOffset
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene

/** `--ease` from the web (DESIGN 7.15), the curve the rest of the app's motion uses. */
private val Ease = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

/** The metadata key under which an entry carries its [Route], so a transition can read the screens it moves between. */
internal const val RouteMeta = "route"

internal val Scene<NavKey>.route: Route get() = entries.last().metadata.getValue(RouteMeta) as Route

/**
 * A move between two screens. Both slide sideways, edge to edge, over the wash that stays put: a push brings the new screen in from the right and
 * Back sends it out that way again, and a tab comes from the side it sits on in the bar. Nothing fades, so two screens are never seen through each
 * other. A move into or out of Today is a plain swap: the veil does that work, since Today's film is a SurfaceView and nothing over it may be an
 * alpha layer. That includes a back gesture into Today: sliding the screen away showed Today's controls over the bare wash (the film is behind the
 * window, under the wash), so the gesture shows nothing and commits into the veil. With animations off every move is a swap.
 */
internal fun routeTransition(from: Route, to: Route, pop: Boolean, motion: Boolean): ContentTransform {
    // No size transform: both screens fill the same box, and the default one would clip it for nothing.
    fun move(enter: EnterTransition, exit: ExitTransition) = ContentTransform(enter, exit, sizeTransform = null)
    if (!motion || from == Route.Today || to == Route.Today) return move(EnterTransition.None, ExitTransition.None)
    val back = if (from in Route.tabs && to in Route.tabs) Route.tabs.indexOf(to) < Route.tabs.indexOf(from) else pop
    val way = if (back) -1 else 1
    val spec = tween<IntOffset>(280, easing = Ease)
    return move(slideInHorizontally(spec) { way * it }, slideOutHorizontally(spec) { -way * it })
}
