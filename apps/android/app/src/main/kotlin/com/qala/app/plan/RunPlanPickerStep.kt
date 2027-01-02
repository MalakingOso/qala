package com.qala.app.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.distanceIn
import com.qala.app.distanceUnit
import com.qala.app.settings.WeekdayLabels
import com.qala.app.settings.WeekdayNames
import com.qala.app.settings.toggleWeekday
import com.qala.app.settings.weekdayCount
import com.qala.app.settings.weekdayNames
import com.qala.app.today.shortDate
import com.qala.data.IsoTime
import com.qala.data.core.BeginnerAbility
import com.qala.data.core.GenerateRunPlanResult
import com.qala.data.core.QalaCore
import com.qala.data.core.RunPlanTrack
import com.qala.data.core.StructuredRunPlan
import com.qala.data.core.generateRunPlan
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.SettingsRecord
import com.qala.data.model.WeightUnit
import com.qala.design.ChoiceChip
import com.qala.design.DayStrip
import com.qala.design.Group
import com.qala.design.GroupLabel
import com.qala.design.GroupRow
import com.qala.design.KitLink
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaTextField
import com.qala.design.QalaType
import com.qala.design.RowStepper
import com.qala.design.SheetCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun runTrackTitle(track: RunPlanTrack): String = when (track) {
    RunPlanTrack.BeginnerWalkRun -> "Walk-Run to 5K"
    RunPlanTrack.Race10k -> "10K Prep"
    RunPlanTrack.RaceMarathon -> "Marathon Prep"
}

private data class RunTrackCardInfo(
    val track: RunPlanTrack,
    val subtitle: String,
    val blurb: String,
)

private val RunTracks = listOf(
    RunTrackCardInfo(
        RunPlanTrack.BeginnerWalkRun,
        "2-3 days a week · Beginners",
        "Personalized walk-run intervals building to a 30-minute continuous run. Prescribed by duration and conversational effort — no pace targets, and any week repeats until you're ready.",
    ),
    RunTrackCardInfo(
        RunPlanTrack.Race10k,
        "3-4 days a week · 6-10 weeks",
        "Mostly easy running with one weekly quality session, cutback weeks every 3-4 weeks, and a 2-week taper landing on race day.",
    ),
    RunTrackCardInfo(
        RunPlanTrack.RaceMarathon,
        "4-5 days a week · 12-16 weeks",
        "Final 12 weeks built on the Knopp 2024 92-plan consensus: ~80% easy, time-on-feet long-run cap, fuelling notes on long runs, and hybrid race-week spacing.",
    ),
)

@Composable
fun RunPlanCatalogStep(
    active: StructuredRunPlan?,
    onPick: (RunPlanTrack) -> Unit,
    onClear: () -> Unit,
) {
    QalaText(
        "Runs sit beside your lifting plan and feed the same fatigue engine.",
        Modifier.padding(bottom = 12.dp),
        QalaType.hint,
        Qala.colors.fgMuted,
    )
    if (active != null) {
        SheetCard(Modifier.padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    GroupLabel("Active run plan", color = Qala.colors.accent)
                    QalaText(active.name, Modifier.padding(top = 2.dp), QalaType.cardTitle, Qala.colors.fg)
                    QalaText("${active.weeks.size} weeks · ${active.runsPerWeek} runs/wk", style = QalaType.hint, color = Qala.colors.fgMuted)
                }
                KitLink("Clear", onClick = onClear)
            }
        }
    }
    for (info in RunTracks) {
        PlanCard(runTrackTitle(info.track), info.subtitle, info.blurb, current = active?.track == info.track, onClick = { onPick(info.track) })
    }
}

