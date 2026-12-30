package com.qala.data.engine

import com.qala.data.IsoTime
import com.qala.data.core.BuildEngineStateRequest
import com.qala.data.core.EngineStateView
import com.qala.data.core.PlannedDay
import com.qala.data.core.QalaCore
import com.qala.data.core.ReadinessSummary
import com.qala.data.core.ReadinessSummaryRequest
import com.qala.data.core.RunLogDto
import com.qala.data.core.RunPlanLogEntry
import com.qala.data.core.RunPlanOutcome
import com.qala.data.core.RunPlanStatus
import com.qala.data.core.RunStepKind
import com.qala.data.core.RunningFlags
import com.qala.data.core.StructuredRunPlan
import com.qala.data.core.WeekLoadRequest
import com.qala.data.core.WeekLoadResult
import com.qala.data.core.WeightTrend
import com.qala.data.core.WeightTrendRequest
import com.qala.data.core.buildEngineState
import com.qala.data.core.evaluateRunPlan
import com.qala.data.core.exerciseMuscles
import com.qala.data.core.injuredOn
import com.qala.data.core.reasonOn
import com.qala.data.core.runningFlags
import com.qala.data.core.shiftsPlan
import com.qala.data.core.readinessSummary
import com.qala.data.core.sessionMuscles
import com.qala.data.core.stateView
import com.qala.data.core.weekLoad
import com.qala.data.core.weightTrend
import com.qala.data.db.BodyWeightEntity
import com.qala.data.db.CheckInEntity
import com.qala.data.db.DaySkipEntity
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.LiftStage
import com.qala.data.db.ProgramEntity
import com.qala.data.db.RunSessionEntity
import com.qala.data.model.Availability
import com.qala.data.model.GymSettings
import com.qala.data.model.RunPlan
import com.qala.data.model.SessionRecord
import com.qala.data.model.SettingsRecord
import com.qala.data.model.toModel
import com.qala.data.model.toRecord
import com.qala.data.model.toRunPlanDay
import com.qala.data.model.WeightUnit
import com.qala.data.program.EvaluatedProgram
import com.qala.data.program.LiftHero
import com.qala.data.program.ProgramEngine
import com.qala.data.program.VacationProgram
import com.qala.data.program.roundedTo
import com.qala.data.today.DayKind
import com.qala.data.today.DayRecords
import com.qala.data.today.DayStatus
import com.qala.data.today.DayStatuses
import com.qala.data.today.NextRun
import com.qala.data.today.ProgramStart
import com.qala.data.today.RustDayRules
import com.qala.data.today.Schedule
import com.qala.data.today.StageDeriver
import com.qala.data.today.TodayInput
import com.qala.data.today.TodayPlan
import com.qala.data.today.WeekPlan
import java.time.ZoneId
import kotlinx.serialization.json.JsonObject

/** Everything the engine snapshot is computed from: live rows and the settings that shape them. */
data class EngineInput(
    val liftSessions: List<LiftSessionWithEntries> = emptyList(),
    val runs: List<RunSessionEntity> = emptyList(),
    val checkIns: List<CheckInEntity> = emptyList(),
    val weights: List<BodyWeightEntity> = emptyList(),
    val skips: List<DaySkipEntity> = emptyList(),
    val availability: Availability = Availability(),
    val settings: SettingsRecord = SettingsRecord(),
    /** Bars, plates and the other gym settings: what prescriptions are rounded to, and whether the warm-up stage exists. */
    val gym: GymSettings = GymSettings(),
    val runPlan: RunPlan = RunPlan(),
    /** Active structured multi-week run plan (Track 1 walk-run or Track 2 10K/Marathon). */
    val activeRunPlan: StructuredRunPlan? = null,
    /** Recorded pass/repeat/pain-exit outcomes keyed by run id. */
    val runPlanOutcomes: Map<String, RunPlanOutcome> = emptyMap(),
    /** LS++ `exerciseData`: the 1RMs percentage weights resolve against. */
    val exerciseData: JsonObject = JsonObject(emptyMap()),
    /** The program in use, null before one is saved. */
    val program: ProgramEntity? = null,
    /** When the program in use was picked (epoch ms), null when it never was: the first by id is then in use from the start. */
    val programSince: Long? = null,
) {
    fun programStart(zone: ZoneId): ProgramStart? = programSince?.let { ProgramStart.at(it, zone) }
}

