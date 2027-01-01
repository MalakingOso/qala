package com.qala.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.plates.PlateFace
import com.qala.app.plates.pairsText
import com.qala.data.model.GymSettings
import com.qala.data.model.PlateSettings
import com.qala.data.model.WeightUnit
import com.qala.design.GearSlot
import com.qala.design.KitBox
import com.qala.design.KitLink
import com.qala.design.KitMiniStepper
import com.qala.design.KitRow
import com.qala.design.QalaSwitch

/* The pages under Gym & gear: units, bars, plates and equipment. */

@Composable
internal fun UnitsSection(unit: WeightUnit, onUnit: (WeightUnit) -> Unit) {
    KitBox("Units") {
        SegRow("Weight", UnitLabels, UnitChoices.indexOf(unit), "Weight unit") { i ->
            val picked = UnitChoices[i]
            if (picked != unit) onUnit(picked)
        }
        KitRow("Distance and pace", last = true, trailing = { Em(distanceAndPace(unit)) })
    }
}

@Composable
internal fun BarsSection(gym: GymSettings, unit: WeightUnit, edit: EditGym, onCalculator: () -> Unit) {
    val plates = gym.plates
    KitBox(
        "Bars and plates",
        trailing = { KitLink("Calculator", onCalculator, Modifier.semantics { contentDescription = "Open plate calculator" }, go = true) },
    ) {
        SegRow("Default bar", DefaultBarLabels, defaultBarIndex(plates.defaultBar), "Default bar") { i ->
            val bar = PlateSettings.DefaultBarChoices[i]
            edit(gym.copy(plates = plates.copy(defaultBar = bar))) { setDefaultBar(bar) }
        }
        BarRow("EZ bar", BarStep.Ez, plates.ezBar) { w -> edit(gym.copy(plates = plates.copy(ezBar = w))) { setEzBar(w) } }
        BarRow("Trap bar", BarStep.Trap, plates.trapBar) { w -> edit(gym.copy(plates = plates.copy(trapBar = w))) { setTrapBar(w) } }
        val kgNote = kilogramPlatesNote(unit)
        KitRow("Collars", last = kgNote == null, trailing = { Em(barText(0.0)) })
        if (kgNote != null) Meta(kgNote)
    }
}

/** A bar whose weight is stepped: [name] beside its [weight] between a minus and a plus. */
@Composable
private fun BarRow(name: String, step: BarStep, weight: Double, onWeight: (Double) -> Unit) = KitRow(name, trailing = {
    KitMiniStepper(
        barText(weight),
        onLess = { onWeight(step.from(weight, -1)) },
        onMore = { onWeight(step.from(weight, 1)) },
        lessLabel = "Lighter $name",
        moreLabel = "Heavier $name",
        canLess = step.can(weight, -1),
        canMore = step.can(weight, 1),
    )
})

/** The plate faces of the mock's rows. */
private const val PlateChipDp = 34f

@Composable
internal fun PlatesSection(gym: GymSettings, edit: EditGym) {
    val plates = gym.plates
    fun put(next: PlateSettings) = edit(gym.copy(plates = next)) { setPlates(next.plates) }
    KitBox("Your plates") {
        val on55 = plates.uses55
        val rows = plateRows(plates)
        KitRow(
            "55 lb",
            leading = { PlateFace(PlateSettings.OptionalPlate, plates.plates, height = PlateChipDp) },
            last = rows.isEmpty(),
            trailing = {
                if (on55) {
                    KitMiniStepper(
                        text55(plates),
                        onLess = { put(plates.stepped55(-1)) },
                        onMore = { put(plates.stepped55(1)) },
                        lessLabel = "One fewer pair of 55 lb plates",
                        moreLabel = "One more pair of 55 lb plates",
                        canLess = canStep55(plates, -1),
                        canMore = canStep55(plates, 1),
                    )
                } else {
                    Em(text55(plates))
                }
                QalaSwitch(on = on55, onToggle = { on -> put(plates.with55(if (on) 1.0 else null)) }, label = "Use 55 lb plates")
            },
        )
        rows.forEachIndexed { i, row ->
            KitRow(
                row.label,
                leading = { PlateFace(row.weight, plates.plates, height = PlateChipDp) },
                last = i == rows.lastIndex,
                trailing = {
                    KitMiniStepper(
                        pairsText(row.pairs),
                        onLess = { put(plates.stepped(row.weight, -1)) },
                        onMore = { put(plates.stepped(row.weight, 1)) },
                        lessLabel = "One fewer pair of ${row.label} plates",
                        moreLabel = "One more pair of ${row.label} plates",
                        canLess = row.canLess,
                        canMore = row.canMore,
                    )
                },
            )
        }
    }
}

@Composable
internal fun EquipmentSection(gym: GymSettings, edit: EditGym) {
    KitBox("Equipment you own") {
        EquipmentRows.forEachIndexed { i, row ->
            SwitchRow(
                row.label,
                gym.equipment.owns(row.item),
                { owned -> edit(gym.copy(equipment = gym.equipment.with(row.item, owned))) { setOwned(row.item, owned) } },
                last = i == EquipmentRows.lastIndex,
                leading = { GearSlot(row.gear, width = 58.dp, height = 46.dp) },
            )
        }
    }
}
