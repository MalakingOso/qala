package com.qala.app.charts

import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.qala.design.Kit
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaText
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * The gym-punk graph and the rows round it (mockups/gym-punk: more.js `graph`, screens.css `.q-graph`, `.q-read`, `.q-dates`, `.q-key`,
 * `.q-cols`). The drawing is 320 wide in the mock's units and scaled to the card, so sizes here are the mock's numbers.
 */

/** One line of a [KitGraph]: [dot] is the radius of the mark on each point, 0 for none. A [dashed] line is a reference and takes no cursor dot. */
class GraphLine(val values: List<Double>, val color: Color, val dot: Float = 0f, val dotColor: Color = color, val dashed: Boolean = false)

/** A dashed plate mark across the graph, its [label] at the left. */
class GraphMark(val value: Double, val label: String, val color: Color)

private const val ViewW = 320f
private const val PlotRight = 312f

/**
 * Lines over the same points, [height] tall in the mock's units, with a cursor on the point [picked]. A tap or a sideways drag moves it
 * ([onPick]); a vertical drag stays the page's. [description] is what TalkBack reads in place of the drawing.
 */
@Composable
fun KitGraph(
    lines: List<GraphLine>,
    height: Int,
    picked: Int,
    onPick: (Int) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    marks: List<GraphMark> = emptyList(),
) {
    val n = lines.firstOrNull()?.values?.size ?: 0
    if (n == 0) return
    val left = if (marks.isEmpty()) 6f else 30f
    val measurer = rememberTextMeasurer()
    val pick by rememberUpdatedState(onPick)
    val labelStyle = KitType.mono(10f, FontWeight.Medium)
    val ink = Qala.colors.fg
    val dim = Qala.colors.fgMuted
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(ViewW / height)
            .semantics { contentDescription = description }
            .pointerInput(n, left) {
                fun at(px: Float): Int {
                    val x = px * ViewW / size.width
                    return if (n == 1) 0 else ((x - left) / (PlotRight - left) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (slop != null) {
                        pick(at(slop.position.x))
                        horizontalDrag(slop.id) { pick(at(it.position.x)); it.consume() }
                    } else if (currentEvent.changes.none { it.pressed }) pick(at(down.position.x))
                }
            },
    ) {
        val k = size.width / ViewW
        val all = lines.flatMap { it.values } + marks.map { it.value }
        val lo = all.min()
        val span = (all.max() - lo).takeIf { it > 0.0 } ?: 1.0
        val pad = span * 0.08
        fun x(i: Int) = left + i * (PlotRight - left) / max(n - 1, 1)
        fun y(v: Double) = (height - 7 - (v - lo + pad) / (span + 2 * pad) * (height - 14)).toFloat()
        val at = picked.coerceIn(0, n - 1)
        scale(k, Offset.Zero) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))
            marks.forEach { drawLine(it.color.copy(alpha = 0.75f), Offset(left - 4f, y(it.value)), Offset(316f, y(it.value)), 1.5f, pathEffect = dash) }
            lines.forEach { line ->
                val path = Path()
                line.values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
                if (line.dashed) {
                    drawPath(path, line.color, style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))))
                } else {
                    drawPath(path, line.color, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                if (line.dot > 0f) line.values.forEachIndexed { i, v -> drawCircle(line.dotColor, line.dot, Offset(x(i), y(v))) }
            }
            drawLine(ink.copy(alpha = 0.45f), Offset(x(at), 3f), Offset(x(at), height - 3f), 1f)
            lines.filterNot { it.dashed }.forEach {
                val point = Offset(x(at), y(it.values[at]))
                drawCircle(Kit.Red, 5.5f, point)
                drawCircle(Color.White, 5.5f, point, style = Stroke(2f))
            }
        }
        marks.forEach {
            val text = measurer.measure(it.label, labelStyle.copy(color = it.color, fontSize = (10f * k).toSp(), lineHeight = TextUnit.Unspecified))
            drawText(text, topLeft = Offset(0f, (y(it.value) + 3.5f) * k - text.firstBaseline))
        }
    }
}

/** `.q-read`: the picked point's name, and each figure with its word before it. [modifier] adds the air above when nothing else gives it. */
@Composable
fun GraphReadOut(name: String, figures: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val c = Qala.colors
    Row(modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        QalaText(name, style = KitType.mono(11.5f, FontWeight.Medium), color = c.fg, maxLines = 1)
        figures.forEach { (word, value) ->
            QalaText(
                buildAnnotatedString {
                    append("$word ")
                    withStyle(SpanStyle(color = c.fg, fontWeight = FontWeight.Medium)) { append(value) }
                },
                style = KitType.mono(11.5f),
                color = c.fgMuted,
                maxLines = 1,
            )
        }
    }
}

/** `.q-dates`: the dates under a graph, set in from the plate marks' numbers when there are some. */
@Composable
fun GraphDates(dates: List<String>, inset: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp, start = if (inset) 24.dp else 0.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        dates.forEach { QalaText(it, style = KitType.mono(9.5f), color = Qala.colors.fgMuted, maxLines = 1) }
    }
}

/** `.q-key`: what the cream line is and what the red one is. */
@Composable
fun GraphKey(cream: String, red: String) {
    val c = Qala.colors
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp, 3.dp).background(c.fg))
        QalaText(cream, style = KitType.mono(11f), color = c.fgMuted, maxLines = 1)
        Box(Modifier.padding(start = 10.dp).size(14.dp, 3.dp).background(Kit.Red))
        QalaText(red, style = KitType.mono(11f), color = c.fgMuted, maxLines = 1)
    }
}

/** `.q-cols`: equal columns, each its figure over a bar and its name under it. The one at [hot] is red. */
@Composable
fun KitColumns(columns: List<Pair<String, Double>>, figure: (Double) -> String, hot: Int = -1) {
    val c = Qala.colors
    val top = columns.maxOfOrNull { it.second }?.takeIf { it > 0.0 } ?: 1.0
    // Every name gets two lines' room, so one that wraps ("Front delts") does not lift its bar off the others' base.
    val nameRoom = with(LocalDensity.current) { (9.5f * 1.25f * 2).sp.toDp() }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        columns.forEachIndexed { i, (name, value) ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                QalaText(figure(value), style = KitType.mono(11f, FontWeight.Medium), color = c.fg, maxLines = 1)
                Box(
                    Modifier
                        .padding(vertical = 3.dp)
                        .fillMaxWidth()
                        .height((8 + 72 * value / top).roundToInt().dp)
                        .background(if (i == hot) Kit.Red else c.fg, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)),
                )
                QalaText(name, Modifier.height(nameRoom), KitType.mono(9.5f, line = 1.25f), c.fgMuted, TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/** `.ledger` rows: a name at one end and its figure at the other, the table form of a chart. */
@Composable
fun LedgerRows(rows: List<Pair<String, String>>) {
    val c = Qala.colors
    rows.forEach { (name, figure) ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QalaText(name, Modifier.weight(1f), KitType.ui(13f), c.fg)
            QalaText(figure, style = KitType.mono(13f, FontWeight.Medium), color = c.fg)
        }
    }
}
