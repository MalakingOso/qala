package com.qala.app.run

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qala.app.LocalAppContainer
import com.qala.app.today.distanceUnit
import com.qala.data.core.ProcessedRun
import com.qala.data.core.RunOpts
import com.qala.data.db.RunSessionEntity
import com.qala.data.model.WeightUnit
import com.qala.design.KitBox
import com.qala.design.KitType
import com.qala.design.Qala
import com.qala.design.QalaText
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
    val detail by produceState<Detail>(Detail.Loading, id, unit) {
        value = withContext(Dispatchers.Default) {
            val session = container.database.runSessionDao().row(id) ?: return@withContext Detail.Missing
            Detail.Ready(session, replayProcessedRun(container.database.runFixDao(), id, RunOpts(splitM = unitM(unit)), session.startedAtMs))
        }
    }
    val ready = detail as? Detail.Ready
    RunPage(title = "Run", small = ready?.let { runDay(it.session) }, onBack = onBack, scroll = scroll) {
        when (val d = detail) {
            Detail.Loading -> Note("Getting the run ready.")
            Detail.Missing -> Note("That run is gone.")
            is Detail.Ready -> DetailBody(d.session, d.run, unit)
        }
    }
}

@Composable
private fun Note(text: String) = KitBox { QalaText(text, style = KitType.ui(14f), color = Qala.colors.fg) }

@Composable
private fun DetailBody(session: RunSessionEntity, run: ProcessedRun?, unit: WeightUnit) {
    val seconds = session.movingSec ?: session.elapsedSec
    FigGrid(
        listOfNotNull(
            elapsedText(seconds) to "time",
            "${distanceText(session.distanceM, unit)} ${distanceUnit(unit)}" to "distance",
            paceText(session.distanceM.takeIf { it > 0 && seconds > 0 }?.let { seconds / it }, unit) to "avg pace",
            session.srpe?.let { "${it.toInt()}" to "effort" },
        ),
    )
    if (run != null && run.points.size >= 2) {
        RunMap(run.points, run.splits, unit, Modifier.fillMaxWidth().padding(bottom = 12.dp))
    }
    if (run != null) SplitsCard(run.splits, unit)
    session.notes?.let { Note(it) }
}
