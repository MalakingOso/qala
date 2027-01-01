package com.qala.app

import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.qala.app.run.RunState
import com.qala.app.workout.Alerts
import com.qala.app.workout.AppVisibility
import com.qala.app.workout.WorkoutEvent

/* What moves the shell, or buzzes, without a tap on a screen. Each is its own composable, so what it watches recomposes it and not the shell. */

/** A run that is recording or waiting on its Summary opens its screen once, when the app comes up with it. */
@Composable
internal fun OpenRunInProgress(backStack: NavBackStack<NavKey>) {
    val hasRun = rememberFromRun { it !is RunState.Idle }
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(hasRun) {
        if (hasRun && !opened) {
            opened = true
            if (backStack.routes.top != Route.Run) backStack.replaceWith(backStack.routes.push(Route.Run))
        }
    }
}

/** What [read] says about the run in progress. The run's state changes with every fix and heartbeat, so the caller only hears of a new answer. */
@Composable
internal fun rememberFromRun(read: (RunState) -> Boolean): Boolean {
    val state = LocalAppContainer.current.runRecording.state.collectAsState()
    val answer by remember(state) { derivedStateOf { read(state.value) } }
    return answer
}

/**
 * A tapped workout notification opens Rest while one is still counting down, else the workout (or its warm-up, before the lifting began).
 * It waits for the stored draft to be taken up, so after a killed process it still knows where to go.
 */
@Composable
internal fun OpenRequestedRoute(backStack: NavBackStack<NavKey>) {
    val container = LocalAppContainer.current
    val requested by container.pendingRoute.collectAsState()
    LaunchedEffect(requested) {
        when (requested) {
            Route.Workout -> {
                container.workout.awaitLoaded()
                val open = container.workout.state.value
                backStack.replaceWith(
                    when {
                        open == null -> RootStack
                        open.rest?.timer?.isUp(container.env.clock.nowMs()) == false -> listOf(Route.Today, Route.Workout, Route.Rest)
                        !open.liftStarted -> listOf(Route.Today, Route.WarmUp)
                        else -> listOf(Route.Today, Route.Workout)
                    },
                )
            }
            Route.Run -> backStack.replaceWith(listOf(Route.Today, Route.Run))
            else -> {}
        }
        if (requested != null) container.pendingRoute.value = null
    }
}

/**
 * The timers answer to the whole app, not to Rest: the warning buzzes and ticks, the end buzzes. Only from Rest does the end move
 * the shell, to the workout with the next set open; any other screen stays put (S69). The rest stays in the draft until that set is
 * logged, which counts the time past the end as rest (S52), but no screen shows it.
 */
@Composable
internal fun TimerAlerts(backStack: NavBackStack<NavKey>) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val alerts by rememberUpdatedState(remember(context, haptic) { Alerts(context, haptic) })
    LaunchedEffect(container) {
        container.workout.events.collect { event ->
            if (!AppVisibility.visible) return@collect
            val rest = container.workout.gym.value.rest
            when (event) {
                is WorkoutEvent.RestWarning -> alerts.warn(rest.warnChime)
                is WorkoutEvent.CardioOver -> alerts.over(rest.alert, rest.startChime)
                is WorkoutEvent.RestOver -> {
                    alerts.over(rest.alert, rest.startChime)
                    if (backStack.routes.top == Route.Rest) {
                        event.next?.let { container.workout.show(it.exercise, it.set) }
                        backStack.replaceWith(listOf(Route.Today, Route.Workout))
                    }
                }
            }
        }
    }
}

/** The status and navigation bars are transparent. Their icons are dark on the paper, light on the night theme, and light above Today's film. */
@Composable
internal fun SystemBars(dark: Boolean, overFilm: Boolean) {
    var context = LocalContext.current
    while (context is ContextWrapper && context !is ComponentActivity) context = context.baseContext
    val activity = context as? ComponentActivity ?: return
    SideEffect {
        val light = SystemBarStyle.dark(AndroidColor.TRANSPARENT)          // "dark" names the background, so its icons are light
        val inked = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = if (dark || overFilm) light else inked, navigationBarStyle = if (dark) light else inked)
    }
}
