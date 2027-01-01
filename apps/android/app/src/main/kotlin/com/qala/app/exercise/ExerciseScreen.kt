package com.qala.app.exercise

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.charts.GraphDates
import com.qala.app.charts.GraphLine
import com.qala.app.charts.GraphReadOut
import com.qala.app.charts.KitGraph
import com.qala.app.charts.LedgerRows
import com.qala.app.history.KitPage
import com.qala.app.stats.GraphDays
import com.qala.app.stats.Note
import com.qala.app.stats.StrengthCard
import com.qala.app.stats.dayLabel
import com.qala.app.stats.liftDays
import com.qala.app.workout.formatWeight
import com.qala.app.workout.unitLabel
import com.qala.data.core.CatalogExercise
import com.qala.data.core.ExerciseCatalog
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.model.WeightUnit
import com.qala.data.program.engineLiftKey
import com.qala.data.program.liftKey
import com.qala.design.GearImage
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitFigure
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaGear
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.map

/** How many past sessions the list under the chart shows. */
private const val RecentSessions = 3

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
    val snapshot by container.engine.snapshot.collectAsState()
    val exercise = catalog?.exercises?.firstOrNull { it.id == ref.id }
    val equipment = ref.equipment ?: exercise?.defaultEquipment
    val equipmentName = equipment?.let { catalog?.equipmentNames?.get(it) }
    val sessions = remember(history, ref, catalog, equipment, unit) { if (catalog == null) emptyList() else exerciseSessions(history, liftKey(ref.id, equipment), unit) }
    val barbell = equipment == "barbell"
    // The engine's figures for this lift on this equipment; it only keeps them for the main lifts.
    val observed = remember(snapshot.stateView, ref.id, equipment, catalog) {
        if (catalog == null) emptyMap() else snapshot.stateView?.e1rmObs?.get(engineLiftKey(ref.id, equipment)).orEmpty().associate { it.date to it.value }
    }
    val title = exercise?.title(equipment)
    val uri = LocalUriHandler.current
    KitPage(title ?: "Exercise", ref.from ?: equipmentName, scroll, onBack, titleLines = 3) {
        if (exercise != null && title != null) {
            About(exercise, exercise.describe(equipment), gearOf(equipment))
            SecondaryButton("Watch videos", { uri.openUri(videoSearchUrl(title)) }, icon = QalaIcons.Play)
            Done(title, ref.id.takeIf { barbell && unit == WeightUnit.Lb }, sessions, observed, unit)
        } else {
            Note("Getting the exercise.")
        }
    }
}

/** What the lift is done with, when there is a picture of it, then the muscles as square tags, the targets filled and the helpers outlined, over the cues. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(e: CatalogExercise, description: String, gear: QalaGear?) {
    KitBox {
        if (gear != null) GearImage(gear, Modifier.padding(top = 4.dp, bottom = 14.dp).align(Alignment.CenterHorizontally), width = 300.dp, height = 190.dp)
        val c = Qala.colors
        if (e.targetMuscles.isNotEmpty() || e.synergistMuscles.isNotEmpty()) {
            FlowRow(
                Modifier.padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                e.targetMuscles.forEach { MuscleTag(it, strong = true) }
                e.synergistMuscles.forEach { MuscleTag(it, strong = false) }
            }
        }
        if (description.isNotBlank()) QalaText(description, style = KitType.ui(14f), color = c.fg)
    }
}

@Composable
private fun MuscleTag(name: String, strong: Boolean) {
    val c = Qala.colors
    QalaText(
        name,
        Modifier.background(if (strong) c.fg else Color.Transparent).border(2.dp, c.fg).padding(horizontal = 9.dp, vertical = 5.dp),
        KitType.ui(12f, if (strong) FontWeight.Bold else FontWeight.Normal),
        if (strong) c.bg else c.fg,
        maxLines = 1,
    )
}

/** The lifter's own numbers on this lift: the graph, the bests and the last sessions. */
@Composable
private fun Done(name: String, rackLift: String?, sessions: List<ExerciseSession>, observed: Map<String, Double>, unit: WeightUnit) {
    if (sessions.isEmpty()) {
        Note("Not lifted yet. Its history shows up here once you log it.")
        return
    }
    val word = unitLabel(unit)
    val loaded = sessions.any { it.heaviest != null }
    val days = if (loaded) liftDays(sessions, observed) else emptyList()
    if (loaded) {
        if (days.isNotEmpty()) StrengthCard(name, rackLift, days.takeLast(GraphDays), unit)
    } else {
        RepsCard(sessions.takeLast(GraphDays))
    }
    KitBox("Personal bests") {
        if (loaded) {
            val heavy = sessions.mapNotNull { it.heaviest }.maxWithOrNull(compareBy({ it.weight }, { it.reps }))
            LedgerRows(
                listOfNotNull(
                    heavy?.let { "Heaviest set" to "${formatWeight(it.weight)} $word × ${formatWeight(it.reps)}" },
                    days.maxOfOrNull { it.e1rm }?.let { "Estimated 1RM" to "${it.roundToInt()} $word" },
                ),
            )
        } else {
            LedgerRows(listOf("Most reps in a set" to formatWeight(sessions.maxOf { it.mostReps })))
        }
    }
    KitBox("Recent sessions") {
        LedgerRows(
            sessions.takeLast(RecentSessions).asReversed().map { s ->
                val top = s.heaviest
                dayLabel(s.date) to
                    if (top != null) "${formatWeight(top.reps)} reps @ ${formatWeight(top.weight)} $word" else "${formatWeight(s.mostReps)} reps"
            },
        )
    }
}

/** A lift with no load: the most reps of each session on the same kind of graph. */
@Composable
private fun RepsCard(sessions: List<ExerciseSession>) {
    val values = sessions.map { it.mostReps }
    KitBox("Most reps in a set", trailing = { KitFigure("${formatWeight(values.last())} reps") }) {
        var picked by remember(sessions) { mutableIntStateOf(sessions.lastIndex) }
        val at = picked.coerceIn(0, sessions.lastIndex)
        GraphReadOut(dayLabel(sessions[at].date), listOf("reps" to formatWeight(values[at])))
        KitGraph(
            lines = listOf(GraphLine(values, Kit.Red, dot = 2.8f)),
            height = 120,
            picked = at,
            onPick = { picked = it },
            description = "Most reps in a set over ${values.size} ${if (values.size == 1) "session" else "sessions"}, " +
                "from ${formatWeight(values.first())} to ${formatWeight(values.last())} reps.",
        )
        GraphDates(listOf(0, sessions.lastIndex / 2, sessions.lastIndex).distinct().map { dayLabel(sessions[it].date) })
    }
}
