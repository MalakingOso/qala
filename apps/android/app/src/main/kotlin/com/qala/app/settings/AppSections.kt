package com.qala.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.run.Gait
import com.qala.app.run.MapRegionRow
import com.qala.app.run.RunnerFigure
import com.qala.app.run.rememberRunner
import com.qala.app.run.swatch
import com.qala.data.model.CueEvery
import com.qala.data.model.GymSettings
import com.qala.data.model.RunnerOutfit
import com.qala.data.model.RunnerSkin
import com.qala.data.model.RunningSettings
import com.qala.data.model.ThemeMode
import com.qala.data.model.TitleFont
import com.qala.data.model.WeightUnit
import com.qala.design.ChipGrid
import com.qala.design.ChoiceChip
import com.qala.design.Group
import com.qala.design.GroupRow
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ToggleRow

/* The pages under Running & app. */

@Composable
internal fun RunningSection(gym: GymSettings, unit: WeightUnit, edit: EditGym, strap: StrapPick, onRunPlan: () -> Unit) {
    val c = Qala.colors
    val container = LocalAppContainer.current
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
        PickerRow("Cue every", cueLabels(unit), selected = CueEvery.entries.indexOf(running.cueEvery), width = 210.dp, groupLabel = "Cue every") { i ->
            val every = CueEvery.entries[i]
            edit(gym.copy(running = running.copy(cueEvery = every))) { setCueEvery(every) }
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
        MapRegionRow(container)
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

@Composable
internal fun AppearanceSection(gym: GymSettings, edit: EditGym) {
    val look = gym.appearance
    Group("Appearance") {
        PickerRow("Theme", ThemeLabels, selected = ThemeMode.entries.indexOf(look.theme), width = 210.dp, groupLabel = "Theme") { i ->
            val mode = ThemeMode.entries[i]
            edit(gym.copy(appearance = look.copy(theme = mode))) { setTheme(mode) }
        }
        PickerRow("Title font", TitleFontLabels, selected = TitleFont.entries.indexOf(look.titleFont), width = 210.dp, groupLabel = "Title font") { i ->
            val font = TitleFont.entries[i]
            edit(gym.copy(appearance = look.copy(titleFont = font))) { setTitleFont(font) }
        }
        GroupRow(last = true) { QalaText(TitleSample, style = QalaType.stageTitle) }
    }
}

/** The credits the run map's data asks for. Each row opens its source. */
@Composable
internal fun AboutSection() {
    val uri = LocalUriHandler.current
    Group("Map") {
        MapCredits.forEachIndexed { i, (name, what, url) ->
            GroupRow(
                Modifier
                    .clickable(role = Role.Button, onClickLabel = "Open in browser") { uri.openUri(url) }
                    .semantics { contentDescription = "$name, $what" },
                last = i == MapCredits.lastIndex,
                vertical = 10.dp,
            ) {
                Column(Modifier.weight(1f)) {
                    QalaText(name, style = QalaType.body)
                    QalaText(what, style = QalaType.hint, color = Qala.colors.fgMuted)
                }
                QalaIcon(QalaIcons.ChevronRight, null, size = 20.dp, tint = Qala.colors.fgMuted)
            }
        }
    }
}

private val MapCredits = listOf(
    Triple("OpenStreetMap", "Map data © OpenStreetMap contributors, ODbL", "https://www.openstreetmap.org/copyright"),
    Triple("Protomaps", "Basemap tiles", "https://protomaps.com"),
)
