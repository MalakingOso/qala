package com.qala.app.run

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.charts.ChartCard
import com.qala.app.charts.ChartSurface
import com.qala.app.charts.RunSeries
import com.qala.app.today.distanceUnit
import com.qala.data.core.ProcessedRun
import com.qala.data.core.RunEvent
import com.qala.data.core.RunPlanOutcome
import com.qala.data.core.RunPoint
import com.qala.data.model.WeightUnit
import com.qala.design.ChoiceChip
import com.qala.design.GroupLabel
import com.qala.design.LinkButton
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaTextField
import com.qala.design.QalaType
import com.qala.design.ScalePicker
import com.qala.design.ScreenHead
import com.qala.design.Wash
import com.qala.design.WashCard
import com.qala.design.WashPage
import com.qala.design.WashScrim
import kotlinx.coroutines.launch

@Composable
internal fun RunSummary(state: RunState.Finished, unit: WeightUnit, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val c = Qala.colors
    val run = state.result
    var effort by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var treadmillText by rememberSaveable { mutableStateOf("") }
    val completedGuided = run.guidedEvents.any { it is RunEvent.WorkoutComplete } || state.run.opts?.workout == null
    var outcome by remember {
        mutableStateOf(
            when {
                state.run.painExit -> RunPlanOutcome.PainExit
                completedGuided -> RunPlanOutcome.Passed
                else -> RunPlanOutcome.Repeat
            },
        )
    }
    val hr = remember(run) { run.points.mapNotNull { it.hr }.takeIf { it.isNotEmpty() }?.average() }
    val fastest = run.splits.filter { it.distM > 0 }.minOfOrNull { it.sec / it.distM * unitM(unit) }
    WashPage(
        scroll = rememberScrollState(),
        scrim = WashScrim.Board3,
        head = { ScreenHead(state.run.title, eyebrow = if (state.run.painExit) "Stopped early" else "Run done") },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
            val figures = listOf(
                elapsedText(run.movingSec) to "time",
                distanceText(run.distanceM, unit) to (if (unit == WeightUnit.Kg) "km" else "miles"),
                paceText(run.avgSpeedMps.takeIf { it > 0 }?.let { 1.0 / it }, unit) to "avg pace",
                elapsedText(state.elapsedSec) to "with stops",
                (hr?.let { it.toInt().toString() } ?: "—") to "avg HR",
                paceText(fastest?.div(unitM(unit)), unit) to "fastest split",
            )
            WashFigureGrid(figures)
            if (!state.run.indoor && run.points.size >= 2) {
                RunMap(run.points, run.splits, unit, Modifier.fillMaxWidth())
            }
            if (run.points.size >= 2) {
                ChartCard(
                    title = "Pace, heart rate and elevation",
                    summary = "Pace, heart rate and elevation along the run. Average pace ${paceText(run.avgSpeedMps.takeIf { it > 0 }?.let { 1.0 / it }, unit)} per ${distanceUnit(unit)}" +
                        (hr?.let { ", average heart rate ${it.toInt()}" } ?: "") + ".",
                    table = remember(run, unit) { seriesTable(run.points, unit) },
                    surface = ChartSurface.Wash,
                ) { RunSeries(run.points, unit) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RunSplits(run, unit)
                if (state.run.indoor) TreadmillDistance(treadmillText, { treadmillText = it }, unit)
                if (state.run.isPlanRun) PlanProgress(state.run.painExit, completedGuided, outcome) { outcome = it }
                WashCard {
                    QalaText("How hard was it?", style = QalaType.cardTitle, color = c.fg)
                    Box(Modifier.padding(top = 12.dp)) {
                        ScalePicker(
                            labels = (0..10).map { it.toString() },
                            selected = effort,
                            onPick = { effort = it },
                            groupLabel = "Run effort, 0 rest to 10 max",
                        )
                    }
                    Box(Modifier.padding(top = 16.dp)) {
                        PrimaryButton(
                            "Save run",
                            {
                                busy = true
                                val manualM = if (state.run.indoor) treadmillText.toDoubleOrNull()?.takeIf { it > 0 }?.times(unitM(unit)) else null
                                // The container's scope: saving swaps this screen out, which would cancel a coroutine of the screen's own before it went back.
                                container.scope.launch {
                                    container.runRecording.save(effort?.toDouble(), overrideDistanceM = manualM, outcome = if (state.run.isPlanRun) outcome else null)
                                    onBack()
                                }
                            },
                            Modifier.fillMaxWidth(),
                            large = true,
                            enabled = !busy,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                LinkButton("Discard run", { container.scope.launch { container.runRecording.discard(); onBack() } }, color = Wash.Text)
            }
        }
    }
}

@Composable
private fun TreadmillDistance(text: String, onText: (String) -> Unit, unit: WeightUnit) {
    val c = Qala.colors
    WashCard {
        QalaText("Treadmill distance (optional)", style = QalaType.cardTitle, color = c.fg)
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QalaTextField(
                value = text,
                onValueChange = { v -> onText(v.replace(',', '.').filter { ch -> ch.isDigit() || ch == '.' }) },
                placeholder = "0.0",
                label = "Treadmill distance in ${distanceUnit(unit)}",
                modifier = Modifier.width(120.dp),
                keyboardType = KeyboardType.Decimal,
            )
            QalaText(distanceUnit(unit), style = QalaType.hint, color = c.fgMuted)
        }
    }
}

/** Whether a plan's run counts toward advancing: passed, or the week again. */
@Composable
private fun PlanProgress(painExit: Boolean, completed: Boolean, outcome: RunPlanOutcome, onOutcome: (RunPlanOutcome) -> Unit) {
    val c = Qala.colors
    WashCard {
        QalaText("Plan progress", style = QalaType.cardTitle, color = c.fg)
        val note = if (painExit) {
            "Good call stopping early. Rest up — this week waits for you."
        } else if (completed) {
            "All steps finished. Count this run toward advancing, or repeat the week if it felt rough."
        } else {
            "Ended before the last step. Repeat this week, or mark it passed if you finished on your own."
        }
        QalaText(note, Modifier.padding(top = 6.dp), QalaType.hint, c.fgMuted)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("I got through it", outcome == RunPlanOutcome.Passed, { onOutcome(RunPlanOutcome.Passed) }, Modifier.weight(1f))
            ChoiceChip("Repeat this week", outcome != RunPlanOutcome.Passed, { onOutcome(if (painExit) RunPlanOutcome.PainExit else RunPlanOutcome.Repeat) }, Modifier.weight(1f))
        }
    }
}

/** The run series as rows for the Table view: ten points along the run, each with its time, pace, heart rate and elevation. */
private fun seriesTable(points: List<RunPoint>, unit: WeightUnit): List<Pair<String, String>> {
    val start = points.first().t
    return (0..9).map { k ->
        val p = points[(k * (points.size - 1)) / 9]
        elapsedText(p.t - start) to listOfNotNull(
            paceText(p.speedMps.takeIf { it > 0.3 }?.let { 1.0 / it }, unit),
            p.hr?.let { "${it.toInt()} bpm" },
            p.ele?.let { "${it.toInt()} m" },
        ).joinToString(" · ")
    }
}

/** The splits as a card on the wash: the split, its distance, its pace and its average heart rate, in columns. */
@Composable
internal fun RunSplits(run: ProcessedRun, unit: WeightUnit) {
    if (run.splits.isEmpty()) return
    val c = Qala.colors
    WashCard {
        GroupLabel("Splits")
        run.splits.forEach { s ->
            val pace = if (s.distM > 0) s.sec / s.distM * unitM(unit) else null
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
                QalaText("${s.index}", Modifier.width(28.dp), QalaType.log, c.fgMuted)
                QalaText(distanceText(s.distM, unit), Modifier.width(64.dp), QalaType.log, c.fgMuted)
                QalaText(paceText(pace?.div(unitM(unit)), unit) + " / " + distanceUnit(unit), Modifier.weight(1f), QalaType.log, c.fg)
                QalaText(s.hrAvg?.let { it.toInt().toString() } ?: "", Modifier.width(40.dp), QalaType.log, c.fgMuted, TextAlign.End)
            }
        }
    }
}
