package com.qala.app.workout

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.qala.design.FlowNode
import com.qala.design.QalaIcons
import com.qala.design.ScreenHead
import com.qala.design.StageDotState

/**
 * The head of a screen pushed over the wash (S49): a glass Back, the white [kicker] over the title, and the screen's own [actions] at the
 * end. It is [ScreenHead] with a Back; Warm-up, Workout and Rest call it until they take [ScreenHead] themselves.
 */
@Composable
fun WashHead(title: String, kicker: String?, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    ScreenHead(title, modifier, eyebrow = kicker, onBack = onBack, actions = actions)
}

/** The names in `exercises.json`'s `equipmentNames`, which `LiftService` appends to a lift done with other than its usual equipment. */
private val EquipmentNames = setOf("Barbell", "Cable", "Dumbbell", "Smith Machine", "Band", "Kettlebell", "Bodyweight", "Leverage Machine", "Medicine Ball", "EZ Bar", "Trap Bar")

/** The name under a rail node: the lift's, without a trailing ", equipment". Other commas belong to the name. */
internal fun railName(name: String): String =
    if (name.substringAfterLast(", ", "") in EquipmentNames) name.substringBeforeLast(", ") else name

/**
 * The rail of Workout and Rest (S49): the warm-up first (done: the lifting began after it or without it), then one node per
 * exercise, the open one big. [hourglass] puts the hourglass on the open one, for Rest. Node `i` is exercise `i - 1`; node 0 is the warm-up.
 */
fun flowNodes(state: WorkoutState, hourglass: Boolean): List<FlowNode> = buildList {
    // Rest's rail is a display, so there the first node only names the warm-up; on Workout it opens it.
    add(FlowNode(StageDotState.Done, if (hourglass) "Warm-up" else "Warm-up, open it"))
    state.exercises.forEachIndexed { i, ex ->
        val current = i == state.current
        add(
            FlowNode(
                state = when {
                    current -> StageDotState.Now
                    ex.complete -> StageDotState.Done
                    else -> StageDotState.Later
                },
                description = state.partnerOf(i)?.let { "${ex.name}, superset with ${it.name}, ${ex.doneCount} of ${ex.setCount} rounds done" }
                    ?: "${ex.name}, ${ex.doneCount} of ${ex.setCount} sets done",
                text = "${i + 1}",
                icon = if (current && hourglass) QalaIcons.Hourglass else null,
                label = if (current || ex.complete) null else railName(ex.name),
                joinNext = ex.superset != null && state.exercises.getOrNull(i + 1)?.superset == ex.superset,
            ),
        )
    }
}

