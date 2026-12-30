package com.qala.app.settings

import androidx.compose.foundation.layout.Spacer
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
import com.qala.design.Group
import com.qala.design.GroupRow
import com.qala.design.LinkButton
import com.qala.design.Qala
import com.qala.design.QalaSwitch
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.RowStepper
import com.qala.design.ToggleRow

/* The pages under Gym & gear: units, bars, plates and equipment. */

@Composable
internal fun UnitsSection(unit: WeightUnit, onUnit: (WeightUnit) -> Unit) {
    val c = Qala.colors
    Group("Units") {
        PickerRow("Weight", UnitLabels, selected = UnitChoices.indexOf(unit), width = 132.dp, groupLabel = "Weight unit") { i ->
            val picked = UnitChoices[i]
            if (picked != unit) onUnit(picked)
        }
        GroupRow(last = true) {
            QalaText("Distance and pace", Modifier.weight(1f), QalaType.body)
            QalaText(distanceAndPace(unit), style = QalaType.hint, color = c.fgMuted)
        }
    }
}

@Composable
internal fun BarsSection(gym: GymSettings, unit: WeightUnit, edit: EditGym, onPlates: () -> Unit) {
    val c = Qala.colors
    val plates = gym.plates
    Group(
        "Bars and plates",
        action = {
            LinkButton("Calculator", onClick = onPlates, Modifier.semantics { contentDescription = "Open plate calculator" })
        },
    ) {
        PickerRow("Default bar", DefaultBarLabels, selected = defaultBarIndex(plates.defaultBar), width = 150.dp, groupLabel = "Default bar") { i ->
            val bar = PlateSettings.DefaultBarChoices[i]
            edit(gym.copy(plates = plates.copy(defaultBar = bar))) { setDefaultBar(bar) }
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

/** The plate faces in Settings rows are a little smaller than the calculator's, so a stepper fits beside the 55s. */
private const val PlateChipDp = 32f

@Composable
internal fun PlatesSection(gym: GymSettings, edit: EditGym) {
    val c = Qala.colors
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

@Composable
internal fun EquipmentSection(gym: GymSettings, edit: EditGym) {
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
