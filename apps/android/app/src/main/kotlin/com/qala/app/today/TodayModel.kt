package com.qala.app.today

import com.qala.app.checkin.CheckInPlan
import com.qala.app.checkin.checkInPlan
import com.qala.app.skip.SkipRequest
import com.qala.app.skip.skipRequest
import com.qala.data.engine.EngineSnapshot
import com.qala.data.program.trainingDayName
import com.qala.data.today.DayStatus
import com.qala.data.today.StageId
import com.qala.data.today.StageState
import com.qala.data.today.TodayPlan
import com.qala.design.RailStage
import com.qala.design.StageDotState
import com.qala.design.nowIndex
import java.util.Locale
import kotlin.math.roundToLong

/*
 * What Today shows, as plain data; its hero is in TodayHero and its cards in TodayCards. Everything here is a pure
 * function of the engine snapshot (no Compose, no Rust, no clock), so the copy, the empty states and the rail mapping are
 * unit tested on the JVM. The composables in TodayScreen read these and add nothing of their own.
 */

/** Where a button on Today goes. The shell turns each into a route or a tab. */
enum class Destination { CheckIn, WarmUp, Workout, Run, Plan, RunPlanPicker, Body, Settings, History, Progress, Skip }

/** A button's icon, named here so this file needs no Compose. */
enum class CtaIcon { None, CircleCheck, Flame, Dumbbell, SportShoe }

data class Cta(val label: String, val to: Destination, val icon: CtaIcon = CtaIcon.None)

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
    val snapshot: EngineSnapshot,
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
    /** A two-a-day's afternoon while it is still to come, for the closed drawer; null otherwise. */
    val pmLift: InfoCard? = snapshot.secondHero?.takeIf { plan.stages.any { it.id == StageId.SECOND_LIFT && it.state == StageState.LATER } }?.let { pm ->
        val top = pm.topSet.weight?.let { " ${trimNumber(it)}" }.orEmpty()
        InfoCard("P.M. lift", pm.exerciseName + top, lines = listOf("${plural(pm.exerciseCount, "exercise")} · ${plural(pm.setCount, "set")}"))
    }

    /** A two-a-day's morning once it is lifted and the afternoon is still to do, for the closed drawer; null otherwise. */
    val amDone: InfoCard? = plan.stages.firstOrNull { it.id == StageId.LIFT && it.state == StageState.DONE }
        ?.takeIf { plan.stages.any { s -> s.id == StageId.SECOND_LIFT && s.state != StageState.DONE && s.state != StageState.SKIPPED } }
        ?.let { stage ->
            val time = stage.doneAtMs?.let { " · ${formatClock(it, stage.doneOffsetMin ?: 0, use24h)}" }.orEmpty()
            val sets = snapshot.input?.liftSessions?.firstOrNull { it.session.startedAtMs == stage.doneAtMs }
                ?.entries?.flatMap { it.sets }?.filter { it.completed && !it.warmup }.orEmpty()
            val moved = sets.sumOf { it.weight * it.reps }.roundToLong()
            InfoCard(
                "✓ A.M. done$time",
                if (sets.isEmpty()) "Done" else plural(sets.size, "set"),
                lines = if (moved > 0) listOf("%,d %s moved".format(Locale.US, moved, sets.first().unit)) else emptyList(),
                done = true,
            )
        }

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

// ---- the rail ----

val StageId.label: String
    get() = when (this) {
        StageId.CHECK_IN -> "Check-in"
        StageId.WARM_UP -> "Warm-up"
        StageId.LIFT -> "Lift"
        StageId.SECOND_LIFT -> "P.M. lift"
        StageId.RUN -> "Run"
    }

/** A stage's name on the day [plan]: a two-a-day's first lift is the A.M. one. */
fun TodayPlan.label(id: StageId): String = if (id == StageId.LIFT && secondDay != null) "A.M. lift" else id.label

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
        opensPlan = s.id == StageId.LIFT || s.id == StageId.SECOND_LIFT || s.id == StageId.RUN,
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
        plan.liftDay && hero != null && plan.secondDay != null -> listOfNotNull(day, trainingDayName(hero.dayName), snapshot.blockWeek).joinToString(", ")
        plan.liftDay && hero != null -> "$day · ${hero.programName} ${hero.dayName.replaceFirstChar { it.lowercase() }}"
        plan.liftDay && plan.programDay == null -> "$day · No program yet"
        plan.liftDay -> "$day · Lift day"
        plan.noProgram -> "$day · No program yet"
        plan.skipReason != null -> "$day · Rest day, ${reasonWord(plan.skipReason!!)}"
        plan.hasRun -> "$day · Run day"
        else -> "$day · Rest day"
    }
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
