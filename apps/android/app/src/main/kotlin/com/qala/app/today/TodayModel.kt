package com.qala.app.today

import com.qala.app.workout.PlateMath
import com.qala.app.checkin.CheckInPlan
import com.qala.app.checkin.checkInPlan
import com.qala.app.skip.SkipRequest
import com.qala.app.skip.skipRequest
import com.qala.data.core.ReadinessSummary
import com.qala.data.core.TrendDirection
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.RunZone
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.program.VacationProgram
import com.qala.data.program.trainingDayName
import com.qala.data.today.DayKind
import com.qala.data.today.DayStatus
import com.qala.data.today.DayStage
import com.qala.data.today.StageId
import com.qala.data.today.StageState
import com.qala.data.today.TodayPlan
import com.qala.design.RailStage
import com.qala.design.StageDotState
import com.qala.design.nowIndex
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * What Today shows, as plain data. Everything here is a pure function of the engine snapshot (no Compose, no Rust, no
 * clock), so the copy, the empty states and the rail mapping are unit tested on the JVM. The composables in
 * TodayScreen read these and add nothing of their own.
 */

/** Where a button on Today goes. The shell turns each into a route or a tab. */
enum class Destination { CheckIn, WarmUp, Workout, Run, Plan, RunPlanPicker, Body, Settings, History, Progress, Skip }

/** A button's icon, named here so this file needs no Compose. */
enum class CtaIcon { None, CircleCheck, Flame, Dumbbell, SportShoe }

data class Cta(val label: String, val to: Destination, val icon: CtaIcon = CtaIcon.None)

/** One layout per stage hero. */
enum class HeroLayout { CheckIn, WarmUp, Lift, Run }

/**
 * The big number of a hero: "112.5 lb × 3+" for the lift's top set, "4.0 mi" for a run. [label] sits over it,
 * [value] and [times] are set in the hero numeral face and [unit] in the record face.
 */
class HeroFigure(val label: String, val value: String, val unit: String?, val times: String? = null, val plateWeight: Double? = null) {
    val text: String get() = listOfNotNull(value, unit, times?.let { "× $it" }).joinToString(" ")
}

/**
 * The first card of Today: the stage being looked at. [cta] stays on a stage that is only being previewed but
 * [ctaEnabled] is then false, so the preview is read-only.
 */
data class Hero(
    val stage: StageId,
    val layout: HeroLayout,
    val kicker: String,
    val title: String,
    val subtitle: String? = null,
    val figure: HeroFigure? = null,
    val lines: List<String> = emptyList(),
    val detail: String? = null,
    val cta: Cta? = null,
    val ctaEnabled: Boolean = true,
    /** The quiet "Skip today" under the button, on the stage the day is on while nothing is skipped. */
    val skip: Cta? = null,
    /** A line of small print under the button, and the link that goes with it: the empty state's pointer to Plan. */
    val note: String? = null,
    val link: Cta? = null,
    /** True when this is the stage the day is on, so the kicker reads in the accent colour. */
    val now: Boolean = false,
)

/** A plain card: a label, a title and a few lines, with an optional action. Next run, readiness and body weight. */
class InfoCard(
    val kicker: String,
    val title: String,
    val lines: List<String> = emptyList(),
    val action: Cta? = null,
    /** True when the card is saying there is nothing to show yet. */
    val empty: Boolean = false,
)

/** One weekday of the week card. [planned] and [done] are engine load units. */
class WeekCell(
    val letter: String,
    val dayName: String,
    val kind: DayKind,
    val planned: Double,
    val done: Double,
    val today: Boolean,
    /** Why a day that would have trained is off (a skip or a status); null for every other day. */
    val reason: SkipReason? = null,
) {
    val training: Boolean get() = kind == DayKind.LIFT
}

class WeekCard(
    val kicker: String,
    val title: String,
    val cells: List<WeekCell>,
    val caption: String?,
    val action: Cta? = null,
    val empty: Boolean = false,
)

/** What the screen can show: waiting for the first build, a build that failed, or the day. */
sealed interface TodayLoad {
    data object Loading : TodayLoad
    class Failed(val message: String) : TodayLoad
    class Ready(val model: TodayModel) : TodayLoad
}

