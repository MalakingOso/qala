package com.qala.data.program

import com.qala.data.seed.GzclpProgram
import java.util.Locale
import java.util.UUID

/**
 * A lift the picker asks a starting weight for: the heaviest weight the lifter can do for [reps] clean reps. LS++ keeps
 * one 1RM per lift in `exerciseData` and the program text holds percentages of it, so the entered weight becomes
 * `weight / share`, where [share] is the part of the 1RM that set sits at in the text. That way week 1 lands on the
 * weight that was entered.
 */
data class StartingLift(
    /** The `exerciseData` key (`squat_barbell`). A wrong key falls back silently to the catalog's starting weight. */
    val key: String,
    val name: String,
    val reps: Int,
    val share: Double,
) {
    /** [name] with its equipment in front. */
    val title: String get() = exerciseTitle(null, name, key.substringBefore('_'), key.substringAfter('_'))
}

/** A plan the picker offers. Adding another is one text and its list of [startingLifts]. */
data class BuiltinPlan(
    /** The program row's id. Picking the plan again rewrites that row. */
    val id: String,
    /** What the picker calls it. */
    val name: String,
    /** The program's own name (the evaluator's, and what Plan's eyebrow shows). */
    val programName: String,
    val daysPerWeek: Int,
    /** 0 is Monday. Set when the lifter's training days do not match [daysPerWeek]. */
    val defaultWeekdays: List<Int>,
    val audience: String,
    val blurb: String,
    val startingLifts: List<StartingLift>,
    val text: String,
    /**
     * True when the plan keeps its stages and weights in its own text rather than in the 1RMs. Picking it again then puts it
     * back at the start, so the picker says so.
     */
    val stateInText: Boolean = false,
    /** True when a row of the starting-weights step may stay empty: that lift then starts at the engine's default for it. */
    val startsOptional: Boolean = false,
)

/** The plans the app ships. */
object Builtins {
    /**
     * The share of 1RM a set of 5 sits at in the text. `rpeMultiplier(5, 10)` of the LS++ RPE table is 0.86526; this is
     * that rounded up to three places. LS++ rounds a prescribed weight down to the plates, so a weight the finish-day
     * script set exactly (the script divides by the exact table value) must land a hair above, never a hair below.
     */
    const val FiveRepShare = 0.866

    /** The same for a set of 3: `rpeMultiplier(3, 10)` is 0.92142. */
    const val ThreeRepShare = 0.922

    private val squat = StartingLift("squat_barbell", "Squat", 5, FiveRepShare)
    private val bench = StartingLift("benchPress_barbell", "Bench Press", 5, FiveRepShare)
    private val press = StartingLift("overheadPress_barbell", "Overhead Press", 5, FiveRepShare)
    private val deadlift = StartingLift("deadlift_barbell", "Deadlift", 5, FiveRepShare)
    private val row = StartingLift("bentOverRow_barbell", "Bent Over Row", 5, FiveRepShare)
    private val clean = StartingLift("powerClean_barbell", "Power Clean", 3, ThreeRepShare)

    /**
     * The id the debug seed gave its GZCLP row before there was a catalog, a name-based UUID. It stays that exact value:
     * installs that already hold the row show it as the current plan, and picking GZCLP rewrites it in place.
     */
    val Gzclp = BuiltinPlan(
        id = UUID.nameUUIDFromBytes("qala-seed:program:gzclp".toByteArray()).toString(),
        name = "GZCLP",
        programName = GzclpProgram.NAME,
        daysPerWeek = 4,
        defaultWeekdays = listOf(0, 2, 4, 5),
        audience = "Beginners and early intermediates",
        blurb = "Four days a week of squat, bench, press and deadlift in three tiers. Sets and reps change when you stall.",
        startingLifts = listOf(squat, bench, press, deadlift),
        text = GzclpProgram.TEXT,
        stateInText = true,
    )

    val TexasMethod = BuiltinPlan(
        id = "program-texas-method",
        name = "Texas Method",
        programName = "Texas Method.md",
        daysPerWeek = 3,
        defaultWeekdays = listOf(0, 2, 4),
        audience = "Lifters coming off a novice program",
        blurb = "Volume on Monday, a light day on Wednesday, a new 5-rep max on Friday. Bench and press take turns week by week.",
        startingLifts = listOf(squat, bench, press, deadlift, clean),
        text = texasMethodText(),
    )

    val GreyskullLp = BuiltinPlan(
        id = "program-greyskull-lp",
        name = "Phrak's Greyskull LP",
        programName = "Phrak's Greyskull LP.md",
        daysPerWeek = 3,
        defaultWeekdays = listOf(0, 2, 4),
        audience = "Beginners",
        blurb = "Three full-body days alternating A and B with AMRAP final sets. Hit 10+ reps for a double jump, or deload 10% on a miss.",
        startingLifts = listOf(squat, bench, press, deadlift, row),
        text = greyskullLpText(),
    )

    val Madcow5x5 = BuiltinPlan(
        id = "program-madcow-5x5",
        name = "Madcow 5x5",
        programName = "Madcow 5x5.md",
        daysPerWeek = 3,
        defaultWeekdays = listOf(0, 2, 4),
        audience = "Intermediates",
        blurb = "Bill Starr's weekly ramping 5x5. Heavy top set of 5 on Monday, light squats with press and deadlift Wednesday, a PR triple and back-off 8 Friday.",
        startingLifts = listOf(squat, bench, row, press, deadlift),
        text = madcow5x5Text(),
    )

