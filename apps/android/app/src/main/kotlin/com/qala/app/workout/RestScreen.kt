package com.qala.app.workout

import com.qala.app.exercise.gearOf
import com.qala.app.run.Stamp
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.width
import com.qala.data.model.BarKind
import com.qala.data.model.GymSettings
import com.qala.design.Kit
import com.qala.design.CircleButton
import com.qala.design.KitRule
import com.qala.design.KitFigure
import com.qala.design.KitBox
import com.qala.design.KitType
import com.qala.design.KitHeader
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.plates.LoadedSleeve
import com.qala.data.core.AutoregAction
import com.qala.data.core.AutoregWhy
import com.qala.data.core.PlateEntry
import com.qala.data.model.WeightUnit
import com.qala.design.FlowBottomBar
import com.qala.design.FlowRail
import com.qala.design.GlassButton
import com.qala.design.GroupLabel
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.SecondaryButton
import com.qala.design.Stepper
import com.qala.design.Wash
import com.qala.design.WashCard
import com.qala.design.fadeEdges

/**
 * Rest (DESIGN 7.6, DECISIONS U18): the countdown is the screen. A ticking figure in the hero numeral face, the rest it
 * is counting off, a bar that runs down, then the next set, and the ledger of why the rest is as long as it is. Ready
 * early is the one primary and +30 s lengthens the rest. Going back, or ending it early, returns to the workout, which is
 * already on the next set.
 *
 * The rest ends itself at zero (S52): the figure only counts down, and at zero this screen goes back to the workout, also when the
 * app comes back to it after the zero passed in the background. The countdown's warning and end are not this screen's: the shell
 * answers them from any screen (S45) and moves to the workout. The rest stays in the draft past zero, unseen, until the next set is
 * logged, and the time past the end then counts as rest, less what that set took itself.
 *
 * The next set's plates come from the running rest ([RestState.perSide] and [RestState.plateInstruction], computed by the
 * store off the main thread from the Rust plate math on the bar and plates in Settings): the loaded sleeve with the per-side
 * numbers beneath it, and the change from what is on the bar ("take off 5, add 25 each side"). They are absent for a lift with no
 * plates, until the plate math has answered, and when Settings hides plates.
 */
@Composable
fun RestScreen(onBack: () -> Unit, onAllExercises: () -> Unit, onWarmup: () -> Unit) {
    val container = LocalAppContainer.current
    val store = container.workout
    val live = store.state.collectAsState().value
    // Ending the rest is what sends this screen away, and it is still seen on its way out: it goes showing the rest it had, not bare paper.
    val kept = remember { arrayOfNulls<WorkoutState>(1) }
    if (live?.rest != null) kept[0] = live
    val state = kept[0]
    val rest = state?.rest
    // No rest to show (the workout was finished, or the rest ended): back to the workout. After a killed process the stored
    // draft has to be taken up first, or the empty state of a cold start would send a tapped notification straight back.
    val loaded by produceState(false, store) { store.awaitLoaded(); value = true }
    LaunchedEffect(loaded, live?.rest == null) { if (loaded && live?.rest == null) onBack() }
    if (state == null || rest == null) return

    KeepScreenOn()
    // Read only in [RestCountdown] and for the moment it reaches zero, so a tick recomposes the figure and its bar and not the whole screen.
    val now = rememberNow(container.env.clock, rest.startedAtMs)
    val timer = rest.timer
    // Zero: the rest is over and so is this screen. Also what runs when the app comes back to Rest after the zero went by while it was away.
    val up by remember(timer) { derivedStateOf { timer.isUp(now.value) } }
    // The next set opens, also if the lifter had looked at another lift and come back here.
    LaunchedEffect(up) {
        if (up) {
            rest.next?.let { store.show(it.exercise, it.set) }
            onBack()
        }
    }

    val gym by store.gym.collectAsState()
    val from = state.restLogged()
    val next = state.restNext()
    val plates = next?.let { restPlatesView(gym.rest.showPlates, rest, it) }

    Column(Modifier.fillMaxSize()) {
        KitHeader(
            title = "Rest",
            small = from?.let { "${it.exerciseName} · ${if (it.warmup) "warm-up set" else "set"} ${it.setNumber} ${if (it.warmup) "done" else "logged"}" },
            onBack = onBack,
        ) {
            CircleButton(QalaIcons.LayoutGrid, "All exercises", onAllExercises)
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            // A tap goes to that exercise on the workout; the rest keeps running, and its pill there comes back here.
            FlowRail(
                flowNodes(state, hourglass = true),
                Modifier.fillMaxHeight().padding(top = 8.dp),
                onPick = { i ->
                    if (i == 0) {
                        onWarmup()
                    } else {
                        store.show(i - 1)
                        onBack()
                    }
                },
                fill = store.railFill(state.startedAtMs),
            )
            val scroll = rememberScrollState()
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .fadeEdges(scroll)
                    .verticalScroll(scroll)
                    .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
            ) {
                if (from != null) {
                    val reps = formatWeight(from.reps) + rpeSuffix(from.rpe)
                    val logged = if (from.weight == null && from.warmup) "Bar × $reps" else weightTimesReps(from.weight, from.unit, reps)
                    QalaText(logged, style = KitType.mono(13f, FontWeight.Medium), color = Qala.colors.fgMuted)
                }
                RestCountdown(timer, now)

                val logged = state.exercises.getOrNull(rest.logged.exercise)
                logged?.takeIf { rest.ramp == null }?.newBests()?.get(rest.logged.set)?.let { NewBestCard(logged.name, it, logged.unit) }

                if (next != null) {
                    // A superset says which round just ended: the rest after it is the plan's own timer.
                    from?.round?.let { (round, rounds) -> QalaText("ROUND $round OF $rounds DONE", Modifier.padding(bottom = 6.dp), KitType.mono(11f, FontWeight.Medium), Kit.Red, maxLines = 1) }
                    // A warm-up rest has no weight to change here: its next set is the first work set, not the warm-up step after it.
                    val lift = rest.next?.let { state.exercises.getOrNull(it.exercise) }
                    NextSetCard(next, plates, lift, gym, weightEditable = rest.ramp == null, onStep = store::stepRestWeight, modifier = Modifier)
                } else {
                    QalaText("That was the last set.", Modifier.padding(bottom = 10.dp), KitType.ui(13f), Qala.colors.fgMuted)
                }

                rest.autoreg?.let { AutoregCard(it.copy(weight = it.weight?.takeIf { w -> w == next?.weight }), next?.unit ?: WeightUnit.Lb, Modifier.padding(top = 10.dp)) }
                Ledger(rest, Modifier.padding(top = 10.dp))
            }
        }
        FlowBottomBar(onWash = true) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("+30 s", { store.addRest(30) }, Modifier.width(110.dp).height(56.dp))
                // The workout is already on the next set; ending the rest keeps what was taken and drops its alarm, and with no rest left this screen goes back.
                PrimaryButton("Ready early", store::endRest, Modifier.weight(1f), large = true)
            }
        }
    }
}

