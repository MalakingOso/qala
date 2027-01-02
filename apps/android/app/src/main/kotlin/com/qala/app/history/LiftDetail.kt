package com.qala.app.history

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.exercise.ExerciseRef
import com.qala.app.formatWeight
import com.qala.data.core.ExerciseCatalog
import com.qala.design.KitBox
import com.qala.design.KitPage
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** A past lift session: a card for each exercise with the sets done. A card opens the exercise's own screen. */
@Composable
fun LiftDetailScreen(id: String, scroll: ScrollState, onBack: () -> Unit, onExercise: (ExerciseRef) -> Unit) {
    val container = LocalAppContainer.current
    val lifts by container.sessions.liftSessions.collectAsState(initial = null)
    var catalog by remember { mutableStateOf<ExerciseCatalog?>(null) }
    LaunchedEffect(Unit) { catalog = container.workout.catalog() }
    val found = lifts?.firstOrNull { it.session.id == id }
    val date = found?.session?.let {
        Instant.ofEpochMilli(it.startedAtMs).atOffset(ZoneOffset.ofTotalSeconds(it.offsetMin * 60)).format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    }

    KitPage("Workout", date, scroll, onBack) {
        val note = when {
            lifts == null -> "Getting the workout ready."
            found == null -> "That workout is gone."
            found.entries.none { e -> e.sets.any { it.completed } } -> "Marked done. No sets were logged."
            else -> null
        }
        note?.let { KitBox("Workout") { QalaText(it, style = KitType.ui(13f), color = Qala.colors.fg) } }
        found?.entries?.sortedBy { it.entry.position }?.forEach { entry ->
            val sets = entry.sets.filter { it.completed }.sortedBy { it.position }
            if (sets.isEmpty()) return@forEach
            val exercise = catalog?.exercises?.firstOrNull { it.id == entry.entry.exerciseId }
            val name = exercise?.title(entry.entry.equipment) ?: entry.entry.exerciseId
            KitBox(modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open $name") { onExercise(ExerciseRef(entry.entry.exerciseId, entry.entry.equipment, from = "Exercise")) }) {
                val c = Qala.colors
                // `.q-row.head`: the lift's name and a chevron over a cream rule.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind { drawRect(c.fg, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                        .heightIn(min = 40.dp)
                        .padding(top = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QalaText(name, Modifier.weight(1f), KitType.ui(14f, FontWeight.SemiBold, line = 1.3f), c.fg)
                    QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = c.fg)
                }
                sets.forEach { set ->
                    val load = if (set.weight > 0) "${formatWeight(set.weight)} ${set.unit} × " else ""
                    val rpe = set.rpe?.let { " @ ${formatWeight(it)}" }.orEmpty()
                    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QalaText(load + formatWeight(set.reps) + rpe, style = KitType.mono(12.5f, line = 1.9f), color = c.fg)
                        if (set.warmup) QalaText("warm-up", style = KitType.mono(12.5f, line = 1.9f), color = c.fgMuted)
                    }
                }
            }
        }
    }
}