@Composable
fun RunPlanConfigStep(
    track: RunPlanTrack,
    settings: SettingsRecord,
    snapshot: EngineSnapshot,
    onStarted: () -> Unit,
) {
    val c = Qala.colors
    val container = LocalAppContainer.current
    val ui = rememberCoroutineScope()
    val unit = settings.unit
    val unitWord = distanceUnit(unit)
    val lifting = settings.trainingWeekdays
    val today = snapshot.date.ifEmpty {
        val now = container.env.clock.nowMs()
        IsoTime.localDateKey(now, IsoTime.offsetMinAt(container.env.clock.zone, now))
    }
    var form by rememberSaveable(track.name) {
        val runs = snapshot.input?.runs.orEmpty().filter { !it.stub && it.distanceM > 0 }.map { PastRun(it.startedAtMs, it.distanceM) }
        mutableStateOf(RunPlanForm.start(track, unit, lifting, runs, container.env.clock.nowMs()))
    }
    val input = remember(form, today, lifting, unit) { form.toInput(today, lifting, unit) }

    val preview by produceState<GenerateRunPlanResult?>(null, input) {
        value = withContext(Dispatchers.Default) {
            runCatching { QalaCore.generateRunPlan(input) }.getOrNull()
        }
    }

    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    if (form.beginner) {
        Group("Starting point") {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("New to running (1 min / 1:30)", form.ability == BeginnerAbility.Fresh, { form = form.copy(ability = BeginnerAbility.Fresh) }, Modifier.fillMaxWidth())
                ChoiceChip("Can jog 3-5 min already", form.ability == BeginnerAbility.SomeJogging, { form = form.copy(ability = BeginnerAbility.SomeJogging) }, Modifier.fillMaxWidth())
                ChoiceChip("Can jog 10 min continuously", form.ability == BeginnerAbility.TenMin, { form = form.copy(ability = BeginnerAbility.TenMin) }, Modifier.fillMaxWidth())
            }
        }
        RunsPerWeek(form) { form = form.withRuns(it, lifting) }
    } else {
        Group("Race target") {
            GroupRow(vertical = 8.dp) {
                Column(Modifier.weight(1f)) {
                    QalaText("Plan length", style = QalaType.bodyStrong, color = Qala.colors.fg)
                    QalaText("Race day: ${shortDate(form.raceDate(today))}", style = QalaType.hint, color = Qala.colors.fgMuted)
                }
                RowStepper(
                    value = "${form.weeksOut} wk",
                    onStep = { d -> form = form.copy(weeksOut = (form.weeksOut + d).coerceIn(form.weekChoices)) },
                    decreaseDescription = "Fewer weeks",
                    increaseDescription = "More weeks",
                    canDecrease = form.weeksOut > form.weekChoices.first,
                    canIncrease = form.weeksOut < form.weekChoices.last,
                    valueWidth = 64.dp,
                )
            }
            GroupRow(last = true, vertical = 8.dp) {
                QalaText("Race day", Modifier.weight(1f), QalaType.body)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("Sat", !form.raceSunday, { form = form.copy(raceSunday = false) })
                    ChoiceChip("Sun", form.raceSunday, { form = form.copy(raceSunday = true) })
                }
            }
        }

        RunsPerWeek(form) { form = form.withRuns(it, lifting) }

        Group("Starting pace", Modifier.padding(top = 12.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("Easy pace", !form.useRecentRace, { form = form.copy(useRecentRace = false) }, Modifier.weight(1f))
                    ChoiceChip("Recent race", form.useRecentRace, { form = form.copy(useRecentRace = true) }, Modifier.weight(1f))
                }
                if (!form.useRecentRace) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField("Comfortable pace (min/$unitWord)", form.easyPace, { form = form.copy(easyPace = it) }, "10.5", "Easy pace")
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField("Race distance ($unitWord)", form.recentRace, { form = form.copy(recentRace = it) }, if (unit == WeightUnit.Kg) "5" else "3.1", "Race distance")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField("Finish time (min)", form.recentRaceMin, { form = form.copy(recentRaceMin = it) }, "28", "Race minutes")
                    }
                }
            }
        }

        Group("Current running base", Modifier.padding(top = 12.dp)) {
            GroupRow {
                NumberField("Longest recent run ($unitWord)", form.longest, { form = form.copy(longest = it) }, "0", "Longest run")
            }
            GroupRow(last = true) {
                NumberField("Current weekly total ($unitWord)", form.weekly, { form = form.copy(weekly = it) }, "0", "Weekly distance")
            }
        }

        Group("Hybrid priority", Modifier.padding(top = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Lifting first", form.hybridPriority == "lifting", { form = form.copy(hybridPriority = "lifting") }, Modifier.weight(1f))
                ChoiceChip("Running first", form.hybridPriority == "running", { form = form.copy(hybridPriority = "running") }, Modifier.weight(1f))
            }
        }
    }

    Group("Run days", Modifier.padding(top = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            DayStrip(
                labels = WeekdayLabels,
                names = WeekdayNames,
                picked = form.runDays.toSet(),
                onToggle = { day -> form = form.copy(runDays = toggleWeekday(form.runDays, day)) },
                groupLabel = "Run days",
            )
            QalaText(
                "${weekdayCount(form.runDays)}: ${weekdayNames(form.runDays)}." +
                    if (form.runDays.size != form.runsPerWeek) " Pick ${form.runsPerWeek} days (or defaults will be spaced automatically)." else "",
                Modifier.padding(top = 10.dp),
                BodyStyle,
                Qala.colors.fgSecondary,
            )
        }
    }

    PlanPreview(preview, unit)
    error?.let { QalaText(it, Modifier.padding(top = 10.dp), QalaType.bodyStrong, c.danger) }
    Spacer(Modifier.height(18.dp))
    val generated = (preview as? GenerateRunPlanResult.Generated)?.plan
    PrimaryButton(
        text = "Start ${runTrackTitle(track)}",
        onClick = {
            val plan = generated ?: return@PrimaryButton
            saving = true
            error = null
            val job = container.scope.async { container.settings.setActiveRunPlan(plan) }
            ui.launch {
                try {
                    job.await()
                    onStarted()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = "Could not start the run plan: ${e.message ?: e.javaClass.simpleName}"
                }
                saving = false
            }
        },
        enabled = generated != null && !saving,
    )
}

