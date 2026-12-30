package com.qala.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.skip.apply
import com.qala.app.skip.skipIcon
import com.qala.app.skip.undoWrites
import com.qala.app.today.TodayModel
import com.qala.app.workout.playChime
import com.qala.app.workout.playWarning
import com.qala.data.model.Chime
import com.qala.data.model.GymSettings
import com.qala.data.model.RestAlert
import com.qala.data.model.RestSettings
import com.qala.design.ChipGrid
import com.qala.design.ChoiceChip
import com.qala.design.DayStrip
import com.qala.design.Group
import com.qala.design.GroupRow
import com.qala.design.LinkButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.RowStepper
import com.qala.design.ScalePicker
import com.qala.design.SecondaryButton
import com.qala.design.ToggleRow
import kotlinx.coroutines.launch

/* The pages under Training: status, days, warm-up and rest. */

/** What today counts as, Change (the skip sheet) and the way back to training. [model] is null while Today is being worked out. */
@Composable
internal fun StatusSection(model: TodayModel?, status: StatusLine?, onChange: (TodayModel) -> Unit) {
    val c = Qala.colors
    val container = LocalAppContainer.current
    Group(
        "Training status",
        action = {
            if (model != null) {
                LinkButton(
                    "Change",
                    onClick = { onChange(model) },
                    Modifier.semantics { contentDescription = "Change today's status" },
                )
            }
        },
    ) {
        if (status == null) {
            GroupRow(last = true) { QalaText("Getting today ready.", style = QalaType.hint, color = c.fgMuted) }
        } else {
            GroupRow(last = !status.set) {
                QalaIcon(status.reason?.let(::skipIcon) ?: QalaIcons.PersonStanding, null, size = 20.dp)
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    QalaText(status.text, style = QalaType.body)
                    QalaText(status.hint, style = QalaType.hint, color = c.fgMuted)
                }
            }
            if (status.set) {
                GroupRow(last = true, vertical = 8.dp) {
                    QalaText("Back to training", Modifier.weight(1f), QalaType.body)
                    SecondaryButton(
                        "Set active",
                        onClick = {
                            val day = model?.dayStatus ?: return@SecondaryButton
                            // The container's scope, not the screen's: the status card goes away when the snapshot catches up.
                            container.scope.launch { container.availability.apply(undoWrites(day, model.plan.date)) }
                        },
                        small = true,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DaysSection(days: List<Int>, onDays: (List<Int>) -> Unit) {
    val c = Qala.colors
    Group("Training days") {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            QalaText(WeekdayExplanation, Modifier.padding(bottom = 12.dp), QalaType.body.copy(fontSize = 12.5.sp, lineHeight = 17.sp), c.fgSecondary)
            DayStrip(
                labels = WeekdayLabels,
                names = WeekdayNames,
                picked = days.toSet(),
                onToggle = { day ->
                    val next = toggleWeekday(days, day)
                    if (next != days) onDays(next)
                },
                groupLabel = "Training days",
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp).semantics(mergeDescendants = true) { contentDescription = weekdaySummary(days) },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                QalaText(weekdayCount(days), style = QalaType.bodyStrong.copy(fontSize = 12.5.sp, lineHeight = 17.sp), color = c.fg)
                QalaText(weekdayNames(days), style = QalaType.body.copy(fontSize = 12.sp, lineHeight = 17.sp), color = c.fgMuted)
            }
            QalaText(
                weekdayWarning(days).orEmpty(),
                Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                QalaType.body.copy(fontSize = 12.sp, lineHeight = 17.sp),
                c.fgSecondary,
            )
        }
    }
}

@Composable
internal fun WarmupSection(gym: GymSettings, edit: EditGym) {
    val warmup = gym.warmup
    val rows = warmupRows(warmup, gym.equipment)
    Group("Warm-up") {
        ToggleRow(
            label = "Build a warm-up",
            on = warmup.enabled,
            onToggle = { on -> edit(gym.copy(warmup = warmup.copy(enabled = on))) { setWarmupEnabled(on) } },
        )
        ToggleRow(
            label = "Soft tissue",
            on = warmup.softTissue,
            onToggle = { on -> edit(gym.copy(warmup = warmup.copy(softTissue = on))) { setSoftTissue(on) } },
            enabled = rows.softTissue,
        )
        ToggleRow(
            label = "Prefer Theragun",
            on = warmup.preferPercussion,
            onToggle = { on -> edit(gym.copy(warmup = warmup.copy(preferPercussion = on))) { setPreferPercussion(on) } },
            enabled = rows.preferPercussion,
        )
        GroupRow(Modifier.alpha(if (rows.time) 1f else 0.45f), last = true, vertical = 6.dp) {
            QalaText("Time", Modifier.weight(1f), QalaType.body)
            RowStepper(
                value = minutesText(warmup.minutes),
                onStep = { d ->
                    val minutes = stepWarmupMinutes(warmup.minutes, d)
                    edit(gym.copy(warmup = warmup.copy(minutes = minutes))) { setWarmupMinutes(minutes) }
                },
                decreaseDescription = "Shorter warm-up",
                increaseDescription = "Longer warm-up",
                canDecrease = rows.time && canStepWarmupMinutes(warmup.minutes, -1),
                canIncrease = rows.time && canStepWarmupMinutes(warmup.minutes, 1),
                valueWidth = 72.dp,
            )
        }
    }
}

@Composable
internal fun RestSection(gym: GymSettings, edit: EditGym) {
    Group("Rest timer") {
        ToggleRow(
            label = "Automatic rest",
            hint = "Logging a set opens Rest",
            on = gym.rest.auto,
            onToggle = { on -> edit(gym.copy(rest = gym.rest.copy(auto = on))) { setAutoRest(on) } },
        )
        ToggleRow(
            label = "Show plates",
            hint = "On set rows, Rest and the warm-up",
            on = gym.rest.showPlates,
            onToggle = { on -> edit(gym.copy(rest = gym.rest.copy(showPlates = on))) { setShowPlates(on) } },
        )
        ToggleRow(
            label = "Adjust load on grinds",
            hint = "A grind lowers the sets still to come, or drops them",
            on = gym.rest.adjustLoad,
            onToggle = { on -> edit(gym.copy(rest = gym.rest.copy(adjustLoad = on))) { setAdjustLoad(on) } },
        )
        GroupRow(vertical = 8.dp) {
            // The label takes its own width and the picker the rest, so the word never breaks.
            QalaText("Warning", style = QalaType.body)
            ScalePicker(
                labels = WarnLabels,
                selected = RestSettings.WarnChoices.indexOf(gym.rest.warnSec).coerceAtLeast(0),
                onPick = { i ->
                    val seconds = RestSettings.WarnChoices[i]
                    edit(gym.copy(rest = gym.rest.copy(warnSec = seconds))) { setRestWarning(seconds) }
                },
                groupLabel = "Warning before a rest ends",
                modifier = Modifier.weight(1f),
                cellHeight = 44.dp,
            )
        }
        PickerRow("Alert", AlertLabels, selected = RestAlert.entries.indexOf(gym.rest.alert), width = 220.dp, groupLabel = "Alert when a rest ends") { i ->
            val alert = RestAlert.entries[i]
            edit(gym.copy(rest = gym.rest.copy(alert = alert))) { setRestAlert(alert) }
        }
        val context = LocalContext.current
        ChimeRow(
            label = "Warning sound",
            hint = if (gym.rest.warnSec == 0) "The warning is off" else "A few seconds before the rest ends",
            selected = gym.rest.warnChime,
            onPick = { chime ->
                playWarning(context, chime)
                edit(gym.copy(rest = gym.rest.copy(warnChime = chime))) { setWarnChime(chime) }
            },
        )
        ChimeRow(
            label = "Start sound",
            hint = if (gym.rest.alert == RestAlert.Vibrate) "Silent until Alert is Sound or Both" else "When the rest is over",
            selected = gym.rest.startChime,
            last = true,
            onPick = { chime ->
                playChime(context, chime)
                edit(gym.copy(rest = gym.rest.copy(startChime = chime))) { setStartChime(chime) }
            },
        )
    }
}

/** A sound setting: every chime as a chip, and tapping one plays it. */
@Composable
private fun ChimeRow(label: String, hint: String, selected: Chime, onPick: (Chime) -> Unit, last: Boolean = false) {
    GroupRow(vertical = 10.dp, last = last) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                QalaText(label, style = QalaType.body)
                QalaText(hint, style = QalaType.hint, color = Qala.colors.fgMuted)
            }
            ChipGrid(Chime.entries, columns = 4, groupLabel = label) { chime, modifier ->
                ChoiceChip(chime.label, chime == selected, { onPick(chime) }, modifier)
            }
        }
    }
}
