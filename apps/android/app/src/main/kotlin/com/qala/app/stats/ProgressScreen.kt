package com.qala.app.stats

import com.qala.design.KitSwitch
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.charts.KitColumns
import com.qala.app.charts.LedgerRows
import com.qala.app.exercise.ExerciseRef
import com.qala.app.exercise.liftSessions
import com.qala.app.history.historyWeeks
import com.qala.app.run.unitM
import com.qala.app.today.muscleName
import com.qala.app.today.trimNumber
import com.qala.app.workout.unitLabel
import com.qala.data.IsoTime
import com.qala.data.db.RunSessionEntity
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.WeightUnit
import com.qala.data.program.liftKey
import com.qala.data.stats.LiftTrend
import com.qala.data.stats.ProgressStats
import com.qala.data.stats.Stats
import com.qala.design.CapsText
import com.qala.design.KitBox
import com.qala.design.KitChips
import com.qala.design.KitLink
import com.qala.design.KitRow
import com.qala.design.KitTitle
import com.qala.design.KitType
import com.qala.design.LocalBarClearance
import com.qala.design.Qala
import com.qala.design.QalaText
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

private var lastProgress: ProgressStats? = null

/**
 * Progress (mockups/gym-punk/more.js): a chip per main lift, the picked lift's strength card and rack of plate marks, this week's sets
 * by muscle, the weeks of running and the last saved runs. The picked lift is kept across a rotation.
 */
@Composable
fun ProgressScreen(snapshot: EngineSnapshot, scroll: ScrollState, onExercise: (ExerciseRef) -> Unit = {}) {
    val container = LocalAppContainer.current
    // The last figures, so a Progress come back to is as long as it was at once and keeps its place.
    val stats by produceState(lastProgress, snapshot) {
        value = withContext(container.env.work) { Stats.progress(snapshot, container.env.clock.nowMs(), container.env.clock.zone) }
        lastProgress = value
    }
    val unit = snapshot.unit
    val s = stats
    val lifts = s?.lifts.orEmpty()
    var picked by rememberSaveable { mutableStateOf("") }
    // Running is a tab of its own, after the lifts; with no lifts it is the whole page.
    val running = picked == RunTab || lifts.isEmpty()
    val lift = if (running) null else lifts.firstOrNull { it.key == picked } ?: lifts.first()
    val runs by container.runs.runs.collectAsState(initial = emptyList())
    var plate by rememberSaveable { mutableStateOf<Int?>(null) }          // the stamped plate being held up
    val history = snapshot.input?.liftSessions.orEmpty()
    // The engine's e1RM of every session of the lift; the graph takes the last of them, the rack looks at all.
    val observed = lift?.let { snapshot.stateView?.e1rmObs?.get(it.key) }.orEmpty()
    val days = remember(history, lift?.key, observed, unit) {
        val byStart = observed.associate { it.date to it.value }
        liftDays(liftSessions(history, unit) { it.liftKey() == lift?.let { l -> liftKey(l.exerciseId, l.equipment) } }.filter { it.startedAt in byStart }, byStart).takeLast(GraphDays)
    }
    val barbell = remember(history, lift?.key, unit) {
        lift?.takeIf { it.equipment == "barbell" }?.let { l -> liftSessions(history, unit) { it.liftKey() == liftKey(l.exerciseId, "barbell") } }.orEmpty()
    }
    // Plate marks are pounds on a barbell.
    val rackLift = lift?.exerciseId?.takeIf { unit == WeightUnit.Lb && barbell.isNotEmpty() && hasRack(it) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll)) {
            KitTitle("Progress", "Strength and running")
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = LocalBarClearance.current + 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (s == null) {
                    Note("Reading your history.")
                } else if (lifts.isEmpty() && s.weeklyRunM.all { it.second == 0.0 } && runs.isEmpty()) {
                    Note("Nothing to chart yet. Lift or run and it shows up here.")
                } else {
                    if (lifts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy((-2).dp)) {
                        // Two across, so a name with its equipment fits.
                        (lifts.map { it.key to chipName(it) } + (RunTab to "Running")).chunked(2).forEach { row ->
                            KitChips(row, lift?.key ?: RunTab, { picked = it; plate = null })
                        }
                    }
                    if (lift != null) {
                        if (days.isNotEmpty()) LiftCard(lift, rackLift, days, unit) { onExercise(ExerciseRef(lift.exerciseId, lift.equipment, from = "Progress")) }
                        if (rackLift != null) RackCard(rackLift, barbell, observed.map { it.date to it.value }) { plate = it }
                    } else {
                        if (s.weeklyRunM.all { it.second == 0.0 } && runs.isEmpty()) Note("No runs yet.")
                        if (s.weeklyRunM.any { it.second > 0.0 }) RunningCard(s.weeklyRunM, unit)
                        SavedRuns(runs, unit)
                    }
                }
            }
        }
        val mark = plate?.let { weight -> rackLift?.let { rackFor(it, observed.lastOrNull()?.value?.roundToInt() ?: 0) }?.firstOrNull { it.weight == weight } }
        val date = mark?.let { stampedOn(barbell, it.weight) }
        if (lift != null && rackLift != null && mark != null && date != null) BigPlate(rackLift, lift.name, mark, date) { plate = null }
    }
}