fun todayLoad(snapshot: EngineSnapshot, use24h: Boolean, resume: Boolean = false, resumeWarmup: Boolean = false, isVacationDraft: Boolean = false): TodayLoad = when {
    snapshot.error != null -> TodayLoad.Failed(snapshot.error!!)
    !snapshot.loaded -> TodayLoad.Loading
    snapshot.today == null -> TodayLoad.Failed("Today has nothing to show yet.")
    else -> TodayLoad.Ready(TodayModel(snapshot, snapshot.today!!, use24h, resume, resumeWarmup, isVacationDraft))
}

/** Today for one snapshot: the head, the rail, the hero for any stage, and the four other cards. */
class TodayModel(
    private val snapshot: EngineSnapshot,
    val plan: TodayPlan,
    private val use24h: Boolean,
    private val resume: Boolean = false,
    private val resumeWarmup: Boolean = false,
    private val isVacationDraft: Boolean = false,
) {
    val stages: List<RailStage> = railStages(plan, use24h)
    val nowIndex: Int = nowIndex(stages)
    val eyebrow: String = headEyebrow(snapshot, plan)

    val nextRun: InfoCard = nextRunCard(snapshot)

    val readiness: InfoCard = readinessCard(snapshot)
    val week: WeekCard = weekCard(snapshot)
    val weight: InfoCard = weightCard(snapshot)

    /** What the check-in screen asks about today. */
    val checkIn: CheckInPlan = checkInPlan(snapshot, plan)

    /** On-demand bodyweight workout action when on vacation with bodyweight workouts opted in. */
    val vacationAction: VacationAction? = vacationActionFor(snapshot, use24h, resume, resumeWarmup, isVacationDraft)

    /** What is on today (a skip or a status), as the card at the top of Today says it; null when nothing is. */
    val status: StatusCard? = statusCard(snapshot.status, snapshot.date, vacationAction)

    /** The records behind [status], for Undo and "I am better" to act on. */
    val dayStatus: DayStatus? = snapshot.status

    /** What the skip sheet opens with: a new skip, or a change of the status already on today. */
    val skip: SkipRequest = skipRequest(snapshot.date, snapshot.status)

    fun hero(viewing: Int): Hero = heroFor(snapshot, plan, viewing, nowIndex, use24h, resume, resumeWarmup, vacationAction)
}

internal fun vacationActionFor(
    snapshot: EngineSnapshot,
    use24h: Boolean,
    resume: Boolean,
    resumeWarmup: Boolean,
    isVacationDraft: Boolean,
): VacationAction? {
    if (snapshot.status?.vacationWorkout != true) return null
    val nextDay = snapshot.vacationNextDay ?: return null
    val done = snapshot.vacationDoneToday
    if (done != null) {
        val doneName = VacationProgram.dayName(done.programDayIndex ?: nextDay)
        return VacationAction(
            dayName = doneName,
            startLabel = null,
            startTo = Destination.Workout,
            showWarmup = false,
            doneLine = "Done at ${formatClock(done.startedAtMs, done.offsetMin, use24h)}.",
        )
    }
    val dayName = VacationProgram.dayName(nextDay)
    return when {
        resume && isVacationDraft && resumeWarmup -> VacationAction(dayName, "Resume warm-up", Destination.WarmUp, showWarmup = false, doneLine = null)
        resume && isVacationDraft -> VacationAction(dayName, "Resume $dayName", Destination.Workout, showWarmup = false, doneLine = null)
        else -> VacationAction(dayName, "Start $dayName", Destination.Workout, showWarmup = true, doneLine = null)
    }
}

// ---- the rail ----

val StageId.label: String
    get() = when (this) {
        StageId.CHECK_IN -> "Check-in"
        StageId.WARM_UP -> "Warm-up"
        StageId.LIFT -> "Lift"
        StageId.SECOND_LIFT -> "PM lift"
        StageId.RUN -> "Run"
    }

/** A stage's name on the day [plan]: a two-a-day's first lift is the AM one. */
fun TodayPlan.label(id: StageId): String = if (id == StageId.LIFT && secondDay != null) "AM lift" else id.label

