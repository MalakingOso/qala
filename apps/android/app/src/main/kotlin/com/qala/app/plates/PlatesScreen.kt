package com.qala.app.plates

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.data.core.PlatePlan
import com.qala.data.core.QalaCore
import com.qala.data.core.nearestLoadable
import com.qala.data.core.planPlates
import com.qala.data.model.BarKind
import com.qala.data.model.GymSettings
import com.qala.design.KitLink
import com.qala.design.KitMiniStepper
import com.qala.design.KitSegmented
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaSheet
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The plate calculator (DESIGN 7.12) as the mock's sheet over Bars and plates: a big target, the loaded bar drawn from
 * the Blender sprites, the plates on each side and the bar choice. The math is the Rust port in qala-core, planned on the
 * bar and the inventory Settings holds. As on the web, picking 45 or 35 sets the default bar every lift is planned with,
 * while the curl bar and the trap bar are choices for this sheet only. [onEditPlates] goes to the inventory.
 */
@Composable
fun PlateCalculatorSheet(open: Boolean, onClose: () -> Unit, onEditPlates: () -> Unit) {
    val container = LocalAppContainer.current
    val setup = container.settings.gym.collectAsState(initial = GymSettings()).value.plates
    var target by rememberSaveable { mutableStateOf(DefaultTarget) }
    var kind by rememberSaveable { mutableStateOf(BarKind.Straight) }
    val options = barOptions(setup)
    val barIndex = selectedBarIndex(options, setup, kind)
    val bar = options[barIndex]
    val plan by produceState<PlatePlan?>(null, target, bar, setup.plates) {
        value = withContext(Dispatchers.Default) {
            QalaCore.planPlates(target, bar.weight, setup.plates)
        }
    }
    val load = plan?.nearestLoadable()
    val perSide = load?.perSide ?: emptyList()

    QalaSheet(open = open, title = "Calculator", onClose = onClose, footer = { SecondaryButton("Close", onClose) }) {
        val c = Qala.colors
        val line = KitType.mono(11.5f, FontWeight.Medium, 1.5f)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            KitMiniStepper(
                "${fmtWeight(target)} lb",
                onLess = { target = stepTarget(target, -1, bar.weight) },
                onMore = { target = stepTarget(target, 1, bar.weight) },
                lessLabel = "Less weight",
                moreLabel = "More weight",
                big = true,
            )
        }
        // The mock's 300 by 96 bar: an 88 dp drawing is its scale, and the shift puts the collar where it has it.
        Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), contentAlignment = Alignment.TopCenter) {
            LoadedSleeve(
                perSide, setup.plates, Modifier.width(300.dp).offset(x = (-17).dp), 88.dp, bar.kind,
                description = calcCaption(bar, perSide, load?.perSideTotal ?: 0.0), floorColor = Color.Transparent,
            )
        }
        val side = if (perSide.isEmpty()) "empty bar" else "per side ${perSide.joinToString(" · ") { fmtWeight(it) }}"
        QalaText(side, Modifier.fillMaxWidth(), line, c.fgMuted, textAlign = TextAlign.Center)
        calcSummary(bar, load, target).hint?.let { QalaText(it, Modifier.fillMaxWidth(), line, c.fgMuted, textAlign = TextAlign.Center) }
        Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
            KitSegmented(
                options.mapIndexed { i, option -> i to option.label },
                selected = barIndex,
                onSelect = { picked ->
                    kind = options[picked].kind
                    if (kind == BarKind.Straight) container.scope.launch(start = CoroutineStart.UNDISPATCHED) { container.settings.setDefaultBar(options[picked].weight) }
                },
            )
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { KitLink("Edit plates", onEditPlates, go = true) }
    }
}

/** The calculator's route. Settings opens the sheet over Bars and plates itself, so this only shows the same sheet. */
@Composable
fun PlatesScreen(@Suppress("UNUSED_PARAMETER") scroll: ScrollState, onBack: () -> Unit, onEditPlates: () -> Unit) =
    PlateCalculatorSheet(open = true, onClose = onBack, onEditPlates = onEditPlates)
