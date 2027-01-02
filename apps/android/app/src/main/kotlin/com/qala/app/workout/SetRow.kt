package com.qala.app.workout

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.PaddingValues
import com.qala.app.run.Stamp
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.widthIn
import com.qala.design.KitType
import androidx.compose.ui.text.style.TextAlign
import com.qala.design.kitCard
import com.qala.design.OnCard
import com.qala.design.Kit
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.data.model.WeightUnit
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.ScalePicker
import com.qala.design.SecondaryButton
import com.qala.design.Stepper

/** The open set's card, how much smaller it starts before its spring brings it up, and what a done set fades to. */
private const val PopFrom = 0.06f
private const val DoneAlpha = 0.55f

/** The RPE strip's cells, in half steps (DESIGN 7.5). */
private val RpeValues = listOf(7.0, 7.5, 8.0, 8.5, 9.0, 9.5, 10.0)

/** What an RPE means in reps left in the tank, under the strip once one is picked. */
private fun rpeMeaning(rpe: Double): String = when (rpe) {
    10.0 -> "no reps left"
    9.5 -> "maybe one more rep"
    9.0 -> "one in the tank"
    8.5 -> "one or two in the tank"
    8.0 -> "two in the tank"
    7.5 -> "two or three in the tank"
    else -> "three in the tank"
}

/**
 * One set of the exercise as a row, the progress of the exercise (DECISIONS U18): a number or a check, the prescription,
 * what was done once it is, and a "Saved" check for a moment after an edit of it was kept. A set a grind dropped is struck out
 * and one it lowered says so. The selected row opens into the logger ([logger]) as a cream card that pops up on a spring, inside the list's
 * own edges (S73). A done row is greyed.
 */
@Composable
internal fun SetRow(
    number: Int,
    set: SetState,
    unit: WeightUnit,
    selected: Boolean,
    saved: Boolean,
    newBest: Boolean,
    onClick: () -> Unit,
    onRest: (() -> Unit)?,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    logger: @Composable () -> Unit,
) {
    // A set still to do shows the load it is at now (lowered after a grind, or changed by the lifter, whose change carries to the sets after it);
    // the program's own number stays in the saved record for the scripts, and shows as the target once the set is done.
    val shownWeight = if (set.adjusted || !set.done) set.weight else set.targetWeight
    val targetReps = repsTarget(set.targetReps, set.minReps, set.amrap)
    val target = weightTimesReps(shownWeight, unit, targetReps)
    val lifted = weightTimesReps(set.weight, null, formatWeight(set.reps))
    val done = if (set.done) lifted + rpeSuffix(set.rpe) else null
    // Pops as a set is opened, not for one already open when the screen comes back.
    val pop = remember { Animatable(if (selected) 1f else 0f) }
    LaunchedEffect(selected) { pop.animateTo(if (selected) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow)) }
    val spent = set.done && !selected
    OnCard {
        Column(
            modifier
                .fillMaxWidth()
                .graphicsLayer { if (selected) { scaleX = 1f - PopFrom * (1f - pop.value); scaleY = scaleX } }
                .kitCard()
                .clip(RoundedCornerShape(Kit.CardRadius))
                // `.q-set.open`: a red edge down the whole left side.
                .drawWithContent {
                    drawContent()
                    if (selected) drawRect(Kit.Red, Offset.Zero, Size(6.dp.toPx(), size.height))
                },
        ) {
            // The joint-pain flag is beside the row, not part of the row's own tap.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .alpha(if (spent) DoneAlpha else 1f)
                        .clickable(enabled = !set.skipped, role = Role.Button, onClickLabel = "Go to set $number", onClick = onClick)
                        .heightIn(min = 60.dp)
                        .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = if (selected) 0.dp else 16.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Set $number, " + (if (set.skipped) "dropped after a grind" else if (done != null) "done, $done" else target) + (if (set.amrap) ", as many reps as you can" else "") + if (newBest) ", new best" else ""
                            this.selected = selected
                        },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // `.q-set .row i`: a square with the set's number, filled once it is done.
                    Box(
                        Modifier.size(24.dp).background(if (set.done) Kit.Cream else Color.Transparent).border(2.dp, Kit.Cream),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (set.done) QalaIcon(QalaIcons.Check, null, size = 16.dp, tint = Kit.Card)
                        else QalaText("$number", style = KitType.mono(12f, FontWeight.Medium), color = Kit.Cream)
                    }
                    Column(Modifier.weight(1f)) {
                        QalaText(
                            if (set.skipped) "Set $number · dropped" else "Set $number · " + (done ?: target),
                            style = KitType.mono(if (selected) 13.5f else 14f, if (selected) FontWeight.Medium else FontWeight.Normal),
                            color = if (set.skipped) Qala.colors.fgMuted else Qala.colors.fg,
                            maxLines = 2,
                        )
                        // The target is a second line only when what was done differs from it ("205 × 3" is the same as "205 lb × 3").
                        if (set.done && lifted != weightTimesReps(shownWeight, null, targetReps)) QalaText("target $target", style = KitType.ui(11f, italic = true), color = Qala.colors.fgMuted, maxLines = 1)
                        if (set.adjusted && !set.done) QalaText("lowered after a grind", style = KitType.ui(11f, FontWeight.SemiBold, italic = true), color = Kit.RedOnCard, maxLines = 1)
                    }
                    AnimatedVisibility(visible = saved, enter = fadeIn(), exit = fadeOut()) {
                        QalaText("Saved", style = KitType.title(12), color = Kit.RedOnCard, maxLines = 1)
                    }
                    if (set.amrap) {
                        QalaText("AMRAP", Modifier.border(2.dp, Kit.RedOnCard).padding(horizontal = 6.dp, vertical = 2.dp), KitType.title(10), Kit.RedOnCard, maxLines = 1)
                    }
                }
                // `.q-stamp`, outside the faded part: a done row's best stays at full strength.
                if (newBest) Stamp("New best", 13, Modifier.padding(end = 14.dp), pad = PaddingValues(horizontal = 6.dp, vertical = 2.dp))
                if (selected) Box(Modifier.padding(end = 4.dp)) { trailing?.invoke() }
            }
            // A card that is not the open one says its reps large: what was done, or what is planned and dimmed.
            if (!selected && !set.skipped) {
                QalaText(
                    if (set.done) formatWeight(set.reps) else targetReps,
                    Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { },
                    KitType.title(72, 1f), if (set.done) Kit.Cream else Kit.Cream.copy(alpha = 0.35f), textAlign = TextAlign.Center, maxLines = 1,
                )
                QalaText(
                    "REPS", Modifier.fillMaxWidth().padding(bottom = 16.dp).clearAndSetSemantics { },
                    KitType.title(12), Qala.colors.fgMuted, textAlign = TextAlign.Center,
                )
            }
            if (onRest != null) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.End) {
                    SecondaryButton("Rest", onRest, Modifier.semantics { contentDescription = "Start rest after set $number" }, small = true, icon = QalaIcons.Hourglass)
                }
            }
            if (selected) Column(Modifier.padding(start = 18.dp, end = 16.dp, bottom = 16.dp)) { logger() }
        }
    }
}

