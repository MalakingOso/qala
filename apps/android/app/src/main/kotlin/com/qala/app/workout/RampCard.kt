package com.qala.app.workout

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import com.qala.app.exercise.gearOf
import com.qala.data.model.BarLoad
import com.qala.design.CapsText
import com.qala.design.KitType
import com.qala.design.kitCard
import com.qala.design.OnCard
import com.qala.design.Kit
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


/**
 * The warm-up of an exercise, one card of quiet dark glass above the work sets. Its open step opens in place: the weight with its
 * minus and plus, the loaded bar, its plates (S60). Nothing on it is ember: that is left to the log button (S67). The other steps are one line each. When the last step is ticked, or Skip is
 * tapped, the card folds to one line and the work set's weight takes the hero above it, in one movement.
 */
@Composable
internal fun RampCard(page: Int, ex: ExerciseState, rampIdx: Int?, store: WorkoutStore, isCurrent: Boolean, showPlates: Boolean, plates: Map<BarLoad, PlateHint>, inventory: List<PlateEntry>) {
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
            OnCard { Column(Modifier.fillMaxWidth().kitCard().clip(RoundedCornerShape(Kit.CardRadius)).padding(bottom = 8.dp)) {
                // `.q-ramp header`: a cream band with the count and Skip.
                Row(Modifier.fillMaxWidth().background(Kit.Cream).padding(horizontal = 10.dp, vertical = 2.dp).heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
                    CapsText(
                        "Warm-up · " + if (rampIdx != null) "${rampIdx + 1} of ${ex.ramps.size}" else "$ticked of ${ex.ramps.size} ticked",
                        Modifier.weight(1f), KitType.title(12, 1.3f), Kit.Card, maxLines = 1,
                    )
                    // The warm-up can be ended whole: its steps left count as done and the logger goes to the work sets.
                    if (rampIdx != null) {
                        Box(
                            Modifier.clickable(enabled = isCurrent, role = Role.Button, onClickLabel = "Skip the rest of the warm-up") { store.finishRamp() }.padding(horizontal = 8.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) { QalaText("Skip", style = KitType.title(13), color = Kit.Card, maxLines = 1) }
                    } else {
                        Box(Modifier.size(36.dp).clickable(role = Role.Button, onClickLabel = "Fold the warm-up sets") { listed = false }, contentAlignment = Alignment.Center) {
                            QalaIcon(QalaIcons.ChevronDown, null, size = 18.dp, tint = Kit.Card)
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
                        faces = ex.bar?.takeIf { showPlates && !step.bar }?.let { plates[BarLoad(it, step.load)]?.perSide },
                        inventory = inventory,
                        onTick = { store.tickRamp(page, i) },
                        onPick = { store.pickRamp(i) },
                    ) {
                        val sleeve = rememberSleeve(showPlates, ex.bar, step.load, step.bar, plates, inventory)
                        WeightHero(
                            step.load, ex.unit, store::stepRamp, store::setRampLoad,
                            interactive = isCurrent, sleeve = sleeve, gear = gearOf(ex.equipment), compact = true, fixed = step.bar, note = if (step.bar) "Empty bar" else null,
                            figureSp = 80, sleeveDp = RampSleeveHeightDp,
                        )
                    }
                }
            } }
        }
    }
}

/** The height of the bar under the open warm-up step's weight: the plates read, and the card still leaves room for the steps and the sets under it. */
private const val RampSleeveHeightDp = 96f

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
    val shape = RoundedCornerShape(18.dp)
    // `.q-rr`: a lighter tile per step, the open one with the red edge.
    Column(
        Modifier
            .padding(start = 8.dp, end = 8.dp, top = 8.dp)
            .fillMaxWidth()
            .bringIntoViewRequester(bring)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.07f))
            .drawWithContent {
                drawContent()
                if (open) drawRect(Kit.Red, Offset.Zero, Size(6.dp.toPx(), size.height))
            },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .padding(start = 2.dp)
                    .size(44.dp)
                    .toggleable(value = step.done, enabled = enabled, role = Role.Checkbox, onValueChange = { onTick() })
                    .semantics { contentDescription = "Warm-up set $number, $load times ${step.reps}, rest ${formatClock(step.restSec)}" + if (step.done) ", done" else "" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(24.dp).background(if (step.done) Kit.Cream else Color.Transparent).border(2.dp, Kit.Cream), contentAlignment = Alignment.Center) {
                    if (step.done) QalaIcon(QalaIcons.Check, null, size = 18.dp, tint = Kit.Card)
                }
            }
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 58.dp)
                    .clickable(enabled = enabled && !step.done && !open, role = Role.Button, onClickLabel = "Open warm-up set $number", onClick = onPick)
                    .alpha(if (step.done) 0.55f else 1f)
                    .padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = if (open) "W$number · ${step.reps} ${if (step.reps == 1) "rep" else "reps"}" else "W$number $load × ${step.reps}"
                QalaText(label, style = KitType.mono(13f, FontWeight.Medium), color = Kit.Cream, maxLines = 1)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!open && faces != null) faces.forEach { PlateFace(it, inventory, RampFaceDp) }
                }
                QalaText("rest ${formatClock(step.restSec)}", Modifier.padding(end = 4.dp), KitType.ui(11f, italic = true), Kit.Sand, maxLines = 1)
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(200, delayMillis = 60)) + expandVertically(tween(260)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(220)),
        ) {
            Column(Modifier.padding(start = 14.dp, end = 10.dp, bottom = 6.dp)) { detail() }
        }
    }
}

/** The folded warm-up: one line saying how much of it was done, which opens it. */
@Composable
private fun RampSummary(ticked: Int, total: Int, onClick: () -> Unit) {
    OnCard {
        Row(
            Modifier
                .fillMaxWidth()
                .kitCard()
                .clickable(role = Role.Button, onClickLabel = "Show the warm-up sets", onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 11.dp)
                .semantics(mergeDescendants = true) { contentDescription = "Warm-up sets, $ticked of $total ticked" },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QalaIcon(QalaIcons.ChevronRight, null, size = 16.dp, tint = Kit.Cream)
            QalaText("Warm-up sets", Modifier.weight(1f), KitType.title(13), Kit.Cream, maxLines = 1)
            QalaText("$ticked of $total ticked", style = KitType.mono(11f), color = Kit.Sand, maxLines = 1)
        }
    }
}

/** The height of a plate face on a ramp row, small enough that a row stays a single line of weight and a line of plates. */
private const val RampFaceDp = 16f
