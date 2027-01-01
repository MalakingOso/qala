package com.qala.app.today

import com.qala.design.KitLink
import com.qala.design.KitType
import com.qala.design.kitCard
import com.qala.design.OnCard
import com.qala.design.Kit
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qala.app.LocalAppContainer
import com.qala.app.skip.apply
import com.qala.app.skip.skipIcon
import com.qala.app.skip.undoWrites
import com.qala.data.today.DayKind
import com.qala.design.GroupLabel
import com.qala.design.IconTile
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaTokens
import com.qala.design.QalaType
import com.qala.design.SecondaryButton
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/* What the cards on Today draw: the peek of the closed drawer, and the status, readiness, run, week and weight cards in the list. */

internal val BodyStyle = QalaType.body.copy(fontSize = 13.sp, lineHeight = 19.sp)

/** A whole card as one tap target, without a ripple, as the links on it are. */
internal fun Modifier.opens(label: String, open: () -> Unit): Modifier =
    clickable(interactionSource = null, indication = null, onClickLabel = label, role = Role.Button, onClick = open)

/** What the drawer shows while it is closed: the top of the next card or two, cut off by the tab bar. Decoration, not read out. */
@Composable
internal fun PeekTile(card: InfoCard, modifier: Modifier = Modifier) {
    OnCard {
        Column(modifier.heightIn(min = 76.dp).kitCard().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
            QalaText(card.kicker, style = KitType.ui(11f), color = Qala.colors.fgMuted, maxLines = 1)
            QalaText(unbroken(card.title).uppercase(), Modifier.padding(vertical = 2.dp), KitType.title(15, 1.3f), Qala.colors.fg, maxLines = 1)
            card.lines.firstOrNull()?.let { QalaText(it, style = KitType.ui(11f), color = Qala.colors.fgMuted, maxLines = 1) }
        }
    }
}

/**
 * The status card (mockups/m4-status-banner.html option B, with the question inline): the reason, how long, what it means
 * for the plan, Undo and Change. From a sick span's second day the "Feeling better?" question sits under them, once per
 * session. The head is a heading and a polite live region, so a status appearing or changing is spoken and the card stays
 * reachable by heading navigation.
 */
