package com.qala.app.run

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.today.distanceUnit
import com.qala.data.core.RunLive
import com.qala.data.core.RunLiveStep
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutStep
import com.qala.data.model.WeightUnit
import com.qala.design.GroupLabel
import com.qala.design.LinkButton
import com.qala.design.LocalBarClearance
import com.qala.design.PinnedBar
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.SecondaryButton
import com.qala.design.Wash
import com.qala.design.WashCard
import com.qala.design.WashPage
import com.qala.design.WashScrim
import com.qala.design.beamerSurface

/** The pause button and Finish run beside it: what the pinned bar adds over the page's own bottom padding. */
private val LiveControl = 72.dp

/** The Live head's height, over-reserved (the status gap, two title lines under the kicker, the page's top padding) so centring the figures never makes the page scroll. */
private val LiveHeadReserve = 12.dp + 84.dp + 16.dp

/** A treadmill run: no map, so the numbers have the screen. An outdoor run is [LiveMapRun]. */
@Composable
internal fun LiveRun(state: RunState.Active, unit: WeightUnit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val view = LocalView.current
    val c = Qala.colors
    val live = state.live
    val paused = state.run.paused
    val step = live?.step
    val steps = state.run.opts?.workout?.steps.orEmpty()
    val nextStep = step?.let { steps.getOrNull(it.step.index + 1) }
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

    val figures = listOfNotNull(
        "Elapsed" to elapsedText(live?.elapsedSec ?: 0.0),
        step?.let { "Step" to "${it.step.index + 1} / ${steps.size.coerceAtLeast(1)}" },
        state.hr?.let { "HR" to it.toString() },
    )

    val heroValue = step?.let { s -> s.remaining.sec?.let(::elapsedText) ?: s.remaining.distM?.let { distanceText(it, unit) } }
        ?: elapsedText(live?.elapsedSec ?: 0.0)
    val heroLabel = when {
        step == null -> "treadmill time"
        step.remaining.sec != null -> "${stepLabel(step.step.kind, step.step.intensity)} remaining"
        else -> "${distanceUnit(unit)} left"
    }

    // The figures sit centred between the head and the bar. The page scrolls, so its content has no height to centre in: the screen's own
    // is taken here, and the head, the bar and the bottom padding come off it.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = (maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - LiveHeadReserve - LocalBarClearance.current - 16.dp - LiveControl).coerceAtLeast(0.dp)
        WashPage(
            scroll = rememberScrollState(),
            scrim = WashScrim.Soft,
            head = { LiveHead(state.run.title, paused) },
            pinned = {
                PinnedBar {
                    // A square ember button, the DESIGN 7.14 pause. 72 dp so a thumb finds it with a hand that is moving.
                    Box(
                        Modifier
                            .size(LiveControl)
                            .beamerSurface(c.accent, Color.Transparent, QalaTokens.radiusMd, c.shadowCta, 0.dp)
                            .clickable(role = Role.Button, onClickLabel = if (paused) "Resume the run" else "Pause the run") {
                                if (paused) container.runRecording.resume() else container.runRecording.pause()
                            }
                            .semantics { contentDescription = if (paused) "Resume" else "Pause" },
                        contentAlignment = Alignment.Center,
                    ) {
                        QalaIcon(if (paused) QalaIcons.Play else QalaIcons.Pause, null, size = 32.dp, tint = c.onAccent)
                    }
                    Spacer(Modifier.width(6.dp))          // 14 dp between the two, so a thumb on Pause does not land on Finish
                    SecondaryButton("Finish run", { container.runRecording.finish() }, Modifier.weight(1f).height(LiveControl))
                }
            },
        ) {
            // The numbers: the guided banner, the hero figure, the figures grid and the pain exit.
            Column(Modifier.fillMaxWidth().heightIn(min = room), verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically)) {
                if (step != null) {
                    GuidedStepBanner(
                        step = step,
                        totalSteps = steps.size.coerceAtLeast(1),
                        next = nextStep,
                        unit = unit,
                        onAdvance = { container.runRecording.advance() },
                    )
                } else if (live?.workoutComplete == true) {
                    WashCard {
                        GroupLabel("Workout complete", color = Wash.Teal)
                        QalaText("All intervals finished. Tap Finish run whenever you're ready.", Modifier.padding(top = 4.dp), QalaType.body, c.fg)
                    }
                }
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = liveDescription(live, unit) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    FitFigure(heroValue, 128, textAlign = TextAlign.Center)
                    WashLabel(heroLabel, Modifier.padding(top = 10.dp), TextAlign.Center)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Wash.Line))
                Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    figures.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { (label, value) -> WashFigure(label, value, 42, Modifier.weight(1f), TextAlign.Center) }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LinkButton(
                        "Stop, something hurts",
                        onClick = { container.runRecording.finishWithPain() },
                        color = Wash.Text2,
                    )
                }
            }
            Spacer(Modifier.height(LiveControl))          // the pinned bar is this tall over the last row
        }
    }
}

@Composable
private fun GuidedStepBanner(
    step: RunLiveStep,
    totalSteps: Int,
    next: RunWorkoutStep?,
    unit: WeightUnit,
    onAdvance: () -> Unit,
) {
    val c = Qala.colors
    val badgeColor = when (step.step.kind) {
        RunStepKind.Walk -> Wash.Teal            // distinct calm teal for Walk — never recovery colour
        RunStepKind.Work -> c.accent
        RunStepKind.Recover -> Color(0xFF60A5FA)
        RunStepKind.Warmup, RunStepKind.Cooldown -> c.fgMuted
    }
    WashCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(badgeColor.copy(alpha = 0.2f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    QalaText(stepLabel(step.step.kind, step.step.intensity).uppercase(), style = QalaType.groupLabel, color = badgeColor)
                }
                QalaText("Step ${step.step.index + 1} of $totalSteps", style = QalaType.hint, color = c.fgMuted)
            }
            QalaText(remainingText(step, unit), style = QalaType.log, color = c.fg)
        }
        val nextText = next?.let { "Next: ${stepLabel(it.kind, it.intensity)} ${amountText(it, unit)}".trim() } ?: "Final step"
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            QalaText(nextText, style = QalaType.hint, color = c.fgSecondary)
            LinkButton("Next step", onClick = onAdvance)
        }
    }
}

/**
 * The Live head. [ScreenHead] has no room for the ember dot that says the run is happening, so this draws the kicker with it, and the
 * 30 sp title the board has, in the same faces. A paused run's dot goes quiet.
 */
@Composable
private fun LiveHead(title: String, paused: Boolean) {
    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 8.dp).size(8.dp).background(if (paused) Wash.Line else Wash.ChartEmber, CircleShape))
            val tag = if (paused) "Paused" else "Indoor · treadmill"
            QalaText(tag.uppercase(), style = Wash.Kicker, color = Wash.Text2, maxLines = 1)
        }
        QalaText(title, Modifier.semantics { heading() }, Wash.Title, Wash.Text, maxLines = 2)
    }
}

private fun liveDescription(live: RunLive?, unit: WeightUnit): String =
    if (live == null) "Waiting for the first position" else "${distanceText(live.distM, unit)} ${if (unit == WeightUnit.Kg) "kilometres" else "miles"}, ${spokenDuration(live.elapsedSec)}"
