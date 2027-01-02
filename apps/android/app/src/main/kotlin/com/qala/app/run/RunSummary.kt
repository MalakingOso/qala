package com.qala.app.run

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.distanceUnit
import com.qala.app.unitMeters
import com.qala.data.core.RunEvent
import com.qala.data.core.RunPlanOutcome
import com.qala.data.model.WeightUnit
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitChips
import com.qala.design.KitLink
import com.qala.design.KitType
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaTextField
import kotlinx.coroutines.launch

@Composable
internal fun RunSummary(state: RunState.Finished, unit: WeightUnit, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val run = state.result
    var effort by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var treadmillText by rememberSaveable { mutableStateOf("") }
    val completedGuided = run.guidedEvents.any { it is RunEvent.WorkoutComplete } || state.run.opts?.workout == null
    var outcome by remember {
        mutableStateOf(
            when {
                completedGuided -> RunPlanOutcome.Passed
                else -> RunPlanOutcome.Repeat
            },
        )
    }
    val hr = remember(run) { run.points.mapNotNull { it.hr }.takeIf { it.isNotEmpty() }?.average() }
    // The heights arrive a moment after the finish; without the server the chart has no elevation panel.
    val charted by produceState(run, run) {
        if (!state.run.indoor) value = container.elevation?.withHeights(state.run.id, state.run.startedAtMs) ?: run
    }
    val fastest = run.splits.filter { it.distM >= unitMeters(unit) * 0.99 }.minByOrNull { it.sec }
    val pace = paceText(run.avgSpeedMps.takeIf { it > 0 }?.let { 1.0 / it }, unit)
    val past = rememberPastRuns(unit)
    val today = container.engine.snapshot.collectAsState().value.date
    val ghost = rememberGhost(past, today).takeUnless { state.run.indoor }
    // Seconds up on the last run over the ground both covered, at least a whole mile (or kilometre) of it.
    val ahead = remember(run, ghost) {
        ghost ?: return@remember null
        if (run.points.size < 2) return@remember null
        val over = minOf(run.distanceM, ghost.distanceM)
        if (over < unitMeters(unit)) return@remember null
        val then = ghost.secAt(over) ?: return@remember null
        val now = Ghost("", run).secAt(over) ?: return@remember null
        then - now
    }

    RunPage(title = state.run.title, small = "Run done", onBack = null) {
        if (ghost != null && ahead != null && ahead > 0) {
            val best = bestSplitSec(past, unit)
            val word = if (unit == WeightUnit.Kg) "Km" else "Mile"
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Stamp("Beat your ghost", 19)
                QalaText(
                    if (fastest != null && best != null && fastest.sec < best) "$word ${fastest.index} in ${elapsedText(fastest.sec)} is your fastest in four weeks." else "${ghostText(ahead, ghost.name)}.",
                    Modifier.weight(1f),
                    KitType.mono(12.5f, FontWeight.Medium),
                    Qala.colors.fg,
                )
            }
        }
        FigGrid(
            listOf(
                elapsedText(state.elapsedSec) to "time",
                distanceText(run.distanceM, unit) to (if (unit == WeightUnit.Kg) "km" else "miles"),
                pace to "avg pace",
                elapsedText(run.movingSec) to "moving",
                (hr?.let { it.toInt().toString() } ?: "—") to "avg HR",
                (fastest?.let { elapsedText(it.sec) } ?: "—") to "fastest split",
            ),
        )
        if (!state.run.indoor && run.points.size >= 2) {
            RunMap(run.points, run.splits, unit, Modifier.fillMaxWidth().padding(bottom = 12.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (run.points.size >= 2) {
                RunChartCard(
                    charted,
                    unit,
                    "Average pace $pace per ${distanceUnit(unit)}" + (hr?.let { ", average heart rate ${it.toInt()}" } ?: "") + ".",
                )
            }
            SplitsCard(run.splits, unit, ghost)
            if (state.run.indoor) TreadmillDistance(treadmillText, { treadmillText = it }, unit)
            if (state.run.isPlanRun) PlanProgress(completedGuided, outcome) { outcome = it }
            KitBox("How hard was it?") {
                Scale(effort) { effort = it }
                PrimaryButton(
                    "Save run",
                    {
                        busy = true
                        val manualM = if (state.run.indoor) treadmillText.toDoubleOrNull()?.takeIf { it > 0 }?.times(unitMeters(unit)) else null
                        // The container's scope: saving swaps this screen out, which would cancel a coroutine of the screen's own before it went back.
                        container.scope.launch {
                            container.runRecording.save(effort?.toDouble(), overrideDistanceM = manualM, outcome = if (state.run.isPlanRun) outcome else null)
                            onBack()
                        }
                    },
                    enabled = !busy,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        KitLink("Discard run", { container.scope.launch { container.runRecording.discard(); onBack() } }, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp), dark = true)
    }
}

/** `.q-scale`: how hard, 0 to 10, in one strip. */
@Composable
private fun Scale(picked: Int?, onPick: (Int) -> Unit) {
    val line = Qala.colors.fg
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp).border(2.dp, line).padding(2.dp)
            .selectableGroup().semantics { contentDescription = "Run effort, 0 rest to 10 max" },
    ) {
        for (i in 0..10) {
            val on = i == picked
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .background(if (on) Kit.Red else Color.Transparent)
                    .drawBehind { if (i > 0) drawRect(line.copy(alpha = 0.3f), Offset.Zero, Size(1.dp.toPx(), size.height)) }
                    .selectable(selected = on, role = Role.RadioButton) { onPick(i) },
                contentAlignment = Alignment.Center,
            ) { QalaText("$i", style = KitType.mono(12f, FontWeight.Medium), color = if (on) Color.White else line, maxLines = 1) }
        }
    }
}

@Composable
private fun TreadmillDistance(text: String, onText: (String) -> Unit, unit: WeightUnit) {
    KitBox("Treadmill distance (optional)") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QalaTextField(
                value = text,
                // One decimal point at most: "1.2.3" reads as no number, and Save would quietly keep the recorded distance.
                onValueChange = { v ->
                    val digits = v.replace(',', '.').filter { ch -> ch.isDigit() || ch == '.' }
                    onText(digits.substringBefore('.') + if ('.' in digits) "." + digits.substringAfter('.').replace(".", "") else "")
                },
                placeholder = "0.0",
                label = "Treadmill distance in ${distanceUnit(unit)}",
                modifier = Modifier.width(130.dp),
                keyboardType = KeyboardType.Decimal,
            )
            QalaText(distanceUnit(unit), style = KitType.ui(13.5f), color = Qala.colors.fg)
        }
    }
}

/** Whether a plan's run counts toward advancing: passed, or the week again. */
@Composable
private fun PlanProgress(completed: Boolean, outcome: RunPlanOutcome, onOutcome: (RunPlanOutcome) -> Unit) {
    KitBox("Plan progress") {
        val note = if (completed) {
            "All steps finished. Count this run toward advancing, or repeat the week if it felt rough."
        } else {
            "Ended before the last step. Repeat this week, or mark it passed if you finished on your own."
        }
        QalaText(note, style = KitType.ui(14f), color = Qala.colors.fg)
        KitChips(
            listOf(true to "I got through it", false to "Repeat this week"),
            outcome == RunPlanOutcome.Passed,
            { passed -> onOutcome(if (passed) RunPlanOutcome.Passed else RunPlanOutcome.Repeat) },
            Modifier.padding(top = 8.dp),
        )
    }
}
