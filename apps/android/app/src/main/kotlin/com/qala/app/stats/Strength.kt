package com.qala.app.stats

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.charts.GraphDates
import com.qala.app.charts.GraphKey
import com.qala.app.charts.GraphLine
import com.qala.app.charts.GraphMark
import com.qala.app.charts.GraphReadOut
import com.qala.app.charts.KitGraph
import com.qala.app.charts.LedgerRows
import com.qala.app.exercise.ExerciseSession
import com.qala.app.plates.LoadedSleeve
import com.qala.app.workout.PlateMath
import com.qala.app.workout.formatWeight
import com.qala.app.workout.unitLabel
import com.qala.data.model.GymSettings
import com.qala.data.model.WeightUnit
import com.qala.design.CapsText
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitFigure
import com.qala.design.KitType
import com.qala.design.Qala
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

/** One session of a lift: its day, the heaviest work set, and what the day was worth as a one-rep max, in the lifter's unit. */
internal data class LiftDay(val date: String, val lifted: Double, val e1rm: Double)

/** How many sessions a strength graph shows. */
internal const val GraphDays = 12

/** The [sessions] that had a weight, as graph days: the engine's e1RM for a session where it has one, else the sets' own. */
internal fun liftDays(sessions: List<ExerciseSession>, observed: Map<String, Double>): List<LiftDay> =
    sessions.mapNotNull { s ->
        val lifted = s.heaviest?.weight ?: return@mapNotNull null
        val e1rm = observed[s.startedAt] ?: s.e1rm ?: return@mapNotNull null
        LiftDay(s.date, lifted, e1rm)
    }

/** A plate mark in pounds: what a lifter calls it, the ink of its gridline, and the plate art it is stamped on. */
internal class PlateMark(val weight: Int, val said: String, val ink: Color, val art: String)

private val PlateMarks = listOf(
    PlateMark(95, "a 25 a side", Color(0xFFE4E6EC), "white"),
    PlateMark(135, "one plate", Color(0xFF36B266), "green"),
    PlateMark(185, "a plate and a 25", Color(0xFFF0BD25), "yellow"),
    PlateMark(225, "two plates", Color(0xFF5B8CF0), "blue"),
    PlateMark(275, "two plates and a 25", Color(0xFF96929C), "charcoal"),
    PlateMark(315, "three plates", Color(0xFFEA5A55), "red"),
    PlateMark(365, "three plates and a 25", Color(0xFF96929C), "charcoal"),
    PlateMark(405, "four plates", Color(0xFFEA5A55), "red"),
)

private val Racks = mapOf(
    "squat" to listOf(135, 185, 225, 275, 315),
    "benchPress" to listOf(95, 135, 185, 225),
    "deadlift" to listOf(225, 275, 315, 365, 405),
    "overheadPress" to listOf(95, 135, 185, 225),
)

/** Whether [lift] has a rack of plate marks. */
internal fun hasRack(lift: String) = lift in Racks

/**
 * The [lift]'s rack for a lifter whose estimate is [now]: the mock's marks, moved up one at a time while the estimate is at or past the
 * top one, so a stronger lifter still has a plate to go for. Null for a lift with none.
 */
internal fun rackFor(lift: String, now: Int): List<PlateMark>? {
    var rack = Racks[lift] ?: return null
    while (now >= rack.last()) rack = rack.drop(1) + (PlateMarks.firstOrNull { it.weight > rack.last() }?.weight ?: break)
    return rack.map { w -> PlateMarks.first { it.weight == w } }
}

/**
 * `.q-strength`: the lift's estimated 1RM, the bar loaded to the day picked on the graph, weight lifted against estimated 1RM with the
 * plate marks for gridlines, and how far the next mark is. [rackLift] is the lift's id when its rack applies (on a barbell, in pounds).
 * [head] goes under the card's title; [table] puts the days in rows in place of the picture.
 */
@Composable
internal fun StrengthCard(
    name: String,
    rackLift: String?,
    days: List<LiftDay>,
    unit: WeightUnit,
    table: Boolean = false,
    /** What sits in the card's header before the figure. */
    action: @Composable () -> Unit = {},
    head: @Composable () -> Unit = {},
) {
    val word = unitLabel(unit)
    val now = days.last().e1rm.roundToInt()
    KitBox("Estimated 1RM", trailing = { action(); KitFigure("$now $word") }) {
        head()
        if (table) {
            LedgerRows(days.asReversed().map { dayLabel(it.date) to "${formatWeight(it.lifted)} $word lifted · ${it.e1rm.roundToInt()}" })
        } else {
            val c = Qala.colors
            var picked by remember(days) { mutableIntStateOf(days.lastIndex) }
            val at = picked.coerceIn(0, days.lastIndex)
            val day = days[at]
            val hasRack = rackLift != null && hasRack(rackLift)
            val next = if (hasRack) PlateMarks.firstOrNull { it.weight > now } else null
            val floor = days.minOf { it.lifted } - 15
            val marks = if (hasRack) PlateMarks.filter { it.weight >= floor && (next == null || it.weight <= next.weight) } else emptyList()
            if (hasRack) Sleeve(day.lifted, days.map { it.lifted }, word)
            GraphReadOut(
                dayLabel(day.date),
                listOf("lifted" to formatWeight(day.lifted), "1RM" to day.e1rm.roundToInt().toString()),
                if (hasRack) Modifier.padding(top = 2.dp) else Modifier,
            )
            KitGraph(
                lines = listOf(GraphLine(days.map { it.lifted }, c.fg), GraphLine(days.map { it.e1rm }, Kit.Red, dot = 2.8f)),
                height = 156,
                picked = at,
                onPick = { picked = it },
                description = "$name estimated one-rep max over ${days.size} ${if (days.size == 1) "session" else "sessions"}, " +
                    "from ${days.first().e1rm.roundToInt()} to $now $word.",
                marks = marks.map { GraphMark(it.weight.toDouble(), it.weight.toString(), it.ink) },
            )
            GraphDates(listOf(0, days.lastIndex / 2, days.lastIndex).distinct().map { dayLabel(days[it].date) }, inset = marks.isNotEmpty())
            GraphKey("Weight lifted", "Estimated 1RM")
            if (next != null) {
                CapsText("${next.weight - now} $word to ${next.said} (${next.weight})", Modifier.padding(top = 8.dp), KitType.title(17, 1.2f), c.fg)
            }
        }
    }
}

/** `.q-sleeve`: the bar loaded to [weight], 96 dp tall. The plates for every day ([weights]) are worked out at once, off the main thread. */
@Composable
private fun Sleeve(weight: Double, weights: List<Double>, word: String) {
    val container = LocalAppContainer.current
    val gym = remember(container) { container.settings.gym }
    val setup = gym.collectAsState(initial = GymSettings()).value.plates
    val sides by produceState(emptyMap<Double, List<Double>>(), weights, setup) {
        value = withContext(container.env.work) { weights.distinct().associateWith { PlateMath.hint(it, setup)?.perSide.orEmpty() } }
    }
    // 248 dp wide from 21 dp in puts the collar and the bar's far end where the mock's 300 px canvas has them; 84 dp draws 96 dp deep.
    LoadedSleeve(
        sides[weight].orEmpty(),
        setup.plates,
        Modifier.padding(start = 21.dp).width(248.dp),
        84.dp,
        description = "Bar loaded to ${formatWeight(weight)} $word",
    )
}
