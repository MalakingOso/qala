package com.qala.app.workout

import com.qala.design.LocalTitleFamily
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.exercise.ExerciseRef
import com.qala.app.plates.LoadedSleeve
import com.qala.app.plates.PlateFace
import com.qala.app.rememberAskForNotifications
import com.qala.data.core.PlateEntry
import com.qala.data.model.WeightUnit
import com.qala.data.program.VacationProgram
import com.qala.design.Card
import com.qala.design.FlowBottomBar
import com.qala.design.FlowIconButton
import com.qala.design.FlowRail
import com.qala.design.GlassButton
import com.qala.design.GroupLabel
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaSheet
import com.qala.design.QalaText
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.ScalePicker
import com.qala.design.SecondaryButton
import com.qala.design.Stepper
import com.qala.design.Wash
import com.qala.design.WashCard
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** The RPE strip's cells, in half steps (DESIGN 7.5). */
private val RpeValues = listOf(7.0, 7.5, 8.0, 8.5, 9.0, 9.5, 10.0)

/** What an RPE means in reps left in the tank, under the strip once one is picked. */
private fun rpeMeaning(rpe: Double): String = when (rpe) {
    10.0 -> "no reps left"
    9.5 -> "maybe one more rep"
    9.0 -> "one in the tank"
    8.5 -> "one or two in the tank"
    8.0 -> "two in the tank"
    7.5 -> "two or three in the tank"
    else -> "three in the tank"
}

/**
 * The workout (DESIGN 7.5, DECISIONS U5 and U18): one exercise at a time, swiped between or jumped to from the segments
 * or the All exercises grid, each set a row you can tap, the selected one open with weight and reps steppers, the AMRAP flag and
 * the one RPE strip, and Log set pinned under it. Logging opens Rest. The workout itself lives in the container's
 * [com.qala.app.workout.WorkoutStore], so leaving this screen and coming back, or rotating, loses nothing.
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
        QalaText(title, Modifier.semantics { heading() }, QalaType.stageTitle, Qala.colors.fg)
        if (detail != null) QalaText(detail, Modifier.padding(top = 8.dp), QalaType.hint, Qala.colors.fgMuted)
    }
}

@Composable
private fun WorkoutBody(state: WorkoutState, store: WorkoutStore, onBack: () -> Unit, onRest: () -> Unit, onAllExercises: () -> Unit, onWarmup: () -> Unit, onFinished: () -> Unit, onExercise: (ExerciseRef) -> Unit) {
    val container = LocalAppContainer.current
    val c = Qala.colors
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

    val now by rememberNow(container.env.clock, state.startedAtMs)
    val plates by store.plateHints.collectAsState()
    val gym by store.gym.collectAsState()
    val saved by store.saved.collectAsState()
    val handoff by store.handoff.collectAsState()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().semantics { if (finishOpen || addOpen || swapOpen) hideFromAccessibility() }) {
            Header(
                state = state,
                elapsedSec = ((now - state.startedAtMs) / 1000).toInt(),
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
                    ExercisePage(state, page, store, plates, gym.rest.showPlates, gym.plates.plates, saved, manualRest = !gym.rest.auto, onRest = onRest, onInfo = { ex -> onExercise(ExerciseRef(ex.exerciseId, ex.equipment)) }, onSwap = { swapOpen = true }, restPill = state.rest?.let { rest -> { RestPill(rest, container.env.clock, onRest) } })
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
    elapsedSec: Int,
    onBack: () -> Unit,
    onAllExercises: () -> Unit,
    onWarmup: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // One row: the way back to the warm-up is a button here, not a row of its own, so the card of sets has the height. The program's name is on
    // Today; here the day and the time in are what fit beside three buttons.
    Column(modifier) {
        // A lift logged for a day that is over says so instead of running a clock, so it cannot be taken for today's.
        val sub = state.backdatedMs?.let { "${state.dayName} · logging ${java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))}" }
            ?: "${state.dayName} · ${formatClock(elapsedSec)} in"
        WashHead("Workout", sub, onBack) {
            GlassButton(onWarmup, icon = QalaIcons.Bike, description = "Warm-up")
            GlassButton(onAllExercises, icon = QalaIcons.LayoutGrid, description = "All exercises")
            GlassButton(onFinish, icon = QalaIcons.Check, description = "Finish workout")
        }
    }
}

/** An hourglass over "1:42" counting down: opens Rest. It is gone at zero, when the rest ends itself (S52). It sits at the right of the exercise's name, one tap from every set (S46). */
@Composable
private fun RestPill(rest: RestState, clock: com.qala.data.repo.DeviceClock, onClick: () -> Unit) {
    val now by rememberNow(clock, rest.startedAtMs)
    val timer = rest.timer
    if (timer.isUp(now)) return
    val shape = RoundedCornerShape(QalaTokens.radius)
    Column(
        Modifier
            .width(RestPillWidth)
            .heightIn(min = RestPillHeight)
            .clickable(role = Role.Button, onClickLabel = "Open the rest", onClick = onClick)
            .background(Color(24, 14, 8, 140), shape)
            .border(QalaTokens.borderWidth, Wash.Cream, shape)
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Rest, ${timer.remainingSec(now)} seconds left" },
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        QalaIcon(QalaIcons.Hourglass, null, size = 16.dp, tint = Wash.Cream)
        QalaText(formatClock(timer.remainingSec(now)), style = QalaType.log.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), color = Wash.Cream, maxLines = 1)
    }
}