/** The rail's id for a stage: stable across days, so a preview survives the list changing shape. */
val StageId.railId: String
    get() = when (this) {
        StageId.CHECK_IN -> "check-in"
        StageId.WARM_UP -> "warm-up"
        StageId.LIFT -> "lift"
        StageId.SECOND_LIFT -> "pm-lift"
        StageId.RUN -> "run"
    }

/** Today's stages as the timeline reads them. A done stage carries its time, read at the record's own offset. */
fun railStages(plan: TodayPlan, use24h: Boolean): List<RailStage> = plan.stages.map { s ->
    RailStage(
        id = s.id.railId,
        label = plan.label(s.id),
        state = when (s.state) {
            StageState.DONE -> StageDotState.Done
            StageState.NOW -> StageDotState.Now
            StageState.LATER -> StageDotState.Later
            StageState.SKIPPED -> StageDotState.Skipped
        },
        doneTime = if (s.state == StageState.DONE) s.doneAtMs?.let { formatClock(it, s.doneOffsetMin ?: 0, use24h) } else null,
    )
}

/**
 * The line over the page title: the weekday and what kind of day it is. The web's "Strength block 2 / week 3" has no
 * source on the phone yet, so a lift day names the program and its day instead.
 */
fun headEyebrow(snapshot: EngineSnapshot, plan: TodayPlan): String {
    val day = weekdayName(plan.date)
    val hero = snapshot.liftHero
    return when {
        // A two-a-day names the training day alone: with the program's name in front, the day was cut off the line.
        plan.liftDay && hero != null && plan.secondDay != null -> "$day · ${trainingDayName(hero.dayName)}"
        plan.liftDay && hero != null -> "$day · ${hero.programName} ${hero.dayName.replaceFirstChar { it.lowercase() }}"
        plan.liftDay && plan.programDay == null -> "$day · No program yet"
        plan.liftDay -> "$day · Lift day"
        plan.noProgram -> "$day · No program yet"
        plan.skipReason != null -> "$day · Rest day, ${reasonWord(plan.skipReason!!)}"
        plan.hasRun -> "$day · Run day"
        else -> "$day · Rest day"
    }
}

// ---- the hero ----

/**
 * The hero for the stage at [viewing]. [nowIndex] is the stage the day is on: the hero's label says Now when they are
 * the same and Preview when they are not, and only the stage that is now has a live button.
 */
