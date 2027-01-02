package com.qala.app.plan

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import com.qala.app.exercise.gearOf
import com.qala.design.GearSlot
import com.qala.design.QalaGear
import com.qala.design.kitCard
import com.qala.design.OnCard
import com.qala.design.KitType
import com.qala.design.KitChips
import com.qala.design.Kit
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.qala.design.PrimaryButton
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.SecondaryButton

/**
 * The selected day on a dark card (`.q-day`): a red top edge on today's, a cream one on any other; the eyebrow, the day's name at
 * 44 sp, what is on it, its button and then the views and the exercises.
 */
@Composable
internal fun DayCardView(
    card: DayCard,
    onPick: (PlanView) -> Unit,
    onGo: (Destination) -> Unit,
    onExercise: (ExerciseRef) -> Unit,
    modifier: Modifier = Modifier,
    runModifier: Modifier = Modifier,
    /** In Today's drawer: the day to read, with no buttons or views of its own (Today's are above it) and a smaller name. */
    bare: Boolean = false,
    eyebrow: String = card.eyebrow,
    /** The top edge: red on today's day, cream on any other. */
    edge: Color = if (card.hero) Kit.Red else Kit.Cream,
) {
    val push = LocalPush.current
    val done = card.done
    var open by rememberSaveable(card.sessionId) { mutableStateOf(false) }
    val folded = done != null && !open
    val top = if (done != null) Kit.Done else edge
    // The stamp sits over the corner, so what is beside it leaves it room.
    val beside = if (done != null) Modifier.padding(end = 92.dp) else Modifier
    OnCard {
        Box(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .kitCard()
                .clip(RoundedCornerShape(Kit.CardRadius))
                .drawBehind { drawRect(top, size = Size(size.width, 6.dp.toPx())) }
                .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 12.dp),
        ) {
            QalaText(eyebrow.uppercase(), beside, KitType.title(11, 1.3f), if (done != null) Kit.Done else Kit.RedOnCard)
            if (card.reason != null) {
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    QalaIcon(skipIcon(card.reason), null, size = 28.dp, tint = Kit.Cream)
                    Column {
                        QalaText(card.title.uppercase(), Modifier.semantics { heading(); contentDescription = card.title }, KitType.title(30, 1f), Kit.Cream)
                        card.subtitle?.let { QalaText(it, style = KitType.ui(12.5f), color = Kit.Sand) }
                    }
                }
            } else {
                QalaText(card.title.uppercase(), beside.semantics { heading(); contentDescription = card.title }, KitType.title(if (bare || done != null) 36 else 44, 0.98f), if (done != null) Kit.Sand else Kit.Cream)
                card.subtitle?.let { QalaText(it, style = KitType.ui(13f, italic = true), color = Kit.Sand) }
            }
            if (done != null) {
                Row(
                    Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .clickable(onClickLabel = if (open) "Hide the exercises" else "Show the exercises") { open = !open }
                        .drawBehind { drawRect(Kit.Cream.copy(alpha = 0.14f), size = Size(size.width, 2.dp.toPx())) }
                        .defaultMinSize(minHeight = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QalaText(done.summary, Modifier.weight(1f), KitType.mono(11.5f), Kit.Sand)
                    QalaIcon(QalaIcons.ChevronDown, null, Modifier.rotate(if (open) 180f else 0f), size = 18.dp, tint = Kit.Cream)
                }
            }
            if (!folded) card.detail?.let { QalaText(it, Modifier.padding(top = 6.dp), KitType.mono(11.5f), Kit.Sand) }
            card.lines.forEach { QalaText(it, Modifier.padding(top = 8.dp), KitType.ui(12.5f, italic = true), Kit.Sand) }
            card.note?.let { QalaText("Note: $it", Modifier.padding(top = 6.dp), KitType.ui(12.5f, italic = true), Kit.Sand) }
            card.cta?.takeUnless { bare }?.let {
                Spacer(Modifier.height(10.dp))
                PrimaryButton(it.label, onClick = { onGo(it.to) }, large = true, icon = it.icon.vector())
                card.ctaNote?.let { note -> QalaText(note, Modifier.padding(top = 6.dp), KitType.ui(12.5f, italic = true), Kit.Sand) }
            }
            card.secondary?.takeUnless { bare }?.let {
                Spacer(Modifier.height(if (card.cta == null) 10.dp else 8.dp))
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
            if (card.views.isNotEmpty() && !bare && !folded) {
                KitChips(card.views.map { it to it.label }, card.view, onPick, Modifier.padding(top = 10.dp))
            }
            if (card.exercises.isNotEmpty() && !folded) ExerciseList(card, onExercise, bare)
            card.run?.let { run ->
                Row(
                    runModifier
                        .fillMaxWidth()
                        .then(run.id?.let { id -> Modifier.clickable(onClickLabel = "Open run") { push(Route.RunDetail(id)) } } ?: Modifier)
                        .padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QalaIcon(QalaIcons.SportShoe, null, size = 20.dp, tint = Kit.Cream)
                    Column(Modifier.weight(1f)) {
                        QalaText(run.title.uppercase(), style = KitType.title(21, 1f), color = Kit.Cream)
                        QalaText(run.line, style = KitType.mono(12f, line = 1.7f), color = Kit.Sand)
                    }
                    if (run.id != null) QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = Kit.Cream)
                }
            }
            card.footnote?.takeUnless { bare }?.let { QalaText(it, Modifier.padding(top = 8.dp), KitType.ui(12.5f, italic = true), Kit.Sand) }
        }
        done?.let { DoneStamp(it.time, Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 14.dp)) }
        }
    }
}