private val RestPillWidth = 60.dp
private val RestPillHeight = 52.dp

/** The sizes a lift's name is tried at, largest first, with the lines each may take. */
private val LiftNameSizes = listOf(
    Wash.Title to 2,
    Wash.Title.copy(fontSize = 26.sp, lineHeight = 30.sp) to 2,
    Wash.Title.copy(fontSize = 22.sp, lineHeight = 26.sp) to 3,
)

/** The lift's name, whole: the first of [LiftNameSizes] it fits in with no word broken (S63). */
@Composable
private fun LiftName(name: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val family = LocalTitleFamily.current          // Qala Test and Faustina are not the same width
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val (style, lines) = remember(name, width, family, measurer) {
            val sizes = LiftNameSizes.map { (s, n) -> s.copy(fontFamily = family, lineBreak = LineBreak.Heading) to n }
            sizes.firstOrNull { (s, n) ->
                name.split(' ').all { measurer.measure(it, s, softWrap = false).size.width <= width } &&
                    !measurer.measure(name, s, maxLines = n, constraints = Constraints(maxWidth = width)).hasVisualOverflow
            } ?: sizes.last()
        }
        QalaText(name, Modifier.semantics { heading() }, style, Wash.Text, maxLines = lines)
    }
}

// ---- one exercise ----