private const val RunTab = "running"

/** The name a chip carries: the two presses lose a word. */
private fun chipName(t: LiftTrend) = t.name.replace("Bench Press", "Bench").replace("Overhead Press", "Press")

/** The strength card under its headline: what the estimate did over the graph's span, and the ways to the lift's page and the rows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiftCard(t: LiftTrend, rackLift: String?, days: List<LiftDay>, unit: WeightUnit, onDetails: () -> Unit) {
    var table by rememberSaveable { mutableStateOf(false) }
    val word = unitLabel(unit)
    val flip = @Composable {
        KitSwitch(
            "Chart", "Table", table,
            { table = !table },
            Modifier.semantics { contentDescription = "Show ${t.name} e1RM as a ${if (table) "chart" else "table"}" },
        )
    }
    StrengthCard(t.name, rackLift, days, unit, table, action = flip) {
        val c = Qala.colors
        val start = days.first().e1rm.roundToInt()
        Column(Modifier.padding(bottom = 8.dp)) {
            CapsText(headline(days, word), style = KitType.title(20, 1.15f), color = c.fg)
            FlowRow {
                val since = if (days.size > 1) "since ${dayLabel(days.first().date)} · start $start" else dayLabel(days.first().date)
                QalaText(since, Modifier.align(Alignment.CenterVertically).padding(end = 12.dp), KitType.mono(11.5f), c.fgMuted)
                KitLink("Details", onDetails, Modifier.align(Alignment.CenterVertically), go = true)
            }
        }
    }
}

/** "Up 12 lb in 8 weeks", "Down 3 lb in 4 weeks", or "Holding at 294 lb" when the line has not moved or has one point. */
private fun headline(days: List<LiftDay>, word: String): String {
    val last = days.last().e1rm.roundToInt()
    // From the two figures as shown, so the headline always adds up with them.
    val change = last - days.first().e1rm.roundToInt()
    if (days.size < 2 || change == 0) return "Holding at $last $word"
    val span = ChronoUnit.DAYS.between(LocalDate.parse(days.first().date), LocalDate.parse(days.last().date))
    val over = when {
        span >= 14 -> "${(span / 7.0).roundToInt()}\u00A0weeks"       // unbroken, as is the figure and its unit below
        span > 1 -> "$span\u00A0days"
        else -> "a day"
    }
    return "${if (change > 0) "Up" else "Down"} ${abs(change)}\u00A0$word in $over"
}

@Composable
internal fun MusclesCard(sets: List<Pair<String, Int>>) {
    var table by rememberSaveable { mutableStateOf(false) }
    val title = "Sets by muscle, this week"
    KitBox(title, trailing = { TableLink(title, table) { table = !table } }) {
        QalaText("Hard sets, most first", Modifier.padding(bottom = 6.dp), KitType.mono(11.5f), Qala.colors.fgMuted)
        if (table) LedgerRows(sets.map { muscleName(it.first) to "${it.second}" })
        else KitColumns(sets.take(6).map { muscleName(it.first) to it.second.toDouble() }, { "${it.toInt()}" })
    }
}

@Composable
private fun RunningCard(weeks: List<Pair<String, Double>>, unit: WeightUnit) {
    var table by rememberSaveable { mutableStateOf(false) }
    val title = "Running, per week"
    KitBox(title, trailing = { TableLink(title, table) { table = !table } }) {
        val word = if (unit == WeightUnit.Kg) "kilometres" else "miles"
        QalaText("${weeks.size} weeks · $word", Modifier.padding(bottom = 6.dp), KitType.mono(11.5f), Qala.colors.fgMuted)
        val distances = weeks.map { it.first to it.second / unitM(unit) }
        if (table) LedgerRows(distances.map { dayLabel(it.first) to trimNumber(tenth(it.second)) })
        else KitColumns(distances.map { "${LocalDate.parse(it.first).dayOfMonth}" to it.second }, { trimNumber(tenth(it)) }, hot = weeks.lastIndex)
    }
}

/** The last few saved runs, newest first, each opening its summary, and a way to all of them. */
@Composable
private fun SavedRuns(runs: List<RunSessionEntity>, unit: WeightUnit) {
    val push = LocalPush.current
    val recent = remember(runs, unit) {
        historyWeeks(emptyList(), runs.sortedByDescending { it.startedAtMs }.take(3), unit = unit).flatMap { it.rows }
    }
    val dates = remember(runs) { runs.associate { it.id to dayLabel(IsoTime.localDateKey(it.startedAtMs, it.offsetMin)) } }
    KitBox("Saved runs", trailing = { KitLink("All runs", { push(Route.Runs) }, go = true) }) {
        if (recent.isEmpty()) QalaText("No runs yet.", style = KitType.ui(13f), color = Qala.colors.fg)
        recent.forEachIndexed { i, row ->
            val date = dates[row.id].orEmpty()
            KitRow(
                "${row.day}, $date",
                row.detail,
                Modifier.semantics { contentDescription = "Open run, $date, ${row.detail}" },
                onClick = { push(Route.RunDetail(row.id)) },
                last = i == recent.lastIndex,
            )
        }
    }
}
