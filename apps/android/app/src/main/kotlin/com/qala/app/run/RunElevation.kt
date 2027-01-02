package com.qala.app.run

import android.util.Log
import androidx.room.withTransaction
import com.qala.data.QalaJson
import com.qala.data.core.ProcessedRun
import com.qala.data.core.QalaCore
import com.qala.data.core.grades
import com.qala.data.db.QalaDatabase
import com.qala.data.db.RunFixEntity
import com.qala.data.db.RunSessionEntity
import com.qala.data.repo.RunRepository
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Terrain heights for saved runs (S84). For each run with fixes and no grade profile: ask the server for the ground height
 * under every fix, store those, replay the run and save its grade profile and descent. A request that fails leaves the run
 * for next time; a place with no data stores an empty profile, so it is not asked about again.
 */
class RunElevation(
    private val db: QalaDatabase,
    private val runs: RunRepository,
    private val scope: CoroutineScope,
    private val serverUrl: String,
) {
    private val lock = Mutex()

    /** Starts filling on [scope] and returns at once. */
    fun fill() {
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                for (run in db.runSessionDao().withoutGrades()) {
                    try {
                        fill(run)
                    } catch (e: IOException) {
                        Log.i("RunElevation", "no server, trying later: ${e.message}")
                        break
                    } catch (e: Exception) {
                        Log.w("RunElevation", "no heights for run ${run.id}", e)
                    }
                }
            }
        }
    }

    /** A finished run not saved yet, replayed with its heights, for the Summary's chart. Null when there are none to show. */
    suspend fun withHeights(runId: String, startedAtMs: Long): ProcessedRun? = withContext(Dispatchers.IO) {
        try {
            lock.withLock { replay(runId, startedAtMs) }
        } catch (e: Exception) {
            Log.i("RunElevation", "no heights for the summary: ${e.message}")
            null
        }
    }

    /** The run replayed over its stored fixes, their heights asked for first. Null when the server could not answer. */
    private suspend fun replay(runId: String, startedAtMs: Long): ProcessedRun? {
        val fixes = db.runFixDao().fixes(runId)
        // The Summary may have stored them already.
        if (fixes.none { it.ele != null }) {
            val heights = heights(fixes) ?: return null
            db.withTransaction { fixes.forEachIndexed { i, fix -> db.runFixDao().setEle(runId, fix.tMs, heights[i]) } }
        }
        return replayProcessedRun(db.runFixDao(), runId, startedAtMs = startedAtMs)
    }

    private suspend fun fill(session: RunSessionEntity) {
        val run = replay(session.id, session.startedAtMs) ?: return
        val grades = QalaCore.grades(run.points)
        runs.setElevation(session.id, grades.gradeProfile, grades.descentM)
    }

    /** The ground height under each fix, null where the server has none. Null overall when it could not answer. */
    private fun heights(fixes: List<RunFixEntity>): List<Double?>? {
        val connection = URL("$serverUrl/api/elevation").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            // The first run in a new area waits while the server downloads its tile.
            connection.readTimeout = 180_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            val body = fixes.joinToString(",", "{\"points\":[", "]}") { "[${it.lat},${it.lon}]" }
            connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val answer = connection.inputStream.use { it.readBytes().decodeToString() }
            val heights = QalaJson.parseToJsonElement(answer).jsonObject.getValue("ele").jsonArray.map { it.jsonPrimitive.doubleOrNull }
            return heights.takeIf { it.size == fixes.size }
        } finally {
            connection.disconnect()
        }
    }
}
