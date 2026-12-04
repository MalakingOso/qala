package com.qala.app.run

import com.qala.data.core.RunAutoPauseOptions
import com.qala.data.core.RunCueOptions
import com.qala.data.core.RunOpts
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunWorkoutSpec
import com.qala.data.model.CueEvery
import com.qala.data.model.RunningSettings
import com.qala.data.model.WeightUnit

private const val MileM = 1609.344

/**
 * The recorder's options from Running in Settings: the cue interval in the lifter's unit (miles with pounds, kilometres with
 * kilograms), the splits at the same unit, and auto-pause off by a threshold nothing falls under.
 *
 * When [workout] contains a [RunStepKind.Walk] step (a walk-run session), auto-pause uses walk-safe thresholds so slow
 * recovery walking is never falsely paused (PLAN 16c #3). When [indoor] is true, auto-pause is off and periodic cues
 * fall back to time cues.
 */
fun runOpts(
    running: RunningSettings,
    unit: WeightUnit,
    workout: RunWorkoutSpec? = null,
    indoor: Boolean = false,
): RunOpts {
    val metric = unit == WeightUnit.Kg
    val cues = if (!running.cues) {
        null
    } else if (indoor) {
        RunCueOptions(everySec = 300.0)
    } else {
        when (running.cueEvery) {
            CueEvery.Half -> RunCueOptions(everyDistM = if (metric) 500.0 else MileM / 2)
            CueEvery.One -> RunCueOptions(everyDistM = if (metric) 1000.0 else MileM)
            CueEvery.Time -> RunCueOptions(everySec = 300.0)
        }
    }
    val hasWalk = workout?.steps?.any { it.kind == RunStepKind.Walk } == true
    val autopause = when {
        indoor || !running.autopause -> RunAutoPauseOptions(lowMps = 0.0)
        hasWalk -> RunAutoPauseOptions(lowMps = 0.35, highMps = 0.70)
        else -> null
    }
    return RunOpts(
        autopause = autopause,
        splitM = if (metric) 1000.0 else null,
        workout = workout,
        cues = cues,
    )
}
