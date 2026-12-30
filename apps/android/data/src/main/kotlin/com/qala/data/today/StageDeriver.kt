package com.qala.data.today

import com.qala.data.IsoTime
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.LiftStage
import com.qala.data.model.RunPlan
import com.qala.data.model.SkipReason
import com.qala.data.program.VacationProgram

/** The stages of a day, in the order the rail shows them. */
enum class StageId {
    CHECK_IN,
    WARM_UP,
    LIFT,
    /** The afternoon lift of a two-a-day. */
    SECOND_LIFT,
    RUN,
}

/** The state of one stage dot. [SKIPPED] renders as a hollow ring (M3). */
enum class StageState { DONE, NOW, LATER, SKIPPED }

/**
 * One stage of today. For a [StageState.DONE] stage, [doneAtMs] and [doneOffsetMin] are the time of the
 * record that completed it (check-in time, session or run start); later stages carry none.
 */
data class DayStage(
    val id: StageId,
    val state: StageState,
    val doneAtMs: Long? = null,
    val doneOffsetMin: Int? = null,
)

/** Today as the rail and the stage hero read it. */
data class TodayPlan(
    /** Local `YYYY-MM-DD`. */
    val date: String,
    /** True on a lift day: check-in, warm-up (when on), lift, plus run when scheduled today. */
    val liftDay: Boolean,
    /** Why a training weekday is a rest day today (a skip or status), null otherwise. An injury is not one. */
    val skipReason: SkipReason?,
    /** The 1-based LS++ program day to lift now, null on a rest day. On a two-a-day it is the session that is up. */
    val programDay: Int?,
    val stages: List<DayStage>,
    /** The first stage that is not done or skipped; null when the day's work is done. */
    val now: StageId?,
    /** A training weekday with nothing to lift because there is no program, and the hero says so. */
    val noProgram: Boolean = false,
    /** On a two-a-day, the program day of the second session. */
    val secondDay: Int? = null,
) {
    /** True when a run is scheduled today (and today is not skipped), so Run appears on the rail. */
    val hasRun: Boolean get() = stages.any { it.id == StageId.RUN }
}

/** Everything the deriver reads. The caller computes [today] from its clock and zone. */
class TodayInput(
    /** Local `YYYY-MM-DD`. */
    val today: String,
    /** 0 is Monday. */
    val trainingWeekdays: Set<Int>,
    /** Days in the program's rotation; 0 when there is no program. */
    val dayCount: Int,
    val records: DayRecords,
    val rules: DayRules,
    val runPlan: RunPlan = RunPlan(),
    /** "Build a warm-up" in Settings. Off, a lift day has no Warm-up stage at all (D35). */
    val warmupEnabled: Boolean = true,
    /** When the program in use was picked, null when it never was (or no program). See [Schedule]. */
    val programStart: ProgramStart? = null,
    /** The program days that are a second session (S70). */
    val afternoons: Set<Int> = emptySet(),
)

/**
 * Today's kind, day and stages, mirroring `StageState` in `apps/web/src/store/types.ts`
 * (docs/archive/completed.md, M2 as built). Pure: no clock, no storage.
 *
 * - A lift day is a training weekday that is not skipped and has a program to lift (or any day with a lift
 *   already logged, since a logged day stays logged). It includes warm-up (when [TodayInput.warmupEnabled])
 *   and lift. An injury does not skip the day, it trains around the muscle ([offReasonOn]). With no program
 *   a training weekday has no warm-up or lift to do, so it omits them (a "now" parked on a stage nothing can
 *   complete would be a dead end) and [TodayPlan.noProgram] tells the hero why.
 * - The run stage appears if and only if a run is scheduled for today in [TodayInput.runPlan] and today is
 *   not skipped ([offReasonOn] is null) — whether today is also a lift day or not. That gives four shapes:
 *   lift+run (4 stages, or 3 without warm-up), lift-only (3, or 2 without warm-up), run-only (2: check-in,
 *   run), and rest (1: check-in). Recover and wind down were stages until 2026-12-03; see the Roadmap.
 * - A stage is done when a record of its kind exists today. Check-in: a check-in. Warm-up: a warm-up stub,
 *   or a real session (which includes it). Lift: a real session or a lift stub. Run: a run, stub or real.
 * - A check-in, warm-up or lift that is not done while a later one of the three is done was skipped. The run
 *   stands apart: it is done when a run is logged, whenever in the day, and implies nothing about the rest.
 * - A two-a-day has a second lift stage, done by a session logged for its own program day. Any other session counts for the first.
 * - The now stage is the first stage that is neither done nor skipped, so it is null once the day's work is done.
 *
 * A stub record is as good as a real one for all of this.
 */
