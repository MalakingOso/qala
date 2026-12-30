package com.qala.app.workout

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.plates.PlateFace
import com.qala.data.core.PlateEntry
import com.qala.data.model.WeightUnit
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.Wash

private val RampGlass = Color(24, 14, 8, 132)

/**
 * The warm-up of an exercise, one card of quiet dark glass above the work sets. Its open step opens in place: the weight with its
 * minus and plus, the loaded bar, its plates (S60). Nothing on it is ember: that is left to the log button (S67). The other steps are one line each. When the last step is ticked, or Skip is
 * tapped, the card folds to one line and the work set's weight takes the hero above it, in one movement.
 */
@Composable
internal fun RampCard(page: Int, ex: ExerciseState, rampIdx: Int?, store: WorkoutStore, isCurrent: Boolean, showPlates: Boolean, plates: Map<Double, PlateHint>, inventory: List<PlateEntry>) {
    var listed by remember(page) { mutableStateOf(false) }
    val ticked = ex.ramps.count { it.done }
    val folded = rampIdx == null && !listed
    AnimatedContent(
        targetState = folded,
        transitionSpec = { (fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(120))).using(SizeTransform(clip = false)) },
        label = "warm-up card",
    ) { isFolded ->
        if (isFolded) {
            RampSummary(ticked = ticked, total = ex.ramps.size, onClick = { listed = true })
        } else {
            val shape = RoundedCornerShape(QalaTokens.radius)
            Column(Modifier.fillMaxWidth().background(RampGlass, shape).border(1.dp, Color.White.copy(alpha = 0.14f), shape).padding(8.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    QalaText(
                        "WARM-UP · " + if (rampIdx != null) "${rampIdx + 1} OF ${ex.ramps.size}" else "$ticked OF ${ex.ramps.size} TICKED",
                        Modifier.weight(1f), Wash.Kicker, Color.White.copy(alpha = 0.75f), maxLines = 1,
                    )
                    // The warm-up can be ended whole: its steps left count as done and the logger goes to the work sets.
                    if (rampIdx != null) {
                        Box(
                            Modifier.heightIn(min = 44.dp).clickable(enabled = isCurrent, role = Role.Button, onClickLabel = "Skip the rest of the warm-up") { store.finishRamp() }.padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) { QalaText("Skip", style = Wash.Small, color = Wash.Text, maxLines = 1) }
                    } else {
                        Box(Modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = "Fold the warm-up sets") { listed = false }, contentAlignment = Alignment.Center) {
                            QalaIcon(QalaIcons.ChevronDown, null, size = 18.dp, tint = Wash.Text2)
                        }
                    }
                }
                ex.ramps.forEachIndexed { i, step ->
                    RampRow(
                        number = i + 1,
                        step = step,
                        open = i == rampIdx,
                        enabled = isCurrent,
                        unit = ex.unit,
                        faces = if (showPlates && ex.barbell && !step.bar) plates[step.load]?.perSide else null,
                        inventory = inventory,
                        onTick = { store.tickRamp(page, i) },
                        onPick = { store.pickRamp(i) },
                    ) {
                        val sleeve = rememberSleeve(showPlates, ex.barbell, step.load, step.bar, plates, inventory)
                        WeightHero(
                            step.load, ex.unit, store::stepRamp, store::setRampLoad,
                            interactive = isCurrent, sleeve = sleeve, compact = true, fixed = step.bar, note = if (step.bar) "Empty bar" else null,
                            figureSp = 64, sleeveDp = RampSleeveHeightDp,
                        )
                    }
                }
            }
        }
    }
}

/** The height of the bar under the open warm-up step's weight: the plates read, and the card still leaves room for the steps and the sets under it. */
private const val RampSleeveHeightDp = 72f

/**
 * One step of the ramp: "W1 · 95 lb × 5", the plates of one side as small faces, and the rest after it. The circle ticks it (and starts that
 * short rest), and again takes the tick back. Tapping the rest of the row opens it, ahead of its turn if need be, and the open step is the one
 * the log button logs: [detail] (its weight and bar) expands under its line. Nothing here is logged: no RPE, and it never reaches progression.
 */
@Composable
private fun RampRow(
    number: Int,
    step: RampSetState,
    open: Boolean,
    enabled: Boolean,
    unit: WeightUnit,
    faces: List<Double>?,
    inventory: List<PlateEntry>,
    onTick: () -> Unit,
    onPick: () -> Unit,
    detail: @Composable () -> Unit,
) {
    val c = Qala.colors
    val load = if (step.bar) "Bar" else "${formatWeight(step.load)} ${unitLabel(unit)}"
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(open) { if (open) bring.bringIntoView() }
    val shape = RoundedCornerShape(QalaTokens.radius)
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bring)
            .then(if (open) Modifier.background(Color.White.copy(alpha = 0.07f), shape).border(1.dp, Color.White.copy(alpha = 0.16f), shape).padding(horizontal = 4.dp, vertical = 2.dp) else Modifier),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .toggleable(value = step.done, enabled = enabled, role = Role.Checkbox, onValueChange = { onTick() })
                    .semantics { contentDescription = "Warm-up set $number, $load times ${step.reps}, rest ${formatClock(step.restSec)}" + if (step.done) ", done" else "" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .background(if (step.done) c.progressFill else Color.Transparent, CircleShape)
                        .border(QalaTokens.borderWidth, if (step.done) c.progressFill else if (open) Wash.Sand else Wash.Text2, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (step.done) QalaIcon(QalaIcons.Check, null, size = 12.dp, tint = Color.White)
                }
            }
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clickable(enabled = enabled && !step.done && !open, role = Role.Button, onClickLabel = "Open warm-up set $number", onClick = onPick),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = if (open) "W$number · ${step.reps} ${if (step.reps == 1) "rep" else "reps"}" else "W$number $load × ${step.reps}"
                QalaText(label, style = QalaType.log.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), color = if (step.done) Wash.Text2 else Wash.Text, maxLines = 1)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!open && faces != null) faces.forEach { PlateFace(it, inventory, RampFaceDp) }
                }
                QalaText("rest ${formatClock(step.restSec)}", Modifier.padding(end = 6.dp), QalaType.hint.copy(fontSize = 11.sp, lineHeight = 14.sp), Wash.Text2, maxLines = 1)
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(200, delayMillis = 60)) + expandVertically(tween(260)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(220)),
        ) {
            Column(Modifier.padding(bottom = 6.dp)) { detail() }
        }
    }
}

/** The folded warm-up: one line saying how much of it was done, which opens it. */
@Composable
private fun RampSummary(ticked: Int, total: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(QalaTokens.radius)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(RampGlass, shape)
            .border(QalaTokens.borderWidth, Wash.Text2.copy(alpha = 0.4f), shape)
            .clickable(role = Role.Button, onClickLabel = "Show the warm-up sets", onClick = onClick)
            .padding(horizontal = 10.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Warm-up sets, $ticked of $total ticked" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = Wash.Text2)
        QalaText("Warm-up sets", style = QalaType.log.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), color = Wash.Text, maxLines = 1)
        QalaText("$ticked of $total ticked", Modifier.weight(1f), QalaType.hint.copy(fontSize = 11.sp, lineHeight = 14.sp), Wash.Text2, TextAlign.End, maxLines = 1)
    }
}

/** The height of a plate face on a ramp row, small enough that a row stays a single line of weight and a line of plates. */
private const val RampFaceDp = 16f