@Composable
private fun ExercisePage(
    state: WorkoutState,
    page: Int,
    store: WorkoutStore,
    plates: Map<Double, PlateHint>,
    showPlates: Boolean,
    inventory: List<PlateEntry>,
    saved: SetRef?,
    manualRest: Boolean,
    onRest: () -> Unit,
    onInfo: (ExerciseState) -> Unit,
    onSwap: () -> Unit,
    restPill: (@Composable () -> Unit)?,
) {
    val ex = state.exercises[page]
    val unit = ex.unit
    val scroll = rememberScrollState()
    // While the warm-up is open its step is the open set, and it opens in place in the ramp card (below), weight and bar and all. The hero over the
    // card is the work set's weight: it comes in as the warm-up folds, so the hand-over from the last warm-up set to set 1 is one movement.
    val rampIdx = ex.rampOpen
    val isCurrent = page == state.current
    val setWeight = ex.sets.getOrNull(ex.selected)?.weight
    val setSleeve = rememberSleeve(showPlates, ex.barbell, setWeight, false, plates, inventory)
    // The name stays put (the hero of the screen); the card of sets scrolls under it. On a short page the hero is the compact one
    // (no kicker or last time, a smaller figure and sleeve), and on a window too short for even that the whole page scrolls.
    val round = state.roundOf(page)
    val pair = if (ex.superset == null) null else (listOf(page) + state.partners(page)).sorted()
    val hero: @Composable (Boolean) -> Unit = { compact ->
        if (round != null && pair != null && pair.size > 1) {
            // The orange kicker and the pair say this is a superset and not a normal set (S54).
            QalaText("SUPERSET · ROUND ${round.first} OF ${round.second}", style = Wash.Kicker, color = Wash.Cream, maxLines = 1)
        }
        // The pill's column is always left empty for it, and the row is never shorter than it, so nothing moves when a rest ends (S46).
        Row(Modifier.fillMaxWidth().heightIn(min = RestPillHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiftName(ex.name, Modifier.weight(1f))
            Box(Modifier.width(RestPillWidth)) { if (page == state.current) restPill?.invoke() }
        }
        // The tool bar (DESIGN 5c): what the lift is, and a swap while nothing of it is logged. A swap says what it stands in for.
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassButton({ onInfo(ex) }, icon = QalaIcons.Info, description = "About ${ex.name}", size = 40.dp, iconSize = 20.dp)
            if (ex.doneCount == 0) GlassButton(onSwap, icon = QalaIcons.ArrowLeftRight, description = "Swap ${ex.name}", size = 40.dp, iconSize = 20.dp, enabled = isCurrent)
            if (ex.swappedFrom != null) QalaText("for ${ex.swappedFrom}", Modifier.weight(1f), Wash.Small, Wash.Text2, maxLines = 1)
        }
        if (pair != null && pair.size > 1) {
            QalaText(
                androidx.compose.ui.text.buildAnnotatedString {
                    pair.forEachIndexed { i, at ->
                        if (i > 0) append(" ⇄ ")
                        val name = state.exercises[at].name
                        if (at == page) {
                            withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)) { append(name) }
                        } else {
                            withLink(LinkAnnotation.Clickable("partner", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) { store.show(at) }) { append(name) }
                        }
                    }
                },
                style = Wash.Small, color = Wash.Text2, maxLines = 2,
            )
        }
        // The open set's weight is the hero: big steppers and the loaded sleeve on the wash, where a thumb finds them (S49). It gives way while the warm-up is open.
        AnimatedVisibility(
            visible = rampIdx == null,
            enter = fadeIn(tween(220, delayMillis = 110)) + expandVertically(tween(300)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(240)),
        ) {
            Column {
                if (ex.lastTime != null) QalaText("Last time ${ex.lastTime}", style = Wash.Small, color = Wash.Text2, maxLines = 1)
                ex.sets.getOrNull(ex.selected)?.takeIf { !it.skipped && it.weight != null }?.let {
                    WeightHero(it.weight!!, unit, store::stepWeight, store::setWeight, interactive = isCurrent, sleeve = setSleeve, compact = compact)
                }
            }
        }
    }
    val sets: @Composable () -> Unit = {
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ex.ramps.isNotEmpty()) {
                RampCard(page, ex, rampIdx, store, isCurrent, showPlates, plates, inventory)
            }
            WashCard(contentPadding = 8.dp) {
                ex.sets.forEachIndexed { i, set ->
                    val selected = i == ex.selected && isCurrent && !set.skipped && rampIdx == null
                    SetRow(
                        number = i + 1,
                        set = set,
                        unit = unit,
                        selected = selected,
                        last = i == ex.sets.lastIndex,
                        saved = saved == SetRef(page, i),
                        onClick = { if (!set.skipped && isCurrent) store.pickSet(i) },
                        // With Automatic rest off a done set offers the rest it would have started (D34).
                        onRest = if (manualRest && set.done) ({ if (store.startRest(SetRef(page, i))) onRest() }) else null,
                        trailing = { PainToggle(set.jointPain, store::toggleJointPain) },
                    ) {
                        RepsAndRpe(set, store)
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Under about 680 dp of page the hero is the compact one, so the card of sets has the room to be seen whole; what still does not fit
        // scrolls under a fade, never under a hard edge.
        val short = maxHeight < 680.dp
        if (maxHeight >= 400.dp) {
            Column(Modifier.fillMaxSize().padding(end = 16.dp, top = 8.dp)) {
                hero(short)
                Column(Modifier.weight(1f).fillMaxWidth().fadeEdges(scroll).verticalScroll(scroll).padding(bottom = 4.dp)) { sets() }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                hero(false)
                sets()
            }
        }
    }
}

/** The plates under a weight: the answer for [weight] when there is one, else the last answer for it, so the sleeve never blanks as the weight moves. Null when plates are off or the lift has no bar. */
@Composable
private fun rememberSleeve(show: Boolean, barbell: Boolean, weight: Double?, bar: Boolean, plates: Map<Double, PlateHint>, inventory: List<PlateEntry>): SleeveView? {
    val hint = if (show && barbell && weight != null && !bar) plates[weight] else null
    var last by remember { mutableStateOf<PlateHint?>(null) }
    LaunchedEffect(hint) { if (hint != null) last = hint }
    return if (show && barbell) (if (bar) SleeveView(null, null, inventory) else SleeveView(hint, last, inventory)) else null
}

private val RampGlass = Color(24, 14, 8, 132)

/**
 * The warm-up of an exercise, one card of quiet dark glass above the work sets. Its open step opens in place: the weight with its
 * minus and plus, the loaded bar, its plates (S60). Nothing on it is ember: that is left to the log button (S67). The other steps are one line each. When the last step is ticked, or Skip is
 * tapped, the card folds to one line and the work set's weight takes the hero above it, in one movement.
 */
@Composable
private fun RampCard(page: Int, ex: ExerciseState, rampIdx: Int?, store: WorkoutStore, isCurrent: Boolean, showPlates: Boolean, plates: Map<Double, PlateHint>, inventory: List<PlateEntry>) {
    var listed by remember(page) { mutableStateOf(false) }
    val ticked = ex.ramps.count { it.done }
    val folded = rampIdx == null && !listed
    AnimatedContent(
        targetState = folded,
        transitionSpec = { (fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(120))).using(SizeTransform(clip = false)) },
        label = "warm-up card",
    ) { isFolded ->
        if (isFolded) {
            RampSummary(ticked = ticked, total = ex.ramps.size, onClick = { listed = true })
        } else {
            val shape = RoundedCornerShape(QalaTokens.radius)
            Column(Modifier.fillMaxWidth().background(RampGlass, shape).border(1.dp, Color.White.copy(alpha = 0.14f), shape).padding(8.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    QalaText(
                        "WARM-UP · " + if (rampIdx != null) "${rampIdx + 1} OF ${ex.ramps.size}" else "$ticked OF ${ex.ramps.size} TICKED",
                        Modifier.weight(1f), Wash.Kicker, Color.White.copy(alpha = 0.75f), maxLines = 1,
                    )
                    // The warm-up can be ended whole: its steps left count as done and the logger goes to the work sets.
                    if (rampIdx != null) {
                        Box(
                            Modifier.heightIn(min = 44.dp).clickable(enabled = isCurrent, role = Role.Button, onClickLabel = "Skip the rest of the warm-up") { store.finishRamp() }.padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) { QalaText("Skip", style = Wash.Small, color = Wash.Text, maxLines = 1) }
                    } else {
                        Box(Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = "Fold the warm-up sets") { listed = false }, contentAlignment = Alignment.Center) {
                            QalaIcon(QalaIcons.ChevronDown, null, size = 18.dp, tint = Wash.Text2)
                        }
                    }
                }
                ex.ramps.forEachIndexed { i, step ->
                    RampRow(
                        number = i + 1,
                        step = step,
                        open = i == rampIdx,
                        enabled = isCurrent,
                        unit = ex.unit,
                        faces = if (showPlates && ex.barbell && !step.bar) plates[step.load]?.perSide else null,
                        inventory = inventory,
                        onTick = { store.tickRamp(page, i) },
                        onPick = { store.pickRamp(i) },
                    ) {
                        val sleeve = rememberSleeve(showPlates, ex.barbell, step.load, step.bar, plates, inventory)
                        WeightHero(
                            step.load, ex.unit, store::stepRamp, store::setRampLoad,
                            interactive = isCurrent, sleeve = sleeve, compact = true, fixed = step.bar, note = if (step.bar) "Empty bar" else null,
                            figureSp = 64, sleeveDp = RampSleeveHeightDp,
                        )
                    }
                }
            }
        }
    }
}

