package com.qala.app.charts

import com.qala.app.run.heightText
import com.qala.design.KitSwitch
import com.qala.design.kitCard
import com.qala.design.OnCard
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.run.paceText
import com.qala.data.core.RunPoint
import com.qala.data.model.WeightUnit
import com.qala.design.GlassCard
import com.qala.design.Kit
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaShadow
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash
import com.qala.design.glassInk
import com.qala.design.glassMuted
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The charts the run screens and Session complete use (DECISIONS S10, S51), all on Canvas over a night ground, plus today's readiness
 * ring. The graphs of Progress, Body and a lift's page are in KitGraph.kt.
 */

/** Entries the text measurer keeps; the default 8 is fewer than a chart draws, so every frame would measure again. */
private const val MeasureCache = 64

private val Teal = Wash.Teal
private val Ember = Wash.ChartEmber

private fun white(alpha: Float = 1f) = Color.White.copy(alpha = alpha)

/** Chart text in the mono face, white at [alpha]: [Wash.ChartLabel] resized. */
private fun mono(size: Float, alpha: Float = 0.7f, weight: FontWeight = FontWeight.Normal) =
    Wash.ChartLabel.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = weight, color = white(alpha))

/** Chart text in the UI face (a name under a point or a bar), white at [alpha]. */
private fun sans(size: Float, alpha: Float = 1f, weight: FontWeight = FontWeight.SemiBold) =
    QalaType.tabLabel.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = weight, color = white(alpha))

/** [QalaText] in the colour the style carries, so the theme's ink never leaks into a chart. */
@Composable
private fun ChartText(text: String, style: TextStyle, modifier: Modifier = Modifier) =
    QalaText(text, modifier, style, style.color, maxLines = 1)

/** Draws [s] with its baseline at ([x], [y]) in board units, outside any scale so the type stays crisp, and returns its width in them. [at] is where x falls along the text: 0 start, 0.5 middle, 1 end. */
private fun DrawScope.label(m: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle, at: Float = 0.5f): Float {
    val r = m.measure(s, style, softWrap = false, maxLines = 1)
    val w = r.size.width / density
    drawText(r, topLeft = Offset((x - at * w) * density, y * density - r.firstBaseline))
    return w
}

private fun DrawScope.textWidth(m: TextMeasurer, s: String, style: TextStyle) = m.measure(s, style, softWrap = false, maxLines = 1).size.width / density

/** Where a label centred on [x] and [width] wide sits inside 0 to [w] with 2 to spare: its anchor x, and how far along it that is. */
private fun clampLabel(x: Float, width: Float, w: Float): Pair<Float, Float> = when {
    x - width / 2 < 2f -> 2f to 0f
    x + width / 2 > w - 2f -> (w - 2f) to 1f
    else -> x to 0.5f
}

/** A number to one decimal, without a trailing ".0". */
private fun num(v: Double): String = (Math.round(v * 10) / 10.0).let { if (it == floor(it)) it.toLong().toString() else it.toString() }

// ---- the card ----

/** What a [ChartCard] sits on: its own night card, a glass card (the chart in the night panel), or straight on the wash. */
enum class ChartSurface { Night, Glass, Wash }

private val NightShadow = QalaShadow(dx = 2.dp, dy = 4.dp, color = Color.Black.copy(alpha = 0.3f), ringWidth = 0.dp, ringColor = Color.Transparent)
private val MetaStyle = QalaType.body.copy(fontSize = 12.sp, lineHeight = 16.sp)

/**
 * A chart on a [surface]. [summary] is what TalkBack reads for the chart; [table] is the same numbers as rows, shown by the Table
 * button. [meta] is a quiet line under the title (the unit, the span). Night is the chart's own dark card with an upper-case
 * title; Glass is a glass card with a sentence-case title and the chart in its flush night panel; Wash draws the chart straight on
 * the wash under a white kicker. The table reads white on night and on the wash, and in ink on glass.
 */
