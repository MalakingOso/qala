package com.qala.app.run

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.font.FontWeight
import com.qala.app.LocalAppContainer
import com.qala.app.today.distanceUnit
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutStep
import com.qala.data.model.WeightUnit
import com.qala.design.Kit
import com.qala.design.KitType
import com.qala.design.OnCard
import com.qala.design.PrimaryButton
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import com.qala.design.kitSurface
import java.util.Locale
import kotlin.math.roundToInt

/* The cards of the live map ([LiveMapRun]): matte dark with a cream edge, a tan tab under the banner; and the colours they share with it. */

internal val Cream = Color(0xFFFFFBF4)          // the puck on the light map
internal val Walking = Color(0xFF0F766E)
internal val Ground = Color(0xFFD6C9B1)         // `--land`
private val IconInk = Color(0xFF17100B)
private val NextRed = Color(0xFF8F241E)
private val Figures = Kit.Cream.copy(alpha = 0.7f)

/** `.q-hang`: the interval or the mile counting down, what comes next, and how far up or down on the last run. */
@Composable
internal fun Banner(state: RunState.Active, unit: WeightUnit, past: List<PastRun>, ghost: Ghost?) {
    val container = LocalAppContainer.current
    val splits by container.runRecording.splitSecs.collectAsState()
    val live = state.live
    val steps = state.run.opts?.workout?.steps.orEmpty()
    // A single step is a plain run with a target: the mile is the better countdown there.
    val step = live?.step?.takeIf { steps.size > 1 }
    val tag = ghost?.let { g -> live?.takeIf { it.distM >= 50 }?.let { run -> g.secAt(run.distM)?.let { ghostText(it - run.movingSec, g.name) } } }

    Column {
        if (step != null) {
            val index = step.step.index
            val kind = step.step.kind
            val same = steps.count { it.kind == kind }
            val name = stepLabel(kind, step.step.intensity)
            BannerCard(
                icon = if (kind == RunStepKind.Work) RunIcons.Run else RunIcons.Walk,
                fill = if (kind == RunStepKind.Work) Kit.Red else Kit.Walk,
                figure = remainingText(step, unit),
                label = if (same > 1) "$name · ${steps.take(index + 1).count { it.kind == kind }} of $same" else name,
            ) {
                Row(
                    Modifier.fillMaxWidth().semantics { contentDescription = "Step ${index + 1} of ${steps.size}" },
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    steps.forEachIndexed { i, s ->
                        val color = if (i < index) Kit.Cream else if (i == index) Kit.Red else Kit.Cream.copy(alpha = 0.18f)
                        Box(Modifier.weight(weightOf(s)).height(9.dp).background(color))
                    }
                }
            }
            val next = steps.getOrNull(index + 1)
            Strip(last = tag == null) {
                next?.let { Box(Modifier.size(10.dp).background(if (it.kind == RunStepKind.Work) Kit.Red else Kit.Walk, CircleShape)) }
                QalaText(next?.let { "Then ${stepLabel(it.kind, it.intensity).lowercase()} ${amountText(it, unit)}".trim() } ?: "Last step", style = KitType.title(13, 1.3f), color = Kit.Ink, maxLines = 1)
                Row(
                    Modifier.heightIn(min = 40.dp).clickable(role = Role.Button) { container.runRecording.advance() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    QalaText("Next step", style = KitType.title(13, 1.3f), color = NextRed, maxLines = 1)
                    QalaIcon(QalaIcons.SkipForward, null, size = 16.dp, tint = NextRed)
                }
            }
        } else {
            // From the distance as the card shows it, so the two always add up.
            val done = ((live?.distM ?: 0.0) / unitM(unit) * 100).roundToInt() / 100.0
            val whole = done.toInt()
            val word = if (unit == WeightUnit.Kg) "km" else "mile"
            val part = (done - whole).toFloat()
            BannerCard(
                icon = RunIcons.Flag,
                fill = Kit.Red,
                figure = "%.2f %s".format(Locale.US, 1 - part, distanceUnit(unit)),
                label = "to $word ${whole + 1}",
            ) {
                Box(Modifier.fillMaxWidth().height(9.dp).background(Kit.Cream.copy(alpha = 0.18f))) {
                    if (part > 0f) Box(Modifier.fillMaxWidth(part).height(9.dp).background(Kit.Red))
                }
            }
            val last = splits.lastOrNull()?.takeIf { whole >= 1 }
            val note = if (live?.workoutComplete == true) "Intervals done. Pause to finish." else last?.let { "${word.replaceFirstChar(Char::uppercase)} $whole took ${elapsedText(it)}" }
            // Only when the mile just run beats every one of the last four weeks, this run's own included.
            val best = bestSplitSec(past, unit)
            val record = last != null && best != null && last < best && last == splits.min()
            note?.let {
                Strip(last = tag == null) {
                    QalaText(it, Modifier.padding(vertical = 11.dp), KitType.title(13, 1.3f), Kit.Ink)
                    if (record) Stamp("Best in 4 weeks", 12, Modifier.padding(vertical = 6.dp), fill = Kit.Card)
                }
            }
        }
        tag?.let {
            val shape = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
            QalaText(it, Modifier.shadow(6.dp, shape).background(Kit.Paper, shape).padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 8.dp), KitType.mono(12f, FontWeight.Medium), Kit.Ink, maxLines = 1)
        }
    }
}

