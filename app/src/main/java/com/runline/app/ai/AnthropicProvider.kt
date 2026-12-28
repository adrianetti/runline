package com.runline.app.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException

interface CoachAiProvider {
    val rewrites: Int get() = 1

    fun message(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        maxTokens: Int,
        timeoutMs: Int = 45_000,
    ): String

    fun structuredMessage(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        schema: JSONObject,
        maxTokens: Int,
        timeoutMs: Int = 45_000,
    ): String = message(key, model, system, data, maxTokens, timeoutMs)

    fun quickMessage(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        maxTokens: Int,
        timeoutMs: Int = 12_000,
        instant: Boolean = true,
    ): String = message(key, model, system, data, maxTokens, timeoutMs)

    fun checkModel(
        key: String,
        model: String,
    )

    fun warmUp(
        key: String,
        model: String,
        system: String,
    ) {}
}

data class AiHttpResponse(
    val status: Int,
    val body: String,
)

fun interface AiTransport {
    fun request(
        method: String,
        path: String,
        key: String,
        body: String?,
        timeoutMs: Int,
    ): AiHttpResponse
}

class AiFailure(
    val reason: Reason,
) : Exception(reason.name) {
    enum class Reason {
        KEY,
        MODEL,
        RATE_LIMIT,
        NETWORK,
        ADDRESS,
        CERTIFICATE,
        SERVER,
        THINKING,
        RESPONSE,
        DISABLED,
        STORAGE,
        ;

        companion object {
            fun of(error: IOException): Reason =
                when {
                    error is UnknownHostException -> ADDRESS
                    error is SSLPeerUnverifiedException || isUntrusted(error) -> CERTIFICATE
                    else -> NETWORK
                }

            private fun isUntrusted(error: IOException): Boolean {
                val causes = generateSequence<Throwable>(error) { it.cause }
                return causes.any { it is CertificateException || it is CertPathValidatorException }
            }
        }
    }
}

class AnthropicProvider(
    transport: AiTransport = HttpAiTransport("https://api.anthropic.com", mapOf("anthropic-version" to "2026-10-21")),
    onMetric: (AiRequestMetric) -> Unit = {},
) : CoachAiProvider {
    private val calls = AiCalls(transport, onMetric)

    override fun checkModel(
        key: String,
        model: String,
    ) {
        require(AiConfig.validModel(model))
        val response = calls.send(key, AiCall("GET", "/v1/models/$model", model, null, 15_000))
        if (runCatching { JSONObject(response.body).getString("id").isNotBlank() }.getOrDefault(false).not()) throw AiFailure(AiFailure.Reason.RESPONSE)
    }

    override fun message(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        maxTokens: Int,
        timeoutMs: Int,
    ): String = sendMessage(key, model, system, data, null, maxTokens, timeoutMs)

    override fun quickMessage(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        maxTokens: Int,
        timeoutMs: Int,
        instant: Boolean,
    ): String =
        try {
            sendMessage(key, model, system, data, null, maxTokens, timeoutMs, quick = if (instant) Quick.INSTANT else Quick.BRIEF)
        } catch (e: AiFailure) {
            if (e.reason != AiFailure.Reason.MODEL) throw e
            sendMessage(key, model, system, data, null, maxOf(maxTokens, 1536), timeoutMs)
        }

    override fun structuredMessage(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        schema: JSONObject,
        maxTokens: Int,
        timeoutMs: Int,
    ): String = sendMessage(key, model, system, data, schema, maxTokens, timeoutMs)

    private fun sendMessage(
        key: String,
        model: String,
        system: String,
        data: JSONObject,
        schema: JSONObject?,
        maxTokens: Int,
        timeoutMs: Int,
        quick: Quick? = null,
    ): String {
        require(AiConfig.validModel(model))
        require(maxTokens in 100..16_000)
        val body =
            JSONObject()
                .put("model", model)
                .put("max_tokens", maxTokens)
                .put("stream", false)
                .put("system", system)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", data.toString())))
        when (quick) {
            Quick.INSTANT -> body.put("thinking", JSONObject().put("type", "disabled")).put("output_config", JSONObject().put("effort", "medium"))
            Quick.BRIEF -> body.put("max_tokens", maxOf(maxTokens, 2500)).put("output_config", JSONObject().put("effort", "low"))
            null -> Unit
        }
        if (schema != null) {
            body.put(
                "output_config",
                JSONObject().put(
                    "format",
                    JSONObject()
                        .put("type", "json_schema")
                        .put("schema", schema),
                ),
            )
        }
        val response = calls.send(key, AiCall("POST", "/v1/messages", model, body.toString(), timeoutMs))
        return runCatching {
            val json = JSONObject(response.body)
            require(json.optString("stop_reason") != "max_tokens")
            if (schema != null) require(json.optString("stop_reason") == "end_turn")
            val blocks = json.getJSONArray("content")
            val text =
                (0 until blocks.length())
                    .map { blocks.getJSONObject(it) }
                    .filter { it.optString("type") == "text" }
                    .joinToString("\n") { it.getString("text") }
                    .trim()
            require(text.isNotBlank() && text.length <= 80_000)
            text
        }.getOrElse { throw AiFailure(AiFailure.Reason.RESPONSE) }
    }

    private enum class Quick { INSTANT, BRIEF }
}

class HttpAiTransport(
    private val origin: String,
    private val headers: Map<String, String> = emptyMap(),
) : AiTransport {
    override fun request(
        method: String,
        path: String,
        key: String,
        body: String?,
        timeoutMs: Int,
    ): AiHttpResponse {
        require(path.startsWith("/v1/") && !path.contains('?'))
        val connection = URL(origin + path).openConnection() as HttpURLConnection
        val deadline = interrupter.schedule({ connection.disconnect() }, timeoutMs.toLong() + 10_000, java.util.concurrent.TimeUnit.MILLISECONDS)
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = timeoutMs
            if (key.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $key")
            headers.forEach(connection::setRequestProperty)
            connection.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                require(bytes.size <= 180_000)
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val source = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = source?.use { it.readNBytesCompat(1_000_000) } ?: byteArrayOf()
            return AiHttpResponse(status, bytes.toString(Charsets.UTF_8))
        } catch (e: AiFailure) {
            throw e
        } catch (e: IOException) {
            throw AiFailure(AiFailure.Reason.of(e))
        } catch (_: Exception) {
            throw AiFailure(AiFailure.Reason.NETWORK)
        } finally {
            deadline.cancel(false)
            connection.disconnect()
        }
    }

    companion object {
        private val interrupter =
            java.util.concurrent.Executors
                .newSingleThreadScheduledExecutor()
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val size = read(buffer)
        if (size < 0) break
        if (out.size() + size > limit) throw AiFailure(AiFailure.Reason.RESPONSE)
        out.write(buffer, 0, size)
    }
    return out.toByteArray()
}