fun heroFor(
    snapshot: EngineSnapshot,
    plan: TodayPlan,
    viewing: Int,
    nowIndex: Int,
    use24h: Boolean,
    resume: Boolean = false,
    resumeWarmup: Boolean = false,
    vacationAction: VacationAction? = null,
): Hero {
    val stage = plan.stages[viewing.coerceIn(0, plan.stages.lastIndex)]
    val isNow = viewing == nowIndex
    val kicker = kicker(stage, plan.label(stage.id), isNow)
    val live = isNow
    val done = doneLine(stage, use24h)
    val hero = when (stage.id) {
        StageId.CHECK_IN -> noProgramPointer(plan, when (stage.state) {
            StageState.DONE -> {
                val base = Hero(
                    stage.id, HeroLayout.CheckIn, kicker, "Checked in",
                    lines = listOfNotNull(done, readinessLine(snapshot.readiness, checkedIn = true)),
                )
                vacationHeroOverlay(base, snapshot, vacationAction)
            }
            StageState.SKIPPED -> skipped(stage.id, HeroLayout.CheckIn, kicker)
            else -> {
                val base = Hero(
                    stage.id, HeroLayout.CheckIn, kicker, "Check-in",
                    lines = listOf(checkInLine(plan)),
                    cta = Cta("Start", Destination.CheckIn, CtaIcon.CircleCheck),
                    ctaEnabled = live,
                )
                if (vacationAction != null && vacationAction.doneLine == null && snapshot.vacationTrainingWeekday) {
                    base.copy(note = "${vacationAction.dayName} bodyweight workout available on demand.")
                } else {
                    base
                }
            }
        })

        StageId.WARM_UP -> when (stage.state) {
            StageState.DONE -> Hero(stage.id, HeroLayout.WarmUp, kicker, "Warm-up done", lines = listOfNotNull(done))
            StageState.SKIPPED -> skipped(stage.id, HeroLayout.WarmUp, kicker)
            else -> if (plan.programDay == null) {
                noProgram(stage.id, HeroLayout.WarmUp, kicker, "Warm-up", live)
            } else {
                Hero(
                    stage.id, HeroLayout.WarmUp, kicker, "Warm-up",
                    subtitle = snapshot.liftHero?.let { "Before ${it.exerciseName.lowercase()} day" },
                    lines = listOf("Get the joints moving, then ramp up to the first working set."),
                    cta = Cta("Start warm-up", Destination.WarmUp, CtaIcon.Flame),
                    ctaEnabled = live,
                )
            }
        }

        StageId.LIFT, StageId.SECOND_LIFT -> when (stage.state) {
            StageState.DONE -> Hero(
                stage.id, HeroLayout.Lift, kicker, "${plan.label(stage.id)} done",
                // The snapshot's hero is the session that is up, which on a two-a-day need not be this one.
                subtitle = snapshot.liftHero?.takeIf { plan.secondDay == null }?.let { "${it.dayName}, ${it.exerciseName.lowercase()} day" },
                lines = listOfNotNull(done),
            )
            StageState.SKIPPED -> Hero(stage.id, HeroLayout.Lift, kicker, "${plan.label(stage.id)} skipped", lines = listOf("Not logged today. The plan carries on."))
            else -> liftHero(snapshot, plan, stage.id, kicker, live)
        }

        StageId.RUN -> when (stage.state) {
            StageState.DONE -> Hero(stage.id, HeroLayout.Run, kicker, "Run done", lines = listOfNotNull(done))
            StageState.SKIPPED -> skipped(stage.id, HeroLayout.Run, kicker)
            else -> runHero(snapshot, plan, kicker, live)
        }
    }
    val open = stage.state == StageState.NOW
    // A half-logged workout is waiting (D34): the Warm-up stage counts as done only once a session is saved, so the button
    // on either stage that is now takes the lifter back into it. While the warm-up is unfinished and no set is logged (the draft
    // holds only the warm-up, S46) it leads back to the warm-up.
    val resuming = resume && isNow && open && (stage.id == StageId.WARM_UP || stage.id == StageId.LIFT || stage.id == StageId.SECOND_LIFT) && hero.cta != null
    val resumed = when {
        !resuming -> hero
        resumeWarmup -> hero.copy(cta = Cta("Resume warm-up", Destination.WarmUp, CtaIcon.Dumbbell))
        else -> hero.copy(cta = Cta("Resume workout", Destination.Workout, CtaIcon.Dumbbell))
    }
    return resumed.copy(
        now = isNow && stage.state != StageState.DONE && stage.state != StageState.SKIPPED,
        skip = if (isNow && open && stage.id != StageId.SECOND_LIFT && (plan.liftDay || plan.hasRun) && snapshot.status == null) Cta("Skip today", Destination.Skip) else null,
    )
}

private fun kicker(stage: DayStage, label: String, isNow: Boolean): String {
    if (stage.id == StageId.CHECK_IN) {
        return when {
            stage.state == StageState.DONE -> "Done"
            stage.state == StageState.SKIPPED -> "Skipped"
            isNow -> "Now"
            else -> "Preview"
        }
    }
    // "AM" and "PM" keep their capitals mid-line.
    val name = if (label.startsWith("AM") || label.startsWith("PM")) label else label.lowercase()
    return when {
        stage.state == StageState.DONE -> "Done · $name"
        stage.state == StageState.SKIPPED -> "Skipped · $name"
        isNow -> "Now · $name"
        else -> "Preview · $name"
    }
}

private fun doneLine(stage: DayStage, use24h: Boolean): String? =
    if (stage.state == StageState.DONE) stage.doneAtMs?.let { "Done at ${formatClock(it, stage.doneOffsetMin ?: 0, use24h)}." } else null

