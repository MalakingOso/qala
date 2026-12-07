package com.qala.data.program

/**
 * Built-in zero-equipment bodyweight vacation routine: a 3-day alternating Full Body A / B / C split
 * with antagonist supersets (push/pull, quad/posterior, arms-calves/core). Weights are omitted on every
 * line so LS++ emits `weight = null`, hiding weight steppers, plates and barbell warm-up ramps while
 * keeping reps, RPE, supersets, rest timers and muscle-fatigue accounting active.
 */
object VacationProgram {
    const val ID = "program-vacation-bodyweight"
    const val NAME = "Vacation Bodyweight.md"
    const val DAY_COUNT = 3

    val DAY_NAMES: Map<Int, String> = mapOf(
        1 to "Full Body A",
        2 to "Full Body B",
        3 to "Full Body C",
    )

    fun dayName(day: Int): String = DAY_NAMES[day] ?: "Full Body"

    val TEXT: String = """# Week 1
## Full Body A
// Zero-equipment travel session. 3s lowering, 1s stretch pause, 1-2 reps in reserve.
Decline Push Up: Push Up / 3x10-15 / 60s / superset: A / warmup: none
Doorway Towel Row: Inverted Row / 3x10-15 / 60s / superset: A / warmup: none
Bulgarian Split Squat: Lunge, Bodyweight / 3x10-15 / 60s / superset: B / warmup: none
Sliding Leg Curl: Nordic Curl / 3x10-15 / 60s / superset: B / warmup: none
Single Leg Calf Raise, Bodyweight / 3x15-20 / 45s / superset: C / warmup: none
V Up / 3x12-15 / 45s / superset: C / warmup: none

## Full Body B
// Zero-equipment travel session. 3s lowering, 1s stretch pause, 1-2 reps in reserve.
Pike Push Up / 3x8-12 / 60s / superset: A / warmup: none
Underhand Towel Row: Vertical Row / 3x10-15 / 60s / superset: A / warmup: none
Single Leg Deadlift, Bodyweight / 3x10-12 / 60s / superset: B / warmup: none
Reverse Lunge, Bodyweight / 3x12-15 / 60s / superset: B / warmup: none
Bench Dip / 3x12-18 / 45s / superset: C / warmup: none
Bicycle Crunch / 3x15-20 / 45s / superset: C / warmup: none

## Full Body C
// Zero-equipment travel session. 3s lowering, 1s stretch pause, 1-2 reps in reserve.
Pseudo Planche Push Up / 3x8-12 / 60s / superset: A / warmup: none
Wide Towel Row: Wide Row / 3x12-15 / 60s / superset: A / warmup: none
Single Leg Hip Thrust / 3x12-18 / 60s / superset: B / warmup: none
Sissy Squat / 3x10-15 / 60s / superset: B / warmup: none
Diamond Push Up / 3x10-15 / 45s / superset: C / warmup: none
Superman / 3x15-20 / 45s / superset: C / warmup: none
Flat Leg Raise / 3x12-15 / 45s / warmup: none
"""
}
