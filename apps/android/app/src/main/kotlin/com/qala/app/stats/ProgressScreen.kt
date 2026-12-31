package com.qala.app.stats

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.charts.ChartCard
import com.qala.app.charts.ChartReference
import com.qala.app.charts.ChartSurface
import com.qala.app.charts.ColumnChart
import com.qala.app.charts.LineChart
import com.qala.app.exercise.ExerciseRef
import com.qala.app.history.historyWeeks
import com.qala.app.run.unitM
import com.qala.app.today.muscleName
import com.qala.app.today.trimNumber
import com.qala.app.today.unitName
import com.qala.data.IsoTime
import com.qala.data.core.DatedValue
import com.qala.data.db.RunSessionEntity
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.WeightUnit
import com.qala.data.stats.LiftTrend
import com.qala.data.stats.ProgressStats
import com.qala.data.stats.Stats
import com.qala.design.GlassCard
import com.qala.design.GlassPage
import com.qala.design.LinkButton
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.Wash
import com.qala.design.glassInk
import com.qala.design.glassMuted
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

private var lastProgress: ProgressStats? = null

/**
 * Progress on the Glass carrier: a chip per main lift under the head, the picked lift's e1RM as the hero card, then this week's sets by
 * muscle and the weeks of running. The picked lift is kept across a rotation.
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
    val lift = lifts.firstOrNull { it.exerciseId == picked } ?: lifts.firstOrNull()
    val runs by container.runs.runs.collectAsState(initial = emptyList())
    GlassPage(
        scroll,
        head = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ScreenHead("Progress", eyebrow = "Strength and volume")
                if (lift != null) LiftChips(lifts, lift.exerciseId) { picked = it }
            }
        },
    ) {
        if (s == null) {
            GlassNote("Reading your history.")
        } else if (lift == null && s.setsByMuscle.isEmpty() && s.weeklyRunM.all { it.second == 0.0 } && runs.isEmpty()) {
            GlassNote("Nothing to chart yet. Lift or run and it shows up here.")
        } else {
            if (lift != null) LiftCard(lift, unitName(unit)) { onExercise(ExerciseRef(lift.exerciseId)) }
            if (s.setsByMuscle.isNotEmpty()) {
                val top = s.setsByMuscle.take(8)
                ChartCard(
                    title = "Sets by muscle, this week",
                    summary = "Hard sets this week: " + top.joinToString(", ") { "${muscleName(it.first)} ${it.second}" } + ".",
                    table = s.setsByMuscle.map { muscleName(it.first).replaceFirstChar { c -> c.uppercase() } to "${it.second} sets" },
                    surface = ChartSurface.Glass,
                    meta = "Hard sets, most first",
                ) { ColumnChart(top.map { it.second.toDouble() }, top.map { muscleName(it.first).take(6).trimEnd() }) }
            }
            if (s.weeklyRunM.any { it.second > 0.0 }) {
                val km = unit == WeightUnit.Kg
                val values = s.weeklyRunM.map { it.second / unitM(unit) }
                val word = if (km) "km" else "mi"
                ChartCard(
                    title = "Running, per week",
                    summary = "Distance run each week for the last ${values.size} weeks, the latest ${trimNumber(values.last())} $word.",
                    table = s.weeklyRunM.map { dayLabel(it.first) to "${trimNumber(it.second / unitM(unit))} $word" },
                    surface = ChartSurface.Glass,
                    meta = "${values.size} weeks · ${if (km) "kilometres" else "miles"}",
                ) { ColumnChart(values, s.weeklyRunM.map { dayLabel(it.first) }, highlightLast = true) }
            }
        }
        if (runs.isNotEmpty()) SavedRuns(runs, unit)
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
    GlassCard(
        header = { Eyebrow("Saved runs", Modifier.weight(1f)) },
        body = {
            recent.forEach { row ->
                val date = dates[row.id].orEmpty()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClickLabel = "Open run") { push(Route.RunDetail(row.id)) }
                        .semantics(mergeDescendants = true) { contentDescription = "Open run, $date, ${row.detail}" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QalaText("${row.day}, $date", style = QalaType.bodyStrong, color = glassInk(), maxLines = 1)
                    QalaText(row.detail, Modifier.weight(1f), MetaStyle, glassMuted(), maxLines = 1)
                    QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = glassMuted())
                }
            }
            LinkButton("All runs", onClick = { push(Route.Runs) }, color = glassInk())
        },
    )
}

/** The name a chip carries: the program's lifts fit four across when the two presses lose a word. */
private fun chipName(t: LiftTrend) = when (t.exerciseId) {
    "benchPress" -> "Bench"
    "overheadPress" -> "Press"
    else -> t.name
}

