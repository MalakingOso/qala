package com.qala.app.workout

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.qala.design.FlowNode
import com.qala.design.QalaIcons
import com.qala.design.StageDotState

private val LeadingEquipment = Regex("^(?:Barbell|Dumbbell|Smith Machine|Machine) ")

/** The name under a rail node, three narrow lines: a title too long for them loses its equipment, which the lift's own page shows. */
internal fun railName(title: String): String = if (title.length > 22) title.replace(LeadingEquipment, "") else title

/**
 * The rail of Workout and Rest (S49): the warm-up first (done: the lifting began after it or without it), then one node per
 * exercise, the open one big. [hourglass] puts the hourglass on the open one, for Rest. Node `i` is exercise `i - 1`; node 0 is the warm-up.
 */
fun flowNodes(state: WorkoutState, hourglass: Boolean): List<FlowNode> = buildList {
    add(FlowNode(StageDotState.Done, "Warm-up, open it", filled = true))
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
                label = if ((current || ex.complete) && ex.superset == null) null else railName(ex.name),          // a superset names both its lifts
                joinNext = ex.superset != null && state.exercises.getOrNull(i + 1)?.superset == ex.superset,
                filled = ex.complete,
            ),
        )
    }
}

