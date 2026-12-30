package com.qala.app.plan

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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.qala.app.skip.skipIcon
import com.qala.design.DayTabItem
import com.qala.design.GlassButton
import com.qala.design.LinkButton
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.Wash
import kotlinx.coroutines.launch

/* The top of Plan, over the wash: the week's arrows, the way back to this week and a tab for each day. */

/** How far a swipe on the week area has to go, in dp, before it changes the week. */
private const val WeekSwipeDp = 48f

/**
 * The week switcher and the day tabs. The area follows a horizontal drag at a third of the finger's distance and, past [WeekSwipeDp],
 * changes the week: left is the next one, right the one before, and both stop at the ends of the plan.
 */
@Composable
internal fun WeekArea(model: PlanModel, todayWeekday: Int, onNav: (PlanNav) -> Unit) {
    val nav = model.nav
    val bounds = model.bounds
    // The detector outlives recompositions, so it reads where the user is through these.
    val modelNow by rememberUpdatedState(model)
    val onNavNow by rememberUpdatedState(onNav)
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Column(
        Modifier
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
        GlassWeekSwitcher(
            model.week,
            onPrevious = { onNav(nav.previous(bounds)) },
            onNext = { onNav(nav.next(bounds)) },
            Modifier.padding(top = 10.dp),
        )
        if (!model.week.onThisWeek) {
            LinkButton(
                "Back to this week",
                onClick = { onNav(nav.thisWeek(todayWeekday)) },
                Modifier.align(Alignment.CenterHorizontally),
                color = Wash.Text,
            )
        }
        GlassDayTabs(
            items = model.tabs.map { it.item() },
            onSelect = { onNav(nav.select(it)) },
            groupLabel = "Days of the week",
            Modifier.padding(top = 8.dp),
        )
    }
}

/**
 * `<  This week  >` over the wash: a glass arrow either side of the week's label and the dates under it. The label is a heading and
 * a polite live region, so moving to another week is spoken. An arrow with no week beyond it is dimmed and inert.
 */
@Composable
private fun GlassWeekSwitcher(week: WeekBar, onPrevious: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassButton(onPrevious, icon = QalaIcons.ChevronLeft, description = "Previous week", enabled = week.canPrevious)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            QalaText(
                week.label,
                Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
                QalaType.cardTitle.copy(fontSize = 16.sp, lineHeight = 20.sp, shadow = Wash.TextShadow),
                Wash.Text,
                TextAlign.Center,
                maxLines = 1,
            )
            QalaText(week.range, style = Wash.Small.copy(fontSize = 11.sp, lineHeight = 14.sp), color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, maxLines = 1)
        }
        GlassButton(onNext, icon = QalaIcons.ChevronRight, description = "Next week", enabled = week.canNext)
    }
}

/**
 * A glass pill for each day of the week: the weekday over the day of the month, then a glyph, sharing the width. The picked one is
 * the light chip and today's name reads in ember when it is not the one picked; a done day's glyph is teal, and a day skipped or not
 * logged is struck through. Each pill answers to its [DayTabItem.description] for a screen reader, and the row to [groupLabel].
 */
@Composable
private fun GlassDayTabs(items: List<DayTabItem>, onSelect: (Int) -> Unit, groupLabel: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = groupLabel },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { i, item ->
            val ink = if (item.selected) Wash.EmberInk else Wash.Text
            val strike = if (item.struck) TextDecoration.LineThrough else TextDecoration.None
            Column(
                Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 72.dp)
                    .background(if (item.selected) Wash.Text2 else Wash.GlassFill, shape)
                    .border(1.dp, if (item.selected) Color.Transparent else Wash.GlassBorder, shape)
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
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                QalaText(
                    item.name.uppercase(),
                    style = QalaType.tabLabel.copy(fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em, textDecoration = strike),
                    color = when {
                        item.selected -> Wash.EmberInk.copy(alpha = 0.72f)
                        item.today -> Wash.Ember
                        else -> Color.White.copy(alpha = 0.8f)
                    },
                    maxLines = 1,
                )
                QalaText(item.date, style = QalaType.log.copy(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textDecoration = strike), color = ink, maxLines = 1)
                QalaIcon(item.glyph, null, size = 16.dp, tint = if (item.selected) ink else if (item.done) Wash.Teal else Color.White.copy(alpha = 0.6f))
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
)
