package com.qala.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
val RailWidth = 80.dp
private val RailCentre = 42.dp

/** The size of a node: the open one is the big one. */
fun railDotSize(state: StageDotState): Dp = when (state) {
    StageDotState.Now -> 40.dp
    StageDotState.Done -> 24.dp
    else -> 28.dp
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

/** A round node: ember when it is the open one, teal when done, dark glass with a white ring when still to come. */
@Composable
fun RailDot(state: StageDotState, modifier: Modifier = Modifier, text: String? = null, icon: ImageVector? = null, quiet: Boolean = false) {
    val now = if (quiet) Wash.Cream else Wash.Ember
    val done = if (quiet) Wash.TealQuiet else Wash.Teal
    val d = railDotSize(state)
    val fill = when (state) {
        StageDotState.Now -> now
        StageDotState.Done -> done
        else -> Wash.NodeFill
    }
    val ring = when (state) {
        StageDotState.Now -> now
        StageDotState.Done -> done
        else -> Wash.NodeRing
    }
    val ink = when (state) {
        StageDotState.Now -> Wash.EmberInk
        StageDotState.Done -> Wash.TealInk
        else -> Wash.Text
    }
    Box(
        modifier
            .size(d)
            .clearAndSetSemantics { }          // the node around it says what it is; its glyph is not a text of its own
            .drawBehind {
                if (state == StageDotState.Now) drawCircle(Color(0, 0, 0, 115), center = center + Offset(2.dp.toPx(), 4.dp.toPx()))
                drawCircle(fill)
                drawCircle(ring, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            state == StageDotState.Done -> QalaIcon(QalaIcons.Check, null, size = 13.dp, tint = ink)
            icon != null -> QalaIcon(icon, null, size = if (state == StageDotState.Now) 20.dp else 14.dp, tint = ink)
            text != null -> QalaText(text, style = QalaType.log.copy(fontSize = if (state == StageDotState.Now) 15.sp else 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), color = ink, maxLines = 1)
        }
    }
}

/** The name under a node: 10 sp, centred in [RailLabelWidth], three lines at most, and no part of what TalkBack reads (the node describes itself). */
@Composable
private fun RailLabel(label: String, modifier: Modifier) {
    QalaText(
        label,
        modifier.width(RailLabelWidth).clearAndSetSemantics { },
        RailLabelStyle,
        Wash.Text2,
        TextAlign.Center,
        maxLines = 3,
    )
}

private val RailLabelWidth = 70.dp          // narrow enough to keep clear of the screen's edge
private val RailLabelStyle =
    QalaType.log.copy(fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, shadow = Shadow(Color(0x99000000), Offset(0f, 1f), 6f))

private fun DrawScope.railLine(x: Dp, from: Float, to: Float, color: Color, width: Dp = 2.dp) {
    if (to <= from) return
    // Square ends: each slot draws its own share, and two rounded ends left a notch where the shares meet.
    drawRect(color, Offset(x.toPx() - width.toPx() / 2, from), Size(width.toPx(), to - from))
}

/** The line between two nodes: the plain one, or a thick cream bracket when the pair is a superset. */
private fun DrawScope.railSegment(x: Dp, from: Float, to: Float, joined: Boolean) {
    if (joined) railLine(x, from, to, Wash.Cream, 5.dp) else railLine(x, from, to, Wash.Line)
}

/** The teal that has run down a line, over it. Square ends: a slot's share meets the next one, and the nodes hide the outer two. */
private fun DrawScope.pour(x: Dp, from: Float, length: Float) {
    if (length > 0f) drawRect(Wash.TealQuiet, Offset(x.toPx() - 3.dp.toPx(), from), Size(6.dp.toPx(), length))
}

private fun lineColor(upper: StageDotState?) = if (upper == StageDotState.Done) Wash.Teal else Wash.Line

/** The shortest slot a node gets: a node, its label and a little air. */
private val MinSlot = 72.dp

/**
 * Today's vertical day timeline, reused as the way through the workout (S49): a line down the left edge with one node per stop, the
 * open one big and in cream (S67). Each node is a whole slot of the rail's height, so the tap target is never under 44 dp; [onPick] is the
 * index tapped. A vertical drag on the rail calls [onStep] with -1 or +1 (the stop before or after the open one). With no [onPick] the
 * rail is a display and nothing on it is tappable. The slots share the height evenly and the rail scrolls when they no longer fit.
 * Finishing a stop pours teal down to the next one, whose node swells when it lands (S68); [fill] carries what has been seen.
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
    val pours = List((nodes.size - 1).coerceAtLeast(0)) { i ->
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
        val slot = maxOf(MinSlot, if (nodes.isEmpty()) MinSlot else maxHeight / nodes.size)
        // Scrolling only when the slots no longer fit: a scroll modifier takes every vertical drag, even with nothing to scroll, and the step gesture would never see one.
        val overflow = MinSlot * nodes.size > maxHeight
        // How tall each node's name came out, so the line can stop above it and carry on below instead of running through the words.
        val labelPx = remember { mutableStateMapOf<Int, Int>() }
        Column(if (overflow) Modifier.verticalScroll(scroll) else Modifier) {
            nodes.forEachIndexed { i, node ->
                val d = railDotSize(node.state)
                val centreY = slot * 0.42f
                // Derived, so the rail recomposes when the pour lands and not on every frame of it.
                val pourAbove = if (node.state == StageDotState.Now && i > 0 && nodes[i - 1].filled) pours[i - 1] else null
                val waiting by remember(pourAbove) { derivedStateOf { pourAbove != null && pourAbove.value < 0.98f } }
                val swell by animateFloatAsState(if (waiting) 0.7f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow), label = "rail node")
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(slot)
                        .drawBehind {
                            val cy = centreY.toPx()
                            val r = d.toPx() / 2
                            // Where the line may start under the node at [n]: below its name, when it has one.
                            fun underName(n: Int): Float {
                                val dot = cy + railDotSize(nodes[n].state).toPx() / 2
                                val name = if (nodes[n].label != null) labelPx[n] ?: 0 else 0
                                return if (name > 0) dot + 6.dp.toPx() + name else dot - 2.dp.toPx()
                            }
                            // A line's lower share is in its node's slot, its upper share in the next one's.
                            if (i > 0) {
                                val end = cy - r + 2.dp.toPx()
                                val above = size.height - (cy + railDotSize(nodes[i - 1].state).toPx() / 2 - 2.dp.toPx())
                                val top = maxOf(0f, underName(i - 1) - size.height)       // a name of three lines reaches into this slot
                                railSegment(RailCentre, top, end, nodes[i - 1].joinNext)
                                pour(RailCentre, top, minOf(end, pours[i - 1].value * (above + end) - above) - top)
                            }
                            if (i < nodes.lastIndex) {
                                val start = underName(i)
                                val below = cy - railDotSize(nodes[i + 1].state).toPx() / 2 + 2.dp.toPx()
                                railSegment(RailCentre, start, size.height, node.joinNext)
                                pour(RailCentre, start, minOf(size.height - start, pours[i].value * (size.height - start + below)))
                            }
                        }
                        .then(
                            if (onPick == null) Modifier.semantics { contentDescription = node.description }
                            else Modifier
                                .clickable(role = Role.Tab, onClickLabel = node.description) { onPick(i) }
                                .semantics(mergeDescendants = true) {
                                    contentDescription = node.description
                                    selected = node.state == StageDotState.Now
                                },
                        ),
                ) {
                    RailDot(node.state, Modifier.offset(RailCentre - d / 2, centreY - d / 2).graphicsLayer { scaleX = swell; scaleY = swell }, node.text, node.icon, quiet = true)
                    if (node.label != null) {
                        RailLabel(node.label, Modifier.offset(RailCentre - RailLabelWidth / 2, centreY + d / 2 + 3.dp).onSizeChanged { labelPx[i] = it.height })
                    }
                }
            }
        }
    }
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
