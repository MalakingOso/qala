package com.qala.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.delay

/** The rail's column: its line and nodes are centred 42 dp from the screen's edge, and the content starts at its right. */
val RailWidth = 68.dp
private val RailCentre = 42.dp

/** How one stage of the day reads on the rail. [Skipped] is a hollow ring; it has no other look. */
enum class StageDotState { Done, Now, Later, Skipped }

/** The size of a node: the open one is the big one. */
fun railDotSize(state: StageDotState): Dp = when (state) {
    StageDotState.Now -> 40.dp
    else -> 30.dp
}

/**
 * One node of [FlowRail]. [text] (a number) or [icon] sits in it; a done node always shows a check. [description] is what TalkBack
 * says for it, and [label] the name under it.
 */
class FlowNode(
    val state: StageDotState,
    val description: String,
    val text: String? = null,
    val icon: ImageVector? = null,
    val label: String? = null,
    /** The line down to the next node is a superset's bracket: this node and the next are a pair (S54). */
    val joinNext: Boolean = false,
    /** Everything at this stop is done, so the line below it is full, whether or not it is the open one (S68). */
    val filled: Boolean = false,
)

/** What a [FlowRail] has finished pouring. It outlives the rail, so a stop finished on one screen still pours on the next (S68). */
class RailFill {
    var filled: Set<Int>? = null
}

/** The pour waits out the screen change that usually comes with it. */
private const val PourDelayMs = 250
private const val PourMs = 650

/** A node: a square box, red when it is the open one, filled with ink when done, a ring when still to come. [round] is its look in a superset's capsule. */
@Composable
fun RailDot(state: StageDotState, modifier: Modifier = Modifier, text: String? = null, icon: ImageVector? = null, round: Boolean = false) {
    val c = Qala.colors
    val d = railDotSize(state)
    val fill = when (state) {
        StageDotState.Now -> Kit.Red
        StageDotState.Done -> c.fg
        else -> Color.Transparent
    }
    val ring = if (state == StageDotState.Now) Kit.Red else c.fg
    val ink = when (state) {
        StageDotState.Now -> Color.White
        StageDotState.Done -> c.bg
        else -> c.fg
    }
    val corner = if (round) 11.dp else 3.dp
    Box(
        modifier
            .size(d)
            .clearAndSetSemantics { }          // the node around it says what it is; its glyph is not a text of its own
            .drawBehind {
                val r = CornerRadius(corner.toPx())
                val w = 3.dp.toPx()
                drawRoundRect(fill, cornerRadius = r)
                drawRoundRect(ring, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius((r.x - w / 2).coerceAtLeast(0f)), style = Stroke(w))
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            state == StageDotState.Done -> QalaIcon(QalaIcons.Check, null, size = 16.dp, tint = ink)
            icon != null -> QalaIcon(icon, null, size = if (state == StageDotState.Now) 22.dp else 15.dp, tint = ink)
            text != null -> QalaText(text, style = if (state == StageDotState.Now) QalaType.figure.copy(fontSize = 22.sp, lineHeight = 26.sp) else QalaType.log.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), color = ink, maxLines = 1)
        }
    }
}

/** The name under a node: capitals, centred, three lines at most, and no part of what TalkBack reads (the node describes itself). */
@Composable
private fun RailLabel(label: String, modifier: Modifier = Modifier, width: Dp = RailLabelWidth) {
    QalaText(
        label.uppercase(),
        modifier.width(width).clearAndSetSemantics { },
        RailLabelStyle,
        Qala.colors.fgMuted,
        TextAlign.Center,
        maxLines = 3,
        wholeWords = true,
    )
}

private val RailLabelWidth = 70.dp          // narrow enough to keep clear of the screen's edge
private val RailLabelStyle = KitType.ui(9.5f, FontWeight.Bold, line = 1.2f)
private val LineWidth = 6.dp

/** The rail's line: a track, and the part of it that is done, from the top. */
@Composable
private fun RailLine(filled: () -> Float, modifier: Modifier = Modifier) {
    val track = Qala.colors.fg.copy(alpha = 0.3f)
    val done = Qala.colors.fg
    Box(
        modifier.width(LineWidth).drawBehind {
            val r = CornerRadius(size.width / 2)
            drawRoundRect(track, cornerRadius = r)
            val length = size.height * filled()
            if (length > 0f) drawRoundRect(done, size = Size(size.width, length), cornerRadius = r)
        },
    )
}

