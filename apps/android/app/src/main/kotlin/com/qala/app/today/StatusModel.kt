package com.qala.app.today

import com.qala.app.skip.spanLine
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.SkipReason
import com.qala.data.program.VacationProgram
import com.qala.data.today.DayStatus
import com.qala.data.today.StatusSpan

/*
 * The status card at the top of Today (DESIGN 7.18, mockups/m4-status-banner.html option B with the "Feeling better?"
 * question inline, option C): what is on today, what it means in a calm sentence, Undo and Change. Plain data, so the
 * copy and the question's rule are unit tested without Compose or Rust. Nothing here counts against anyone: a skipped day
 * is never a miss.
 */

/** The inline "Feeling better?" question, for a sick span from its second day. */
class FeelingBetterAsk(val sickSince: String) {
    /** "You marked yourself sick on Oct 1. Back to training?" */
    val text: String get() = "You marked yourself sick on ${shortDate(sickSince)}. Back to training?"
}

/** On-demand bodyweight workout action shown on the Vacation status card (and Today's hero) when opted in. */
data class VacationAction(
    /** "Full Body A", "Full Body B", or "Full Body C". */
    val dayName: String,
    /** Primary button label ("Start Full Body A", "Resume Full Body A", or "Resume warm-up"); null when done today. */
    val startLabel: String?,
    val startTo: Destination,
    /** Whether to offer the zero-gear "Warm-up" button alongside Start. */
    val showWarmup: Boolean,
    /** Non-null once a vacation workout was logged today ("Done at 2:15 PM."). */
    val doneLine: String?,
)

class StatusCard(
    val reason: SkipReason,
    /** "Sick", "On vacation", "Injured: quads". */
    val head: String,
    /** "Today only", "Until Oct 9", "Since Monday, until you say so". */
    val whenLine: String,
    /** What it means for the plan, in a sentence. */
    val line: String,
    /** The note the user left, if any. */
    val note: String?,
    /** What a screen reader says for Undo, naming what it undoes. */
    val undoDescription: String,
    /** The question, when this is a sick span past its first day. It is still shown only until it is answered this session. */
    val ask: FeelingBetterAsk?,
    /** On-demand bodyweight workout action when on vacation with bodyweight workouts opted in. */
    val vacationWorkout: VacationAction? = null,
)

/** The bodyweight workout offered today: resumed, started or done; null when the vacation has not opted in. */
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

internal fun statusHead(reason: SkipReason, muscle: String?): String = when (reason) {
    SkipReason.Sick -> "Sick"
    SkipReason.Vacation -> "On vacation"
    SkipReason.Break -> "On a break"
    SkipReason.Scheduling -> "Scheduling"
    SkipReason.Injured -> if (muscle != null) "Injured: ${muscleName(muscle)}" else "Injured"
}

internal fun statusSentence(reason: SkipReason, muscle: String?, vacationWorkout: Boolean = false): String = when {
    reason == SkipReason.Sick -> "Resting to get well. The plan shifts out."
    reason == SkipReason.Vacation && vacationWorkout -> "Main plan shifts out. Bodyweight workouts ready on demand."
    reason == SkipReason.Vacation -> "Away from training. The plan shifts out."
    reason == SkipReason.Break -> "Taking a few days off to recover. The plan holds."
    reason == SkipReason.Scheduling -> "Could not fit it in today. The plan holds."
    else -> {
        val which = muscle?.let { "Direct ${muscleName(it)} work" } ?: "Direct work for it"
        "$which is off. Related lifts run at half volume."
    }
}

fun statusCard(status: DayStatus?, today: String, vacation: VacationAction? = null): StatusCard? {
    if (status == null) return null
    val since = status.sickSince
    return StatusCard(
        reason = status.reason,
        head = statusHead(status.reason, status.muscle),
        whenLine = spanLine(status, today),
        line = statusSentence(status.reason, status.muscle, status.vacationWorkout),
        note = status.note,
        undoDescription = when (status.span) {
            StatusSpan.OneDay -> "Undo today's skip, ${reasonWord(status.reason)}"
            is StatusSpan.Range -> "Undo ${reasonWord(status.reason)} status"
        },
        ask = if (since != null && since < today) FeelingBetterAsk(since) else null,
        vacationWorkout = if (status.reason == SkipReason.Vacation && status.vacationWorkout) vacation else null,
    )
}

/**
 * Whether "Feeling better?" shows: only on a sick span's second day or later (day one never asks, the user just said they
 * were sick; a one-day skip never asks) and only until it has been answered once in this session.
 */
fun feelingBetterDue(card: StatusCard?, answeredThisSession: Boolean): Boolean = card?.ask != null && !answeredThisSession
