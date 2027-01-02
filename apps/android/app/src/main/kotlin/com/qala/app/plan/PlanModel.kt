package com.qala.app.plan

import com.qala.app.run.inUnits
import com.qala.app.skip.spanLine
import com.qala.app.today.Cta
import com.qala.app.today.CtaIcon
import com.qala.app.today.Destination
import com.qala.app.today.TodayModel
import com.qala.app.today.dayWord
import com.qala.app.today.effortText
import com.qala.app.today.formatClock
import com.qala.app.today.injuredLine
import com.qala.app.today.label
import com.qala.app.today.plural
import com.qala.app.today.reasonWord
import com.qala.app.today.runSize
import com.qala.app.today.shortDate
import com.qala.app.today.statusCard
import com.qala.app.today.trimNumber
import com.qala.app.today.unitName
import com.qala.app.today.weekdayName
import com.qala.app.workout.PlateMath
import com.qala.data.model.BarLoad
import com.qala.data.model.RunPlanDay
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.plan.LiftSource
import com.qala.data.plan.PlanBounds
import com.qala.data.plan.PlanDay
import com.qala.data.plan.PlanLift
import com.qala.data.plan.PlanWeekData
import com.qala.data.program.ExerciseOverview
import com.qala.data.program.PlannedSet
import com.qala.data.today.DayKind
import com.qala.data.today.StageId
import com.qala.data.today.StatusSpan

/*
 * What the Plan screen shows, as plain data (DESIGN 7.2, DECISIONS U4 and U16). Everything here is a pure function of a
 * [PlanWeekData] (the week, laid out by the data module off the same schedule Today's strip reads) and where the user is
 * looking (a week, a day, a view), so the labels, the day states and the buttons are unit tested on the JVM with no
 * Compose, no Rust and no clock. The composables in PlanScreen add nothing of their own.
 */

/** The three ways to read a lift day: its exercises in a line each, every set, or the warm-ups. */
enum class PlanView(val label: String) {
    Overview("Overview"),
    EverySet("Every set"),
    WarmUp("Warm-up"),
}

/**
 * Where the user is looking: [offset] weeks from this one (0 is this week), the weekday [day] (0 is Monday) and the
 * [view] of it. Moving to another week keeps the weekday, as the web page does.
 */
data class PlanNav(val offset: Int = 0, val day: Int = 0, val view: PlanView = PlanView.Overview) {
    /** The week before, or this one unchanged at the first week [bounds] reach. */
    fun previous(bounds: PlanBounds) = if (offset > bounds.minOffset) copy(offset = offset - 1) else this

    fun next(bounds: PlanBounds) = if (offset < bounds.maxOffset) copy(offset = offset + 1) else this

    /** Back to this week, on today's weekday. */
    fun thisWeek(todayWeekday: Int) = copy(offset = 0, day = todayWeekday.coerceIn(0, 6))

    fun select(weekday: Int) = copy(day = weekday.coerceIn(0, 6))

    fun show(view: PlanView) = copy(view = view)

    /** Brought back inside [bounds], for a record that arrived or went since the state was saved. */
    fun within(bounds: PlanBounds) = copy(offset = offset.coerceIn(bounds.minOffset, bounds.maxOffset))
}

/** The week switcher: its title, the dates under it and whether each arrow has a week to go to. */
class WeekBar(
    val label: String,
    /** "Oct 12 to Oct 18". */
    val range: String,
    val canPrevious: Boolean,
    val canNext: Boolean,
    /** False when the user has moved off this week and "Back to this week" is offered. */
    val onThisWeek: Boolean,
)

/** Where a day stands, which sets how its tab reads. */
enum class TabState { Done, Today, NotLogged, Later, Rest, Skipped }

/** The glyph on a day tab. A skipped day takes its reason's. */
enum class TabGlyph { Check, Lift, Run, Rest }

class DayTab(
    /** "Mon". */
    val name: String,
    /** "12": the day of the month. */
    val date: String,
    val state: TabState,
    val glyph: TabGlyph,
    /** Set on a skipped day. */
    val reason: SkipReason?,
    val selected: Boolean,
    val today: Boolean,
    /** What a screen reader says for the tab: "Monday 12, Day 1, done". */
    val description: String,
    /** Today's two-a-day with the morning lifted and the afternoon to come. */
    val half: Boolean = false,
)