private fun skipped(id: StageId, layout: HeroLayout, kicker: String) =
    Hero(id, layout, kicker, "${id.label} skipped", lines = listOf("Not logged today. The plan carries on."))

/** What an injury does to a lift day, in a sentence: the day still lifts, around the muscle. Today's hero and the Plan day say it the same way. */
fun injuredLine(muscle: String): String = "Adjusted around your ${muscleName(muscle)}. Direct work for it is off."

private fun noProgram(id: StageId, layout: HeroLayout, kicker: String, title: String, live: Boolean) = Hero(
    id, layout, kicker, title,
    lines = listOf("No program yet. Choose one in Plan and Today shows your warm-up and lift."),
    cta = Cta("Open Plan", Destination.Plan),
    ctaEnabled = live,
)

/**
 * On a training day with no program the check-in is all there is to do, so its hero points to Plan underneath
 * (mockups/m4-empty-states.html option A): a line of small print and a link, in every state of the check-in.
 */
private fun noProgramPointer(plan: TodayPlan, hero: Hero): Hero =
    if (!plan.noProgram) hero else hero.copy(
        note = "No program yet. Choose one in Plan and Today shows your lift.",
        link = Cta("Choose a plan", Destination.Plan),
    )

/** Surfaces the on-demand bodyweight workout CTA on Today's Checked-in hero on training weekdays or when resuming a vacation draft. */
private fun vacationHeroOverlay(hero: Hero, snapshot: EngineSnapshot, action: VacationAction?): Hero {
    if (action == null) return hero
    if (action.doneLine != null) {
        return hero.copy(note = "${action.dayName} done · ${action.doneLine}")
    }
    val resuming = action.startLabel?.startsWith("Resume") == true
    if (!snapshot.vacationTrainingWeekday && !resuming) return hero
    val label = action.startLabel ?: return hero
    return hero.copy(
        cta = Cta(label, action.startTo, if (action.startTo == Destination.WarmUp) CtaIcon.Flame else CtaIcon.Dumbbell),
        ctaEnabled = true,
        link = if (action.showWarmup) Cta("Start warm-up first", Destination.WarmUp) else null,
    )
}

private fun checkInLine(plan: TodayPlan): String = when {
    plan.skipReason != null -> "Today is off (${reasonWord(plan.skipReason!!)}). Check in, then rest."
    plan.noProgram -> "Two quick questions set your readiness for the day. It takes about a minute."
    !plan.liftDay && plan.hasRun -> "Run day. Check in to set today's readiness."
    !plan.liftDay -> "Rest day. Check in, then rest."
    plan.programDay == null -> "Check in to set today's readiness."
    else -> "Check in to set today's loads."
}

private fun liftHero(snapshot: EngineSnapshot, plan: TodayPlan, id: StageId, kicker: String, live: Boolean): Hero {
    val hero = if (id == StageId.SECOND_LIFT) snapshot.secondHero ?: snapshot.liftHero else snapshot.liftHero
    if (plan.programDay == null) return noProgram(id, HeroLayout.Lift, kicker, "Lift", live)
    if (hero == null) {
        return Hero(
            id, HeroLayout.Lift, kicker, "Lift",
            lines = listOf("The program has nothing prescribed for this day."),
        )
    }
    val top = hero.topSet
    return Hero(
        id, HeroLayout.Lift, kicker, hero.dayName,
        subtitle = "${hero.exerciseName} day",
        figure = if (top.weight == null) {
            HeroFigure("Your top set", trimNumber(top.reps), "reps")
        } else {
            // The plates of the top set are drawn next to it when it is a barbell lift in pounds (and Settings shows plates).
            HeroFigure("Your top set", trimNumber(top.weight!!), unitName(top.unit), trimNumber(top.reps) + if (top.amrap) "+" else "", plateWeight = top.weight.takeIf { PlateMath.applies(top.unit, hero.equipment == "barbell") })
        },
        lines = listOfNotNull(
            snapshot.injured.firstOrNull()?.let { injuredLine(it) },
            readinessLine(snapshot.readiness, checkedIn = snapshot.readiness?.checkedInToday == true),
        ),
        detail = "${plural(hero.exerciseCount, "exercise")} · ${plural(hero.setCount, "set")}",
        cta = Cta("Start workout", Destination.Workout, CtaIcon.Dumbbell),
        ctaEnabled = live,
    )
}