/**
 * `.q-edit`, the open set's editor: the reps that earn the next increase, the reps on one line, then the RPE line (what the pick means,
 * or what is asked) and the strip.
 */
@Composable
internal fun RepsAndRpe(set: SetState, store: WorkoutStore, topReps: Int? = null) {
    Column(Modifier.fillMaxWidth()) {
        if (topReps != null) {
            QalaText(
                buildAnnotatedString {
                    append("Reps per set for next weight increase: ")
                    withStyle(KitType.title(18).toSpanStyle().copy(color = Kit.Cream, fontStyle = FontStyle.Normal)) { append("$topReps") }
                },
                Modifier.padding(bottom = 8.dp), KitType.ui(12f, italic = true), Qala.colors.fgMuted,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            QalaText(if (set.amrap) "REPS, AS MANY AS YOU CAN" else "REPS", Modifier.weight(1f), KitType.title(12), Qala.colors.fgMuted)
            RepButton(QalaIcons.Minus, "Fewer reps", set.reps > 1) { store.stepReps(-1) }
            QalaText(formatWeight(set.reps), Modifier.widthIn(min = 52.dp).semantics { contentDescription = "Reps, ${formatWeight(set.reps)}" }, KitType.title(40, 1f), Kit.Cream, textAlign = TextAlign.Center, maxLines = 1)
            RepButton(QalaIcons.Plus, "More reps", true) { store.stepReps(1) }
        }
        QalaText(
            when {
                set.rpe != null -> "RPE ${formatWeight(set.rpe)} · ${rpeMeaning(set.rpe)}"
                set.targetRpe != null -> "RPE · target ${formatWeight(set.targetRpe)}, optional"
                else -> "RPE · optional"
            },
            Modifier.padding(top = 6.dp, bottom = 4.dp),
            KitType.ui(11.5f, italic = true),
            Qala.colors.fgMuted,
            maxLines = 1,
        )
        Row(Modifier.fillMaxWidth().border(2.dp, Kit.Cream).padding(2.dp).semantics { contentDescription = "RPE" }) {
            RpeValues.forEachIndexed { i, rpe ->
                val on = set.rpe == rpe
                Box(
                    Modifier
                        .weight(1f)
                        .drawBehind { if (i > 0) drawRect(Kit.Cream.copy(alpha = 0.3f), Offset.Zero, Size(1.dp.toPx(), size.height)) }
                        .background(if (on) Kit.Red else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton) { store.pickRpe(rpe) }
                        .semantics { contentDescription = "RPE ${formatWeight(rpe)}, ${rpeMeaning(rpe)}" }
                        .heightIn(min = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    QalaText(formatWeight(rpe), style = KitType.mono(13f, FontWeight.Medium), color = if (on) Color.White else Kit.Cream, maxLines = 1)
                }
            }
        }
    }
}

/** A 42 by 38 square step button of the editor. */
@Composable
private fun RepButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(42.dp, 38.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .border(2.dp, Kit.Cream)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        QalaIcon(icon, null, size = 22.dp, tint = Kit.Cream)
    }
}

/** The joint-pain flag (DECISIONS U18): it flags the set on the saved record. At the right of the open set's row; red when flagged. */
@Composable
internal fun PainToggle(flagged: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp, 42.dp)
            .background(if (flagged) Kit.Red else Color.Transparent)
            .clickable(role = Role.Switch, onClickLabel = "Flag this set as painful", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Joint pain on this set" + if (flagged) ", flagged" else ""; selected = flagged },
        contentAlignment = Alignment.Center,
    ) {
        QalaIcon(QalaIcons.TriangleAlert, null, size = 22.dp, tint = if (flagged) Color.White else Kit.Cream)
    }
}
