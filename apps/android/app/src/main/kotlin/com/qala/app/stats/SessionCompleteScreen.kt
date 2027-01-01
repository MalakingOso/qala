package com.qala.app.stats

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.run.elapsedText
import com.qala.app.today.muscleName
import com.qala.app.today.trimNumber
import com.qala.app.today.unitName
import com.qala.app.workout.SessionSummary
import com.qala.app.workout.groupedWeight
import com.qala.design.FlowBottomBar
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitHeader
import com.qala.design.KitType
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText

/**
 * Opened after Finish workout, on the wash under [WashScrim.Board3] (S51 board Session): the figures and the charts are drawn straight
 * on it, and Done is pinned. [saveError] is the message when the save failed and the workout was kept.
 */
@Composable
fun SessionCompleteScreen(scroll: ScrollState, onDone: () -> Unit, onToday: () -> Unit = onDone) {
    val container = LocalAppContainer.current
    val summary by container.workout.summary.collectAsState()
    val saveError by container.workout.saveError.collectAsState()
    val s = summary
    Column(Modifier.fillMaxSize()) {
        KitHeader(if (saveError != null) "Not saved" else "Session complete", s?.dayName)
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            saveError?.let { KitBox { QalaText(it, style = KitType.ui(14f), color = Qala.colors.fg) } }
            if (s == null) {
                KitBox { QalaText("There is no workout to show.", style = KitType.ui(13f, italic = true), color = Qala.colors.fgMuted) }
            } else {
                SummaryBody(s)
            }
        }
        FlowBottomBar(onWash = true) {
            PrimaryButton(if (saveError != null) "Back to Today" else "Done", if (saveError != null) onToday else onDone, large = true)
        }
    }
}

/** `.q-stats`: a small caps label over a 58 sp figure. A time of an hour or more ("1:05:20") drops to 44 so the three stay on one line. */
@Composable
private fun SummaryFigure(label: String, value: String) {
    Column {
        QalaText(label.uppercase(), style = KitType.title(12, 1.35f), color = Qala.colors.fgMuted)
        QalaText(value, style = KitType.title(if (value.length > 5) 44 else 58, 1f), color = Qala.colors.fg, maxLines = 1)
    }
}

@Composable
private fun SummaryBody(s: SessionSummary) {
    val lift = unitName(s.unit)
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
        // The same total the time split shows: the warm-up, the lifting and the resting.
        SummaryFigure("Time", elapsedText(((s.warmupSec ?: 0) + s.liftSec + s.restSec).toDouble()))
        SummaryFigure("Sets", "${s.sets}")
        if (s.moved > 0) SummaryFigure("Moved, $lift", groupedWeight(s.moved))
    }
    if (s.next.isNotEmpty()) {
        KitBox("Next time") {
            s.next.forEach { n ->
                LedgerRow(n.name, buildAnnotatedString {
                    if (n.up) withStyle(SpanStyle(color = Kit.RedOnCard)) { append("▲ ") }
                    append("${trimNumber(n.weight)} $lift")
                    if (!n.up) append(" again")
                })
            }
        }
    }
    // The warm-up slice is left out when it was not measured; the colours belong to the slices, so the others do not shift.
    val parts = listOfNotNull(
        Triple("Lifting", s.liftSec, Kit.Red),
        Triple("Resting", s.restSec, Kit.Cream),
        s.warmupSec?.takeIf { it > 0 }?.let { Triple("Warm-up", it, Color(0xFFB8A888)) },
    )
    val total = parts.sumOf { it.second }
    KitBox("Time split") {
        Row(
            Modifier.semantics(mergeDescendants = true) { contentDescription = "Where the time went, ${elapsedText(total.toDouble())} in all: " + parts.joinToString(", ") { "${it.first} ${elapsedText(it.second.toDouble())}" } },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // `.q-split i`: a 96 dp ring.
            Box(
                Modifier.size(96.dp).drawBehind {
                    val w = 17.dp.toPx()
                    var from = -90f
                    parts.forEach { (_, seconds, color) ->
                        val sweep = if (total > 0) seconds * 360f / total else 0f
                        drawArc(color, from, sweep, useCenter = false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w))
                        from += sweep
                    }
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                parts.forEach { (name, seconds, color) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(color))
                        QalaText("$name ${elapsedText(seconds.toDouble())}", style = KitType.mono(12f, FontWeight.Medium), color = Qala.colors.fg)
                    }
                }
            }
        }
    }
    if (s.setsByMuscle.isNotEmpty()) {
        val top = s.setsByMuscle.take(8)
        val most = top.maxOf { it.second }.coerceAtLeast(1)
        KitBox("Sets by muscle") {
            top.forEach { (muscle, sets) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    QalaText(muscleName(muscle).replaceFirstChar { it.uppercase() }, Modifier.width(120.dp), KitType.ui(13f), Qala.colors.fg, maxLines = 1)
                    Box(Modifier.width((110 * sets / most).dp).height(10.dp).background(Kit.Red))
                    QalaText("$sets", Modifier.weight(1f), KitType.mono(13f, FontWeight.Medium), Qala.colors.fg, TextAlign.End)
                }
            }
        }
    }
    if (s.e1rms.isNotEmpty()) {
        KitBox("Estimated 1RM today") {
            s.e1rms.forEach { e -> LedgerRow(e.name, AnnotatedString("${Math.round(e.e1rm)} $lift")) }
        }
    }
}

/** `.ledger` row: a name, and its value in mono at the end. */
@Composable
private fun LedgerRow(label: String, value: AnnotatedString) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        QalaText(label, Modifier.weight(1f), KitType.ui(13f), Qala.colors.fg)
        QalaText(value, style = KitType.mono(13f, FontWeight.Medium), color = Qala.colors.fg, maxLines = 1)
    }
}
