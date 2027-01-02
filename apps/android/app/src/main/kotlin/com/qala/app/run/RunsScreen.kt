package com.qala.app.run

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.distanceIn
import com.qala.app.distanceUnit
import com.qala.app.unitMeters
import com.qala.data.IsoTime
import com.qala.data.db.RunSessionEntity
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.WeightUnit
import com.qala.design.CapsText
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitType
import com.qala.design.OnCard
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.kitCard
import com.qala.design.rule
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

/** "Tue, Jan 5": the local day a saved run started on. */
internal fun runDay(run: RunSessionEntity): String =
    LocalDate.parse(IsoTime.localDateKey(run.startedAtMs, run.offsetMin)).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))

/** Your runs: this week's distance against the plan's, then every saved run, newest first. */
@Composable
fun RunsScreen(scroll: ScrollState, onBack: () -> Unit, onRun: (String) -> Unit) {
    val container = LocalAppContainer.current
    val snapshot by container.engine.snapshot.collectAsState()
    val runs by container.runs.runs.collectAsState(initial = null)
    val unit = snapshot.unit
    val planned = rememberPlannedWeekM(snapshot)
    RunPage(title = "Runs", small = "Your runs", onBack = onBack, scroll = scroll) {
        val all = runs ?: return@RunPage
        if (snapshot.date.isNotEmpty() && (all.isNotEmpty() || planned > 0)) {
            val monday = IsoTime.weekStart(snapshot.date)
            Odometer(all.filter { IsoTime.localDateKey(it.startedAtMs, it.offsetMin) >= monday }.sumOf { it.distanceM }, planned, unit)
        }
        if (all.isEmpty()) {
            KitBox { QalaText("No runs yet. Finish a run and it lands here.", style = KitType.ui(14f), color = Qala.colors.fg) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            all.asReversed().forEach { RunLine(it, unit, onRun) }
        }
    }
}

/** Metres the run plan has for this week, skipped days left out; 0 with no plan. */
@Composable
private fun rememberPlannedWeekM(snapshot: EngineSnapshot): Double {
    val container = LocalAppContainer.current
    val planned by produceState(0.0, snapshot) {
        val input = snapshot.input ?: return@produceState
        value = withContext(container.env.work) {
            container.planCompute.week(input, snapshot.builtAtMs, container.env.clock.zone, 0).days.sumOf { day -> day.run?.takeUnless { it.off }?.plan?.distanceM ?: 0.0 }
        }
    }
    return planned
}

/** `.q-odo`: the week's distance written large, over a bar with a segment for each planned mile (or kilometre). */
@Composable
private fun Odometer(doneM: Double, plannedM: Double, unit: WeightUnit) {
    val c = Qala.colors
    val rule = c.rule
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp)
            .drawBehind { drawRect(rule, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx())) }
            .padding(bottom = 11.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QalaText(distanceText(doneM, unit), Modifier.alignByBaseline(), KitType.title(72, 0.9f), c.fg, maxLines = 1)
            QalaText("${if (unit == WeightUnit.Kg) "km" else "miles"} this week", Modifier.alignByBaseline(), KitType.title(13, 1.35f), c.fg)
        }
        if (plannedM > 0) {
            val segments = (plannedM / unitMeters(unit)).roundToInt().coerceIn(1, 24)
            val lit = doneM / plannedM * segments
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(segments) { Box(Modifier.weight(1f).height(14.dp).background(if (it < lit) Kit.Red else c.fg.copy(alpha = 0.18f))) }
            }
            QalaText("${distanceIn(unit, plannedM).removeSuffix(".0")} planned", style = KitType.mono(11f), color = c.fgMuted)
        }
    }
}

/** `.q-runline`: one saved run. Its name was not stored, so each is "Run". */
@Composable
private fun RunLine(run: RunSessionEntity, unit: WeightUnit, onRun: (String) -> Unit) {
    val day = runDay(run)
    val detail = if (run.stub) "marked done" else "${distanceText(run.distanceM, unit)} ${distanceUnit(unit)} · ${elapsedText(run.movingSec ?: run.elapsedSec)}"
    OnCard {
        Row(
            Modifier
                .fillMaxWidth()
                .kitCard()
                .clickable(onClickLabel = "Open run") { onRun(run.id) }
                .semantics(mergeDescendants = true) { contentDescription = "Open run, Run, $day, $detail" }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                CapsText("Run", style = KitType.title(24, 1f), color = Kit.Cream, maxLines = 1)
                QalaText("$day · $detail", style = KitType.mono(12f), color = Kit.Sand, maxLines = 1)
            }
            QalaIcon(QalaIcons.ChevronRight, null, size = 20.dp, tint = Kit.Cream)
        }
    }
}