    val FiveThreeOneBbb = BuiltinPlan(
        id = "program-531-bbb",
        name = "5/3/1 Boring But Big",
        programName = "5/3/1 Boring But Big.md",
        daysPerWeek = 4,
        defaultWeekdays = listOf(0, 1, 3, 4),
        audience = "Intermediates and beyond",
        blurb = "Jim Wendler's four-week wave (5s, 3s, 5/3/1 and deload) off a 90% training max, paired with 5x10 supplemental work. Training max rises every cycle.",
        startingLifts = listOf(squat, bench, press, deadlift),
        text = fiveThreeOneBbbText(),
    )

    val Phul = BuiltinPlan(
        id = "program-phul",
        name = "PHUL",
        programName = "PHUL.md",
        daysPerWeek = 4,
        defaultWeekdays = listOf(0, 1, 3, 4),
        audience = "Intermediates",
        blurb = "Brandon Campbell's Power Hypertrophy Upper Lower split. Heavy compounds on days 1 and 2, higher-rep hypertrophy and isolation work on days 3 and 4.",
        startingLifts = listOf(squat, bench, deadlift, press, row),
        text = phulText(),
        stateInText = true,
    )

    val Nsuns5Day = BuiltinPlan(
        id = "program-nsuns-5day",
        name = "nSuns 5/3/1 LP",
        programName = "nSuns 5/3/1 LP.md",
        daysPerWeek = 5,
        defaultWeekdays = listOf(0, 1, 2, 3, 4),
        audience = "Intermediates who want barbell volume",
        blurb = "Five days of high-volume linear progression off a 90% training max. Nine sets on the main lift with a 1+ AMRAP setting next week's jump, plus an eight-set variation.",
        startingLifts = listOf(squat, bench, press, deadlift),
        text = nsuns5DayText(),
    )

    val RedditPpl = BuiltinPlan(
        id = "program-reddit-ppl",
        name = "Reddit PPL",
        programName = "Reddit PPL.md",
        daysPerWeek = 6,
        defaultWeekdays = listOf(0, 1, 2, 3, 4, 5),
        audience = "Beginners and intermediates",
        blurb = "Metallicadpa's six-day Push, Pull, Legs split. Linear AMRAP progression on the big barbell lifts paired with double-progression hypertrophy accessories.",
        startingLifts = listOf(squat, bench, press, deadlift, row),
        text = redditPplText(),
        stateInText = true,
    )

    /**
     * Berkley's own six-day pull, push and legs split with two short sessions a day (S70). A day heading ending in AM and the next ending in PM
     * are one training day ([afternoonDays]). Five weeks of double progression, then a deload: the same weights, half the sets, and nothing
     * moves. The starting weight of an exercise is the weight for the bottom of its range, entered as it is: its 1RM slot holds that number and
     * the text asks for 100% of it ([ownWeight]).
     */
    val ExcitingLift = BuiltinPlan(
        id = "program-berkleys-exciting-lift",
        name = "Berkley's Exciting Lift",
        programName = "Berkley's Exciting Lift.md",
        daysPerWeek = 6,
        defaultWeekdays = listOf(0, 1, 2, 3, 4, 5),
        audience = "Intermediates with time to train twice a day",
        blurb = "Pull, push and legs twice a week, each day a heavy morning session and a shorter afternoon one. Hit the top of every rep range to add weight. Every sixth week is a deload.",
        startingLifts = excitingLiftStarts(),
        text = excitingLiftText(),
        stateInText = true,
        startsOptional = true,
    )

    val all: List<BuiltinPlan> = listOf(
        Gzclp,
        TexasMethod,
        GreyskullLp,
        Madcow5x5,
        FiveThreeOneBbb,
        Phul,
        Nsuns5Day,
        RedditPpl,
        ExcitingLift,
    )

    fun byId(id: String?): BuiltinPlan? = all.firstOrNull { it.id == id }

    private fun pctOf1Rm(share: Double) = String.format(Locale.ROOT, "%.2f%%", share * 100)

    /** [of5Rm] of the lifter's 5RM, as a percentage of their 1RM. */
    private fun pct(of5Rm: Double) = pctOf1Rm(of5Rm * FiveRepShare)

    /** [ofTm] of a 90% training max, as a percentage of the lifter's 1RM. */
    private fun tmPct(ofTm: Double) = pctOf1Rm(ofTm * 0.90)

