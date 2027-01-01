package com.qala.app.coach

import com.qala.app.today.Offset
import com.qala.app.today.at
import com.qala.app.today.emptySnapshot
import com.qala.app.today.fullSnapshot
import com.qala.app.today.gzclpHero
import com.qala.app.today.restPlan
import com.qala.app.today.runPlan
import com.qala.data.db.CheckInEntity
import com.qala.data.engine.EngineInput
import com.qala.data.engine.EngineSnapshot
import com.qala.data.model.BarKind
import com.qala.data.model.SkipReason
import com.qala.data.model.WeightUnit
import com.qala.data.program.TopSet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CoachModel context/formatting + CoachStore thread state, in-flight gating, retry, decisions, and error handling. */
class CoachTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val dayCtx = CoachRequestContext(today = "Lower A", checkIn = "recovery 7")
    private val limits = CoachLimits(-10.0, 2.5, -2, 1)
    private val suggestion = CoachSuggestion("Squat top set", CoachNumbers(245.0, "lb", 4, 4), CoachNumbers(240.0, "lb", 4, 4), -2.0, 0, "Sore.", SuggestionStatus.Accepted)

    @After
    fun close() = scope.coroutineContext[Job]!!.cancel()

    private class FakeClient(vararg results: CoachResult) : CoachClient {
        val asked = mutableListOf<CoachRequest>()
        val queue = ArrayDeque(results.toList())
        var gate: CompletableDeferred<Unit>? = null
        var throwing: Exception? = null
        override suspend fun ask(request: CoachRequest): CoachResult {
            asked += request
            gate?.await()
            throwing?.let { throw it }
            return queue.removeFirst()
        }
    }

    private fun reply(text: String, s: CoachSuggestion? = null, status: ReplyStatus = ReplyStatus.Ok) =
        CoachResult.Answer(CoachResponse(status, text, limits, s))

    private fun checkIn(date: String, recovery: Double, soreness: String, hour: Int = 8, deleted: Boolean = false) =
        CheckInEntity("c-$date-$hour", at(date, hour), Offset, recovery, soreness, null, deleted)

    @Test
    fun coachDayContextBarbellCheckInAndFormatting() {
        val snap = fullSnapshot(hero = gzclpHero.copy(equipment = "barbell")).copy(
            input = EngineInput(checkIns = listOf(checkIn("2026-10-06", 3.0, "{}"), checkIn("2026-10-07", 2.0, "{}", 9, deleted = true), checkIn("2026-10-07", 7.0, """{"quads":4,"hamstrings":2,"glutes":3}""", 8))),
        )
        val day = coachDay(snap)
        assertEquals("Day 3" to "recovery 7, quads 4, glutes 3", day.today to day.checkIn)
        assertTrue(day.bar == BarKind.Straight && day.lift == WireLift("Bench Press top set", 112.5, "lb", 5, 3))
        assertNull(coachDay(fullSnapshot(hero = gzclpHero.copy(equipment = "dumbbell"))).bar)
        assertNull(coachDay(fullSnapshot(hero = gzclpHero.copy(equipment = "barbell", topSet = TopSet(60.0, WeightUnit.Kg, 5.0, false, 5)), unit = WeightUnit.Kg)).bar)
        assertNull(coachDay(fullSnapshot(hero = gzclpHero.copy(topSet = TopSet(null, WeightUnit.Lb, 8.0, false, 3)))).lift)

        assertEquals("Rest day", coachDay(fullSnapshot(plan = restPlan("2026-10-08"), hero = null)).today)
        assertEquals("Rest day", coachDay(fullSnapshot(plan = restPlan("2026-10-07", reason = SkipReason.Sick), hero = null)).today)
        assertEquals("No program", coachDay(emptySnapshot()).today)
        assertEquals("Run day", coachDay(fullSnapshot(plan = runPlan("2026-10-06"), hero = null)).today)
        assertEquals(CoachDay.Unknown, coachDay(EngineSnapshot()))
        assertEquals("recovery 7.5, hamstrings 4, calves 3, glutes 3", checkInLine(checkIn("2026-10-07", 7.5, """{"quads":3,"hamstrings":4,"glutes":3,"calves":3,"abs":1}""")))
        assertEquals("recovery 7", checkInLine(checkIn("2026-10-07", 7.0, "bad json")))

        assertEquals("245 lb" to "4 sets × 4 reps @ 8", weightFigure(CoachNumbers(245.0, "lb", 4, 4, 8.0)) to setsLine(CoachNumbers(245.0, "lb", 4, 4, 8.0)))
        assertEquals("Coach can move weight -10% to +2.5% and sets -2 to +1.", limitsLine(limits))
        assertEquals("Runs on your server" to "Offline", coachStatus(null) to coachStatus(Why.Unreachable))
    }

    @Test
    fun coachStoreSendInFlightGateHistoryWindowAndInputClamping() {
        val client = FakeClient(reply("One."), reply("Two."))
        client.gate = CompletableDeferred()
        val store = CoachStore(client, scope)

        store.send("   ", dayCtx) // blank ignored
        assertTrue(client.asked.isEmpty())

        store.send("  First  ", dayCtx)
        assertTrue(store.state.value.sending)
        store.send("Second while busy", dayCtx) // ignored while in-flight
        assertEquals(1, client.asked.size)
        client.gate!!.complete(Unit)
        assertFalse(store.state.value.sending)
        assertEquals(listOf(Who.You to "First", Who.Coach to "One."), store.state.value.messages.map { it.who to it.text })

        // Long input clamped, thread capped to MaxTurns.
        val c2 = FakeClient(*Array(6) { reply("a$it") })
        val s2 = CoachStore(c2, scope)
        s2.send("x".repeat(900), dayCtx)
        assertEquals(CoachStore.MaxMessageChars, c2.asked.first().message.length)
        repeat(5) { s2.send("q$it", dayCtx) }
        assertEquals(CoachStore.MaxTurns, c2.asked.last().thread.size)
    }

    @Test
    fun coachStoreFailuresRetryExceptionsDecisionsAndDeclined() {
        val client = FakeClient(CoachResult.Unavailable(Why.Unreachable, "down"), reply("Back.", suggestion), reply("No.", status = ReplyStatus.Declined))
        val store = CoachStore(client, scope)
        store.retry() // no-op when nothing failed
        assertTrue(client.asked.isEmpty())

        store.send("Why 245?", dayCtx)
        assertEquals(Why.Unreachable to "Why 245?", store.state.value.unavailable to store.state.value.failedText)
        store.retry()
        assertNull(store.state.value.unavailable)
        assertEquals(client.asked[0], client.asked[1])

        val turn = store.state.value.messages.last()
        assertEquals(Decision.Pending, turn.card!!.decision)
        store.decide(turn.id, Decision.UseCoach)
        assertEquals(Decision.UseCoach, store.state.value.messages.last().card!!.decision)
        store.decide(9999, Decision.KeepEngine)
        assertEquals(Decision.UseCoach, store.state.value.messages.last().card!!.decision)

        store.send("Off topic?", dayCtx)
        assertTrue(store.state.value.messages.last().declined && store.state.value.messages.last().card == null)

        val throwing = FakeClient().also { it.throwing = IllegalStateException("boom") }
        store.client = throwing
        store.send("Crash?", dayCtx)
        assertEquals(Why.Failed, store.state.value.unavailable)
    }
}