/** The height of the bar under the open warm-up step's weight: the plates read, and the card still leaves room for the steps and the sets under it. */
private const val RampSleeveHeightDp = 72f

/**
 * One step of the ramp: "W1 · 95 lb × 5", the plates of one side as small faces, and the rest after it. The circle ticks it (and starts that
 * short rest), and again takes the tick back. Tapping the rest of the row opens it, ahead of its turn if need be, and the open step is the one
 * the log button logs: [detail] (its weight and bar) expands under its line. Nothing here is logged: no RPE, and it never reaches progression.
 */
@Composable
private fun RampRow(
    number: Int,
    step: RampSetState,
    open: Boolean,
    enabled: Boolean,
    unit: WeightUnit,
    faces: List<Double>?,
    inventory: List<PlateEntry>,
    onTick: () -> Unit,
    onPick: () -> Unit,
    detail: @Composable () -> Unit,
) {
    val c = Qala.colors
    val load = if (step.bar) "Bar" else "${formatWeight(step.load)} ${unitLabel(unit)}"
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(open) { if (open) bring.bringIntoView() }
    val shape = RoundedCornerShape(QalaTokens.radius)
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bring)
            .then(if (open) Modifier.background(Color.White.copy(alpha = 0.07f), shape).border(1.dp, Color.White.copy(alpha = 0.16f), shape).padding(horizontal = 4.dp, vertical = 2.dp) else Modifier),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .toggleable(value = step.done, enabled = enabled, role = Role.Checkbox, onValueChange = { onTick() })
                    .semantics { contentDescription = "Warm-up set $number, $load times ${step.reps}, rest ${formatClock(step.restSec)}" + if (step.done) ", done" else "" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .background(if (step.done) c.progressFill else Color.Transparent, CircleShape)
                        .border(QalaTokens.borderWidth, if (step.done) c.progressFill else if (open) Wash.Sand else Wash.Text2, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (step.done) QalaIcon(QalaIcons.Check, null, size = 12.dp, tint = Color.White)
                }
            }
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clickable(enabled = enabled && !step.done && !open, role = Role.Button, onClickLabel = "Open warm-up set $number", onClick = onPick),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = if (open) "W$number · ${step.reps} ${if (step.reps == 1) "rep" else "reps"}" else "W$number $load × ${step.reps}"
                QalaText(label, style = QalaType.log.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), color = if (step.done) Wash.Text2 else Wash.Text, maxLines = 1)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!open && faces != null) faces.forEach { PlateFace(it, inventory, RampFaceDp) }
                }
                QalaText("rest ${formatClock(step.restSec)}", Modifier.padding(end = 6.dp), QalaType.hint.copy(fontSize = 11.sp, lineHeight = 14.sp), Wash.Text2, maxLines = 1)
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(200, delayMillis = 60)) + expandVertically(tween(260)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(220)),
        ) {
            Column(Modifier.padding(bottom = 6.dp)) { detail() }
        }
    }
}

