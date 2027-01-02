package com.qala.app.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.data.core.ExerciseCatalog
import com.qala.data.model.WeightUnit
import com.qala.data.program.PlanSwap
import com.qala.data.program.VacationProgram
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaSheet
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.SecondaryButton
import com.qala.design.Stepper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Swap (S61): replace exercise [index] of today's lift with another. The list starts with the exercises that work the same muscles, the most
 * overlap first, then the rest A to Z; the search reaches all of them. "Today only" swaps at once and leaves the plan alone. "Rest of plan" asks
 * for a weight the lifter can do for 5 on the new lift (the plans write weights as a share of the 1RM, which the swap sets) and then renames the lift in every line of the program. A
 * lift swapped for today still has its planned line, so it is offered the second; an added exercise has none.
 */
@Composable
fun SwapSheet(open: Boolean, index: Int, state: WorkoutState, onClose: () -> Unit, onSwapped: () -> Unit) {
    val container = LocalAppContainer.current
    val store = container.workout
    val c = Qala.colors
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf<ExerciseCatalog?>(null) }
    LaunchedEffect(open) { if (open && catalog == null) catalog = store.catalog() }
    var query by rememberSaveable { mutableStateOf("") }
    var pickedId by rememberSaveable { mutableStateOf<String?>(null) }
    var equipment by rememberSaveable { mutableStateOf<String?>(null) }
    // 0 picks the lift; 1 asks for the weight of a swap in the plan.
    var step by rememberSaveable { mutableIntStateOf(0) }
    var weight by rememberSaveable { mutableDoubleStateOf(0.0) }
    var refusal by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val current = state.exercises.getOrNull(index)
    val all = catalog?.exercises.orEmpty()
    val currentId = current?.exerciseId
    // The sheet is composed with every change of the workout, so the catalog is only sorted again when the lift or the search changes.
    val matches = remember(catalog, query, currentId) {
        val now = all.firstOrNull { it.id == currentId }
        val mine = now?.targetMuscles.orEmpty().toSet()
        val helpers = now?.synergistMuscles.orEmpty().toSet()
        all.matching(query)
            .sortedWith(compareBy({ -it.targetMuscles.count { m -> m in mine } }, { -it.synergistMuscles.count { m -> m in helpers } }, { it.name }))
    }
    val picked = all.firstOrNull { it.id == pickedId }
    val chosen = picked?.let { equipment ?: it.defaultEquipment }
    // The plan's lift in this place: the one shown, or the one it stands in for today.
    val planned = current?.let { it.swappedOut ?: it.takeIf { e -> !e.added } }
    fun isPicked(e: ExerciseState?) = picked != null && e != null && e.exerciseId == picked.id && (e.equipment ?: picked.defaultEquipment) == chosen
    // A lift cannot stand in for one already elsewhere on today's list.
    val taken = picked != null && state.exercises.filterIndexed { i, _ -> i != index }.any { isPicked(it) }
    val ready = picked != null && !taken && current != null && current.doneCount == 0 && !busy

    fun reset() { query = ""; pickedId = null; equipment = null; step = 0; refusal = null }

    fun swapInPlan(w: Double) {
        val ex = picked ?: return
        busy = true
        refusal = null
        // Outlives the screen, as "Today only" does; the store is used from the main thread.
        container.scope.launch(Dispatchers.Main) {
            val result = try {
                store.swapInPlan(index, ex, chosen, w)
            } catch (e: Exception) {
                PlanSwap.Refused("The plan could not be changed.")
            }
            busy = false
            when (result) {
                PlanSwap.Swapped -> { reset(); onSwapped() }
                is PlanSwap.Refused -> { refusal = result.reason; step = 0 }
            }
        }
    }

    QalaSheet(
        open = open,
        title = "Swap",
        onClose = { if (!busy) { reset(); onClose() } },
        hint = if (step == 0) "Same sets and reps, for today or for good." else "The plan's weights start from it.",
        footer = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Beside the buttons: under the whole exercise list it was never seen.
                refusal?.let { QalaText(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, QalaType.hint, Qala.colors.fg) }
                if (step == 0) {
                    PrimaryButton(
                        "Today only",
                        onClick = {
                            val ex = picked ?: return@PrimaryButton
                            container.scope.launch { store.swapToday(index, ex, chosen) }   // outlives the screen, as Add exercise does
                            reset()
                            onSwapped()
                        },
                        large = true,
                        enabled = ready && !isPicked(current),
                    )
                    if (planned != null && state.programId != VacationProgram.ID) {
                        SecondaryButton(
                            "Rest of plan",
                            onClick = {
                                val ex = picked ?: return@SecondaryButton
                                refusal = null
                                scope.launch {
                                    weight = store.fiveRepStart(ex, chosen)
                                    step = 1
                                }
                            },
                            enabled = ready && !isPicked(planned),
                        )
                    }
                } else {
                    PrimaryButton("Swap in the plan", onClick = { swapInPlan(weight) }, large = true, enabled = !busy)
                    SecondaryButton("Back", onClick = { step = 0 }, enabled = !busy)
                }
            }
        },
    ) {
        if (step == 0) {
            ExercisePicker(catalog, matches, query, { query = it; refusal = null }, pickedId, equipment) { ex, on -> pickedId = ex.id; equipment = on; refusal = null }
            if (picked != null) EquipmentPicker(catalog, picked, equipment) { equipment = it; refusal = null }
            if (taken) QalaText("That lift is already in today's workout.", Modifier.padding(top = 8.dp), QalaType.hint, Qala.colors.fgMuted)
        } else {
            val unit = current?.unit ?: WeightUnit.Lb
            Stepper(
                "A weight you can lift for 5",
                formatWeight(weight),
                { weight = (weight + it * weightStep(unit)).coerceAtLeast(0.0) },
                "Less weight",
                "More weight",
                Modifier.fillMaxWidth(),
                unit = unitLabel(unit),
                canDecrease = weight > 0,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    // Back goes one step. Composed after the sheet's own handler, so it is asked first.
    if (open && step == 1) BackHandler(enabled = !busy) { step = 0 }
}