    /**
     * Rippetoe's Texas Method (startingstrength.com/article/the_texas_method), written for this app. Two weeks of three
     * days, so the rotation is six days: bench is the heavy upper lift in week A and press in week B. Every load is a
     * fixed share of one 1RM per lift, so Monday, Wednesday and Friday move together. Friday's set of 5 is the 5RM: when
     * it is made, the lift's 5RM becomes the previous 5RM plus the increment (or the weight lifted plus the increment, when
     * that is more). It adds to the previous 5RM and not to the weight on the bar, because the app logs the weight the
     * plates can load, which is below the program's whenever the increment is smaller than a plate step. Deadlift moves up on
     * its Monday set and the power clean when all five sets of 3 are made. A missed set repeats the weight.
     */
    private fun texasMethodText(): String {
        // LS++ shares a lift's progress script across every day it appears on, so each script says which day it runs after.
        fun raise(increment: String, reps: Int, dayInWeek: Int) = """progress: custom(increment: $increment) {~
  if (dayInWeek == $dayInWeek && completedReps >= reps) {
    rm1 = (max(rm1 * rpeMultiplier($reps, 10), completedWeights[ns]) + state.increment) / rpeMultiplier($reps, 10)
  }
~}"""

        fun week(name: String, heavy: String, light: String, lightShare: Double) = """# $name
## Volume Day
// 5x5 at 90% of your 5RM, with 5 minutes between sets.
Squat / 5x5 / ${pct(0.90)} / 300s
$heavy / 5x5 / ${pct(0.90)} / 300s
// One heavy set of 5 after the squats.
Deadlift / 1x5 / ${pct(1.0)} / 300s / ${raise("5lb", 5, 1)}

## Recovery Day
// Light day: 80% of Monday's squat weight.
Squat / 2x5 / ${pct(0.72)} / 180s
$light / 3x5 / ${pct(lightShare)} / 180s
Chin Up / 3x5+ / 0lb / 300s / warmup: none
// Optional. Skip it if you are short on time.
Back Extension, Bodyweight / 5x10 / 0lb / 180s / warmup: none

## Intensity Day
// Work up to one set of 5 at the new 5RM. Make it and the weight goes up next week.
Squat / 1x5 / ${pct(1.0)} / 300s / ${raise("5lb", 5, 3)}
$heavy / 1x5 / ${pct(1.0)} / 300s / ${raise("2.5lb", 5, 3)}
Power Clean / 5x3 / ${pctOf1Rm(ThreeRepShare)} / 300s / ${raise("2.5lb", 3, 3)}
"""

        return week("Week 1", "Bench Press", "Overhead Press", 0.85) + "\n\n" +
            week("Week 2", "Overhead Press", "Bench Press", 0.80)
    }

    /**
     * Phrak's Greyskull LP (thefitness.wiki/routines/r-fitness-basic-beginner-routine and Phrak's GSLP variant). Two
     * weeks of three full-body days (A-B-A, B-A-B): squat stays on days 1 and 3, deadlift on day 2, while press/chins
     * and bench/row alternate. Every barbell lift ends with an AMRAP set: hitting 5+ adds the increment (2.5 lb upper,
     * 5 lb lower), hitting 10+ doubles the jump, and missing reps deloads that lift by 10%.
     */
    private fun greyskullLpText(): String {
        fun gslpProgress(increment: String, factor: Double) = """progress: custom(increment: $increment) {~
  if (completedReps >= reps) {
    if (completedReps[ns] >= 10) {
      rm1 = (max(rm1 * ($factor * rpeMultiplier(5, 10)), completedWeights[ns]) + state.increment * 2) / ($factor * rpeMultiplier(5, 10))
    } else {
      rm1 = (max(rm1 * ($factor * rpeMultiplier(5, 10)), completedWeights[ns]) + state.increment) / ($factor * rpeMultiplier(5, 10))
    }
  } else {
    rm1 = rm1 * 0.9
  }
~}"""

        return """# Week 1
## Workout A
// Last set is AMRAP. Hit 10+ reps to double the next jump.
Overhead Press / 2x5, 1x5+ / ${pct(0.85)} / 180s / ${gslpProgress("2.5lb", 0.85)}
Chin Up / 2x5, 1x5+ / 0lb / 180s / warmup: none
Squat / 2x5, 1x5+ / ${pct(0.85)} / 180s / ${gslpProgress("5lb", 0.85)}

## Workout B
Bench Press / 2x5, 1x5+ / ${pct(0.85)} / 180s / ${gslpProgress("2.5lb", 0.85)}
Bent Over Row / 2x5, 1x5+ / ${pct(0.85)} / 180s / ${gslpProgress("2.5lb", 0.85)}
// One heavy AMRAP set of 5.
Deadlift / 1x5+ / ${pct(0.90)} / 240s / ${gslpProgress("5lb", 0.90)}

## Workout A
Overhead Press / 2x5, 1x5+ / ${pct(0.85)} / 180s
Chin Up / 2x5, 1x5+ / 0lb / 180s / warmup: none
Squat / 2x5, 1x5+ / ${pct(0.85)} / 180s

# Week 2
## Workout B
Bench Press / 2x5, 1x5+ / ${pct(0.85)} / 180s
Bent Over Row / 2x5, 1x5+ / ${pct(0.85)} / 180s
Squat / 2x5, 1x5+ / ${pct(0.85)} / 180s

## Workout A
Overhead Press / 2x5, 1x5+ / ${pct(0.85)} / 180s
Chin Up / 2x5, 1x5+ / 0lb / 180s / warmup: none
Deadlift / 1x5+ / ${pct(0.90)} / 240s

## Workout B
Bench Press / 2x5, 1x5+ / ${pct(0.85)} / 180s
Bent Over Row / 2x5, 1x5+ / ${pct(0.85)} / 180s
Squat / 2x5, 1x5+ / ${pct(0.85)} / 180s
"""
    }

