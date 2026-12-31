package com.qala.app.workout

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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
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
import com.qala.design.LocalTitleFamily
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaTheme
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.ScalePicker
import com.qala.design.SecondaryButton
import com.qala.design.Stepper
import com.qala.design.Wash
import com.qala.design.beamerSurface

/** The open set's card, how much smaller it starts before its spring brings it up, and what a done set fades to. */
private val CreamFill = Color(0xFFF3E2C6)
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
    last: Boolean,
    saved: Boolean,
    onClick: () -> Unit,
    onRest: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
    logger: @Composable () -> Unit,
) {
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) bring.bringIntoView() }
    // A set still to do shows the load it is at now (lowered after a grind, or changed by the lifter, whose change carries to the sets after it);
    // the program's own number stays in the saved record for the scripts, and shows as the target once the set is done.
    val shownWeight = if (set.adjusted || !set.done) set.weight else set.targetWeight
    val targetReps = repsTarget(set.targetReps, set.minReps, set.amrap)
    val target = weightTimesReps(shownWeight, unit, targetReps)
    val lifted = weightTimesReps(set.weight, null, formatWeight(set.reps))
    val done = if (set.done) lifted + rpeSuffix(set.rpe) else null
    // From nothing, so the open set also pops when its exercise comes on screen.
    val pop = remember { Animatable(0f) }
    LaunchedEffect(selected) { pop.animateTo(if (selected) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow)) }
    val spent = set.done && !selected
    val shape = RoundedCornerShape(QalaTokens.radiusLg)
    // The open set is a cream card under either theme, so what is on it takes the light inks.
    QalaTheme(dark = Qala.dark && !selected, titleFamily = LocalTitleFamily.current) {
        val c = Qala.colors
        Column(
            Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bring)
                .then(
                    when {
                        selected -> Modifier
                            .padding(top = 2.dp, bottom = 6.dp)          // room for the card's shadow
                            .graphicsLayer { scaleX = 1f - PopFrom * (1f - pop.value); scaleY = scaleX }
                            .beamerSurface(CreamFill, CreamFill, QalaTokens.radiusLg, Wash.CardShadow)
                            .padding(horizontal = 6.dp)
                        spent -> Modifier.padding(vertical = 1.dp).background(c.fg.copy(alpha = 0.07f), shape)
                        else -> Modifier.drawBehind { if (!last) drawRect(c.border, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
                    },
                ),
        ) {
            // The joint-pain flag is beside the row, not part of the row's own tap.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .alpha(if (spent) DoneAlpha else 1f)
                        // The open row keeps the 44 dp touch height; the others are a little shorter so a five-set card fits under the weight, and are as wide as the card.
                        .heightIn(min = if (selected) 44.dp else 40.dp)
                        .clickable(enabled = !set.skipped, role = Role.Button, onClickLabel = "Go to set $number", onClick = onClick)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Set $number, " + (if (set.skipped) "dropped after a grind" else if (done != null) "done, $done" else target) + if (set.amrap) ", as many reps as you can" else ""
                            this.selected = selected
                        }
                        .then(if (selected) Modifier.padding(start = 2.dp) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .background(if (set.done) c.progressFill else Color.Transparent, CircleShape)
                            .border(QalaTokens.borderWidth, if (set.done) c.progressFill else if (selected) c.fg else c.borderStrong, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (set.done) QalaIcon(QalaIcons.Check, null, size = 16.dp, tint = Color.White)
                        else QalaText("$number", style = QalaType.button.copy(fontSize = 12.sp, lineHeight = 14.sp), color = if (selected) c.fg else c.fgSecondary)
                    }
                    Column(Modifier.weight(1f)) {
                        QalaText(
                            if (set.skipped) "Set $number · dropped" else "Set $number · " + (done ?: target),
                            style = QalaType.log.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal),
                            color = if ((set.done && !selected) || set.skipped) c.fgMuted else c.fg,
                            maxLines = 1,
                        )
                        // The target is a second line only when what was done differs from it ("205 × 3" is the same as "205 lb × 3").
                        if (set.done && lifted != weightTimesReps(shownWeight, null, targetReps)) QalaText("target $target", style = QalaType.hint.copy(fontSize = 11.5.sp, lineHeight = 15.sp), color = c.fgMuted, maxLines = 1)
                        if (set.adjusted && !set.done) QalaText("lowered after a grind", style = QalaType.hint.copy(fontSize = 11.5.sp, lineHeight = 15.sp), color = c.accent, maxLines = 1)
                    }
                    AnimatedVisibility(visible = saved, enter = fadeIn(), exit = fadeOut()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            QalaIcon(QalaIcons.Check, null, size = 14.dp, tint = c.progress)
                            QalaText("Saved", style = QalaType.hint.copy(fontSize = 12.sp, lineHeight = 16.sp), color = c.progress, maxLines = 1)
                        }
                    }
                    if (set.amrap) {
                        QalaText("AMRAP", Modifier.border(QalaTokens.borderWidth, c.accent, RoundedCornerShape(QalaTokens.radius)).padding(horizontal = 6.dp, vertical = 2.dp), QalaType.groupLabel.copy(fontSize = 10.sp), c.accent, maxLines = 1)
                    }
                }
                if (selected) trailing?.invoke()
            }
            if (onRest != null) {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.End) {
                    SecondaryButton("Rest", onRest, Modifier.semantics { contentDescription = "Start rest after set $number" }, small = true, icon = QalaIcons.Hourglass)
                }
            }
            if (selected) Column(Modifier.padding(top = 6.dp, bottom = 6.dp)) { logger() }
        }
    }
}

