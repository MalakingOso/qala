package com.qala.app.workout

import com.qala.app.plates.plateChangeLine
import com.qala.app.plates.plateLoadsNote

/** What Rest says about the plates of the next set: what goes on each side, a note when the weight cannot be made, and the change from the set before. */
data class RestPlatesView(val perSide: List<Double>?, val loadsNote: String?, val changeLine: String?)

/** The Rest screen's plate lines for [next], or null when plates are hidden in Settings ([show] false). */
fun restPlatesView(show: Boolean, rest: RestState, next: RestNext): RestPlatesView? {
    if (!show) return null
    val change = when {
        rest.plateInstruction != null -> plateChangeLine(rest.plateInstruction)
        next.sameWeight && rest.perSide != null -> plateChangeLine("no change")
        else -> null
    }
    return RestPlatesView(rest.perSide, plateLoadsNote(next.weight, rest.plateTotal), change)
}