    /**
     * Bill Starr / Madcow 5x5 intermediate linear progression: one repeating week of Heavy, Light and Medium days with
     * ramping sets up to a single heavy top set. Making Friday's 102.5% triple raises that lift's 5RM by 2.5% so the
     * triple becomes next Monday's top set of 5; Wednesday's press and deadlift move up 2.5% when their top set of 5
     * is made.
     */
    private fun madcow5x5Text(): String {
        val ramp5 = "1x5 ${pct(0.50)}, 1x5 ${pct(0.625)}, 1x5 ${pct(0.75)}, 1x5 ${pct(0.875)}, 1x5 ${pct(1.0)}"
        val ramp4 = "1x5 ${pct(0.625)}, 1x5 ${pct(0.75)}, 1x5 ${pct(0.875)}, 1x5 ${pct(1.0)}"
        val fridayRamp = "1x5 ${pct(0.50)}, 1x5 ${pct(0.625)}, 1x5 ${pct(0.75)}, 1x5 ${pct(0.875)}, 1x3 ${pct(1.025)}, 1x8 ${pct(0.75)}"

        fun wednesdayRaise() = """progress: custom() {~
  if (dayInWeek == 2) {
    if (completedReps[4] >= 5) {
      rm1 = rm1 * 1.025
    }
  }
~}"""

        fun fridayRaise() = """progress: custom() {~
  if (dayInWeek == 3) {
    if (completedReps[5] >= 3) {
      rm1 = rm1 * 1.025
    }
  }
~}"""

        fun armRaise() = """progress: custom(increment: 2.5lb) {~
  if (completedReps >= reps) {
    rm1 = (max(rm1 * 0.70, completedWeights[ns]) + state.increment) / 0.70
  }
~}"""

        return """# Week 1
## Heavy Day
// Ramp across 5 sets to your current 5RM.
Squat / $ramp5 / 180s / warmup: none
Bench Press / $ramp5 / 180s / warmup: none
Bent Over Row / $ramp5 / 180s / warmup: none
Back Extension, Bodyweight / 2x10 / 0lb / 90s / warmup: none
Sit Up / 4x15 / 0lb / 60s / warmup: none

## Light Day
// Light squats capped at 75% of Monday's top set.
Squat / 1x5 ${pct(0.50)}, 1x5 ${pct(0.625)}, 2x5 ${pct(0.75)} / 180s / warmup: none
Overhead Press / $ramp4 / 180s / warmup: none / ${wednesdayRaise()}
Deadlift / $ramp4 / 240s / warmup: none / ${wednesdayRaise()}
Sit Up / 3x15 / 0lb / 60s / warmup: none

## Medium Day
// Make the heavy triple (set 5) and it becomes next Monday's top set of 5.
Squat / $fridayRamp / 180s / warmup: none / ${fridayRaise()}
Bench Press / $fridayRamp / 180s / warmup: none / ${fridayRaise()}
Bent Over Row / $fridayRamp / 180s / warmup: none / ${fridayRaise()}
Triceps Dip / 3x8 / 0lb / 120s / warmup: none
Bicep Curl, Barbell / 3x8 / 70% / 90s / warmup: none / ${armRaise()}
Skullcrusher / 3x8 / 70% / 90s / warmup: none / ${armRaise()}
"""
    }

    /**
     * Jim Wendler's 5/3/1 Boring But Big (jimwendler.com/blogs/jimwendler-com/101077382-boring-but-big). Four-week
     * wave (5s, 3s, 5/3/1, deload) computed from a 90% training max, paired with 5x10 supplemental work at 50% TM and
     * one assistance movement per day. Completing Week 4 raises the training max by 5 lb on press and bench and 10 lb
     * on squat and deadlift.
     */
    private fun fiveThreeOneBbbText(): String {
        fun cycleRaise(increment: String) = """progress: custom(increment: $increment) {~
  if (week == 4 && completedReps >= reps) {
    rm1 = rm1 + state.increment / 0.9
  }
~}"""

        fun assistRaise() = """progress: custom(increment: 5lb) {~
  if (week < 4 && completedReps >= reps) {
    rm1 = (max(rm1 * 0.65, completedWeights[ns]) + state.increment) / 0.65
  }
~}"""

        fun week(
            num: Int,
            sets: String,
            bbbSets: String,
            chinSets: String,
            legRaiseSets: String,
            assistSets: String,
            withProgress: Boolean,
        ): String {
            val pressProg = if (withProgress) " / ${cycleRaise("5lb")}" else ""
            val deadliftProg = if (withProgress) " / ${cycleRaise("10lb")}" else ""
            val benchProg = if (withProgress) " / ${cycleRaise("5lb")}" else ""
            val squatProg = if (withProgress) " / ${cycleRaise("10lb")}" else ""
            val rowProg = if (withProgress) " / ${assistRaise()}" else ""
            val curlProg = if (withProgress) " / ${assistRaise()}" else ""
            val bbbWeight = tmPct(0.50)

            return """# Week $num
## Overhead Press
Overhead Press / $sets / 180s$pressProg
// Boring But Big: 50% of training max.
bbb: Overhead Press / $bbbSets $bbbWeight / 90s / warmup: none
Chin Up / $chinSets / 0lb / 120s / warmup: none

## Deadlift
Deadlift / $sets / 240s$deadliftProg
// Boring But Big: 50% of training max.
bbb: Deadlift / $bbbSets $bbbWeight / 120s / warmup: none
Hanging Leg Raise / $legRaiseSets / 0lb / 90s / warmup: none

## Bench Press
Bench Press / $sets / 180s$benchProg
// Boring But Big: 50% of training max.
bbb: Bench Press / $bbbSets $bbbWeight / 90s / warmup: none
Bent Over One Arm Row / $assistSets / 65% / 90s / warmup: none$rowProg

## Squat
Squat / $sets / 240s$squatProg
// Boring But Big: 50% of training max.
bbb: Squat / $bbbSets $bbbWeight / 120s / warmup: none
Leg Curl / $assistSets / 65% / 90s / warmup: none$curlProg"""
        }

        val w1 = week(1, "1x5 ${tmPct(0.65)}, 1x5 ${tmPct(0.75)}, 1x5+ ${tmPct(0.85)}", "5x10", "5x10", "5x15", "5x10", withProgress = true)
        val w2 = week(2, "1x3 ${tmPct(0.70)}, 1x3 ${tmPct(0.80)}, 1x3+ ${tmPct(0.90)}", "5x10", "5x10", "5x15", "5x10", withProgress = false)
        val w3 = week(3, "1x5 ${tmPct(0.75)}, 1x3 ${tmPct(0.85)}, 1x1+ ${tmPct(0.95)}", "5x10", "5x10", "5x15", "5x10", withProgress = false)
        val w4 = week(4, "1x5 ${tmPct(0.40)}, 1x5 ${tmPct(0.50)}, 1x5 ${tmPct(0.60)}", "3x10", "3x10", "3x15", "3x10", withProgress = false)
        return listOf(w1, w2, w3, w4).joinToString("\n\n") + "\n"
    }