/** The newest weigh-in: its local day and the weight in kilograms. */
data class LatestWeight(val date: String, val kg: Double)

/**
 * The derived state the Today cards read. It is a cache of history (DECISIONS S8): rebuilt from the records,
 * never written back.
 */
data class EngineSnapshot(
    /** False until the first build finishes. */
    val loaded: Boolean = false,
    val builtAtMs: Long = 0,
    /** The local day this was computed for (`YYYY-MM-DD`). */
    val date: String = "",
    /** The engine state, TS-shaped and whole, for later Rust calls. */
    val state: JsonObject? = null,
    /** The fields of [state] the app reads. */
    val stateView: EngineStateView? = null,
    /** `unknown exercise: <id>` for ids the core does not know. */
    val warnings: List<String> = emptyList(),
    val readiness: ReadinessSummary? = null,
    /** Planned and done load per weekday of the current week, Monday first, in engine load units. */
    val weekLoad: WeekLoadResult? = null,
    /** Null until there are three weigh-in days in the last seven. */
    val weightTrend: WeightTrend? = null,
    val today: TodayPlan? = null,
    val week: WeekPlan? = null,
    val nextRun: NextRun? = null,
    /** The unit the user reads weights in (settings); [weightTrend] and [latestWeight] are in kilograms. */
    val unit: WeightUnit = WeightUnit.Lb,
    /** The newest weigh-in, set even while [weightTrend] is null (it needs three weigh-in days in a week). */
    val latestWeight: LatestWeight? = null,
    /** Today's day heading, main lift and top set; null on a rest day, with no program, or without a usable day. */
    val liftHero: LiftHero? = null,
    /** On a two-a-day whose first session is still ahead, the hero of the second. */
    val secondHero: LiftHero? = null,
    /** Why today is off or adjusted, and how it was set (what the banner, Undo and Change act on); null when nothing covers it. */
    val status: DayStatus? = null,
    /** The muscle an injury guards today (`injured_on`): at most one. The check-in walks them in at soreness 4. */
    val injured: List<String> = emptyList(),
    /** The engine muscle ids today's program day trains (targets, first-seen order); empty on a rest day or with no program. */
    val sessionMuscles: List<String> = emptyList(),
    /** The local day each muscle was last trained in the last two weeks, from real sessions. */
    val lastTrained: Map<String, String> = emptyMap(),
    /** Whether any run is on the plan, so "no next run" can tell a paused plan from an empty one. */
    val hasRunPlan: Boolean = false,
    /** Name of the active structured run plan, if any. */
    val activeRunPlanName: String? = null,
    /** Current week, repeat state, and resolved next run for the active structured run plan. */
    val runPlanStatus: RunPlanStatus? = null,
    /** Running distance-spike / two-week-volume heuristic checks (`NoBaseline` when no history). */
    val runningFlags: RunningFlags? = null,
    /** The records this snapshot was built from, so the Plan screen can lay out any other week on the same footing as Today's. */
    val input: EngineInput? = null,
    /** 1-based next vacation bodyweight day (1..3) when today is an opted-in vacation day; null otherwise. */
    val vacationNextDay: Int? = null,
    /** Latest non-warmup vacation bodyweight session logged today, if any. */
    val vacationDoneToday: LiftSessionEntity? = null,
    /** True when today is one of the lifter's normal training weekdays (used to surface the vacation CTA on Today's hero). */
    val vacationTrainingWeekday: Boolean = false,
    /** Set when the build failed; the other fields are then empty. */
    val error: String? = null,
)

/**
 * The snapshot as a pure function of [EngineInput], the time and the zone: build the engine state, then the
 * readiness summary, planned and done week load and weight trend from it, and today's stages. Rust and JSON
 * work, so call it off the main thread. Nothing here reads a clock or touches storage.
 */
