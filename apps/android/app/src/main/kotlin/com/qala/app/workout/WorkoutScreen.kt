package com.qala.app.workout

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.plates.LoadedSleeve
import com.qala.app.plates.PlateFace
import com.qala.app.rememberAskForNotifications
import com.qala.data.core.PlateEntry
import com.qala.data.model.WeightUnit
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
fun WorkoutScreen(day: Int?, onBack: () -> Unit, onRest: () -> Unit, onAllExercises: () -> Unit, onWarmup: () -> Unit = {}, onFinished: () -> Unit = onBack) {
    val container = LocalAppContainer.current
    val store = container.workout
    val all by store.state.collectAsState()
    var opened by remember { mutableStateOf<Opened?>(null) }
    // The first workout asks to be allowed to say when a rest is over while the app is in the background (D34, S46).
    val askForNotifications = rememberAskForNotifications()
    LaunchedEffect(day) {
        if (day != null) {
            opened = store.open(day)
            store.clearSaveError()
            if (opened == Opened.Ready) askForNotifications()
        }
    }
    val state = all?.takeIf { it.day == day }

    KeepScreenOn()
    Column(Modifier.fillMaxSize()) {
        when {
            state != null -> WorkoutBody(state, store, onBack, onRest, onAllExercises, onWarmup, onFinished)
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
private fun WorkoutBody(state: WorkoutState, store: WorkoutStore, onBack: () -> Unit, onRest: () -> Unit, onAllExercises: () -> Unit, onWarmup: () -> Unit, onFinished: () -> Unit) {
    val container = LocalAppContainer.current
    val c = Qala.colors
    var finishOpen by rememberSaveable { mutableStateOf(false) }

    val pager = rememberPagerState(initialPage = state.current) { state.exercises.size }
    // The model is the truth: a jump (Prev, Next, a segment, the next set after a log) moves the pager; a swipe that
    // settles moves the model. Only the settled page is read back, so the two never chase each other.
    LaunchedEffect(state.current) { if (pager.currentPage != state.current) pager.animateScrollToPage(state.current) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page -> if (page != store.state.value?.current) store.show(page) }
    }

    val now by rememberNow(container.env.clock, state.startedAtMs)
    val plates by store.plateHints.collectAsState()
    val gym by store.gym.collectAsState()
    val saved by store.saved.collectAsState()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().semantics { if (finishOpen) hideFromAccessibility() }) {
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
                )
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    key = { it },
                ) { page ->
                    ExercisePage(state, page, store, plates, gym.rest.showPlates, gym.plates.plates, saved, manualRest = !gym.rest.auto, onRest = onRest, restPill = state.rest?.let { rest -> { RestPill(rest, container.env.clock, onRest) } })
                }
            }
            FlowBottomBar(onWash = true) {
                val hint = state.restHint(gym.rest.auto)
                if (hint != null) {
                    Row(Modifier.padding(bottom = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        // The hourglass is the rest: with automatic rest off there is none to show.
                        if (gym.rest.auto) QalaIcon(QalaIcons.Hourglass, null, size = 14.dp, tint = Wash.Text2)
                        QalaText(hint, Modifier.padding(start = if (gym.rest.auto) 6.dp else 0.dp), Wash.Small, Wash.Text2, maxLines = 1)
                    }
                }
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
                onFinished()
            },
            onLeave = {
                finishOpen = false
                store.discard()
                onBack()
            },
        )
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
        WashHead("Workout", "${state.dayName} · ${formatClock(elapsedSec)} in", onBack) {
            GlassButton(onWarmup, icon = QalaIcons.Bike, description = "Warm-up")
            GlassButton(onAllExercises, icon = QalaIcons.LayoutGrid, description = "All exercises")
            GlassButton(onFinish, icon = QalaIcons.Check, description = "Finish workout")
        }
    }
}