/**
 * A button on the day. [primary] is the ember one: only today's carries it, and only where there is something to start.
 * A done day offers "Review" as a quiet one.
 *
 * TODO: the web page also has "Do this today instead" on a later day (needs a program-day argument Route.Workout does
 * not carry yet) and "Skip this day" / "Undo skip" (the skip sheet is built around today). Neither is built here.
 */
class PlanCta(val label: String, val to: Destination, val icon: CtaIcon, val primary: Boolean = true)

/** On a done day: that session (the card's ids), or History if it has none. */
private val SeeWhatYouDid = PlanCta("Review", Destination.History, CtaIcon.None, primary = false)

/**
 * What Today would do next on today's lift day: the stage the day is on and the live button Today's hero offers for it
 * ("Start" for the check-in, "Start warm-up", "Start workout", "Start run"). Plan's button on today is this one, so the two never
 * disagree about the order: the lift is only offered once check-in and warm-up are done or skipped.
 */
class TodayNext(val stage: StageId, val cta: Cta)

/** Today's next stage and button, read from [TodayModel] itself rather than decided again; null when the day's work is done. */
fun todayNext(model: TodayModel): TodayNext? {
    val stage = model.plan.now ?: return null
    val cta = model.hero(model.nowIndex).cta ?: return null
    return TodayNext(stage, cta)
}

/** One exercise of a lift day: its line for the overview, then every set and every warm-up set for the other views. */
class ExerciseRow(
    val name: String,
    /** "4 × 3, 1 × 3+ @ 150 lb", or "No sets" for an exercise with none. */
    val scheme: String,
    /** "150 lb × 3", one per set. */
    val sets: List<String>,
    val warmups: List<String>,
    /** Each set's load when it is on a bar in pounds, which gets plate faces beside it; null for any other set. */
    val plateLoads: List<BarLoad?> = emptyList(),
    /** The lift, for opening its screen. */
    val exerciseId: String = "",
    val equipment: String? = null,
)

/** The run on a day, as a row beside the exercises. */
class RunRow(val title: String, val line: String, /** The logged run, which the row opens. */ val id: String? = null)

/** A session lifted today: the time on its stamp, and the line its folded exercise list shows. */
class DoneMark(val time: String?, val summary: String)

/** The selected day: what it is, what is on it and what can be done with it. */
class DayCard(
    /** "Wednesday, Oct 14 · today". */
    val eyebrow: String,
    val title: String,
    /** "Bench Press day". */
    val subtitle: String? = null,
    /** "3 exercises · 11 sets". */
    val detail: String? = null,
    /** Set on a skipped day: its reason's glyph leads the card. */
    val reason: SkipReason? = null,
    /** Sentences under the title: what a skip means for the plan, what an injury does, why there is nothing to list. */
    val lines: List<String> = emptyList(),
    /** The note left with a skip, or on the session that was lifted. */
    val note: String? = null,
    val cta: PlanCta? = null,
    /** A line under the button: why it is not Start workout. */
    val ctaNote: String? = null,
    /** The quiet button under it: "Review". */
    val secondary: PlanCta? = null,
    /** True on today: the card carries the shadow. */
    val hero: Boolean = false,
    /** The views on offer; empty when the day has no exercises to read. */
    val views: List<PlanView> = emptyList(),
    val view: PlanView = PlanView.Overview,
    val exercises: List<ExerciseRow> = emptyList(),
    val run: RunRow? = null,
    /** Small print under the exercises. */
    val footnote: String? = null,
    /** The logged lift or run "Review" opens. */
    val sessionId: String? = null,
    val runId: String? = null,
    /** Set once today's lift is logged: the card is stamped and folds its exercises. */
    val done: DoneMark? = null,
)

/** The block's weeks as a bar over the switcher: [current] is the shown week, from 0. */
class BlockBar(val weeks: Int, val current: Int, val deloadLast: Boolean)

/** How far this week has got: "Sets" or "Miles", done against planned. */
class MeterRow(val label: String, val fraction: Float, val text: String)

/** A main lift on a double progression: what it lifts now and where hitting the top reps every week puts it by the last hard week. */
class Climb(val name: String, val weight: String, val target: String, val bars: Int, val lit: Int)

