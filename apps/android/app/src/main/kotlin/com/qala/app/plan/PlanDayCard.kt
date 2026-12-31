package com.qala.app.plan

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.LocalPush
import com.qala.app.Route
import com.qala.app.exercise.ExerciseRef
import com.qala.app.plates.PlateFaces
import com.qala.app.plates.rememberPerSide
import com.qala.app.skip.skipIcon
import com.qala.app.today.Destination
import com.qala.app.today.vector
import com.qala.data.core.PlateEntry
import com.qala.data.model.GymSettings
import com.qala.design.ChoiceChip
import com.qala.design.GroupLabel
import com.qala.design.IconTile
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.SecondaryButton
import com.qala.design.SheetCard

/** The selected day on a sheet card. Today's eyebrow is ember, and its button is the one ember fill on the screen. */
@Composable
internal fun DayCardView(
    card: DayCard,
    onPick: (PlanView) -> Unit,
    onGo: (Destination) -> Unit,
    onExercise: (ExerciseRef) -> Unit,
    modifier: Modifier = Modifier,
    runModifier: Modifier = Modifier,
) {
    val c = Qala.colors
    val push = LocalPush.current
    SheetCard(modifier) {
        GroupLabel(card.eyebrow, color = if (card.hero) c.accent else c.fgMuted)
        if (card.reason != null) {
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(skipIcon(card.reason))
                Column {
                    QalaText(card.title, Modifier.semantics { heading() }, QalaType.cardTitle)
                    card.subtitle?.let { QalaText(it, style = QalaType.hint, color = c.fgMuted) }
                }
            }
        } else {
            QalaText(card.title, Modifier.padding(top = 6.dp).semantics { heading() }, QalaType.stageTitle.copy(fontSize = 26.sp, lineHeight = 30.sp))
            card.subtitle?.let { QalaText(it, Modifier.padding(top = 4.dp), QalaType.hint, c.fgMuted) }
        }
        card.detail?.let {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                QalaIcon(QalaIcons.ListChecks, null, size = 16.dp, tint = c.fgSecondary)
                QalaText(it, style = QalaType.body.copy(fontSize = QalaType.groupLabel.fontSize), color = c.fgSecondary)
            }
        }
        card.lines.forEach { QalaText(it, Modifier.padding(top = 10.dp), BodyStyle, c.fgSecondary) }
        card.note?.let { QalaText("Note: $it", Modifier.padding(top = 6.dp), QalaType.hint, c.fgMuted) }
        card.cta?.let {
            Spacer(Modifier.height(18.dp))
            PrimaryButton(it.label, onClick = { onGo(it.to) }, large = true, icon = it.icon.vector())
            card.ctaNote?.let { note -> QalaText(note, Modifier.padding(top = 8.dp), QalaType.hint, c.fgMuted) }
        }
        card.secondary?.let {
            Spacer(Modifier.height(if (card.cta == null) 18.dp else 8.dp))
            SecondaryButton(it.label, onClick = {
                val lift = card.sessionId
                val ran = card.runId
                when {
                    it.label == "Review" && lift != null -> push(Route.LiftDetail(lift))
                    it.label == "Review" && ran != null -> push(Route.RunDetail(ran))
                    else -> onGo(it.to)
                }
            })
        }
        if (card.views.isNotEmpty()) {
            Row(
                Modifier.padding(top = 18.dp).fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                card.views.forEach { view -> ChoiceChip(view.label, view == card.view, onClick = { onPick(view) }, Modifier.weight(1f)) }
            }
        }
        if (card.exercises.isNotEmpty()) ExerciseList(card, onExercise)
        card.run?.let { run ->
            Row(
                // The last exercise row has its own bottom padding, so the rule sits right under it.
                runModifier
                    .padding(top = if (card.exercises.isEmpty()) 12.dp else 0.dp)
                    .fillMaxWidth()
                    .rule()
                    .then(run.id?.let { id -> Modifier.clickable(onClickLabel = "Open run") { push(Route.RunDetail(id)) } } ?: Modifier)
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QalaIcon(QalaIcons.SportShoe, null, size = 20.dp, tint = c.fgSecondary)
                Column(Modifier.weight(1f)) {
                    QalaText(run.title, style = QalaType.bodyStrong, color = c.fg)
                    QalaText(run.line, style = Mono, color = c.fgSecondary)
                }
                if (run.id != null) QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = c.fgMuted)
            }
        }
        card.footnote?.let { QalaText(it, Modifier.padding(top = 12.dp), QalaType.hint, c.fgMuted) }
    }
}

private val Mono = QalaType.log

/** A 1 dp rule across the top of the element, in the card border's colour. */
@Composable
private fun Modifier.rule(): Modifier {
    val color = Qala.colors.border
    return drawBehind { drawRect(color, Offset.Zero, Size(size.width, 1.dp.toPx())) }
}

@Composable
private fun ExerciseList(card: DayCard, onExercise: (ExerciseRef) -> Unit) {
    val c = Qala.colors
    val rows = if (card.view == PlanView.WarmUp) card.exercises.filter { it.warmups.isNotEmpty() } else card.exercises
    // Plate faces next to the prescribed weights, as "Show plates" in Settings has them (S46).
    val gym by LocalAppContainer.current.settings.gym.collectAsState(initial = GymSettings())
    val perSide = rememberPerSide(rows.flatMap { it.plateWeights }.filterNotNull(), gym.plates, enabled = gym.rest.showPlates && card.view != PlanView.WarmUp)
    Column(Modifier.padding(top = 12.dp)) {
        rows.forEachIndexed { i, e ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (i == 0) Modifier else Modifier.rule())
                    .then(if (e.exerciseId.isEmpty()) Modifier else Modifier.clickable(onClickLabel = "Open ${e.name}") { onExercise(ExerciseRef(e.exerciseId, e.equipment)) })
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    QalaText(e.name, style = QalaType.bodyStrong, color = c.fg)
                    when (card.view) {
                        PlanView.Overview -> QalaText(e.scheme, Modifier.padding(top = 2.dp), Mono, c.fgSecondary)
                        PlanView.EverySet -> SetLines(e.sets, e.plateWeights.map { w -> w?.let { perSide[it] } }, gym.plates.plates)
                        PlanView.WarmUp -> SetLines(e.warmups)
                    }
                }
                // The heaviest set's plates, once for the exercise, at the row's end.
                if (card.view == PlanView.Overview) {
                    e.plateWeights.filterNotNull().maxOrNull()?.let { w -> perSide[w]?.let { PlateFaces(it, gym.plates.plates, Modifier.widthIn(max = 148.dp), height = 28f) } }
                }
                if (e.exerciseId.isNotEmpty()) QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = c.fgMuted)
            }
        }
        if (rows.isEmpty()) QalaText("No warm-up sets are planned.", Modifier.padding(vertical = 10.dp), QalaType.hint, c.fgMuted)
    }
}

@Composable
private fun SetLines(sets: List<String>, faces: List<List<Double>?> = emptyList(), inventory: List<PlateEntry> = emptyList()) {
    val c = Qala.colors
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        sets.forEachIndexed { i, text ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                QalaText("${i + 1}", style = Mono, color = c.fgMuted)
                QalaText(text, style = Mono, color = c.fgSecondary)
                faces.getOrNull(i)?.let { PlateFaces(it, inventory) }
            }
        }
    }
}