/** The ticking figure, the rest it is counting off and the bar that runs down: the part of the screen that changes every second. */
@Composable
private fun RestCountdown(timer: RestTimer, now: State<Long>) {
    val remaining = timer.remainingSec(now.value)
    QalaText(
        formatClock(remaining),
        Modifier.semantics { contentDescription = "${remaining / 60} minutes ${remaining % 60} seconds left" },
        KitType.title(120, 0.95f).copy(fontFeatureSettings = "tnum, lnum", lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)),
        Qala.colors.fg,
        maxLines = 1,
    )
    QalaText("of ${formatClock(timer.budgetSec)}", Modifier.padding(bottom = 6.dp), KitType.mono(12f, FontWeight.Medium), Qala.colors.fgMuted)
    // 24 blocks that go out one by one.
    val off = Qala.colors.fg.copy(alpha = 0.18f)
    val lit = kotlin.math.ceil(24 * timer.fraction(now.value)).toInt()
    Box(
        Modifier
            .padding(bottom = 12.dp)
            .fillMaxWidth()
            .height(14.dp)
            .drawBehind {
                val gap = 2.dp.toPx()
                val w = (size.width - 23 * gap) / 24
                repeat(24) { drawRect(if (it < lit) Kit.Red else off, Offset(it * (w + gap), 0f), Size(w, size.height)) }
            }
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(remaining.toFloat(), 0f..timer.budgetSec.toFloat().coerceAtLeast(1f)) },
    )
}