class PlanModel(
    val data: PlanWeekData,
    val nav: PlanNav,
    val bounds: PlanBounds,
    private val use24h: Boolean = false,
    /** Where Today's day stands; null while Today has not loaded, when today has no button. */
    private val todayNext: TodayNext? = null,
) {
    private val today = data.today

    /** The program and its rotation, plus any active structured run plan and its week. */
    val eyebrow: String = listOfNotNull(
        data.programName?.let { name -> "$name · " + (data.twoADayWeeks?.let { "$it-week block, two a day" } ?: "${data.dayCount}-day rotation") },
        data.runPlanName?.let { name -> listOfNotNull(name, data.runPlanWeekLabel).joinToString(" · ") },
    ).joinToString("  /  ").ifEmpty { "No program yet" }

    val week: WeekBar = WeekBar(
        label = weekLabel(data.offset),
        range = "${shortDate(data.weekStart)} to ${shortDate(data.days.last().date)}",
        canPrevious = nav.offset > bounds.minOffset,
        canNext = nav.offset < bounds.maxOffset,
        onThisWeek = nav.offset == 0,
    )

    val block: BlockBar? = data.twoADayWeeks?.takeIf { it > 1 }?.let { weeks -> data.blockWeek?.let { BlockBar(weeks, it, data.deloadLast) } }

    /** Sets and distance so far in this week, against its plan; empty on any other week. */
    val meter: List<MeterRow> = if (data.offset != 0) emptyList() else buildList {
        val lifts = data.days.flatMap { listOfNotNull(it.lift, it.secondLift) }
        fun sets(of: List<PlanLift>) = of.sumOf { l -> l.exercises.sumOf { it.sets.size } }
        val planned = sets(lifts)
        val done = sets(lifts.filter { it.source == LiftSource.LOGGED })
        if (planned > 0) add(MeterRow("Sets", (done.toFloat() / planned).coerceAtMost(1f), "$done of $planned"))
        if (data.runPlannedM > 0) {
            val per = if (data.unit == WeightUnit.Kg) 1000.0 else 1609.344
            fun whole(m: Double) = trimNumber(Math.round(m / per * 10) / 10.0)
            add(MeterRow(if (data.unit == WeightUnit.Kg) "Km" else "Miles", (data.runDoneM / data.runPlannedM).toFloat().coerceAtMost(1f), "${whole(data.runDoneM)} of ${whole(data.runPlannedM)}"))
        }
    }

    /** "Where this block goes": empty past the last hard week, on a past week and for a program with no block. */
    val climbs: List<Climb> = block?.let { bar ->
        val hard = bar.weeks - if (bar.deloadLast) 1 else 0
        val now = bar.current - data.offset
        if (data.offset < 0 || now !in 0 until hard - 1) return@let null
        data.days.mapNotNull { d ->
            val lead = d.lift?.takeIf { it.source == LiftSource.PLANNED || data.offset == 0 }?.exercises?.firstOrNull() ?: return@mapNotNull null
            val step = lead.step ?: return@mapNotNull null
            val weight = lead.sets.mapNotNull { it.weight }.maxOrNull() ?: return@mapNotNull null
            Climb(lead.name, trimNumber(weight), trimNumber(weight + step * (hard - 1 - now)), hard, bar.current.coerceAtMost(hard - 1))
        }.distinctBy { it.name }.take(4)
    }.orEmpty()

    val selectedDay: Int = nav.day.coerceIn(0, data.days.lastIndex)

    /** The selected day's date when + Workout and + Run are offered on it (S58): today, or a day that is over. Null for a day still to come. */
    val addDate: String? = data.days[selectedDay].date.takeIf { it <= today }

    /** The program day the plan is on around the selected date, for the list of days + Workout offers. */
    val nearestProgramDay: Int? = data.days.take(selectedDay + 1).lastOrNull { it.day.programDay != null }?.day?.programDay
        ?: data.days.firstNotNullOfOrNull { it.day.programDay }

    val tabs: List<DayTab> = data.days.mapIndexed { i, d -> tab(d, selected = i == selectedDay) }

    val card: DayCard = card(data.days[selectedDay])

    /** A two-a-day's second session, on a card of its own under [card]. */
    val secondCard: DayCard? = data.days[selectedDay].let { d -> d.secondLift?.takeIf { state(d) != TabState.Skipped }?.let { liftCard(d, it, second = true) } }

    // ---- tabs ----

    private fun state(d: PlanDay): TabState = when {
        d.day.reason != null -> TabState.Skipped
        // A two-a-day with its afternoon still to come stays today's, not done.
        d.day.logged && !(d.date == today && d.secondLift?.source == LiftSource.PLANNED) -> TabState.Done
        d.date == today && d.day.kind != DayKind.REST -> TabState.Today
        d.day.kind == DayKind.REST -> TabState.Rest
        d.date < today -> TabState.NotLogged
        else -> TabState.Later
    }

    private fun tab(d: PlanDay, selected: Boolean): DayTab {
        val state = state(d)
        val glyph = when {
            state == TabState.Done -> TabGlyph.Check
            d.day.kind == DayKind.LIFT -> TabGlyph.Lift
            d.day.kind == DayKind.RUN -> TabGlyph.Run
            else -> TabGlyph.Rest
        }
        val kind = when {
            state == TabState.Skipped -> "skipped, ${reasonWord(d.day.reason!!)}"
            d.day.kind == DayKind.LIFT -> d.lift?.dayName ?: "lift day"
            d.day.kind == DayKind.RUN -> "run day"
            else -> "rest day"
        }
        val half = d.date == today && d.lift?.source == LiftSource.LOGGED && d.secondLift?.source == LiftSource.PLANNED
        val status = when {
            half -> "A.M. done"
            state == TabState.Done -> "done"
            state == TabState.NotLogged -> "not logged"
            d.date == today -> "today"
            else -> null
        }
        return DayTab(
            name = weekdayName(d.date).take(3),
            date = d.date.takeLast(2).trimStart('0'),
            state = state,
            glyph = glyph,
            reason = d.day.reason,
            selected = selected,
            today = d.date == today,
            description = listOfNotNull("${weekdayName(d.date)} ${d.date.takeLast(2).trimStart('0')}", kind, status).joinToString(", "),
            half = half,
        )
    }

    // ---- the day ----

    private fun dayLine(d: PlanDay) = "${weekdayName(d.date)}, ${shortDate(d.date)}"

    private fun card(d: PlanDay): DayCard {
        val state = state(d)
        val isToday = d.date == today
        return when {
            state == TabState.Skipped -> skippedCard(d, isToday)
            d.lift != null -> liftCard(d, d.lift!!, second = false)
            d.day.kind == DayKind.LIFT -> noProgramCard(d, state, isToday)
            d.run != null -> runCard(d, state, isToday)
            else -> restCard(d, isToday)
        }
    }

    /** "Wednesday, Oct 14 · today · done", or the day alone for one that is just ahead. */
    private fun eyebrow(d: PlanDay, state: TabState): String = listOfNotNull(
        dayLine(d),
        if (d.date == today) "today" else null,
        when (state) {
            TabState.Done -> "done"
            TabState.NotLogged -> "not logged"
            TabState.Rest -> "rest day"
            else -> null
        },
    ).joinToString(" · ")

    private fun skippedCard(d: PlanDay, isToday: Boolean): DayCard {
        val status = d.status
        val reason = d.day.reason!!
        val card = status?.let { statusCard(it, today) }
        val shifts = status?.shifts == true
        val eyebrow = "${dayLine(d)} · skipped, ${reasonWord(reason)}" + if (shifts) " · shifts the plan" else ""
        val whenLine = status?.let { st ->
            when (st.span) {
                StatusSpan.OneDay -> if (isToday) "Today only" else "This day only"
                is StatusSpan.Range -> spanLine(st, today)
            }
        }
        val to = d.movesTo
        val moves = when {
            !d.training || !shifts -> null
            to == null -> "The lift moves out until the status ends."
            to > today -> "The lift moves to ${dayWord(today, to)}."
            else -> "The lift moved to ${dayWord(today, to)}."
        }
        return DayCard(
            eyebrow = eyebrow,
            title = card?.head ?: "Skipped",
            subtitle = whenLine,
            reason = reason,
            lines = listOfNotNull(card?.line, moves),
            note = card?.note,
            hero = isToday,
        )
    }

    private fun liftCard(d: PlanDay, lift: PlanLift, second: Boolean): DayCard {
        val isToday = d.date == today
        val twoADay = d.secondLift != null
        val done = lift.source == LiftSource.LOGGED
        val rows = lift.exercises.map { row(it) }
        val views = buildList {
            if (rows.isNotEmpty()) {
                add(PlanView.Overview)
                add(PlanView.EverySet)
                if (lift.exercises.any { it.warmups.isNotEmpty() }) add(PlanView.WarmUp)
            }
        }
        val view = nav.view.takeIf { it in views } ?: PlanView.Overview
        val sets = lift.exercises.sumOf { it.sets.size }
        val minutes = lift.minutes?.let { "${trimNumber(it)} min" }
        val at = if (done) lift.doneAtMs?.let { "Done at ${formatClock(it, lift.doneOffsetMin ?: 0, use24h)}" } else null
        val detail = when {
            done && lift.stub -> listOfNotNull(at, "no sets logged")
            done -> listOfNotNull(at, if (rows.isNotEmpty()) "${plural(rows.size, "exercise")} · ${plural(sets, "set")}" else null, minutes)
            rows.isNotEmpty() -> listOf("${plural(rows.size, "exercise")} · ${plural(sets, "set")}")
            else -> emptyList()
        }.joinToString(" · ").ifEmpty { null }
        // The run sits under the day's last card.
        val run = d.run?.takeIf { !it.off && (second || !twoADay) }
        val (cta, ctaNote) = liftCta(d, isToday, done, second)
        // Each session of a two-a-day says for itself whether it was done.
        val state = when {
            !twoADay -> state(d)
            done -> TabState.Done
            d.date < today -> TabState.NotLogged
            isToday -> TabState.Today
            else -> TabState.Later
        }
        val mark = if (!done || !isToday) null else DoneMark(
            time = lift.doneAtMs?.let { formatClock(it, lift.doneOffsetMin ?: 0, use24h) },
            summary = listOfNotNull(if (lift.stub) "no sets logged" else "${plural(rows.size, "exercise")} · ${plural(sets, "set")}", minutes).joinToString(" · "),
        )
        return DayCard(
            done = mark,
            eyebrow = eyebrow(d, state),
            title = lift.dayName ?: "Lift day",
            subtitle = lift.mainExerciseName?.let { "$it day" },
            detail = detail,
            lines = listOfNotNull(
                d.injured.firstOrNull()?.let { injuredLine(it) },
                if (rows.isEmpty() && !lift.stub) "The program has nothing prescribed for this day." else null,
            ),
            note = lift.notes,
            cta = cta,
            ctaNote = ctaNote,
            secondary = if (done) SeeWhatYouDid else null,
            hero = isToday,
            views = views,
            view = view,
            exercises = rows,
            run = run?.let { runRow(it.plan, it.logged, it.id) },
            sessionId = lift.sessionId,
            footnote = if (!done && rows.isNotEmpty() && d.date > today) "Loads are what the program holds now. They update after each session." else null,
        )
    }

    /** A lift weekday with no program behind it: the day is set, there is just nothing to list. */
    private fun noProgramCard(d: PlanDay, state: TabState, isToday: Boolean): DayCard {
        val run = d.run?.takeIf { !it.off }
        return DayCard(
            eyebrow = eyebrow(d, state),
            title = "Lift day",
            lines = listOf(
                if (data.dayCount > 0) "The program has nothing prescribed for this day."
                else "No program yet. Once one is added, each lift day lists its exercises here.",
            ),
            hero = isToday,
            run = run?.let { runRow(it.plan, it.logged, it.id) },
        )
    }

    private fun runCard(d: PlanDay, state: TabState, isToday: Boolean): DayCard {
        val run = d.run!!
        val p = run.plan.inUnits(data.unit)
        // A run planned by distance says about how long it takes, when the plan knows.
        val about = p.targetSec?.takeIf { it > 0 && !p.isWalkRun }?.let { " (~${it / 60} min)" }.orEmpty()
        val size = runSize(data.unit, p) + about
        val effort = if (p.isWalkRun) "conversational" else effortText(p.zone).lowercase()
        val weekBadge = p.planWeek?.let { w ->
            val tot = p.totalWeeks?.let { " of $it" }.orEmpty()
            listOfNotNull("Week $w$tot", p.weekNote).joinToString(" · ")
        }
        val lines = listOfNotNull(
            p.summary,
            p.fueling,
            p.hybridNote,
        )
        return DayCard(
            eyebrow = eyebrow(d, state),
            title = p.label,
            subtitle = "$size · $effort",
            detail = weekBadge,
            lines = lines,
            cta = runOnlyCta(d, isToday),
            secondary = if (run.logged) SeeWhatYouDid else null,
            hero = isToday,
            footnote = p.paceCaveat,
            runId = run.id,
        )
    }

    private fun restCard(d: PlanDay, isToday: Boolean) = DayCard(
        eyebrow = eyebrow(d, TabState.Rest),
        title = "Rest day",
        lines = listOf("Nothing is planned. Eat well, drink water and take a walk."),
        hero = isToday,
    )

    /**
     * Today's button for a lift card, taken from Today: whatever stage Today is on. With check-in or the warm-up still ahead that is
     * their button and a line says the lift comes after, so Start workout is only offered when Today offers it. A two-a-day's cards
     * each carry the button for their own session. With the lifting done, the run is next when one is planned today, on the day's last
     * card. Any other day has no button.
     */
    private fun liftCta(d: PlanDay, isToday: Boolean, done: Boolean, second: Boolean): Pair<PlanCta?, String?> {
        val next = todayNext
        if (!isToday || next == null) return null to null
        val last = second || d.secondLift == null
        if (next.stage == StageId.RUN) {
            val run = d.run
            return (if (last && run != null && !run.off && !run.logged) next.cta.asPlan() else null) to null
        }
        if (done || second != (next.stage == StageId.SECOND_LIFT)) return null to null
        val lifting = next.stage == StageId.LIFT || next.stage == StageId.SECOND_LIFT
        return next.cta.asPlan() to if (lifting) null else "${next.stage.label} comes before the lift."
    }

    /** A run-only day has no stages on Today, so Start run is its own button, on today while the run is not logged. */
    private fun runOnlyCta(d: PlanDay, isToday: Boolean): PlanCta? {
        val run = d.run ?: return null
        return if (isToday && !run.off && !run.logged) PlanCta("Start run", Destination.Run, CtaIcon.SportShoe) else null
    }

    private fun Cta.asPlan() = PlanCta(label, to, icon)

    private fun runRow(run: RunPlanDay, logged: Boolean, id: String?) = RunRow(
        id = id,
        title = run.label,
        line = listOfNotNull(
            runSize(data.unit, run),
            if (run.isWalkRun) "conversational" else effortText(run.zone).lowercase(),
            run.summary?.let { inUnits(it, data.unit) },
            run.hybridNote,
            if (logged) "done" else null,
        ).joinToString(" · "),
    )

    private fun row(e: ExerciseOverview) = ExerciseRow(
        name = e.name,
        scheme = setScheme(e.sets),
        sets = e.sets.map { setText(it) },
        warmups = e.warmups.map { setText(it) },
        plateLoads = e.sets.map { s -> PlateMath.barOf(s.unit, e.equipment)?.let { bar -> s.weight?.let { BarLoad(bar, it) } } },
        exerciseId = e.exerciseId,
        equipment = e.equipment,
    )
}