@Composable
internal fun StatusContent(card: StatusCard, model: TodayModel, ui: TodayUiState, onGo: (Destination) -> Unit) {
    val c = Qala.colors
    val container = LocalAppContainer.current
    val status = model.dayStatus ?: return
    val date = model.plan.date
    val ask = feelingBetterDue(card, container.feelingBetterAsked)
    // Writes run on the container's scope: the card goes away when the snapshot catches up, and a Room write must not be cancelled with it.
    fun end() = container.scope.launch { container.availability.apply(undoWrites(status, date)) }

    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(skipIcon(card.reason))
            Column {
                QalaText(card.head, Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, QalaType.cardTitle)
                QalaText(card.whenLine, style = QalaType.hint, color = Qala.colors.fgMuted)
            }
        }
        QalaText(card.line, Modifier.padding(top = 10.dp), BodyStyle, Qala.colors.fgSecondary)
        card.note?.let { QalaText("Note: $it", Modifier.padding(top = 4.dp), QalaType.hint, Qala.colors.fgMuted) }
    }
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        SecondaryButton(
            "Undo",
            onClick = { end() },
            modifier = Modifier.semantics { contentDescription = card.undoDescription },
            small = true,
            icon = QalaIcons.Undo2,
        )
        KitLink("Change", onClick = { ui.skip.show(model.skip) }, Modifier.semantics { contentDescription = "Change today's status" }.padding(horizontal = 10.dp))
    }
    card.vacationWorkout?.let { bw ->
        RuledSection {
            QalaText("Bodyweight workout · ${bw.dayName}", Modifier.semantics { heading() }, QalaType.bodyStrong, Qala.colors.fg)
            QalaText(
                bw.doneLine ?: "Zero-equipment · 3-day rotation",
                Modifier.padding(top = 2.dp),
                BodyStyle,
                Qala.colors.fgSecondary,
            )
            bw.startLabel?.let { label ->
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(
                        label,
                        onClick = { onGo(bw.startTo) },
                        modifier = Modifier.weight(1f),
                        icon = if (bw.startTo == Destination.WarmUp) QalaIcons.Flame else QalaIcons.Dumbbell,
                    )
                    if (bw.showWarmup) {
                        SecondaryButton(
                            "Warm-up",
                            onClick = { onGo(Destination.WarmUp) },
                            icon = QalaIcons.Flame,
                        )
                    }
                }
            }
        }
    }
    if (ask) {
        RuledSection {
            QalaText("Feeling better?", Modifier.semantics { heading() }, QalaType.bodyStrong, Qala.colors.fg)
            QalaText(card.ask!!.text, Modifier.padding(top = 2.dp), BodyStyle, Qala.colors.fgSecondary)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("I am better", onClick = { container.feelingBetterAsked = true; end() }, modifier = Modifier.weight(1f))
                SecondaryButton("Still sick", onClick = { container.feelingBetterAsked = true }, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** A part of a card set off by a rule across its top. */
@Composable
private fun RuledSection(content: @Composable ColumnScope.() -> Unit) {
    val rule = Qala.colors.border
    Column(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .drawBehind { drawRect(rule, Offset.Zero, Size(size.width, QalaTokens.borderWidth.toPx())) }
            .padding(top = 12.dp + QalaTokens.borderWidth),
        content = content,
    )
}

@Composable
internal fun ReadinessTile(card: InfoCard, onGo: (Destination) -> Unit, modifier: Modifier = Modifier) {
    val parts = card.title.split(" / ")
    OnCard {
        Column(modifier.kitCard().padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                QalaText(card.kicker.uppercase(), style = QalaType.groupLabel, color = Kit.RedOnCard, maxLines = 1)
                if (parts.size == 2) {
                    Row(Modifier.padding(top = 8.dp).semantics { heading() }, verticalAlignment = Alignment.Bottom) {
                        QalaText(parts[0], style = QalaType.figure.copy(fontSize = 48.sp, lineHeight = 48.sp), color = Qala.colors.fg, maxLines = 1)
                        QalaText(" / ${parts[1]}", Modifier.padding(bottom = 6.dp), QalaType.figureUnit, Qala.colors.fgMuted, maxLines = 1)
                    }
                } else {
                    QalaText(card.title, Modifier.padding(top = 8.dp).semantics { heading() }, QalaType.cardTitle, Qala.colors.fg)
                }
            }
            Column(Modifier.padding(top = 12.dp)) {
                card.lines.forEach { QalaText(it, Modifier.padding(top = 4.dp), BodyStyle, Qala.colors.fgSecondary) }
                card.action?.let { KitLink(it.label, onClick = { onGo(it.to) }, Modifier.padding(top = 8.dp), go = true) }
            }
        }
    }
}

@Composable
internal fun InfoContent(card: InfoCard, onGo: (Destination) -> Unit) {
    val c = Qala.colors
    GroupLabel(card.kicker)
    QalaText(unbroken(card.title), Modifier.padding(top = 4.dp).semantics { heading() }, QalaType.cardTitle)
    card.lines.forEach { QalaText(it, Modifier.padding(top = 6.dp), BodyStyle, Qala.colors.fgSecondary) }
    card.action?.let { KitLink(it.label, onClick = { onGo(it.to) }, Modifier.padding(top = 8.dp), go = true) }
}

@Composable
internal fun WeekContent(card: WeekCard, onGo: (Destination) -> Unit) {
    val c = Qala.colors
    GroupLabel(card.kicker)
    QalaText(card.title, Modifier.padding(top = 4.dp).semantics { heading() }, QalaType.cardTitle)
    val scale = card.cells.maxOf { maxOf(it.planned, it.done) }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        card.cells.forEach { cell -> WeekDay(cell, scale, Modifier.weight(1f)) }
    }
    card.caption?.let { QalaText(it, Modifier.padding(top = 10.dp), BodyStyle, Qala.colors.fgSecondary) }
    card.action?.let { KitLink(it.label, onClick = { onGo(it.to) }, Modifier.padding(top = 8.dp), go = true) }
}

/**
 * One day of the week card, in the web strip's vocabulary (DESIGN 6.3): a bar as tall as the day's load, filled by the
 * share done. Done is teal, today is ember, a later day is outlined, a rest day a dash, and a training day with nothing
 * planned yet a dashed outline. The glyph under the letter says lift, run or rest.
 */
@Composable
private fun WeekDay(cell: WeekCell, scale: Double, modifier: Modifier) {
    val c = Qala.colors
    val size = maxOf(cell.planned, cell.done)
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = cell.spoken }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (scale <= 0.0) 30.dp else 52.dp)           // a week with nothing in it needs no tall bars
                .drawBehind {
                    val stroke = 2.dp.toPx()
                    val radius = CornerRadius(3.dp.toPx())
                    val outline = if (cell.today) c.accent else if (cell.done > 0) c.progressFill else c.fgFaint
                    if (size <= 0.0) {
                        if (cell.training) {
                            val h = if (scale <= 0.0) this.size.height else this.size.height * 0.4f
                            drawRoundRect(
                                outline, Offset(stroke / 2, this.size.height - h + stroke / 2), Size(this.size.width - stroke, h - stroke), radius,
                                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                            )
                        } else {
                            drawRect(c.fgFaint, Offset(this.size.width * 0.3f, this.size.height - stroke), Size(this.size.width * 0.4f, stroke))
                        }
                    } else {
                        val h = maxOf((size / scale).toFloat() * this.size.height, 8.dp.toPx())
                        val top = this.size.height - h
                        val share = (cell.done / size).toFloat().coerceIn(0f, 1f)
                        if (share > 0f) {
                            val fillH = h * share
                            drawRoundRect(if (cell.today) c.accent else c.progressFill, Offset(0f, this.size.height - fillH), Size(this.size.width, fillH), radius)
                        }
                        drawRoundRect(
                            outline, Offset(stroke / 2, top + stroke / 2), Size(this.size.width - stroke, h - stroke), radius,
                            style = Stroke(stroke),
                        )
                    }
                },
        )
        QalaText(
            cell.letter,
            Modifier.padding(top = 4.dp),
            if (cell.reason != null) QalaType.tabLabel.copy(textDecoration = TextDecoration.LineThrough) else QalaType.tabLabel,
            if (cell.today) Qala.colors.accent else Qala.colors.fgMuted,
            maxLines = 1,
        )
        QalaIcon(
            when {
                cell.reason != null -> skipIcon(cell.reason)
                cell.kind == DayKind.LIFT -> QalaIcons.Dumbbell
                cell.kind == DayKind.RUN -> QalaIcons.SportShoe
                else -> QalaIcons.Bed
            },
            null,
            Modifier.padding(top = 3.dp),
            size = 12.dp,
            tint = Qala.colors.fgMuted,
        )
    }
}

