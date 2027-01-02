package com.qala.app.run

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.qala.app.LocalAppContainer
import com.qala.app.unitMeters
import com.qala.data.IsoTime
import com.qala.data.core.ProcessedRun
import com.qala.data.core.RunOpts
import com.qala.data.db.RunSessionEntity
import com.qala.data.model.WeightUnit
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/* What earlier runs say about this one: the last run to race and compare with, and the best mile. All from saved runs, nothing with none. */

internal class PastRun(val session: RunSessionEntity, val run: ProcessedRun)

/** How far back the last run and "best in 4 weeks" look. */
private const val LookbackDays = 28
private const val DayMs = 86_400_000L

/** The saved runs of the last four weeks that kept a track, newest first. */
@Composable
internal fun rememberPastRuns(unit: WeightUnit): List<PastRun> {
    val container = LocalAppContainer.current
    val past by produceState(emptyList<PastRun>(), unit) {
        value = withContext(container.env.work) {
            val since = container.env.clock.nowMs() - LookbackDays * DayMs
            container.runs.runs.first().asReversed().filter { !it.stub && it.startedAtMs >= since }.mapNotNull { session ->
                replayProcessedRun(container.database.runFixDao(), session.id, RunOpts(splitM = unitMeters(unit)), session.startedAtMs)
                    ?.takeIf { it.points.size >= 2 }?.let { PastRun(session, it) }
            }
        }
    }
    return past
}

/** The fastest whole mile (or kilometre) of [runs]; null with none to beat. */
internal fun bestSplitSec(runs: List<PastRun>, unit: WeightUnit): Double? =
    runs.flatMap { it.run.splits }.filter { it.distM >= unitMeters(unit) * 0.99 }.minOfOrNull { it.sec }

/** Moving seconds at each point: the time since the first, less the pauses in between. */
internal fun movingSecs(run: ProcessedRun): DoubleArray {
    val from = run.points.first().t
    return DoubleArray(run.points.size) { i ->
        val t = run.points[i].t
        t - from - run.paused.sumOf { (minOf(it.endT, t) - maxOf(it.startT, from)).coerceAtLeast(0.0) }
    }
}

private fun part(value: Double, from: Double, to: Double) = if (to > from) (value - from) / (to - from) else 0.0

/** The last run, replayed against this one. [name] says when it was: "last Tuesday". */
internal class Ghost(val name: String, run: ProcessedRun) {
    private val points = run.points
    private val secs = movingSecs(run)
    private val splits = run.splits
    val distanceM = points.last().distM

    /** Moving seconds it took to get [meters] in; null past its end. */
    fun secAt(meters: Double): Double? {
        val i = points.indexOfFirst { it.distM >= meters }
        if (i <= 0) return if (i == 0) secs[0] else null
        return secs[i - 1] + part(meters, points[i - 1].distM, points[i].distM) * (secs[i] - secs[i - 1])
    }

    /** Where it was after [sec] moving seconds; its finish once it is done. */
    fun placeAt(sec: Double): LatLon {
        val i = secs.indexOfFirst { it >= sec }
        if (i <= 0) return points[if (i == 0) 0 else points.lastIndex].let { LatLon(it.lat, it.lon) }
        val a = points[i - 1]
        val b = points[i]
        val f = part(sec, secs[i - 1], secs[i])
        return LatLon(a.lat + f * (b.lat - a.lat), a.lon + f * (b.lon - a.lon))
    }

    /** Seconds per metre of its split [i]; null when it has no such split. */
    fun splitPace(i: Int): Double? = splits.getOrNull(i)?.takeIf { it.distM > 0 }?.let { it.sec / it.distM }
}

private fun ghostName(session: RunSessionEntity, today: String): String {
    val day = LocalDate.parse(IsoTime.localDateKey(session.startedAtMs, session.offsetMin))
    val ago = ChronoUnit.DAYS.between(day, LocalDate.parse(today))
    return when {
        ago <= 0 -> "your last run"
        ago <= 7 -> "last ${day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)}"
        else -> day.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
    }
}

/** The newest of [past] as the run to race, seen from [today]; null with none, or before the engine has a day. */
@Composable
internal fun rememberGhost(past: List<PastRun>, today: String): Ghost? =
    remember(past, today) { past.firstOrNull()?.takeIf { today.isNotEmpty() }?.let { Ghost(ghostName(it.session, today), it.run) } }

/** "0:21 ahead of last Tuesday", from the seconds in hand (negative when behind). */
internal fun ghostText(aheadSec: Double, name: String): String =
    "${elapsedText(abs(aheadSec).roundToInt().toDouble())} ${if (aheadSec >= 0) "ahead of" else "behind"} $name"
