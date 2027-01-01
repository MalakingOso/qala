package com.qala.app.plan

import com.qala.design.KitLink
import com.qala.design.rule
import com.qala.design.kitSurface
import com.qala.design.QalaIcon
import com.qala.design.KitType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.today.Destination
import com.qala.app.today.distanceUnit
import com.qala.app.today.unitMeters
import com.qala.app.workout.Opened
import com.qala.data.core.QalaCore
import com.qala.data.core.dayName
import com.qala.data.program.dayTitle
import com.qala.data.model.WeightUnit
import com.qala.data.program.EvaluatedProgram
import com.qala.data.repo.NewRun
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaSheet
import com.qala.design.QalaText
import com.qala.design.QalaTextField
import com.qala.design.QalaType
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** Noon of the local [date] (an ISO day): where a workout or run logged afterwards for that day is stamped. */
private fun noonOf(date: String, zone: ZoneId): Long = LocalDate.parse(date).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

/** The sheets of [AddToDayButtons]; the state lives in the caller so the sheets can sit over the whole page. */
enum class AddSheet { None, Workout, Run }

/**
 * + Workout and + Run under a day's card on Plan (S58), for today and for days that are over. With no program ([dayCount] 0) only + Run shows.
 * On today they start it: the run goes to the run start, a workout opens on the program day you pick, whatever today holds. On a past day they
 * log it afterwards (see [AddToDaySheets]).
 */
@Composable
fun AddToDayButtons(isToday: Boolean, dayCount: Int, onSheet: (AddSheet) -> Unit, onGo: (Destination) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (dayCount > 0) AddButton("Workout", QalaIcons.Dumbbell, { onSheet(AddSheet.Workout) }, Modifier.weight(1f))
        AddButton("Run", QalaIcons.SportShoe, { if (isToday) onGo(Destination.Run) else onSheet(AddSheet.Run) }, Modifier.weight(1f))
    }
}

/** `.q-add button`: a raised paper key with a plus, the kind's glyph and its name. */
@Composable
private fun AddButton(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
    val c = Qala.colors
    Row(
        modifier
            .kitSurface(c.bg, 0.dp)
            .border(2.dp, c.rule)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QalaIcon(QalaIcons.Plus, null, size = 16.dp, tint = c.fg)
        QalaIcon(icon, null, size = 16.dp, tint = c.fg)
        QalaText(label.uppercase(), style = KitType.title(20, 1.2f), color = c.fg, maxLines = 1)
    }
}

/**
 * The sheet behind [AddToDayButtons]. A workout is picked from the program's days: on today it opens at once, on a past day it opens in the
 * lifting screens with the sets typed in and is saved on that day. A past run is a distance and a time.
 */
@Composable
fun AddToDaySheets(sheet: AddSheet, date: String, today: String, dayCount: Int, near: Int?, unit: WeightUnit, onClose: () -> Unit, onGo: (Destination) -> Unit) {
    val container = LocalAppContainer.current
    WorkoutSheet(sheet == AddSheet.Workout, date, date == today, dayCount, near, unit, onClose = onClose, onGo = { onClose(); onGo(Destination.Workout) })
    RunSheet(sheet == AddSheet.Run, date, unit, onClose = onClose, noonMs = noonOf(date, container.env.clock.zone))
}

