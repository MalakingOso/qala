package com.qala.app.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.design.Kit
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.StageDotState
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Today's day timeline (DECISIONS S48): the same stages as the day rail, drawn as dots on the film. The row draws all of it: a
 * column while the sheet is closed, whose dots travel into a row as the sheet comes up, which then docks into the day card. The
 * vertical list is the column's tap and TalkBack surface and is never seen. Each is told by its caller whether it is the one in use
 * ([active]); only that one takes a tap (a tap on a stage shows it or opens it on Plan) and is in the semantics tree.
 */

private val Done = Kit.Done
private val Track = Kit.Cream.copy(alpha = 0.35f)
private val VideoTime = Color(0xFFC9C4BD)
private val Halo = Kit.Red.copy(alpha = 0.4f)
private val LaterFill = Color(0xFF5A4E45)          // solid, so the line stops at the ring

/** What a stage's time reads on the timeline: when a done stage was done, "now" on the stage the day is on, nothing for a later one (nothing is scheduled). */
fun RailStage.timelineTime(): String? = when {
    state == StageDotState.Done -> doneTime
    state == StageDotState.Now -> "now"
    else -> null
}

private val RailStage.tapLabel: String get() = if (opensPlan) "Open $label in Plan" else "Show $label"

/**
 * What TalkBack gets for the timeline: the rail's description, the stage being viewed, the two stepping actions, and an action for each
 * stage that opens Plan (the row's dots are not buttons of their own, as the vertical list's are).
 */
private fun Modifier.timelineAccess(stages: List<RailStage>, viewing: Int, onSelect: (Int) -> Unit, onStep: (Int) -> Unit): Modifier = this
    .semantics {
        contentDescription = railDescription(stages)
        if (viewing != nowIndex(stages)) stateDescription = "Viewing ${stages.getOrNull(viewing)?.label.orEmpty()}"
        customActions = listOf(
            CustomAccessibilityAction("Next stage") {
                val next = nextStage(stages, viewing, +1)
                if (next != viewing) onStep(+1)
                next != viewing
            },
            CustomAccessibilityAction("Previous stage") {
                val next = nextStage(stages, viewing, -1)
                if (next != viewing) onStep(-1)
                next != viewing
            },
        ) + stages.mapIndexedNotNull { i, stage -> if (stage.opensPlan) CustomAccessibilityAction(stage.tapLabel) { onSelect(i); true } else null }
    }

private fun Modifier.timelineAccess(active: Boolean, stages: List<RailStage>, viewing: Int, onSelect: (Int) -> Unit, onStep: (Int) -> Unit): Modifier =
    if (active) timelineAccess(stages, viewing, onSelect, onStep) else clearAndSetSemantics { }

/** The index the progress line runs to: the last stage that is done or now. */
private fun progressIndex(stages: List<RailStage>): Int = stages.indexOfLast { it.state == StageDotState.Done || it.state == StageDotState.Now }.coerceAtLeast(0)

private fun dotRadius(stage: RailStage): Float = when (stage.state) {
    StageDotState.Now -> 13f
    else -> 11f
}

/** A bead: done is teal with a check, the one the day is on is red with a halo, a later one is a ring. */
private fun DrawScope.drawDot(stage: RailStage, centre: Offset, ringed: Boolean) {
    val r = dotRadius(stage).dp.toPx()
    val stroke = 2.dp.toPx()
    if (ringed) drawCircle(Kit.Cream, r + 4.dp.toPx(), centre, style = Stroke(1.5.dp.toPx()))
    when (stage.state) {
        StageDotState.Done -> {
            drawCircle(Done, r, centre)
            val d = 1.35.dp.toPx()
            drawLine(Kit.Card, centre + Offset(-3.5f * d, 0f), centre + Offset(-1f * d, 2.8f * d), stroke, StrokeCap.Round)
            drawLine(Kit.Card, centre + Offset(-1f * d, 2.8f * d), centre + Offset(4f * d, -2.8f * d), stroke, StrokeCap.Round)
        }
        StageDotState.Now -> {
            drawCircle(Halo, r + 3.dp.toPx(), centre)
            drawCircle(Kit.Red, r, centre)
            drawCircle(Color.White, r - stroke / 2, centre, style = Stroke(stroke))
        }
        else -> {
            drawCircle(LaterFill, r - stroke / 2, centre)
            drawCircle(Kit.Cream.copy(alpha = 0.8f), r - stroke / 2, centre, style = Stroke(stroke))
        }
    }
}

