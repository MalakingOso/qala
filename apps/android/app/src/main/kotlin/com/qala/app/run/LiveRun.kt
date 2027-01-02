package com.qala.app.run

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.distanceUnit
import com.qala.data.core.RunLive
import com.qala.data.core.RunLiveStep
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutStep
import com.qala.data.model.WeightUnit
import com.qala.design.CapsText
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitLink
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import com.qala.design.kitSurface
import com.qala.design.rule

/** A treadmill run: no map, so the numbers have the screen. An outdoor run is [LiveMapRun]. */
@Composable
internal fun LiveRun(state: RunState.Active, unit: WeightUnit, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val view = LocalView.current
    val live = state.live
    val paused = state.run.paused
    val step = live?.step
    val steps = state.run.opts?.workout?.steps.orEmpty()
    // Keep screen awake & speak cues locally when indoor without the foreground service.
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val localCues = !granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    if (localCues) {
        val player = remember(context) { CuePlayer(context) }
        DisposableEffect(player) { onDispose { player.shutdown() } }
        LaunchedEffect(player, unit) {
            container.runRecording.events.collect { event ->
                cueText(event, unit)?.let(player::speak)
            }
        }
    }

    val elapsed = live?.elapsedSec ?: 0.0
    val figures = listOfNotNull(
        "Elapsed" to elapsedText(elapsed),
        step?.let { "Step" to "${it.step.index + 1} / ${steps.size.coerceAtLeast(1)}" },
    )
    val heroValue = step?.let { s -> s.remaining.sec?.let(::elapsedText) ?: s.remaining.distM?.let { distanceText(it, unit) } } ?: elapsedText(elapsed)
    val heroLabel = when {
        step == null -> "treadmill time"
        step.remaining.sec != null -> "${stepLabel(step.step.kind, step.step.intensity)} remaining"
        else -> "${distanceUnit(unit)} left"
    }

    RunPage(
        title = state.run.title,
        small = if (paused) "Paused" else "Indoor · treadmill",
        onBack = onBack,
        dot = !paused,
        quietDot = paused,
        foot = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(72.dp, 56.dp)
                        .clickable(role = Role.Button, onClickLabel = if (paused) "Resume the run" else "Pause the run") {
                            if (paused) container.runRecording.resume() else container.runRecording.pause()
                        }
                        .kitSurface(Kit.Red, Kit.PillRadius)
                        .semantics { contentDescription = if (paused) "Resume" else "Pause" },
                    contentAlignment = Alignment.Center,
                ) { QalaIcon(if (paused) QalaIcons.Play else RunIcons.Pause, null, size = 28.dp, tint = Color.White) }
                SecondaryButton("Finish run", { container.runRecording.finish() }, Modifier.weight(1f).height(56.dp))
            }
        },
    ) {
        if (step != null) {
            StepCard(step, steps.size.coerceAtLeast(1), steps.getOrNull(step.step.index + 1), unit) { container.runRecording.advance() }
        } else if (live?.workoutComplete == true) {
            KitBox("Workout complete") {
                QalaText("All intervals finished. Tap Finish run whenever you're ready.", style = KitType.ui(14f), color = Qala.colors.fg)
            }
        }
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.weight(1f))
        state.hr?.let { HeartPill(it, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp)) }
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = liveDescription(live, unit) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FitText(heroValue, KitType.title(150, 0.92f).ticking(), Qala.colors.fg, textAlign = TextAlign.Center)
            CapsText(heroLabel, style = KitType.title(13, 1.35f), color = Qala.colors.fgMuted)
        }
        // The belt: how far into the current minute.
        val minute = (elapsed / 60 % 1) * 24
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(24) { Box(Modifier.weight(1f).height(14.dp).background(if (it < minute) Kit.Red else Qala.colors.fg.copy(alpha = 0.18f))) }
        }
        val rule = Qala.colors.rule
        Row(Modifier.fillMaxWidth().drawBehind { drawRect(rule, Offset.Zero, Size(size.width, 3.dp.toPx())) }.padding(top = 13.dp)) {
            figures.forEach { (label, value) ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    CapsText(label, style = KitType.title(11, 1.35f), color = Qala.colors.fgMuted)
                    FitText(value, KitType.title(40, 1.2f).ticking(), Qala.colors.fg, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.weight(1f))
    }
}

/** The guided step: what it is, what is left of it, and what comes next. */
@Composable
private fun StepCard(step: RunLiveStep, total: Int, next: RunWorkoutStep?, unit: WeightUnit, onAdvance: () -> Unit) {
    KitBox {
        val c = Qala.colors
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .drawBehind { drawRect(c.fg, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            CapsText(
                stepLabel(step.step.kind, step.step.intensity),
                Modifier.background(if (step.step.kind == RunStepKind.Work) Kit.Red else Kit.Walk).padding(horizontal = 6.dp, vertical = 1.dp),
                KitType.title(11, 1.3f),
                BadgeInk,
            )
            CapsText("Step ${step.step.index + 1} of $total", Modifier.weight(1f).padding(start = 12.dp), KitType.title(12, 1.35f), c.fg)
            QalaText(remainingText(step, unit), style = KitType.title(26, 1f).ticking(), color = c.fg)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            val after = next?.let { "Next: ${stepLabel(it.kind, it.intensity)} ${amountText(it, unit)}".trim() } ?: "Final step"
            QalaText(after, Modifier.weight(1f), KitType.ui(13.5f), c.fg)
            KitLink("Next step", onAdvance, Modifier.padding(vertical = 6.dp))
        }
    }
}

private val BadgeInk = Color(0xFF17100B)

private fun liveDescription(live: RunLive?, unit: WeightUnit): String =
    if (live == null) "Waiting for the first position" else "${distanceText(live.distM, unit)} ${if (unit == WeightUnit.Kg) "kilometres" else "miles"}, ${spokenDuration(live.elapsedSec)}"
