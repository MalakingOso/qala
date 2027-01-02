package com.qala.app.plan

import com.qala.design.KitType
import com.qala.design.KitLink
import com.qala.design.KitBox
import com.qala.design.CircleButton
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import com.qala.design.Qala
import com.qala.design.Kit
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.qala.app.skip.skipIcon
import com.qala.design.DayTabItem
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import kotlinx.coroutines.launch

/* The top of Plan: the block's weeks, the week's arrows, the way back to this week and a tile for each day; and the week's meter. */

/** How far a swipe on the week area has to go, in dp, before it changes the week. */
private const val WeekSwipeDp = 48f

/**
 * The week switcher and the day tabs. The area follows a horizontal drag at a third of the finger's distance and, past [WeekSwipeDp],
 * changes the week: left is the next one, right the one before, and both stop at the ends of the plan.
 */
@Composable
internal fun WeekArea(model: PlanModel, todayWeekday: Int, onNav: (PlanNav) -> Unit, modifier: Modifier = Modifier) {
    val nav = model.nav
    val bounds = model.bounds
    // The detector outlives recompositions, so it reads where the user is through these.
    val modelNow by rememberUpdatedState(model)
    val onNavNow by rememberUpdatedState(onNav)
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Column(
        modifier
            .graphicsLayer { translationX = pull.value }
            .pointerInput(Unit) {
                val threshold = WeekSwipeDp.dp.toPx()
                var total = 0f
                fun release() {
                    scope.launch { pull.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                }
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        val now = modelNow
                        if (total <= -threshold) onNavNow(now.nav.next(now.bounds)) else if (total >= threshold) onNavNow(now.nav.previous(now.bounds))
                        release()
                    },
                    onDragCancel = { release() },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        total += amount
                        scope.launch { pull.snapTo(total / 3f) }
                    },
                )
            },
    ) {
        model.block?.let { bar -> BlockWeeks(bar, onWeek = { onNav(nav.copy(offset = nav.offset + it - bar.current).within(bounds)) }) }
        WeekSwitcher(model.week, onPrevious = { onNav(nav.previous(bounds)) }, onNext = { onNav(nav.next(bounds)) })
        if (!model.week.onThisWeek) {
            KitLink("Back to this week", { onNav(nav.thisWeek(todayWeekday)) }, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
        }
        DayTabs(
            items = model.tabs.map { it.item() },
            onSelect = { onNav(nav.select(it)) },
            groupLabel = "Days of the week",
            Modifier.padding(top = 8.dp),
        )
    }
}

/** `.q-block`: a segment for each week of the block, red for the shown one and dark for those before it. */
@Composable
private fun BlockWeeks(bar: BlockBar, onWeek: (Int) -> Unit) {
    val c = Qala.colors
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(bar.weeks) { w ->
            val deload = bar.deloadLast && w == bar.weeks - 1
            val edge = when {
                w == bar.current -> Kit.Red
                w < bar.current -> c.fg
                else -> c.fg.copy(alpha = 0.2f)
            }
            QalaText(
                (if (deload) "Deload" else "Wk ${w + 1}").uppercase(),
                Modifier
                    .weight(if (deload) 1.35f else 1f)
                    .clickable(role = Role.Button, onClickLabel = "Week ${w + 1} of ${bar.weeks}") { onWeek(w) }
                    .drawBehind { drawRect(edge, size = Size(size.width, 8.dp.toPx())) }
                    .padding(top = 14.dp, bottom = 4.dp),
                KitType.title(11, 1.3f),
                if (w == bar.current) c.fg else c.fgMuted,
                TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

/**
 * `.q-weeksw`: a round arrow either side of the week's label and the dates under it. The label is a heading and a polite live
 * region, so moving to another week is spoken. An arrow with no week beyond it is dimmed and inert.
 */
@Composable
private fun WeekSwitcher(week: WeekBar, onPrevious: () -> Unit, onNext: () -> Unit) {
    val c = Qala.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(QalaIcons.ChevronLeft, "Previous week", onPrevious, size = 38.dp, enabled = week.canPrevious)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            QalaText(
                week.label.uppercase(),
                Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite; contentDescription = week.label },
                KitType.title(22, 1f),
                c.fg,
                TextAlign.Center,
                maxLines = 1,
            )
            QalaText(week.range, style = KitType.mono(11f), color = c.fgMuted, textAlign = TextAlign.Center, maxLines = 1)
        }
        CircleButton(QalaIcons.ChevronRight, "Next week", onNext, size = 38.dp, enabled = week.canNext)
    }
}