private fun runHero(snapshot: EngineSnapshot, plan: TodayPlan, kicker: String, live: Boolean): Hero {
    val next = snapshot.nextRun
    val unit = snapshot.unit
    // Looking ahead to the run on a lift day: the button is live and offers to put the run first (DESIGN 6.2).
    val first = !live && plan.liftDay
    fun cta(label: String) = Cta(if (first) "Run first instead" else label, Destination.Run, CtaIcon.SportShoe)
    return when {
        next != null && next.date == plan.date -> {
            val r = next.plan
            val subtitle = r.planWeek?.let { w ->
                val tot = r.totalWeeks?.let { " of $it" }.orEmpty()
                listOfNotNull(snapshot.activeRunPlanName, "Week $w$tot").joinToString(" · ")
            }
            val figure = if (r.isWalkRun && r.targetSec != null) {
                HeroFigure("Duration", "${(r.targetSec!! / 60).coerceAtLeast(1)}", "min")
            } else {
                HeroFigure("Distance", distanceIn(unit, r.distanceM), distanceUnit(unit))
            }
            val lines = listOfNotNull(
                if (r.isWalkRun) r.summary ?: "Conversational pace — you should be able to speak in full sentences." else effortText(r.zone) + ".",
                if (r.isWalkRun) "Conversational pace — talk-test effort, no pace target." else null,
                r.weekNote,
                r.fueling,
                r.hybridNote,
            )
            Hero(
                StageId.RUN, HeroLayout.Run, kicker, r.label,
                subtitle = subtitle,
                figure = figure,
                lines = lines,
                cta = cta("Start run"),
                ctaEnabled = live || first,
            )
        }

        next != null -> {
            val r = next.plan
            val size = if (r.isWalkRun && r.targetSec != null) "${(r.targetSec!! / 60).coerceAtLeast(1)} min" else "${distanceIn(unit, r.distanceM)} ${distanceUnit(unit)}"
            Hero(
                StageId.RUN, HeroLayout.Run, kicker, "No run today",
                lines = listOf("Your next run is ${dayWord(plan.date, next.date)}: ${r.label.lowercase()}, $size."),
                cta = cta("Start a run"),
                ctaEnabled = live || first,
            )
        }

        else -> Hero(
            StageId.RUN, HeroLayout.Run, kicker, "No run planned",
            lines = listOf("Plan a run and it shows here. You can still start one."),
            cta = cta("Start a run"),
            ctaEnabled = live || first,
        )
    }
}

/** The effort a planned run asks for, in words. The plan holds a zone and a distance, not a pace. */
fun effortText(zone: RunZone): String = when (zone) {
    RunZone.Easy -> "Conversational pace"
    RunZone.Steady -> "Even pace"
    RunZone.Hard -> "Hard effort"
}

internal fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

// ---- readiness ----

/** The score on the web's 0 to 100 scale. */
fun scorePoints(score: Double): Int = (score * 100).roundToInt()

/** How a score sits against the 28-day average, in a few words. */
fun againstAverage(points: Int, average: Int): String {
    val gap = points - average
    return when {
        abs(gap) <= 3 -> "In line with your average"
        gap in -9..-4 -> "A little under your average"
        gap <= -10 -> "Well under your average"
        gap in 4..9 -> "A little above your average"
        else -> "Well above your average"
    }
}

/** "Readiness 72 of 100, a little under your average." for the lift hero, or null when there is nothing to say. */
fun readinessLine(readiness: ReadinessSummary?, checkedIn: Boolean): String? {
    if (readiness == null) return null
    if (readiness.checkinCount28d == 0 && !readiness.checkedInToday) return null
    val points = scorePoints(readiness.today.score)
    val average = readiness.average28d?.let { scorePoints(it) }
    val head = if (checkedIn) "Readiness $points of 100" else "Readiness about $points of 100 before you check in"
    return if (average == null) "$head." else "$head, ${againstAverage(points, average).replaceFirstChar { it.lowercase() }}."
}