/** The least a stop takes when the rail has to scroll, and what a superset's capsule takes. */
private val MinStop = 72.dp
private val MinPair = 176.dp

/**
 * The way through the workout: a line down the left edge with one box per stop, the open one big and red, each name under its box
 * and the line starting below the name. A superset's two lifts share one dark capsule. The stops share the height, and the rail
 * scrolls when they no longer fit; [onPick] is the index tapped, and a vertical drag calls [onStep] with -1 or +1. With no [onPick]
 * the rail is a display. Finishing a stop pours ink down to the next one, whose box swells when it lands (S68); [fill] carries what
 * has been seen.
 */
@Composable
fun FlowRail(
    nodes: List<FlowNode>,
    modifier: Modifier = Modifier,
    onPick: ((Int) -> Unit)? = null,
    onStep: ((Int) -> Unit)? = null,
    fill: RailFill? = null,
) {
    val scroll = rememberScrollState()
    val pours = List(nodes.size) { i ->
        key(i) {
            val target = if (nodes[i].filled) 1f else 0f
            val pour = remember { Animatable(fill?.filled?.let { if (i in it) 1f else 0f } ?: target) }
            LaunchedEffect(target) { if (pour.value != target) pour.animateTo(target, tween(PourMs, delayMillis = PourDelayMs)) }
            pour
        }
    }
    if (fill != null) {
        val filled = nodes.indices.filter { nodes[it].filled }.toSet()
        // Recorded once the pour is over: a screen that is leaving must not take it from the one coming in.
        LaunchedEffect(fill, filled) {
            if (fill.filled != null) delay((PourDelayMs + PourMs).toLong())
            fill.filled = filled
        }
    }
    // A stop is one node, or the two nodes of a superset.
    val stops = buildList {
        var i = 0
        while (i < nodes.size) {
            val size = if (nodes[i].joinNext && i + 1 < nodes.size) 2 else 1
            add(List(size) { i + it })
            i += size
        }
    }
    BoxWithConstraints(
        modifier
            .width(RailWidth)
            .then(
                if (onStep == null) Modifier else Modifier.pointerInput(onStep) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (abs(total) > 36.dp.toPx()) onStep(if (total > 0) 1 else -1) },
                        onDragCancel = { total = 0f },
                        onVerticalDrag = { _, dy -> total += dy },
                    )
                },
            ),
    ) {
        // Scrolling only when the stops no longer fit: a scroll modifier takes every vertical drag, even with nothing to scroll, and the step gesture would never see one.
        val overflow = stops.fold(0.dp) { h, stop -> h + if (stop.size > 1) MinPair else MinStop } > maxHeight
        Column(Modifier.fillMaxHeight().fillMaxWidth().then(if (overflow) Modifier.verticalScroll(scroll) else Modifier).padding(bottom = 4.dp)) {
            stops.forEachIndexed { s, stop ->
                val last = s == stops.lastIndex
                Column(
                    Modifier.fillMaxWidth().then(
                        when {
                            last -> Modifier
                            overflow -> Modifier.height(if (stop.size > 1) MinPair else MinStop)
                            else -> Modifier.weight(1f)
                        },
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val line: @Composable ColumnScope.() -> Unit = {
                        if (!last) RailLine({ pours[stop.last()].value }, Modifier.weight(1f).padding(vertical = 5.dp))
                    }
                    if (stop.size == 1) {
                        val i = stop.single()
                        // The whole of the stop, its line included, is the tap target.
                        Column(Modifier.fillMaxWidth().then(if (last) Modifier else Modifier.weight(1f)).railTap(nodes[i], i, onPick), horizontalAlignment = Alignment.CenterHorizontally) {
                            RailStop(nodes[i], i, nodes, pours, RailLabelWidth, round = false)
                            line()
                        }
                    } else {
                        Column(Modifier.width(66.dp).background(Kit.Card, RoundedCornerShape(22.dp)).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            OnCard {
                                stop.forEachIndexed { n, i ->
                                    if (n > 0) QalaText("⇄", Modifier.padding(vertical = 2.dp).clearAndSetSemantics { }, QalaType.figure.copy(fontSize = 17.sp, lineHeight = 22.sp), Kit.Cream)
                                    Column(Modifier.fillMaxWidth().railTap(nodes[i], i, onPick), horizontalAlignment = Alignment.CenterHorizontally) {
                                        RailStop(nodes[i], i, nodes, pours, 66.dp, round = true)
                                    }
                                }
                            }
                        }
                        line()
                    }
                }
            }
        }
    }
}

