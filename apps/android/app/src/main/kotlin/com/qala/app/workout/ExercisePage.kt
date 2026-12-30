package com.qala.app.workout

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
import com.qala.design.WashCard
import com.qala.design.fadeEdges

/** One exercise of the workout: the name and the open set's weight on the wash, over the card of its sets. */
@Composable
internal fun ExercisePage(
    state: WorkoutState,
    page: Int,
    store: WorkoutStore,
    plates: Map<Double, PlateHint>,
    gym: GymSettings,
    saved: SetRef?,
    onRest: () -> Unit,
    onInfo: (ExerciseState) -> Unit,
    onSwap: () -> Unit,
) {
    val ex = state.exercises[page]
    val isCurrent = page == state.current
    val scroll = rememberScrollState()
    val sleeve = rememberSleeve(gym.rest.showPlates, ex.barbell, ex.sets.getOrNull(ex.selected)?.weight, false, plates, gym.plates.plates)
    // The name stays put (the hero of the screen); the card of sets scrolls under it. On a short page the hero is the compact one
    // (a smaller figure and sleeve), and on a window too short for even that the whole page scrolls.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Under about 680 dp of page the hero is the compact one, so the card of sets has the room to be seen whole; what still does not fit
        // scrolls under a fade, never under a hard edge.
        val short = maxHeight < 680.dp
        if (maxHeight >= 400.dp) {
            Column(Modifier.fillMaxSize().padding(end = 16.dp, top = 8.dp)) {
                ExerciseHero(state, page, store, sleeve, short, onRest, onInfo, onSwap)
                Column(Modifier.weight(1f).fillMaxWidth().fadeEdges(scroll).verticalScroll(scroll).padding(bottom = 4.dp)) {
                    ExerciseSets(ex, page, isCurrent, store, plates, gym, saved, onRest)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                ExerciseHero(state, page, store, sleeve, false, onRest, onInfo, onSwap)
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
        // The orange kicker and the pair say this is a superset and not a normal set (S54).
        QalaText("SUPERSET · ROUND ${round.first} OF ${round.second}", style = Wash.Kicker, color = Wash.Cream, maxLines = 1)
    }
    // The pill's column is always left empty for it, and the row is never shorter than it, so nothing moves when a rest ends (S46).
    Row(Modifier.fillMaxWidth().heightIn(min = RestPillHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LiftName(ex.name, Modifier.weight(1f))
        Box(Modifier.width(RestPillWidth)) { if (isCurrent && state.rest != null) RestPill(state.rest, onRest) }
    }
    // The tool bar (DESIGN 5c): what the lift is, and a swap while nothing of it is logged. A swap says what it stands in for.
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassButton({ onInfo(ex) }, icon = QalaIcons.Info, description = "About ${ex.name}", size = 40.dp, iconSize = 20.dp)
        if (ex.doneCount == 0) GlassButton(onSwap, icon = QalaIcons.ArrowLeftRight, description = "Swap ${ex.name}", size = 40.dp, iconSize = 20.dp, enabled = isCurrent)
        if (ex.swappedFrom != null) QalaText("for ${ex.swappedFrom}", Modifier.weight(1f), Wash.Small, Wash.Text2, maxLines = 1)
    }
    if (partners.isNotEmpty()) SupersetNames(state, page, (partners + page).sorted(), onPick = { store.show(it) })
    // The open set's weight is the hero: big steppers and the loaded sleeve on the wash, where a thumb finds them (S49). It gives way while the warm-up is open.
    AnimatedVisibility(
        visible = ex.rampOpen == null,
        enter = fadeIn(tween(220, delayMillis = 110)) + expandVertically(tween(300)),
        exit = fadeOut(tween(100)) + shrinkVertically(tween(240)),
    ) {
        Column {
            if (ex.lastTime != null) QalaText("Last time ${ex.lastTime}", style = Wash.Small, color = Wash.Text2, maxLines = 1)
            val weight = ex.sets.getOrNull(ex.selected)?.takeIf { !it.skipped }?.weight
            if (weight != null) WeightHero(weight, ex.unit, store::stepWeight, store::setWeight, interactive = isCurrent, sleeve = sleeve, compact = compact)
        }
    }
}

/** "Lateral Raise ⇄ Bicep Curl": the exercises of the superset in the day's order, this page's in bold and the others links to theirs. */
@Composable
private fun SupersetNames(state: WorkoutState, page: Int, members: List<Int>, onPick: (Int) -> Unit) {
    QalaText(
        buildAnnotatedString {
            members.forEachIndexed { i, at ->
                if (i > 0) append(" ⇄ ")
                val name = state.exercises[at].name
                if (at == page) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name) }
                } else {
                    withLink(LinkAnnotation.Clickable("partner", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) { onPick(at) }) { append(name) }
                }
            }
        },
        style = Wash.Small, color = Wash.Text2, maxLines = 2,
    )
}

/** The warm-up card, when the exercise has one, and the card of its work sets with the open one's editor in it. */
@Composable
private fun ExerciseSets(
    ex: ExerciseState,
    page: Int,
    isCurrent: Boolean,
    store: WorkoutStore,
    plates: Map<Double, PlateHint>,
    gym: GymSettings,
    saved: SetRef?,
    onRest: () -> Unit,
) {
    val rampIdx = ex.rampOpen
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ex.ramps.isNotEmpty()) {
            RampCard(page, ex, rampIdx, store, isCurrent, gym.rest.showPlates, plates, gym.plates.plates)
        }
        WashCard(contentPadding = 8.dp) {
            ex.sets.forEachIndexed { i, set ->
                SetRow(
                    number = i + 1,
                    set = set,
                    unit = ex.unit,
                    selected = i == ex.selected && isCurrent && !set.skipped && rampIdx == null,
                    last = i == ex.sets.lastIndex,
                    saved = saved == SetRef(page, i),
                    onClick = { if (!set.skipped && isCurrent) store.pickSet(i) },
                    // With Automatic rest off a done set offers the rest it would have started (D34).
                    onRest = if (!gym.rest.auto && set.done) ({ if (store.startRest(SetRef(page, i))) onRest() }) else null,
                    trailing = { PainToggle(set.jointPain, store::toggleJointPain) },
                ) {
                    RepsAndRpe(set, store)
                }
            }
        }
    }
}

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

/** An hourglass over "1:42" counting down: opens Rest. It is gone at zero, when the rest ends itself (S52). It sits at the right of the exercise's name, one tap from every set (S46). */
@Composable
private fun RestPill(rest: RestState, onClick: () -> Unit) {
    val now by rememberNow(LocalAppContainer.current.env.clock, rest.startedAtMs)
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
