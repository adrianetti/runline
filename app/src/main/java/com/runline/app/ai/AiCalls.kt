package com.runline.app.ai

import java.net.HttpURLConnection.HTTP_BAD_GATEWAY
import java.net.HttpURLConnection.HTTP_BAD_REQUEST
import java.net.HttpURLConnection.HTTP_FORBIDDEN
import java.net.HttpURLConnection.HTTP_GATEWAY_TIMEOUT
import java.net.HttpURLConnection.HTTP_MULT_CHOICE
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_OK
import java.net.HttpURLConnection.HTTP_UNAUTHORIZED
import java.net.HttpURLConnection.HTTP_UNAVAILABLE

internal data class AiCall(
    val method: String,
    val path: String,
    val model: String,
    val body: String?,
    val timeoutMs: Int,
)

internal class AiCalls(
    private val transport: AiTransport,
    private val onMetric: (AiRequestMetric) -> Unit,
) {
    fun send(
        key: String,
        call: AiCall,
    ): AiHttpResponse = tracked(key, call).also(::check)

    private fun tracked(
        key: String,
        call: AiCall,
    ): AiHttpResponse {
        val at = System.currentTimeMillis()
        val start = System.nanoTime()
        val result = runCatching { transport.request(call.method, call.path, key, call.body, call.timeoutMs) }
        val failure = result.exceptionOrNull()?.let { (it as? AiFailure)?.reason?.name ?: AiFailure.Reason.NETWORK.name }
        runCatching {
            val duration = (System.nanoTime() - start) / NANOS_PER_MS
            onMetric(AiRequestMetric.from(call.model, call.method, result.getOrNull(), at, duration, failure))
        }
        return result.getOrThrow()
    }

    private fun check(response: AiHttpResponse) {
        if (response.status in HTTP_OK until HTTP_MULT_CHOICE) return
        throw AiFailure(
            when (response.status) {
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> AiFailure.Reason.KEY
                HTTP_BAD_REQUEST, HTTP_NOT_FOUND -> AiFailure.Reason.MODEL
                HTTP_TOO_MANY_REQUESTS -> AiFailure.Reason.RATE_LIMIT
                HTTP_BAD_GATEWAY, HTTP_UNAVAILABLE, HTTP_GATEWAY_TIMEOUT -> AiFailure.Reason.SERVER
                else -> AiFailure.Reason.NETWORK
            },
        )
    }

    private companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val NANOS_PER_MS = 1_000_000
    }
}