private fun Modifier.railTap(node: FlowNode, i: Int, onPick: ((Int) -> Unit)?): Modifier =
    if (onPick == null) semantics(mergeDescendants = true) { contentDescription = node.description }
    else clickable(role = Role.Tab, onClickLabel = node.description) { onPick(i) }
        .semantics(mergeDescendants = true) {
            contentDescription = node.description
            selected = node.state == StageDotState.Now
        }

/** A node's box, which swells as the ink reaches it, and its name. */
@Composable
private fun RailStop(node: FlowNode, i: Int, nodes: List<FlowNode>, pours: List<Animatable<Float, *>>, width: Dp, round: Boolean) {
    // Derived, so the rail recomposes when the pour lands and not on every frame of it.
    val pourAbove = if (node.state == StageDotState.Now && i > 0 && nodes[i - 1].filled) pours[i - 1] else null
    val waiting by remember(pourAbove) { derivedStateOf { pourAbove != null && pourAbove.value < 0.98f } }
    val swell by animateFloatAsState(if (waiting) 0.7f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow), label = "rail node")
    RailDot(node.state, Modifier.graphicsLayer { scaleX = swell; scaleY = swell }, node.text, node.icon, round)
    if (node.label != null) RailLabel(node.label, Modifier.padding(top = 4.dp), width)
}

private fun DrawScope.railLine(x: Dp, from: Float, to: Float, color: Color) {
    if (to <= from) return
    drawRect(color, Offset(x.toPx() - LineWidth.toPx() / 2, from), Size(LineWidth.toPx(), to - from))
}

/**
 * One step of a list that carries its own rail: a [RailWidth] column with the line and the node, then [content]. The node's centre is
 * [nodeY] below the top of the row, so it can sit beside a card's title, and the line runs through the whole row so the rows join. Pass
 * the state of the node above ([above], null for the first row) and of this one for the colour of each half of the line; [last] ends the line
 * at the node.
 */
@Composable
fun RailStepRow(
    state: StageDotState,
    above: StageDotState?,
    last: Boolean,
    modifier: Modifier = Modifier,
    nodeY: Dp = 16.dp,
    text: String? = null,
    icon: ImageVector? = null,
    label: String? = null,
    /** A tap on the node, named [nodeAction] for TalkBack; with none the node is a picture. */
    onNode: (() -> Unit)? = null,
    nodeAction: String = "",
    content: @Composable () -> Unit,
) {
    val d = railDotSize(state)
    val ink = Qala.colors.fg
    fun lineColor(upper: StageDotState?) = if (upper == StageDotState.Done) ink else ink.copy(alpha = 0.3f)
    Row(modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .width(RailWidth)
                .fillMaxHeight()
                .drawBehind {
                    val cy = nodeY.toPx()
                    val r = d.toPx() / 2
                    if (above != null) railLine(RailCentre, 0f, cy - r + 2.dp.toPx(), lineColor(above))
                    if (!last) railLine(RailCentre, cy + r - 2.dp.toPx(), size.height, lineColor(state))
                },
        ) {
            RailDot(state, Modifier.offset(RailCentre - d / 2, nodeY - d / 2), text, icon)
            if (onNode != null) {
                Box(
                    Modifier
                        .offset(RailCentre - 22.dp, nodeY - 22.dp)
                        .size(44.dp)
                        .clickable(role = Role.Button, onClickLabel = nodeAction, onClick = onNode)
                        .semantics { contentDescription = nodeAction },
                )
            }
            if (label != null) RailLabel(label, Modifier.offset(RailCentre - RailLabelWidth / 2, nodeY + d / 2 + 3.dp))
        }
        Box(Modifier.weight(1f)) { content() }
    }
}
