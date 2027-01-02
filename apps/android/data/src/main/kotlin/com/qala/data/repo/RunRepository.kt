package com.qala.data.repo

import com.qala.data.IsoTime
import com.qala.data.QalaJson
import com.qala.data.db.QalaDatabase
import com.qala.data.db.RunSessionEntity
import com.qala.data.model.GradeSegment
import com.qala.data.sync.RecordType
import com.qala.data.sync.RecordWriter
import com.qala.data.sync.RunSessionCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/** A run summary to record. Raw GPS fixes are a later table (A2). */
data class NewRun(
    val startedAtMs: Long,
    val distanceM: Double = 0.0,
    val movingSec: Double? = null,
    val elapsedSec: Double = 0.0,
    val srpe: Double? = null,
    val minutes: Double? = null,
    val hrTrimp: Double? = null,
    val gradeProfile: List<GradeSegment>? = null,
    val descentM: Double? = null,
    val notes: String? = null,
    val id: String? = null,
)

/** Run summaries (distance, times, sRPE, grade profile, descent), as live reads and suspend writes. */
class RunRepository(
    private val db: QalaDatabase,
    private val writer: RecordWriter,
    private val env: RepoEnv = RepoEnv(),
) {
    /** Non-deleted runs, oldest first. */
    val runs: Flow<List<RunSessionEntity>> = db.runSessionDao().observeAll()

    /** Whether a run with this id is saved, so a run that was saved just before the process died is not resumed. */
    suspend fun exists(id: String): Boolean = withContext(env.work) { db.runSessionDao().row(id) != null }

    suspend fun saveRun(new: NewRun): String = withContext(env.work) {
        val id = new.id ?: env.ids.next()
        val row = RunSessionEntity(
            id = id,
            startedAtMs = new.startedAtMs,
            offsetMin = IsoTime.offsetMinAt(env.clock.zone, new.startedAtMs),
            distanceM = new.distanceM,
            movingSec = new.movingSec,
            elapsedSec = new.elapsedSec,
            stub = false,
            srpe = new.srpe,
            minutes = new.minutes,
            hrTrimp = new.hrTrimp,
            gradeProfileJson = new.gradeProfile?.let { QalaJson.encodeToString(ListSerializer(GradeSegment.serializer()), it) },
            descentM = new.descentM,
            notes = new.notes,
            deleted = false,
        )
        writer.put(RecordType.RUN_SESSION, id, RunSessionCodec.toFields(row))
        id
    }

    /** The grades worked out from terrain heights, on a saved run. */
    suspend fun setElevation(id: String, gradeProfile: List<GradeSegment>, descentM: Double) = withContext(env.work) {
        val row = db.runSessionDao().row(id) ?: return@withContext
        val filled = row.copy(gradeProfileJson = QalaJson.encodeToString(ListSerializer(GradeSegment.serializer()), gradeProfile), descentM = descentM)
        writer.put(RecordType.RUN_SESSION, id, RunSessionCodec.toFields(filled))
    }
}
