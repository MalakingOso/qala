package com.qala.app.workout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.exercise.ExerciseRef
import com.qala.app.rememberAskForNotifications
import com.qala.data.program.VacationProgram
import com.qala.design.FlowBottomBar
import com.qala.design.FlowIconButton
import com.qala.design.FlowRail
import com.qala.design.GlassButton
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaSheet
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.SecondaryButton
import com.qala.design.Wash
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The workout (DESIGN 7.5, DECISIONS U5 and U18): one exercise at a time, swiped between or jumped to from the segments
 * or the All exercises grid, each set a row you can tap, the selected one open with weight and reps steppers, the AMRAP flag and
 * the one RPE strip, and Log set pinned under it. Logging opens Rest. The workout itself lives in the container's
 * [WorkoutStore], so leaving this screen and coming back, or rotating, loses nothing.
 *
 * [day] is today's program day, null while Today is still loading. [onRest] pushes the Rest screen; [onBack] goes to
 * Today, whether the workout was finished or only left.
 */
@Composable
fun WorkoutScreen(day: Int?, onBack: () -> Unit, onRest: () -> Unit, onAllExercises: () -> Unit, onWarmup: () -> Unit = {}, onFinished: () -> Unit = onBack, onExercise: (ExerciseRef) -> Unit = {}, vacation: Boolean = false) {
    val container = LocalAppContainer.current
    val store = container.workout
    val all by store.state.collectAsState()
    var opened by remember { mutableStateOf<Opened?>(null) }
    // The first workout asks to be allowed to say when a rest is over while the app is in the background (D34, S46).
    val askForNotifications = rememberAskForNotifications()
    LaunchedEffect(day, vacation) {
        // Once per visit: a finished or discarded workout picked from Plan changes [day] back to today's, which must not open a new one.
        if (day != null && opened == null) {
            opened = store.open(day, vacation = vacation)
            store.clearSaveError()
            // A workout logged for a day that is over has no rests to announce, so it asks for nothing.
            if (opened == Opened.Ready && store.state.value?.backdatedMs == null) askForNotifications()
        }
    }
    val state = all?.takeIf { it.day == day && (it.programId == VacationProgram.ID) == vacation }

    KeepScreenOn()
    Column(Modifier.fillMaxSize()) {
        when {
            state != null -> WorkoutBody(state, store, onBack, onRest, onAllExercises, onWarmup, onFinished, onExercise)
            opened == Opened.NoDay -> Notice("Nothing to lift today", "The program has no exercise for this day.", onBack)
            else -> Notice("Getting your workout ready", null, onBack)
        }
    }
}

@Composable
private fun Notice(title: String, detail: String?, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        FlowIconButton(QalaIcons.ChevronLeft, "Back", onBack)
        Spacer(Modifier.height(20.dp))
        QalaText(title, Modifier.semantics { heading() }, QalaType.stageTitle, Wash.Text)
        if (detail != null) QalaText(detail, Modifier.padding(top = 8.dp), QalaType.hint, Wash.Text2)
    }
}

