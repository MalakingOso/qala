package com.qala.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.skip.apply
import com.qala.app.skip.reasonTitle
import com.qala.app.skip.undoWrites
import com.qala.app.today.TodayModel
import com.qala.app.workout.playChime
import com.qala.app.workout.playWarning
import com.qala.data.model.Chime
import com.qala.data.model.GymSettings
import com.qala.data.model.RestAlert
import com.qala.data.model.RestSettings
import com.qala.design.KitBox
import com.qala.design.KitGrid
import com.qala.design.KitLink
import com.qala.design.KitMiniStepper
import com.qala.design.KitRow
import com.qala.design.KitType
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import kotlinx.coroutines.launch

/* The pages under Training: status, days, warm-up and rest. */

/** What today counts as, Change (the skip sheet) and the way back to training. [model] is null while Today is being worked out. */
@Composable
internal fun StatusSection(model: TodayModel?, status: StatusLine?, onChange: (TodayModel) -> Unit) {
    val container = LocalAppContainer.current
    KitBox(
        "Training status",
        trailing = model?.let { m -> { KitLink("Change", { onChange(m) }, Modifier.semantics { contentDescription = "Change today's status" }) } },
    ) {
        val day = model?.dayStatus
        val live = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
        when {
            status == null -> Meta("Getting today ready.")
            !status.set || day == null -> KitRow(status.text, status.hint, live, last = true)
            else -> {
                KitRow("${reasonTitle(day.reason)}.", statusEffect(day), live)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Change", onClick = { onChange(model) }, Modifier.weight(1f))
                    PrimaryButton(
                        "Set active",
                        // The container's scope, not the screen's: these buttons go away when the snapshot catches up.
                        onClick = { container.scope.launch { container.availability.apply(undoWrites(day, model.plan.date)) } },
                        modifier = Modifier.weight(1f).height(44.dp),
                    )
                }
                Meta("Back to training")
            }
        }
    }
}

@Composable
internal fun DaysSection(days: List<Int>, onDays: (List<Int>) -> Unit) {
    KitBox("Training days") {
        QalaText(WeekdayExplanation, style = KitType.ui(14f), color = Qala.colors.fg)
        WeekChips(days, onDays, Modifier.padding(top = 4.dp, bottom = 10.dp))
        // One line, in two texts so the count can be found on its own.
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = weekdaySummary(days) }) {
            Meta(weekdayCount(days))
            Meta(" · ${weekdayNames(days)}")
        }
        weekdayWarning(days)?.let { Meta(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }
}