@Composable
fun ChartCard(
    title: String,
    summary: String,
    table: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    surface: ChartSurface = ChartSurface.Night,
    meta: String? = null,
    chart: @Composable () -> Unit,
) {
    var asTable by remember { mutableStateOf(false) }
    val glass = surface == ChartSurface.Glass
    val ink = if (glass) glassInk() else Color.White
    val muted = if (glass) glassMuted() else white(0.72f)
    val chartBox: @Composable () -> Unit = { Box(Modifier.clearAndSetSemantics { contentDescription = summary }) { chart() } }
    if (glass) {
        GlassCard(
            modifier,
            header = {
                Column(Modifier.weight(1f)) {
                    QalaText(title, style = QalaType.cardTitle, color = ink)
                    if (meta != null) QalaText(meta, style = MetaStyle, color = muted)
                }
                TableToggle(title, asTable, ink) { asTable = !asTable }
            },
            body = if (asTable) { { TableRows(table, muted, ink) } } else null,
            panel = if (asTable) null else { { chartBox() } },
        )
    } else {
        OnCard {
            Column(modifier.fillMaxWidth().kitCard().padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        QalaText(title.uppercase(), style = QalaType.groupLabel, color = white(0.88f))
                        if (meta != null) QalaText(meta, style = MetaStyle, color = white(0.72f))
                    }
                    TableToggle(title, asTable, Color.White) { asTable = !asTable }
                }
                Box(Modifier.padding(top = 8.dp)) { if (asTable) TableRows(table, white(0.72f), Color.White) else chartBox() }
            }
        }
    }
}

@Composable
private fun TableToggle(title: String, asTable: Boolean, color: Color, onClick: () -> Unit) {
    val said = if (asTable) "Show $title as a chart" else "Show $title as a table"
    KitSwitch("Chart", "Table", asTable, onClick, Modifier.semantics { contentDescription = said }, color)
}

@Composable
private fun TableRows(rows: List<Pair<String, String>>, label: Color, value: Color) {
    Column(Modifier.fillMaxWidth()) {
        rows.forEach { (l, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                QalaText(l, style = QalaType.log, color = label)
                QalaText(v, style = QalaType.log, color = value)
            }
        }
    }
}

// ---- the bars ----

/**
 * Bars over [values] from one baseline, named by [labels]: rounded at the top, the value on the cap in mono, every bar named under
 * it. [highlightLast] makes the latest bar ember (this week among the weeks) and the rest teal.
 */
@Composable
fun ColumnChart(values: List<Double>, labels: List<String>, modifier: Modifier = Modifier, highlightLast: Boolean = false) {
    val measurer = rememberTextMeasurer(MeasureCache)
    Canvas(modifier.fillMaxWidth().height(140.dp)) {
        val n = values.size
        val w = size.width / density
        val h = size.height / density
        val yb = h - 26f
        val yt = 24f
        if (n == 0 || yb <= yt) return@Canvas
        val slot = (w - 28f) / n
        val bw = (slot - 10f).coerceIn(2f, 24f)
        val top = values.max().takeIf { it > 0.0 } ?: 1.0
        fun cx(i: Int) = 14f + slot * (i + 0.5f)
        fun bh(i: Int) = if (values[i] > 0.0) max(4f, (values[i] / top * (yb - yt)).toFloat()) else 0f
        fun current(i: Int) = highlightLast && i == n - 1

        scale(density, Offset.Zero) {
            drawLine(white(0.28f), Offset(6f, yb), Offset(w - 6f, yb), strokeWidth = 1f)
            for (i in 0 until n) {
                val height = bh(i)
                if (height <= 0f) continue
                val r = CornerRadius(min(4f, height / 2))
                val bar = Path().apply { addRoundRect(RoundRect(cx(i) - bw / 2, yb - height, cx(i) + bw / 2, yb, topLeftCornerRadius = r, topRightCornerRadius = r)) }
                drawPath(bar, if (current(i)) Ember else Teal)
            }
        }

        for (i in 0 until n) {
            label(measurer, num(values[i]), cx(i), yb - bh(i) - 6f, if (current(i)) mono(10f, 1f, FontWeight.Medium) else mono(10f, 0.88f))
            val name = labels.getOrNull(i) ?: continue
            label(measurer, name, cx(i), yb + 15f, sans(if (n > 6) 9.5f else 10f, if (current(i)) 1f else 0.85f, if (current(i)) FontWeight.Bold else FontWeight.SemiBold))
        }
    }
}

// ---- the rings ----

/** One slice of a [Donut]: its [value] sets the arc, [detail] is what the legend says beside its [label]. */
data class DonutSlice(val label: String, val value: Double, val color: Color, val detail: String)

private const val RingGap = 4f

/**
 * A segmented ring cut into [slices] by their values, from 12 o'clock, with [centre] (the total) and [caption] in the middle and a
 * legend beside it. The arcs have butt ends and a 4 degree gap between them. A slice of nothing is left out of the ring and the
 * legend. The slices carry their own colours, so a missing one never shifts the others'.
 */