    /**
     * Brandon Campbell's PHUL (Power Hypertrophy Upper Lower, muscleandstrength.com/workouts/phul-workout). Four days
     * splitting heavy power compounds (3-5 reps) and higher-rep hypertrophy work (8-15 reps), all advancing by double
     * progression.
     */
    private fun phulText(): String = """# Week 1
## Upper Power
// Double progression: add reps from 3 to 5, then add weight and reset to 3.
Bench Press / 4x3 / ${pct(0.95)} / 180s / progress: dp(5lb, 3, 5)
Incline Chest Press / 3x6 / 65% / 120s / warmup: none / progress: dp(5lb, 6, 10)
Bent Over Row / 4x3 / ${pct(0.95)} / 180s / progress: dp(5lb, 3, 5)
Lat Pulldown / 3x6 / 70% / 120s / warmup: none / progress: dp(5lb, 6, 10)
Overhead Press / 3x5 / ${pct(0.90)} / 180s / progress: dp(5lb, 5, 8)
Bicep Curl, Barbell / 3x6 / 70% / 90s / warmup: none / progress: dp(5lb, 6, 10)
Skullcrusher / 3x6 / 70% / 90s / warmup: none / progress: dp(5lb, 6, 10)

## Lower Power
Squat / 4x3 / ${pct(0.95)} / 240s / progress: dp(10lb, 3, 5)
Deadlift / 3x3 / ${pct(0.95)} / 240s / progress: dp(10lb, 3, 5)
Leg Press / 4x10 / 65% / 120s / warmup: none / progress: dp(10lb, 10, 15)
Seated Leg Curl / 3x6 / 70% / 90s / warmup: none / progress: dp(5lb, 6, 10)
Standing Calf Raise, Leverage Machine / 4x6 / 70% / 90s / warmup: none / progress: dp(10lb, 6, 10)

## Upper Hypertrophy
Incline Bench Press / 3x8 / 70% / 120s / progress: dp(5lb, 8, 12)
Chest Fly / 3x8 / 65% / 90s / warmup: none / progress: dp(5lb, 8, 12)
Seated Row / 3x8 / 70% / 120s / warmup: none / progress: dp(5lb, 8, 12)
Bent Over One Arm Row / 3x8 / 65% / 90s / warmup: none / progress: dp(5lb, 8, 12)
Lateral Raise / 3x8 / 65% / 60s / warmup: none / progress: dp(5lb, 8, 12)
Incline Curl / 3x8 / 65% / 60s / warmup: none / progress: dp(5lb, 8, 12)
Triceps Extension, Cable / 3x8 / 65% / 60s / warmup: none / progress: dp(5lb, 8, 12)

## Lower Hypertrophy
Front Squat / 3x8 / 65% / 180s / progress: dp(5lb, 8, 12)
Lunge, Barbell / 3x8 / 65% / 120s / warmup: none / progress: dp(5lb, 8, 12)
Leg Extension / 3x10 / 65% / 90s / warmup: none / progress: dp(5lb, 10, 15)
Lying Leg Curl / 3x10 / 65% / 90s / warmup: none / progress: dp(5lb, 10, 15)
Seated Calf Raise, Leverage Machine / 3x8 / 65% / 90s / warmup: none / progress: dp(5lb, 8, 12)
Calf Press on Leg Press / 3x8 / 65% / 90s / warmup: none / progress: dp(10lb, 8, 12)
"""