/** The folded warm-up: one line saying how much of it was done, which opens it. */
@Composable
private fun RampSummary(ticked: Int, total: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(QalaTokens.radius)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(RampGlass, shape)
            .border(QalaTokens.borderWidth, Wash.Text2.copy(alpha = 0.4f), shape)
            .clickable(role = Role.Button, onClickLabel = "Show the warm-up sets", onClick = onClick)
            .padding(horizontal = 10.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Warm-up sets, $ticked of $total ticked" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = Wash.Text2)
        QalaText("Warm-up sets", style = QalaType.log.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), color = Wash.Text, maxLines = 1)
        QalaText("$ticked of $total ticked", Modifier.weight(1f), QalaType.hint.copy(fontSize = 11.sp, lineHeight = 14.sp), Wash.Text2, TextAlign.End, maxLines = 1)
    }
}

/** The height of a plate face on a ramp row, small enough that a row stays a single line of weight and a line of plates. */
private const val RampFaceDp = 16f

/**
 * One set of the exercise as a row, the progress of the exercise (DECISIONS U18): a number or a check, the prescription,
 * what was done once it is, and a "Saved" check for a moment after an edit of it was kept. A set a grind dropped is struck out
 * and one it lowered says so. The selected row opens into the logger ([logger]).
 */
