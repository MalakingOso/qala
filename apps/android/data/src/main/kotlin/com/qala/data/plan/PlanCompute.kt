package com.qala.data.plan

import com.qala.data.IsoTime
import com.qala.data.core.QalaCore
import com.qala.data.core.dayName
import com.qala.data.program.dayTitle
import com.qala.data.core.injuredOn
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.LiftSetEntity
import com.qala.data.db.LiftStage
import com.qala.data.engine.EngineInput
import com.qala.data.engine.effectiveRunPlan
import com.qala.data.engine.runPlanStatus
import com.qala.data.model.RunPlanDay
import com.qala.data.model.WeightUnit
import com.qala.data.model.toModel
import com.qala.data.program.DayOverview
import com.qala.data.program.EvaluatedProgram
import com.qala.data.program.ExerciseOverview
import com.qala.data.program.PlannedSet
import com.qala.data.program.ProgramEngine
import com.qala.data.program.VacationProgram
import com.qala.data.program.heldBy
import com.qala.data.program.liftTitle
import com.qala.data.program.roundedTo
import com.qala.data.stats.Stats
import com.qala.data.today.DayKind
import com.qala.data.today.DayPlan
import com.qala.data.today.DayStatus
import com.qala.data.today.DayStatuses
import com.qala.data.today.RustDayRules
import com.qala.data.today.Schedule
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/*
 * The Plan screen's data (DESIGN 7.2): any week laid out on the same footing as Today's. The week comes from the same
 * [Schedule] Today's strip and rail read, so this week is, day for day, the week in the engine snapshot; an earlier week
 * is what the records say and a later one is projected forward from this one. Everything here is Rust and JSON work, so
 * call it off the main thread. Nothing reads a clock or touches storage.
 */

/** How far ahead of this week the arrows go. A later week is a projection, so it stops where the guess stops being useful. */
const val MaxWeeksAhead = 8

/** How far back, at most. Older history is the History screen's. */
const val MaxWeeksBack = 26

/** Where a lift's exercises come from: what the program prescribes, or what was logged on that day. */
enum class LiftSource { PLANNED, LOGGED }

/**
 * A lift day's work. A day not yet lifted shows the program's prescription as it stands now ([LiftSource.PLANNED]; LS++ moves
 * the loads when a session finishes, so a later day can be heavier by the time it comes round). A day already lifted shows
 * what was done ([LiftSource.LOGGED]), because the program has moved on from it since: asking it again would give the
 * next session's loads.
 */
data class PlanLift(
    val programDay: Int,
    /** The program's own heading ("Day 3"); null when there is no program to name it. */
    val dayName: String?,
    /** The exercise that leads the day, as the Today hero names it. */
    val mainExerciseName: String?,
    val source: LiftSource,
    val exercises: List<ExerciseOverview>,
    /** For a logged lift: when it started, and the offset it is read at. */
    val doneAtMs: Long? = null,
    val doneOffsetMin: Int? = null,
    /** For a logged lift: the minutes it took, when it recorded any. */
    val minutes: Double? = null,
    /** True for a placeholder (Mark done) with no sets. */
    val stub: Boolean = false,
    /** For a logged lift: the note left on the session. */
    val notes: String? = null,
    /** For a logged lift: its session, to open it. */
    val sessionId: String? = null,
)

/** A run the plan puts on a day. [off] is true when the day is skipped, so the run goes with it. */
data class PlanRun(val plan: RunPlanDay, val logged: Boolean, val off: Boolean = false, /** The logged run's id, to open it. */ val id: String? = null)

/** One day of a planned week: the schedule's own [day] (what Today's strip reads), and what the Plan adds to it. */
data class PlanDay(
    val day: DayPlan,
    /** Whether the weekday is one of the training weekdays, whether or not the day is skipped. */
    val training: Boolean,
    val lift: PlanLift?,
    val run: PlanRun?,
    /** Why the day is off and how that was set; null when it trains. */
    val status: DayStatus?,
    /** The day a shifted lift comes up instead (the next lift day after this one); null when nothing shifts or none is in reach. */
    val movesTo: String?,
    /** The muscle an injury guards on a lift day (at most one): the day still lifts, around it. */
    val injured: List<String>,
    /** The second session of a two-a-day; [lift] is then the first. */
    val secondLift: PlanLift? = null,
) {
    val date: String get() = day.date
}