/** "Rest 1:42" counting down: opens Rest. It is gone at zero, when the rest ends itself (S52). It sits at the right of the exercise's name, one tap from every set (S46). */
@Composable
private fun RestPill(rest: RestState, clock: com.qala.data.repo.DeviceClock, onClick: () -> Unit) {
    val now by rememberNow(clock, rest.startedAtMs)
    val timer = rest.timer
    if (timer.isUp(now)) return
    val text = "Rest ${formatClock(timer.remainingSec(now))}"
    val shape = RoundedCornerShape(QalaTokens.radius)
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clickable(role = Role.Button, onClickLabel = "Open the rest", onClick = onClick)
            .background(Color(24, 14, 8, 140), shape)
            .border(QalaTokens.borderWidth, Wash.Ember, shape)
            .padding(horizontal = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Rest, ${timer.remainingSec(now)} seconds left" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QalaIcon(QalaIcons.Hourglass, null, size = 16.dp, tint = Wash.Ember)
        QalaText(text, style = QalaType.log.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium), color = Wash.Ember, maxLines = 1)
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
    restPill: (@Composable () -> Unit)?,
) {
    val ex = state.exercises[page]
    val unit = ex.unit
    val scroll = rememberScrollState()
    // The plates of the open set: the last answer stays until the next one comes, so the sleeve never blanks as the weight moves.
    val openWeight = ex.sets.getOrNull(ex.selected)?.weight
    val hint = if (showPlates && ex.barbell && openWeight != null) plates[openWeight] else null
    var lastHint by remember { mutableStateOf<PlateHint?>(null) }
    LaunchedEffect(hint) { if (hint != null) lastHint = hint }
    val sleeveView = if (showPlates && ex.barbell) SleeveView(hint, lastHint, inventory) else null
    // The name and the weight stay put (the hero of the screen); the card of sets scrolls under them. On a short page the hero is the compact one
    // (no kicker or last time, a smaller figure and sleeve), and on a window too short for even that the whole page scrolls.
    val hero: @Composable (Boolean) -> Unit = { compact ->
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            QalaText(ex.name, Modifier.weight(1f).semantics { heading() }, Wash.Title, Wash.Text, maxLines = 1)
            if (page == state.current) restPill?.invoke()
        }
        if (ex.lastTime != null) QalaText("Last time ${ex.lastTime}", style = Wash.Small, color = Wash.Text2, maxLines = 1)
        // The open set's weight is the hero: big steppers and the loaded sleeve on the wash, where a thumb finds them (S49).
        ex.sets.getOrNull(ex.selected)?.takeIf { !it.skipped && it.weight != null }?.let {
            WeightHero(it, unit, store, interactive = page == state.current, sleeve = sleeveView, compact = compact)
        }
    }
    val sets: @Composable () -> Unit = {
        WashCard(Modifier.padding(top = 4.dp), contentPadding = 8.dp) {
            if (ex.ramps.isNotEmpty()) {
                // The ramp is for before the first work set. Once one is logged it folds into a line, so the sets that are left keep the room; a tap opens it again.
                var rampsOpen by remember(page) { mutableStateOf(false) }
                if (ex.doneCount > 0 && !rampsOpen) {
                    RampSummary(ticked = ex.ramps.count { it.done }, total = ex.ramps.size, onClick = { rampsOpen = true })
                } else {
                    ex.ramps.forEachIndexed { i, step ->
                        RampRow(
                            number = i + 1,
                            step = step,
                            unit = unit,
                            faces = if (showPlates && ex.barbell && !step.bar) plates[step.load]?.perSide else null,
                            inventory = inventory,
                            onClick = { store.tickRamp(page, i) },
                        )
                    }
                }
                Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Qala.colors.border))
            }
            ex.sets.forEachIndexed { i, set ->
                val selected = i == ex.selected && page == state.current && !set.skipped
                SetRow(
                    number = i + 1,
                    set = set,
                    unit = unit,
                    selected = selected,
                    last = i == ex.sets.lastIndex,
                    saved = saved == SetRef(page, i),
                    onClick = { if (!set.skipped) store.pickSet(i) },
                    // With Automatic rest off a done set offers the rest it would have started (D34).
                    onRest = if (manualRest && set.done) ({ if (store.startRest(SetRef(page, i))) onRest() }) else null,
                    trailing = { PainToggle(set.jointPain, store::toggleJointPain) },
                ) {
                    RepsAndRpe(set, store)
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

/**
 * One step of the ramp, above the work sets and lighter than them (S46): "W1 · 95 lb × 5", the plates of one side as small faces,
 * and the rest after it. Tapping ticks it and starts that short rest; tapping again takes the tick back. Nothing here is logged:
 * no RPE, and it never reaches progression.
 */
@Composable
private fun RampRow(number: Int, step: RampSetState, unit: WeightUnit, faces: List<Double>?, inventory: List<PlateEntry>, onClick: () -> Unit) {
    val c = Qala.colors
    val load = if (step.bar) "Bar" else "${formatWeight(step.load)} ${unitLabel(unit)}"
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .toggleable(value = step.done, role = Role.Checkbox, onValueChange = { onClick() })
            .semantics(mergeDescendants = true) { contentDescription = "Warm-up set $number, $load times ${step.reps}, rest ${formatClock(step.restSec)}" + if (step.done) ", done" else "" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .background(if (step.done) c.progressFill else Color.Transparent, CircleShape)
                .border(QalaTokens.borderWidth, if (step.done) c.progressFill else c.borderStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (step.done) QalaIcon(QalaIcons.Check, null, size = 12.dp, tint = Color.White)
        }
        QalaText("W$number $load × ${step.reps}", style = QalaType.log.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), color = if (step.done) c.fgMuted else c.fgSecondary, maxLines = 1)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (faces != null) faces.forEach { PlateFace(it, inventory, RampFaceDp) }
        }
        QalaText("rest ${formatClock(step.restSec)}", style = QalaType.hint.copy(fontSize = 11.sp, lineHeight = 14.sp), color = c.fgMuted, maxLines = 1)
    }
}

