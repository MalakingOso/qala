package com.qala.app.run

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.history.durationText
import com.qala.app.today.distanceIn
import com.qala.app.today.distanceUnit
import com.qala.data.core.ProcessedRun
import com.qala.data.db.RunSessionEntity
import com.qala.data.model.WeightUnit
import com.qala.design.Qala
import com.qala.design.QalaText
import com.qala.design.QalaType
import com.qala.design.ScreenHead
import com.qala.design.WashCard
import com.qala.design.WashPage
import com.qala.design.WashScrim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Detail {
    data object Loading : Detail
    data object Missing : Detail
    data class Ready(val session: RunSessionEntity, val run: ProcessedRun?) : Detail
}

/**
 * A past run: its totals from the session row, then the map and the splits from a replay of its
 * stored fixes. Runs with no fixes (stubs, indoor, older runs) show totals only.
 */
@Composable
fun RunDetailScreen(id: String, scroll: ScrollState, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val snapshot by container.engine.snapshot.collectAsState()
    val unit = snapshot.unit
    val detail by produceState<Detail>(Detail.Loading, id) {
        value = withContext(Dispatchers.Default) {
            val session = container.database.runSessionDao().row(id) ?: return@withContext Detail.Missing
            Detail.Ready(session, replayProcessedRun(container.database.runFixDao(), id, startedAtMs = session.startedAtMs))
        }
    }
    WashPage(
        scroll = scroll,
        scrim = WashScrim.Board3,
        head = { ScreenHead("Run", onBack = onBack) },
    ) {
        when (val d = detail) {
            Detail.Loading -> WashCard {
                QalaText("Getting the run ready.", style = QalaType.hint, color = Qala.colors.fgMuted)
            }
            Detail.Missing -> WashCard {
                QalaText("That run is gone.", style = QalaType.hint, color = Qala.colors.fgMuted)
            }
            is Detail.Ready -> DetailBody(d.session, d.run, unit)
        }
    }
}

@Composable
private fun DetailBody(session: RunSessionEntity, run: ProcessedRun?, unit: WeightUnit) {
    val seconds = session.movingSec ?: session.elapsedSec
    Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            val figures = listOf(
                durationText(seconds) to "time",
                "${distanceIn(unit, session.distanceM)} ${distanceUnit(unit)}" to "distance",
                paceText(session.distanceM.takeIf { it > 0 && seconds > 0 }?.let { seconds / it }, unit) to "avg pace",
            ) + listOfNotNull(
                session.srpe?.let { "${it.toInt()}" to "effort" },
            )
            figures.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (value, label) -> WashFigure(label, value, 30, Modifier.weight(1f)) }
                }
            }
        }
        if (run != null && run.points.size >= 2) {
            RunMap(run.points, run.splits, unit, Modifier.fillMaxWidth())
        }
        if (run != null && run.splits.isNotEmpty()) {
            RunSplits(run, unit)
        }
        session.notes?.let {
            WashCard { QalaText(it, style = QalaType.body, color = Qala.colors.fg) }
        }
    }
}
