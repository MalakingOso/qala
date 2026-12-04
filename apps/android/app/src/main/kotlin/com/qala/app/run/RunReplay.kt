package com.qala.app.run

import com.qala.data.core.ProcessedRun
import com.qala.data.core.RunOpts
import com.qala.data.db.RunFixDao

/**
 * A past run's [ProcessedRun] from its stored fixes: the same replay [RunRecording] runs after a
 * kill (each manual advance at the fix it followed), then the batch result. Null when the run kept
 * no fixes (stubs, indoor runs, older runs). The recorder options are not stored with the run, so
 * the replay uses the pipeline defaults (mile splits); a metric run's Summary showed km splits.
 */
suspend fun replayProcessedRun(
    fixes: RunFixDao,
    runId: String,
    opts: RunOpts? = null,
    startedAtMs: Long = 0L,
): ProcessedRun? {
    val rows = fixes.fixes(runId)
    if (rows.isEmpty()) return null
    val start = if (startedAtMs != 0L) startedAtMs else rows.first().tMs
    RunFeed(opts, start).use { feed ->
        for (row in rows) {
            feed.push(row.tMs, row.lat, row.lon, row.acc, row.hr, row.ele, row.gap == 1)
            repeat(row.advances) { feed.advance() }
        }
        return feed.finish()
    }
}