fun readinessCard(snapshot: EngineSnapshot): InfoCard {
    val r = snapshot.readiness
    if (r == null || (r.checkinCount28d == 0 && !r.checkedInToday)) {
        return InfoCard(
            "Readiness", "No score yet",
            lines = listOf("Your first check-in sets it. The 28-day average builds as you check in."),
            empty = true,
        )
    }
    val points = scorePoints(r.today.score)
    val average = r.average28d?.let { scorePoints(it) }
    val ready = readyDatesSentence(r, snapshot.date)
    return InfoCard(
        kicker = if (r.checkedInToday) "Readiness" else "Readiness · estimate",
        title = "$points / 100",
        lines = listOfNotNull(
            average?.let { "28-day avg $it" },
            ready,
        ),
    )
}

/**
 * Which muscles are not ready yet, in plain words: "Quads ready Wednesday." Muscles that
 * come back the same day share a clause, and one still loaded after the cap says so.
 * Returns null when everything is ready.
 */
fun readyDatesSentence(readiness: ReadinessSummary, today: String): String? {
    if (readiness.readyDates.isEmpty()) return null
    val clauses = readiness.readyDates.groupBy { it.date to it.capped }.map { (key, group) ->
        val names = joinWords(group.map { muscleName(it.muscle) })
        val (date, capped) = key
        if (capped) "$names still loaded after three weeks" else "$names ready ${dayWord(today, date)}"
    }
    return clauses.joinToString("; ").capitalized() + "."
}

// ---- next run ----

fun nextRunCard(snapshot: EngineSnapshot): InfoCard {
    val next = snapshot.nextRun
    if (next == null && snapshot.hasRunPlan && snapshot.status != null) {
        // A plan exists but every day ahead is off: the runs are waiting, not missing.
        return InfoCard("Next run", "Paused", lines = listOf("Runs wait while you are off. They come back when the status ends."))
    }
    if (next == null) {
        return InfoCard(
            "Next run", "No run planned",
            lines = listOf("Choose a walk-run or race plan, and your runs show up here."),
            action = Cta("Plan a run", Destination.RunPlanPicker),
            empty = true,
        )
    }
    val unit = snapshot.unit
    val r = next.plan
    val size = if (r.isWalkRun && r.targetSec != null) "${(r.targetSec!! / 60).coerceAtLeast(1)} min" else "${distanceIn(unit, r.distanceM)} ${distanceUnit(unit)}"
    return InfoCard(
        kicker = "Next run · ${dayWord(snapshot.date, next.date)}",
        title = "${r.label} · $size",
        lines = listOfNotNull(
            if (r.isWalkRun) r.summary ?: "Conversational pace" else effortText(r.zone),
            r.weekNote,
        ),
    )
}

// ---- this week ----

private val Letters = listOf("M", "T", "W", "T", "F", "S", "S")
private val DayNames = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

fun weekCard(snapshot: EngineSnapshot): WeekCard {
    val week = snapshot.week
    val load = snapshot.weekLoad
    val cells = (0..6).map { i ->
        val day = week?.days?.getOrNull(i)
        WeekCell(
            letter = Letters[i],
            dayName = DayNames[i],
            kind = day?.kind ?: DayKind.REST,
            planned = load?.planned?.getOrNull(i) ?: 0.0,
            done = load?.done?.getOrNull(i) ?: 0.0,
            today = day != null && day.date == snapshot.date,
            reason = day?.reason,
        )
    }
    val planned = cells.sumOf { it.planned }
    val done = cells.sumOf { it.done }
    if (planned <= 0.0 && done <= 0.0) {
        val days = cells.filter { it.training }.map { it.dayName.take(3) }
        val off = cells.firstNotNullOfOrNull { it.reason }
        // Every training day is off (a status covers the week): the days are set, they are just skipped, so Settings is no help.
        if (days.isEmpty() && off != null) {
            return WeekCard(
                kicker = "This week",
                title = "Nothing planned",
                cells = cells,
                caption = "This week is skipped (${reasonWord(off)}). ${if (snapshot.status?.shifts == true) "The plan shifts out." else "The plan holds."}",
                empty = true,
            )
        }
        return WeekCard(
            kicker = "This week",
            title = "Nothing planned",
            cells = cells,
            caption = if (days.isEmpty()) "No training days are set. Pick them in Settings."
            else "Dashed days are your training days: ${days.joinToString(", ")}. Change them in Settings.",
            action = Cta("Open Settings", Destination.Settings),
            empty = true,
        )
    }
    val today = cells.firstOrNull { it.today }
    return WeekCard(
        kicker = "This week",
        title = if (planned <= 0.0) "${loadUnits(done)} load done" else "${loadUnits(done)} of ${loadUnits(planned)} load done",
        cells = cells,
        caption = today?.let {
            when {
                it.reason != null -> "Today is skipped (${reasonWord(it.reason)}). ${if (snapshot.status?.shifts == true) "The plan shifts out." else "The plan holds."}"
                it.planned <= 0.0 && it.done <= 0.0 -> "Today is a rest day."
                else -> "Today: ${loadUnits(it.planned)} planned, ${loadUnits(it.done)} done."
            }
        },
    )
}

