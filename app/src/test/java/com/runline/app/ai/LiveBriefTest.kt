package com.runline.app.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveBriefTest {
    private fun spoken(
        index: Int,
        text: String,
    ) = JSONObject().put("text", text).put("source", "AI").put("seconds_ago", 60 * index)

    private fun input(vararg said: String) =
        JSONObject()
            .put("why_now", JSONObject().put("trigger", "MOMENT").put("moment", "KILOMETRE").put("style", "WARM"))
            .put("point", "Kilometre 3 is done.")
            .put("numbers", JSONObject().put("time_of_this_kilometre", "7 minutos 22"))
            .put("hint", "Next: stay loose.")
            .put("intended_effort", "EASY")
            .put("already_said", JSONArray(said.mapIndexed(::spoken)))
            .put("avoid", JSONObject().put("openings_already_used", JSONArray(said.map { it.substringBefore(' ') })))
            .put(EarlierRunLines.PROMPT_KEY, JSONArray(listOf("Buen ritmo ayer.")))

    @Test fun theBriefIsPlainTextThatEndsByAskingForTheLine() {
        val brief = LiveBrief.of(input("Vamos allá."))
        for (part in listOf(
            "intended_effort: EASY",
            "- Buen ritmo ayer.",
            "- AI: Vamos allá.",
            "why_now: MOMENT KILOMETRE",
            "why_now.style: WARM",
            "point: Kilometre 3 is done.",
            "numbers: time_of_this_kilometre = 7 minutos 22",
            "hint: Next: stay loose.",
        )) {
            assertTrue(part, brief.lines().contains(part))
        }
        assertEquals("Now say your one line to the runner. Only the line.", brief.lines().last())
        assertFalse(brief.contains('{') || brief.contains("seconds_ago") || brief.contains("rejected_draft"))
    }

    @Test fun whatLastsComesFirstSoTheServerCanReuseIt() {
        val before = LiveBrief.of(input("Vamos allá.", "Suelta los hombros."))
        val after = LiveBrief.of(input("Vamos allá.", "Suelta los hombros.", "Ya van dos."))
        assertTrue(before.commonPrefixWith(after).endsWith("- AI: Suelta los hombros.\n"))
        val draft = JSONObject().put("text", "Uf").put("problem", "Too short.").put("instruction", "Again.")
        val corrected = LiveBrief.of(input("Vamos allá.").put("rejected_draft", draft))
        assertTrue(corrected.startsWith(LiveBrief.of(input("Vamos allá.")).substringBefore("\n\nNow say")))
        assertTrue(corrected.contains("rejected_draft: Uf\nits problem: Too short.\nAgain."))
    }

    @Test fun missingPartsAreLeftOutOrSaidPlainly() {
        val brief = LiveBrief.of(JSONObject().put("point", "Halfway.").put("hint", JSONObject.NULL))
        assertTrue(brief.contains("numbers: none"))
        assertFalse(brief.contains("hint:") || brief.contains("already_said") || brief.contains("null"))
    }
}
