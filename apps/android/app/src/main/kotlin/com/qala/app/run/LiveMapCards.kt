package com.qala.app.run

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.today.distanceUnit
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutStep
import com.qala.data.model.WeightUnit
import com.qala.design.LocalTitleFamily
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash
import java.util.Locale
import kotlin.math.roundToInt

/* The cream cards of the live map ([LiveMapRun]), and the colours and type they share with it. */

internal val Cream = Color(0xFFFFFBF4)
internal val Ink = Color(0xFF1B0E05)
internal val Muted = Color(0xFF6B5544)
internal val Tan = Color(0xFFEADCC4)
internal val Deep = Color(0xFFC2410C)
internal val Walking = Color(0xFF0F766E)
internal val Ground = Color(0xFFF4ECDF)

@Composable
internal fun Banner(state: RunState.Active, unit: WeightUnit) {
    val container = LocalAppContainer.current
    val lastSplit by container.runRecording.lastSplitSec.collectAsState()
    val live = state.live
    val steps = state.run.opts?.workout?.steps.orEmpty()
    // A single step is a plain run with a target: the mile is the better countdown there.
    val step = live?.step?.takeIf { steps.size > 1 }

    if (step != null) {
        val index = step.step.index
        val kind = step.step.kind
        val same = steps.count { it.kind == kind }
        val name = stepLabel(kind, step.step.intensity)
        BannerCard(
            icon = if (kind == RunStepKind.Work) QalaIcons.SportShoe else QalaIcons.Footprints,
            figure = remainingText(step, unit),
            label = if (same > 1) "$name · ${steps.take(index + 1).count { it.kind == kind }} of $same" else name,
        ) {
            Row(
                Modifier.fillMaxWidth().semantics { contentDescription = "Step ${index + 1} of ${steps.size}" },
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                steps.forEachIndexed { i, s ->
                    val color = if (i < index) Deep else if (i == index) Wash.Ember else Tan
                    Box(Modifier.weight(weightOf(s)).height(7.dp).background(color, CircleShape))
                }
            }
        }
        val next = steps.getOrNull(index + 1)
        Strip {
            next?.let { Box(Modifier.size(10.dp).background(if (it.kind == RunStepKind.Walk) Walking else Deep, CircleShape)) }
            QalaText(next?.let { "Then ${stepLabel(it.kind, it.intensity).lowercase()} ${amountText(it, unit)}".trim() } ?: "Last step", style = body(15, FontWeight.Bold), color = Ink, maxLines = 1)
            Row(
                Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { container.runRecording.advance() }.padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                QalaText("Next step", style = body(15, FontWeight.Bold), color = Deep, maxLines = 1)
                QalaIcon(QalaIcons.SkipForward, null, size = 16.dp, tint = Deep)
            }
        }
    } else {
        // From the distance as the card shows it, so the two always add up.
        val done = ((live?.distM ?: 0.0) / unitM(unit) * 100).roundToInt() / 100.0
        val whole = done.toInt()
        val word = if (unit == WeightUnit.Kg) "km" else "mile"
        val part = (done - whole).toFloat()
        BannerCard(
            icon = QalaIcons.Flag,
            figure = "%.2f %s".format(Locale.US, 1 - part, distanceUnit(unit)),
            label = "to $word ${whole + 1}",
        ) {
            Box(Modifier.fillMaxWidth().height(7.dp).background(Tan, CircleShape)) {
                if (part > 0.02f) Box(Modifier.fillMaxWidth(part).height(7.dp).background(Deep, CircleShape))
            }
        }
        val note = if (live?.workoutComplete == true) "Intervals done. Pause to finish." else lastSplit?.takeIf { whole >= 1 }?.let { "${word.replaceFirstChar(Char::uppercase)} $whole took ${elapsedText(it)}" }
        note?.let { Strip { QalaText(it, Modifier.padding(vertical = 10.dp, horizontal = 2.dp), body(15, FontWeight.Bold), Ink) } }
    }
}