/**
 * `.q-days`: a bordered tile for each day of the week: the weekday over the day of the month, then a glyph. The picked one is filled
 * dark and today's reads in orange; a day skipped or not logged is struck through. Each tile answers to its [DayTabItem.description]
 * for a screen reader, and the row to [groupLabel].
 */
@Composable
private fun DayTabs(items: List<DayTabItem>, onSelect: (Int) -> Unit, groupLabel: String, modifier: Modifier = Modifier) {
    val c = Qala.colors
    Row(
        modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = groupLabel },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { i, item ->
            val ink = when {
                item.today -> Color(0xFFB8431A)
                item.selected -> Kit.Cream
                else -> c.fg
            }
            val strike = if (item.struck) TextDecoration.LineThrough else TextDecoration.None
            Column(
                Modifier
                    .weight(1f)
                    .background(if (item.selected) Kit.Card else Color.Transparent)
                    .border(2.dp, if (item.selected) Kit.Card else c.fg.copy(alpha = 0.26f))
                    .selectable(
                        selected = item.selected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(i) },
                    )
                    .semantics { contentDescription = item.description }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                QalaText(item.name.uppercase(), style = KitType.title(10, 1.2f).copy(textDecoration = strike), color = ink, maxLines = 1)
                QalaText(item.date, style = KitType.title(24, 1f).copy(textDecoration = strike), color = if (item.struck) ink.copy(alpha = 0.6f) else ink, maxLines = 1)
                if (item.half) {
                    Row(Modifier.height(15.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(11.dp).height(7.dp).background(Kit.Done))
                        Box(Modifier.width(11.dp).height(7.dp).border(1.5.dp, ink))
                    }
                } else {
                    QalaIcon(item.glyph, null, size = 15.dp, tint = ink)
                }
            }
        }
    }
}

/** `.q-meter`: the week's sets and distance so far as two thin bars. */
@Composable
internal fun WeekMeter(rows: List<MeterRow>) {
    if (rows.isEmpty()) return
    val c = Qala.colors
    Column(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in rows) {
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                QalaText(row.label, Modifier.width(40.dp), KitType.mono(11f, FontWeight.Medium), c.fg, maxLines = 1)
                val track = c.fg.copy(alpha = 0.18f)
                Box(
                    Modifier.weight(1f).height(9.dp).drawBehind {
                        drawRect(track)
                        drawRect(Kit.Red, size = Size(size.width * row.fraction, size.height))
                    },
                )
                QalaText(row.text, Modifier.width(82.dp), KitType.mono(11f, FontWeight.Medium), c.fg, TextAlign.End, maxLines = 1)
            }
        }
    }
}

/** "Where this block goes": each main lift now and where the plan's own jumps put it by the last hard week. */
@Composable
internal fun BlockClimb(climbs: List<Climb>) {
    if (climbs.isEmpty()) return
    KitBox(modifier = Modifier.padding(top = 12.dp)) {
        QalaText("WHERE THIS BLOCK GOES", Modifier.semantics { heading() }, KitType.title(28, 1f), Kit.Cream)
        QalaText("If you hit the top reps each week.", Modifier.padding(bottom = 4.dp), KitType.ui(13f, italic = true), Kit.Sand)
        climbs.forEachIndexed { i, climb ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .drawBehind { if (i < climbs.lastIndex) drawRect(Kit.Cream.copy(alpha = 0.14f), Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                    .padding(vertical = 8.dp)
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                QalaText(climb.name.uppercase(), Modifier.weight(1f), KitType.title(17, 1.05f), Kit.Cream)
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                    repeat(climb.bars) { k -> Box(Modifier.width(9.dp).height((10 + k * 6).dp).background(if (k <= climb.lit) Kit.Red else Kit.Cream.copy(alpha = 0.2f))) }
                }
                QalaText("${climb.weight} → ${climb.target}", Modifier.width(92.dp), KitType.mono(13f, FontWeight.Medium), Kit.Cream, TextAlign.End, maxLines = 1)
            }
        }
    }
}

private fun DayTab.item() = DayTabItem(
    name = name,
    date = date,
    glyph = when {
        reason != null -> skipIcon(reason)
        glyph == TabGlyph.Check -> QalaIcons.Check
        glyph == TabGlyph.Lift -> QalaIcons.Dumbbell
        glyph == TabGlyph.Run -> QalaIcons.SportShoe
        else -> QalaIcons.Bed
    },
    description = description,
    selected = selected,
    today = today,
    done = state == TabState.Done,
    struck = state == TabState.Skipped || state == TabState.NotLogged,
    half = half,
)
