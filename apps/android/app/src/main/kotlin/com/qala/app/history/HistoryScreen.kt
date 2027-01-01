package com.qala.app.history

import com.qala.data.db.RunSessionEntity
import com.qala.data.db.LiftSessionWithEntries
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.data.core.QalaCore
import com.qala.data.core.dayName
import com.qala.data.repo.ActiveProgram
import com.qala.design.KitBox
import com.qala.design.KitHeader
import com.qala.design.KitRow
import com.qala.design.KitType
import com.qala.design.LocalBarClearance
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

private object LastHistory {
    var lifts: List<LiftSessionWithEntries>? = null
    var runs: List<RunSessionEntity>? = null
    var dayNames: Map<Int, String> = emptyMap()
}

/**
 * History: every session from Room, newest first, grouped by week, a card a week. Lift rows show the volume and
 * minutes the session recorded; marked-done sessions, which have no sets, say so instead of
 * reading as empty workouts. Reached from Today's History button, as on the web.
 * A row opens its session: a run through [onRun], a lift through [onLift].
 */
@Composable
fun HistoryScreen(scroll: ScrollState, onBack: () -> Unit, onRun: (String) -> Unit = {}, onLift: (String) -> Unit = {}) {
    val container = LocalAppContainer.current
    // The last lists, so a History come back to is as long as it was at once and keeps its place. Null until first read.
    val readLifts by container.sessions.liftSessions.collectAsState(initial = LastHistory.lifts)
    val readRuns by container.runs.runs.collectAsState(initial = LastHistory.runs)
    SideEffect { LastHistory.lifts = readLifts; LastHistory.runs = readRuns }
    val lifts = readLifts.orEmpty()
    val runs = readRuns.orEmpty()
    val snapshot by container.engine.snapshot.collectAsState()
    val active by container.programs.active.collectAsState(initial = null)
    val picked by container.settings.activeProgram.collectAsState(initial = ActiveProgram())
    val exerciseData by container.settings.exerciseData.collectAsState(initial = JsonObject(emptyMap()))
    val dayIndexes = remember(lifts) { lifts.mapNotNull { it.session.programDayIndex }.distinct() }
    val dayNames by produceState(LastHistory.dayNames, active, dayIndexes, snapshot.unit, exerciseData) {
        value = withContext(Dispatchers.Default) {
            val program = active ?: return@withContext emptyMap()
            val evaluated = container.programEngine.evaluate(program.text, program.name, snapshot.unit, exerciseData)
            dayIndexes.mapNotNull { day -> QalaCore.dayName(evaluated.program, day)?.let { day to it } }.toMap()
        }.also { LastHistory.dayNames = it }
    }
    val weeks = remember(lifts, runs, dayNames, snapshot.unit, picked.sinceMs) {
        historyWeeks(lifts, runs, dayNames, snapshot.unit, picked.sinceMs)
    }

    KitPage("History", null, scroll, onBack) {
        if (weeks.isEmpty()) {
            // Nothing is said to be missing before both lists have been read.
            if (readRuns != null && readLifts != null) KitBox("History") {
                QalaText("No sessions yet. Finish a day and it lands here.", style = KitType.ui(13f), color = Qala.colors.fg)
            }
        } else {
            for (week in weeks) {
                KitBox(week.label) {
                    week.rows.forEachIndexed { i, row ->
                        val label = if (row.kind == HistoryKind.Run) "Open run" else "Open workout"
                        KitRow(
                            row.title,
                            "${row.day} · ${row.detail}",
                            Modifier.semantics { contentDescription = "$label, ${row.title}, ${row.day}, ${row.detail}" },
                            onClick = { if (row.kind == HistoryKind.Run) onRun(row.id) else onLift(row.id) },
                            last = i == week.rows.lastIndex,
                            leading = { QalaIcon(if (row.kind == HistoryKind.Lift) QalaIcons.Dumbbell else QalaIcons.SportShoe, null, size = 18.dp, tint = Qala.colors.fg) },
                        )
                    }
                }
            }
        }
        if (weeks.isNotEmpty()) {
            QalaText(
                "History starts cold. Every session lands here and replays into the engine.",
                style = KitType.ui(13f),
                color = Qala.colors.fgMuted,
            )
        }
    }
}

/** A pushed page of this folder's screens and a lift's own: `.q-head` over `.q-full`, its cards 10 dp apart. */
@Composable
internal fun KitPage(title: String, small: String?, scroll: ScrollState, onBack: () -> Unit, titleLines: Int = 1, content: @Composable ColumnScope.() -> Unit) {
    val clear = LocalBarClearance.current
    Column(Modifier.fillMaxSize()) {
        KitHeader(title, small, onBack = onBack, titleLines = titleLines)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = clear + 30.dp)
                .then(if (clear == 0.dp) Modifier.navigationBarsPadding() else Modifier),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}
