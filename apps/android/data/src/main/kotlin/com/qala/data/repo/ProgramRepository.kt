package com.qala.data.repo

import com.qala.data.db.ProgramEntity
import com.qala.data.db.QalaDatabase
import com.qala.data.sync.ProgramCodec
import com.qala.data.sync.RecordType
import com.qala.data.sync.RecordWrite
import com.qala.data.sync.RecordWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Programs: a name and the LS++ text. The progression state lives inside the text, so advancing the program
 * after a session is a write of the text field. One program is in use: [active] is the one the lifter picked
 * ([SettingsRepository.activeProgram]), or the first by id when none was picked or the picked one is gone.
 */
class ProgramRepository(
    private val db: QalaDatabase,
    private val writer: RecordWriter,
    settings: SettingsRepository,
    private val env: RepoEnv = RepoEnv(),
) {
    val programs: Flow<List<ProgramEntity>> = db.programDao().observeAll()

    val active: Flow<ProgramEntity?> = combine(programs, settings.activeProgram) { all, picked ->
        all.firstOrNull { it.id == picked.id } ?: all.firstOrNull()
    }

    /** Creates the program or rewrites its name and text. */
    suspend fun save(id: String, name: String, text: String) = withContext(env.work) {
        writer.put(RecordType.PROGRAM, id, ProgramCodec.toFields(ProgramEntity(id, name, text, deleted = false)))
    }

    /** The text alone, for the finish-day write after a session. */
    suspend fun setText(id: String, text: String) = withContext(env.work) {
        writer.update(RecordType.PROGRAM, id, mapOf("text" to JsonPrimitive(text)))
    }

    /**
     * A swap of one lift for another across the plan: the program's new [text] and, when it has one, the [exerciseData] that holds the new lift's
     * 1RM, in one transaction, so a plan never lands renamed without the weight it starts from (or the other way round).
     */
    suspend fun swapExercise(programId: String, text: String, exerciseData: JsonObject?) = withContext(env.work) {
        writer.write(
            listOfNotNull(
                RecordWrite(RecordType.PROGRAM, programId, mapOf("text" to JsonPrimitive(text))),
                exerciseData?.let { RecordWrite(RecordType.SETTINGS, SettingsGroups.id(SettingsGroups.LSPP), mapOf("exerciseData" to it)) },
            ),
        )
    }

    suspend fun delete(id: String) = writer.delete(RecordType.PROGRAM, id)
}