@Composable
private fun WorkoutSheet(open: Boolean, date: String, isToday: Boolean, dayCount: Int, near: Int?, unit: WeightUnit, onClose: () -> Unit, onGo: () -> Unit) {
    val container = LocalAppContainer.current
    val c = Qala.colors
    val ui = rememberCoroutineScope()
    val active by container.programs.active.collectAsState(initial = null)
    val exerciseData by container.settings.exerciseData.collectAsState(initial = JsonObject(emptyMap()))
    // Rust and JSON work, off the main thread. [offered] is worked out apart from the names, so picking another day on Plan does not ask for
    // the names again unless it moves to another week of the block.
    val evaluated by produceState<EvaluatedProgram?>(null, active, unit, exerciseData) {
        value = withContext(Dispatchers.Default) {
            // The afternoons are asked for here so that they are not worked out while composing.
            active?.let { container.programEngine.evaluate(it.text, it.name, unit, exerciseData) }?.also { it.afternoons }
        }
    }
    // A two-a-day block repeats its headings week after week, so it offers the week the plan is on.
    val numbered = evaluated?.afternoons.isNullOrEmpty()
    val offered = remember(evaluated, dayCount, near) { if (numbered) 1..dayCount else evaluated!!.weekOf(near ?: 1) }
    val days by produceState<List<Pair<Int, String>>>(emptyList(), evaluated, offered) {
        val program = evaluated?.program
        value = withContext(Dispatchers.Default) {
            if (program == null) emptyList() else offered.map { day -> day to (QalaCore.dayName(program, day)?.let(::dayTitle) ?: "Day $day") }
        }
    }
    var message by remember(open) { mutableStateOf<String?>(null) }
    QalaSheet(
        open = open,
        title = "Workout",
        onClose = onClose,
        hint = if (isToday) "Pick the day to lift today." else "Pick the day you lifted.",
    ) {
        days.forEach { (day, name) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(role = Role.Button, onClickLabel = "Add $name") {
                        ui.launch {
                            val at = if (isToday) null else noonOf(date, container.env.clock.zone)
                            when (container.workout.open(day, picked = true, backdatedMs = at)) {
                                Opened.Ready -> onGo()
                                Opened.Busy -> message = BusyMessage
                                Opened.NoDay -> message = "That day has nothing prescribed."
                            }
                        }
                    }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A program whose days are just numbered ("Day 3") has nothing to add to the name.
                if (numbered && name != "Day $day") QalaText("Day $day", Modifier.width(56.dp), QalaType.hint, Qala.colors.fgMuted)
                QalaText(name, style = QalaType.bodyStrong, color = Qala.colors.fg)
            }
        }
        message?.let { QalaText(it, Modifier.padding(top = 10.dp), QalaType.bodyStrong, c.danger) }
        if (message == BusyMessage) KitLink("Go to the workout", onClick = onGo, go = true)
    }
}

private const val BusyMessage = "Finish or discard the workout in progress first."

@Composable
private fun RunSheet(open: Boolean, date: String, unit: WeightUnit, onClose: () -> Unit, noonMs: Long) {
    val container = LocalAppContainer.current
    val c = Qala.colors
    var distance by rememberSaveable(date) { mutableStateOf("") }
    var minutes by rememberSaveable(date) { mutableStateOf("") }
    val meters = distance.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { it * unitMeters(unit) }
    val mins = minutes.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    QalaSheet(
        open = open,
        title = "Run",
        onClose = onClose,
        hint = "Saved to History on $date.",
        footer = {
            PrimaryButton(
                "Save run",
                onClick = {
                    val m = meters ?: return@PrimaryButton
                    val min = mins ?: return@PrimaryButton
                    // The container's scope, so closing the sheet cannot cancel the write.
                    container.scope.launch { container.runs.saveRun(NewRun(startedAtMs = noonMs, distanceM = m, movingSec = min * 60, elapsedSec = min * 60, minutes = min)) }
                    distance = ""
                    minutes = ""
                    onClose()
                },
                large = true,
                enabled = meters != null && mins != null,
            )
        },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                QalaText("Distance (${distanceUnit(unit)})", Modifier.padding(bottom = 6.dp), QalaType.hint, Qala.colors.fgMuted)
                QalaTextField(distance, { distance = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } }, "0.0", "Distance in ${distanceUnit(unit)}", Modifier.fillMaxWidth(), keyboardType = KeyboardType.Decimal)
            }
            Column(Modifier.weight(1f)) {
                QalaText("Time (minutes)", Modifier.padding(bottom = 6.dp), QalaType.hint, Qala.colors.fgMuted)
                QalaTextField(minutes, { minutes = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } }, "0", "Time in minutes", Modifier.fillMaxWidth(), keyboardType = KeyboardType.Decimal)
            }
        }
    }
}