    /**
     * nSuns 5/3/1 LP (5-day version): high-volume barbell linear progression built off a 90% training max. Every day
     * pairs a 9-set T1 main lift with an 8-set T2 variation. On the heavy 1+ days (days 2 to 5), the reps on set 3
     * (the 1+ AMRAP at 95% TM) drive next week's training max jump: 2-3 reps adds 5 lb, 4-5 adds 10 lb, 6+ adds 15 lb.
     */
    private fun nsuns5DayText(): String {
        fun mainProgress(heavyDay: Int) = """progress: custom() {~
  if (dayInWeek == $heavyDay) {
    if (completedReps >= reps) {
      if (completedReps[3] >= 6) {
        rm1 = rm1 + 15lb / 0.9
      } else if (completedReps[3] >= 4) {
        rm1 = rm1 + 10lb / 0.9
      } else if (completedReps[3] >= 2) {
        rm1 = rm1 + 5lb / 0.9
      }
    }
  }
~}"""

        fun t2Progress(increment: String) = """progress: custom(increment: $increment) {~
  if (completedReps >= reps) {
    rm1 = (max(rm1 * 0.63, completedWeights[ns]) + state.increment) / 0.63
  }
~}"""

        val t2Upper = "1x6 ${tmPct(0.50)}, 1x5 ${tmPct(0.60)}, 1x3 ${tmPct(0.70)}, 1x5 ${tmPct(0.70)}, 1x7 ${tmPct(0.70)}, 1x4 ${tmPct(0.70)}, 1x6 ${tmPct(0.70)}, 1x8 ${tmPct(0.70)}"
        val t2Lower = "1x5 ${tmPct(0.50)}, 1x5 ${tmPct(0.60)}, 1x3 ${tmPct(0.70)}, 1x5 ${tmPct(0.70)}, 1x7 ${tmPct(0.70)}, 1x4 ${tmPct(0.70)}, 1x6 ${tmPct(0.70)}, 1x8 ${tmPct(0.70)}"
        val benchVol = "1x8 ${tmPct(0.65)}, 1x6 ${tmPct(0.75)}, 3x4 ${tmPct(0.85)}, 1x5 ${tmPct(0.80)}, 1x6 ${tmPct(0.75)}, 1x7 ${tmPct(0.70)}, 1x8+ ${tmPct(0.65)}"
        val heavySquatOhp = "1x5 ${tmPct(0.75)}, 1x3 ${tmPct(0.85)}, 1x1+ ${tmPct(0.95)}, 1x3 ${tmPct(0.90)}, 1x3 ${tmPct(0.85)}, 1x3 ${tmPct(0.80)}, 1x5 ${tmPct(0.75)}, 1x5 ${tmPct(0.70)}, 1x5+ ${tmPct(0.65)}"
        val heavyDeadlift = "1x5 ${tmPct(0.75)}, 1x3 ${tmPct(0.85)}, 1x1+ ${tmPct(0.95)}, 1x3 ${tmPct(0.90)}, 1x3 ${tmPct(0.85)}, 1x3 ${tmPct(0.80)}, 1x3 ${tmPct(0.75)}, 1x3 ${tmPct(0.70)}, 1x3+ ${tmPct(0.65)}"
        val heavyBench = "1x5 ${tmPct(0.75)}, 1x3 ${tmPct(0.85)}, 1x1+ ${tmPct(0.95)}, 1x3 ${tmPct(0.90)}, 1x5 ${tmPct(0.85)}, 1x3 ${tmPct(0.80)}, 1x5 ${tmPct(0.75)}, 1x3 ${tmPct(0.70)}, 1x3+ ${tmPct(0.65)}"

        return """# Week 1
## Day 1: Bench & Press
// Volume bench day; training max progresses on Day 5's 1+ set.
Bench Press / $benchVol / 150s / ${mainProgress(5)}
Overhead Press / $t2Upper / 120s / ${mainProgress(3)}

## Day 2: Squat & Sumo
// Set 3 (1+ AMRAP) sets next week's training max jump: 2-3 (+5 lb), 4-5 (+10 lb), 6+ (+15 lb).
Squat / $heavySquatOhp / 180s / ${mainProgress(2)}
Sumo Deadlift / $t2Lower / 150s / ${t2Progress("10lb")}

## Day 3: Press & Incline
// Set 3 (1+ AMRAP) sets next week's training max jump.
Overhead Press / $heavySquatOhp / 150s
Incline Bench Press / $t2Upper / 120s / ${t2Progress("5lb")}

## Day 4: Deadlift & Front Squat
// Set 3 (1+ AMRAP) sets next week's training max jump.
Deadlift / $heavyDeadlift / 180s / ${mainProgress(4)}
Front Squat / $t2Lower / 150s / ${t2Progress("10lb")}

## Day 5: Bench & Close-Grip
// Set 3 (1+ AMRAP) sets next week's training max jump.
Bench Press / $heavyBench / 180s
Bench Press Close Grip / $t2Upper / 120s / ${t2Progress("5lb")}
"""
    }

