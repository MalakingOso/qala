package com.qala.app

import com.qala.design.LocalSheetCover
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import com.qala.app.settings.SettingsSection
import com.qala.app.workout.Alerts
import com.qala.app.workout.AppVisibility
import com.qala.app.workout.FlowBackdrop
import com.qala.app.workout.HandOver
import com.qala.app.workout.HandOverCurve
import com.qala.app.workout.HandOverVeil
import com.qala.app.workout.WorkoutEvent
import com.qala.app.run.RunState
import com.qala.app.skip.SkipSheet
import com.qala.app.today.Destination
import com.qala.app.today.TodayLoad
import com.qala.app.today.TodayUiState
import com.qala.app.today.todayLoad
import com.qala.data.model.AppearanceSettings
import com.qala.data.model.ThemeMode
import com.qala.data.model.TitleFont
import com.qala.design.ContentMaxWidth
import com.qala.design.FaustinaFamily
import com.qala.design.LocalBarClearance
import com.qala.design.TabBarHeight
import com.qala.design.QalaTestFamily
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaTheme
import com.qala.design.TabBar
import com.qala.design.TabItem
import com.qala.design.animationsEnabled
import kotlinx.coroutines.launch

private val TabItems = mapOf(
    Route.Today to TabItem("Today", QalaIcons.Sun),
    Route.Plan to TabItem("Plan", QalaIcons.CalendarRange),
    Route.Body to TabItem("Body", QalaIcons.Activity),
    Route.Progress to TabItem("Progress", QalaIcons.TrendingUp),
    Route.Coach to TabItem("Coach", QalaIcons.MessageSquareText),
)

/**
 * The shell: one screen over a tab bar, with the window's fixed layers on top. Content is capped at 560 dp. Each route
 * gets a [Box] to fill, so a screen can host layers that do not scroll (Today's rail and pinned head) beside its own
 * scroll column, and the shell hands it the [ScrollState] it owns. The brand bar is the screen's to place, since on
 * Today it scrolls away with the content.
 *
 * No move is a cut. A move into or out of Today (a push out of it, Back to it, a tab to or from it) hands over under a softened still (S49, S51):
 * the still fades in over the screen, the shell swaps under it, and it fades out as the new screen's content comes in. Today's film is a
 * SurfaceView, so nothing above it may be an alpha layer, and that is why these moves go under a veil instead of crossing. Every other move
 * (Workout to Rest, Settings to Plates, tab to tab, and Back from each) is an [AnimatedContent] over the stationary wash: only the content
 * moves. [animate] overrides whether system animations are on (a test sets it); the default reads the system, and with them off every move
 * is a plain swap.
 */