/**
 * Two columns, 1.15 to 1, that fill from the first card (the tile, always the left column's first) down: every other card goes in the
 * column that leaves the two ending closest, the card last in the shorter one takes the difference, and the tile is never that card, so
 * it stays as tall as its contents. Heights come from the intrinsic measure at each column's width, so every card is measured once.
 */
@Composable
internal fun RiverColumns(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { cards, constraints ->
        val gap = 8.dp.roundToPx()
        val left = ((constraints.maxWidth - gap) * 1.15f / 2.15f).roundToInt()
        val widths = intArrayOf(left, constraints.maxWidth - gap - left)
        val heights = cards.map { card -> IntArray(2) { card.minIntrinsicHeight(widths[it]) } }
        // A guess is a bit mask: bit i - 1 puts card i in the right column. The tile (card 0) is always on the left.
        fun columnsOf(mask: Int) = IntArray(cards.size) { if (it == 0) 0 else (mask shr (it - 1)) and 1 }
        fun endsOf(columns: IntArray) = IntArray(2).also { ends -> columns.forEachIndexed { i, c -> ends[c] += heights[i][c] } }
        fun shorter(ends: IntArray) = if (ends[0] < ends[1]) 0 else 1
        fun lastIn(columns: IntArray, column: Int) = columns.indices.lastOrNull { columns[it] == column } ?: -1          // -1: nothing in that column
        val guesses = (0 until (1 shl (cards.size - 1).coerceAtLeast(0))).map(::columnsOf)
        val fine = guesses.filter { c -> endsOf(c).let { e -> e[0] == e[1] || lastIn(c, shorter(e)) > 0 } }
        val columns = (fine.ifEmpty { guesses }).minBy { c -> endsOf(c).let { e -> abs(e[0] - e[1]) } }
        val ends = endsOf(columns)
        val total = maxOf(ends[0], ends[1])
        val grown = heights.mapIndexed { i, h -> h[columns[i]] }.toIntArray()
        lastIn(columns, shorter(ends)).takeIf { it >= 0 && ends[0] != ends[1] }?.let { grown[it] += total - minOf(ends[0], ends[1]) }
        val placeables = cards.mapIndexed { i, card -> card.measure(Constraints.fixed(widths[columns[i]], grown[i])) }
        layout(constraints.maxWidth, total) {
            val y = IntArray(2)
            placeables.forEachIndexed { i, p ->
                p.placeRelative(if (columns[i] == 0) 0 else left + gap, y[columns[i]])
                y[columns[i]] += p.height
            }
        }
    }
}

private val Measure = Regex("(\\d) (mi|km|min|lb|kg|weeks)\\b")

/** A number and its unit stay on one line: a narrow tile was breaking "4.0 mi" into "4.0" and "mi". */
private fun unbroken(text: String): String = text.replace(Measure, "$1\u00A0$2")