// ---- vertical ----

private val RowPitch = 36.dp
private val LabelInset = 34.dp
private val VLabel = QalaType.button.copy(fontSize = 13.sp, lineHeight = 18.sp, shadow = Shadow(Color(0x73000000), Offset(0f, 2f), 8f))
private val VTime = QalaType.log.copy(fontSize = 10.5.sp, lineHeight = 14.sp)

/** The column's targets: a name and a time per stage, where the row draws them while the sheet is closed. */
@Composable
fun DayTimelineVertical(
    stages: List<RailStage>,
    viewing: Int,
    active: Boolean,
    onSelect: (Int) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.timelineAccess(active, stages, viewing, onSelect, onStep)) {
        stages.forEachIndexed { i, stage ->
            Row(
                Modifier
                    .clickable(enabled = active, onClickLabel = stage.tapLabel, role = Role.Button) { onSelect(i) }
                    .height(RowPitch)
                    .padding(end = 24.dp),
            ) {
                Spacer(Modifier.width(LabelInset))
                QalaText(stage.label, Modifier.height(18.dp), VLabel, Color.White, maxLines = 1)
                stage.timelineTime()?.let {
                    Spacer(Modifier.width(8.dp))
                    QalaText(it, Modifier.height(14.dp), VTime, Color.White.copy(alpha = 0.72f), maxLines = 1)
                }
            }
        }
    }
}

// ---- row ----

/** How far under the row's top the column starts. The caller puts both there, the column 20 dp in. */
val DayTimelineStackDrop = 14.dp

/** The column's first dot, from the row's top left corner. */
private val StackX = 28.dp
private val StackY = DayTimelineStackDrop + 9.dp

/** The row's type against the column's: 10 sp names for 13, 9 sp times for 10.5. */
private const val RowNameScale = 10f / 13f
private const val RowTimeScale = 9f / 10.5f

/** The height of the row. */
val DayTimelineRowHeight = 55.dp

/**
 * The same stages as a row. [gather] (0 closed, 1 half) moves them from the column into the row, [dock] (0 half, 1 full) moves the
 * dots from the wide spread on the film to the narrower one inside the day card, and [ink] (0 to 1) turns everything from the film's
 * colours to the card's. All three are read when drawn and placed.
 */