@Composable
fun Donut(slices: List<DonutSlice>, centre: String, caption: String, modifier: Modifier = Modifier) {
    val shown = slices.filter { it.value > 0 }
    val total = shown.sumOf { it.value }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 16.dp.toPx()
                val topLeft = Offset(stroke / 2, stroke / 2)
                val arc = Size(size.width - stroke, size.height - stroke)
                if (total <= 0.0) {
                    drawArc(white(0.22f), 0f, 360f, false, topLeft, arc, style = Stroke(stroke))
                } else {
                    var start = -90f
                    shown.forEach { slice ->
                        val sweep = (slice.value / total * 360.0).toFloat()
                        if (sweep > RingGap) drawArc(slice.color, start + RingGap / 2, sweep - RingGap, false, topLeft, arc, style = Stroke(stroke))
                        start += sweep
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val fs = if (centre.length > 5) 22.sp else 26.sp
                ChartText(centre, QalaType.figure.copy(fontSize = fs, lineHeight = fs * 1.1f, color = Color.White))
                ChartText(caption, mono(9f))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            shown.forEach { slice ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.padding(top = 3.dp).size(10.dp).background(slice.color, CircleShape))
                    Column {
                        ChartText(slice.label, sans(11f))
                        ChartText(slice.detail, mono(10f))
                    }
                }
            }
        }
    }
}

