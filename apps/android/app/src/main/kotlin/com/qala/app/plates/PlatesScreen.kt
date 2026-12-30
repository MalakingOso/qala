package com.qala.app.plates

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.data.core.PlateEntry
import com.qala.data.core.PlatePlan
import com.qala.data.core.QalaCore
import com.qala.data.core.nearestLoadable
import com.qala.data.core.planPlates
import com.qala.data.model.GymSettings
import com.qala.design.GlassButton
import com.qala.design.Group
import com.qala.design.GroupLabel
import com.qala.design.GroupRow
import com.qala.design.IconButton
import com.qala.design.Qala
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScalePicker
import com.qala.design.ScreenHead
import com.qala.design.SheetCard
import com.qala.design.SheetPage
import com.qala.design.Wash
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The plate calculator (DESIGN 7.12): a big target, the bar choice, the loaded bar drawn from the
 * Blender sprites, the arithmetic, and the inventory as plate faces. The math is the Rust port in
 * qala-core, planned on the bar and the inventory Settings holds. As on the web, picking 45 or 35 sets
 * the default bar every lift is planned with, while the curl bar is a choice for this screen only.
 * Reached from Settings, as the web reaches it from its Bars and plates group; Edit plates goes back to
 * Settings, where the inventory is edited.
 */
@Composable
fun PlatesScreen(scroll: ScrollState, onBack: () -> Unit, onEditPlates: () -> Unit) {
    val c = Qala.colors
    val container = LocalAppContainer.current
    val setup = container.settings.gym.collectAsState(initial = GymSettings()).value.plates
    var target by rememberSaveable { mutableStateOf(DefaultTarget) }
    var ez by rememberSaveable { mutableStateOf(false) }
    val options = barOptions(setup)
    val barIndex = selectedBarIndex(options, setup, ez)
    val bar = options[barIndex]
    val plan by produceState<PlatePlan?>(null, target, bar, setup.plates) {
        value = withContext(Dispatchers.Default) {
            QalaCore.planPlates(target, bar.weight, setup.plates)
        }
    }
    val load = plan?.nearestLoadable()
    val perSide = load?.perSide ?: emptyList()

    SheetPage(
        scroll,
        head = { ScreenHead("Plates", onBack = onBack, actions = { GlassButton(onEditPlates, label = "Edit plates") }) },
    ) {
        SheetCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1.2f)) {
                    GroupLabel("Target")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(QalaIcons.Minus, "Less weight", onClick = { target = stepTarget(target, -1, bar.weight) })
                        QalaText(
                            "${fmtWeight(target)} lb",
                            style = QalaType.figure.copy(fontSize = 24.sp),
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                        )
                        IconButton(QalaIcons.Plus, "More weight", onClick = { target = stepTarget(target, 1, bar.weight) })
                    }
                }
                Column(Modifier.weight(1f)) {
                    GroupLabel("Bar")
                    ScalePicker(
                        labels = options.map { it.label },
                        selected = barIndex,
                        onPick = { picked ->
                            ez = options[picked].ez
                            if (!ez) container.scope.launch(start = CoroutineStart.UNDISPATCHED) { container.settings.setDefaultBar(options[picked].weight) }
                        },
                        groupLabel = "Bar",
                        cellHeight = 44.dp,
                        fontSize = 12.5.sp,
                    )
                }
            }
            val caption = calcCaption(bar, perSide, load?.perSideTotal ?: 0.0)
            // The loaded bar sits on a night ground of its own, the chart panel's, so the plates read the same in both themes.
            Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp).clip(RoundedCornerShape(10.dp)).background(Wash.Night).padding(horizontal = 12.dp, vertical = 4.dp)) {
                PlateDrawing(perSide, bar.ez, caption, setup.plates)
            }
            QalaText(caption, style = QalaType.body, color = c.fgSecondary)
            Spacer(Modifier.height(4.dp))
            val summary = calcSummary(bar, load, target)
            Row(verticalAlignment = Alignment.CenterVertically) {
                QalaText(summary.main, style = QalaType.body)
                if (summary.hint != null) {
                    Spacer(Modifier.width(8.dp))
                    QalaText(summary.hint, style = QalaType.hint, color = c.fgMuted)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Group("Your plates") {
            setup.plates.forEachIndexed { i, entry ->
                GroupRow(last = i == setup.plates.lastIndex) {
                    PlateFace(entry.weight, setup.plates)
                    QalaText("${fmtWeight(entry.weight)} lb", style = QalaType.body)
                    Spacer(Modifier.weight(1f))
                    QalaText(pairsText(entry.pairs), style = QalaType.hint, color = c.fgMuted)
                }
            }
        }
    }
}

/**
 * One side of the loaded bar, every weight where a lifter sees it. Sprites only: the bar, sleeve and plates are the Blender
 * renders, placed by [plateLayout]. [LoadedSleeve] is that drawing at any height, which the plate calculator draws large and the
 * logger draws small under the weight figure.
 */
@Composable
private fun PlateDrawing(perSide: List<Double>, ez: Boolean, caption: String, inventory: List<PlateEntry>) {
    LoadedSleeve(
        perSide, inventory, Modifier.fillMaxWidth(), DrawHeightDp.dp, ez, labelled = true, description = caption,
        floorColor = Color(0, 0, 0, 56), labelColor = Wash.ChartLabel.color,
    )
}
