package com.qala.app.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.settings.WeekdayLabels
import com.qala.app.settings.WeekdayNames
import com.qala.app.settings.toggleWeekday
import com.qala.app.settings.weekdayCount
import com.qala.app.settings.weekdayNames
import com.qala.app.today.distanceIn
import com.qala.app.today.distanceUnit
import com.qala.app.today.shortDate
import com.qala.data.IsoTime
import com.qala.data.core.BeginnerAbility
import com.qala.data.core.GenerateRunPlanInput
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
import com.qala.design.LinkButton
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaTextField
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.RowStepper
import com.qala.design.SheetCard
import com.qala.design.beamerSurface
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BodyStyle = QalaType.body.copy(fontSize = 13.sp, lineHeight = 19.sp)
private const val MileM = 1609.344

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
    val c = Qala.colors
    QalaText(
        "Runs sit beside your lifting plan and feed the same fatigue engine.",
        Modifier.padding(bottom = 12.dp),
        QalaType.hint,
        c.fgMuted,
    )
    if (active != null) {
        SheetCard(Modifier.padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    GroupLabel("Active run plan", color = c.accent)
                    QalaText(active.name, Modifier.padding(top = 2.dp), QalaType.cardTitle, c.fg)
                    QalaText("${active.weeks.size} weeks · ${active.runsPerWeek} runs/wk", style = QalaType.hint, color = c.fgMuted)
                }
                LinkButton("Clear", onClick = onClear)
            }
        }
    }
    for (info in RunTracks) {
        val current = active?.track == info.track
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .beamerSurface(c.bgSurface, if (current) c.accent else c.border, QalaTokens.radiusLg, c.shadowCard)
                .clickable(role = Role.Button, onClickLabel = "Choose ${runTrackTitle(info.track)}") { onPick(info.track) }
                .semantics(mergeDescendants = true) {}
                .padding(QalaTokens.borderWidth + 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                QalaText(runTrackTitle(info.track), Modifier.weight(1f), QalaType.cardTitle, c.fg)
                if (current) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        QalaIcon(QalaIcons.Check, null, size = 14.dp, tint = c.accent)
                        GroupLabel("Current", color = c.accent)
                    }
                }
            }
            QalaText(info.subtitle, Modifier.padding(top = 2.dp), QalaType.hint, c.fgMuted)
            QalaText(info.blurb, Modifier.padding(top = 10.dp), BodyStyle, c.fgSecondary)
        }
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
    val unitM = if (unit == WeightUnit.Kg) 1000.0 else MileM
    val unitWord = distanceUnit(unit)
    val today = snapshot.date.ifEmpty {
        val now = container.env.clock.nowMs()
        IsoTime.localDateKey(now, IsoTime.offsetMinAt(container.env.clock.zone, now))
    }

    // Track 1 state
    var ability by rememberSaveable(track.name) { mutableStateOf(BeginnerAbility.Fresh) }
    var runsPerWeek by rememberSaveable(track.name) {
        mutableIntStateOf(
            when (track) {
                RunPlanTrack.BeginnerWalkRun -> 3
                RunPlanTrack.Race10k -> 3
                RunPlanTrack.RaceMarathon -> 4
            },
        )
    }
    var runDays by rememberSaveable(track.name) {
        mutableStateOf(defaultRunWeekdays(runsPerWeek, settings.trainingWeekdays))
    }

    // Track 2 state
    val minWeeks = if (track == RunPlanTrack.RaceMarathon) 12 else 6
    val maxWeeks = if (track == RunPlanTrack.RaceMarathon) 16 else 10
    var weeksOut by rememberSaveable(track.name) {
        mutableIntStateOf(if (track == RunPlanTrack.RaceMarathon) 14 else 8)
    }
    var raceSunday by rememberSaveable(track.name) { mutableStateOf(true) }
    val raceDate = remember(today, weeksOut, raceSunday) {
        val thisMon = LocalDate.parse(IsoTime.weekStart(today))
        val targetMon = thisMon.plusWeeks((weeksOut - 1).toLong())
        targetMon.plusDays(if (raceSunday) 6L else 5L).toString()
    }

    var useRecentRace by rememberSaveable(track.name) { mutableStateOf(false) }
    var recentRaceKm by rememberSaveable(track.name) { mutableStateOf("5") }
    var recentRaceMin by rememberSaveable(track.name) { mutableStateOf("28") }
    var easyPaceMin by rememberSaveable(track.name) { mutableStateOf(if (unit == WeightUnit.Kg) "6.5" else "10.5") }

    // Prefill recent base from logged runs in last 30 days
    val recentRuns = snapshot.input?.runs.orEmpty().filter { !it.stub && it.distanceM > 0 }
    val prefillLongest = recentRuns.maxOfOrNull { it.distanceM }
    val prefillWeekly = recentRuns.sumOf { it.distanceM } / 4.0
    var longestText by rememberSaveable(track.name) {
        mutableStateOf(
            prefillLongest?.takeIf { it > 0 }?.let { "%.1f".format(java.util.Locale.US, it / unitM) }
                ?: if (track == RunPlanTrack.RaceMarathon) (if (unit == WeightUnit.Kg) "14" else "8") else (if (unit == WeightUnit.Kg) "5" else "3"),
        )
    }
    var weeklyText by rememberSaveable(track.name) {
        mutableStateOf(
            prefillWeekly.takeIf { it > 0 }?.let { "%.1f".format(java.util.Locale.US, it / unitM) }
                ?: if (track == RunPlanTrack.RaceMarathon) (if (unit == WeightUnit.Kg) "32" else "20") else (if (unit == WeightUnit.Kg) "15" else "10"),
        )
    }
    var hybridPriority by rememberSaveable(track.name) { mutableStateOf("lifting") }

    val input = remember(
        track, today, runsPerWeek, runDays, settings.trainingWeekdays, hybridPriority,
        ability, raceDate, useRecentRace, recentRaceKm, recentRaceMin, easyPaceMin, longestText, weeklyText, unitM,
    ) {
        val recentDistM = recentRaceKm.toDoubleOrNull()?.takeIf { it > 0 }?.times(1000.0)
        val recentSec = recentRaceMin.toDoubleOrNull()?.takeIf { it > 0 }?.times(60.0)
        val easyMps = easyPaceMin.toDoubleOrNull()?.takeIf { it > 0 }?.let { unitM / (it * 60.0) }
        val longM = longestText.toDoubleOrNull()?.takeIf { it >= 0 }?.times(unitM)
        val weekM = weeklyText.toDoubleOrNull()?.takeIf { it >= 0 }?.times(unitM)
        GenerateRunPlanInput(
            track = track,
            startDate = today,
            runsPerWeek = runsPerWeek,
            runWeekdays = runDays.takeIf { it.size == runsPerWeek },
            liftingWeekdays = settings.trainingWeekdays,
            hybridPriority = hybridPriority,
            beginnerAbility = if (track == RunPlanTrack.BeginnerWalkRun) ability else null,
            raceDate = if (track != RunPlanTrack.BeginnerWalkRun) raceDate else null,
            recentRaceDistanceM = if (track != RunPlanTrack.BeginnerWalkRun && useRecentRace) recentDistM else null,
            recentRaceSec = if (track != RunPlanTrack.BeginnerWalkRun && useRecentRace) recentSec else null,
            comfortableEasyMps = if (track != RunPlanTrack.BeginnerWalkRun && !useRecentRace) easyMps else null,
            currentWeeklyM = if (track != RunPlanTrack.BeginnerWalkRun) weekM else null,
            currentLongestM = if (track != RunPlanTrack.BeginnerWalkRun) longM else null,
            canRunContinuousMin = if (track == RunPlanTrack.Race10k) 30 else null,
        )
    }

    val preview by produceState<GenerateRunPlanResult?>(null, input) {
        value = withContext(Dispatchers.Default) {
            runCatching { QalaCore.generateRunPlan(input) }.getOrNull()
        }
    }

    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    if (track == RunPlanTrack.BeginnerWalkRun) {
        Group("Starting point") {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("New to running (1 min / 1:30)", ability == BeginnerAbility.Fresh, { ability = BeginnerAbility.Fresh }, Modifier.fillMaxWidth())
                ChoiceChip("Can jog 3-5 min already", ability == BeginnerAbility.SomeJogging, { ability = BeginnerAbility.SomeJogging }, Modifier.fillMaxWidth())
                ChoiceChip("Can jog 10 min continuously", ability == BeginnerAbility.TenMin, { ability = BeginnerAbility.TenMin }, Modifier.fillMaxWidth())
            }
        }
        Group("Runs per week", Modifier.padding(top = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("2 days", runsPerWeek == 2, { runsPerWeek = 2; runDays = defaultRunWeekdays(2, settings.trainingWeekdays) }, Modifier.weight(1f))
                ChoiceChip("3 days", runsPerWeek == 3, { runsPerWeek = 3; runDays = defaultRunWeekdays(3, settings.trainingWeekdays) }, Modifier.weight(1f))
            }
        }
    } else {
        Group("Race target") {
            GroupRow(vertical = 8.dp) {
                Column(Modifier.weight(1f)) {
                    QalaText("Plan length", style = QalaType.bodyStrong, color = c.fg)
                    QalaText("Race day: ${shortDate(raceDate)}", style = QalaType.hint, color = c.fgMuted)
                }
                RowStepper(
                    value = "$weeksOut wk",
                    onStep = { d -> weeksOut = (weeksOut + d).coerceIn(minWeeks, maxWeeks) },
                    decreaseDescription = "Fewer weeks",
                    increaseDescription = "More weeks",
                    canDecrease = weeksOut > minWeeks,
                    canIncrease = weeksOut < maxWeeks,
                    valueWidth = 64.dp,
                )
            }
            GroupRow(last = true, vertical = 8.dp) {
                QalaText("Race day", Modifier.weight(1f), QalaType.body)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("Sat", !raceSunday, { raceSunday = false })
                    ChoiceChip("Sun", raceSunday, { raceSunday = true })
                }
            }
        }

        Group("Runs per week", Modifier.padding(top = 12.dp)) {
            val lo = if (track == RunPlanTrack.RaceMarathon) 4 else 3
            val hi = lo + 1
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("$lo days", runsPerWeek == lo, { runsPerWeek = lo; runDays = defaultRunWeekdays(lo, settings.trainingWeekdays) }, Modifier.weight(1f))
                ChoiceChip("$hi days", runsPerWeek == hi, { runsPerWeek = hi; runDays = defaultRunWeekdays(hi, settings.trainingWeekdays) }, Modifier.weight(1f))
            }
        }

        Group("Starting pace", Modifier.padding(top = 12.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip("Easy pace", !useRecentRace, { useRecentRace = false }, Modifier.weight(1f))
                    ChoiceChip("Recent race", useRecentRace, { useRecentRace = true }, Modifier.weight(1f))
                }
                if (!useRecentRace) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QalaText("Comfortable pace (min/$unitWord)", Modifier.weight(1f), QalaType.body)
                        QalaTextField(easyPaceMin, { easyPaceMin = filterNum(it) }, "10.5", "Easy pace", Modifier.width(88.dp), keyboardType = KeyboardType.Decimal)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QalaText("Race distance (km)", Modifier.weight(1f), QalaType.body)
                        QalaTextField(recentRaceKm, { recentRaceKm = filterNum(it) }, "5", "Race km", Modifier.width(88.dp), keyboardType = KeyboardType.Decimal)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QalaText("Finish time (min)", Modifier.weight(1f), QalaType.body)
                        QalaTextField(recentRaceMin, { recentRaceMin = filterNum(it) }, "28", "Race minutes", Modifier.width(88.dp), keyboardType = KeyboardType.Decimal)
                    }
                }
            }
        }

        Group("Current running base", Modifier.padding(top = 12.dp)) {
            GroupRow {
                QalaText("Longest recent run ($unitWord)", Modifier.weight(1f), QalaType.body)
                QalaTextField(longestText, { longestText = filterNum(it) }, "0", "Longest run", Modifier.width(88.dp), keyboardType = KeyboardType.Decimal)
            }
            GroupRow(last = true) {
                QalaText("Current weekly total ($unitWord)", Modifier.weight(1f), QalaType.body)
                QalaTextField(weeklyText, { weeklyText = filterNum(it) }, "0", "Weekly distance", Modifier.width(88.dp), keyboardType = KeyboardType.Decimal)
            }
        }

        Group("Hybrid priority", Modifier.padding(top = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Lifting first", hybridPriority == "lifting", { hybridPriority = "lifting" }, Modifier.weight(1f))
                ChoiceChip("Running first", hybridPriority == "running", { hybridPriority = "running" }, Modifier.weight(1f))
            }
        }
    }

    Group("Run days", Modifier.padding(top = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            DayStrip(
                labels = WeekdayLabels,
                names = WeekdayNames,
                picked = runDays.toSet(),
                onToggle = { day -> runDays = toggleWeekday(runDays, day) },
                groupLabel = "Run days",
            )
            QalaText(
                "${weekdayCount(runDays)}: ${weekdayNames(runDays)}." +
                    if (runDays.size != runsPerWeek) " Pick $runsPerWeek days (or defaults will be spaced automatically)." else "",
                Modifier.padding(top = 10.dp),
                BodyStyle,
                c.fgSecondary,
            )
        }
    }

    // Preview or refusal card
    when (val p = preview) {
        is GenerateRunPlanResult.Refused -> {
            SheetCard(Modifier.padding(top = 12.dp)) {
                GroupLabel("Not ready for this block yet", color = c.danger)
                QalaText(p.reason, Modifier.padding(top = 6.dp), BodyStyle, c.fg)
                QalaText(p.recommendation, Modifier.padding(top = 6.dp), QalaType.hint, c.fgMuted)
            }
        }
        is GenerateRunPlanResult.Generated -> {
            val plan = p.plan
            val peakLong = plan.weeks.flatMap { it.days }.maxOfOrNull { it.distanceM } ?: 0.0
            SheetCard(Modifier.padding(top = 12.dp)) {
                GroupLabel("Plan preview", color = c.accent)
                val headline = if (plan.track == RunPlanTrack.BeginnerWalkRun) {
                    "${plan.weeks.size} weeks · ${plan.runsPerWeek} runs/wk · builds to 30 min continuous"
                } else {
                    "${plan.weeks.size} weeks · peak long run ${distanceIn(unit, peakLong)} $unitWord · race ${plan.raceDate?.let(::shortDate) ?: ""}"
                }
                QalaText(headline, Modifier.padding(top = 4.dp), QalaType.bodyStrong, c.fg)
                plan.assumptions.forEach { a ->
                    QalaText(a, Modifier.padding(top = 6.dp), QalaType.hint, c.fgMuted)
                }
                plan.hybridNotes.forEach { h ->
                    QalaText(h, Modifier.padding(top = 6.dp), QalaType.hint, c.fgSecondary)
                }
            }
        }
        null -> Unit
    }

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
        large = true,
        enabled = generated != null && !saving,
    )
}

private fun filterNum(v: String): String = v.replace(',', '.').filter { it.isDigit() || it == '.' }

private fun defaultRunWeekdays(count: Int, lifting: List<Int>): List<Int> {
    val candidates = when (count) {
        2 -> listOf(listOf(1, 4), listOf(0, 3), listOf(2, 5), listOf(1, 6))
        3 -> listOf(listOf(1, 3, 6), listOf(0, 2, 4), listOf(1, 3, 5))
        4 -> listOf(listOf(1, 3, 5, 6), listOf(0, 2, 4, 6))
        else -> listOf(listOf(1, 2, 3, 5, 6), listOf(0, 1, 3, 4, 6))
    }
    return candidates.maxBy { c -> c.count { it !in lifting } }
}
