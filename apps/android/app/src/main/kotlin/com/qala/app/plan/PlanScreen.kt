package com.qala.app.plan

import com.qala.design.Kit
import androidx.compose.foundation.layout.Arrangement
import com.qala.app.today.weekdayName
import com.qala.app.Route
import com.qala.app.LocalPush
import com.qala.design.SecondaryButton
import com.qala.design.KitBox
import com.qala.design.KitType
import com.qala.design.KitTitle
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.statusBarsPadding
import android.text.format.DateFormat
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.exercise.ExerciseRef
import com.qala.app.today.Destination
import com.qala.app.today.TodayLoad
import com.qala.data.IsoTime
import com.qala.data.engine.EngineSnapshot
import com.qala.data.plan.PlanWeekData
import com.qala.data.today.StageId
import com.qala.design.LocalBarClearance
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import kotlinx.coroutines.withContext

private val PlanNavSaver: Saver<PlanNav, List<Int>> = Saver(
    save = { listOf(it.offset, it.day, it.view.ordinal) },
    restore = { PlanNav(it[0], it[1], PlanView.entries.getOrElse(it[2]) { PlanView.Overview }) },
)

/**
 * Plan (DESIGN 7.2, DECISIONS S51): the wash head with the program and its rotation over the title, a glass Change plan at its end, the
 * week's arrows and a glass tab for each day under it, then the cream sheet carrying the selected day (its exercises and, on today,
 * one Start workout button) and the week's summary. It scrolls on [scroll].
 *
 * The week is laid out by the data module from the records behind the engine snapshot, off the main thread, so it is
 * the week Today's strip and rail show, and any other week the arrows reach. Where the user is looking (week, day and
 * view) is saved across a recreated activity and starts again on this week and today when the tab is left. A horizontal swipe on the week
 * area at the top (the switcher and the day pills) moves a week back or forward, as the arrows do.
 *
 * A dot tapped on Today arrives as [focus]: once the week is laid out the page scrolls to that session (a two-a-day's second card, or
 * the run's row; the first card is already in view) and reports [onFocused].
 */
@Composable
fun PlanScreen(
    snapshot: EngineSnapshot,
    today: TodayLoad,
    scroll: ScrollState,
    onGo: (Destination) -> Unit,
    onChangePlan: () -> Unit,
    onExercise: (ExerciseRef) -> Unit = {},
    focus: StageId? = null,
    onFocused: () -> Unit = {},
) {
    val input = snapshot.input
    when {
        snapshot.error != null -> PlanShell(scroll, "Plan could not be worked out.", snapshot.error)
        !snapshot.loaded || input == null -> PlanShell(scroll, "Getting your plan ready.", null)
        else -> PlanContent(snapshot, today, scroll, onGo, onChangePlan, onExercise, focus, onFocused)
    }
}

/** The page with nothing to show yet: the title under [eyebrow] and, if there is one, the [note] on the sheet. */
@Composable
private fun PlanShell(scroll: ScrollState, eyebrow: String, note: String?) {
    Column(Modifier.fillMaxSize()) {
        KitTitle("Plan", eyebrow)
        note?.let { QalaText(it, Modifier.padding(horizontal = 14.dp), KitType.ui(13f), Qala.colors.fgMuted) }
    }
}

/** The running text of the Plan pages. */
internal val BodyStyle = QalaType.body.copy(fontSize = 13.sp, lineHeight = 19.sp)

/**
 * The week last laid out. Plan comes back from an exercise as a new composition, and a page that starts empty is short, which would clamp the
 * scroll position it was given back; drawing the same week at once keeps it.
 */
private object LastWeek {
    private var snapshot: EngineSnapshot? = null
    private var offset = 0
    private var data: PlanWeekData? = null

    fun of(snapshot: EngineSnapshot, offset: Int): PlanWeekData? = data.takeIf { this.snapshot === snapshot && this.offset == offset }

    fun keep(snapshot: EngineSnapshot, offset: Int, data: PlanWeekData) {
        this.snapshot = snapshot
        this.offset = offset
        this.data = data
    }
}

/** Today's cards as Plan draws them, without their buttons: the day's list in Today's drawer. Each is emitted on its own, for the drawer's pile. */
@Composable
internal fun TodayDayCards(snapshot: EngineSnapshot) {
    val input = snapshot.input ?: return
    val container = LocalAppContainer.current
    val push = LocalPush.current
    val zone = container.env.clock.zone
    val bounds = remember(snapshot) { container.planCompute.bounds(input, snapshot.builtAtMs, zone) }
    val week by produceState(LastWeek.of(snapshot, 0), snapshot) {
        value = withContext(container.env.work) { container.planCompute.week(input, snapshot.builtAtMs, zone, 0) }
    }
    val data = week?.takeIf { it.programName != null || snapshot.hasRunPlan } ?: return
    val use24h = DateFormat.is24HourFormat(LocalContext.current)
    val model = remember(data, bounds, use24h) { PlanModel(data, PlanNav(day = IsoTime.weekdayIndex(snapshot.date)), bounds, use24h) }
    val eyebrow = "${weekdayName(snapshot.date)} · today"
    // A skipped day has nothing to show here: the status card above already says why and until when.
    val cards = listOfNotNull(model.card, model.secondCard).filter { it.reason == null }
    val lead = cards.indexOfFirst { it.done == null }
    cards.forEachIndexed { i, card ->
        // The session that leads the day, the first still to lift, is the red one.
        val said = when {
            card.done == null -> eyebrow
            model.secondCard == null -> "${weekdayName(snapshot.date)} · done"
            else -> "${weekdayName(snapshot.date)} · ${if (card === model.secondCard) "P.M." else "A.M."} done"
        }
        DayCardView(card, onPick = {}, onGo = {}, onExercise = { push(Route.Exercise(it)) }, modifier = Modifier.padding(bottom = 12.dp), bare = true, eyebrow = said, edge = if (i == lead) Kit.Red else Kit.Cream)
    }
}

