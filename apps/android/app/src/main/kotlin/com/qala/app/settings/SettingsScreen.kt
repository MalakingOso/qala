package com.qala.app.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.plates.PlateFace
import com.qala.app.plates.pairsText
import com.qala.app.run.Gait
import com.qala.app.run.RunnerFigure
import com.qala.app.run.rememberRunner
import com.qala.app.run.swatch
import com.qala.app.skip.apply
import com.qala.app.skip.skipIcon
import com.qala.app.skip.undoWrites
import com.qala.app.today.TodayLoad
import com.qala.app.today.TodayUiState
import com.qala.app.workout.playChime
import com.qala.app.workout.playWarning
import com.qala.data.model.Chime
import com.qala.data.model.GymSettings
import com.qala.data.model.CueEvery
import com.qala.data.model.PlateSettings
import com.qala.data.model.RestAlert
import com.qala.data.model.RestSettings
import com.qala.data.model.RunnerOutfit
import com.qala.data.model.RunnerSkin
import com.qala.data.model.RunningSettings
import com.qala.data.model.SettingsRecord
import com.qala.data.model.ThemeMode
import com.qala.data.model.TitleFont
import com.qala.data.model.WeightUnit
import com.qala.data.repo.SettingsRepository
import com.qala.design.ChipGrid
import com.qala.design.ChoiceChip
import com.qala.design.DayStrip
import com.qala.design.GearSlot
import com.qala.design.Group
import com.qala.design.GroupRow
import com.qala.design.LinkButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaSwitch
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.RowStepper
import com.qala.design.ScalePicker
import com.qala.design.ScreenHead
import com.qala.design.SecondaryButton
import com.qala.design.SheetPage
import com.qala.design.ToggleRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private val GroupGap = 14.dp

/**
 * Settings (DESIGN 7.13) as a hub and drill-down pages, not one long scroll. The hub lists ten sections under
 * Training, Gym & gear and Running & app ([SettingsHub]), one row each with the stored value as its summary, and
 * fits on one screen. Tapping a row opens that section alone on its own sheet page; Back (the head's Back, the
 * system Back) returns to the hub, and Back from the hub leaves Settings. The sections keep the web's titles and
 * order inside their category: Training status, Training days, Warm-up and Rest timer; Units, Bars and plates,
 * Your plates and Equipment you own; Running and Appearance.
 *
 * Every row is stored (SettingsRepository: the core's training group for the unit and the days, the lifting
 * groups for the rest) and the lifting flow, the plate calculator and the warm-up read the stored values. Left
 * out on purpose: Check-ins (the daily sleep and stress check-in does not exist on Android) and Coach (its
 * screen shows the status).
 *
 * The hub and each page sit on the cream sheet under a wash head (S51), so they follow the theme. Each tap shows
 * its result at once and hands over to the stored value when it catches up, so two quick taps on a stepper do
 * not undo each other, and the writes go in tap order. Today's skip sheet opens over the Training status page
 * from Change, and Set active ends the status the way Today's Undo does. The calculator's Edit plates opens
 * the Your plates page by itself, as other buttons that point at one page do ([page]).
 */