@Composable
fun QalaApp(animate: Boolean? = null) {
    val container = LocalAppContainer.current
    // Settings' Appearance: Light, Dark or System, and the face of the titles. Light and Qala Test until the stored choice has been read.
    val look by remember(container) { container.settings.gym.map { it.appearance }.distinctUntilChanged() }.collectAsState(initial = AppearanceSettings())
    val dark = when (look.theme) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    QalaTheme(dark, if (look.titleFont == TitleFont.Faustina) FaustinaFamily else QalaTestFamily) {
        // The back stack, with Today always at its root. NavDisplay keeps each entry's saved state (scroll, Plan's day) while it is under another.
        val backStack = rememberNavBackStack(Route.Today)
        val stack = backStack.map { it as Route }
        val current = { backStack.map { it as Route } }
        SystemBars()
        val handOver = remember { HandOver() }
        val scope = rememberCoroutineScope()
        // How many sheets are up inside a screen: the tab bar would draw over them, so it steps aside.
        var sheets by remember { mutableStateOf(0) }
        val coverBar = remember { { change: Int -> sheets += change } }
        val context = LocalContext.current
        val motion = animate ?: animationsEnabled(context)
        // The one way the user moves the shell. A move across Today goes under the veil, quicker unless it is a push out of Today into a flow;
        // anything else is left to the content transition. Only if the shell is still where it started when the veil is whole: a notification or
        // a rest ending may have moved it meanwhile.
        val navigate: (List<Route>) -> Unit = { next ->
            val from = current().top
            when {
                next == current() || handOver.running -> {}
                (from == Route.Today) != (next.top == Route.Today) && motion ->
                    scope.launch {
                        val half = if (from == Route.Today && next.top.isPushed) HandOver.HalfMs else HandOver.QuickHalfMs
                        handOver.run(half) { if (current().top == from) backStack.replaceWith(next) }
                    }
                else -> backStack.replaceWith(next)
            }
        }

        // A run that is recording or waiting on its Summary opens its screen once, when the app comes up with it.
        val runState by container.runRecording.state.collectAsState()
        var runOpened by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(runState !is RunState.Idle) {
            if (runState !is RunState.Idle && !runOpened) {
                runOpened = true
                if (current().top != Route.Run) backStack.replaceWith(current().push(Route.Run))
            }
        }

        // A tapped workout notification opens Rest while one is still counting down, else the workout (or its warm-up, before the lifting began).
        // It waits for the stored draft to be taken up, so after a killed process it still knows where to go.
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

        // The timers answer to the whole app, not to Rest: the warning buzzes and ticks, the end buzzes. Only from Rest does the end move
        // the shell, to the workout with the next set open; any other screen stays put (S69). The rest stays in the draft until that set is
        // logged, which counts the time past the end as rest (S52), but no screen shows it.
        val haptic = LocalHapticFeedback.current
        val alerts = remember(context, haptic) { Alerts(context, haptic) }
        val alertSetting by container.workout.gym.collectAsState()
        val restNow by rememberUpdatedState(alertSetting.rest)
        LaunchedEffect(container) {
            container.workout.events.collect { event ->
                if (!AppVisibility.visible) return@collect
                when (event) {
                    is WorkoutEvent.RestWarning -> alerts.warn(restNow.warnChime)
                    is WorkoutEvent.CardioOver -> alerts.over(restNow.alert, restNow.startChime)
                    is WorkoutEvent.RestOver -> {
                        alerts.over(restNow.alert, restNow.startChime)
                        if (current().top == Route.Rest) {
                            event.next?.let { container.workout.show(it.exercise, it.set) }
                            backStack.replaceWith(listOf(Route.Today, Route.Workout))
                        }
                    }
                }
            }
        }

        val use24h = DateFormat.is24HourFormat(LocalContext.current)
        val snapshot by container.engine.snapshot.collectAsState()
        val resume by container.workout.hasDraft.collectAsState()
        val resumeWarmup by container.workout.resumeAtWarmup.collectAsState()
        val isVacationDraft by container.workout.isVacationDraft.collectAsState()
        val today = remember(snapshot, use24h, resume, resumeWarmup, isVacationDraft) { todayLoad(snapshot, use24h, resume, resumeWarmup, isVacationDraft) }
        val ui = remember { TodayUiState() }
        LaunchedEffect(stack.top) { if (stack.top != Route.Today) ui.reset() }

        // The shell's one call for the route's screen; each entry gets a Box to fill, and the scroll state it owns.
        val screen: @Composable (Route, ScrollState) -> Unit = { route, scroll ->
            Screen(
                route = route,
                scroll = scroll,
                today = today,
                snapshot = snapshot,
                ui = ui,
                onGo = { to ->
                    when {
                        handOver.running -> {}                  // a second tap during the hand-over is ignored
                        to == Destination.Skip -> (today as? TodayLoad.Ready)?.let { ui.skip.show(it.model.skip) }
                        else -> navigate(current().go(to))
                    }
                },
                // Only the screen the shell is on can go back: one that is still leaving (a Rest that ended itself, in the exit transition) must not pop the workout it left to.
                onBack = { if (current().top == route) current().back()?.let(navigate) },
                onPlates = { navigate(current().push(Route.Plates)) },
                onEditPlates = { navigate(current().push(Route.SettingsPage(SettingsSection.Plates.name))) },
                onToday = { navigate(RootStack) },
                onPush = { navigate(current().push(it)) },
                onFinished = { navigate(current().finish()) },
                onExercise = { navigate(current().push(Route.Exercise(it))) },
            )
        }
        val tabBar: @Composable (Modifier) -> Unit = { modifier ->
            TabBar(
                items = Route.tabs.map { TabItems.getValue(it) },
                selectedIndex = Route.tabs.indexOf(stack.tab),
                onSelect = { navigate(selectTab(Route.tabs[it])) },
                modifier = modifier,
            )
        }

        // One entry's screen. Today is full window: the film runs under the status bar and the tab bar, and the tab bar is dark glass over it.
        // Every other screen sits in the capped column, with the hand-over's rise and its own bar clearance.
        val entryContent: @Composable (Route) -> Unit = { route ->
            if (route == Route.Today) {
                val scroll = rememberScrollState()
                Box(Modifier.fillMaxSize().semantics { if (ui.skip.open) hideFromAccessibility() }) {       // the skip sheet is modal: the screen behind it is not reachable
                    screen(Route.Today, scroll)
                    tabBar(Modifier.align(Alignment.BottomCenter))
                }
            } else {
                // Whether this entry has a bar is settled when it arrives, from the entry under it, so one that is leaving does not jump as the stack changes.
                val noBar = remember(route) { Snapshot.withoutReadObservation { current().let { s -> s.indexOf(route).let { i -> i >= 0 && s.hidesBarAt(i) } } } }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxSize()
                            // The screen's content comes in as the second half of the hand-over runs, rising a little as it does; read in the layer, so a frame of it recomposes nothing.
                            .graphicsLayer {
                                val c = HandOverCurve.content(handOver.progress)
                                alpha = c
                                translationY = (1f - c) * HandOverRise.toPx()
                            }
                            .then(if (route == Route.CheckIn || route == Route.Coach || route == Route.PlanPicker || route == Route.RunPlanPicker) Modifier.imePadding() else Modifier)      // the note, the coach's composer and the starting weights stay above the keyboard
                            .semantics { if (ui.skip.open) hideFromAccessibility() },                        // the skip sheet is modal: the screen behind it is not reachable
                    ) {
                        // The tab bar floats over the screen and paints nothing behind it, so each screen scrolls clear of it by this much: its zone plus the
                        // navigation inset, and nothing where the lifting flow has no bar (a thumb mid-set should not land on Plan, and the screens want the height)
                        // or a keyboard is up.
                        val density = LocalDensity.current
                        val keyboardUp = WindowInsets.ime.getBottom(density) > 0
                        val barRoom = TabBarHeight + with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
                        CompositionLocalProvider(LocalBarClearance provides if (noBar || keyboardUp) 0.dp else barRoom) {
                            val scroll = rememberScrollState()          // saveable, so the entry keeps its scroll position under another and across a rotation
                            Box(Modifier.weight(1f).fillMaxWidth()) { screen(route, scroll) }
                        }
                    }
                }
            }
        }
        val density = LocalDensity.current
        val risePx = with(density) { HandOverRise.roundToPx() }

        CompositionLocalProvider(LocalSheetCover provides coverBar, LocalPush provides { navigate(current().push(it)) }) {
        Box(Modifier.fillMaxSize().background(Qala.colors.bg), contentAlignment = Alignment.TopCenter) {
            FlowBackdrop(visible = { current().top.onWash })
            NavDisplay(
                backStack = backStack,
                modifier = Modifier.fillMaxSize(),
                onBack = { if (!handOver.running) current().back()?.let(navigate) },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                transitionSpec = { routeTransition(initialState.route, targetState.route, pop = false, motion, risePx) },
                popTransitionSpec = { routeTransition(initialState.route, targetState.route, pop = true, motion, risePx) },
                predictivePopTransitionSpec = { routeTransition(initialState.route, targetState.route, pop = true, motion, risePx) },
                entryProvider = { key -> NavEntry(key, metadata = mapOf(RouteMeta to key)) { entryContent(it as Route) } },
            )
            // Back into Today is the veil's, not the display's: a gesture that slid the screen away would show Today's controls through the wash
            // (the film is behind the window), so this handler, registered after the display's, takes the gesture and the screen stays put until it commits.
            BackHandler(enabled = stack.size == 2) { if (!handOver.running) current().back()?.let(navigate) }
            // An outdoor run's map has the whole screen.
            val mapRun = stack.top == Route.Run && (runState as? RunState.Active)?.run?.indoor == false
            if (stack.top != Route.Today && !stack.hidesBar && !mapRun && sheets == 0) {
                tabBar(Modifier.align(Alignment.BottomCenter).semantics { if (ui.skip.open) hideFromAccessibility() })
            }
            // Change on Settings' Training status opens the same sheet over Settings.
            if (stack.top == Route.Today || stack.top == Route.Settings) SkipSheet(ui.skip, Modifier.zIndex(3f))
            HandOverVeil(handOver, Modifier.zIndex(10f))
        }
        }
    }
}

