package com.qala.app.history

import com.qala.data.db.RunSessionEntity
import com.qala.data.db.LiftSessionWithEntries
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.data.core.QalaCore
import com.qala.data.core.dayName
import com.qala.data.repo.ActiveProgram
import com.qala.design.Group
import com.qala.design.GroupRow
import com.qala.design.Qala
import com.qala.design.QalaIcon
import com.qala.design.QalaIcons
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.SheetCard
import com.qala.design.SheetPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

private object LastHistory {
    var lifts: List<LiftSessionWithEntries> = emptyList()
    var runs: List<RunSessionEntity> = emptyList()
    var dayNames: Map<Int, String> = emptyMap()
}

/**
 * History: every session from Room, newest first, grouped by week. Lift rows show the volume and
 * minutes the session recorded; marked-done sessions, which have no sets, say so instead of
 * reading as empty workouts. Reached from Today's History button, as on the web, and laid on the cream sheet under a wash head (S51).
 * A row opens its session: a run through [onRun], a lift through [onLift]. With [runsOnly] it is the list of saved runs.
 */
@Composable
fun HistoryScreen(scroll: ScrollState, onBack: () -> Unit, onRun: (String) -> Unit = {}, onLift: (String) -> Unit = {}, runsOnly: Boolean = false) {
    val c = Qala.colors
    val container = LocalAppContainer.current
    // The last lists, so a History come back to is as long as it was at once and keeps its place.
    val lifts by container.sessions.liftSessions.collectAsState(initial = LastHistory.lifts)
    val runs by container.runs.runs.collectAsState(initial = LastHistory.runs)
    SideEffect { LastHistory.lifts = lifts; LastHistory.runs = runs }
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
    val weeks = remember(lifts, runs, dayNames, snapshot.unit, picked.sinceMs, runsOnly) {
        historyWeeks(if (runsOnly) emptyList() else lifts, runs, dayNames, snapshot.unit, picked.sinceMs)
    }

    SheetPage(scroll, head = { ScreenHead(if (runsOnly) "Runs" else "History", onBack = onBack) }) {
        if (weeks.isEmpty()) {
            SheetCard {
                QalaText(if (runsOnly) "No runs yet. Finish a run and it lands here." else "No sessions yet. Finish a day and it lands here.", style = QalaType.hint, color = c.fgMuted)
            }
        } else {
            for (week in weeks) {
                Group(week.label) {
                    week.rows.forEachIndexed { i, row ->
                        val label = if (row.kind == HistoryKind.Run) "Open run" else "Open workout"
                        GroupRow(
                            Modifier
                                .clickable(role = Role.Button, onClickLabel = label) { if (row.kind == HistoryKind.Run) onRun(row.id) else onLift(row.id) }
                                .semantics(mergeDescendants = true) { contentDescription = "$label, ${row.title}, ${row.day}, ${row.detail}" },
                            last = i == week.rows.lastIndex,
                        ) {
                            QalaIcon(
                                if (row.kind == HistoryKind.Lift) QalaIcons.Dumbbell else QalaIcons.SportShoe,
                                null,
                                size = 18.dp,
                                tint = c.fgSecondary,
                            )
                            Column(Modifier.weight(1f)) {
                                QalaText(row.title, style = QalaType.bodyStrong)
                                QalaText("${row.day} · ${row.detail}", style = QalaType.hint, color = c.fgMuted)
                            }
                            QalaIcon(QalaIcons.ChevronRight, null, size = 18.dp, tint = c.fgMuted)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
        if (weeks.isNotEmpty() && !runsOnly) {
            QalaText(
                "History starts cold. Every session lands here and replays into the engine.",
                style = QalaType.hint,
                color = c.fgMuted,
            )
        }
    }
}
