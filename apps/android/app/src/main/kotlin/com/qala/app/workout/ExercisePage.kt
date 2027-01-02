package com.qala.app.workout

import androidx.compose.ui.platform.LocalContext
import com.qala.design.animationsEnabled
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.wrapContentWidth
import com.qala.app.exercise.gearOf
import com.qala.data.model.BarLoad
import com.qala.design.pressed
import com.qala.design.CapsText
import com.qala.design.CircleButton
import com.qala.design.KitType
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.height
import com.qala.design.Qala
import com.qala.design.Kit
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.data.model.GymSettings
import com.qala.design.GlassButton
import com.qala.design.LocalTitleFamily
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.Wash

/** One exercise of the workout: the name and the open set's weight on the wash, over the card of its sets. */
@Composable
internal fun ExercisePage(
    state: WorkoutState,
    page: Int,
    store: WorkoutStore,
    plates: Map<BarLoad, PlateHint>,
    gym: GymSettings,
    saved: SetRef?,
    onRest: () -> Unit,
    onInfo: (ExerciseState) -> Unit,
    onSwap: () -> Unit,
) {
    val ex = state.exercises[page]
    val isCurrent = page == state.current
    val scroll = rememberScrollState()
    val sleeve = rememberSleeve(gym.rest.showPlates, ex.bar, ex.sets.getOrNull(ex.selected)?.weight, false, plates, gym.plates.plates)
    // The name stays put (the hero of the screen); the card of sets scrolls under it. On a short page the hero is the compact one
    // (a smaller figure and sleeve), and on a window too short for even that the whole page scrolls.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // On a window too short for the hero and a set the whole page scrolls; on a shorter one the figure and sleeve are the compact ones.
        val short = maxHeight < 540.dp
        if (maxHeight >= 420.dp) {
            Column(Modifier.fillMaxSize().padding(start = 4.dp, end = 12.dp, top = 8.dp)) {
                ExerciseHero(state, page, store, sleeve, short, onRest, onInfo, onSwap)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(top = 6.dp, end = 4.dp, bottom = 12.dp)) {
                    ExerciseSets(ex, page, isCurrent, store, plates, gym, saved, onRest)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 16.dp)) {
                ExerciseHero(state, page, store, sleeve, true, onRest, onInfo, onSwap)
                ExerciseSets(ex, page, isCurrent, store, plates, gym, saved, onRest)
            }
        }
    }
}

/**
 * The top of the page, on the wash: the name with the rest pill, the tool bar, the superset pair and the open set's weight. While the warm-up
 * is open its step is the open set and opens in place in the ramp card, weight and bar and all; the weight here is the work set's and comes in
 * as the warm-up folds, so the hand-over from the last warm-up set to set 1 is one movement.
 */
@Composable
private fun ExerciseHero(
    state: WorkoutState,
    page: Int,
    store: WorkoutStore,
    sleeve: SleeveView?,
    compact: Boolean,
    onRest: () -> Unit,
    onInfo: (ExerciseState) -> Unit,
    onSwap: () -> Unit,
) {
    val ex = state.exercises[page]
    val isCurrent = page == state.current
    val round = state.roundOf(page)
    val partners = state.partners(page)
    if (round != null && partners.isNotEmpty()) {
        // The red kicker and the pair say this is a superset and not a normal set (S54).
        QalaText("SUPERSET · ROUND ${round.first} OF ${round.second}", style = KitType.mono(11f, FontWeight.Medium), color = Kit.Red, maxLines = 1)
    }
    // `.q-namerow`: the name, and at its right the rest that is running.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        LiftName(ex.name, Modifier.weight(1f))
        if (isCurrent && state.rest != null) RestPill(state.rest, onRest)
    }
    // `.q-tools`: what the lift is, a swap while nothing of it is logged, and the superset pair beside them.
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(QalaIcons.Info, "About ${ex.name}", { onInfo(ex) }, size = 36.dp)
        if (ex.doneCount == 0) CircleButton(QalaIcons.ArrowLeftRight, "Swap ${ex.name}", onSwap, size = 36.dp, enabled = isCurrent)
        if (ex.swappedFrom != null) QalaText("for ${ex.swappedFrom}", Modifier.weight(1f), KitType.mono(12f), Qala.colors.fgMuted, maxLines = 1)
        if (partners.isNotEmpty()) SupersetNames(state, page, (partners + page).sorted(), onPick = { store.show(it) }, modifier = Modifier.weight(1f))
    }
    // The open set's weight is the hero: big steppers and the loaded sleeve, where a thumb finds them (S49). It gives way while the warm-up is open.
    AnimatedVisibility(
        visible = ex.rampOpen == null,
        enter = fadeIn(tween(220, delayMillis = 110)) + expandVertically(tween(300)),
        exit = fadeOut(tween(100)) + shrinkVertically(tween(240)),
    ) {
        Column {
            LastTime(ex)
            val weight = ex.sets.getOrNull(ex.selected)?.takeIf { !it.skipped }?.weight
            if (weight != null) WeightHero(weight, ex.unit, store::stepWeight, store::setWeight, interactive = isCurrent, sleeve = sleeve, gear = gearOf(ex.equipment), compact = compact)
        }
    }
}

