package com.qala.data.repo

import com.qala.data.IsoTime
import com.qala.data.db.LiftSessionEntity
import com.qala.data.db.LiftSessionWithEntries
import com.qala.data.db.LiftStage
import com.qala.data.db.QalaDatabase
import com.qala.data.model.LiftEntryRecord
import com.qala.data.sync.LiftSessionBundle
import com.qala.data.sync.LiftSessionCodec
import com.qala.data.sync.RecordType
import com.qala.data.sync.RecordWrite
import com.qala.data.sync.RecordWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A session to record. Times are epoch ms; the offset is the device's at that instant. */
data class NewLiftSession(
    val startedAtMs: Long,
    /** 1-based LS++ program day this session ran, null when it was not run from a program day. */
    val programDayIndex: Int?,
    val entries: List<LiftEntryRecord>,
    val minutes: Double? = null,
    val srpe: Double? = null,
    val notes: String? = null,
    val id: String? = null,
    /** The time split in seconds, null where it was not measured. */
    val warmupSec: Int? = null,
    val liftSec: Int? = null,
    val restSec: Int? = null,
    /** Program id when run outside the active main program (e.g. VacationProgram.ID); null for main-program sessions. */
    val programId: String? = null,
)

/**
 * What finishing a lift writes besides the session, so the program moves on in the same transaction: the program's
 * new text (its progression states live in the text) and, when a script changed them, the 1RMs.
 */
data class ProgramAdvance(
    val programId: String,
    val text: String,
    /** The merged LS++ `exerciseData` to store, or null to leave the settings alone. */
    val exerciseData: JsonObject? = null,
)

/** Which stage a "Mark done" stub completes (docs/archive/completed.md, M2 as built). */
enum class StubStage(internal val column: String) {
    WARM_UP(LiftStage.WARMUP),
    LIFT(LiftStage.LIFT),
}

/** Lift sessions, as live reads of non-deleted rows and suspend writes through [RecordWriter]. */
class SessionRepository(
    private val db: QalaDatabase,
    private val writer: RecordWriter,
    private val env: RepoEnv = RepoEnv(),
) {
    /** Sessions with their entries and sets, oldest first. */
    val liftSessions: Flow<List<LiftSessionWithEntries>> = db.liftSessionDao().observeAll()

    /** Session rows alone (dates, flags, program day), for callers that do not need the sets. */
    val liftSessionRows: Flow<List<LiftSessionEntity>> = db.liftSessionDao().observeRows()

    /**
     * Records a real session and returns its id. With [advance] the program's new text (and 1RMs) are written in the
     * same transaction, so a session never lands without the progression that goes with it, or the other way round.
     */
    suspend fun saveLiftSession(new: NewLiftSession, advance: ProgramAdvance? = null): String = withContext(env.work) {
        val id = new.id ?: env.ids.next()
        val writes = buildList {
            add(sessionWrite(id, new.startedAtMs, new.programDayIndex, stub = false, stage = null, new.entries, new.minutes, new.srpe, new.notes, new.warmupSec, new.liftSec, new.restSec, new.programId))
            if (advance != null) {
                add(RecordWrite(RecordType.PROGRAM, advance.programId, mapOf("text" to JsonPrimitive(advance.text))))
                if (advance.exerciseData != null) {
                    add(RecordWrite(RecordType.SETTINGS, SettingsGroups.id(SettingsGroups.LSPP), mapOf("exerciseData" to advance.exerciseData)))
                }
            }
        }
        writer.write(writes)
        id
    }

    /** Whether a live or deleted session with this id is stored: a finish that already landed must not run again. */
    suspend fun exists(id: String): Boolean = withContext(env.work) { db.liftSessionDao().row(id) != null }

    /**
     * Writes the placeholder the Mark done button of a stub screen leaves (M3): `stub = true`, the program
     * day, a start time, no sets. The engine counts it as "day logged" for sequencing and adds no fatigue.
     */
    suspend fun markStageDone(stage: StubStage, programDayIndex: Int?, atMs: Long = env.clock.nowMs(), programId: String? = null): String =
        withContext(env.work) {
            val id = env.ids.next()
            writer.write(listOf(sessionWrite(id, atMs, programDayIndex, stub = true, stage = stage.column, emptyList(), null, null, null, programId = programId)))
            id
        }

    suspend fun setNotes(id: String, notes: String?) = withContext(env.work) {
        writer.update(RecordType.LIFT_SESSION, id, mapOf("notes" to JsonPrimitive(notes)))
    }

    suspend fun delete(id: String) = writer.delete(RecordType.LIFT_SESSION, id)

    suspend fun restore(id: String) = writer.restore(RecordType.LIFT_SESSION, id)

    private fun sessionWrite(
        id: String,
        startedAtMs: Long,
        programDayIndex: Int?,
        stub: Boolean,
        stage: String?,
        entries: List<LiftEntryRecord>,
        minutes: Double?,
        srpe: Double?,
        notes: String?,
        warmupSec: Int? = null,
        liftSec: Int? = null,
        restSec: Int? = null,
        programId: String? = null,
    ): RecordWrite {
        val offset = IsoTime.offsetMinAt(env.clock.zone, startedAtMs)
        val row = LiftSessionEntity(id, startedAtMs, offset, programDayIndex, stub, stage, minutes, srpe, notes, deleted = false, warmupSec = warmupSec, liftSec = liftSec, restSec = restSec, programId = programId)
        return RecordWrite(RecordType.LIFT_SESSION, id, LiftSessionCodec.toFields(LiftSessionBundle(row, entries)))
    }
}