@Composable
private fun SetRow(
    number: Int,
    set: SetState,
    unit: WeightUnit,
    selected: Boolean,
    last: Boolean,
    saved: Boolean,
    onClick: () -> Unit,
    onRest: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
    logger: @Composable () -> Unit,
) {
    val c = Qala.colors
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) bring.bringIntoView() }
    // A set still to do shows the load it is at now (lowered after a grind, or changed by the lifter, whose change carries to the sets after it);
    // the program's own number stays in the saved record for the scripts, and shows as the target once the set is done.
    val shownWeight = if (set.adjusted || !set.done) set.weight else set.targetWeight
    val target = (if (shownWeight != null) "${formatWeight(shownWeight)} ${unitLabel(unit)} × " else "") + repsTarget(set.targetReps, set.minReps, set.amrap)
    val targetPlain = (if (shownWeight != null) "${formatWeight(shownWeight)} × " else "") + repsTarget(set.targetReps, set.minReps, set.amrap)
    val done = if (set.done) (if (set.weight != null) "${formatWeight(set.weight)} × " else "") + formatWeight(set.reps) + (set.rpe?.let { " @ ${formatWeight(it)}" } ?: "") else null
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bring)
            .drawBehind { if (!last) drawRect(c.border, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) },
    ) {
        // The outline of the open row is on the outer row, so what sits at its right (the joint-pain flag) is inside it but is not part of the row's own tap.
        Row(Modifier.fillMaxWidth().then(if (selected) Modifier.border(QalaTokens.borderWidth, c.fg, RoundedCornerShape(QalaTokens.radiusMd)) else Modifier), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                // The open row keeps the 44 dp touch height; the others are a little shorter so a five-set card fits under the weight, and are as wide as the card.
                .heightIn(min = if (selected) 44.dp else 40.dp)
                .clickable(enabled = !set.skipped, role = Role.Button, onClickLabel = "Go to set $number", onClick = onClick)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Set $number, " + (if (set.skipped) "dropped after a grind" else if (done != null) "done, $done" else target) + if (set.amrap) ", as many reps as you can" else ""
                    this.selected = selected
                }
                // The open row is outlined in ember, as the open node of the rail is filled with it.
                .then(if (selected) Modifier.padding(start = 6.dp) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .background(if (set.done) c.progressFill else androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                    .border(QalaTokens.borderWidth, if (set.done) c.progressFill else if (selected) c.fg else c.borderStrong, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (set.done) QalaIcon(QalaIcons.Check, null, size = 16.dp, tint = androidx.compose.ui.graphics.Color.White)
                else QalaText("$number", style = QalaType.button.copy(fontSize = 12.sp, lineHeight = 14.sp), color = if (selected) c.fg else c.fgSecondary)
            }
            Column(Modifier.weight(1f)) {
                QalaText(
                    if (set.skipped) "Set $number · dropped" else "Set $number · " + (done ?: target),
                    style = QalaType.log.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal),
                    color = if ((set.done && !selected) || set.skipped) c.fgMuted else c.fg,
                    maxLines = 1,
                )
                // The target is a second line only when what was done differs from it ("205 × 3" is the same as "205 lb × 3").
                if (set.done && done != null && done.substringBefore(" @") != targetPlain) QalaText("target $target", style = QalaType.hint.copy(fontSize = 11.5.sp, lineHeight = 15.sp), color = c.fgMuted, maxLines = 1)
                if (set.adjusted && !set.done) QalaText("lowered after a grind", style = QalaType.hint.copy(fontSize = 11.5.sp, lineHeight = 15.sp), color = c.accent, maxLines = 1)
            }
            AnimatedVisibility(visible = saved, enter = fadeIn(), exit = fadeOut()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    QalaIcon(QalaIcons.Check, null, size = 14.dp, tint = c.progress)
                    QalaText("Saved", style = QalaType.hint.copy(fontSize = 12.sp, lineHeight = 16.sp), color = c.progress, maxLines = 1)
                }
            }
            if (set.amrap) {
                QalaText("AMRAP", Modifier.border(QalaTokens.borderWidth, c.accent, RoundedCornerShape(QalaTokens.radius)).padding(horizontal = 6.dp, vertical = 2.dp), QalaType.groupLabel.copy(fontSize = 10.sp), c.accent, maxLines = 1)
            }
        }
        if (selected) trailing?.invoke() else Spacer(Modifier.width(0.dp))
        }
        if (onRest != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.End) {
                SecondaryButton("Rest", onRest, Modifier.semantics { contentDescription = "Start rest after set $number" }, small = true, icon = QalaIcons.Hourglass)
            }
        }
        if (selected) Column(Modifier.padding(top = 6.dp, bottom = 10.dp)) { logger() }
    }
}

/**
 * The open set's weight on the wash: a glass minus and plus either side of the 76 sp figure, the loaded sleeve under it and the numbers of
 * its plates under that. The sleeve has a fixed height and the numbers a fixed line, reserved even before the plate math has answered, so
 * stepping the weight moves the plates and nothing else (S46). [interactive] is off for a page that is not the open one, so a neighbour
 * seen mid-swipe cannot change the open exercise's weight.
 */