/**
 * `.q-last` and `.q-stair`: what was lifted last time and by how much today's differs, and beside it, once there are two sessions to
 * compare, a bar for each recent one with today's in red.
 */
@Composable
private fun LastTime(ex: ExerciseState) {
    val c = Qala.colors
    val today = ex.sets.firstOrNull { !it.skipped }?.weight
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            QalaText(ex.lastTime?.let { "Last time $it" } ?: "First time on this lift", style = KitType.mono(11.5f), color = c.fgMuted, maxLines = 2)
            val before = ex.past.lastOrNull()
            if (ex.lastTime != null && before != null && today != null) {
                val delta = today - before
                QalaText(
                    if (delta > 0) "+${formatWeight(delta)}" else if (delta < 0) "−${formatWeight(-delta)}" else "same",
                    style = KitType.title(20, 1f), color = Kit.Red, maxLines = 1,
                )
            }
        }
        if (ex.past.size < 2 || today == null) return@Row
        val weights = ex.past + today
        val lo = weights.min()
        val span = (weights.max() - lo).takeIf { it > 0 } ?: 1.0
        val grey = c.fg.copy(alpha = 0.26f)
        Row(
            Modifier.semantics(mergeDescendants = true) { contentDescription = "Recent sessions and today: " + weights.joinToString { formatWeight(it) } },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            weights.forEachIndexed { i, w ->
                Column(Modifier.width(22.dp).clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
                    QalaText(formatWeight(w), Modifier.wrapContentWidth(unbounded = true), KitType.mono(8.5f, line = 1.3f), c.fgMuted, maxLines = 1)
                    Box(Modifier.fillMaxWidth().height((12 + 30 * (w - lo) / span).dp).background(if (i == weights.lastIndex) Kit.Red else grey))
                }
            }
        }
    }
}

/** "Lateral Raise ⇄ Bicep Curl": the exercises of the superset in the day's order, this page's in bold and the others links to theirs. */
@Composable
private fun SupersetNames(state: WorkoutState, page: Int, members: List<Int>, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val ink = Qala.colors.fg
    QalaText(
        buildAnnotatedString {
            members.forEachIndexed { i, at ->
                if (i > 0) append(" ⇄ ")
                val name = state.exercises[at].name
                if (at == page) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = ink)) { append(name) }
                } else {
                    withLink(LinkAnnotation.Clickable("partner", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) { onPick(at) }) { append(name) }
                }
            }
        },
        modifier, KitType.mono(11.5f, line = 1.25f), Qala.colors.fgMuted, maxLines = 2,
    )
}

/** How much of the card before and after shows beside the one on the belt, and the least a set's card stands, so that nothing jumps. */
private val BeltPeek = 26.dp
private val SetCardHeight = 192.dp

/** A swipe on the belt only ever moves between sets: what it cannot use at either end stops here and never turns the page to another exercise. */
private val KeepSwipe = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = Offset(available.x, 0f)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(available.x, 0f)
}

/**
 * The sets on a belt (S82): the warm-up card first when the exercise has one, then one set to a card, the next and the last peeking in at the
 * sides, and a dot for each under it. The card that settles in the middle is the set the logger is on, and the logger moving (a log, a skipped
 * warm-up) moves the belt.
 */
