package com.runline.app.ai

import org.json.JSONArray
import org.json.JSONObject

internal object LiveBrief {
    private const val CLOSING = "Now say your one line to the runner. Only the line."

    fun of(data: JSONObject): String = (lasting(data) + current(data) + correction(data) + "" + CLOSING).joinToString("\n")

    private fun lasting(data: JSONObject): List<String> {
        val heard = strings(data.optJSONArray(EarlierRunLines.PROMPT_KEY)).map { "- $it" }
        val said = objects(data.optJSONArray("already_said")).map { "- ${it.optString("source")}: ${it.optString("text")}" }
        val effort = listOf("intended_effort: ${data.optString("intended_effort")}")
        return effort + section(EarlierRunLines.PROMPT_KEY, heard) + section("already_said, oldest first", said)
    }

    private fun current(data: JSONObject): List<String> {
        val avoid = data.optJSONObject("avoid") ?: JSONObject()
        val why = data.optJSONObject("why_now") ?: JSONObject()
        val numbers = data.optJSONObject("numbers") ?: JSONObject()
        val figures = numbers.keys().asSequence().map { "$it = ${numbers.optString(it)}" }
        val reason = listOf("trigger", "moment").filterNot(why::isNull).joinToString(" ") { why.optString(it) }
        return listOf(
            "avoid.openings_already_used: ${strings(avoid.optJSONArray("openings_already_used")).joinToString(" | ")}",
            "avoid.words_already_overused: ${strings(avoid.optJSONArray("words_already_overused")).joinToString()}",
            "avoid.effort_level_mentioned_recently: ${avoid.optBoolean("effort_level_mentioned_recently")}",
            "why_now: $reason",
            "why_now.style: ${why.optString("style")}",
            "point: ${data.optString("point")}",
            "numbers: ${figures.joinToString("; ").ifEmpty { "none" }}",
        ) + if (data.isNull("hint")) emptyList() else listOf("hint: ${data.optString("hint")}")
    }

    private fun correction(data: JSONObject): List<String> {
        val draft = data.optJSONObject("rejected_draft") ?: return emptyList()
        return listOf(
            "rejected_draft: ${draft.optString("text")}",
            "its problem: ${draft.optString("problem")}",
            draft.optString("instruction"),
        )
    }

    private fun section(
        title: String,
        lines: List<String>,
    ) = if (lines.isEmpty()) emptyList() else listOf("$title:") + lines

    private fun strings(items: JSONArray?) = (0 until (items?.length() ?: 0)).mapNotNull { items?.optString(it) }

    private fun objects(items: JSONArray?) = (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
}