class EngineCompute(private val programs: ProgramEngine = ProgramEngine()) {
    private fun heroOf(evaluated: EvaluatedProgram?, input: EngineInput, day: Int?): LiftHero? {
        if (evaluated == null || input.program == null || day == null) return null
        return programs.liftHero(evaluated, day, input.settings.mainLifts, input.program.name)?.roundedTo(input.gym.plates)
    }

    fun compute(input: EngineInput, nowMs: Long, zone: ZoneId): EngineSnapshot {
        val offset = IsoTime.offsetMinAt(zone, nowMs)
        val today = IsoTime.localDateKey(nowMs, offset)

        val records: List<SessionRecord> = input.liftSessions.map { it.toRecord() } + input.runs.map { it.toRecord() }
        val checkins = input.checkIns.map { it.toRecord() }
        val built = QalaCore.buildEngineState(BuildEngineStateRequest(records, checkins, input.settings))

        val evaluated: EvaluatedProgram? = input.program?.let {
            programs.evaluate(it.text, it.name, input.settings.unit, input.exerciseData)
        }
        val daySkips = input.skips.map { it.toModel() }
        val rules = RustDayRules(input.availability, daySkips)
        val dayCount = evaluated?.dayCount ?: 0
        val afternoons = evaluated?.afternoons.orEmpty()
        val weekdays = input.settings.trainingWeekdays.toSet()
        val dayRecords = DayRecords(input.liftSessions.map { it.session }, input.runs, input.checkIns)

        val start = input.programStart(zone)
        val runPlanStatus = input.activeRunPlan?.let { active ->
            val logEntries = input.runs.map { r ->
                RunPlanLogEntry(
                    id = r.id,
                    date = IsoTime.localDateKey(r.startedAtMs, r.offsetMin),
                    distanceM = r.distanceM,
                    movingSec = r.movingSec ?: r.elapsedSec,
                    stub = r.stub,
                )
            }
            QalaCore.evaluateRunPlan(active, logEntries, daySkips, input.availability, input.runPlanOutcomes, today, 0)
        }
        val effectiveRunPlan = if (input.activeRunPlan != null && runPlanStatus != null) {
            val caveat = when (val ps = input.activeRunPlan.paceSource) {
                is com.qala.data.core.PaceSourceDto.RecentRace -> ps.caveat
                is com.qala.data.core.PaceSourceDto.ComfortablePace -> ps.caveat
                else -> null
            }
            RunPlan(
                runPlanStatus.resolvedDays.map { d ->
                    d.toRunPlanDay(
                        planWeek = runPlanStatus.viewedWeek ?: runPlanStatus.currentWeek,
                        totalWeeks = runPlanStatus.totalWeeks,
                        weekNote = runPlanStatus.viewedWeekNote ?: runPlanStatus.repeatReason,
                        paceCaveat = caveat,
                    )
                },
            )
        } else {
            input.runPlan
        }

        val plan = StageDeriver.derive(TodayInput(today, weekdays, dayCount, dayRecords, rules, effectiveRunPlan, input.gym.warmup.enabled, start, afternoons))
        val schedule = Schedule(weekdays, dayCount, dayRecords.liftSessions, rules, start, afternoons)
        val week = schedule.week(today, effectiveRunPlan, input.runs)

        // Both sessions of a two-a-day train today, whichever one is up.
        val todaysDays = plan.secondDay?.let { listOf(it - 1, it) } ?: listOfNotNull(plan.programDay)
        val todaysExercises = if (evaluated != null) todaysDays.flatMap { programs.usedExercises(evaluated, it) } else emptyList()
        val sessionMuscles = QalaCore.sessionMuscles(todaysExercises.map { it.exerciseId })
        val readiness = QalaCore.readinessSummary(
            ReadinessSummaryRequest(records, checkins, input.settings, IsoTime.format(nowMs, offset), offset, sessionMuscles.ifEmpty { null }),
        )

        val planned = week.days.map { day ->
            when (day.kind) {
                DayKind.LIFT -> {
                    val exercises = if (evaluated != null && day.inProgram) listOfNotNull(day.programDay, day.secondDay).flatMap { programs.planned(evaluated, it) } else emptyList()
                    if (exercises.isEmpty()) PlannedDay.Rest else PlannedDay.Lift(exercises)
                }
                DayKind.RUN -> {
                    val r = day.run!!
                    // Walk-run days carry 0 m target distance; estimate an easy load bar from work seconds only.
                    val loadDistM = if (r.isWalkRun && r.distanceM == 0.0) {
                        val workSec = r.workout?.steps?.filter { it.kind == RunStepKind.Work }?.sumOf { it.seconds ?: 0.0 } ?: 0.0
                        workSec * 2.2
                    } else {
                        r.distanceM
                    }
                    PlannedDay.Run(loadDistM, r.zone)
                }
                DayKind.REST -> PlannedDay.Rest
            }
        }
        val load = QalaCore.weekLoad(WeekLoadRequest(planned, records, input.settings, week.weekStart))
        val trend = QalaCore.weightTrend(WeightTrendRequest(input.weights.map { it.toRecord() }, today))

        val nextRunResolved = runPlanStatus?.nextRun?.let { nr ->
            NextRun(nr.date, nr.day.toRunPlanDay(nr.planWeek, nr.totalWeeks, nr.weekNote, nr.paceCaveat))
        } ?: schedule.nextRun(today, effectiveRunPlan, input.runs)

        val runLogs = input.runs.filter { !it.stub }.map { r ->
            RunLogDto(IsoTime.format(r.startedAtMs, r.offsetMin), r.distanceM, r.movingSec ?: r.elapsedSec, r.descentM ?: 0.0, 0.5)
        }
        val flags = QalaCore.runningFlags(runLogs, nextRunResolved?.plan?.distanceM ?: 0.0, IsoTime.format(nowMs, offset))

        val reason = QalaCore.reasonOn(today, input.availability, daySkips)
        val injured = QalaCore.injuredOn(today, input.availability, daySkips)
        val status = DayStatuses.of(today, input.availability, daySkips, reason, injured, reason?.let { QalaCore.shiftsPlan(it) } ?: false)
        val trained = QalaCore.exerciseMuscles(recentExerciseIds(input.liftSessions, today))
        val vacationDoneToday = dayRecords.liftSessions
            .filter { it.programId == VacationProgram.ID && it.stage != LiftStage.WARMUP && IsoTime.localDateKey(it.startedAtMs, it.offsetMin) == today }
            .maxWithOrNull(compareBy({ it.startedAtMs }, { it.id }))
        val vacationNextDay = if (status?.vacationWorkout == true) Schedule.nextVacationDay(dayRecords.liftSessions, beforeDate = today) else null

        return EngineSnapshot(
            loaded = true,
            builtAtMs = nowMs,
            date = today,
            state = built.state,
            stateView = QalaCore.stateView(built.state),
            warnings = built.warnings,
            readiness = readiness,
            weekLoad = load,
            weightTrend = trend,
            today = plan,
            week = week,
            nextRun = nextRunResolved,
            unit = input.settings.unit,
            latestWeight = input.weights.maxByOrNull { it.date }?.let { LatestWeight(it.date, it.kg) },
            status = status,
            injured = injured,
            sessionMuscles = sessionMuscles,
            lastTrained = lastTrained(input.liftSessions, today, trained),
            hasRunPlan = effectiveRunPlan.days.isNotEmpty() || input.activeRunPlan != null,
            activeRunPlanName = input.activeRunPlan?.name,
            runPlanStatus = runPlanStatus,
            runningFlags = flags,
            input = input,
            vacationNextDay = vacationNextDay,
            vacationDoneToday = vacationDoneToday,
            vacationTrainingWeekday = schedule.isTrainingWeekday(today),
            liftHero = heroOf(evaluated, input, plan.programDay.takeIf { plan.liftDay }),
            secondHero = heroOf(evaluated, input, plan.secondDay.takeIf { it != plan.programDay }),
        )
    }
}