/** How far content rises as it arrives: in the hand-over's second half and in a push over the wash. */
private val HandOverRise = 20.dp

/** `--ease` from the web (DESIGN 7.15), the curve the rest of the app's motion uses. */
private val Ease = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

/** The metadata key under which an entry carries its [Route], so a transition can read the screens it moves between. */
private const val RouteMeta = "route"

private val Scene<NavKey>.route: Route get() = entries.last().metadata.getValue(RouteMeta) as Route

/**
 * A move between two screens. Tab to tab crossfades; a push fades the new screen in as it rises into place over the old one, which clears
 * quickly; Back lets the old one sink away as the one under it comes up. A move into or out of Today is a plain swap: the veil does that work,
 * since Today's film is a SurfaceView and nothing over it may be an alpha layer. That includes a back gesture into Today: sliding the screen away
 * showed Today's controls over the bare wash (the film is behind the window, under the wash), so the gesture shows nothing and commits into the
 * veil. With animations off every move is a swap.
 */
private fun routeTransition(from: Route, to: Route, pop: Boolean, motion: Boolean, risePx: Int): ContentTransform {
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

/**
 * The status and navigation bars are transparent with light icons on every route, whatever the theme: Today's film and the wash under every
 * other screen are dark in both.
 */
@Composable
private fun SystemBars() {
    var context = LocalContext.current
    while (context is ContextWrapper && context !is ComponentActivity) context = context.baseContext
    val activity = context as? ComponentActivity ?: return
    SideEffect {
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }
}
