package com.qala.app.workout

import com.qala.app.formatWeight
import com.qala.app.unitName
import com.qala.data.model.WeightUnit

/**
 * What the ongoing workout notification says (S45). While a rest runs it counts down to [countDownToMs] and names the set it
 * is resting for; otherwise it counts up from [countUpFromMs], the start of the lifting (of the warm-up before it), with the set the
 * logger is on. A rest left running past its end counts as no rest: the notification is back to counting up.
 */
data class WorkoutNotice(val title: String, val text: String, val countDownToMs: Long?, val countUpFromMs: Long)

fun WorkoutState.notice(nowMs: Long): WorkoutNotice {
    val r = rest
    val from = if (liftStarted) startedAtMs else warmupStartedAtMs ?: startedAtMs
    if (r != null && nowMs < r.endsAtMs) {
        val next = restNext()
        val text = next?.let { "Next: ${setLine(it.exerciseName, it.setNumber, it.weight, it.unit)}" } ?: "That was the last set"
        return WorkoutNotice("Rest", text, r.endsAtMs, from)
    }
    val ex = exercise
    val set = selectedSet
    return WorkoutNotice(if (liftStarted) "Workout" else "Warm-up", setLine(ex.name, ex.selected + 1, set?.weight, ex.unit), null, from)
}

/** "Squat set 3 @ 225 lb": a set as the notification names it. */
private fun setLine(name: String, number: Int, weight: Double?, unit: WeightUnit): String =
    "$name set $number" + (weight?.let { " @ ${formatWeight(it)} ${unitName(unit)}" } ?: "")