@Composable
private fun BannerCard(icon: ImageVector, figure: String, label: String, bar: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp, 22.dp, 22.dp, 0.dp)).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(64.dp).background(Wash.Ember, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                QalaIcon(icon, null, size = 38.dp, tint = Ink)
            }
            Column {
                QalaText(figure, style = figure(52), color = Ink, maxLines = 1)
                QalaText(label, style = body(16, FontWeight.Bold), color = Muted, maxLines = 1)
            }
        }
        bar()
    }
}

/** The tab hanging under the banner's lower left corner. */
@Composable
private fun Strip(content: @Composable () -> Unit) {
    Row(
        Modifier.shadow(6.dp, RoundedCornerShape(0.dp, 0.dp, 14.dp, 14.dp)).background(Tan).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
internal fun BottomCard(state: RunState.Active, unit: WeightUnit) {
    val recording = LocalAppContainer.current.runRecording
    val live = state.live
    val paused = state.run.paused
    Column(
        Modifier.fillMaxWidth().card(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QalaText(distanceText(live?.distM ?: 0.0, unit), Modifier.alignByBaseline(), figure(76), Ink, maxLines = 1)
                QalaText(distanceUnit(unit), Modifier.alignByBaseline(), body(17, FontWeight.Normal), Muted)
            }
            if (!paused) {
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(Wash.Ember).clickable(role = Role.Button) { recording.pause() }.semantics { contentDescription = "Pause" },
                    contentAlignment = Alignment.Center,
                ) { QalaIcon(QalaIcons.Pause, null, size = 34.dp, tint = Ink) }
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
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    QalaText(value, style = figure(28), color = Ink, maxLines = 1)
                    QalaText(label, style = body(12, FontWeight.Normal), color = Muted, maxLines = 1)
                }
            }
        }
        if (paused) {
            Wide("Resume", Wash.Ember, null, QalaIcons.Play) { recording.resume() }
            Wide("Finish run", Color.Transparent, BorderStroke(2.dp, Ink), null) { recording.finish() }
            QalaText(
                "Stop, something hurts",
                Modifier.fillMaxWidth().clickable(role = Role.Button) { recording.finishWithPain() }.padding(vertical = 12.dp),
                body(14, FontWeight.Normal).copy(textDecoration = TextDecoration.Underline),
                Muted,
                TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Wide(text: String, fill: Color, border: BorderStroke?, icon: ImageVector?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape).background(fill).then(if (border != null) Modifier.border(border, shape) else Modifier).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { QalaIcon(it, null, size = 20.dp, tint = Ink) }
        QalaText(text, style = body(17, FontWeight.Bold), color = Ink)
    }
}

/** Says the run is paused, by the button or by standing still. */
@Composable
internal fun PausedPill(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.card(RoundedCornerShape(22.dp)).heightIn(min = 44.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QalaIcon(QalaIcons.Pause, null, size = 18.dp, tint = Deep)
        QalaText(text, style = body(16, FontWeight.Bold), color = Ink)
    }
}

internal fun Modifier.card(shape: Shape) = shadow(8.dp, shape).background(Cream, shape).clip(shape)

@Composable
internal fun figure(size: Int): TextStyle =
    QalaType.ticking.copy(fontFamily = LocalTitleFamily.current, fontSize = size.sp, lineHeight = (size * 1.1f).sp)

@Composable
internal fun body(size: Int, weight: FontWeight): TextStyle = QalaType.body.copy(fontSize = size.sp, lineHeight = (size * 1.3f).sp, fontWeight = weight)

/** A step's share of the bar, in seconds; a distance step counts at an easy 2.7 m/s. */
private fun weightOf(step: RunWorkoutStep): Float = (step.seconds ?: step.distanceM?.div(2.7) ?: 60.0).toFloat().coerceAtLeast(1f)