@Composable
private fun ExerciseSets(
    ex: ExerciseState,
    page: Int,
    isCurrent: Boolean,
    store: WorkoutStore,
    plates: Map<BarLoad, PlateHint>,
    gym: GymSettings,
    saved: SetRef?,
    onRest: () -> Unit,
) {
    val rampIdx = ex.rampOpen
    val bests = remember(ex) { ex.newBests() }
    val first = if (ex.ramps.isEmpty()) 0 else 1
    val count = first + ex.sets.size
    val target = if (rampIdx != null) 0 else first + ex.selected
    val belt = rememberPagerState(target) { count }
    // Only once the screen has arrived, so that coming back from Rest the belt is seen to slide from the logged set to the next.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val motion = animationsEnabled(LocalContext.current)
    LaunchedEffect(target, lifecycle) {
        // With animations off it is simply there, before the screen is seen.
        if (!motion) belt.scrollToPage(target) else lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { if (belt.currentPage != target) belt.animateScrollToPage(target) }
    }
    val now by rememberUpdatedState(ex)
    val mine by rememberUpdatedState(isCurrent)
    val shown by rememberUpdatedState(target)
    // The first value is where the belt was left, not a swipe.
    LaunchedEffect(belt) {
        snapshotFlow { belt.settledPage }.drop(1).collect { at ->
            if (!mine || at == shown) return@collect
            if (at >= first) {
                if (now.sets.getOrNull(at - first)?.skipped == false) store.pickSet(at - first)
            } else {
                now.ramps.indexOfFirst { !it.done }.takeIf { it >= 0 }?.let(store::pickRamp)
            }
        }
    }
    val scope = rememberCoroutineScope()
    Column(Modifier.nestedScroll(KeepSwipe), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        HorizontalPager(
            state = belt,
            contentPadding = PaddingValues(horizontal = BeltPeek),
            pageSpacing = 8.dp,
            // All of them are measured, so the belt is as tall as its tallest card whichever one is in the middle.
            beyondViewportPageCount = count,
            verticalAlignment = Alignment.Top,
        ) { at ->
            if (at < first) {
                RampCard(page, ex, rampIdx, store, isCurrent, gym.rest.showPlates, plates, gym.plates.plates)
            } else {
                val i = at - first
                val set = ex.sets[i]
                SetRow(
                    number = i + 1,
                    set = set,
                    unit = ex.unit,
                    selected = i == ex.selected && isCurrent && !set.skipped && rampIdx == null,
                    saved = saved == SetRef(page, i),
                    newBest = i in bests,
                    onClick = { if (!set.skipped && isCurrent) store.pickSet(i) },
                    // With Automatic rest off a done set offers the rest it would have started (D34).
                    onRest = if (!gym.rest.auto && set.done) ({ if (store.startRest(SetRef(page, i))) onRest() }) else null,
                    modifier = Modifier.heightIn(min = SetCardHeight),
                    trailing = { PainToggle(set.jointPain, store::toggleJointPain) },
                ) {
                    RepsAndRpe(set, store, ex.topReps)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(count) { at ->
                val set = ex.sets.getOrNull(at - first)
                val done = set?.done ?: ex.ramps.all { it.done }
                val open = at == belt.currentPage
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .size(30.dp)
                        .clickable(role = Role.Button) { scope.launch { belt.animateScrollToPage(at) } }
                        .semantics { contentDescription = if (set == null) "Show the warm-up" else "Show set ${at - first + 1}" },
                    contentAlignment = Alignment.Center,
                ) {
                    val fill = if (open) Kit.Red else if (done) Kit.Card else Color.Transparent
                    Box(Modifier.size(22.dp).background(fill, CircleShape).border(2.dp, if (open) Kit.Red else Kit.Card, CircleShape), contentAlignment = Alignment.Center) {
                        QalaText(
                            if (set == null) "W" else "${at - first + 1}",
                            Modifier.clearAndSetSemantics { },
                            KitType.mono(11f, FontWeight.Medium), if (open || done) Kit.Cream else Kit.Card, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** The sizes a lift's name is tried at, largest first, with the lines each may take (`.q-namerow h4`, 40 and 32 when long). */
private val LiftNameSizes = listOf(40 to 1, 32 to 2, 26 to 2, 22 to 3)

/** The lift's name in capitals, whole: the first of [LiftNameSizes] it fits in with no word broken (S63). */
@Composable
private fun LiftName(name: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val family = LocalTitleFamily.current          // measured in the face it is drawn in
    val caps = name.uppercase()
    val base = KitType.title(40, 1f).pressed()
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val (style, lines) = remember(caps, width, family, base, measurer) {
            val sizes = LiftNameSizes.map { (sp, n) -> base.copy(fontSize = sp.sp, lineHeight = sp.sp, fontFamily = family, lineBreak = LineBreak.Heading) to n }
            sizes.firstOrNull { (s, n) ->
                caps.split(' ').all { measurer.measure(it, s, softWrap = false).size.width <= width } &&
                    !measurer.measure(caps, s, maxLines = n, constraints = Constraints(maxWidth = width)).hasVisualOverflow
            } ?: sizes.last()
        }
        CapsText(name, Modifier, style, Qala.colors.fg, maxLines = lines, isHeading = true)
    }
}

/** `.q-pill`: an hourglass over "1:42" counting down, in a red frame: opens Rest. It is gone at zero, when the rest ends itself (S52). */
@Composable
private fun RestPill(rest: RestState, onClick: () -> Unit) {
    val now by rememberNow(LocalAppContainer.current.env.clock, rest.startedAtMs)
    val timer = rest.timer
    if (timer.isUp(now)) return
    Column(
        Modifier
            .clickable(role = Role.Button, onClickLabel = "Open the rest", onClick = onClick)
            .border(2.dp, Kit.Red)
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Rest, ${timer.remainingSec(now)} seconds left" },
        verticalArrangement = Arrangement.spacedBy(1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        QalaIcon(QalaIcons.Hourglass, null, size = 16.dp, tint = Kit.Red)
        QalaText(formatClock(timer.remainingSec(now)), style = KitType.mono(17f, FontWeight.Medium), color = Kit.Red, maxLines = 1)
    }
}
