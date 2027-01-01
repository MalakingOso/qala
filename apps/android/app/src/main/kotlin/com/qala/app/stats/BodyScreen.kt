package com.qala.app.stats

import com.qala.design.KitSwitch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.charts.GraphDates
import com.qala.app.charts.GraphKey
import com.qala.app.charts.GraphLine
import com.qala.app.charts.GraphReadOut
import com.qala.app.charts.KitGraph
import com.qala.app.charts.LedgerRows
import com.qala.app.charts.ReadinessRing
import com.qala.app.today.againstAverage
import com.qala.app.today.parseBodyWeightKg
import com.qala.app.today.scorePoints
import com.qala.app.today.trimNumber
import com.qala.app.today.unitName
import com.qala.app.today.weightIn
import com.qala.data.core.DatedValue
import com.qala.data.db.BodyWeightEntity
import com.qala.data.engine.EngineSnapshot
import com.qala.data.engine.LatestWeight
import com.qala.data.model.WeightUnit
import com.qala.data.stats.BodyStats
import com.qala.data.stats.Stats
import com.qala.design.CapsText
import com.qala.design.Kit
import com.qala.design.KitBox
import com.qala.design.KitLink
import com.qala.design.KitRow
import com.qala.design.KitTitle
import com.qala.design.KitType
import com.qala.design.LocalBarClearance
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.SecondaryButton
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The dots of the readiness line's days (`.q-graph circle.past`). */
private val PastDot = Color(0xFF756E68)

/**
 * Body (mockups/gym-punk/more.js): the weigh-in, today's readiness with its ring and last seven days, a prompt to check in until today's
 * is done, the weight line against its 7-day average and the past weigh-ins. [onCheckIn] opens the check-in.
 */
@Composable
fun BodyScreen(snapshot: EngineSnapshot, scroll: ScrollState, onCheckIn: () -> Unit) {
    val container = LocalAppContainer.current
    val stats by produceState<BodyStats?>(null, snapshot) {
        value = withContext(container.env.work) { Stats.body(snapshot, container.env.clock.nowMs(), container.env.clock.zone) }
    }
    val unit = snapshot.unit
    val readiness = snapshot.readiness
    // The engine's scores are 0 to 1; the page reads them on the web's 0 to 100.
    val score = readiness?.today?.score?.let { scorePoints(it.coerceIn(0.0, 1.0)) }
    val average = readiness?.average28d?.let { scorePoints(it.coerceIn(0.0, 1.0)) }
    val checkedIn = readiness?.checkedInToday == true
    val s = stats
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll)) {
        KitTitle("Body", "Recovery and weight")
        Column(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = LocalBarClearance.current + 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LogWeightCard(unit, snapshot.latestWeight)
            ReadinessCard(score, average, checkedIn, s?.readiness.orEmpty())
            if (!checkedIn) CheckInCard(score != null, onCheckIn)
            if (s == null) Note("Reading your history.") else WeightCard(s.weights, unit)
            PastWeighIns(unit)
        }
    }
}

/**
 * Today's readiness: a headline against the 28-day [average], the ring, and the last days' line with the average dashed across it. The
 * ring keeps its own description; the Table switch lists the days instead.
 */
@Composable
private fun ReadinessCard(score: Int?, average: Int?, checkedIn: Boolean, curve: List<DatedValue>) {
    var table by rememberSaveable { mutableStateOf(false) }
    val headline = when {
        score == null -> "Not enough history yet."
        average == null -> "No 28-day average yet"
        else -> againstAverage(score, average)
    }
    val note = listOfNotNull(average?.let { "28-day average $it" }, "checked in today".takeIf { checkedIn }).joinToString(" · ")
    KitBox("Readiness today", trailing = if (curve.isEmpty()) null else { { TableLink("Readiness", table) { table = !table } } }) {
        val c = Qala.colors
        Column(Modifier.padding(bottom = 8.dp)) {
            CapsText(headline, style = KitType.title(20, 1.15f), color = c.fg)
            if (note.isNotEmpty()) QalaText(note, style = KitType.mono(11.5f), color = c.fgMuted)
        }
        if (table) {
            LedgerRows(curve.map { weekday(it.date, TextStyle.SHORT) to "${it.value.roundToInt()}" })
        } else {
            ReadinessRing(score, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp), average)
            if (curve.isNotEmpty()) {
                val values = curve.map { it.value }
                var picked by remember(curve) { mutableIntStateOf(curve.lastIndex) }
                val at = picked.coerceIn(0, curve.lastIndex)
                QalaText(
                    "Readiness, last ${values.size} days" + (average?.let { " · avg $it" } ?: ""),
                    Modifier.padding(bottom = 6.dp), KitType.mono(11.5f), c.fgMuted,
                )
                GraphReadOut(weekday(curve[at].date, TextStyle.SHORT), listOf("readiness" to "${values[at].roundToInt()}"))
                val line = GraphLine(values, c.fg, dot = 4.5f, dotColor = PastDot)
                KitGraph(
                    lines = listOfNotNull(line, average?.let { avg -> GraphLine(List(values.size) { avg.toDouble() }, c.fgMuted, dashed = true) }),
                    height = 96,
                    picked = at,
                    onPick = { picked = it },
                    description = "Readiness each day for the last ${values.size} days, from ${values.first().roundToInt()} to " +
                        "${values.last().roundToInt()} out of 100" + (average?.let { ", against a 28-day average of $it." } ?: "."),
                )
                GraphDates(curve.map { weekday(it.date, TextStyle.NARROW) })
            }
        }
    }
}

