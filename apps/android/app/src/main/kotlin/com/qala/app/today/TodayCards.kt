package com.qala.app.today

import com.qala.app.run.inUnits
import com.qala.data.core.ReadinessSummary
import com.qala.data.core.TrendDirection
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.today.DayKind
import kotlin.math.abs
import kotlin.math.roundToInt

/* The cards under the hero: readiness, the next run, the week and body weight. */

/** A plain card: a label, a title and a few lines, with an optional action. Next run, readiness and body weight. */
class InfoCard(
    val kicker: String,
    val title: String,
    val lines: List<String> = emptyList(),
    val action: Cta? = null,
    /** True when the card is saying there is nothing to show yet. */
    val empty: Boolean = false,
    /** True for a session already lifted: its tile is ringed in the done colour. */
    val done: Boolean = false,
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

    /** What a screen reader says for the day: "Monday, lift day, 40 planned, 38 done". */
    val spoken: String get() = buildString {
        append(dayName)
        append(
            when (kind) {
                DayKind.LIFT -> ", lift day"
                DayKind.RUN -> ", run day"
                else -> ", rest day"
            },
        )
        if (planned > 0 || done > 0) append(", ${loadUnits(planned)} planned, ${loadUnits(done)} done")
        if (reason != null) append(", skipped, ${reasonWord(reason)}")
        if (today) append(", today")
    }
}

class WeekCard(
    val kicker: String,
    val title: String,
    val cells: List<WeekCell>,
    val caption: String?,
    val action: Cta? = null,
    val empty: Boolean = false,
)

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
    val r = next.plan.inUnits(unit)
    return InfoCard(
        kicker = "Next run · ${dayWord(snapshot.date, next.date)}",
        title = "${r.label} · ${runSize(unit, r)}",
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
    val planLine = if (snapshot.status?.shifts == true) "The plan shifts out." else "The plan holds."
    if (planned <= 0.0 && done <= 0.0) {
        val days = cells.filter { it.training }.map { it.dayName.take(3) }
        val off = cells.firstNotNullOfOrNull { it.reason }
        // Every training day is off (a status covers the week): the days are set, they are just skipped, so Settings is no help.
        if (days.isEmpty() && off != null) {
            return WeekCard(
                kicker = "This week",
                title = "Nothing planned",
                cells = cells,
                caption = "This week is skipped (${reasonWord(off)}). $planLine",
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
                it.reason != null -> "Today is skipped (${reasonWord(it.reason)}). $planLine"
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