data class PlanWeekData(
    /** The local day this was laid out for. */
    val today: String,
    /** 0 is this week, 1 next week, -1 last week. */
    val offset: Int,
    val weekStart: String,
    /** The program's name without its `.md`; null when there is none. */
    val programName: String?,
    /** Days in the program's rotation; 0 when there is no program. */
    val dayCount: Int,
    val unit: WeightUnit,
    val days: List<PlanDay>,
    /** Active structured run plan name, week badge and repeat note when one is active. */
    val runPlanName: String? = null,
    val runPlanWeekLabel: String? = null,
    val runPlanNote: String? = null,
    /** How many weeks the program's two-a-days run before they start over; null for a one-a-day program. */
    val twoADayWeeks: Int? = null,
    /** Which week of that block the shown week is, from 0; null when it has no lift day to tell by. */
    val blockWeek: Int? = null,
    /** True when the block's last week is a deload. */
    val deloadLast: Boolean = false,
    /** Metres of the shown week's logged runs, and of its planned ones; both 0 with no run plan. */
    val runDoneM: Double = 0.0,
    val runPlannedM: Double = 0.0,
)

/** The weeks the arrows reach, as offsets from this week: [minOffset] is zero or negative, [maxOffset] zero or more. */
data class PlanBounds(val minOffset: Int, val maxOffset: Int) {
    init {
        require(minOffset <= 0 && maxOffset >= 0) { "this week is always within reach" }
    }
}

class PlanCompute(private val programs: ProgramEngine = ProgramEngine()) {
    /** The weeks to reach: back to the first logged lift or run (at most [MaxWeeksBack]), ahead [MaxWeeksAhead]. */
    fun bounds(input: EngineInput, nowMs: Long, zone: ZoneId): PlanBounds {
        val thisWeek = IsoTime.weekStart(IsoTime.localDateKey(nowMs, IsoTime.offsetMinAt(zone, nowMs)))
        val first = (
            input.liftSessions.map { IsoTime.localDateKey(it.session.startedAtMs, it.session.offsetMin) } +
                input.runs.map { IsoTime.localDateKey(it.startedAtMs, it.offsetMin) }
            ).minOrNull()
        val back = first?.let { ChronoUnit.WEEKS.between(LocalDate.parse(IsoTime.weekStart(it)), LocalDate.parse(thisWeek)).toInt() } ?: 0
        val ahead = maxOf(MaxWeeksAhead, (input.activeRunPlan?.weeks?.size ?: 0).coerceAtMost(20))
        return PlanBounds(-back.coerceIn(0, MaxWeeksBack), ahead)
    }

