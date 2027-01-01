package com.qala.app.today

import com.qala.app.run.inUnits
import com.qala.app.workout.PlateMath
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.BarLoad
import com.qala.data.today.DayStage
import com.qala.data.today.StageId
import com.qala.data.today.StageState
import com.qala.data.today.TodayPlan

/* The first card of Today: what it says for each stage of the day, and the button it carries. */

/**
 * The big number of a hero: "112.5 lb × 3+" for the lift's top set, "4.0 mi" for a run. [value] is set in
 * the hero numeral face, [unit] and [times] in the record face.
 */
class HeroFigure(val value: String, val unit: String?, val times: String? = null, val plateLoad: BarLoad? = null) {
    /** What follows the number: "lb × 3+". Empty when there is nothing to say. */
    val unitText: String get() = listOfNotNull(unit, times?.let { "× $it" }).joinToString(" ")
    val text: String get() = listOf(value, unitText).filter { it.isNotEmpty() }.joinToString(" ")
}

/**
 * The first card of Today: the stage being looked at. [cta] stays on a stage that is only being previewed but
 * [ctaEnabled] is then false, so the preview is read-only.
 */
data class Hero(
    val stage: StageId,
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
    /** Everything on today is logged: the title reads in the done teal. */
    val dayDone: Boolean = false,
) {
    /** The line under the title: "Bench Press day · 3 exercises · 11 sets". Empty when there is nothing to say. */
    val meta: String get() = listOfNotNull(subtitle, detail).joinToString(" · ")
}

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
    val done = doneLine(stage, use24h)
    val whole = if (isNow && !resume) dayDoneHero(plan, stage.id, use24h) else null
    val hero = whole ?: when (stage.id) {
        StageId.CHECK_IN -> noProgramPointer(plan, when (stage.state) {
            StageState.DONE -> {
                val base = Hero(
                    stage.id, kicker, "Checked in",
                    lines = listOfNotNull(done, readinessLine(snapshot.readiness, checkedIn = true)),
                )
                vacationHeroOverlay(base, snapshot, vacationAction)
            }
            StageState.SKIPPED -> skipped(stage.id, kicker)
            else -> {
                val base = Hero(
                    stage.id, kicker, "Check-in",
                    lines = listOf(checkInLine(plan)),
                    cta = Cta("Start", Destination.CheckIn, CtaIcon.CircleCheck),
                    ctaEnabled = isNow,
                )
                if (vacationAction != null && vacationAction.doneLine == null && snapshot.vacationTrainingWeekday) {
                    base.copy(note = "${vacationAction.dayName} bodyweight workout available on demand.")
                } else {
                    base
                }
            }
        })

        StageId.WARM_UP -> when (stage.state) {
            StageState.DONE -> Hero(stage.id, kicker, "Warm-up done", lines = listOfNotNull(done))
            StageState.SKIPPED -> skipped(stage.id, kicker)
            else -> if (plan.programDay == null) {
                noProgram(stage.id, kicker, "Warm-up", isNow)
            } else {
                Hero(
                    stage.id, kicker, "Warm-up",
                    subtitle = snapshot.liftHero?.let { "Before ${it.exerciseName.lowercase()} day" },
                    lines = listOf("Get the joints moving, then ramp up to the first working set."),
                    cta = Cta("Start warm-up", Destination.WarmUp, CtaIcon.Flame),
                    ctaEnabled = isNow,
                )
            }
        }

        StageId.LIFT, StageId.SECOND_LIFT -> when (stage.state) {
            StageState.DONE -> Hero(
                stage.id, kicker, "${plan.label(stage.id)} done",
                // The snapshot's hero is the session that is up, which on a two-a-day need not be this one.
                subtitle = snapshot.liftHero?.takeIf { plan.secondDay == null }?.let { "${it.dayName}, ${it.exerciseName.lowercase()} day" },
                lines = listOfNotNull(done),
            )
            StageState.SKIPPED -> Hero(stage.id, kicker, "${plan.label(stage.id)} skipped", lines = listOf("Not logged today. The plan carries on."))
            else -> liftHero(snapshot, plan, stage.id, kicker, isNow)
        }

        StageId.RUN -> when (stage.state) {
            StageState.DONE -> Hero(stage.id, kicker, "Run done", lines = listOfNotNull(done))
            StageState.SKIPPED -> skipped(stage.id, kicker)
            else -> runHero(snapshot, plan, kicker, isNow)
        }
    }
    val open = stage.state == StageState.NOW
    // A half-logged workout is waiting (D34): the Warm-up stage counts as done only once a session is saved, so the button
    // on either stage that is now takes the lifter back into it. While the warm-up is unfinished and no set is logged (the draft
    // holds only the warm-up, S46) it leads back to the warm-up.
    // A finished day offers it too: a workout added after it (Plan's + Workout) would otherwise have no way back from here.
    val resuming = resume && isNow && (stage.state == StageState.DONE ||
        (open && (stage.id == StageId.WARM_UP || stage.id == StageId.LIFT || stage.id == StageId.SECOND_LIFT) && hero.cta != null))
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