    /**
     * Metallicadpa's 6-day Reddit PPL (thefitness.wiki/reddit-archive/a-linear-progression-based-ppl-program-for-beginners).
     * Main barbell lifts progress linearly with an AMRAP final set and a 10% deload after three consecutive misses;
     * secondary lifts and accessories use double progression across 8-12 or 15-20 reps.
     */
    private fun redditPplText(): String = """# Week 1
## Pull A
// Hit 5+ on the AMRAP set to add 10 lb next week; 3 misses in a row deloads 10%.
Deadlift / 1x5+ / ${pct(0.90)} / 240s / progress: lp(10lb, 1, 0, 10%, 3, 0)
Lat Pulldown / 3x8 / 70% / 90s / warmup: none / progress: dp(5lb, 8, 12)
Seated Row / 3x8 / 70% / 90s / warmup: none / progress: dp(5lb, 8, 12)
// Light band or rope; aim for 15-20 clean reps per set.
Face Pull / 5x15 / 0lb / 60s / warmup: none
Hammer Curl / 4x8 / 65% / 60s / warmup: none / progress: dp(5lb, 8, 12)
Bicep Curl / 4x8 / 65% / 60s / warmup: none / progress: dp(5lb, 8, 12)

## Push A
// Heavy bench day: 4x5 followed by an AMRAP final set.
t1: Bench Press / 4x5, 1x5+ / ${pct(0.85)} / 180s / progress: lp(5lb, 1, 0, 10%, 3, 0)
t2: Overhead Press / 3x8 / ${pct(0.65)} / 120s / progress: dp(5lb, 8, 12)
Incline Chest Press / 3x8 / 65% / 90s / warmup: none / progress: dp(5lb, 8, 12)
Triceps Pushdown / 3x8 / 65% / 60s / warmup: none / progress: dp(5lb, 8, 12)
Lateral Raise / 3x15 / 60% / 60s / warmup: none / progress: dp(5lb, 15, 20)
Triceps Extension, Cable / 3x8 / 65% / 60s / warmup: none / progress: dp(5lb, 8, 12)

## Legs A
// Squat progresses +5 lb each session (+10 lb a week).
Squat / 4x5, 1x5+ / ${pct(0.85)} / 240s / progress: lp(5lb, 1, 0, 10%, 3, 0)
Romanian Deadlift, Barbell / 3x8 / 65% / 120s / progress: dp(10lb, 8, 12)
Leg Press / 3x8 / 65% / 120s / warmup: none / progress: dp(10lb, 8, 12)
Leg Curl / 3x8 / 65% / 90s / warmup: none / progress: dp(5lb, 8, 12)
Standing Calf Raise, Leverage Machine / 5x8 / 65% / 60s / warmup: none / progress: dp(10lb, 8, 12)

## Pull B
Bent Over Row / 4x5, 1x5+ / ${pct(0.85)} / 180s / progress: lp(5lb, 1, 0, 10%, 3, 0)
Lat Pulldown / 3x8 / 70% / 90s / warmup: none
Seated Row / 3x8 / 70% / 90s / warmup: none
Face Pull / 5x15 / 0lb / 60s / warmup: none
Hammer Curl / 4x8 / 65% / 60s / warmup: none
Bicep Curl / 4x8 / 65% / 60s / warmup: none

## Push B
// Heavy press day: 4x5 followed by an AMRAP final set.
t1: Overhead Press / 4x5, 1x5+ / ${pct(0.85)} / 180s / progress: lp(5lb, 1, 0, 10%, 3, 0)
t2: Bench Press / 3x8 / ${pct(0.65)} / 120s / progress: dp(5lb, 8, 12)
Incline Chest Press / 3x8 / 65% / 90s / warmup: none
Triceps Pushdown / 3x8 / 65% / 60s / warmup: none
Lateral Raise / 3x15 / 60% / 60s / warmup: none
Triceps Extension, Cable / 3x8 / 65% / 60s / warmup: none

## Legs B
Squat / 4x5, 1x5+ / ${pct(0.85)} / 240s
Romanian Deadlift, Barbell / 3x8 / 65% / 120s
Leg Press / 3x8 / 65% / 120s / warmup: none
Leg Curl / 3x8 / 65% / 90s / warmup: none
Standing Calf Raise, Leverage Machine / 5x8 / 65% / 60s / warmup: none
"""

    /** One exercise of [ExcitingLift]. [key] is null for work with no weight to ask for, [progress] null for work that does not move. */
    private class Lift(
        val exercise: String,
        val key: String?,
        val name: String,
        val sets: Int,
        val reps: Int,
        val rest: Int,
        val progress: String?,
        val superset: String? = null,
        val plain: Boolean = false,
        val weight: String = ownWeight,
    ) {
        /** The line in [week]. Week 1 states the progression for every week; the deload halves the sets and turns it off. */
        fun line(week: Int): String {
            val deload = week == ExcitingLiftWeeks
            val parts = mutableListOf(exercise, "${if (deload) (sets + 1) / 2 else sets}x$reps", weight, "${rest}s")
            if (superset != null) parts += "superset: $superset"
            if (plain) parts += "warmup: none"
            if (deload) parts += "progress: none" else if (week == 1 && progress != null) parts += "progress: $progress"
            return parts.joinToString(" / ")
        }
    }

    /** The weight line of an exercise that holds its own starting weight: 100% of the number the lifter entered for it. */
    private const val ownWeight = "100%"

    /** The length of [ExcitingLift]'s block; its last week is the deload. */
    private const val ExcitingLiftWeeks = 6

