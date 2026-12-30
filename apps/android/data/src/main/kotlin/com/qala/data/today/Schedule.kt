package com.qala.data.today

import com.qala.data.IsoTime
import com.qala.data.core.QalaCore
import com.qala.data.core.reasonOn
import com.qala.data.core.shiftsPlan
import com.qala.data.db.CheckInEntity
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.LiftStage
import com.qala.data.db.RunSessionEntity
import com.qala.data.model.Availability
import com.qala.data.model.DaySkip
import com.qala.data.model.RunPlan
import com.qala.data.model.RunPlanDay
import com.qala.data.model.SkipReason
import com.qala.data.program.VacationProgram
import java.time.ZoneId

/** Why a day is off and whether the plan moves for it: the two availability rules the schedule reads. */
interface DayRules {
    /** The skip reason covering a local `YYYY-MM-DD` day, or null when it trains. A one-day skip wins over the status. */
    fun reasonOn(date: String): SkipReason?

    /** Vacation and sick push the plan out; break, scheduling and injured do not. */
    fun shiftsPlan(reason: SkipReason): Boolean
}

/**
 * The rules as qala-core computes them (`reason_on`, `shifts_plan`). Laying weeks out asks about the same days again and again, and each
 * question sends every skip to Rust, so the answers are kept. Make one for each computation; it is not for sharing between threads.
 */
class RustDayRules(private val availability: Availability, private val skips: List<DaySkip>) : DayRules {
    private val reasons = HashMap<String, SkipReason?>()
    private val shifts = HashMap<SkipReason, Boolean>()

    override fun reasonOn(date: String): SkipReason? {
        // Not getOrPut: most days have no reason, and it asks again for a null.
        if (date !in reasons) reasons[date] = QalaCore.reasonOn(date, availability, skips)
        return reasons[date]
    }

    override fun shiftsPlan(reason: SkipReason): Boolean = shifts.getOrPut(reason) { QalaCore.shiftsPlan(reason) }
}

/**
 * The reason that takes [date] off training, or null when it trains. An injury is not one: it trains around the muscle,
 * so an injured training day is still a lift day (the injured-muscle guard cuts or halves the work that leans on it,
 * DESIGN 7.18). Everything that decides whether a day lifts reads this, not [DayRules.reasonOn].
 */
internal fun DayRules.offReasonOn(date: String): SkipReason? = reasonOn(date)?.takeIf { it != SkipReason.Injured }

/** The logged rows the schedule and the stage deriver read (live rows only: tombstones are filtered upstream). */
class DayRecords(
    val liftSessions: List<LiftSessionEntity> = emptyList(),
    val runs: List<RunSessionEntity> = emptyList(),
    val checkIns: List<CheckInEntity> = emptyList(),
)

/**
 * When the program in use was picked: the instant, and the local day it falls on. A lift logged before it belongs to an
 * earlier program: it still shows as a logged day, but it does not move the rotation.
 */
class ProgramStart(val ms: Long, val date: String) {
    companion object {
        fun at(ms: Long, zone: ZoneId) = ProgramStart(ms, IsoTime.localDateKey(ms, IsoTime.offsetMinAt(zone, ms)))
    }
}

/** What a calendar day holds in the plan. */
enum class DayKind { LIFT, RUN, REST }

/** One day of the planned week. [programDay] is the 1-based LS++ day on a lift day; [reason] why an otherwise planned day is off. */
data class DayPlan(
    val date: String,
    /** 0 is Monday. */
    val weekday: Int,
    val kind: DayKind,
    val programDay: Int?,
    val run: RunPlanDay?,
    val reason: SkipReason?,
    /** True when the day's lift or run is already logged. */
    val logged: Boolean,
    /** False for a lift logged before the program in use was picked: its day index belongs to the earlier program. */
    val inProgram: Boolean = true,
    /** True when the logged lift came from the built-in vacation bodyweight routine rather than the active program. */
    val vacation: Boolean = false,
    /** On a two-a-day, the program day of the second session; [programDay] is then the first. */
    val secondDay: Int? = null,
)

class WeekPlan(val weekStart: String, val days: List<DayPlan>) {
    fun on(date: String): DayPlan? = days.firstOrNull { it.date == date }
}

/**
 * The calendar side of the program (docs/archive/completed.md, M2 as built).
 *
 * The program rotates over `dayCount` days. The day after a logged lift is `last % dayCount + 1`, and a
 * lift that is never logged is simply done again (a miss is not a skip, nothing moves). Skips move the plan
 * by [DayRules.shiftsPlan]: a vacation or sick day pushes the lift out, so the next training day takes the
 * same program day; a break or scheduling day on a training weekday spends its slot, so the rotation moves
 * one day on without a session. An injured day is a lift day (see [offReasonOn]): the lift runs around the
 * muscle and the rotation moves on as usual. A lift logged on a day wins over any skip that covers it.
 *
 * Stub records count like real ones for sequencing, except a warm-up stub: the warm-up is not the lift.
 *
 * With a [start] (the program was picked on that day), only lifts at or after it count for the rotation, and days before
 * it plan no lift. The first lift is anchored to the week: the program's first day goes on the first training weekday on
 * or after [start], and the following days on the training weekdays after it, as if the week had begun on its Monday. Picking
 * a three-day plan on a Tuesday, with Monday, Wednesday and Friday as the training days, makes Wednesday its second day.
 * With no start nothing changes: day 1 until a lift is logged.
 *
 * [afternoons] are the program days that are a second session (S70): the rotation steps over them, so a training day holds its
 * first session and its afternoon, and logging either one uses the day up.
 */
