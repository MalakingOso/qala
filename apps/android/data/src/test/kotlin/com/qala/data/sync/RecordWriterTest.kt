package com.qala.data.sync

import com.qala.data.db.CheckInEntity
import com.qala.data.db.MetaKeys
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** RecordWriter transactional writes, HLC monotonicity/restart persistence, tombstones, rollbacks, and applyRemote LWW. */
class RecordWriterTest {
    private val t0 = 1_790_000_000_000L
    private val node = "node-a"
    private val remoteNode = "node-b"

    private fun checkIn(id: String = "c1", recovery: Double = 7.0) =
        CheckInEntity(id, t0, -240, recovery, """{"quads":2}""", "slept ok", false)

    private fun writer(store: InMemoryStorage, now: () -> Long = { t0 }, nodeIds: () -> String = { node }) =
        RecordWriter(store, RustHlc, now, nodeIds)

    private fun remote(field: String, value: Double, wall: Long, counter: Int = 0) =
        RemoteChange(RecordType.CHECK_IN, "c1", field, JsonPrimitive(value), Hlc(wall, counter, remoteNode))

    @Test
    fun createUpdateBatchDeleteRestoreAndNullValues() = runBlocking {
        val store = InMemoryStorage()
        var now = t0
        val w = writer(store, { now })

        w.put(RecordType.CHECK_IN, "c1", CheckInCodec.toFields(checkIn()))
        assertEquals(listOf("atMs", "offsetMin", "recovery", "soreness", "note", "deleted"), store.outbox.map { it.field })
        assertEquals(Hlc(t0, 0, node).toString(), store.meta[MetaKeys.HLC])

        // Default deleted=false when omitted.
        w.put(RecordType.BODY_WEIGHT, "w1", linkedMapOf("date" to JsonPrimitive("2026-10-02"), "kg" to JsonPrimitive(81.3)))
        assertEquals(JsonPrimitive(false), store.records.getValue(RecordType.BODY_WEIGHT to "w1")["deleted"])

        // Partial update + null clearing.
        now = t0 + 5_000
        w.update(RecordType.CHECK_IN, "c1", mapOf("recovery" to JsonPrimitive(4.5), "note" to JsonNull))
        assertEquals(Hlc(t0 + 5_000, 0, node), store.clocks["c1" to "recovery"])
        assertEquals(Hlc(t0, 0, node), store.clocks["c1" to "soreness"])
        assertEquals(JsonNull, store.records.getValue(RecordType.CHECK_IN to "c1")["note"])

        // Delete & restore tombstones.
        now = t0 + 10_000
        w.delete(RecordType.CHECK_IN, "c1")
        assertEquals(JsonPrimitive(true), store.records.getValue(RecordType.CHECK_IN to "c1")["deleted"])
        now = t0 + 20_000
        w.restore(RecordType.CHECK_IN, "c1")
        assertEquals(JsonPrimitive(false), store.records.getValue(RecordType.CHECK_IN to "c1")["deleted"])

        // Batch shares a single HLC tick.
        val beforeBatch = store.outbox.size
        w.write(
            RecordWrite(RecordType.BODY_WEIGHT, "w2", mapOf("date" to JsonPrimitive("2026-10-03"), "kg" to JsonPrimitive(80.0))),
            RecordWrite(RecordType.SETTINGS, "settings-training", mapOf("unit" to JsonPrimitive("kg"))),
        )
        assertEquals(1, store.outbox.drop(beforeBatch).map { it.hlc }.toSet().size)
    }

    @Test
    fun rollbackOnMissingRecordMidwayFailureOrUnknownField() {
        val store = InMemoryStorage()
        assertThrows(IllegalStateException::class.java) { runBlocking { writer(store).update(RecordType.CHECK_IN, "nope", mapOf("recovery" to JsonPrimitive(1.0))) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { writer(store).put(RecordType.CHECK_IN, "c1", mapOf("bogus" to JsonPrimitive(1))) } }
        store.failOutboxAfter = 2
        assertThrows(IllegalStateException::class.java) { runBlocking { writer(store).put(RecordType.CHECK_IN, "c1", CheckInCodec.toFields(checkIn())) } }
        assertTrue(store.records.isEmpty() && store.clocks.isEmpty() && store.outbox.isEmpty() && store.meta.isEmpty())
    }

    @Test
    fun hlcCounterRestartPersistenceAndNodeIdGeneration() = runBlocking {
        val store = InMemoryStorage()
        var made = 0
        val ids = { "n${++made}".padEnd(8, 'x') }
        writer(store, { t0 }, ids).put(RecordType.BODY_WEIGHT, "w1", mapOf("kg" to JsonPrimitive(80.0)))
        // Restart with phone clock 10s behind: must still advance monotonically and reuse nodeId.
        writer(store, { t0 - 10_000 }, ids).put(RecordType.BODY_WEIGHT, "w2", mapOf("kg" to JsonPrimitive(80.2)))
        assertEquals(1, made)
        val c1 = store.clocks.getValue("w1" to "kg")
        val c2 = store.clocks.getValue("w2" to "kg")
        assertEquals(c1.wallMs to (c1.counter + 1), c2.wallMs to c2.counter)

        val rand = RecordWriter.randomNodeId()
        assertTrue(rand.length == 32 && rand.all { it in '0'..'9' || it in 'a'..'f' } && rand != RecordWriter.randomNodeId())
    }

    @Test
    fun applyRemoteLwwTieBreakTombstoneRejectionAndClockAdvance() = runBlocking {
        val store = InMemoryStorage()
        var now = t0
        val w = writer(store, { now })
        w.put(RecordType.CHECK_IN, "c1", CheckInCodec.toFields(checkIn(recovery = 7.0)))
        val outboxBefore = store.outbox.size

        assertEquals(ApplyResult.Stale, w.applyRemote(remote("recovery", 1.0, t0 - 1)))
        assertEquals(ApplyResult.Applied, w.applyRemote(remote("recovery", 2.0, t0, 0))) // node-b > node-a
        assertEquals(ApplyResult.Stale, w.applyRemote(remote("recovery", 9.0, t0, 0)))
        assertEquals(JsonPrimitive(2.0), store.records.getValue(RecordType.CHECK_IN to "c1")["recovery"])
        assertEquals(outboxBefore, store.outbox.size)

        // Remote tombstone then local restore makes old tombstone stale.
        val tomb = RemoteChange(RecordType.CHECK_IN, "c1", "deleted", JsonPrimitive(true), Hlc(t0 + 100, 0, remoteNode))
        assertEquals(ApplyResult.Applied, w.applyRemote(tomb))
        now = t0 + 200
        w.restore(RecordType.CHECK_IN, "c1")
        assertEquals(ApplyResult.Stale, w.applyRemote(tomb))

        // Unknown field and excessive drift rejected without mutating state.
        assertTrue(w.applyRemote(remote("bogus", 1.0, t0)) is ApplyResult.Rejected)
        assertTrue(w.applyRemote(remote("recovery", 1.0, now + RecordWriter.MAX_DRIFT_MS + 1)) is ApplyResult.Rejected)

        // Local write after receiving an ahead remote clock sorts after it.
        val ahead = Hlc(t0 + 3_600_000, 4, remoteNode)
        assertEquals(ApplyResult.Applied, w.applyRemote(RemoteChange(RecordType.CHECK_IN, "c1", "recovery", JsonPrimitive(6.0), ahead)))
        w.put(RecordType.BODY_WEIGHT, "w1", mapOf("kg" to JsonPrimitive(80.0)))
        assertTrue(store.clocks.getValue("w1" to "kg").toString() > ahead.toString())
    }
}
