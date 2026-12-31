package com.qala.app.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.today.TodayLoad
import com.qala.app.today.TodayUiState
import com.qala.data.model.GymSettings
import com.qala.data.model.SettingsRecord
import com.qala.data.model.WeightUnit
import com.qala.data.repo.SettingsRepository
import com.qala.design.Group
import com.qala.design.GroupRow
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScalePicker
import com.qala.design.ScreenHead
import com.qala.design.SheetPage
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
                                QalaText(summary, style = QalaType.hint, color = c.fgMuted, maxLines = 2)
                            }
                            QalaIcon(QalaIcons.ChevronRight, null, size = 20.dp, tint = c.fgMuted)
                        }
                    }
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        SheetPage(detailScroll, head = { ScreenHead(section.title, onBack = { if (page == null) open(null) else onBack() }) }) {
            when (section) {
                SettingsSection.Status -> StatusSection(model, status, onChange = { ui.skip.show(it.skip) })
                SettingsSection.Days -> DaysSection(days, onDays = { next ->
                    pending = next
                    container.scope.launch { container.settings.setTrainingWeekdays(next) }
                })
                SettingsSection.Warmup -> WarmupSection(gym, ::edit)
                SettingsSection.Rest -> RestSection(gym, ::edit)
                SettingsSection.Units -> UnitsSection(unit, onUnit = { picked ->
                    pendingUnit = picked
                    container.scope.launch(start = CoroutineStart.UNDISPATCHED) { container.settings.setUnit(picked) }
                })
                SettingsSection.Bars -> BarsSection(gym, unit, ::edit, onPlates)
                SettingsSection.Plates -> PlatesSection(gym, ::edit)
                SettingsSection.Equipment -> EquipmentSection(gym, ::edit)
                SettingsSection.Running -> RunningSection(gym, unit, ::edit, strap, onRunPlan)
                SettingsSection.Appearance -> AppearanceSection(gym, ::edit)
                SettingsSection.About -> AboutSection()
            }
        }
        strap.Sheet()
    }
}

/** Shows the next settings at once and stores them with the write given (see `edit` in [SettingsScreen]). */
internal typealias EditGym = (GymSettings, suspend SettingsRepository.() -> Unit) -> Unit

/** A label and a segmented picker at the end of its row. */
@Composable
internal fun PickerRow(label: String, labels: List<String>, selected: Int?, width: Dp, groupLabel: String, onPick: (Int) -> Unit) {
    GroupRow(vertical = 8.dp) {
        QalaText(label, Modifier.weight(1f), QalaType.body)
        ScalePicker(labels = labels, selected = selected, onPick = onPick, groupLabel = groupLabel, modifier = Modifier.width(width), cellHeight = 44.dp)
    }
}
