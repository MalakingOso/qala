package com.qala.app.stats

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.charts.ChartCard
import com.qala.app.charts.ChartReference
import com.qala.app.charts.ChartSurface
import com.qala.app.charts.LineChart
import com.qala.app.charts.ReadinessRing
import com.qala.app.today.againstAverage
import com.qala.app.today.parseBodyWeightKg
import com.qala.app.today.scorePoints
import com.qala.app.today.trimNumber
import com.qala.app.today.unitName
import com.qala.app.today.weightIn
import com.qala.app.today.weightValue
import com.qala.data.core.DatedValue
import com.qala.data.core.WeightTrend
import com.qala.data.db.BodyWeightEntity
import com.qala.data.engine.EngineSnapshot
import com.qala.data.engine.LatestWeight
import com.qala.data.model.WeightUnit
import com.qala.data.stats.BodyStats
import com.qala.data.stats.Stats
import com.qala.design.GlassCard
import com.qala.design.GlassPage
import com.qala.design.LinkButton
import com.qala.design.PrimaryButton
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaTextField
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.glassInk
import com.qala.design.glassMuted
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Body on the Glass carrier: the readiness card (today's ring with the 28-day average tick, and the last seven days under it), a prompt to
 * check in until today's is done, and the weight line against its 7-day average, with the weigh-in field first. [onCheckIn] opens the check-in.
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
    GlassPage(scroll, head = { ScreenHead("Body", eyebrow = "Recovery and weight") }) {
        LogWeightCard(unit, snapshot.latestWeight)
        ReadinessCard(score, average, checkedIn, s?.readiness.orEmpty())
        if (!checkedIn) CheckInCard(score != null, onCheckIn)
        if (s == null) GlassNote("Reading your history.") else WeightCard(s.weights, unit, snapshot.weightTrend)
        PastWeighIns(unit)
    }
}

/**
 * Today's readiness: the ring with the 28-day [average] marked on it, a headline against that average, and the last days' line in the same
 * night panel. The ring keeps its own description; the line stands for one sentence, and the Table switch lists its days.
 */
@Composable
private fun ReadinessCard(score: Int?, average: Int?, checkedIn: Boolean, curve: List<DatedValue>) {
    val values = curve.map { it.value }
    val headline = when {
        score == null -> "Not enough history yet."
        average == null -> "No 28-day average yet"
        else -> againstAverage(score, average)
    }
    val note = listOfNotNull(average?.let { "28-day average $it" }, "checked in today".takeIf { checkedIn }).joinToString(" · ")
    HeroCard(
        title = "Readiness",
        table = curve.map { dayLabel(it.date) to "${it.value.roundToInt()} of 100" },
        head = {
            Eyebrow("Readiness today")
            QalaText(headline, Modifier.padding(top = 2.dp), QalaType.cardTitle, glassInk())
            if (note.isNotEmpty()) QalaText(note, Modifier.padding(top = 2.dp), NoteStyle, glassMuted())
        },
    ) {
        ReadinessRing(score, Modifier.align(Alignment.CenterHorizontally), average)
        if (values.isNotEmpty()) {
            Eyebrow("Readiness, last 7 days", Modifier.padding(start = 6.dp, top = 10.dp), Color.White.copy(alpha = 0.88f))
            val summary = "Readiness each day for the last ${values.size} days, from ${values.first().roundToInt()} to ${values.last().roundToInt()} out of 100" +
                (average?.let { ", against a 28-day average of $it." } ?: ".")
            Box(Modifier.clearAndSetSemantics { contentDescription = summary }) {
                LineChart(
                    values, curve.map { weekdayInitial(it.date) },
                    reference = average?.let { ChartReference(it.toDouble(), "avg $it") },
                    nowLabel = "now ${values.last().roundToInt()}",
                )
            }
        }
    }
}

/** "Check-in" with the way to the check-in, for a day that has none yet. */
@Composable
private fun CheckInCard(hasScore: Boolean, onCheckIn: () -> Unit) {
    GlassCard(
        body = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    QalaText("Check-in", style = QalaType.cardTitle, color = glassInk())
                    QalaText(
                        if (hasScore) "An estimate from your training. Check in to firm it up." else "Your first check-in sets it. The 28-day average builds as you check in.",
                        Modifier.padding(top = 2.dp), MetaStyle, glassMuted(),
                    )
                }
                // The button fills the width it is offered, so it is told to take only what its label needs.
                PrimaryButton("Check in", onCheckIn, Modifier.width(IntrinsicSize.Max))
            }
        },
    )
}

