package com.runline.app.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnServerCheckTest {
    private val asked = mutableListOf<String>()

    private fun offering(
        vararg models: String,
        finish: String = "stop",
    ) = OwnServerProvider({ method, path, _, body, _ ->
        asked += body?.let { JSONObject(it).getString("model") } ?: "$method $path"
        val choice = JSONObject().put("finish_reason", finish).put("message", JSONObject().put("content", "Yes"))
        val list = models.map { JSONObject().put("id", it) }
        AiHttpResponse(200, JSONObject().put("data", list).put("choices", listOf(choice)).toString())
    })

    private fun check(
        server: OwnServerProvider,
        chosen: List<String> = emptyList(),
        wanted: () -> Boolean = { true },
    ) = OwnServerCheck.run(server, "", chosen, wanted)

    @Test fun theOnlyChatModelIsPickedAndTried() {
        val offer = check(offering("text-embedding-nomic-embed-text-v1.5", "llama3.2:latest", "bge-m3"))
        assertEquals(listOf("llama3.2:latest"), offer.models)
        assertTrue(offer.settled)
        assertEquals(listOf("GET /v1/models", "llama3.2:latest"), asked)
    }

    @Test fun severalModelsAreOfferedWithoutLoadingAny() {
        val offer = check(offering("gemma3:12b", "llama3.2:latest"))
        assertEquals(listOf("gemma3:12b", "llama3.2:latest"), offer.models)
        assertFalse(offer.settled)
        assertEquals(listOf("GET /v1/models"), asked)
    }

    @Test fun aServerWithNothingToChatWithIsNotSettled() {
        val offer = check(offering("whisper-large-v3", "all-minilm:latest", "Qwen3-Reranker-4B"))
        assertTrue(offer.models.isEmpty())
        assertFalse(offer.settled)
    }

    @Test fun chosenModelsAreTriedWithoutAskingForTheList() {
        assertTrue(check(offering(), listOf("one", "two")).settled)
        assertEquals(listOf("one", "two"), asked)
    }

    @Test fun aCheckNobodyWaitsForStops() {
        val failure = assertThrows(AiFailure::class.java) { check(offering(), listOf("one")) { false } }
        assertEquals(AiFailure.Reason.DISABLED, failure.reason)
        assertTrue(asked.isEmpty())
    }

    @Test fun aModelThatIsStillThinkingAtTheEndOfALineIsRefused() {
        val failure = assertThrows(AiFailure::class.java) { check(offering("deep-thinker", finish = "length")) }
        assertEquals(AiFailure.Reason.THINKING, failure.reason)
    }

    @Test fun ordinaryNamesAreNotMistakenForOtherKindsOfModel() {
        val names = listOf("Qwen4-35B-A3B-UD-IQ4_XS", "gemma3:12b", "org/Clipper-7B", "mistral-small", "gpt-oss:20b")
        for (name in names) assertTrue(name, OwnServerCheck.canChat(name))
    }
}