@Composable
private fun WorkoutBody(state: WorkoutState, store: WorkoutStore, onBack: () -> Unit, onRest: () -> Unit, onAllExercises: () -> Unit, onWarmup: () -> Unit, onFinished: () -> Unit, onExercise: (ExerciseRef) -> Unit) {
    val container = LocalAppContainer.current
    var finishOpen by rememberSaveable { mutableStateOf(false) }
    var addOpen by rememberSaveable { mutableStateOf(false) }
    var swapOpen by rememberSaveable { mutableStateOf(false) }

    // Not saved: a restored page would be read back as a swipe and undo a jump made from another screen.
    val pages by rememberUpdatedState(state.exercises.size)
    val pager = remember { PagerState(state.current) { pages } }
    // The model is the truth: a jump (Prev, Next, a segment, the next set after a log) moves the pager; a swipe that
    // settles moves the model. Only the settled page is read back, so the two never chase each other.
    LaunchedEffect(state.current) { if (pager.currentPage != state.current) pager.animateScrollToPage(state.current) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page -> if (page != store.state.value?.current) store.show(page) }
    }

    val plates by store.plateHints.collectAsState()
    val gym by store.gym.collectAsState()
    val saved by store.saved.collectAsState()
    val handoff by store.handoff.collectAsState()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().semantics { if (finishOpen || addOpen || swapOpen) hideFromAccessibility() }) {
            Header(
                state = state,
                onBack = onBack,
                onAllExercises = onAllExercises,
                onWarmup = onWarmup,
                onFinish = { finishOpen = true },
                modifier = Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
            Row(Modifier.weight(1f).fillMaxWidth()) {
                // The rail replaces the segments and Prev/Next (S49): node 0 is the warm-up, node i the exercise i - 1. A drag along it steps one exercise.
                FlowRail(
                    flowNodes(state, hourglass = false),
                    Modifier.fillMaxHeight().padding(top = 8.dp),
                    onPick = { i -> if (i == 0) onWarmup() else store.show(i - 1) },
                    onStep = { delta -> store.show((state.current + delta).coerceIn(0, state.exercises.lastIndex)) },
                    fill = store.railFill(state.startedAtMs),
                )
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    key = { it },
                ) { page ->
                    ExercisePage(state, page, store, plates, gym, saved, onRest, onInfo = { ex -> onExercise(ExerciseRef(ex.exerciseId, ex.equipment)) }, onSwap = { swapOpen = true })
                }
            }
            FlowBottomBar(onWash = true) {
                // Inside a superset this says for a moment where the log just went: "Now · Bicep Curl".
                handoff?.let { QalaText(it, Modifier.padding(bottom = 8.dp).fillMaxWidth(), Wash.Small, Wash.Cream, TextAlign.Center, maxLines = 1) }
                PrimaryButton(
                    state.logLabel(),
                    onClick = {
                        if (state.allDone && state.selectedSet?.done == true) {
                            finishOpen = true
                        } else {
                            when (store.log()) {
                                AfterLog.Rest -> onRest()
                                AfterLog.Finish -> finishOpen = true
                                AfterLog.Stay, AfterLog.Next, AfterLog.Saved -> {}
                            }
                        }
                    },
                    large = true,
                    icon = QalaIcons.Check,
                )
            }
        }
        FinishSheet(
            open = finishOpen,
            state = state,
            onClose = { finishOpen = false },
            onFinish = {
                finishOpen = false
                // The container's scope, not the screen's: going back leaves this screen, and a save must not be cancelled half way.
                container.scope.launch { store.finish() }
                if (state.backdatedMs != null) onBack() else onFinished()
            },
            onLeave = {
                finishOpen = false
                store.discard()
                onBack()
            },
            onAdd = { addOpen = true },
        )
        AddExerciseSheet(open = addOpen, onClose = { addOpen = false }, onAdded = { addOpen = false; finishOpen = false })
        SwapSheet(open = swapOpen, index = state.current, state = state, onClose = { swapOpen = false }, onSwapped = { swapOpen = false })
    }
}

// ---- head ----

@Composable
private fun Header(
    state: WorkoutState,
    onBack: () -> Unit,
    onAllExercises: () -> Unit,
    onWarmup: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // One row: the way back to the warm-up is a button here, not a row of its own, so the card of sets has the height. The program's name is on
    // Today; here the day and the time in are what fit beside three buttons.
    Column(modifier) {
        WashHead("Workout", headLine(state), onBack) {
            GlassButton(onWarmup, icon = QalaIcons.HeartPulse, description = "Warm-up")
            GlassButton(onAllExercises, icon = QalaIcons.LayoutGrid, description = "All exercises")
            GlassButton(onFinish, icon = QalaIcons.Check, description = "Finish workout")
        }
    }
}

/**
 * "Day 1 · 24:10 in". The clock is read here and not in [WorkoutBody], so a tick recomposes the head and nothing under it. A lift logged for a
 * day that is over says so instead of running a clock, so it cannot be taken for today's.
 */
@Composable
private fun headLine(state: WorkoutState): String {
    if (state.backdatedMs != null) {
        return "${state.dayName} · logging ${Instant.ofEpochMilli(state.backdatedMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d"))}"
    }
    val now by rememberNow(LocalAppContainer.current.env.clock, state.startedAtMs)
    return "${state.dayName} · ${formatClock(((now - state.startedAtMs) / 1000).toInt())} in"
}

// ---- finishing ----

@Composable
private fun FinishSheet(open: Boolean, state: WorkoutState, onClose: () -> Unit, onFinish: () -> Unit, onLeave: () -> Unit, onAdd: () -> Unit) {
    val none = state.loggedSets == 0
    QalaSheet(
        open = open,
        title = if (none) "Leave the workout?" else "Finish workout?",
        onClose = onClose,
        footer = {
            if (none) {
                PrimaryButton("Leave without saving", onLeave)
            } else {
                PrimaryButton("Finish workout", onFinish, large = true, icon = QalaIcons.Check)
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Add exercise", onAdd)
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Keep lifting", onClose)
        },
    ) {
        val left = state.totalSets - state.loggedSets
        QalaText(
            when {
                none -> "Nothing is logged yet, so there is nothing to save. Leaving drops this workout; Today will offer it again."
                left == 0 -> "All ${state.totalSets} sets are logged. The program moves on to its next session."
                else -> "${state.loggedSets} of ${state.totalSets} sets are logged. The $left you skipped are not counted, and the program moves on to its next session."
            },
            Modifier.padding(bottom = 12.dp),
            QalaType.body,
            Qala.colors.fg,
        )
    }
}
