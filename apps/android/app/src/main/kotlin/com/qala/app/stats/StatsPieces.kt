package com.qala.app.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.charts.ChartCard
import com.qala.app.today.trimNumber
import com.qala.design.GlassCard
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.glassInk
import com.qala.design.glassMuted
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/*
 * The stats screens (DESIGN 7.x, android-native 8): Progress (strength per main lift, this week's sets by muscle, the weeks of
 * running), Body (the readiness ring and line, the weight trend) and Session complete (the time split, sets by muscle, e1RM). Each
 * chart is a ChartCard: one TalkBack sentence and a table view. Left out on Android (DECISIONS S42): reps against intensity, the
 * Beamer 85% chart, the recovery body map and fatigue by muscle.
 */

/** "Nov 9" from a local date. */
internal fun dayLabel(date: String): String =
    LocalDate.parse(date.take(10)).let { "${it.month.getDisplayName(TextStyle.SHORT, Locale.US)} ${it.dayOfMonth}" }

internal fun tenth(v: Double) = Math.round(v * 10) / 10.0

/** [v] to a tenth, without a trailing ".0". */
internal fun fig(v: Double) = trimNumber(tenth(v))

internal val NoteStyle = QalaType.log.copy(fontSize = 11.sp, lineHeight = 14.sp)
internal val MetaStyle = QalaType.body.copy(fontSize = 12.sp, lineHeight = 16.sp)

/** The small upper-case line over a card's headline, in the card's quiet ink unless told otherwise. */
@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = glassMuted()) =
    QalaText(text.uppercase(), modifier, QalaType.groupLabel, color, maxLines = 1)

/** A line on a glass card for what is loading or missing. */
@Composable
internal fun GlassNote(text: String) {
    GlassCard(body = { QalaText(text, style = QalaType.hint, color = glassMuted()) })
}

/**
 * A glass card whose header is [head] (a figure and a headline, where [ChartCard]'s is a title and a line), with the Table and Chart switch at
 * its right and [chart] in the night panel. Same switch as [ChartCard]'s: two button labels and the same description. [chart] gives its own
 * semantics, so a ring in it keeps its description while a line beside it stands for a sentence.
 */
@Composable
internal fun HeroCard(
    title: String,
    table: List<Pair<String, String>>,
    head: @Composable ColumnScope.() -> Unit,
    chart: @Composable ColumnScope.() -> Unit,
) {
    var asTable by remember { mutableStateOf(false) }
    GlassCard(
        header = {
            Column(Modifier.weight(1f), content = head)
            if (table.isNotEmpty()) TableSwitch(title, asTable) { asTable = !asTable }
        },
        body = if (asTable) { { TableRows(table) } } else null,
        panel = if (asTable) null else chart,
    )
}

/** The Table / Chart switch: underlined glass ink, at least 44 dp square to touch. */
@Composable
private fun TableSwitch(title: String, asTable: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .widthIn(min = 44.dp)
            .heightIn(min = 44.dp)
            .semantics { contentDescription = if (asTable) "Show $title as a chart" else "Show $title as a table" }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        QalaText(
            if (asTable) "Chart" else "Table",
            style = QalaType.button.copy(fontSize = 13.sp, lineHeight = 18.sp, textDecoration = TextDecoration.Underline),
            color = glassInk(),
            maxLines = 1,
        )
    }
}

@Composable
private fun TableRows(rows: List<Pair<String, String>>) {
    Column(Modifier.fillMaxWidth()) {
        rows.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                QalaText(label, style = QalaType.log, color = glassMuted())
                QalaText(value, style = QalaType.log, color = glassInk())
            }
        }
    }
}
