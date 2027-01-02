package com.qala.app

import androidx.compose.animation.EnterExitState
import androidx.compose.ui.draw.drawWithContent
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.qala.design.LocalHaze
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.qala.app.run.RunState
import com.qala.app.settings.SettingsSection
import com.qala.app.skip.SkipSheet
import com.qala.app.today.Destination
import com.qala.app.today.TodayLoad
import com.qala.app.today.TodayUiState
import com.qala.app.today.todayLoad
import com.qala.app.workout.FlowBackdrop
import com.qala.app.workout.HandOver
import com.qala.app.workout.HandOverCurve
import com.qala.app.workout.HandOverVeil
import com.qala.app.workout.GrainOverlay
import com.qala.data.model.AppearanceSettings
import com.qala.data.model.ThemeMode
import com.qala.design.ContentMaxWidth
import com.qala.design.LocalBarClearance
import com.qala.design.LocalSheetCover
import com.qala.design.NavShade
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaTestFamily
import com.qala.design.QalaTheme
import com.qala.design.TabBar
import com.qala.design.TabBarHeight
import com.qala.design.TabItem
import com.qala.design.animationsEnabled
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    QalaTheme(dark) {
        // The back stack, with Today always at its root. NavDisplay keeps each entry's saved state (scroll, Plan's day) while it is under another.
        val backStack = rememberNavBackStack(Route.Today)
        val stack = backStack.routes
        val current = { backStack.routes }
        SystemBars(dark, overFilm = stack.top == Route.Today)
        val handOver = remember { HandOver() }
        // The tab bar's glass blurs what is marked for it: every other screen whole, and on Today only the sheet, as the film under it is a SurfaceView.
        val pageHaze = rememberHazeState()
        val todayHaze = rememberHazeState()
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

        OpenRunInProgress(backStack)
        OpenRequestedRoute(backStack)
        TimerAlerts(backStack)

        val use24h = DateFormat.is24HourFormat(context)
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
            // With animations off a move is one clean cut: the screen being left stops drawing at once, so no frame shows two through each other.
            // Drawing only, never a layer: Today's film is under it.
            val moving = LocalNavAnimatedContentScope.current.transition
            val gone = Modifier.drawWithContent { if (motion || moving.targetState == EnterExitState.Visible) drawContent() }
            if (route == Route.Today) {
                val scroll = rememberScrollState()
                Box(gone.fillMaxSize().semantics { if (ui.skip.open) hideFromAccessibility() }) {       // the skip sheet is modal: the screen behind it is not reachable
                    CompositionLocalProvider(LocalHaze provides todayHaze) {
                        screen(Route.Today, scroll)
                        tabBar(Modifier.align(Alignment.BottomCenter))
                    }
                }
            } else {
                Box(gone) { PageFrame(route, backStack, handOver, covered = { ui.skip.open }) { screen(route, it) } }
            }
        }
        // An outdoor run's map has the whole screen.
        val outdoorRun = rememberFromRun { (it as? RunState.Active)?.run?.indoor == false }

        CompositionLocalProvider(LocalSheetCover provides coverBar, LocalPush provides { navigate(current().push(it)) }) {
            Box(Modifier.fillMaxSize().background(Qala.colors.bg), contentAlignment = Alignment.TopCenter) {
                // Not on Today: a source is drawn through a layer of its own, and Today's film needs to punch through to the window.
                Box(Modifier.fillMaxSize().then(if (stack.top != Route.Today) Modifier.hazeSource(pageHaze).background(Qala.colors.bg) else Modifier), contentAlignment = Alignment.TopCenter) {
                    FlowBackdrop(visible = { current().top.onWash })
                    NavDisplay(
                        backStack = backStack,
                        modifier = Modifier.fillMaxSize(),
                        onBack = { if (!handOver.running) current().back()?.let(navigate) },
                        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                        transitionSpec = { routeTransition(initialState.route, targetState.route, pop = false, motion) },
                        popTransitionSpec = { routeTransition(initialState.route, targetState.route, pop = true, motion) },
                        predictivePopTransitionSpec = { routeTransition(initialState.route, targetState.route, pop = true, motion) },
                        entryProvider = { key -> NavEntry(key, metadata = mapOf(RouteMeta to key)) { entryContent(it as Route) } },
                    )
                }
                // Back into Today is the veil's, not the display's: a gesture that slid the screen away would show Today's controls through the wash
                // (the film is behind the window), so this handler, registered after the display's, takes the gesture and the screen stays put until it commits.
                BackHandler(enabled = stack.size == 2) { if (!handOver.running) current().back()?.let(navigate) }
                if (stack.top != Route.Today && !stack.hidesBar && !(stack.top == Route.Run && outdoorRun) && sheets == 0) {
                    CompositionLocalProvider(LocalHaze provides pageHaze) {
                        tabBar(Modifier.align(Alignment.BottomCenter).semantics { if (ui.skip.open) hideFromAccessibility() })
                    }
                }
                // Change on Settings' Training status opens the same sheet over Settings.
                if (stack.top == Route.Today || stack.top == Route.Settings) SkipSheet(ui.skip, Modifier.zIndex(3f))
                // Not over a sheet, which reaches the bottom itself. The outdoor run's light map sets dark system icons and wants no shade.
                if (!(stack.top == Route.Run && outdoorRun) && sheets == 0) NavShade(Modifier.align(Alignment.BottomCenter).zIndex(9f))
                if (stack.top != Route.Today) GrainOverlay(Modifier.zIndex(9.5f))
                HandOverVeil(handOver, Modifier.zIndex(10f))
            }
        }
    }
}

/** How far content rises as it arrives in the hand-over's second half. */
private val HandOverRise = 20.dp

/**
 * Every screen but Today, in the capped column, with the hand-over's rise and its own bar clearance. It owns the scroll state, which is
 * saveable, so the entry keeps its scroll position under another and across a rotation. [covered] is whether the skip sheet is up: it is
 * modal, so the screen behind it is not reachable.
 */
@Composable
private fun PageFrame(route: Route, backStack: NavBackStack<NavKey>, handOver: HandOver, covered: () -> Boolean, content: @Composable (ScrollState) -> Unit) {
    // Whether this entry has a bar is settled when it arrives, from the entry under it, so one that is leaving does not jump as the stack changes.
    val noBar = remember(route) {
        Snapshot.withoutReadObservation {
            val stack = backStack.routes
            val at = stack.indexOf(route)
            at >= 0 && stack.hidesBarAt(at)
        }
    }
    // The note, the coach's composer and the starting weights stay above the keyboard.
    val typing = route == Route.CheckIn || route == Route.Coach || route == Route.PlanPicker || route == Route.RunPlanPicker
    // The tab bar floats over the screen and paints nothing behind it, so each screen scrolls clear of it by this much: its zone plus the
    // navigation inset, and nothing where there is no bar (those screens handle the inset themselves) or a keyboard is up. The keyboard's
    // height changes on every frame of its slide, so only whether it is up is read.
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val keyboardUp by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    val barRoom = TabBarHeight + with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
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
                .then(if (typing) Modifier.imePadding() else Modifier)
                .semantics { if (covered()) hideFromAccessibility() },
        ) {
            CompositionLocalProvider(LocalBarClearance provides if (noBar || keyboardUp) 0.dp else barRoom) {
                val scroll = rememberScrollState()
                Box(Modifier.weight(1f).fillMaxWidth()) { content(scroll) }
            }
        }
    }
}