/** One chip per lift, the [selected] one white. The row scrolls, since a lifter can name more lifts than four chips leave room for. */
@Composable
private fun LiftChips(lifts: List<LiftTrend>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        lifts.forEach { LiftChip(chipName(it), it.exerciseId == selected) { onPick(it.exerciseId) } }
    }
}

/** A glass pill: dark glass with a hairline, white and inked when picked. */
@Composable
private fun LiftChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .height(44.dp)
            .background(if (selected) Color.White.copy(alpha = 0.92f) else Wash.GlassFill, shape)
            .border(1.dp, if (selected) Color.Transparent else Wash.GlassBorder, shape)
            .selectable(selected = selected, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        QalaText(text, style = QalaType.button.copy(fontSize = 13.sp, lineHeight = 16.sp), color = if (selected) Wash.EmberInk else Wash.Text, maxLines = 1)
    }
}

/**
 * The lift's e1RM as the hero: the latest figure beside what it did over the span, and the line in the night panel with its start as the
 * dashed reference. One rounding (a tenth) serves the figure, the headline, the reference and the "now" label, so they never disagree.
 */
@Composable
private fun LiftCard(t: LiftTrend, word: String, onDetails: () -> Unit) {
    val points = t.points
    val values = points.map { it.value }
    val first = points.first()
    val last = points.last()
    val several = points.size > 1
    HeroCard(
        title = "${t.name} e1RM",
        table = points.map { dayLabel(it.date) to "${trimNumber(it.value)} $word" },
        head = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("${t.name} · estimated 1RM", Modifier.weight(1f))
                QalaText(
                    "Details",
                    Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClickLabel = "Open ${t.name}", onClick = onDetails).padding(start = 12.dp).wrapContentHeight(Alignment.CenterVertically),
                    QalaType.button.copy(fontSize = 13.sp, textDecoration = TextDecoration.Underline),
                    glassInk(),
                )
            }
            Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                QalaText(fig(last.value), style = QalaType.figure.copy(fontSize = 52.sp, lineHeight = 52.sp, letterSpacing = (-0.02).em), color = glassInk(), maxLines = 1)
                Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
                    QalaText(liftHeadline(first, last, word), style = QalaType.cardTitle, color = glassInk())
                    QalaText(if (several) "since ${dayLabel(first.date)} · start ${fig(first.value)}" else dayLabel(first.date), style = NoteStyle, color = glassMuted())
                }
            }
        },
    ) {
        val summary = "${t.name} estimated one-rep max over ${values.size} sessions, from ${trimNumber(values.first())} to ${trimNumber(values.last())} $word."
        Box(Modifier.clearAndSetSemantics { contentDescription = summary }) {
            LineChart(
                values, points.map { dayLabel(it.date) },
                reference = if (several) ChartReference(first.value, "start ${fig(first.value)}") else null,
                nowLabel = "now ${fig(last.value)}",
            )
        }
    }
}

/** "Up 12 lb in 8 weeks", "Down 3 lb in 4 weeks", or "Holding at 294 lb" when the line has not moved or has one point. */
private fun liftHeadline(first: DatedValue, last: DatedValue, word: String): String {
    // From the two figures as shown, so the headline always adds up with them.
    val change = tenth(tenth(last.value) - tenth(first.value))
    if (first === last || change == 0.0) return "Holding at ${fig(last.value)} $word"
    val days = ChronoUnit.DAYS.between(LocalDate.parse(first.date.take(10)), LocalDate.parse(last.date.take(10)))
    val span = when {
        days >= 14 -> "${(days / 7.0).roundToInt()}\u00A0weeks"       // unbroken, as is the figure and its unit below
        days > 1 -> "$days\u00A0days"
        else -> "a day"
    }
    return "${if (change > 0) "Up" else "Down"} ${trimNumber(abs(change))}\u00A0$word in $span"
}