/** "Check-in" with the way to the check-in, for a day that has none yet. */
@Composable
private fun CheckInCard(hasScore: Boolean, onCheckIn: () -> Unit) {
    KitBox("Check-in") {
        QalaText(
            if (hasScore) "An estimate from your training. Check in to firm it up." else "Your first check-in sets it. The 28-day average builds as you check in.",
            Modifier.padding(bottom = 4.dp), KitType.ui(14f), Qala.colors.fg,
        )
        PrimaryButton("Check in", onCheckIn)
    }
}

/** The weigh-in: one number in the lifter's unit, saved as today's weight. Weighing again today replaces it. */
@Composable
private fun LogWeightCard(unit: WeightUnit, latest: LatestWeight?) {
    val container = LocalAppContainer.current
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    var text by rememberSaveable { mutableStateOf("") }
    val kg = parseBodyWeightKg(text, unit)
    val save: () -> Unit = {
        if (kg != null) {
            // The container's scope, not the screen's: leaving the tab must not cancel a Room write half way.
            container.scope.launch { container.weights.logToday(kg) }
            text = ""
            focus.clearFocus()
        } else {
            field.requestFocus()          // nothing to log yet, so Log asks for the number
        }
    }
    val word = unitName(unit)
    KitBox("Weigh-in") {
        QalaText(
            latest?.let { "Last: ${weightIn(unit, it.kg)} $word on ${dayLabel(it.date)}" } ?: "Log your weight to start the trend.",
            Modifier.padding(bottom = 6.dp), KitType.mono(11.5f), Qala.colors.fgMuted,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            WeightField(text, { text = it }, latest?.let { weightIn(unit, it.kg) } ?: "0.0", "Body weight in $word", save, Modifier.weight(1f).focusRequester(field))
            QalaText(word, style = KitType.ui(14f), color = Qala.colors.fg)
            // The button fills the width it is offered, so it is told to take only what its label needs.
            PrimaryButton("Log", save, Modifier.width(IntrinsicSize.Max).height(44.dp))
        }
    }
}

