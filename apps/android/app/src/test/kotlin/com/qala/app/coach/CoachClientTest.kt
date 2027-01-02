package com.qala.app.coach

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Coach wire contract against `testdata/golden/coach/` fixtures and HttpCoachClient over loopback. */
class CoachClientTest {
    private val servers = mutableListOf<HttpServer>()

    @After
    fun stop() = servers.forEach { it.stop(0) }

    private val root = File("../../..").canonicalFile
    private fun fixture(name: String) = File(root, "testdata/golden/coach/$name").also { check(it.exists()) { "missing $name" } }.readText()

    private val request = CoachRequest(
        message = "Why 245 on squat today?",
        thread = listOf(WireTurn(Who.You, "How is my recovery looking?"), WireTurn(Who.Coach, "Readiness is fine, but your quads are still sore from Friday.")),
        context = CoachRequestContext("Lower A", "recovery 7, quads 4", WireLift("Squat top set", 245.0, "lb", 4, 4, 8.0)),
    )

    private fun normalised(e: JsonElement): Any? = when (e) {
        is JsonObject -> e.mapValues { normalised(it.value) }
        is JsonArray -> e.map(::normalised)
        is JsonPrimitive -> if (e.isString) e.content else e.doubleOrNull ?: e.content
    }

    private fun serve(status: Int, body: String, seenPath: AtomicReference<String>? = null, pauseMs: Long = 0): String {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { x: HttpExchange ->
            seenPath?.set("${x.requestMethod} ${x.requestURI.path} ${x.requestHeaders.getFirst("Content-Type")}")
            if (pauseMs > 0) Thread.sleep(pauseMs)
            val bytes = body.toByteArray()
            x.responseHeaders.add("Content-Type", "application/json")
            x.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) x.responseBody.use { it.write(bytes) }
            x.close()
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    @Test
    fun goldenFixturesWireContractAndErrorClassification() {
        // The fixture is shared with the server, which also takes a memory list; the phone keeps none.
        val ask = CoachJson.parseToJsonElement(fixture("ask_request.json")).jsonObject
        val expected = JsonObject(ask + ("context" to JsonObject(ask.getValue("context").jsonObject - "memory")))
        assertEquals(normalised(expected), normalised(CoachJson.parseToJsonElement(CoachJson.encodeToString(request))))
        assertEquals("""{"message":"hi"}""", CoachJson.encodeToString(CoachRequest("hi")))

        val ok = (parseCoachResult(200, fixture("ask_ok.json")) as CoachResult.Answer).response
        assertEquals(ReplyStatus.Ok, ok.status)
        assertEquals(CoachLimits(-10.0, 2.5, -2, 1), ok.limits)
        assertEquals(SuggestionStatus.Accepted, ok.suggestion!!.status)
        assertEquals(SuggestionStatus.Clamped, (parseCoachResult(200, fixture("ask_ok.json").replace("\"accepted\"", "\"clamped\"")) as CoachResult.Answer).response.suggestion!!.status)
        assertEquals(ReplyStatus.Ok, (parseCoachResult(200, fixture("ask_ok.json").replaceFirst("{", """{"extra":1,""")) as CoachResult.Answer).response.status)

        val declined = (parseCoachResult(200, fixture("ask_declined.json")) as CoachResult.Answer).response
        assertTrue(declined.status == ReplyStatus.Declined && declined.suggestion == null)

        val degraded = parseCoachResult(502, fixture("ask_degraded.json")) as CoachResult.Unavailable
        assertEquals(Why.Degraded to "fetch failed: connection refused", degraded.why to degraded.detail)
        val unauth = parseCoachResult(401, fixture("ask_unauthorized.json")) as CoachResult.Unavailable
        assertEquals(Why.NotRecognised to "missing Tailscale identity", unauth.why to unauth.detail)

        for (code in listOf(502, 503, 504)) assertEquals(Why.Unreachable, (parseCoachResult(code, "<html>Bad Gateway</html>") as CoachResult.Unavailable).why)
        assertEquals(Why.Unreachable, (parseCoachResult(502, """{"degraded":false,"error":"x"}""") as CoachResult.Unavailable).why)
        assertEquals(Why.Failed to "message is required", (parseCoachResult(400, """{"error":"message is required"}""") as CoachResult.Unavailable).let { it.why to it.detail })
        for (bad in listOf("", "not json", "[]", "{}", """{"status":"weird","reply":"x","limits":{}}""")) {
            assertEquals(Why.Failed, (parseCoachResult(200, bad) as CoachResult.Unavailable).why)
        }
        assertNull((parseCoachResult(401, "not json") as CoachResult.Unavailable).detail)
    }

    @Test
    fun httpClientPostsReadsHandlesTimeoutClosedPortAndBadUrl() = runBlocking {
        val seen = AtomicReference<String>()
        val ok = HttpCoachClient(serve(200, fixture("ask_ok.json"), seen) + "/").ask(request) as CoachResult.Answer
        assertEquals(240.0, ok.response.suggestion!!.coach.weight, 0.0)
        assertEquals("POST /api/coach/ask application/json; charset=utf-8", seen.get())

        assertEquals(Why.Degraded, (HttpCoachClient(serve(502, fixture("ask_degraded.json"))).ask(request) as CoachResult.Unavailable).why)
        assertEquals(Why.NotRecognised, (HttpCoachClient(serve(401, fixture("ask_unauthorized.json"))).ask(request) as CoachResult.Unavailable).why)
        assertEquals(Why.Unreachable, (HttpCoachClient(serve(503, "")).ask(request) as CoachResult.Unavailable).why)

        val closedUrl = serve(200, "{}")
        servers.removeLast().stop(0)
        assertEquals(Why.Unreachable, (HttpCoachClient(closedUrl, connectTimeoutMs = 200).ask(request) as CoachResult.Unavailable).why)

        val slowUrl = serve(200, fixture("ask_ok.json"), pauseMs = 300)
        assertEquals(Why.Unreachable, (HttpCoachClient(slowUrl, readTimeoutMs = 50).ask(request) as CoachResult.Unavailable).why)
        assertTrue((HttpCoachClient("not a url").ask(request) as CoachResult.Unavailable).why in setOf(Why.Failed, Why.Unreachable))
    }
}