/** The set the rest is for: its reps, its weight (on a stepper when [weightEditable]) and its plates, or for a [lift] with none the picture of what it is done with. */
@Composable
private fun NextSetCard(next: RestNext, plates: RestPlatesView?, lift: ExerciseState?, gym: GymSettings, weightEditable: Boolean, onStep: (Int) -> Unit, modifier: Modifier) {
    KitBox(
        title = if (next.newExercise) "Next · ${next.exerciseName}" else "Next · set ${next.setNumber}",
        modifier = modifier,
        trailing = { KitFigure(if (weightEditable) "${next.reps} reps" else weightTimesReps(next.weight, next.unit, next.reps)) },
    ) {
        if (next.newExercise) QalaText("Set ${next.setNumber} of ${next.setCount}", style = KitType.ui(13f), color = Qala.colors.fg)
        // The weight can be changed here as on Workout: the set after it follows, and so do the plates below.
        if (weightEditable && next.weight != null) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleButton(QalaIcons.Minus, "Less weight", { onStep(-1) }, size = 46.dp, enabled = next.weight > 0)
                Row(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Weight, ${formatWeight(next.weight)} ${unitLabel(next.unit)}" }, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Bottom) {
                    QalaText(
                        formatWeight(next.weight),
                        Modifier.drawBehind { drawRect(Kit.Red, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx())) }.padding(bottom = 2.dp),
                        KitType.title(56, 0.95f), Kit.Cream, maxLines = 1,
                    )
                    QalaText(unitLabel(next.unit), Modifier.padding(bottom = 8.dp), KitType.mono(14f, FontWeight.Medium), Qala.colors.fgMuted, maxLines = 1)
                }
                CircleButton(QalaIcons.Plus, "More weight", { onStep(1) }, size = 46.dp)
            }
        }
        val bar = lift?.bar?.takeIf { gym.rest.showPlates }
        if (bar != null) {
            if (plates?.perSide != null) PerSide(plates.perSide, bar, gym.plates.plates)
        } else {
            gearOf(lift?.equipment)?.let { GearAtWeight(it, next.weight, next.unit, 120.dp, Modifier.padding(vertical = 6.dp)) }
        }
        // A weight the plates cannot make says what they do make, as the set rows do ("loads 205").
        plates?.loadsNote?.let {
            QalaText(it, Modifier.fillMaxWidth(), KitType.ui(12.5f, italic = true), Qala.colors.fgMuted, TextAlign.Center)
        }
        plates?.changeLine?.let { QalaText(it, Modifier.fillMaxWidth().padding(top = 4.dp), KitType.ui(12.5f, italic = true), Qala.colors.fgMuted, TextAlign.Center) }
    }
}

/** What goes on each side for the next set: the loaded sleeve, then the numbers of its plates. */
@Composable
private fun PerSide(perSide: List<Double>, bar: BarKind, inventory: List<PlateEntry>) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LoadedSleeve(perSide, inventory, Modifier.fillMaxWidth(), 96.dp, bar)
        QalaText(perSideLine(perSide), style = KitType.mono(11.5f, FontWeight.Medium), color = Qala.colors.fgMuted)
    }
}

/** What a grind did to the sets still to come, in words (S47). */
/** `.q-pr`: the set just logged is the best this lift has given. */
@Composable
private fun NewBestCard(name: String, best: NewBest, unit: WeightUnit) {
    KitBox(modifier = Modifier.padding(bottom = 10.dp)) {
        Stamp("New best", 19)
        QalaText(
            "$name: estimated one-rep max ${Math.round(best.estimate)} ${unitLabel(unit)}, up from ${Math.round(best.was)}.",
            Modifier.padding(top = 10.dp), KitType.ui(13f), Qala.colors.fg,
        )
    }
}

@Composable
private fun AutoregCard(note: AutoregNote, unit: WeightUnit, modifier: Modifier) {
    val c = Qala.colors
    val words = when (note.action) {
        AutoregAction.DropRemaining -> "Dropped ${setsLeft(note.sets)} left — still a grind after lowering the weight."
        AutoregAction.Lower -> {
            val why = if (note.why == AutoregWhy.CapOverflow) {
                "recovering for the next set would need more than your max rest"
            } else {
                "two grinds in a row"
            }
            "Lowered ${setsLeft(note.sets)} left by ${note.percent}%" +
                (note.weight?.let { " (next: ${formatWeight(it)} ${unitLabel(unit)})" } ?: "") + " — $why."
        }
    }
    KitBox("Load adjusted", modifier) { QalaText(words, style = KitType.ui(13f), color = Qala.colors.fg) }
}

private fun setsLeft(n: Int) = if (n == 1) "the 1 set" else "the $n sets"

/** "Why 3:00": the base and each adjustment in signed seconds, then the rest (DECISIONS U18). */
@Composable
private fun Ledger(rest: RestState, modifier: Modifier) {
    val added = rest.seconds - rest.rows.sumOf { it.seconds }
    KitBox("Why ${formatClock(rest.seconds)}", modifier) {
        val c = Qala.colors
        rest.rows.forEachIndexed { i, row ->
            // Past the cap: it asked for time that did not fit, so it counts for nothing and has no sign.
            LedgerRow(row.label, if (row.atMax) "at max" else if (i == 0) formatClock(row.seconds) else formatSigned(row.seconds), if (row.atMax) c.fgMuted else c.fg)
        }
        if (added != 0) LedgerRow("Time you added", formatSigned(added), c.fg)
        KitRule(Modifier.padding(top = 4.dp), alpha = 1f)
        LedgerRow("Rest", formatClock(rest.seconds), c.fg, FontWeight.Bold)
    }
}

@Composable
private fun LedgerRow(label: String, value: String, color: Color, weight: FontWeight = FontWeight.Normal) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        QalaText(label, Modifier.weight(1f), KitType.ui(13f, weight), color)
        QalaText(value, style = KitType.mono(13f, FontWeight.Medium), color = color, maxLines = 1)
    }
}
