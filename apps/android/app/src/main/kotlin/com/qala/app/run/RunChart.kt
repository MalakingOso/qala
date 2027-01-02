package com.qala.app.run

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qala.app.distanceUnit
import com.qala.data.core.ProcessedRun
import com.qala.data.model.WeightUnit
import com.qala.design.CapsText
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitSwitch
import com.qala.design.KitType
import com.qala.design.QalaText
import kotlin.math.roundToInt

/** Pace, heart rate and elevation at one place along the run. */
private class Sample(val distM: Double, val sec: Double, val pace: Double?, val hr: Double?, val ele: Double?)

private const val Samples = 40

/** [Samples] places evenly spaced in distance. The pace is over the stretch to each side, so GPS noise does not jag the line. */
private fun samples(run: ProcessedRun): List<Sample> {
    val secs = movingSecs(run)
    val points = run.points
    val total = points.last().distM
    val at = (0 until Samples).map { i -> points.indexOfFirst { it.distM >= total * i / (Samples - 1) }.takeIf { it >= 0 } ?: points.lastIndex }
    return at.mapIndexed { i, p ->
        val from = at[(i - 1).coerceAtLeast(0)]
        val to = at[(i + 1).coerceAtMost(Samples - 1)]
        val metres = points[to].distM - points[from].distM
        val time = secs[to] - secs[from]
        Sample(points[p].distM, secs[p], (time / metres).takeIf { metres > 1 && time > 0 }, points[p].hr, points[p].ele)
    }
}

/** `.ledger.charts`: the three lines along the run, each on its own scale and read where the finger is; or the table of them. */
@Composable
internal fun RunChartCard(run: ProcessedRun, unit: WeightUnit, said: String) {
    val data = remember(run) { samples(run) }
    var table by rememberSaveable { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(Samples / 2) }
    fun pace(s: Sample) = paceText(s.pace, unit)
    // Right after a run there are no heights yet, and not every run had a strap.
    val title = listOfNotNull("Pace", "heart rate".takeIf { data.any { it.hr != null } }, "elevation".takeIf { data.any { it.ele != null } })
        .let { if (it.size == 3) "${it[0]}, ${it[1]} and ${it[2]}" else it.joinToString(" and ") }
    KitBox(
        title,
        trailing = {
            KitSwitch(
                "Chart", "Table", table,
                { table = !table },
                Modifier.semantics { contentDescription = "Show $title as a ${if (table) "chart" else "table"}" },
            )
        },
    ) {
        if (table) {
            (0..5).map { data[it * (Samples - 1) / 5] }.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween) {
                    QalaText(elapsedText(s.sec), style = KitType.ui(13f), color = Kit.Cream)
                    QalaText(
                        listOfNotNull(pace(s), s.hr?.let { "${it.toInt()} bpm" }, s.ele?.let { heightText(it, unit) }).joinToString(" · "),
                        style = KitType.mono(13f, FontWeight.Medium),
                        color = Kit.Cream,
                    )
                }
            }
        } else {
            Column(Modifier.clearAndSetSemantics { contentDescription = "$title along the run. $said" }) {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    QalaText("${distanceText(data[at].distM, unit)} ${distanceUnit(unit)}", style = KitType.mono(11.5f, FontWeight.Medium), color = Kit.Cream)
                    QalaText("drag to read", style = KitType.mono(11.5f), color = Kit.Sand)
                }
                Panel("Pace", "${pace(data[at])} /${distanceUnit(unit)}", data.map { it.pace }, at, invert = true) { at = it }
                if (data.any { it.hr != null }) Panel("Heart rate", "${data[at].hr?.toInt() ?: "—"} bpm", data.map { it.hr }, at) { at = it }
                if (data.any { it.ele != null }) Panel("Elevation", data[at].ele?.let { heightText(it.toDouble(), unit) } ?: "—", data.map { it.ele }, at) { at = it }
            }
        }
    }
}

/** `.q-panel` and its `.q-graph`, drawn in the mock's 320 by 56 box. A pace line is inverted, so up is faster. */
@Composable
private fun Panel(name: String, value: String, values: List<Double?>, at: Int, invert: Boolean = false, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        CapsText(name, style = KitType.title(11, 1.35f), color = Kit.Sand)
        QalaText(value, style = KitType.mono(13f, FontWeight.Medium), color = Kit.Cream)
    }
    val known = values.filterNotNull()
    val low = known.minOrNull() ?: 0.0
    val range = ((known.maxOrNull() ?: 0.0) - low).takeIf { it > 0 } ?: 1.0
    fun pick(x: Float, width: Int) = onPick(((x / width * 320 - 6) / 306 * (values.size - 1)).roundToInt().coerceIn(0, values.size - 1))
    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(320f / 56f)
            .pointerInput(values) { detectTapGestures { pick(it.x, size.width) } }
            .pointerInput(values) { detectHorizontalDragGestures { change, _ -> pick(change.position.x, size.width) } },
    ) {
        val k = size.width / 320f
        fun x(i: Int) = (6 + 306f * i / (values.size - 1)) * k
        fun y(v: Double): Float {
            val f = ((v - low + range * 0.08) / (range * 1.16)).toFloat()
            return (7 + (if (invert) f else 1 - f) * 42) * k
        }
        val line = Path()
        var drawing = false
        values.forEachIndexed { i, v ->
            if (v == null) return@forEachIndexed
            if (drawing) line.lineTo(x(i), y(v)) else line.moveTo(x(i), y(v))
            drawing = true
        }
        drawPath(line, Kit.Cream, style = Stroke(2.5f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(Kit.Cream.copy(alpha = 0.45f), Offset(x(at), 3 * k), Offset(x(at), size.height - 3 * k), k)
        values[at]?.let {
            val dot = Offset(x(at), y(it))
            drawCircle(Kit.Red, 5.5f * k, dot)
            drawCircle(Color.White, 5.5f * k, dot, style = Stroke(2 * k))
        }
    }
}