@Composable
fun DayTimelineRow(
    stages: List<RailStage>,
    viewing: Int,
    active: Boolean,
    onSelect: (Int) -> Unit,
    onStep: (Int) -> Unit,
    dock: () -> Float,
    ink: () -> Float,
    modifier: Modifier = Modifier,
    gather: () -> Float = { 1f },
) {
    val c = Qala.colors
    val nowAt = nowIndex(stages)
    val progress = progressIndex(stages)
    Layout(
        content = {
            stages.forEachIndexed { i, stage ->
                QalaText(stage.label, { lerp(Color.White, c.fg, ink()) }, Modifier.layoutId("label$i"), VLabel, maxLines = 1)
                stage.timelineTime()?.let { QalaText(it, { lerp(VideoTime, c.fgMuted, ink()) }, Modifier.layoutId("time$i"), VTime, maxLines = 1) }
            }
        },
        modifier = modifier
            .timelineAccess(active, stages, viewing, onSelect, onStep)
            // A tap shows the stage whose dot is nearest, so the whole height of the row is the target, not just the small labels. Not
            // there at all while the column is the one in use, so a tap reaches it.
            .then(
                if (!active || stages.isEmpty()) Modifier else Modifier.pointerInput(stages, onSelect) {
                    detectTapGestures { tap ->
                        onSelect(stages.indices.minBy { abs(xAt(it, stages.size, size.width.toFloat(), dock(), density) - tap.x) })
                    }
                },
            )
            .drawBehind {
                val n = stages.size
                val g = gather()
                fun dot(i: Int): Offset = lerp(stacked(i, density), Offset(xAt(i, n, size.width, dock(), density), DotCentreY.toPx()), g)
                if (n > 1) {
                    drawLine(Track, dot(0), dot(n - 1), 3.dp.toPx())
                    drawLine(Done, dot(0), dot(progress), 3.dp.toPx())
                }
                stages.forEachIndexed { i, stage -> drawDot(stage, dot(i), i == viewing && viewing != nowAt) }
            },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val n = stages.size
        val width = constraints.maxWidth
        // A name in the row never gets wider than the room between two dots (at the narrower, docked spread), so a large font
        // ellipsizes it instead of running it into its neighbour. The semantics carry the full names.
        val room = if (n > 1) ((width / density - 122f) / (n - 1) + 2f).coerceAtLeast(24f) * density else Float.MAX_VALUE
        val placed = measurables.map {
            val id = it.layoutId as String
            val scale = if (id.startsWith("label")) RowNameScale else RowTimeScale
            id to it.measure(loose.copy(maxWidth = minOf(loose.maxWidth.toFloat(), room / scale).toInt()))
        }
        val names = placed.filter { it.first.startsWith("label") }.associate { it.first.removePrefix("label").toInt() to it.second.width }
        layout(width, DayTimelineRowHeight.roundToPx()) {
            val d = dock()
            val g = gather()
            // The names never cross the dots or each other: they fade out beside their dot as it sets off, and in under it as it arrives.
            val below = g >= 0.5f
            val shown = if (below) smooth((g - 0.6f) / 0.4f) else 1f - smooth(g / 0.4f)
            placed.forEach { (id, p) ->
                val name = id.startsWith("label")
                val index = id.dropWhile { !it.isDigit() }.toInt()
                val scale = if (!below) 1f else if (name) RowNameScale else RowTimeScale
                val dot = lerp(stacked(index, density), Offset(xAt(index, n, width.toFloat(), d, density), DotCentreY.toPx()), g)
                val at = dot + if (below) {
                    Offset(-p.width * scale / 2f, ((if (name) LabelY else TimeY) - DotCentreY).toPx())
                } else {
                    // Beside the dot: the name, then the time after it.
                    Offset(26.dp.toPx() + if (name) 0f else (names[index] ?: 0) + 8.dp.toPx(), -9.dp.toPx())
                }
                p.placeWithLayer(at.x.roundToInt(), at.y.roundToInt()) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    alpha = shown
                    compositingStrategy = CompositingStrategy.ModulateAlpha      // an offscreen layer would cut the text's shadow
                }
            }
        }
    }
}

/** Where stage [i]'s dot is in the column, from the row's top left corner. */
private fun stacked(i: Int, density: Float): Offset = Offset(StackX.value * density, (StackY.value + RowPitch.value * i) * density)

private val DotCentreY = 13.dp
private val LabelY = 29.dp
private val TimeY = 42.dp

/** Dot [i] of [n] at [dock] between the wide spread on the film (36 dp in from the start, 37 from the end) and the narrow one in the day card (61 dp each side). */
private fun xAt(i: Int, n: Int, width: Float, dock: Float, density: Float): Float {
    if (n <= 1) return width / 2f
    val t = i / (n - 1f)
    val half = (36f + (width / density - 73f) * t) * density
    val full = (61f + (width / density - 122f) * t) * density
    return half + (full - half) * dock
}