/** "This week", "Next week", "Last week", "In 3 weeks", "3 weeks ago". */
fun weekLabel(offset: Int): String = when {
    offset == 0 -> "This week"
    offset == 1 -> "Next week"
    offset == -1 -> "Last week"
    offset > 1 -> "In $offset weeks"
    else -> "${-offset} weeks ago"
}

// ---- sets ----

private fun repsText(s: PlannedSet): String {
    val top = trimNumber(s.reps) + if (s.amrap) "+" else ""
    return s.minReps?.let { "${trimNumber(it)}-$top" } ?: top
}

private fun weightText(weight: Double, unit: WeightUnit) = "${trimNumber(weight)} ${unitName(unit)}"

/** One set on its own line: "150 lb × 3+", or "8 reps" for work with no load. */
fun setText(s: PlannedSet): String = s.weight?.let { "${weightText(it, s.unit)} × ${repsText(s)}" } ?: "${repsText(s)} reps"

/**
 * An exercise's sets in one line: consecutive identical sets run together ("4 × 3, 1 × 3+"), and the weight comes once
 * at the end when every set has the same one, else after each run.
 */
fun setScheme(sets: List<PlannedSet>): String {
    if (sets.isEmpty()) return "No sets"
    val runs = ArrayList<Pair<PlannedSet, Int>>()
    // The target RPE and the rest timer do not make two sets different lines of the scheme.
    for (s in sets.map { it.copy(rpe = null, timerSec = null) }) {
        if (runs.isNotEmpty() && runs.last().first == s) runs[runs.lastIndex] = s to runs.last().second + 1 else runs += s to 1
    }
    val loads = runs.map { it.first.weight to it.first.unit }.distinct()
    val single = loads.size == 1
    val parts = runs.map { (s, n) ->
        val reps = if (s.weight == null && n == 1 && runs.size == 1) "${repsText(s)} reps" else "$n × ${repsText(s)}"
        if (single || s.weight == null) reps else "$reps @ ${weightText(s.weight!!, s.unit)}"
    }
    val tail = loads.singleOrNull()?.let { (w, u) -> w?.let { " @ ${weightText(it, u)}" } }.orEmpty()
    return parts.joinToString(", ") + tail
}
