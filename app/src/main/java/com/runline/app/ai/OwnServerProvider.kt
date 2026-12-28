package com.runline.app.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

object OwnServerAddress {
    private const val MAX_LENGTH = 253
    private const val MAX_PORT = 65_535

    fun normalize(value: String): String? {
        val typed = value.trim().trimEnd('/').removeSuffix("/v1")
        if (typed.length > MAX_LENGTH) return null
        val uri = runCatching { URI(if ("://" in typed) typed else "https://$typed") }.getOrNull()
        return uri?.takeIf(::isPlainHttps)?.let {
            val port = if (it.port < 0) "" else ":${it.port}"
            "https://${it.host.lowercase(Locale.ROOT)}$port"
        }
    }

    private fun isPlainHttps(uri: URI): Boolean {
        val extras = listOf(uri.rawUserInfo, uri.rawPath, uri.rawQuery, uri.rawFragment)
        val https = uri.scheme.equals("https", ignoreCase = true) && uri.host != null
        return https && uri.port <= MAX_PORT && extras.all { it.isNullOrEmpty() }
    }
}

class OwnServerProvider(
    transport: AiTransport,
    onMetric: (AiRequestMetric) -> Unit = {},
) : CoachAiProvider {
    private val calls = AiCalls(transport) { onMetric(it.copy(estimatedUsd = 0.0)) }

    override val rewrites = LINE_REWRITES

    fun models(key: String): List<String> {
        val response = calls.send(key, AiCall("GET", "/v1/models", "", null, LIST_TIMEOUT_MS))
        return runCatching {
            val data = JSONObject(response.body).getJSONArray("data")
            (0 until data.length()).map { data.getJSONObject(it).getString("id") }.filter(AiProviderCatalog.ownServer::accepts)
        }.getOrElse { throw AiFailure(AiFailure.Reason.RESPONSE) }
    }

    override fun checkModel(
        key: String,
        model: String,
    ) {
        val response = send(key, model, request(model, "Reply with one word.", "Ready?", LINE_TOKENS), LOAD_TIMEOUT_MS)
        if (finish(response) == "length") throw AiFailure(AiFailure.Reason.THINKING)
        complete(response)
    }

    override fun warmUp(
        key: String,
        model: String,
        system: String,
    ) {
        send(key, model, request(model, system, "Ready?", CHECK_TOKENS), LOAD_TIMEOUT_MS)
    }

    override fun message(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        maxTokens: Int,
        timeoutMs: Int,
    ): String = complete(send(key, model, request(model, system, data.toString(), maxTokens), timeoutMs))

    override fun quickMessage(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        maxTokens: Int,
        timeoutMs: Int,
        instant: Boolean,
    ): String {
        val body = request(model, system, LiveBrief.of(data), minOf(maxTokens, LINE_TOKENS)).put("stop", JSONArray().put("\n"))

        fun line() = complete(send(key, model, body, timeoutMs))
        return try {
            line()
        } catch (failure: AiFailure) {
            if (failure.reason != AiFailure.Reason.RESPONSE) throw failure
            line()
        }
    }

    override fun structuredMessage(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        schema: JSONObject,
        maxTokens: Int,
        timeoutMs: Int,
    ): String {
        val format = JSONObject().put("name", "answer").put("strict", true).put("schema", schema)
        val body = request(model, system, data.toString(), maxTokens + THINKING_TOKENS)
        body.put("chat_template_kwargs", JSONObject().put("enable_thinking", true).put("reasoning_effort", "low"))
        body.put("response_format", JSONObject().put("type", "json_schema").put("json_schema", format))
        return complete(send(key, model, body, timeoutMs))
    }

    private fun request(
        model: String,
        system: String,
        text: String,
        maxTokens: Int,
    ): JSONObject {
        fun said(
            role: String,
            content: String,
        ) = JSONObject().put("role", role).put("content", content)
        return JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("stream", false)
            .put("temperature", TEMPERATURE)
            .put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
            .put("messages", JSONArray().put(said("system", system)).put(said("user", text)))
    }

    private fun send(
        key: String,
        model: String,
        body: JSONObject,
        timeoutMs: Int,
    ): AiHttpResponse {
        require(AiProviderCatalog.ownServer.accepts(model))
        return calls.send(key, AiCall("POST", "/v1/chat/completions", model, body.toString(), timeoutMs))
    }

    private fun finish(response: AiHttpResponse): String? =
        runCatching {
            JSONObject(response.body).getJSONArray("choices").getJSONObject(0).getString("finish_reason")
        }.getOrNull()

    private fun complete(response: AiHttpResponse): String =
        runCatching {
            val choice = JSONObject(response.body).getJSONArray("choices").getJSONObject(0)
            require(finish(response) == "stop")
            val text = choice.getJSONObject("message").getString("content").trim()
            require(text.isNotBlank() && text.length <= MAX_ANSWER_CHARS)
            text
        }.getOrElse { throw AiFailure(AiFailure.Reason.RESPONSE) }

    private companion object {
        const val CHECK_TOKENS = 8
        const val LINE_REWRITES = 3
        const val LINE_TOKENS = 160
        const val LIST_TIMEOUT_MS = 15_000
        const val LOAD_TIMEOUT_MS = 60_000
        const val MAX_ANSWER_CHARS = 80_000
        const val TEMPERATURE = 0.6
        const val THINKING_TOKENS = 4_096
    }
}