/**
 * The end of the day: nothing is left to do and at least one session was logged, so the hero stops talking about the last
 * stage and says the day is done. Null on any other day, a rest day and a day skipped outright among them.
 */
private fun dayDoneHero(plan: TodayPlan, at: StageId, use24h: Boolean): Hero? {
    if (plan.stages.any { it.state != StageState.DONE && it.state != StageState.SKIPPED }) return null
    val sessions = plan.stages.filter { it.id == StageId.LIFT || it.id == StageId.SECOND_LIFT || it.id == StageId.RUN }
    if (sessions.none { it.state == StageState.DONE }) return null
    return Hero(
        at, "", "Day done",
        // One line to a session: what it was, and when it was finished or that it was skipped.
        subtitle = sessions.joinToString("\n") { session ->
            val said = if (session.state == StageState.SKIPPED) "skipped" else {
                session.doneAtMs?.let { "finished at ${formatClock(it, session.doneOffsetMin ?: 0, use24h)}" } ?: "finished"
            }
            "${plan.label(session.id)} – $said"
        },
        dayDone = true,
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

private fun skipped(id: StageId, kicker: String) =
    Hero(id, kicker, "${id.label} skipped", lines = listOf("Not logged today. The plan carries on."))

/** What an injury does to a lift day, in a sentence: the day still lifts, around the muscle. Today's hero and the Plan day say it the same way. */
fun injuredLine(muscle: String): String = "Adjusted around your ${muscleName(muscle)}. Direct work for it is off."

private fun noProgram(id: StageId, kicker: String, title: String, live: Boolean) = Hero(
    id, kicker, title,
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
    if (plan.programDay == null) return noProgram(id, kicker, "Lift", live)
    if (hero == null) {
        return Hero(
            id, kicker, "Lift",
            lines = listOf("The program has nothing prescribed for this day."),
        )
    }
    val top = hero.topSet
    return Hero(
        id, kicker, hero.dayName,
        subtitle = "${hero.exerciseName} day",
        figure = if (top.weight == null) {
            HeroFigure(trimNumber(top.reps), "reps")
        } else {
            // The plates of the top set are drawn next to it when it is on a bar in pounds (and Settings shows plates).
            HeroFigure(trimNumber(top.weight!!), unitName(top.unit), trimNumber(top.reps) + if (top.amrap) "+" else "", plateLoad = PlateMath.barOf(top.unit, hero.equipment)?.let { BarLoad(it, top.weight!!) })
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
            val r = next.plan.inUnits(unit)
            val subtitle = r.planWeek?.let { w ->
                val tot = r.totalWeeks?.let { " of $it" }.orEmpty()
                listOfNotNull(snapshot.activeRunPlanName, "Week $w$tot").joinToString(" · ")
            }
            val figure = timedMinutes(r)?.let { HeroFigure("$it", "min") } ?: HeroFigure(distanceIn(unit, r.distanceM), distanceUnit(unit))
            val lines = listOfNotNull(
                if (r.isWalkRun) r.summary ?: "Conversational pace — you should be able to speak in full sentences." else effortText(r.zone) + ".",
                if (r.isWalkRun) "Conversational pace — talk-test effort, no pace target." else null,
                r.weekNote,
                r.fueling,
                r.hybridNote,
            )
            Hero(
                StageId.RUN, kicker, r.label,
                subtitle = subtitle,
                figure = figure,
                lines = lines,
                cta = cta("Start run"),
                ctaEnabled = live || first,
            )
        }

        next != null -> {
            val r = next.plan
            Hero(
                StageId.RUN, kicker, "No run today",
                lines = listOf("Your next run is ${dayWord(plan.date, next.date)}: ${r.label.lowercase()}, ${runSize(unit, r)}."),
                cta = cta("Start a run"),
                ctaEnabled = live || first,
            )
        }

        else -> Hero(
            StageId.RUN, kicker, "No run planned",
            lines = listOf("Plan a run and it shows here. You can still start one."),
            cta = cta("Start a run"),
            ctaEnabled = live || first,
        )
    }
}
