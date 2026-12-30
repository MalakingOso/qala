package com.qala.app.history

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.exercise.ExerciseRef
import com.qala.app.workout.formatWeight
import com.qala.data.core.ExerciseCatalog
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.SheetCard
import com.qala.design.SheetPage
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A past lift session: a card for each exercise with the sets done. A card opens the exercise's own screen. */
@Composable
fun LiftDetailScreen(id: String, scroll: ScrollState, onBack: () -> Unit, onExercise: (ExerciseRef) -> Unit) {
    val container = LocalAppContainer.current
    val c = Qala.colors
    val lifts by container.sessions.liftSessions.collectAsState(initial = null)
    var catalog by remember { mutableStateOf<ExerciseCatalog?>(null) }
    LaunchedEffect(Unit) { catalog = container.workout.catalog() }
    val found = lifts?.firstOrNull { it.session.id == id }
    val date = found?.session?.let {
        Instant.ofEpochMilli(it.startedAtMs).atOffset(ZoneOffset.ofTotalSeconds(it.offsetMin * 60)).format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    }

    SheetPage(scroll, head = { ScreenHead("Workout", eyebrow = date, onBack = onBack) }) {
        val note = when {
            lifts == null -> "Getting the workout ready."
            found == null -> "That workout is gone."
            found.entries.none { e -> e.sets.any { it.completed } } -> "Marked done. No sets were logged."
            else -> null
        }
        note?.let { SheetCard { QalaText(it, style = QalaType.hint, color = c.fgMuted) } }
        found?.entries?.sortedBy { it.entry.position }?.forEach { entry ->
            val sets = entry.sets.filter { it.completed }.sortedBy { it.position }
            if (sets.isEmpty()) return@forEach
            val exercise = catalog?.exercises?.firstOrNull { it.id == entry.entry.exerciseId }
            val name = exercise?.name ?: entry.entry.exerciseId
            SheetCard(Modifier.clickable(role = Role.Button, onClickLabel = "Open $name") { onExercise(ExerciseRef(entry.entry.exerciseId, entry.entry.equipment)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QalaText(name, Modifier.weight(1f), QalaType.bodyStrong, c.fg)
                    QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = c.fgMuted)
                }
                sets.forEach { set ->
                    val load = if (set.weight > 0) "${formatWeight(set.weight)} ${set.unit} × " else ""
                    val rpe = set.rpe?.let { " @ ${formatWeight(it)}" }.orEmpty()
                    QalaText(
                        load + formatWeight(set.reps) + rpe + if (set.warmup) "  warm-up" else "",
                        Modifier.padding(top = 4.dp),
                        QalaType.log,
                        if (set.warmup) c.fgMuted else c.fgSecondary,
                    )
                }
            }
        }
    }
}
