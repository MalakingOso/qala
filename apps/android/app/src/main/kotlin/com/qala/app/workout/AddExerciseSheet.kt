package com.qala.app.workout

import com.qala.app.exercise.gearOf
import com.qala.design.GearSlot
import com.qala.design.KitType
import com.qala.app.settings.KitField
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.data.core.CatalogExercise
import com.qala.data.core.ExerciseCatalog
import com.qala.design.ChoiceChip
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaSheet
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Stepper
import com.qala.design.fadeEdges
import kotlinx.coroutines.launch

/** How many matches the list shows at once; the search narrows it. */
private const val MaxShown = 40

/**
 * Add exercise (S56): pick any built-in exercise by name, the equipment (the usual one is already picked), the sets and the reps, and it
 * becomes the last exercise of today's lift. [onAdded] runs once it has been added, for the caller to close its own sheets.
 */
@Composable
fun AddExerciseSheet(open: Boolean, onClose: () -> Unit, onAdded: () -> Unit) {
    val container = LocalAppContainer.current
    val store = container.workout
    var catalog by remember { mutableStateOf<ExerciseCatalog?>(null) }
    LaunchedEffect(open) { if (open && catalog == null) catalog = store.catalog() }
    var query by rememberSaveable { mutableStateOf("") }
    var pickedId by rememberSaveable { mutableStateOf<String?>(null) }
    var equipment by rememberSaveable { mutableStateOf<String?>(null) }
    var sets by rememberSaveable { mutableIntStateOf(3) }
    var reps by rememberSaveable { mutableIntStateOf(10) }

    val all = catalog?.exercises.orEmpty()
    val picked = all.firstOrNull { it.id == pickedId }
    val matches = remember(catalog, query) { all.matching(query).sortedBy { it.name } }

    QalaSheet(
        open = open,
        title = "Add exercise",
        onClose = onClose,
        hint = "It goes at the end of today's lift. The program does not see it, but History and your stats do.",
        footer = {
            PrimaryButton(
                if (picked != null) "Add ${picked.title(equipment)}" else "Add",
                onClick = {
                    val ex = picked ?: return@PrimaryButton
                    val chosen = equipment ?: ex.defaultEquipment
                    container.scope.launch { store.addExercise(ex, chosen, sets, reps) }
                    query = ""
                    pickedId = null
                    equipment = null
                    onAdded()
                },
                large = true,
                enabled = picked != null,
            )
        },
    ) {
        ExercisePicker(catalog, matches, query, { query = it }, pickedId, equipment) { ex, on -> pickedId = ex.id; equipment = on }
        if (picked != null) EquipmentPicker(catalog, picked, equipment) { equipment = it }
        Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stepper("Sets", "$sets", { sets = (sets + it).coerceIn(1, 10) }, "Fewer sets", "More sets", Modifier.weight(1f), canDecrease = sets > 1, canIncrease = sets < 10)
            Stepper("Reps", "$reps", { reps = (reps + it).coerceIn(1, 50) }, "Fewer reps", "More reps", Modifier.weight(1f), canDecrease = reps > 1, canIncrease = reps < 50)
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** The exercises with a title, on any of their equipment, that has every word of [query]. */
internal fun List<CatalogExercise>.matching(query: String): List<CatalogExercise> = filter { it.fits(query, it.found(query)) }

private fun CatalogExercise.fits(query: String, on: String?): Boolean =
    title(on).lowercase().let { t -> query.trim().lowercase().split(' ').all { it in t } }

/** The equipment [query] asks for ("dumbbell bench"): the usual one when its title fits, else the first that does. */
internal fun CatalogExercise.found(query: String): String? =
    if (fits(query, defaultEquipment)) defaultEquipment else equipment.firstOrNull { fits(query, it) } ?: defaultEquipment

/** The search box over a list of [matches] (the first [MaxShown]), the picked one marked: what Add exercise and Swap share. */
@Composable
internal fun ExercisePicker(catalog: ExerciseCatalog?, matches: List<CatalogExercise>, query: String, onQuery: (String) -> Unit, pickedId: String?, equipment: String?, onPick: (CatalogExercise, String?) -> Unit) {
    val c = Qala.colors
    val focus = LocalFocusManager.current
    KitField(query, onQuery, "Search the exercises", "Search exercises") { focus.clearFocus() }
    val scroll = rememberScrollState()
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(max = 200.dp).fadeEdges(scroll).verticalScroll(scroll),
    ) {
        if (catalog == null) QalaText("Loading the exercises.", style = QalaType.hint, color = Qala.colors.fgMuted)
        else if (matches.isEmpty()) QalaText("No exercise matches \"${query.trim()}\".", style = QalaType.hint, color = Qala.colors.fgMuted)
        matches.take(MaxShown).forEach { ex ->
            val on = ex.id == pickedId
            val kind = if (on) equipment else ex.found(query)
            val title = ex.title(kind)
            // `.q-opt`: a ruled row, filled in cream when picked.
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (on) c.fg else Color.Transparent)
                    .drawBehind { drawRect(c.fg.copy(alpha = 0.18f), Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
                    .clickable(role = Role.RadioButton, onClickLabel = "Pick $title") { onPick(ex, kind) }
                    .semantics { selected = on }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QalaText(title, Modifier.weight(1f), KitType.ui(14f, FontWeight.SemiBold), if (on) c.bg else c.fg)
                gearOf(kind)?.let { GearSlot(it, width = 52.dp, height = 30.dp, onDark = Qala.onDark != on) }
            }
        }
    }
}

/** The equipment chips of [picked], when it can be done with more than one; [equipment] is the one on (null reads as its usual). */
@Composable
internal fun EquipmentPicker(catalog: ExerciseCatalog?, picked: CatalogExercise, equipment: String?, onPick: (String) -> Unit) {
    if (picked.equipment.size < 2) return
    QalaText("Equipment", Modifier.padding(top = 12.dp, bottom = 6.dp), QalaType.hint, Qala.colors.fgMuted)
    val names = catalog?.equipmentNames.orEmpty()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        picked.equipment.take(4).forEach { eq ->
            ChoiceChip(names[eq] ?: eq, selected = (equipment ?: picked.defaultEquipment) == eq, onClick = { onPick(eq) }, modifier = Modifier.weight(1f))
        }
    }
}
