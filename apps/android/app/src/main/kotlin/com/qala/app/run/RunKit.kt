package com.qala.app.run

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qala.app.distanceUnit
import com.qala.app.unitMeters
import com.qala.data.core.RunSplit
import com.qala.data.model.WeightUnit
import com.qala.design.CapsText
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitHeader
import com.qala.design.KitType
import com.qala.design.LocalBarClearance
import com.qala.design.Qala
import com.qala.design.QalaText
import kotlin.math.abs
import kotlin.math.roundToInt

/* The parts the Run screens share, one for one with the mock's classes (mockups/gym-punk/screens.css, the k-kit skin). */

private fun stroked(name: String, path: String, width: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()

/** The mock's own glyphs where Lucide's differ. */
internal object RunIcons {
    val Run = stroked("run", "M12 4a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0M7 21l3-5-1-4 3-3 3 3h3M10 9L7 10l-1 3M13 14l2 2v5")
    val Walk = stroked("walk", "M11.5 4a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0M9 21l3-6 3 3v3M12 15l-1-5 3-1 2 3 3 1M11 10l-3 2v3")
    val Flag = stroked("flag", "M4 22V4a1 1 0 0 1 .5-.9C6 2 7.5 2 9 2.6s3 1.4 4.5 1.4S16 3.4 19 3v12c-3 .4-4 1-5.5 1s-3-.8-4.5-1.4-3-.6-5 .4")
    val Signal = stroked("signal", "M2 20h.01M7 20v-4M12 20v-8M17 20V8M22 4v16")
    val Pause = stroked("pause", "M8 4v16M16 4v16")
    val PauseBold = stroked("pause-bold", "M8 4v16M16 4v16", 3f)
}

/** Digits that keep their width while they tick. */
internal fun TextStyle.ticking(): TextStyle = copy(fontFeatureSettings = "tnum, lnum")

/** `.q-foot`'s 26 dp to the screen's edge, or clear of the tab bar where there is one. */
@Composable
internal fun footBottom(): Dp {
    val bar = LocalBarClearance.current
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return if (bar > 0.dp) bar + 8.dp else maxOf(26.dp, inset + 4.dp)
}

/**
 * A `.q-head` over a `.q-full` page with an optional pinned `.q-foot`. The page is at least as tall as its room, so a weighted
 * spacer in [content] can push what follows it to the bottom.
 */
@Composable
internal fun RunPage(
    title: String,
    small: String?,
    onBack: (() -> Unit)?,
    scroll: ScrollState = rememberScrollState(),
    dot: Boolean = false,
    quietDot: Boolean = false,
    foot: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        KitHeader(title, small, onBack = onBack, dot = dot, quietDot = quietDot, actions = actions)
        val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val below = if (foot == null) maxOf(LocalBarClearance.current, inset) else 0.dp
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = below + 30.dp),
                content = content,
            )
        }
        if (foot != null) Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = footBottom())) { foot() }
    }
}

/** A figure that shrinks to the width it has, so a run over an hour or a large font never turns into an ellipsis. */
@Composable
internal fun FitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        val fit = if (width > constraints.maxWidth) constraints.maxWidth / width.toFloat() else 1f
        QalaText(text, Modifier.fillMaxWidth(), style.copy(fontSize = style.fontSize * fit, lineHeight = style.lineHeight * fit), color, textAlign, maxLines = 1)
    }
}

/** `.q-figs3`: value and label pairs, three to a line, the name over the number. */
@Composable
internal fun FigGrid(figures: List<Pair<String, String>>) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        figures.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (value, label) ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        CapsText(label, style = KitType.title(11, 1.3f), color = Qala.colors.fgMuted, maxLines = 1)
                        FitText(value, KitType.title(36, 1.1f), Qala.colors.fg)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** `.q-stamp`: red capitals in a red box, set crooked. */
@Composable
internal fun Stamp(text: String, size: Int, modifier: Modifier = Modifier, fill: Color = Color.Transparent, pad: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) {
    CapsText(
        text,
        modifier.rotate(-7f).background(fill).border(3.dp, Kit.Red).padding(pad),
        KitType.title(size, 1.1f),
        Kit.Red,
        maxLines = 1,
    )
}

/** `.ledger`: the splits, and against [ghost] by how many seconds a mile (or kilometre) each was up or down on the last run. */
@Composable
internal fun SplitsCard(splits: List<RunSplit>, unit: WeightUnit, ghost: Ghost? = null) {
    if (splits.isEmpty()) return
    val word = distanceUnit(unit)
    KitBox(
        "Splits",
        Modifier,
        trailing = ghost?.let { { QalaText("against ${it.name}", style = KitType.ui(11f, italic = true), color = Kit.Sand, maxLines = 1) } },
    ) {
        val mono = KitType.mono(12.5f, FontWeight.Medium)
        splits.forEachIndexed { i, s ->
            val pace = if (s.distM > 0) s.sec / s.distM else null
            val diff = pace?.let { mine -> ghost?.splitPace(i)?.let { ((it - mine) * unitMeters(unit)).roundToInt() } }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                QalaText("${s.index}", Modifier.width(20.dp), mono, Qala.colors.fg)
                QalaText(distanceText(s.distM, unit), Modifier.width(44.dp), mono, Qala.colors.fgMuted)
                QalaText("${paceText(pace, unit)} / $word", Modifier.weight(1f), mono, Qala.colors.fg, maxLines = 1)
                if (ghost != null) {
                    QalaText(
                        diff?.let { "${if (it >= 0) "▲" else "▼"} ${abs(it)}s" }.orEmpty(),
                        Modifier.width(54.dp),
                        KitType.mono(11.5f, FontWeight.Medium),
                        if (diff != null && diff >= 0) Kit.Red else Qala.colors.fgMuted,
                        maxLines = 1,
                    )
                }
                QalaText(s.hrAvg?.let { it.toInt().toString() } ?: "", Modifier.width(28.dp), mono, Qala.colors.fgMuted, TextAlign.End)
            }
        }
    }
}