@Composable
fun SettingsScreen(
    scroll: ScrollState,
    today: TodayLoad,
    ui: TodayUiState,
    onBack: () -> Unit,
    onPlates: () -> Unit,
    onRunPlan: () -> Unit = {},
    page: SettingsSection? = null,
) {
    val c = Qala.colors
    val container = LocalAppContainer.current
    val stored by container.settings.settings.collectAsState(initial = SettingsRecord())
    val model = (today as? TodayLoad.Ready)?.model

    // The weekday strip shows the tap at once and hands over to the stored value when it catches up.
    var pending by remember { mutableStateOf<List<Int>?>(null) }
    LaunchedEffect(stored.trainingWeekdays) { if (pending == stored.trainingWeekdays.sorted()) pending = null }
    val days = pending ?: stored.trainingWeekdays.sorted()

    var pendingUnit by remember { mutableStateOf<WeightUnit?>(null) }
    LaunchedEffect(stored.unit) { if (pendingUnit == stored.unit) pendingUnit = null }
    val unit = pendingUnit ?: stored.unit

    val storedGym by container.settings.gym.collectAsState(initial = GymSettings())
    var pendingGym by remember { mutableStateOf<GymSettings?>(null) }
    LaunchedEffect(storedGym) { if (pendingGym == storedGym) pendingGym = null }
    val gym = pendingGym ?: storedGym

    /**
     * Shows [next] now and stores it with [write]. The write starts undispatched on the container's scope, so it is queued
     * in tap order and outlives the screen; a write that fails drops the shown value back to the stored one.
     */
    fun edit(next: GymSettings, write: suspend SettingsRepository.() -> Unit) {
        pendingGym = next
        container.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                container.settings.write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pendingGym = null
            }
        }
    }

    // The hub is home; a section name here means its page is showing. Kept across rotation by name.
    var sectionName by rememberSaveable { mutableStateOf(page?.name) }
    val section = sectionName?.let { runCatching { SettingsSection.valueOf(it) }.getOrNull() }
    fun open(next: SettingsSection?) {
        sectionName = next?.name
    }
    BackHandler(enabled = section != null && page == null) { open(null) }
    val strap = rememberStrapPick(container)
    val detailScroll = remember(section) { ScrollState(0) }
    val status = model?.let { statusLine(it.dayStatus) }

    if (section == null) {
        SheetPage(scroll, head = { ScreenHead("Settings", onBack = onBack) }) {
            SettingsHub.forEachIndexed { categoryIndex, (category, sections) ->
                Group(category.title, if (categoryIndex == 0) Modifier else Modifier.padding(top = GroupGap)) {
                    sections.forEachIndexed { i, item ->
                        val summary = sectionSummary(item, status, days, unit, gym)
                        GroupRow(
                            Modifier
                                .clickable(role = Role.Button) { open(item) }
                                .semantics { contentDescription = "${item.title}, $summary" },
                            last = i == sections.lastIndex,
                            vertical = 10.dp,
                        ) {
                            Column(Modifier.weight(1f)) {
                                QalaText(item.title, style = QalaType.body)
                                QalaText(summary, style = QalaType.hint, color = c.fgMuted, maxLines = 1)
                            }
                            QalaIcon(QalaIcons.ChevronRight, null, size = 20.dp, tint = c.fgMuted)
                        }
                    }
                }
            }
        }
        return
    }

    val currentSection = section
    Box(Modifier.fillMaxSize()) {
    SheetPage(detailScroll, head = { ScreenHead(currentSection.title, onBack = { if (page == null) open(null) else onBack() }) }) {
        when (currentSection) {
        SettingsSection.Status -> {
        Group(
            "Training status",
            action = {
                if (model != null) {
                    LinkButton(
                        "Change",
                        onClick = { ui.skip.show(model.skip) },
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
        SettingsSection.Days -> {
        Group("Training days") {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                QalaText(WeekdayExplanation, Modifier.padding(bottom = 12.dp), QalaType.body.copy(fontSize = 12.5.sp, lineHeight = 17.sp), c.fgSecondary)
                DayStrip(
                    labels = WeekdayLabels,
                    names = WeekdayNames,
                    picked = days.toSet(),
                    onToggle = { day ->
                        val next = toggleWeekday(days, day)
                        if (next != days) {
                            pending = next
                            container.scope.launch { container.settings.setTrainingWeekdays(next) }
                        }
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
        SettingsSection.Units -> {
        Group("Units") {
            GroupRow(vertical = 8.dp) {
                QalaText("Weight", Modifier.weight(1f), QalaType.body)
                ScalePicker(
                    labels = UnitLabels,
                    selected = UnitChoices.indexOf(unit),
                    onPick = { i ->
                        val picked = UnitChoices[i]
                        if (picked != unit) {
                            pendingUnit = picked
                            container.scope.launch(start = CoroutineStart.UNDISPATCHED) { container.settings.setUnit(picked) }
                        }
                    },
                    groupLabel = "Weight unit",
                    modifier = Modifier.width(132.dp),
                    cellHeight = 44.dp,
                )
            }
            GroupRow(last = true) {
                QalaText("Distance and pace", Modifier.weight(1f), QalaType.body)
                QalaText(distanceAndPace(unit), style = QalaType.hint, color = c.fgMuted)
            }
        }

        }
        SettingsSection.Bars -> {
        val plates = gym.plates
        Group(
            "Bars and plates",
            action = {
                LinkButton("Calculator", onClick = onPlates, Modifier.semantics { contentDescription = "Open plate calculator" })
            },
        ) {
            GroupRow(vertical = 8.dp) {
                QalaText("Default bar", Modifier.weight(1f), QalaType.body)
                ScalePicker(
                    labels = DefaultBarLabels,
                    selected = defaultBarIndex(plates.defaultBar),
                    onPick = { i ->
                        val bar = PlateSettings.DefaultBarChoices[i]
                        edit(gym.copy(plates = plates.copy(defaultBar = bar))) { setDefaultBar(bar) }
                    },
                    groupLabel = "Default bar",
                    modifier = Modifier.width(150.dp),
                    cellHeight = 44.dp,
                )
            }
            GroupRow(vertical = 6.dp) {
                QalaText("EZ bar", Modifier.weight(1f), QalaType.body)
                RowStepper(
                    value = barText(plates.ezBar),
                    onStep = { d ->
                        val weight = stepEzBar(plates.ezBar, d)
                        edit(gym.copy(plates = plates.copy(ezBar = weight))) { setEzBar(weight) }
                    },
                    decreaseDescription = "Lighter EZ bar",
                    increaseDescription = "Heavier EZ bar",
                    canDecrease = canStepEzBar(plates.ezBar, -1),
                    canIncrease = canStepEzBar(plates.ezBar, 1),
                    valueWidth = 72.dp,
                )
            }
            val kgNote = kilogramPlatesNote(unit)
            GroupRow(last = kgNote == null) {
                QalaText("Collars", Modifier.weight(1f), QalaType.body)
                QalaText(barText(0.0), style = QalaType.hint, color = c.fgMuted)
            }
            if (kgNote != null) GroupRow(last = true) { QalaText(kgNote, style = QalaType.hint, color = c.fgMuted) }
        }

        }
        SettingsSection.Plates -> {
        val plates = gym.plates
        Group("Your plates") {
            val on55 = plates.uses55
            GroupRow(vertical = 6.dp) {
                PlateFace(PlateSettings.OptionalPlate, plates.plates, height = PlateChipDp)
                QalaText("55 lb", style = QalaType.body)
                Spacer(Modifier.weight(1f))
                if (on55) {
                    RowStepper(
                        value = text55(plates),
                        onStep = { d ->
                            val next = plates.stepped55(d)
                            edit(gym.copy(plates = next)) { setPlates(next.plates) }
                        },
                        decreaseDescription = "One fewer pair of 55 lb plates",
                        increaseDescription = "One more pair of 55 lb plates",
                        canDecrease = canStep55(plates, -1),
                        canIncrease = canStep55(plates, 1),
                        valueWidth = 58.dp,
                    )
                } else {
                    QalaText(text55(plates), style = QalaType.hint, color = c.fgMuted)
                }
                QalaSwitch(
                    on = on55,
                    onToggle = { on ->
                        val next = plates.with55(if (on) 1.0 else null)
                        edit(gym.copy(plates = next)) { setPlates(next.plates) }
                    },
                    label = "Use 55 lb plates",
                )
            }
            val rows = plateRows(plates)
            rows.forEachIndexed { i, row ->
                GroupRow(last = i == rows.lastIndex, vertical = 6.dp) {
                    PlateFace(row.weight, plates.plates, height = PlateChipDp)
                    QalaText(row.label, Modifier.weight(1f), QalaType.body)
                    RowStepper(
                        value = pairsText(row.pairs),
                        onStep = { d ->
                            val next = plates.stepped(row.weight, d)
                            edit(gym.copy(plates = next)) { setPlates(next.plates) }
                        },
                        decreaseDescription = "One fewer pair of ${row.label} plates",
                        increaseDescription = "One more pair of ${row.label} plates",
                        canDecrease = row.canLess,
                        canIncrease = row.canMore,
                        valueWidth = 64.dp,
                    )
                }
            }
        }

        }
        SettingsSection.Equipment -> {
        Group("Equipment you own") {
            EquipmentRows.forEachIndexed { i, row ->
                ToggleRow(
                    label = row.label,
                    on = gym.equipment.owns(row.item),
                    onToggle = { owned -> edit(gym.copy(equipment = gym.equipment.with(row.item, owned))) { setOwned(row.item, owned) } },
                    last = i == EquipmentRows.lastIndex,
                    leading = { GearSlot(row.gear, width = 64.dp) },
                )
            }
        }

        }
        SettingsSection.Warmup -> {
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
        SettingsSection.Rest -> {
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
            GroupRow(vertical = 8.dp) {
                QalaText("Alert", Modifier.weight(1f), QalaType.body)
                ScalePicker(
                    labels = AlertLabels,
                    selected = RestAlert.entries.indexOf(gym.rest.alert),
                    onPick = { i ->
                        val alert = RestAlert.entries[i]
                        edit(gym.copy(rest = gym.rest.copy(alert = alert))) { setRestAlert(alert) }
                    },
                    groupLabel = "Alert when a rest ends",
                    modifier = Modifier.width(220.dp),
                    cellHeight = 44.dp,
                )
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
        SettingsSection.Running -> {
        val running = gym.running
        val activeRunPlan by container.settings.activeRunPlan.collectAsState(initial = null)
        Group("Running") {
            GroupRow(
                Modifier
                    .clickable(role = Role.Button, onClickLabel = "Choose run plan") { onRunPlan() }
                    .semantics { contentDescription = "Run plan, ${activeRunPlan?.name ?: "None"}" },
                vertical = 10.dp,
            ) {
                Column(Modifier.weight(1f)) {
                    QalaText("Run plan", style = QalaType.body)
                    QalaText(activeRunPlan?.name ?: "None", style = QalaType.hint, color = c.fgMuted)
                }
                QalaIcon(QalaIcons.ChevronRight, null, size = 20.dp, tint = c.fgMuted)
            }
            ToggleRow(
                label = "Audio cues",
                hint = "Speaks distance, time and pace",
                on = running.cues,
                onToggle = { on -> edit(gym.copy(running = running.copy(cues = on))) { setRunCues(on) } },
            )
            GroupRow(vertical = 8.dp) {
                QalaText("Cue every", Modifier.weight(1f), QalaType.body)
                ScalePicker(
                    labels = cueLabels(unit),
                    selected = CueEvery.entries.indexOf(running.cueEvery),
                    onPick = { i ->
                        val every = CueEvery.entries[i]
                        edit(gym.copy(running = running.copy(cueEvery = every))) { setCueEvery(every) }
                    },
                    groupLabel = "Cue every",
                    modifier = Modifier.width(210.dp),
                    cellHeight = 44.dp,
                )
            }
            ToggleRow(
                label = "Auto-pause",
                hint = "Pauses the clock when you stop",
                on = running.autopause,
                onToggle = { on -> edit(gym.copy(running = running.copy(autopause = on))) { setAutopause(on) } },
            )
            RunnerRow(
                running,
                onOutfit = { outfit -> edit(gym.copy(running = running.copy(outfit = outfit))) { setRunnerOutfit(outfit) } },
                onSkin = { skin -> edit(gym.copy(running = running.copy(skin = skin))) { setRunnerSkin(skin) } },
            )
            StrapRow(strap)
            com.qala.app.run.MapRegionRow(container)
        }

        }
        SettingsSection.Appearance -> {
        val look = gym.appearance
        Group("Appearance") {
            GroupRow(vertical = 8.dp) {
                QalaText("Theme", Modifier.weight(1f), QalaType.body)
                ScalePicker(
                    labels = ThemeLabels,
                    selected = ThemeMode.entries.indexOf(look.theme),
                    onPick = { i ->
                        val mode = ThemeMode.entries[i]
                        edit(gym.copy(appearance = look.copy(theme = mode))) { setTheme(mode) }
                    },
                    groupLabel = "Theme",
                    modifier = Modifier.width(210.dp),
                    cellHeight = 44.dp,
                )
            }
            GroupRow(vertical = 8.dp) {
                QalaText("Title font", Modifier.weight(1f), QalaType.body)
                ScalePicker(
                    labels = TitleFontLabels,
                    selected = TitleFont.entries.indexOf(look.titleFont),
                    onPick = { i ->
                        val font = TitleFont.entries[i]
                        edit(gym.copy(appearance = look.copy(titleFont = font))) { setTitleFont(font) }
                    },
                    groupLabel = "Title font",
                    modifier = Modifier.width(210.dp),
                    cellHeight = 44.dp,
                )
            }
            GroupRow(last = true) { QalaText(TitleSample, style = QalaType.stageTitle) }
        }
        }
        }
    }
    strap.Sheet()
    }
}

/** How you look on the run map: the runner as drawn there, the outfits and the skin tones. */
@Composable
private fun RunnerRow(running: RunningSettings, onOutfit: (RunnerOutfit) -> Unit, onSkin: (RunnerSkin) -> Unit) {
    val runner by rememberRunner(running.outfit, running.skin)
    GroupRow(vertical = 10.dp) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    QalaText("Runner", style = QalaType.body)
                    QalaText("You on the run map", style = QalaType.hint, color = Qala.colors.fgMuted)
                }
                // Near the size the frames were rendered for, so it stays sharp.
                Box(Modifier.size(width = 48.dp, height = 56.dp)) { runner?.let { RunnerFigure(it, Gait.Run, Modifier.fillMaxSize()) } }
            }
            ChipGrid(RunnerOutfit.entries, columns = 4, groupLabel = "Outfit") { outfit, modifier ->
                ChoiceChip(outfit.label, outfit == running.outfit, { onOutfit(outfit) }, modifier)
            }
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                RunnerSkin.entries.forEach { skin ->
                    val on = skin == running.skin
                    Box(
                        Modifier.weight(1f).height(44.dp).selectable(on, role = Role.RadioButton) { onSkin(skin) }
                            .semantics { contentDescription = "${skin.label} skin" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(34.dp).border(2.dp, if (on) Qala.colors.fg else Color.Transparent, CircleShape)
                                .padding(4.dp).background(skin.swatch, CircleShape),
                        )
                    }
                }
            }
        }
    }
}

/** The plate faces in Settings rows are a little smaller than the calculator's, so a stepper fits beside the 55s. */
private const val PlateChipDp = 32f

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