/** `.q-banner`: the countdown in large figures beside its icon, over a bar. */
@Composable
private fun BannerCard(icon: ImageVector, fill: Color, figure: String, label: String, bar: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .card(RoundedCornerShape(22.dp, 22.dp, 22.dp, 0.dp), 3.dp)
            .padding(horizontal = 17.dp, vertical = 13.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(58.dp).background(fill), contentAlignment = Alignment.Center) {
                QalaIcon(icon, null, size = 34.dp, tint = IconInk)
            }
            Column {
                QalaText(figure, style = KitType.title(52, 0.95f).ticking(), color = Kit.Cream, maxLines = 1)
                QalaText(label, Modifier.padding(start = 2.dp), KitType.title(14, 1.35f), Kit.Cream.copy(alpha = 0.75f), maxLines = 1)
            }
        }
        bar()
    }
}

/** `.q-strip`: the tab hanging under the banner's lower left corner. */
@Composable
private fun Strip(last: Boolean, content: @Composable () -> Unit) {
    val radius = if (last) 14.dp else 0.dp
    val shape = RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
    Row(
        Modifier.shadow(6.dp, shape).background(Kit.Tan, shape).heightIn(min = 40.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** `.q-bottom`: the distance, the pause, the figures, and on a paused run the ways out. */
@Composable
internal fun BottomCard(state: RunState.Active, unit: WeightUnit) {
    val recording = LocalAppContainer.current.runRecording
    val live = state.live
    val paused = state.run.paused
    OnCard {
        Column(
            Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp), 3.dp).padding(start = 19.dp, end = 19.dp, top = 13.dp, bottom = 15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 76.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QalaText(distanceText(live?.distM ?: 0.0, unit), Modifier.alignByBaseline(), KitType.title(82, 0.9f).ticking(), Kit.Cream, maxLines = 1)
                    QalaText(distanceUnit(unit), Modifier.alignByBaseline(), KitType.mono(15f, FontWeight.Medium), Figures)
                }
                if (!paused) {
                    Box(
                        Modifier.size(76.dp).clip(RoundedCornerShape(30.dp)).clickable(role = Role.Button) { recording.pause() }
                            .kitSurface(Kit.Red, 30.dp).semantics { contentDescription = "Pause" },
                        contentAlignment = Alignment.Center,
                    ) { QalaIcon(RunIcons.PauseBold, null, size = 34.dp, tint = IconInk) }
                }
            }
            // A walk-run goes by the talk test, so it is given no pace to chase.
            // The time is the moving time, which an auto-pause holds: the clock the average, the splits and the cues go by.
            val figures = listOfNotNull(
                "time" to elapsedText(live?.movingSec ?: 0.0),
                ("pace now" to paceText(live?.current?.paceSecPerM.takeUnless { live?.paused == true }, unit)).takeUnless { state.run.isWalkRun },
                ("average" to paceText(live?.avg?.paceSecPerM, unit)).takeUnless { state.run.isWalkRun },
                state.hr?.let { "heart rate" to it.toString() },
            )
            Row(Modifier.fillMaxWidth()) {
                figures.forEach { (label, value) ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                        QalaText(value, style = KitType.title(27, 1.05f).copy(letterSpacing = (-0.02).em).ticking(), color = Kit.Cream, maxLines = 1)
                        QalaText(label, style = KitType.mono(11f), color = Figures, maxLines = 1)
                    }
                }
            }
            if (paused) {
                PrimaryButton("Resume", { recording.resume() }, icon = QalaIcons.Play)
                SecondaryButton("Finish run", { recording.finish() })
            }
        }
    }
}

/** `.q-pausedpill`: says the run is paused, by the button or by standing still. */
@Composable
internal fun PausedPill(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.card(RectangleShape, 3.dp).padding(horizontal = 23.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QalaIcon(RunIcons.Pause, null, size = 18.dp, tint = Kit.Red)
        QalaText(text, style = KitType.title(16, 1.35f), color = Kit.Cream)
    }
}

/** A card floating on the map: the dark fill, a [border] of cream and a shadow. */
internal fun Modifier.card(shape: Shape, border: Dp = 2.dp) = shadow(8.dp, shape).background(Kit.Card, shape).border(border, Kit.Cream, shape).clip(shape)

/** A step's share of the bar, in seconds; a distance step counts at an easy 2.7 m/s. */
private fun weightOf(step: RunWorkoutStep): Float = (step.seconds ?: step.distanceM?.div(2.7) ?: 60.0).toFloat().coerceAtLeast(1f)
