package com.qala.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.qala.design.KitBox
import com.qala.design.KitGrid
import com.qala.design.KitRow
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaText

/* The pages under Running & app. */

@Composable
internal fun RunningSection(gym: GymSettings, unit: WeightUnit, edit: EditGym, strap: StrapPick, onRunPlan: () -> Unit) {
    val container = LocalAppContainer.current
    val running = gym.running
    val activeRunPlan by container.settings.activeRunPlan.collectAsState(initial = null)
    KitBox("Running") {
        val plan = activeRunPlan?.name ?: "None"
        NavRow("Run plan", plan, "Run plan, $plan", label = "Choose run plan", onClick = onRunPlan)
        SwitchRow("Audio cues", running.cues, { on -> edit(gym.copy(running = running.copy(cues = on))) { setRunCues(on) } }, sub = "Speaks distance, time and pace")
        SegRow("Cue every", cueLabels(unit), CueEvery.entries.indexOf(running.cueEvery), "Cue every") { i ->
            val every = CueEvery.entries[i]
            edit(gym.copy(running = running.copy(cueEvery = every))) { setCueEvery(every) }
        }
        SwitchRow("Auto-pause", running.autopause, { on -> edit(gym.copy(running = running.copy(autopause = on))) { setAutopause(on) } }, sub = "Pauses the clock when you stop")
        RunnerRows(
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
private fun RunnerRows(running: RunningSettings, onOutfit: (RunnerOutfit) -> Unit, onSkin: (RunnerSkin) -> Unit) {
    val runner by rememberRunner(running.outfit, running.skin)
    val fg = Qala.colors.fg
    KitRow("Runner", "You on the run map", trailing = {
        Box(Modifier.size(width = 40.7.dp, height = 54.dp)) { runner?.let { RunnerFigure(it, Gait.Run, Modifier.fillMaxSize()) } }
    })
    KitGrid(
        RunnerOutfit.entries.map { it to it.label },
        columns = 4,
        isOn = { it == running.outfit },
        onTap = onOutfit,
        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp).selectableGroup().semantics { contentDescription = "Outfit" },
    )
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
        RunnerSkin.entries.forEach { skin ->
            val on = skin == running.skin
            Box(
                Modifier
                    .size(34.dp)
                    .selectable(on, role = Role.RadioButton) { onSkin(skin) }
                    .semantics { contentDescription = "${skin.label} skin" }
                    // The mock's outline: 2 dp of ring, 2 dp clear of the circle, outside its box.
                    .drawBehind { if (on) drawCircle(fg, size.minDimension / 2 + 3.dp.toPx(), style = Stroke(2.dp.toPx())) }
                    .background(skin.swatch, CircleShape),
            )
        }
    }
}

@Composable
internal fun AppearanceSection(gym: GymSettings, edit: EditGym) {
    val look = gym.appearance
    KitBox("Appearance") {
        SegRow("Theme", ThemeLabels, ThemeMode.entries.indexOf(look.theme), "Theme") { i ->
            val mode = ThemeMode.entries[i]
            edit(gym.copy(appearance = look.copy(theme = mode))) { setTheme(mode) }
        }
        SegRow("Title font", TitleFontLabels, TitleFont.entries.indexOf(look.titleFont), "Title font") { i ->
            val font = TitleFont.entries[i]
            edit(gym.copy(appearance = look.copy(titleFont = font))) { setTitleFont(font) }
        }
        QalaText(TitleSample, Modifier.padding(top = 12.dp, bottom = 2.dp), KitType.title(26, 1.35f).copy(fontWeight = FontWeight.Medium), Qala.colors.fg)
    }
}

/** The credits the run map's data asks for. Each row opens its source. */
@Composable
internal fun AboutSection() {
    val uri = LocalUriHandler.current
    KitBox("Map") {
        MapCredits.forEachIndexed { i, (name, what, url) ->
            NavRow(name, what, "$name, $what", last = i == MapCredits.lastIndex, label = "Open in browser") { uri.openUri(url) }
        }
    }
}

private val MapCredits = listOf(
    Triple("OpenStreetMap", "Map data © OpenStreetMap contributors, ODbL", "https://www.openstreetmap.org/copyright"),
    Triple("Protomaps", "Basemap tiles", "https://protomaps.com"),
)
