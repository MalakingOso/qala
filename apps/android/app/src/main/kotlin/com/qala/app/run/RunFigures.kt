package com.qala.app.run

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.design.LocalTitleFamily
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash

/** A small upper-case label on the wash. */
@Composable
internal fun WashLabel(text: String, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Unspecified) =
    QalaText(text.uppercase(), modifier, Wash.Kicker, Wash.Text2, textAlign, maxLines = 1)

/** A label over a figure, straight on the wash. */
@Composable
internal fun WashFigure(label: String, value: String, size: Int, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) {
    Column(modifier) {
        WashLabel(label, Modifier.fillMaxWidth(), textAlign)
        FitFigure(value, size, Modifier.padding(top = 4.dp), textAlign)
    }
}

/** Value and label pairs as figures, three to a row. */
@Composable
internal fun WashFigureGrid(figures: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        figures.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (value, label) -> WashFigure(label, value, 30, Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * A figure in the title face, white with the wash's text shadow. It shrinks to the width it has, so a run of an hour or a large font
 * scale never turns it into an ellipsis.
 */
@Composable
internal fun FitFigure(text: String, size: Int, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) {
    val measurer = rememberTextMeasurer()
    val style = QalaType.ticking.copy(
        fontFamily = LocalTitleFamily.current,
        fontSize = size.sp,
        lineHeight = (size * 1.1f).sp,
        letterSpacing = (-0.02).em,
        shadow = Wash.TextShadow,
    )
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
        val fit = if (width > constraints.maxWidth) constraints.maxWidth / width.toFloat() else 1f
        QalaText(text, Modifier.fillMaxWidth(), style.copy(fontSize = style.fontSize * fit, lineHeight = style.lineHeight * fit), Wash.Text, textAlign, maxLines = 1)
    }
}