    /** One week of sessions: each a heading and its lines, a [Lift] or a comment. */
    private fun excitingLiftDays(): List<Pair<String, List<Any>>> {
        fun lift(
            exercise: String, key: String, name: String, sets: Int, lo: Int, hi: Int, rest: Int, step: String,
            superset: String? = null, plain: Boolean = false,
        ) = Lift(exercise, key, name, sets, lo, rest, "dp($step, $lo, $hi)", superset, plain)

        fun lateralRaise(superset: String) =
            lift("Lateral Raise, Dumbbell", "lateralRaise_dumbbell", "Lateral Raise", 3, 14, 16, 60, "5lb", superset)

        fun crunch(superset: String) =
            lift("Crunch, Leverage Machine", "crunch_leverageMachine", "Crunch", 3, 12, 15, 60, "5lb", superset, plain = true)

        fun legCurl() = lift("Leg Curl, Leverage Machine", "legCurl_leverageMachine", "Leg Curl", 3, 12, 14, 60, "5lb", "A", plain = true)

        fun calfRaise() =
            lift("Standing Calf Raise, Dumbbell", "standingCalfRaise_dumbbell", "Standing Calf Raise", 3, 12, 15, 60, "5lb", "A", plain = true)

        return listOf(
            "Pull A AM" to listOf(
                "// For speed, not fatigue: start light and stop the set if the bar slows or your form slips. Never to failure.",
                Lift("Power Clean, Barbell", "powerClean_barbell", "Power Clean", 5, 3, 150, "lp(5lb, 1, 0, 10%, 3, 0)"),
                lift("Bent Over Row, Barbell", "bentOverRow_barbell", "Bent Over Row", 4, 8, 10, 120, "5lb"),
                lift("Lat Pulldown, Cable", "latPulldown_cable", "Lat Pulldown", 3, 10, 12, 90, "5lb", plain = true),
            ),
            "Pull A PM" to listOf(
                "// Reps are per side.",
                lift("Bent Over One Arm Row, Dumbbell", "bentOverOneArmRow_dumbbell", "Bent Over One Arm Row", 3, 8, 10, 90, "5lb"),
                lift("Reverse Fly, Leverage Machine", "reverseFly_leverageMachine", "Reverse Fly", 3, 12, 15, 60, "5lb", plain = true),
                lift("Bicep Curl, Dumbbell", "bicepCurl_dumbbell", "Bicep Curl", 3, 10, 12, 60, "5lb", "A", plain = true),
                crunch("A"),
            ),
            "Push A AM" to listOf(
                lift("Incline Bench Press, Barbell", "inclineBenchPress_barbell", "Incline Bench Press", 4, 6, 8, 150, "5lb"),
                lift("Chest Press, Leverage Machine", "chestPress_leverageMachine", "Chest Press", 3, 10, 12, 90, "5lb", plain = true),
            ),
            "Push A PM" to listOf(
                lateralRaise("A"),
                lift("Triceps Extension, Dumbbell", "tricepsExtension_dumbbell", "Overhead Triceps Extension", 3, 10, 12, 60, "5lb", "A", plain = true),
            ),
            "Legs A AM" to listOf(
                lift("Squat, Barbell", "squat_barbell", "Squat", 4, 6, 8, 180, "10lb"),
                lift("Romanian Deadlift, Barbell", "romanianDeadlift_barbell", "Romanian Deadlift", 4, 8, 10, 150, "10lb"),
            ),
            "Legs A PM" to listOf(
                lift("Belt Squat, Leverage Machine", "beltSquat_leverageMachine", "Belt Squat", 3, 10, 12, 120, "10lb"),
                legCurl(),
                calfRaise(),
            ),
            "Pull B AM" to listOf(
                lift("Chest-Supported Row, Leverage Machine", "chestSupportedRow_leverageMachine", "Chest-Supported Row", 4, 8, 10, 120, "5lb"),
                lift("Reverse Lat Pulldown, Cable", "reverseLatPulldown_cable", "Reverse Lat Pulldown", 3, 10, 12, 90, "5lb", plain = true),
            ),
            "Pull B PM" to listOf(
                "// Chest down on an incline bench, thumbs up, slow and light.",
                lift("Incline Y Raise, Dumbbell", "inclineYRaise_dumbbell", "Incline Y Raise", 3, 12, 15, 60, "2.5lb", "A"),
                "// Mobility: straight arms, hands closer as it gets easier. It should never hurt or feel hard.",
                Lift("Shoulder Pass Through, Band", null, "Shoulder Pass Through", 3, 10, 60, null, "A", plain = true, weight = "0lb"),
                lift("Incline Curl, Dumbbell", "inclineCurl_dumbbell", "Incline Curl", 3, 10, 12, 60, "5lb", "B", plain = true),
                crunch("B"),
            ),
            "Push B AM" to listOf(
                lift("Overhead Press, Barbell", "overheadPress_barbell", "Overhead Press", 4, 6, 8, 150, "5lb"),
                lift("Bench Press, Dumbbell", "benchPress_dumbbell", "Dumbbell Bench Press", 3, 10, 12, 120, "5lb", plain = true),
            ),
            "Push B PM" to listOf(
                lift("Chest Fly, Dumbbell", "chestFly_dumbbell", "Chest Fly", 3, 12, 15, 60, "5lb"),
                lateralRaise("A"),
                lift("Skullcrusher, Barbell", "skullcrusher_barbell", "Skullcrusher", 3, 10, 12, 60, "5lb", "A", plain = true),
            ),
            "Legs B AM" to listOf(
                lift("Trap Bar Deadlift, Trap Bar", "trapBarDeadlift_trapbar", "Trap Bar Deadlift", 4, 5, 6, 180, "10lb"),
                "// Reps are per leg.",
                lift("Bulgarian Split Squat, Dumbbell", "bulgarianSplitSquat_dumbbell", "Bulgarian Split Squat", 3, 8, 10, 120, "5lb", plain = true),
            ),
            "Legs B PM" to listOf(
                lift("Hip Thrust, Leverage Machine", "hipThrust_leverageMachine", "Hip Thrust", 3, 10, 12, 90, "10lb"),
                lift("Leg Extension, Leverage Machine", "legExtension_leverageMachine", "Leg Extension", 3, 12, 15, 60, "5lb", plain = true),
                legCurl(),
                calfRaise(),
            ),
        )
    }

    private fun excitingLiftStarts(): List<StartingLift> =
        excitingLiftDays().flatMap { it.second }.filterIsInstance<Lift>().distinctBy { it.exercise }
            .mapNotNull { lift -> lift.key?.let { StartingLift(it, lift.name, lift.reps, 1.0) } }

    private fun excitingLiftText(): String = (1..ExcitingLiftWeeks).joinToString("\n") { week ->
        val deload = week == ExcitingLiftWeeks
        "# Week $week\n" + excitingLiftDays().joinToString("\n") { (day, rows) ->
            "## $day${if (deload) " (deload)" else ""}\n" +
                rows.joinToString("\n") { if (it is Lift) it.line(week) else it as String } + "\n"
        }
    }
}
