package com.qala.app

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.qala.app.exercise.ExerciseRef
import com.qala.app.today.Destination
import kotlinx.serialization.Serializable

/**
 * The places the shell can show. Five are tabs; History, Settings, the plan picker, check-in, the lifting flow (warm-up, workout, rest,
 * all exercises, an exercise's own screen) and the run stub are pushed over a tab. Each is a key on the shell's back stack (Navigation 3),
 * so an exercise carries the lift it shows, and the stack, not a pair of fields beside the route, says where Back goes.
 */
@Serializable
sealed interface Route : NavKey {
    @Serializable data object Today : Route
    @Serializable data object Plan : Route
    @Serializable data object Body : Route
    @Serializable data object Progress : Route
    @Serializable data object Coach : Route
    @Serializable data object History : Route
    /** History with the lifts left out: the saved runs. */
    @Serializable data object Runs : Route
    @Serializable data object Settings : Route
    @Serializable data object Plates : Route
    @Serializable data object PlanPicker : Route
    @Serializable data object RunPlanPicker : Route
    @Serializable data object AllExercises : Route
    @Serializable data class Exercise(val ref: ExerciseRef) : Route
    @Serializable data class RunDetail(val id: String) : Route
    @Serializable data class LiftDetail(val id: String) : Route
    /** One page of Settings by itself ([com.qala.app.settings.SettingsSection]'s name), for a button that points at it: Back returns to where it was. */
    @Serializable data class SettingsPage(val section: String) : Route
    @Serializable data object CheckIn : Route
    @Serializable data object WarmUp : Route
    @Serializable data object Workout : Route
    @Serializable data object Rest : Route
    @Serializable data object Run : Route
    @Serializable data object SessionComplete : Route

    companion object {
        val tabs: List<Route> = listOf(Today, Plan, Body, Progress, Coach)
    }
}

val Route.isPushed: Boolean
    get() = when (this) {
        Route.History, Route.Runs, Route.Settings, Route.Plates, Route.PlanPicker, Route.RunPlanPicker, Route.CheckIn, Route.WarmUp, Route.Workout, Route.Rest, Route.Run, Route.SessionComplete, Route.AllExercises, is Route.Exercise, is Route.RunDetail, is Route.LiftDetail, is Route.SettingsPage -> true
        else -> false
    }

/**
 * The lifting flow. It drops the tab bar: a thumb mid-set should not hit Plan, and the screens want the height. Back
 * and the screens' own buttons are the ways out. All exercises is the flow's zoom-out, so it is part of it.
 */
val Route.isFocus: Boolean
    get() = this == Route.WarmUp || this == Route.Workout || this == Route.Rest || this == Route.AllExercises

/**
 * The routes that sit on the frosted still (S49, S51): every one but Today, whose film is its own ground. The shell paints the wash behind
 * them, full bleed, and each screen lays its own scrim and its content over it.
 */
val Route.onWash: Boolean
    get() = this != Route.Today

/** The tab to highlight: the one the screen showing was opened from. */
val List<Route>.tab: Route get() = lastOrNull { it in Route.tabs } ?: Route.Today

/** The back stack when the app opens, and the root every other stack sits on: Today is always its first entry. */
val RootStack: List<Route> = listOf(Route.Today)

/**
 * The shell's back stack as plain lists, so the rules are testable without Compose. A tab is [Today] or [Today, tab]; everything else is
 * pushed over what is showing, and Back drops the last entry.
 */
fun selectTab(tab: Route): List<Route> = if (tab == Route.Today) RootStack else listOf(Route.Today, tab)

/**
 * Pushes [screen]. One already on the stack is returned to rather than stacked twice (Warm-up from the workout, Start back to it; All exercises
 * or Rest jumping to the workout; Plates, Edit plates and Settings), and the workout, started from the warm-up or the grid that was opened
 * before it, replaces them so Back from it goes home and not to a warm-up already done.
 */
fun List<Route>.push(screen: Route): List<Route> {
    val at = indexOf(screen)
    return when {
        at >= 0 -> take(at + 1)
        screen == Route.Workout -> dropLastWhile { it == Route.WarmUp || it == Route.AllExercises } + screen
        else -> this + screen
    }
}

/** Opens [Route] over the screen showing, for a button too deep to be handed a callback (a map's message, a card's row). */
val LocalPush = staticCompositionLocalOf<(Route) -> Unit> { {} }

/** The stack after Back, or null at the root (Today), where Back leaves the app. */
fun List<Route>.back(): List<Route>? = if (size > 1) dropLast(1) else null

/**
 * The stack when a workout is finished: the lifting flow is done with, so the summary replaces it and Back goes to where the workout was
 * started from. Leaving the workout under the summary would reopen a fresh draft when Back brought it up again.
 */
fun List<Route>.finish(): List<Route> = dropLastWhile { it.isFocus || it is Route.Exercise } + Route.SessionComplete

/**
 * Where a Today button leads. The stage stubs are pushed over Today, so Back (or a stub's Mark done) comes home to
 * it; Plan and Body are tabs, and Settings is pushed over whatever tab is showing.
 */
fun List<Route>.go(to: Destination): List<Route> = when (to) {
    Destination.CheckIn -> push(Route.CheckIn)
    Destination.WarmUp -> push(Route.WarmUp)
    Destination.Workout -> push(Route.Workout)
    Destination.Run -> push(Route.Run)
    Destination.Plan -> selectTab(Route.Plan)
    Destination.RunPlanPicker -> push(Route.RunPlanPicker)
    Destination.Body -> selectTab(Route.Body)
    Destination.Settings -> push(Route.Settings)
    Destination.History -> push(Route.History)
    Destination.Progress -> selectTab(Route.Progress)
    Destination.Skip -> this          // opens the skip sheet over Today: the shell handles it, nothing navigates
}

/** The back stack as the plain list the rules here work on. */
val NavBackStack<NavKey>.routes: List<Route> get() = map { it as Route }

/** The screen showing. */
val List<Route>.top: Route get() = last()

/** Whether the entry at [index] has no tab bar: the lifting flow, and an exercise's screen opened from it. */
fun List<Route>.hidesBarAt(index: Int): Boolean = this[index].isFocus || (this[index] is Route.Exercise && getOrNull(index - 1)?.isFocus == true)

/** Whether the tab bar is dropped on the screen showing. */
val List<Route>.hidesBar: Boolean get() = hidesBarAt(lastIndex)

/**
 * Makes the stack [next]. The entries both share at the bottom stay as they are, so they keep their identity (and their saved state), the stack is
 * never empty on the way, and the display sees one change.
 */
fun NavBackStack<NavKey>.replaceWith(next: List<Route>) {
    Snapshot.withMutableSnapshot {
        var keep = 0
        while (keep < size && keep < next.size && this[keep] == next[keep]) keep++
        while (size > keep) removeAt(lastIndex)
        addAll(next.drop(keep))
    }
}
