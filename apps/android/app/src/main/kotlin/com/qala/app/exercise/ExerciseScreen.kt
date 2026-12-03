package com.qala.app.exercise

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.charts.ChartCard
import com.qala.app.charts.ChartSurface
import com.qala.app.charts.LineChart
import com.qala.app.today.trimNumber
import com.qala.app.workout.formatWeight
import com.qala.app.workout.lastTimeLine
import com.qala.app.workout.unitLabel
import com.qala.data.core.CatalogExercise
import com.qala.data.core.ExerciseCatalog
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.model.WeightUnit
import com.qala.data.program.liftKey
import com.qala.design.GlassCard
import com.qala.design.GlassPage
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.SecondaryButton
import com.qala.design.glassInk
import com.qala.design.glassLine
import com.qala.design.glassMuted
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.flow.map

/** How many past sessions the list under the chart shows. */
private const val RecentSessions = 8

/**
 * One exercise: what it is (muscles, a few cues, a button to a YouTube search of its name) and what the lifter has done with it (the best
 * set over time, personal bests, the last sessions). Bodyweight lifts with no load chart their reps instead. History is the sessions that
 * lifted this id on this equipment, so barbell and dumbbell bench stay apart.
 */
@Composable
fun ExerciseScreen(ref: ExerciseRef, scroll: ScrollState, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    var catalog by remember { mutableStateOf<ExerciseCatalog?>(null) }
    LaunchedEffect(Unit) { catalog = container.workout.catalog() }
    val history by container.sessions.liftSessions.collectAsState(initial = emptyList<LiftSessionWithEntries>())
    val unit by remember(container) { container.settings.settings.map { it.unit } }.collectAsState(initial = WeightUnit.Lb)
    val exercise = catalog?.exercises?.firstOrNull { it.id == ref.id }
    val equipment = ref.equipment ?: exercise?.defaultEquipment
    val equipmentName = equipment?.let { catalog?.equipmentNames?.get(it) }
    val sessions = remember(history, ref, equipment, unit) { if (catalog == null) emptyList() else exerciseSessions(history, liftKey(ref.id, equipment), unit) }
    val uri = LocalUriHandler.current
    GlassPage(
        scroll,
        head = { ScreenHead(exercise?.name ?: "Exercise", eyebrow = equipmentName, onBack = onBack) },
    ) {
        if (exercise != null) {
            About(exercise)
            SecondaryButton("Watch videos", { uri.openUri(videoSearchUrl(exercise.name, equipmentName)) }, icon = QalaIcons.Play)
            Done(sessions, unit)
        } else {
            GlassCard(body = { QalaText("Getting the exercise.", style = QalaType.hint, color = glassMuted()) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(e: CatalogExercise) {
    GlassCard(body = {
        if (e.targetMuscles.isNotEmpty() || e.synergistMuscles.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                e.targetMuscles.forEach { MuscleChip(it, strong = true) }
                e.synergistMuscles.forEach { MuscleChip(it, strong = false) }
            }
        }
        if (e.description.isNotBlank()) QalaText(e.description, Modifier.padding(top = if (e.targetMuscles.isEmpty()) 0.dp else 12.dp), QalaType.body, glassInk())
    })
}

/** A muscle as a pill: the targets filled, the helpers outlined. */
@Composable
private fun MuscleChip(name: String, strong: Boolean) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .then(if (strong) Modifier.background(glassLine(), shape) else Modifier)
            .border(1.dp, glassLine(), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        QalaText(name, style = QalaType.figureUnit, color = if (strong) glassInk() else glassMuted(), maxLines = 1)
    }
}

/** The lifter's own numbers on this lift: the chart, the bests and the last sessions. */
@Composable
private fun Done(sessions: List<ExerciseSession>, unit: WeightUnit) {
    if (sessions.isEmpty()) {
        GlassCard(body = { QalaText("Not lifted yet. Its history shows up here once you log it.", style = QalaType.hint, color = glassMuted()) })
        return
    }
    val word = unitLabel(unit)
    val loaded = sessions.any { it.heaviest != null }
    val points = if (loaded) sessions.mapNotNull { s -> s.e1rm?.let { s to it } } else sessions.map { it to it.mostReps }
    if (points.isNotEmpty()) {
        val values = points.map { it.second }
        val labels = points.map { dayLabel(it.first.date) }
        val what = if (loaded) "Best set, estimated 1RM" else "Most reps in a set"
        val suffix = if (loaded) " $word" else " reps"
        ChartCard(
            title = what,
            summary = "$what over ${values.size} sessions, from ${fig(values.first())} to ${fig(values.last())}$suffix.",
            table = points.map { dayLabel(it.first.date) to fig(it.second) + suffix },
            surface = ChartSurface.Glass,
            meta = "${values.size} ${if (values.size == 1) "session" else "sessions"}",
        ) { LineChart(values, labels, nowLabel = "now ${fig(values.last())}") }
    }
    GlassCard(
        header = { QalaText("Personal bests", style = QalaType.cardTitle, color = glassInk()) },
        body = {
            if (loaded) {
                val heavy = sessions.mapNotNull { it.heaviest }.maxWithOrNull(compareBy({ it.weight }, { it.reps }))
                val best = sessions.mapNotNull { it.e1rm }.maxOrNull()
                if (heavy != null) Stat("Heaviest set", "${formatWeight(heavy.weight)} $word × ${formatWeight(heavy.reps)}")
                if (best != null) Stat("Best e1RM", "${fig(best)} $word")
            } else {
                Stat("Most reps in a set", formatWeight(sessions.maxOf { it.mostReps }))
            }
        },
    )
    GlassCard(
        header = { QalaText("Recent sessions", style = QalaType.cardTitle, color = glassInk()) },
        body = {
            sessions.takeLast(RecentSessions).asReversed().forEach { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QalaText(dayLabel(s.date), Modifier.width(64.dp), QalaType.log, glassMuted(), maxLines = 1)
                    QalaText(sessionLine(s), Modifier, QalaType.log, glassInk())
                }
            }
        },
    )
}

@Composable
private fun Stat(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        QalaText(label, style = QalaType.body, color = glassMuted())
        QalaText(value, style = QalaType.stat, color = glassInk())
    }
}

/** "3 × 5 @ 225 lb" when every set was the same, else [lastTimeLine]'s "225 lb: 5 5 4". */
internal fun sessionLine(s: ExerciseSession): String {
    val first = s.sets.first()
    val same = s.sets.all { it.weight == first.weight && it.reps == first.reps }
    val word = unitLabel(first.unit)
    return when {
        same && first.weight > 0 -> "${s.sets.size} × ${formatWeight(first.reps)} @ ${formatWeight(first.weight)} $word"
        same -> "${s.sets.size} × ${formatWeight(first.reps)}"
        else -> lastTimeLine(s.sets) ?: ""
    }
}

private fun dayLabel(date: String): String =
    LocalDate.parse(date.take(10)).let { "${it.month.getDisplayName(java.time.format.TextStyle.SHORT, Locale.US)} ${it.dayOfMonth}" }

/** [v] to a tenth, without a trailing ".0": one rounding for every figure on the screen. */
private fun fig(v: Double): String = trimNumber(Math.round(v * 10) / 10.0)