@Composable
private fun PlanContent(
    snapshot: EngineSnapshot,
    today: TodayLoad,
    scroll: ScrollState,
    onGo: (Destination) -> Unit,
    onChangePlan: () -> Unit,
    onExercise: (ExerciseRef) -> Unit,
    focus: StageId?,
    onFocused: () -> Unit,
) {
    val container = LocalAppContainer.current
    val input = snapshot.input!!
    val use24h = DateFormat.is24HourFormat(LocalContext.current)
    val zone = container.env.clock.zone
    val todayWeekday = IsoTime.weekdayIndex(snapshot.date)
    var nav by rememberSaveable(stateSaver = PlanNavSaver) { mutableStateOf(PlanNav(day = todayWeekday)) }
    val bounds = remember(snapshot) { container.planCompute.bounds(input, snapshot.builtAtMs, zone) }
    val shown = nav.within(bounds)
    val week by produceState(LastWeek.of(snapshot, shown.offset), snapshot, shown.offset) {
        // Rust and JSON work, off the main thread. The previous week stays on screen until the next one is ready.
        value = withContext(container.env.work) { container.planCompute.week(input, snapshot.builtAtMs, zone, shown.offset) }.also { LastWeek.keep(snapshot, shown.offset, it) }
    }
    val data = week
    if (data == null) {
        PlanShell(scroll, "Getting your plan ready.", null)
        return
    }
    // What Today would offer next, so Plan's button on today follows Today's stage order instead of deciding it again.
    val next = remember(today) { (today as? TodayLoad.Ready)?.model?.let { todayNext(it) } }
    val model = remember(data, shown, bounds, use24h, next) { PlanModel(data, shown, bounds, use24h, next) }
    val c = Qala.colors

    val secondCard = remember { BringIntoViewRequester() }
    val runRow = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val headroom = with(density) { 12.dp.toPx() }          // the page scrolls under the status bar, not behind it
    val runRoom = with(density) { (96.dp + LocalBarClearance.current).toPx() }     // the row, and the tab bar it has to clear
    val window = LocalWindowInfo.current.containerSize.height.toFloat()
    LaunchedEffect(focus) {
        if (focus == null) return@LaunchedEffect
        try {
            withFrameNanos { }          // the cards are placed after this frame
            when (focus) {
                // A rect as tall as the window puts the card's top under the status bar.
                StageId.SECOND_LIFT -> secondCard.bringIntoView(Rect(0f, -headroom, 1f, window))
                StageId.RUN -> runRow.bringIntoView(Rect(0f, 0f, 1f, runRoom))
                else -> {}
            }
        } finally {
            onFocused()
        }
    }

    // No program: the empty week gives way to the way out of it. A run plan still has days worth showing under it.
    val hasProgram = data.programName != null
    val showWeek = hasProgram || snapshot.hasRunPlan
    var addSheet by remember { mutableStateOf(AddSheet.None) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll)) {
            KitTitle("Plan", model.eyebrow) {
                if (showWeek) SecondaryButton("Change plan", onChangePlan, small = true)
            }
            if (showWeek) {
                WeekArea(model, todayWeekday, onNav = { nav = it }, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp))
            }
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = LocalBarClearance.current + 16.dp)) {
                if (!hasProgram && !snapshot.hasRunPlan) {
                    KitBox {
                        QalaText("No plan yet. Choose a lifting or running plan and each training day shows up here.", style = KitType.ui(13f, italic = true), color = Qala.colors.fgMuted)
                        Spacer(Modifier.height(12.dp))
                        PrimaryButton("Choose a plan", onClick = onChangePlan, large = true)
                    }
                }
                if (showWeek) {
                    WeekMeter(model.meter)
                    val run = Modifier.bringIntoViewRequester(runRow)
                    DayCardView(model.card, onPick = { nav = shown.show(it) }, onGo = onGo, onExercise = onExercise, runModifier = run)
                    model.secondCard?.let {
                        Spacer(Modifier.height(12.dp))
                        DayCardView(it, onPick = { view -> nav = shown.show(view) }, onGo = onGo, onExercise = onExercise, modifier = Modifier.bringIntoViewRequester(secondCard), runModifier = run)
                    }
                    BlockClimb(model.climbs)
                    model.addDate?.let { date -> AddToDayButtons(date == snapshot.date, data.dayCount, onSheet = { addSheet = it }, onGo = onGo) }
                }
            }
        }
        model.addDate?.let { date -> AddToDaySheets(addSheet, date, snapshot.date, data.dayCount, model.nearestProgramDay, data.unit, onClose = { addSheet = AddSheet.None }, onGo = onGo) }
    }
}