/** `.q-week`: the seven days as chips, each on or off and spoken by its full name. */
@Composable
private fun WeekChips(days: List<Int>, onDays: (List<Int>) -> Unit, modifier: Modifier = Modifier) {
    val c = Qala.colors
    val shape = RoundedCornerShape(14.dp)
    Row(modifier.fillMaxWidth().semantics { contentDescription = "Training days" }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        WeekdayLabels.forEachIndexed { day, label ->
            val on = day in days
            Box(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (on) c.fg else Color.Transparent)
                    .border(2.dp, if (on) c.fg else c.fg.copy(alpha = 0.32f), shape)
                    .toggleable(value = on, role = Role.Checkbox) {
                        val next = toggleWeekday(days, day)
                        if (next != days) onDays(next)
                    }
                    .semantics { contentDescription = WeekdayNames[day] }
                    .heightIn(min = 38.dp),
                contentAlignment = Alignment.Center,
            ) {
                QalaText(label, style = KitType.title(12, 1.3f), color = if (on) c.bg else c.fg, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun WarmupSection(gym: GymSettings, edit: EditGym) {
    val warmup = gym.warmup
    val rows = warmupRows(warmup, gym.equipment)
    fun step(direction: Int) {
        val minutes = stepWarmupMinutes(warmup.minutes, direction)
        edit(gym.copy(warmup = warmup.copy(minutes = minutes))) { setWarmupMinutes(minutes) }
    }
    KitBox("Warm-up") {
        SwitchRow("Build a warm-up", warmup.enabled, { on -> edit(gym.copy(warmup = warmup.copy(enabled = on))) { setWarmupEnabled(on) } })
        SwitchRow(
            "Soft tissue",
            warmup.softTissue,
            { on -> edit(gym.copy(warmup = warmup.copy(softTissue = on))) { setSoftTissue(on) } },
            enabled = rows.softTissue,
        )
        SwitchRow(
            "Prefer Theragun",
            warmup.preferPercussion,
            { on -> edit(gym.copy(warmup = warmup.copy(preferPercussion = on))) { setPreferPercussion(on) } },
            enabled = rows.preferPercussion,
        )
        KitRow("Time", modifier = Modifier.alpha(if (rows.time) 1f else 0.45f), last = true, trailing = {
            KitMiniStepper(
                minutesText(warmup.minutes),
                onLess = { step(-1) },
                onMore = { step(1) },
                lessLabel = "Shorter warm-up",
                moreLabel = "Longer warm-up",
                canLess = rows.time && canStepWarmupMinutes(warmup.minutes, -1),
                canMore = rows.time && canStepWarmupMinutes(warmup.minutes, 1),
            )
        })
    }
}

@Composable
internal fun RestSection(gym: GymSettings, edit: EditGym) {
    val rest = gym.rest
    val context = LocalContext.current
    KitBox("Rest timer") {
        SwitchRow("Automatic rest", rest.auto, { on -> edit(gym.copy(rest = rest.copy(auto = on))) { setAutoRest(on) } }, sub = "Logging a set opens Rest")
        SwitchRow("Show plates", rest.showPlates, { on -> edit(gym.copy(rest = rest.copy(showPlates = on))) { setShowPlates(on) } }, sub = "On set rows, Rest and the warm-up")
        SwitchRow(
            "Adjust load on grinds",
            rest.adjustLoad,
            { on -> edit(gym.copy(rest = rest.copy(adjustLoad = on))) { setAdjustLoad(on) } },
            sub = "A grind lowers the sets still to come, or drops them",
        )
        SegRow("Warning", WarnLabels, RestSettings.WarnChoices.indexOf(rest.warnSec).coerceAtLeast(0), "Warning before a rest ends") { i ->
            val seconds = RestSettings.WarnChoices[i]
            edit(gym.copy(rest = rest.copy(warnSec = seconds))) { setRestWarning(seconds) }
        }
        SegRow("Alert", AlertLabels, RestAlert.entries.indexOf(rest.alert), "Alert when a rest ends") { i ->
            val alert = RestAlert.entries[i]
            edit(gym.copy(rest = rest.copy(alert = alert))) { setRestAlert(alert) }
        }
        ChimeChoice(
            label = "Warning sound",
            hint = if (rest.warnSec == 0) "The warning is off" else "A few seconds before the rest ends",
            selected = rest.warnChime,
            onPick = { chime ->
                playWarning(context, chime)
                edit(gym.copy(rest = rest.copy(warnChime = chime))) { setWarnChime(chime) }
            },
        )
        ChimeChoice(
            label = "Start sound",
            hint = if (rest.alert == RestAlert.Vibrate) "Silent until Alert is Sound or Both" else "When the rest is over",
            selected = rest.startChime,
            onPick = { chime ->
                playChime(context, chime)
                edit(gym.copy(rest = rest.copy(startChime = chime))) { setStartChime(chime) }
            },
        )
    }
}

/** A sound setting: its row, then every chime as a chip, and tapping one plays it. */
@Composable
private fun ChimeChoice(label: String, hint: String, selected: Chime, onPick: (Chime) -> Unit) {
    KitRow(label, hint)
    KitGrid(
        Chime.entries.map { it to it.label },
        columns = 4,
        isOn = { it == selected },
        onTap = onPick,
        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp).selectableGroup().semantics { contentDescription = label },
    )
}