/** "DONE" and the time, stamped at a slant. The card's eyebrow already says it to a screen reader. */
@Composable
private fun DoneStamp(time: String?, modifier: Modifier) {
    Column(
        modifier.rotate(-9f).clearAndSetSemantics { }.border(3.dp, Kit.Done, RoundedCornerShape(6.dp)).padding(horizontal = 9.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        QalaText("DONE", style = KitType.title(18, 1.1f), color = Kit.Done)
        time?.let { QalaText(it, style = KitType.mono(10f), color = Kit.Done) }
    }
}

@Composable
private fun ExerciseList(card: DayCard, onExercise: (ExerciseRef) -> Unit, bare: Boolean) {
    val rows = if (card.view == PlanView.WarmUp) card.exercises.filter { it.warmups.isNotEmpty() } else card.exercises
    // Plate faces next to the prescribed weights, as "Show plates" in Settings has them (S46).
    val gym by LocalAppContainer.current.settings.gym.collectAsState(initial = GymSettings())
    val perSide = rememberPerSide(rows.flatMap { it.plateLoads }.filterNotNull(), gym.plates, enabled = gym.rest.showPlates && card.view != PlanView.WarmUp)
    Column(Modifier.padding(top = 2.dp)) {
        rows.forEachIndexed { i, e ->
            // The drawer draws no rule under its last row.
            val rule = !bare || card.run != null || i < rows.lastIndex
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (e.exerciseId.isEmpty()) Modifier else Modifier.clickable(onClickLabel = "Open ${e.name}") { onExercise(ExerciseRef(e.exerciseId, e.equipment)) })
                    .drawBehind { if (rule) drawRect(Kit.Cream.copy(alpha = 0.14f), Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                    .defaultMinSize(minHeight = if (bare) 54.dp else 48.dp)
                    .padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    QalaText(e.name.uppercase(), Modifier.semantics { contentDescription = e.name }, KitType.title(21, 1f), Kit.Cream)
                    when (card.view) {
                        PlanView.Overview -> QalaText(e.scheme, style = KitType.mono(12f, line = 1.7f), color = Kit.Sand)
                        PlanView.EverySet -> SetLines(e.sets, e.plateLoads.map { l -> l?.let { perSide[it] } }, gym.plates.plates)
                        PlanView.WarmUp -> SetLines(e.warmups)
                    }
                }
                // The heaviest set's plates, once for the exercise, in a column of their own, beside a dumbbell, EZ or trap bar when that is what it is.
                val faces = if (card.view == PlanView.Overview) e.plateLoads.filterNotNull().maxByOrNull { it.weight }?.let { perSide[it] } else null
                val gear = gearOf(e.equipment).takeIf { it != QalaGear.Barbell }
                if (gear != null) GearSlot(gear, width = 52.dp, height = 36.dp)
                if (faces != null) PlateFaces(faces, gym.plates.plates, Modifier.width((if (bare) 158.dp else 132.dp) - if (gear != null) 60.dp else 0.dp), height = 28f)
                if (e.exerciseId.isNotEmpty() && !bare) QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = Kit.Cream)
            }
        }
        if (rows.isEmpty()) QalaText("No warm-up sets are planned.", Modifier.padding(vertical = 10.dp), KitType.ui(12.5f, italic = true), Kit.Sand)
    }
}

@Composable
private fun SetLines(sets: List<String>, faces: List<List<Double>?> = emptyList(), inventory: List<PlateEntry> = emptyList()) {
    Column {
        sets.forEachIndexed { i, text ->
            Row(Modifier.defaultMinSize(minHeight = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                QalaText("${i + 1}", Modifier.width(12.dp), KitType.mono(12f), Kit.Sand)
                QalaText(text, style = KitType.mono(12f), color = Kit.Sand)
                faces.getOrNull(i)?.let { PlateFaces(it, inventory) }
            }
        }
    }
}
