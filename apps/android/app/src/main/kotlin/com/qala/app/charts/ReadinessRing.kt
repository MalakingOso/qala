package com.qala.app.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.qala.design.Kit
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaText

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