class Schedule(
    private val trainingWeekdays: Set<Int>,
    private val dayCount: Int,
    lifts: List<LiftSessionEntity>,
    private val rules: DayRules,
    private val start: ProgramStart? = null,
    private val afternoons: Set<Int> = emptySet(),
) {
    /** A lift that advances the rotation, with its local date. */
    private class Lifted(val date: String, val day: Int?)

    /** The logged lifts, oldest first; a warm-up alone is not one. */
    private val logged = lifts.filter { it.stage != LiftStage.WARMUP }.sortedWith(compareBy({ it.startedAtMs }, { it.id }))

    private val lastByDate: Map<String, LiftSessionEntity> = logged.associateBy { IsoTime.localDateKey(it.startedAtMs, it.offsetMin) }

    private val sequencing: List<Lifted> = logged.filter(::inProgram)
        .map { Lifted(IsoTime.localDateKey(it.startedAtMs, it.offsetMin), it.programDayIndex) }

    fun isTrainingWeekday(date: String) = IsoTime.weekdayIndex(date) in trainingWeekdays

    /** False for a lift logged before the program in use was picked, or for a vacation bodyweight session. */
    fun inProgram(lift: LiftSessionEntity) =
        lift.programId != VacationProgram.ID && (start == null || lift.startedAtMs >= start.ms)

    /** The day the program's first lift is planned on and the program day it takes, once a [start] is known. */
    private class Anchor(val date: String, val day: Int)

    private val anchor: Anchor? = start?.let { s ->
        val weekdays = trainingWeekdays.sorted()
        if (weekdays.isEmpty()) {
            Anchor(s.date, 1)
        } else {
            val weekday = IsoTime.weekdayIndex(s.date)
            val next = weekdays.indexOfFirst { it >= weekday }
            val ahead = if (next >= 0) weekdays[next] - weekday else 7 - weekday + weekdays.first()
            Anchor(IsoTime.addDays(s.date, ahead.toLong()), advance(1, next.coerceAtLeast(0)))
        }
    }

    /** The first session of the training day after the one [day] belongs to. */
    fun after(day: Int): Int {
        if (dayCount <= 0) return 1
        val next = day % dayCount + 1
        return if (next in afternoons) next % dayCount + 1 else next
    }

    /** [day] moved on by [steps] training days of the rotation. */
    private fun advance(day: Int, steps: Int): Int = (0 until steps).fold(day) { d, _ -> after(d) }

    /** The first session of the training day [day] belongs to: [day] itself unless it is an afternoon. */
    fun opener(day: Int): Int = if (day in afternoons) day - 1 else day

    /** The second session of the training day [first] opens, null when it has one. */
    fun second(first: Int): Int? = (first + 1).takeIf { it in afternoons }

    /** The lift logged on a local date, the last one when there are several. */
    fun liftedOn(date: String): LiftSessionEntity? = lastByDate[date]

    /** Slots of training weekdays strictly between two dates that a non-shifting skip spent. */
    private fun spentSlots(afterDate: String, beforeDate: String): Int {
        var spent = 0
        var d = IsoTime.addDays(afterDate, 1)
        while (d < beforeDate) {
            if (isTrainingWeekday(d)) {
                val reason = rules.offReasonOn(d)
                if (reason != null && !rules.shiftsPlan(reason)) spent += 1
            }
            d = IsoTime.addDays(d, 1)
        }
        return spent
    }

    /**
     * The program day a lift on [date] would be, from what was logged before that date: the day after the
     * last logged lift, moved on by the slots skipped since. Day 1 before anything is logged, or the anchor's day when the
     * program has a start.
     */
    fun pointerAt(date: String): Int {
        val last = sequencing.lastOrNull { it.date < date && it.day != null }
        if (last != null) return advance(after(last.day!!), spentSlots(last.date, date))
        val first = anchor ?: return 1
        return advance(first.day, spentSlots(IsoTime.addDays(first.date, -1), date))
    }

    /** The seven days of the week that contains [today], Monday first. */
    fun week(today: String, runPlan: RunPlan, runs: List<RunSessionEntity>): WeekPlan {
        val weekStart = IsoTime.weekStart(today)
        return build(weekStart, today, pointerAt(weekStart), runPlan, runs).week
    }

    /**
     * The week that starts on [weekStart] (a Monday), as it stands on [today], for any week: this one is exactly
     * [week]; an earlier one is what the records say (a logged day is logged, a day with nothing logged was missed and
     * its lift comes round again); a later one is projected forward from this week, every day carried out as planned,
     * so its first lift is the program day after the last one this week plans. Skips apply as everywhere else: a
     * shifting one leaves the pointer where it is, a non-shifting one spends its slot.
     */
    fun weekOn(weekStart: String, today: String, runPlan: RunPlan, runs: List<RunSessionEntity>): WeekPlan {
        val target = IsoTime.weekStart(weekStart)
        val thisWeek = IsoTime.weekStart(today)
        if (target <= thisWeek) return build(target, today, pointerAt(target), runPlan, runs).week
        var built = build(thisWeek, today, pointerAt(thisWeek), runPlan, runs)
        var start = thisWeek
        while (start < target) {
            start = IsoTime.addDays(start, 7)
            built = build(start, today, built.pointerAfter, runPlan, runs)
        }
        return built.week
    }

    /** A built week and the program day the next training day after it would take. */
    private class Built(val week: WeekPlan, val pointerAfter: Int)

    private fun build(weekStart: String, today: String, startPointer: Int, runPlan: RunPlan, runs: List<RunSessionEntity>): Built {
        var pointer = startPointer
        val runDates = runs.mapTo(HashSet()) { IsoTime.localDateKey(it.startedAtMs, it.offsetMin) }
        val days = (0..6).map { i ->
            val date = IsoTime.addDays(weekStart, i.toLong())
            val lifted = liftedOn(date)
            val reason = rules.offReasonOn(date)
            val runDay = runPlan.on(i)
            // A day before the program was picked plans no lift.
            val trains = isTrainingWeekday(date) && (start == null || date >= start.date)
            when {
                lifted != null -> {
                    val ours = inProgram(lifted)
                    val isVacation = lifted.programId == VacationProgram.ID
                    val day = lifted.programDayIndex ?: pointer
                    if (ours && lifted.programDayIndex != null) pointer = after(day)
                    val first = if (ours) opener(day) else lifted.programDayIndex
                    DayPlan(date, i, DayKind.LIFT, first, null, null, logged = true, inProgram = ours, vacation = isVacation, secondDay = first?.takeIf { ours }?.let(::second))
                }
                trains && reason == null -> {
                    val day = pointer
                    // A past training day with nothing logged was missed: the lift repeats. Today and later advance.
                    if (date >= today) pointer = after(day)
                    DayPlan(date, i, DayKind.LIFT, day, null, null, logged = false, secondDay = second(day))
                }
                trains -> {
                    // Skipped: a shifting reason moves the lift out, a non-shifting one spends the slot.
                    if (!rules.shiftsPlan(reason!!)) pointer = after(pointer)
                    DayPlan(date, i, DayKind.REST, null, null, reason, logged = false)
                }
                runDay != null && reason == null -> DayPlan(date, i, DayKind.RUN, null, runDay, null, logged = date in runDates)
                else -> DayPlan(date, i, DayKind.REST, null, null, reason, logged = false)
            }
        }
        return Built(WeekPlan(weekStart, days), pointer)
    }

    /**
     * The next planned run from [today] on: today counts until a run is logged for it. Null when the plan has
     * no run days or every one of the next 14 days is skipped.
     */
    fun nextRun(today: String, runPlan: RunPlan, runs: List<RunSessionEntity>): NextRun? {
        for (offset in 0L..13L) {
            val date = IsoTime.addDays(today, offset)
            val plan = runPlan.on(IsoTime.weekdayIndex(date)) ?: continue
            if (rules.offReasonOn(date) != null) continue
            val ranOn = runs.any { IsoTime.localDateKey(it.startedAtMs, it.offsetMin) == date }
            if (ranOn) continue
            return NextRun(date, plan)
        }
        return null
    }

    companion object {
        /**
         * Next 1-based vacation bodyweight day (`1..VacationProgram.DAY_COUNT`), alternating after the last logged
         * non-warmup vacation session. When [beforeDate] is set, only sessions strictly before that local date count.
         */
        fun nextVacationDay(lifts: List<LiftSessionEntity>, beforeDate: String? = null): Int {
            val last = lifts
                .filter { it.programId == VacationProgram.ID && it.stage != LiftStage.WARMUP && it.programDayIndex != null }
                .filter { beforeDate == null || IsoTime.localDateKey(it.startedAtMs, it.offsetMin) < beforeDate }
                .maxWithOrNull(compareBy({ it.startedAtMs }, { it.id }))
            val prev = last?.programDayIndex ?: return 1
            return prev % VacationProgram.DAY_COUNT + 1
        }
    }
}

/** The next run on the plan and the local day it falls on. */
data class NextRun(val date: String, val plan: RunPlanDay)