object StageDeriver {
    fun derive(input: TodayInput): TodayPlan {
        val schedule = Schedule(input.trainingWeekdays, input.dayCount, input.records.liftSessions, input.rules, input.programStart, input.afternoons)
        val date = input.today
        val reason = input.rules.offReasonOn(date)
        val liftedToday = lifts(input, date)
        val trains = schedule.isTrainingWeekday(date) && reason == null
        val liftDay = liftedToday.isNotEmpty() || (trains && input.dayCount > 0)
        val skipReason = if (!liftDay && schedule.isTrainingWeekday(date)) reason else null
        val noProgram = !liftDay && trains

        val runScheduled = input.runPlan.on(IsoTime.weekdayIndex(date)) != null && reason == null

        // A lift logged today names its own day; otherwise the rotation says which one is next.
        val first = if (liftDay) {
            schedule.liftedOn(date)?.takeIf { schedule.inProgram(it) }?.programDayIndex?.let(schedule::opener)
                ?: schedule.pointerAt(date).takeIf { input.dayCount > 0 }
        } else {
            null
        }
        val second = first?.let(schedule::second)

        val ids = buildList {
            add(StageId.CHECK_IN)
            if (liftDay) {
                if (input.warmupEnabled) add(StageId.WARM_UP)
                add(StageId.LIFT)
                if (second != null) add(StageId.SECOND_LIFT)
            }
            if (runScheduled) add(StageId.RUN)
        }

        val done: Map<StageId, Pair<Long, Int>> = buildMap {
            input.records.checkIns.filter { local(it.atMs, it.offsetMin) == date }
                .maxByOrNull { it.atMs }?.let { put(StageId.CHECK_IN, it.atMs to it.offsetMin) }
            if (liftDay) {
                liftedToday.filter { it.stage == LiftStage.WARMUP || it.stage == null }
                    .minByOrNull { it.startedAtMs }?.let { put(StageId.WARM_UP, it.startedAtMs to it.offsetMin) }
                val (afternoon, morning) = liftedToday.filter { it.stage != LiftStage.WARMUP }
                    .partition { second != null && it.programDayIndex == second }
                morning.maxByOrNull { it.startedAtMs }?.let { put(StageId.LIFT, it.startedAtMs to it.offsetMin) }
                afternoon.maxByOrNull { it.startedAtMs }?.let { put(StageId.SECOND_LIFT, it.startedAtMs to it.offsetMin) }
            }
            if (runScheduled) {
                input.records.runs.filter { local(it.startedAtMs, it.offsetMin) == date }
                    .maxByOrNull { it.startedAtMs }?.let { put(StageId.RUN, it.startedAtMs to it.offsetMin) }
            }
        }

        // The run is not part of the chain: it is as often done before the lift as after it, so a run on record
        // says nothing about the stages before it.
        val chain = ids.filterNot { it == StageId.RUN }
        val lastDone = chain.indexOfLast { it in done }
        var nowAssigned: StageId? = null
        val stages = ids.map { id ->
            val record = done[id]
            val state = when {
                record != null -> StageState.DONE
                chain.indexOf(id) in 0 until lastDone -> StageState.SKIPPED
                nowAssigned == null -> StageState.NOW.also { nowAssigned = id }
                else -> StageState.LATER
            }
            DayStage(id, state, record?.first, record?.second)
        }

        val programDay = if (second != null && (StageId.LIFT in done || StageId.SECOND_LIFT in done)) second else first
        return TodayPlan(date, liftDay, skipReason, programDay, stages, nowAssigned, noProgram, second)
    }

    private fun lifts(input: TodayInput, date: String): List<LiftSessionEntity> =
        input.records.liftSessions.filter { it.programId != VacationProgram.ID && local(it.startedAtMs, it.offsetMin) == date }

    private fun local(ms: Long, offsetMin: Int) = IsoTime.localDateKey(ms, offsetMin)
}