/** What the plan would look like, or why the core will not write one; nothing while it is being worked out. */
@Composable
private fun PlanPreview(result: GenerateRunPlanResult?, unit: WeightUnit) {
    val c = Qala.colors
    when (val p = result) {
        is GenerateRunPlanResult.Refused -> {
            SheetCard(Modifier.padding(top = 12.dp)) {
                GroupLabel("Not ready for this block yet", color = c.danger)
                QalaText(p.reason, Modifier.padding(top = 6.dp), BodyStyle, Qala.colors.fg)
                QalaText(p.recommendation, Modifier.padding(top = 6.dp), QalaType.hint, Qala.colors.fgMuted)
            }
        }
        is GenerateRunPlanResult.Generated -> {
            val plan = p.plan
            val peakLong = plan.weeks.flatMap { it.days }.maxOfOrNull { it.distanceM } ?: 0.0
            SheetCard(Modifier.padding(top = 12.dp)) {
                GroupLabel("Plan preview", color = Qala.colors.accent)
                val headline = if (plan.track == RunPlanTrack.BeginnerWalkRun) {
                    "${plan.weeks.size} weeks · ${plan.runsPerWeek} runs/wk · builds to 30 min continuous"
                } else {
                    "${plan.weeks.size} weeks · peak long run ${distanceIn(unit, peakLong)} ${distanceUnit(unit)} · race ${plan.raceDate?.let(::shortDate) ?: ""}"
                }
                QalaText(headline, Modifier.padding(top = 4.dp), QalaType.bodyStrong, Qala.colors.fg)
                plan.assumptions.forEach { a ->
                    QalaText(a, Modifier.padding(top = 6.dp), QalaType.hint, Qala.colors.fgMuted)
                }
                plan.hybridNotes.forEach { h ->
                    QalaText(h, Modifier.padding(top = 6.dp), QalaType.hint, Qala.colors.fgSecondary)
                }
            }
        }
        null -> Unit
    }
}

@Composable
private fun RunsPerWeek(form: RunPlanForm, onPick: (Int) -> Unit) {
    Group("Runs per week", Modifier.padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in form.runChoices) ChoiceChip("$n days", form.runsPerWeek == n, { onPick(n) }, Modifier.weight(1f))
        }
    }
}

/** A label and a decimal field at the end of its row. */
@Composable
private fun RowScope.NumberField(label: String, value: String, onChange: (String) -> Unit, placeholder: String, description: String) {
    QalaText(label, Modifier.weight(1f), QalaType.body)
    QalaTextField(value, { onChange(filterNum(it)) }, placeholder, description, Modifier.width(88.dp), keyboardType = KeyboardType.Decimal)
}

private fun filterNum(v: String): String = v.replace(',', '.').filter { it.isDigit() || it == '.' }