/** The weigh-in: one number in the lifter's unit, saved as today's weight. Weighing again today replaces it. */
@Composable
private fun LogWeightCard(unit: WeightUnit, latest: LatestWeight?) {
    val container = LocalAppContainer.current
    val focus = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf("") }
    val kg = parseBodyWeightKg(text, unit)
    val save = {
        if (kg != null) {
            // The container's scope, not the screen's: leaving the tab must not cancel a Room write half way.
            container.scope.launch { container.weights.logToday(kg) }
            text = ""
            focus.clearFocus()
        }
    }
    GlassCard(
        body = {
            Eyebrow("Weigh-in")
            QalaText(
                latest?.let { "Last: ${weightIn(unit, it.kg)} ${unitName(unit)} on ${dayLabel(it.date)}" } ?: "Log your weight to start the trend.",
                Modifier.padding(top = 2.dp, bottom = 10.dp), MetaStyle, glassMuted(),
            )
            WeightEntryRow(text, { text = it }, unit, latest?.let { weightIn(unit, it.kg) } ?: "0.0", kg != null, "Log", save)
        },
    )
}

/** The field, its unit and the save button, shared by today's weigh-in and the edit of a past one. */
@Composable
private fun WeightEntryRow(
    text: String,
    onText: (String) -> Unit,
    unit: WeightUnit,
    placeholder: String,
    canSave: Boolean,
    saveLabel: String,
    onSave: () -> Unit,
) {
    val word = unitName(unit)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        QalaTextField(
            value = text,
            onValueChange = onText,
            placeholder = placeholder,
            label = "Body weight in $word",
            modifier = Modifier.weight(1f),
            onDone = onSave,
            keyboardType = KeyboardType.Decimal,
        )
        QalaText(word, style = QalaType.body, color = glassMuted())
        PrimaryButton(saveLabel, onSave, Modifier.width(IntrinsicSize.Max), enabled = canSave)
    }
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
    GlassCard(
        body = {
            Eyebrow("Past weigh-ins", Modifier.padding(bottom = 4.dp))
            (if (showAll) rows else rows.take(PastShown)).forEach { row ->
                key(row.id) { WeighInRow(row, unit, open = openId == row.id, onOpen = { openId = row.id }, onClose = { openId = null }) }
            }
            if (rows.size > PastShown) LinkButton(if (showAll) "Show fewer" else "Show all ${rows.size}", { showAll = !showAll }, color = glassInk())
        },
    )
}

/** One past weigh-in: its day and weight, or once tapped the field to change it, with Delete and Cancel under it. */
@Composable
private fun WeighInRow(row: BodyWeightEntity, unit: WeightUnit, open: Boolean, onOpen: () -> Unit, onClose: () -> Unit) {
    if (!open) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClickLabel = "Edit this weigh-in", role = Role.Button, onClick = onOpen),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QalaText(dayLabel(row.date), style = QalaType.log, color = glassMuted())
            QalaText("${weightIn(unit, row.kg)} ${unitName(unit)}", style = QalaType.log, color = glassInk())
        }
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
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        QalaText(dayLabel(row.date), Modifier.padding(bottom = 6.dp), QalaType.log, glassMuted())
        WeightEntryRow(text, { text = it }, unit, weightIn(unit, row.kg), kg != null, "Save", save)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LinkButton("Delete", { container.scope.launch { container.weights.delete(row.id) }; onClose() }, color = Qala.colors.danger)
            LinkButton("Cancel", onClose, color = glassInk())
        }
    }
}

@Composable
private fun WeightCard(weights: List<DatedValue>, unit: WeightUnit, trend: WeightTrend?) {
    if (weights.size < 2) {
        GlassNote(if (weights.isEmpty()) "No weigh-ins yet." else "One weigh-in so far. The trend needs a few.")
        return
    }
    val word = unitName(unit)
    val values = weights.map { it.value }
    ChartCard(
        title = "Body weight",
        summary = "Body weight over ${values.size} weigh-ins, from ${trimNumber(values.first())} to ${trimNumber(values.last())} $word.",
        table = weights.map { dayLabel(it.date) to "${trimNumber(it.value)} $word" },
        surface = ChartSurface.Glass,
        meta = "${values.size} weigh-ins · $word",
    ) {
        // The weigh-ins are already in the lifter's unit; the trend's average is kilograms.
        LineChart(values, weights.map { dayLabel(it.date) }, reference = trend?.let { ChartReference(weightValue(unit, it.avg7Kg), "7-day avg ${weightIn(unit, it.avg7Kg)}") })
    }
}

/** "M" for a Monday: the day under a point of the readiness line, whose table has the dates. */
private fun weekdayInitial(date: String): String = LocalDate.parse(date.take(10)).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.US)