/** `.q-search`: the outlined pill a weight is typed in. [label] is what TalkBack calls it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeightField(value: String, onValueChange: (String) -> Unit, placeholder: String, label: String, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val c = Qala.colors
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val style = KitType.ui(14f)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .bringIntoViewRequester(bringIntoView)
            // The keyboard slides in after focus lands and shrinks the scroll area; once it has, show the whole field.
            .onFocusChanged { if (it.isFocused) scope.launch { delay(350); bringIntoView.bringIntoView() } }
            .border(2.dp, c.fg, RoundedCornerShape(22.dp))
            .semantics { contentDescription = label }
            .heightIn(min = 42.dp)
            .padding(start = 14.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
        textStyle = style.copy(color = c.fg),
        singleLine = true,
        cursorBrush = SolidColor(c.fg),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) QalaText(placeholder, style = style, color = c.fgMuted, maxLines = 1)
                inner()
            }
        },
    )
}

private const val PastShown = 8

/** Every weigh-in, newest first: tap one to change its weight or delete it. Shows the latest [PastShown] until told to show all. */
@Composable
private fun PastWeighIns(unit: WeightUnit) {
    val container = LocalAppContainer.current
    val all by container.weights.weights.collectAsState(emptyList())
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    if (all.isEmpty()) return
    val rows = all.asReversed()
    val shown = if (showAll) rows else rows.take(PastShown)
    val more = rows.size > PastShown
    KitBox("Past weigh-ins") {
        shown.forEachIndexed { i, row ->
            key(row.id) {
                WeighInRow(row, unit, open = openId == row.id, last = !more && i == shown.lastIndex, onOpen = { openId = row.id }, onClose = { openId = null })
            }
        }
        if (more) KitSwitch("Latest", "All ${rows.size}", showAll, { showAll = !showAll }, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
    }
}

/** One past weigh-in: its day and weight, or once tapped the field to change it, with Save, Delete and Cancel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeighInRow(row: BodyWeightEntity, unit: WeightUnit, open: Boolean, last: Boolean, onOpen: () -> Unit, onClose: () -> Unit) {
    val word = unitName(unit)
    if (!open) {
        KitRow(
            dayLabel(row.date),
            onClick = onOpen,
            last = last,
            trailing = { QalaText("${weightIn(unit, row.kg)} $word", style = KitType.mono(12f), color = Qala.colors.fgMuted) },
        )
        return
    }
    val container = LocalAppContainer.current
    val focus = LocalFocusManager.current
    var text by rememberSaveable(row.id) { mutableStateOf(weightIn(unit, row.kg)) }
    val kg = parseBodyWeightKg(text, unit)
    val save = {
        if (kg != null) {
            container.scope.launch { container.weights.log(row.date, kg, row.id) }
            focus.clearFocus()
            onClose()
        }
    }
    val c = Qala.colors
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val centre = Modifier.align(Alignment.CenterVertically)
        QalaText(dayLabel(row.date), centre.weight(1f), KitType.ui(14f, FontWeight.SemiBold), c.fg)
        WeightField(text, { text = it }, weightIn(unit, row.kg), "Body weight in $word", { save() }, centre.width(90.dp))
        SecondaryButton("Save", { save() }, centre.height(44.dp), small = true, enabled = kg != null)
        // The mock's `.q-alt.danger`: the same outlined pill with its word in the red that reads on a card.
        val pill = RoundedCornerShape(Kit.PillRadius)
        Box(
            centre
                .height(44.dp)
                .clip(pill)
                .border(2.dp, c.fg, pill)
                .clickable(role = Role.Button) { container.scope.launch { container.weights.delete(row.id) }; onClose() }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            QalaText("Delete", style = KitType.title(14, 1.3f), color = Kit.RedOnCard, maxLines = 1)
        }
        KitLink("Cancel", onClose, centre)
    }
}

/** Each weigh-in's day, weight and the mean of the weigh-ins in the seven days up to it, in the unit the values are in. */
private fun sevenDayMeans(weights: List<DatedValue>): List<Double> {
    val days = weights.map { LocalDate.parse(it.date.take(10)) }
    return days.map { day -> weights.filterIndexed { i, _ -> days[i] <= day && days[i] > day.minusDays(7) }.map { it.value }.average() }
}

/** The weigh-ins against their 7-day average. */
@Composable
private fun WeightCard(weights: List<DatedValue>, unit: WeightUnit) {
    var table by rememberSaveable { mutableStateOf(false) }
    val word = unitName(unit)
    val chartable = weights.size > 1
    KitBox("Body weight", trailing = if (!chartable) null else { { TableLink("Body weight", table) { table = !table } } }) {
        val c = Qala.colors
        QalaText(
            "${weights.size} ${if (weights.size == 1) "weigh-in" else "weigh-ins"} · $word",
            Modifier.padding(bottom = 6.dp), KitType.mono(11.5f), c.fgMuted,
        )
        if (!chartable) {
            QalaText(if (weights.isEmpty()) "No weigh-ins yet." else "One weigh-in so far. The trend needs a few.", style = KitType.ui(13f), color = c.fg)
        } else {
            // The weigh-ins are already in the lifter's unit.
            val values = weights.map { it.value }
            val means = remember(weights) { sevenDayMeans(weights) }
            if (table) {
                LedgerRows(weights.indices.reversed().map { dayLabel(weights[it].date) to "${fig(values[it])} · avg ${fig(means[it])}" })
            } else {
                var picked by remember(weights) { mutableIntStateOf(weights.lastIndex) }
                val at = picked.coerceIn(0, weights.lastIndex)
                GraphReadOut(dayLabel(weights[at].date), listOf("weighed" to fig(values[at]), "average" to fig(means[at])))
                KitGraph(
                    lines = listOf(GraphLine(values, c.fg), GraphLine(means, Kit.Red)),
                    height = 120,
                    picked = at,
                    onPick = { picked = it },
                    description = "Body weight over ${values.size} weigh-ins, from ${trimNumber(tenth(values.first()))} to ${trimNumber(tenth(values.last()))} $word.",
                )
                GraphDates(listOf(dayLabel(weights.first().date), dayLabel(weights.last().date)))
                GraphKey("Weigh-ins", "7-day average")
            }
        }
    }
}

/** "Thu" or "T": the day under a point of the readiness line. */
private fun weekday(date: String, style: TextStyle): String = LocalDate.parse(date.take(10)).dayOfWeek.getDisplayName(style, Locale.US)
