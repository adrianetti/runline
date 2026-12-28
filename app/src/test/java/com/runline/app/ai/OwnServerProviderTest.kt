package com.runline.app.ai

import com.runline.app.core.CoachCue
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class OwnServerProviderTest {
    private val model = "Qwen4-35B-A3B-UD-IQ4_XS"
    private val requests = mutableListOf<Pair<String, JSONObject?>>()
    private val metrics = mutableListOf<AiRequestMetric>()

    private fun answering(
        body: String,
        status: Int = 200,
    ) = OwnServerProvider(
        { method, path, key, sent, _ ->
            assertEquals("fake-key", key)
            requests += "$method $path" to sent?.let(::JSONObject)
            AiHttpResponse(status, body)
        },
        { metrics += it },
    )

    private fun answer(
        text: String,
        finish: String = "stop",
    ) = JSONObject()
        .put("choices", listOf(JSONObject().put("finish_reason", finish).put("message", JSONObject().put("content", text))))
        .put("usage", JSONObject().put("prompt_tokens", 900).put("completion_tokens", 20))
        .toString()

    private fun reasonOf(block: () -> Unit) = assertThrows(AiFailure::class.java) { block() }.reason

    @Test fun aLiveLineIsAskedWithoutThinkingAndCostsNothing() {
        val input = JSONObject().put("point", "Kilometre 5 is done.")
        val line = answering(answer(" Buen ritmo. ")).quickMessage("fake-key", model, "system", input, 400)
        assertEquals("Buen ritmo.", line)
        val (path, body) = requests.single()
        assertEquals("POST /v1/chat/completions", path)
        assertEquals(model, body!!.getString("model"))
        assertEquals(160, body.getInt("max_tokens"))
        assertFalse(body.getBoolean("stream"))
        assertFalse(body.getJSONObject("chat_template_kwargs").getBoolean("enable_thinking"))
        val messages = body.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("content"))
        val brief = messages.getJSONObject(1).getString("content")
        assertTrue(brief.contains("point: Kilometre 5 is done."))
        assertFalse(brief.contains('{'))
        assertEquals("[\"\\n\"]", body.getJSONArray("stop").toString())
        val metric = metrics.single()
        assertEquals(900L, metric.inputTokens)
        assertEquals(20L, metric.outputTokens)
        assertEquals(0.0, metric.estimatedUsd!!, 0.0)
    }

    @Test fun aLiveLineThatRunsOnIsAskedForOnceMoreAndOtherFailuresAreNot() {
        val replies = ArrayDeque(listOf(answer("Sigue y sigue", "length"), answer("Buen ritmo.")))
        val provider = OwnServerProvider({ _, _, _, _, _ -> AiHttpResponse(200, replies.removeFirst()) })
        assertEquals("Buen ritmo.", provider.quickMessage("fake-key", model, "", JSONObject(), 400))
        val endless = answering(answer("x", "length"))
        assertEquals(AiFailure.Reason.RESPONSE, reasonOf { endless.quickMessage("fake-key", model, "", JSONObject(), 400) })
        assertEquals(2, requests.size)
        requests.clear()
        val locked = answering("", 401)
        assertEquals(AiFailure.Reason.KEY, reasonOf { locked.quickMessage("fake-key", model, "", JSONObject(), 400) })
        assertEquals(1, requests.size)
    }

    @Test fun aStructuredAnswerThinksBrieflyAndCarriesItsSchema() {
        val schema = JSONObject().put("type", "object")
        val text = answering(answer("{\"goal\":\"REST\"}")).structuredMessage("fake-key", model, "s", JSONObject(), schema, 2048)
        assertEquals("{\"goal\":\"REST\"}", text)
        val body = requests.single().second!!
        assertEquals("low", body.getJSONObject("chat_template_kwargs").getString("reasoning_effort"))
        assertTrue(body.getInt("max_tokens") > 2048)
        val format = body.getJSONObject("response_format")
        assertEquals("json_schema", format.getString("type"))
        assertEquals(schema.toString(), format.getJSONObject("json_schema").getJSONObject("schema").toString())
    }

    @Test fun cutOffEmptyOrUnreadableAnswersAreRejected() {
        for (body in listOf(answer("partial", "length"), answer("  "), "{\"choices\":[]}", "<html>")) {
            val reason = reasonOf { answering(body).message("fake-key", model, "", JSONObject(), 400) }
            assertEquals(body, AiFailure.Reason.RESPONSE, reason)
        }
    }

    @Test fun serverErrorsKeepTheirMeaningAndNeverEchoTheBodyOrKey() {
        val reasons =
            mapOf(
                401 to AiFailure.Reason.KEY,
                400 to AiFailure.Reason.MODEL,
                429 to AiFailure.Reason.RATE_LIMIT,
                503 to AiFailure.Reason.SERVER,
            )
        for ((status, reason) in reasons) {
            val failure = assertThrows(AiFailure::class.java) { answering("secret-body", status).checkModel("fake-key", model) }
            assertEquals(reason, failure.reason)
            assertFalse(failure.toString().contains("secret") || failure.toString().contains("fake-key"))
        }
        assertFalse(metrics.toString().contains("secret") || metrics.toString().contains("fake-key"))
    }

    @Test fun theModelListComesFromTheServerWithoutUnusableNames() {
        val listed = answering("""{"data":[{"id":"$model"},{"id":"bad name?x=1"}]}""").models("fake-key")
        assertEquals(listOf(model), listed)
        assertEquals("GET /v1/models" to null, requests.single())
        assertEquals(AiFailure.Reason.RESPONSE, reasonOf { answering("{}").models("fake-key") })
    }

    @Test fun warmingUpLoadsTheModelAndTheCoachInstructionsWithATinyRequestThatMayBeCutOff() {
        answering(answer("Re", "length")).warmUp("fake-key", model, "coach")
        val body = requests.single().second!!
        assertTrue(body.getInt("max_tokens") < 20)
        assertEquals("coach", body.getJSONArray("messages").getJSONObject(0).getString("content"))
    }

    @Test fun aFlawedLineIsRewrittenUpToThreeTimesAndThenDropped() {
        val good = "¡Tercer kilómetro en 7 minutos 22, qué bien!"
        val wrong = "¡Kilómetro 4 en 7 minutos 22!"

        fun spoken(vararg lines: String): String? {
            val replies = ArrayDeque(lines.map(::answer))
            requests.clear()
            val provider =
                OwnServerProvider({ method, path, _, sent, _ ->
                    requests += "$method $path" to sent?.let(::JSONObject)
                    AiHttpResponse(200, replies.removeFirst())
                })
            val third = LiveMilestone.of(CoachCue.Kilometre(3, 457.0, splitPaceSeconds = 441.6, previousSplitPaceSeconds = 460.9))
            val call = LiveCall(LiveTrigger.MOMENT, LiveMoment.KILOMETRE, LiveFocus.SPLIT_DETAIL, 1)
            return LiveAiAdvice.compose(provider, "fake-key", model, "Spanish", JSONObject(), call, milestone = third)?.text
        }
        assertEquals(good, spoken(wrong, wrong, wrong, good))
        assertEquals(4, requests.size)
        val last =
            requests
                .last()
                .second!!
                .getJSONArray("messages")
                .getJSONObject(1)
                .getString("content")
        assertTrue(last.contains("rejected_draft: $wrong"))
        assertNull(spoken(wrong, wrong, wrong, wrong, good))
        assertEquals(1, AnthropicProvider().rewrites)
    }

    @Test fun rewritesStopWhenTheMomentToSpeakIsPassing() {
        assertTrue(LiveAiAdvice.mayRewrite(1, instant = true, spentMs = 3_000))
        assertTrue(LiveAiAdvice.mayRewrite(2, instant = true, spentMs = 2_000))
        assertFalse(LiveAiAdvice.mayRewrite(2, instant = true, spentMs = 2_500))
        assertTrue(LiveAiAdvice.mayRewrite(3, instant = false, spentMs = 2_500))
        assertFalse(LiveAiAdvice.mayRewrite(3, instant = false, spentMs = 9_000))
    }

    @Test fun addressesAreHttpsOriginsOnly() {
        val origin = "https://pc.example.ts.net"
        for (typed in listOf("pc.example.ts.net", " $origin/ ", "$origin/v1", "$origin/v1/", "HTTPS://PC.example.ts.net")) {
            assertEquals(typed, origin, OwnServerAddress.normalize(typed))
        }
        assertEquals("$origin:8443", OwnServerAddress.normalize("$origin:8443"))
        val refused =
            listOf("", "http://pc.example.ts.net", "ftp://pc", "https://me@pc", "a b") +
                listOf("?x=1", "#x", "/other", ":99999").map { origin + it }
        for (typed in refused) assertNull(typed, OwnServerAddress.normalize(typed))
    }

    @Test fun aConfigurationNeedsAnAddressAndItsOwnKindOfModel() {
        val claude = AiConfig(enabled = true, liveModel = model, reviewModel = model, serverUrl = "https://pc.example")
        val own = claude.copy(provider = AiProviderCatalog.OWN_SERVER)
        assertTrue(own.isReady(hasKey = true))
        assertFalse(own.isReady(hasKey = false))
        assertFalse(own.copy(serverUrl = "").valid())
        assertFalse(own.copy(serverUrl = "http://pc.example").valid())
        assertFalse(own.copy(liveModel = "").valid())
        assertFalse(claude.valid())
        assertTrue(own.coachProvider() is OwnServerProvider)
        assertTrue(AiConfig().coachProvider() is AnthropicProvider)
    }

    @Test fun everyProviderKeepsItsKeyApart() {
        val options = AiProviderCatalog.providers
        assertEquals(options.size, options.map { it.keyFile }.toSet().size)
        assertEquals(options.size, options.map { it.keyAlias }.toSet().size)
        assertEquals("anthropic-key.enc" to "runline-anthropic-v1", AiProviderCatalog.anthropic.let { it.keyFile to it.keyAlias })
    }

    @Test fun theTransportSendsTheKeyToItsOriginAndDoesNotFollowRedirects() {
        val seen = mutableListOf<Pair<String, String?>>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            seen += exchange.requestURI.path to exchange.requestHeaders.getFirst("Authorization")
            assertNull(exchange.requestHeaders.getFirst("anthropic-version"))
            exchange.responseHeaders.add("Location", "/elsewhere")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()
        try {
            val transport = HttpAiTransport("http://127.0.0.1:${server.address.port}")
            assertEquals(302, transport.request("GET", "/v1/models", "fake-key", null, 5_000).status)
        } finally {
            server.stop(0)
        }
        assertEquals(listOf<Pair<String, String?>>("/v1/models" to "Bearer fake-key"), seen)
    }

    @Test fun aServerWithoutAKeyIsAskedWithoutOne() {
        val seen = mutableListOf<String?>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            seen += exchange.requestHeaders.getFirst("Authorization")
            exchange.sendResponseHeaders(204, -1)
            exchange.close()
        }
        server.start()
        try {
            HttpAiTransport("http://127.0.0.1:${server.address.port}").request("GET", "/v1/models", "", null, 5_000)
        } finally {
            server.stop(0)
        }
        assertEquals(listOf<String?>(null), seen)
    }

    @Test fun eachConnectionProblemHasItsOwnReason() {
        assertEquals(AiFailure.Reason.ADDRESS, AiFailure.Reason.of(UnknownHostException()))
        val untrusted = SSLHandshakeException("untrusted").apply { initCause(CertificateException("unknown issuer")) }
        assertEquals(AiFailure.Reason.CERTIFICATE, AiFailure.Reason.of(untrusted))
        assertEquals(AiFailure.Reason.CERTIFICATE, AiFailure.Reason.of(SSLPeerUnverifiedException("other name")))
        assertEquals(AiFailure.Reason.NETWORK, AiFailure.Reason.of(SSLHandshakeException("connection closed by peer")))
        assertEquals(AiFailure.Reason.NETWORK, AiFailure.Reason.of(SocketTimeoutException()))
        for ((status, reason) in mapOf(
            401 to AiFailure.Reason.KEY,
            404 to AiFailure.Reason.MODEL,
            429 to AiFailure.Reason.RATE_LIMIT,
            502 to AiFailure.Reason.SERVER,
            503 to AiFailure.Reason.SERVER,
            504 to AiFailure.Reason.SERVER,
            500 to AiFailure.Reason.NETWORK,
        )) {
            assertEquals("$status", reason, reasonOf { answering("", status).models("fake-key") })
        }
    }

    @Test fun anAddressWhereNothingListensIsNoAnswer() {
        val port = ServerSocket(0).use { it.localPort }
        val transport = HttpAiTransport("http://127.0.0.1:$port")
        assertEquals(AiFailure.Reason.NETWORK, reasonOf { transport.request("GET", "/v1/models", "", null, 2_000) })
    }
}