@Composable
private fun WeightHero(weight: Double, unit: WeightUnit, onStep: (Int) -> Unit, onSet: (Double) -> Unit, interactive: Boolean, sleeve: SleeveView?, compact: Boolean = false, fixed: Boolean = false, note: String? = null, figureSp: Int? = null, sleeveDp: Float? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // The empty bar of a warm-up has no weight to move: no steppers, and the figure cannot be typed into.
            if (fixed) Spacer(Modifier.size(48.dp)) else GlassButton({ onStep(-1) }, icon = QalaIcons.Minus, description = "Less weight", size = 48.dp, iconSize = 26.dp, enabled = interactive && weight > 0)
            Row(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Weight, ${formatWeight(weight)} ${unitLabel(unit)}" },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom,
            ) {
                WeightFigure(
                    weight,
                    QalaType.figure.copy(fontSize = (figureSp ?: if (compact) 60 else 76).sp, lineHeight = ((figureSp ?: if (compact) 60 else 76) - 6).sp, letterSpacing = (-0.02).em, fontFeatureSettings = "tnum, lnum", shadow = Wash.TextShadow),
                    enabled = interactive && !fixed,
                    onSet = onSet,
                )
                QalaText(unitLabel(unit), Modifier.padding(bottom = 8.dp), Wash.Small.copy(fontSize = 15.sp), Wash.Text2, maxLines = 1)
            }
            if (fixed) Spacer(Modifier.size(48.dp)) else GlassButton({ onStep(1) }, icon = QalaIcons.Plus, description = "More weight", size = 48.dp, iconSize = 26.dp, enabled = interactive)
        }
        if (sleeve != null) {
            val shown = sleeve.now ?: sleeve.last
            // A short stub of bar: the plates are the point here, not the bar they sit on.
            LoadedSleeve(shown?.perSide.orEmpty(), sleeve.inventory, Modifier.fillMaxWidth().padding(top = 2.dp), (sleeveDp ?: if (compact) CompactSleeveHeightDp else SleeveHeightDp).dp, barLength = 56.dp, floorColor = Color(0, 0, 0, 56))
            // The numbers of the plates on the sleeve: this weight's when they are known, the last ones until they are.
            QalaText(
                when {
                    note != null -> note
                    sleeve.now != null -> plateLine(weight, sleeve.now)
                    shown != null -> shown.shorthand
                    else -> ""
                },
                Modifier.fillMaxWidth().heightIn(min = 22.dp),
                Wash.Small,
                Wash.Text2,
                TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

/**
 * The weight figure, which is also the box to type it into: a tap turns it into a text field with the number selected, so typing replaces it,
 * and Done (or a tap elsewhere) keeps what was typed. Anything that is not a number leaves the weight as it was. A faint rule under the
 * figure says it can be tapped, and turns ember while it is being typed in. The minus and plus beside it stay for a nudge.
 */
@Composable
private fun RowScope.WeightFigure(weight: Double, style: TextStyle, enabled: Boolean, onSet: (Double) -> Unit) {
    var editing by remember(enabled) { mutableStateOf(false) }          // a page that stops being the open one stops being typed in
    val rule = if (editing) Wash.Ember else Wash.Text2.copy(alpha = 0.45f)
    val underline = Modifier.drawBehind {
        val y = size.height - 1.dp.toPx()
        drawLine(rule, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
    }
    if (!editing) {
        QalaText(
            formatWeight(weight),
            Modifier.then(underline).clickable(enabled = enabled, role = Role.Button, onClickLabel = "Type the weight") { editing = true },
            style,
            Wash.Text,
            maxLines = 1,
        )
        return
    }
    val shown = formatWeight(weight)
    var text by remember { mutableStateOf(TextFieldValue(shown, TextRange(0, shown.length))) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun commit() {
        editing = false
        text.text.replace(',', '.').toDoubleOrNull()?.let(onSet)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        value = text,
        onValueChange = { v -> if (v.text.length <= 6 && v.text.all { it.isDigit() || it == '.' || it == ',' }) text = v },
        modifier = Modifier
            .weight(1f)          // the room between the minus and the unit, so a typed "227.5" is never cut off at the left
            .then(underline)
            .focusRequester(focus)
            .onFocusChanged {
                if (it.isFocused) focused = true
                else if (focused && editing) commit()
            }
            .semantics { contentDescription = "Weight, type a number" },
        textStyle = style.copy(fontSize = if (text.text.length >= 5) style.fontSize * 0.85f else style.fontSize, color = Wash.Text, textAlign = TextAlign.Center),
        singleLine = true,
        cursorBrush = SolidColor(Wash.Ember),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
    )
}

/** The plates under the weight figure: the answer for this weight when there is one, else the last answer, and the inventory the colours come from. */
private class SleeveView(val now: PlateHint?, val last: PlateHint?, val inventory: List<PlateEntry>)

/**
 * The open set's editor, under its row in the card: reps on one line, then the RPE line (what the pick means, or what is asked), then the strip. It is as short as it can be, because the card of sets has to fit under the weight on a phone.
 */
@Composable
private fun RepsAndRpe(set: SetState, store: WorkoutStore) {
    val c = Qala.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.bgRecessed, RoundedCornerShape(QalaTokens.radiusMd))
            .border(QalaTokens.borderWidth, c.border, RoundedCornerShape(QalaTokens.radiusMd))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Stepper(
            label = if (set.amrap) "Reps (as many as you can)" else "Reps",
            value = formatWeight(set.reps),
            onStep = { store.stepReps(it) },
            decreaseDescription = "Fewer reps",
            increaseDescription = "More reps",
            canDecrease = set.reps > 1,
            inlineLabel = "Reps",
        )
        QalaText(
            when {
                set.rpe != null -> "RPE ${formatWeight(set.rpe)} · ${rpeMeaning(set.rpe)}"
                set.targetRpe != null -> "RPE · target ${formatWeight(set.targetRpe)}, optional"
                else -> "RPE · optional"
            },
            Modifier.padding(start = 4.dp, top = 4.dp),
            QalaType.hint.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
            if (set.rpe != null) c.fg else c.fgMuted,
            maxLines = 1,
        )
        ScalePicker(
            labels = RpeValues.map { formatWeight(it) },
            selected = RpeValues.indexOf(set.rpe).takeIf { it >= 0 },
            onPick = { store.pickRpe(RpeValues[it]) },
            groupLabel = "RPE",
            describe = { "RPE ${formatWeight(RpeValues[it])}, ${rpeMeaning(RpeValues[it])}" },
            cellHeight = 44.dp,
            fontSize = 13.sp,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
}

/** The sleeve under the weight figure: tall enough for a full 45 lb plate to read, the same height whatever is on it. */
private const val SleeveHeightDp = 96f

/** The same, on a short page, where the weight still has to share the screen with the card. */
private const val CompactSleeveHeightDp = 48f

/** The joint-pain flag (DECISIONS U18): it flags the set on the saved record. A 44 dp square at the right of the open set's row; ember when flagged. */
@Composable
private fun PainToggle(flagged: Boolean, onClick: () -> Unit) {
    val c = Qala.colors
    Box(
        Modifier
            .size(44.dp)
            .clickable(role = Role.Switch, onClickLabel = "Flag this set as painful", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Joint pain on this set" + if (flagged) ", flagged" else ""; selected = flagged },
        contentAlignment = Alignment.Center,
    ) {
        QalaIcon(QalaIcons.TriangleAlert, null, size = 20.dp, tint = if (flagged) c.accent else c.fgMuted)
    }
}

/**
 * Fades the top and bottom of a scrolling region to nothing as far as it can still scroll that way, so content passing under the edge dissolves
 * instead of being cut by a line. At rest the top is untouched, and a region that does not scroll shows no fade at all.
 */
private fun Modifier.fadeEdges(scroll: ScrollState, length: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val len = length.toPx()
        val top = (scroll.value / len).coerceIn(0f, 1f)
        val bottom = ((scroll.maxValue - scroll.value) / len).coerceIn(0f, 1f)
        if (top > 0f) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 1f - top), Color.Black), startY = 0f, endY = len),
                size = Size(size.width, len),
                blendMode = BlendMode.DstIn,
            )
        }
        if (bottom > 0f) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - bottom)), startY = size.height - len, endY = size.height),
                topLeft = Offset(0f, size.height - len),
                size = Size(size.width, len),
                blendMode = BlendMode.DstIn,
            )
        }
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