    /** The week [offset] weeks from the one containing now. */
    fun week(input: EngineInput, nowMs: Long, zone: ZoneId, offset: Int): PlanWeekData {
        val today = IsoTime.localDateKey(nowMs, IsoTime.offsetMinAt(zone, nowMs))
        val weekStart = IsoTime.addDays(IsoTime.weekStart(today), offset * 7L)
        val skips = input.skips.map { it.toModel() }
        val rules = RustDayRules(input.availability, skips)
        val evaluated: EvaluatedProgram? = input.program?.let { programs.evaluate(it.text, it.name, input.settings.unit, input.exerciseData) }
        val dayCount = evaluated?.dayCount ?: 0
        val schedule = Schedule(input.settings.trainingWeekdays.toSet(), dayCount, input.liftSessions.map { it.session }, rules, input.programStart(zone), evaluated?.afternoons.orEmpty())

        val runPlanStatus = input.runPlanStatus(skips, today, weekOffset = offset)
        val effectiveRunPlan = input.effectiveRunPlan(runPlanStatus, planWeek = runPlanStatus?.viewedWeek, weekNote = runPlanStatus?.viewedWeekNote)
        val week = schedule.weekOn(weekStart, today, effectiveRunPlan, input.runs)

        val overviews = HashMap<Int, DayOverview?>()
        val lifted = heldBy(input.program?.id, input.liftSessions)
        fun overview(day: Int, sets: Boolean): DayOverview? =
            if (evaluated == null) null else overviews.getOrPut(day * 2 + if (sets) 1 else 0) { programs.dayOverview(evaluated, day, input.settings.mainLifts, input.settings.unit, sets, lifted)?.roundedTo(input.gym.plates) }

        val days = week.days.map { day ->
            val date = day.date
            val shifts = day.reason?.let { rules.shiftsPlan(it) } ?: false
            // The logged session of [slot]: on a two-a-day each session is found by its own program day, else the day's last one.
            fun loggedOn(slot: Int): LiftSessionWithEntries? {
                if (!day.logged) return null
                if (day.secondDay == null) return schedule.liftedOn(date)?.let { entity -> input.liftSessions.firstOrNull { it.session.id == entity.id } }
                return input.liftSessions.filter {
                    it.session.stage != LiftStage.WARMUP && it.session.programDayIndex == slot && schedule.inProgram(it.session) &&
                        IsoTime.localDateKey(it.session.startedAtMs, it.session.offsetMin) == date
                }.maxByOrNull { it.session.startedAtMs }
            }
            fun liftOf(slot: Int): PlanLift? {
                val logged = loggedOn(slot)
                // A lift from before this program was picked keeps its sets but not a day name: that index is an earlier program's.
                return if (logged != null) {
                    loggedLift(logged, slot, evaluated.takeIf { day.inProgram }, overview(slot, sets = false).takeIf { day.inProgram }, vacation = day.vacation)
                } else {
                    overview(slot, sets = true)?.let { o -> PlanLift(slot, o.dayName, o.mainExerciseName, LiftSource.PLANNED, o.exercises) }
                }
            }
            val programDay = day.programDay.takeIf { day.kind == DayKind.LIFT }
            val lift = programDay?.let(::liftOf)
            val secondLift = day.secondDay?.takeIf { day.kind == DayKind.LIFT }?.let(::liftOf)
            val runDay = effectiveRunPlan.on(day.weekday)
            val ran = if (runDay != null && day.reason == null) input.runs.firstOrNull { IsoTime.localDateKey(it.startedAtMs, it.offsetMin) == date } else null
            val ranOn = ran != null
            PlanDay(
                day = day,
                training = schedule.isTrainingWeekday(date),
                lift = lift,
                run = runDay?.let { PlanRun(it, ranOn, off = day.reason != null, id = ran?.id) },
                status = day.reason?.let { DayStatuses.of(date, input.availability, skips, it, emptyList(), shifts) },
                movesTo = if (shifts && schedule.isTrainingWeekday(date)) nextLiftAfter(schedule, date, today, input) else null,
                injured = if (day.kind == DayKind.LIFT && day.reason == null) QalaCore.injuredOn(date, input.availability, skips) else emptyList(),
                secondLift = secondLift,
            )
        }
        val block = evaluated?.takeIf { it.afternoons.isNotEmpty() }
        val weekSizes = block?.program?.getValue("weeks")?.jsonArray?.map { it.jsonObject.getValue("days").jsonArray.size }.orEmpty()
        val blockWeek = block?.let { b ->
            val first = days.firstNotNullOfOrNull { it.lift?.programDay } ?: return@let null
            var from = 1
            weekSizes.indexOfFirst { size -> (first < from + size).also { from += size } }.takeIf { it >= 0 }
        }
        val deloadLast = block != null && weekSizes.size > 1 &&
            QalaCore.dayName(block.program, weekSizes.dropLast(1).sum() + 1)?.contains("deload", ignoreCase = true) == true
        val dates = days.map { it.date }.toSet()
        val runPlanned = days.sumOf { d -> d.run?.takeIf { !it.off }?.plan?.distanceM ?: 0.0 }
        val runDone = input.runs.filter { IsoTime.localDateKey(it.startedAtMs, it.offsetMin) in dates }.sumOf { it.distanceM }
        val runWeekLabel = runPlanStatus?.viewedWeek?.let { w -> "Week $w of ${runPlanStatus.totalWeeks}" }
        return PlanWeekData(
            today = today,
            offset = offset,
            weekStart = weekStart,
            programName = input.program?.name?.removeSuffix(".md"),
            dayCount = dayCount,
            unit = input.settings.unit,
            days = days,
            runPlanName = input.activeRunPlan?.name,
            runPlanWeekLabel = runWeekLabel,
            runPlanNote = runPlanStatus?.viewedWeekNote,
            twoADayWeeks = weekSizes.size.takeIf { block != null },
            blockWeek = blockWeek,
            deloadLast = deloadLast,
            runDoneM = if (runPlanned > 0) runDone else 0.0,
            runPlannedM = runPlanned,
        )
    }