/** `.q-ring`: today's readiness, 0 to 100. A red arc from 12 o'clock on a faint track, and a tick across it at the 28-day [average]. */
@Composable
fun ReadinessRing(score: Int?, modifier: Modifier = Modifier, average: Int? = null) {
    val description = when {
        score == null -> "Readiness is not known yet"
        average == null -> "Readiness $score of 100"
        else -> "Readiness $score of 100, with a tick at the 28-day average $average"
    }
    val c = Qala.colors
    Box(modifier.size(148.dp).clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val half = size.minDimension / 2
            val width = 14.5.dp.toPx()
            val topLeft = Offset(width / 2, width / 2)
            val arc = Size(2 * half - width, 2 * half - width)
            drawArc(c.fg.copy(alpha = 0.18f), 0f, 360f, false, topLeft, arc, style = Stroke(width))
            if (score != null) drawArc(Kit.Red, -90f, 360f * score.coerceIn(0, 100) / 100f, false, topLeft, arc, style = Stroke(width))
            if (average != null) {
                rotate(average.coerceIn(0, 100) * 3.6f) {
                    drawLine(c.fg, Offset(half, half - 79.dp.toPx()), Offset(half, half - 55.dp.toPx()), strokeWidth = 3.dp.toPx())
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            QalaText(score?.toString() ?: "—", style = KitType.title(48, 1f), color = c.fg, maxLines = 1)
            if (score != null) QalaText("of 100", style = KitType.mono(11f), color = c.fgMuted, maxLines = 1)
        }
    }
}

// ---- the run series ----

/** One panel of the run series: what it plots and its value at each point (NaN where it has none). */
private class Series(val name: String, val values: FloatArray, val invert: Boolean, val read: (Float) -> String)

private class Panel(val series: Series, val yt: Float, val yb: Float, val line: Path, val fill: Path, val y: (Float) -> Float)

private const val RunPad = 14f
private const val PanelH = 50f
private const val PanelStep = 76f
private const val RunTop = 26f

/**
 * Pace, heart rate and elevation along a run as three stacked panels, each on its own scale (D13: a library would need every
 * point, and a 2 h run is 7,200). Each dp column keeps the minimum and maximum of the points it covers, so a spike survives the
 * thinning and a column with none is skipped. A crosshair starts at the middle of the run; touching or dragging moves it, and the
 * values under it are in each panel's header. Pace is drawn faster-is-higher. A panel with no data is left out.
 */
@Composable
fun RunSeries(points: List<RunPoint>, unit: WeightUnit, modifier: Modifier = Modifier) {
    val km = unit == WeightUnit.Kg
    val unitM = if (km) 1000.0 else 1609.344
    val word = if (km) "km" else "mi"
    val series = remember(points, unit) {
        listOf(
            Series("Pace", FloatArray(points.size) { i -> points[i].speedMps.takeIf { it > 0.3 }?.let { (unitM / it).toFloat() } ?: Float.NaN }, true) { "${paceText(it / unitM, unit)} /$word" },
            Series("Heart rate", FloatArray(points.size) { points[it].hr?.toFloat() ?: Float.NaN }, false) { "${it.toInt()} bpm" },
            Series("Elevation", FloatArray(points.size) { points[it].ele?.toFloat() ?: Float.NaN }, false) { heightText(it.toDouble(), unit) },
        ).filter { s -> s.values.any { !it.isNaN() } }
    }
    // Each whole unit run, at the point where the run crosses it; a long run thins to about five.
    val ticks = remember(points, unit) {
        val total = (points.lastOrNull()?.distM ?: 0.0) / unitM
        val step = ceil(total / 5).toInt().coerceAtLeast(1)
        var i = 0
        (0..total.toInt() step step).map { mark ->
            while (i < points.size - 1 && points[i].distM < mark * unitM) i++
            (if (mark == 0) "0" else "$mark $word") to i / (points.size - 1f).coerceAtLeast(1f)
        }
    }
    var cursor by remember { mutableFloatStateOf(0.5f) }
    val measurer = rememberTextMeasurer(MeasureCache)
    if (points.size < 2 || series.isEmpty()) return
    val height = (RunTop + (series.size - 1) * PanelStep + 16f + PanelH + 26f).dp
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val p = awaitPointerEvent().changes.firstOrNull()
                        if (p != null && p.pressed) cursor = ((p.position.x / density - RunPad) / (size.width / density - 2 * RunPad)).coerceIn(0f, 1f)
                    }
                }
            },
    ) {
        val n = points.size
        val w = size.width / density
        val x0 = RunPad
        val x1 = w - RunPad
        if (x1 <= x0) return@Canvas
        val cols = (x1 - x0).toInt().coerceAtLeast(2)
        val at = (cursor * (n - 1)).roundToInt().coerceIn(0, n - 1)
        val cx = x0 + (x1 - x0) * at / (n - 1)
        val lastBase = RunTop + (series.size - 1) * PanelStep + 16f + PanelH

        val panels = series.mapIndexed { k, s ->
            val yt = RunTop + k * PanelStep + 16f
            val yb = yt + PanelH
            val lo = FloatArray(cols) { Float.POSITIVE_INFINITY }
            val hi = FloatArray(cols) { Float.NEGATIVE_INFINITY }
            s.values.forEachIndexed { i, v ->
                if (v.isNaN()) return@forEachIndexed
                val c = (i.toLong() * (cols - 1) / (n - 1)).toInt()
                lo[c] = min(lo[c], v)
                hi[c] = max(hi[c], v)
            }
            val mn = lo.min()
            val mx = hi.max()
            val span = max(mx - mn, 1e-3f)
            val y = { v: Float -> ((v - mn) / span).let { f -> if (s.invert) yt + 4f + f * (PanelH - 8f) else yb - 4f - f * (PanelH - 8f) } }
            // A column with no point is skipped, so a run shorter than the screen is still one connected line; a column with several
            // goes down to its minimum and up to its maximum.
            val line = Path()
            var firstX = 0f
            var lastX = 0f
            var started = false
            for (c in 0 until cols) {
                if (lo[c] > hi[c]) continue
                val x = x0 + (x1 - x0) * c / (cols - 1)
                if (!started) { line.moveTo(x, y(lo[c])); firstX = x; started = true } else line.lineTo(x, y(lo[c]))
                if (hi[c] != lo[c]) line.lineTo(x, y(hi[c]))
                lastX = x
            }
            val fill = Path().apply { addPath(line); lineTo(lastX, yb); lineTo(firstX, yb); close() }
            Panel(s, yt, yb, line, fill, y)
        }

        scale(density, Offset.Zero) {
            panels.forEach { p ->
                drawLine(white(0.28f), Offset(x0 - 8f, p.yb), Offset(x1 + 8f, p.yb), strokeWidth = 1f)
                drawPath(p.fill, Brush.verticalGradient(listOf(Teal.copy(alpha = 0.3f), Teal.copy(alpha = 0f)), startY = p.yt, endY = p.yb))
                drawPath(p.line, Color.White, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            drawLine(white(0.5f), Offset(cx, RunTop - 4f), Offset(cx, lastBase), strokeWidth = 1f)
            panels.forEach { p ->
                val v = p.series.values[at]
                if (v.isNaN()) return@forEach
                drawCircle(Ember, 5.5f, Offset(cx, p.y(v)))
                drawCircle(Color.White, 5.5f, Offset(cx, p.y(v)), style = Stroke(2f))
            }
        }

        panels.forEach { p ->
            label(measurer, p.series.name.uppercase(), x0, p.yt - 6f, sans(9.5f, 0.85f).copy(letterSpacing = 0.09.em), 0f)
            val v = p.series.values[at]
            label(measurer, if (v.isNaN()) "—" else p.series.read(v), x1, p.yt - 6f, mono(10.5f, 1f, FontWeight.Medium), 1f)
        }
        val here = "${num(points[at].distM / unitM)} $word"
        clampLabel(cx, textWidth(measurer, here, mono(10f, 1f, FontWeight.Medium)), w).let { (x, a) -> label(measurer, here, x, RunTop - 10f, mono(10f, 1f, FontWeight.Medium), a) }
        ticks.forEach { (text, frac) ->
            clampLabel(x0 + (x1 - x0) * frac, textWidth(measurer, text, mono(9f)), w).let { (x, a) -> label(measurer, text, x, lastBase + 16f, mono(9f), a) }
        }
    }
}