/** The folded ramp: one line saying how much of it was done, which opens it. */
@Composable
private fun RampSummary(ticked: Int, total: Int, onClick: () -> Unit) {
    val c = Qala.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .clickable(role = Role.Button, onClickLabel = "Show the warm-up sets", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Warm-up sets, $ticked of $total ticked" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = c.fgMuted)
        QalaText("Warm-up sets", style = QalaType.log.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), color = c.fgSecondary, maxLines = 1)
        QalaText("$ticked of $total ticked", Modifier.weight(1f), QalaType.hint.copy(fontSize = 11.sp, lineHeight = 14.sp), c.fgMuted, TextAlign.End, maxLines = 1)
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
    // A lowered set shows the load it is now at; the program's own number stays in the saved record for the scripts.
    val shownWeight = if (set.adjusted) set.weight else set.targetWeight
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
        Row(Modifier.fillMaxWidth().then(if (selected) Modifier.border(QalaTokens.borderWidth, c.accent, RoundedCornerShape(QalaTokens.radiusMd)) else Modifier), verticalAlignment = Alignment.CenterVertically) {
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
                    .border(QalaTokens.borderWidth, if (set.done) c.progressFill else if (selected) c.accent else c.borderStrong, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (set.done) QalaIcon(QalaIcons.Check, null, size = 16.dp, tint = androidx.compose.ui.graphics.Color.White)
                else QalaText("$number", style = QalaType.button.copy(fontSize = 12.sp, lineHeight = 14.sp), color = if (selected) c.accent else c.fgSecondary)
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
private fun WeightHero(set: SetState, unit: WeightUnit, store: WorkoutStore, interactive: Boolean, sleeve: SleeveView?, compact: Boolean = false) {
    val weight = set.weight ?: return
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton({ store.stepWeight(-1) }, icon = QalaIcons.Minus, description = "Less weight", size = 48.dp, iconSize = 26.dp, enabled = interactive && weight > 0)
            Row(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Weight, ${formatWeight(weight)} ${unitLabel(unit)}" },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom,
            ) {
                WeightFigure(
                    weight,
                    QalaType.figure.copy(fontSize = if (compact) 60.sp else 76.sp, lineHeight = if (compact) 56.sp else 70.sp, letterSpacing = (-0.02).em, fontFeatureSettings = "tnum, lnum", shadow = Wash.TextShadow),
                    enabled = interactive,
                    onSet = { store.setWeight(it) },
                )
                QalaText(unitLabel(unit), Modifier.padding(bottom = 8.dp), Wash.Small.copy(fontSize = 15.sp), Wash.Text2, maxLines = 1)
            }
            GlassButton({ store.stepWeight(1) }, icon = QalaIcons.Plus, description = "More weight", size = 48.dp, iconSize = 26.dp, enabled = interactive)
        }
        if (sleeve != null) {
            val shown = sleeve.now ?: sleeve.last
            // A short stub of bar: the plates are the point here, not the bar they sit on.
            LoadedSleeve(shown?.perSide.orEmpty(), sleeve.inventory, Modifier.fillMaxWidth().padding(top = 2.dp), (if (compact) CompactSleeveHeightDp else SleeveHeightDp).dp, barLength = 56.dp, floorColor = Color(0, 0, 0, 56))
            // The numbers of the plates on the sleeve: this weight's when they are known, the last ones until they are.
            QalaText(
                when {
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
private fun FinishSheet(open: Boolean, state: WorkoutState, onClose: () -> Unit, onFinish: () -> Unit, onLeave: () -> Unit) {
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
            SecondaryButton("Keep lifting", onClose)
        },
    ) {
        val left = state.totalSets - state.loggedSets
        QalaText(
            when {
                none -> "Nothing is logged yet, so there is nothing to save. Leaving drops this workout; Today will offer it again."
                left == 0 -> "All ${state.totalSets} sets are logged. The program moves on to its next day."
                else -> "${state.loggedSets} of ${state.totalSets} sets are logged. The $left you skipped are not counted, and the program moves on to its next day."
            },
            Modifier.padding(bottom = 12.dp),
            QalaType.body,
            Qala.colors.fg,
        )
    }
}
