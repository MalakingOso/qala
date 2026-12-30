package com.qala.data.engine

import com.qala.data.IsoTime
import com.qala.data.core.PaceSourceDto
import com.qala.data.core.QalaCore
import com.qala.data.core.RunPlanLogEntry
import com.qala.data.core.RunPlanStatus
import com.qala.data.core.evaluateRunPlan
import com.qala.data.model.DaySkip
import com.qala.data.model.RunPlan
import com.qala.data.model.toRunPlanDay

/** Where the active structured run plan stands on [today], seen from the week [weekOffset] weeks on; null when none is active. */
internal fun EngineInput.runPlanStatus(skips: List<DaySkip>, today: String, weekOffset: Int): RunPlanStatus? {
    val active = activeRunPlan ?: return null
    val log = runs.map { r ->
        RunPlanLogEntry(
            id = r.id,
            date = IsoTime.localDateKey(r.startedAtMs, r.offsetMin),
            distanceM = r.distanceM,
            movingSec = r.movingSec ?: r.elapsedSec,
            stub = r.stub,
        )
    }
    return QalaCore.evaluateRunPlan(active, log, skips, availability, runPlanOutcomes, today, weekOffset)
}

/** The run days in force: the active plan's for the week [status] looks at, labelled [planWeek] and [weekNote], else the plain weekly run plan. */
internal fun EngineInput.effectiveRunPlan(status: RunPlanStatus?, planWeek: Int?, weekNote: String?): RunPlan {
    if (activeRunPlan == null || status == null) return runPlan
    val caveat = when (val source = activeRunPlan.paceSource) {
        is PaceSourceDto.RecentRace -> source.caveat
        is PaceSourceDto.ComfortablePace -> source.caveat
        else -> null
    }
    return RunPlan(status.resolvedDays.map { it.toRunPlanDay(planWeek, status.totalWeeks, weekNote, caveat) })
}