    /** The first lift day after [date], looking [MaxWeeksAhead] weeks on; null when every one of them is off. */
    private fun nextLiftAfter(schedule: Schedule, date: String, today: String, input: EngineInput): String? {
        var start = IsoTime.weekStart(date)
        repeat(MaxWeeksAhead + 1) {
            schedule.weekOn(start, today, input.runPlan, input.runs).days
                .firstOrNull { it.date > date && it.kind == DayKind.LIFT && !it.vacation }?.let { return it.date }
            start = IsoTime.addDays(start, 7)
        }
        return null
    }

    private fun loggedLift(session: LiftSessionWithEntries, programDay: Int, evaluated: EvaluatedProgram?, names: DayOverview?, vacation: Boolean = false): PlanLift {
        val exercises = session.entries.sortedBy { it.entry.position }.mapNotNull { e ->
            val done = e.sets.filter { it.completed }.sortedBy { it.position }
            val work = done.filter { !it.warmup }.map(::loggedSet)
            val warm = done.filter { it.warmup }.map(::loggedSet)
            if (work.isEmpty() && warm.isEmpty()) {
                null
            } else {
                // On other equipment than the plan's it is another lift; an entry that does not say is taken for the plan's.
                val info = names?.exercises?.firstOrNull { it.exerciseId == e.entry.exerciseId && (e.entry.equipment == null || it.equipment == e.entry.equipment) }
                ExerciseOverview(
                    e.entry.exerciseId,
                    info?.name ?: liftTitle(e.entry.exerciseId, e.entry.equipment) ?: Stats.liftName(e.entry.exerciseId),
                    work,
                    warm,
                    equipment = info?.equipment ?: e.entry.equipment ?: "",
                    step = info?.step,
                )
            }
        }
        return PlanLift(
            programDay = programDay,
            dayName = if (vacation) "Vacation · ${VacationProgram.dayName(programDay)}" else evaluated?.let { QalaCore.dayName(it.program, programDay)?.let(::dayTitle) },
            mainExerciseName = if (vacation) "Bodyweight" else names?.mainExerciseName,
            source = LiftSource.LOGGED,
            sessionId = session.session.id,
            exercises = exercises,
            doneAtMs = session.session.startedAtMs,
            doneOffsetMin = session.session.offsetMin,
            minutes = session.session.minutes,
            stub = session.session.stub,
            notes = session.session.notes?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private fun loggedSet(set: LiftSetEntity) = PlannedSet(
        weight = set.weight.takeIf { it > 0.0 },
        unit = if (set.unit == "kg") WeightUnit.Kg else WeightUnit.Lb,
        reps = set.reps,
        minReps = null,
        amrap = false,
        rpe = set.rpe,
        timerSec = null,
    )
}