/**
 * The open set's editor, under its row in the card: reps on one line, then the RPE line (what the pick means, or what is asked), then the strip. It is as short as it can be, because the card of sets has to fit under the weight on a phone.
 */
@Composable
internal fun RepsAndRpe(set: SetState, store: WorkoutStore) {
    val c = Qala.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.bgRecessed, RoundedCornerShape(QalaTokens.radiusMd))
            .border(QalaTokens.borderWidth, c.border, RoundedCornerShape(QalaTokens.radiusMd))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Stepper(
            label = if (set.amrap) "Reps (as many as you can)" else "Reps",
            value = formatWeight(set.reps),
            onStep = { store.stepReps(it) },
            decreaseDescription = "Fewer reps",
            increaseDescription = "More reps",
            canDecrease = set.reps > 1,
            inlineLabel = "Reps",
        )
        QalaText(
            when {
                set.rpe != null -> "RPE ${formatWeight(set.rpe)} · ${rpeMeaning(set.rpe)}"
                set.targetRpe != null -> "RPE · target ${formatWeight(set.targetRpe)}, optional"
                else -> "RPE · optional"
            },
            Modifier.padding(start = 4.dp, top = 4.dp),
            QalaType.hint.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
            if (set.rpe != null) c.fg else c.fgMuted,
            maxLines = 1,
        )
        ScalePicker(
            labels = RpeValues.map { formatWeight(it) },
            selected = RpeValues.indexOf(set.rpe).takeIf { it >= 0 },
            onPick = { store.pickRpe(RpeValues[it]) },
            groupLabel = "RPE",
            describe = { "RPE ${formatWeight(RpeValues[it])}, ${rpeMeaning(RpeValues[it])}" },
            cellHeight = 44.dp,
            fontSize = 13.sp,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
}

/** The joint-pain flag (DECISIONS U18): it flags the set on the saved record. A 44 dp square at the right of the open set's row; ember when flagged. */
@Composable
internal fun PainToggle(flagged: Boolean, onClick: () -> Unit) {
    val c = Qala.colors
    Box(
        Modifier
            .size(44.dp)
            .clickable(role = Role.Switch, onClickLabel = "Flag this set as painful", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Joint pain on this set" + if (flagged) ", flagged" else ""; selected = flagged },
        contentAlignment = Alignment.Center,
    ) {
        QalaIcon(QalaIcons.TriangleAlert, null, size = 20.dp, tint = if (flagged) c.accent else c.fgMuted)
    }
}