// ---- body weight ----

fun weightCard(snapshot: EngineSnapshot): InfoCard {
    val latest = snapshot.latestWeight
    if (latest == null) {
        return InfoCard(
            "Body weight", "No weigh-ins yet",
            lines = listOf("Log a weight and the 7-day trend shows up here."),
            action = Cta("Log weight", Destination.Body),
            empty = true,
        )
    }
    val unit = snapshot.unit
    val name = unitName(unit)
    val trend = snapshot.weightTrend
    val kicker = "Body weight · ${dayWord(snapshot.date, latest.date)}"
    val title = "${weightIn(unit, latest.kg)} $name"
    if (trend == null) {
        return InfoCard(kicker, title, lines = listOf("The 7-day trend shows after three weigh-ins in a week."))
    }
    // The weekly move and the direction are two measurements (this 7-day window against the last, and today's step of
    // the 7-day average) and they can disagree, so each gets its own line and neither is inferred from the other.
    val delta = trend.deltaPerWeekKg?.let { weeklyDelta(unit, it) }
    return InfoCard(
        kicker, title,
        lines = listOfNotNull(
            "7-day average ${weightIn(unit, trend.avg7Kg)} $name.",
            delta,
            directionLine(trend.direction, trend.runDays),
        ),
    )
}

/** "0.9 lb lower than the week before." A move that rounds to nothing is "Same as the week before." */
fun weeklyDelta(unit: WeightUnit, deltaKg: Double): String {
    val shown = oneDecimal(weightValue(unit, abs(deltaKg)))
    return when {
        shown == "0.0" -> "Same as the week before."
        deltaKg < 0 -> "$shown ${unitName(unit)} lower than the week before."
        else -> "$shown ${unitName(unit)} higher than the week before."
    }
}

/** "The 7-day average is down 4 days running." One day is "down today"; a flat average has no run. */
fun directionLine(direction: TrendDirection, runDays: Int): String = when {
    direction == TrendDirection.Flat -> "The 7-day average is flat today."
    runDays >= 2 -> "The 7-day average is ${direction.word} $runDays days running."
    else -> "The 7-day average is ${direction.word} today."
}

private val TrendDirection.word: String
    get() = when (this) {
        TrendDirection.Up -> "up"
        TrendDirection.Down -> "down"
        TrendDirection.Flat -> "flat"
    }

// ---- which stage is on screen ----

/**
 * The index of the stage on screen: the one being previewed, found by its id so a stage list that changes shape (a
 * check-in turning a six-stage day into a different one) cannot point at the wrong row, else the stage the day is on.
 */
fun viewingIndex(stages: List<RailStage>, nowIndex: Int, previewing: String?): Int =
    previewing?.let { id -> stages.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: nowIndex

/** What to remember when the screen moves to [index]: nothing (follow now) at the now stage, else that stage's id. */
fun previewFor(stages: List<RailStage>, nowIndex: Int, index: Int): String? =
    if (index == nowIndex || index !in stages.indices) null else stages[index].id
