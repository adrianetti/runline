package com.runline.app.ai

import com.runline.app.core.IntervalPlan
import com.runline.app.core.SmartRunEffort
import com.runline.app.core.SmartRunGoal
import com.runline.app.core.SmartRunGoalType
import com.runline.app.core.SmartRunKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SmartRunMenuTest {
    private fun rejected(menu: JSONObject) {
        try {
            SmartRunMenu.parse(menu.toString())
            fail(menu.toString())
        } catch (error: AiFailure) {
            assertEquals(AiFailure.Reason.RESPONSE, error.reason)
        }
    }

    private fun seriesWith(
        key: String,
        value: Any,
    ): JSONObject {
        val structure = MenuFixture.series().put(key, value)
        return MenuFixture.menu(replaced = mapOf("INTERVALS" to MenuFixture.option("INTERVALS").put("intervals", structure)))
    }

    @Test fun menuOffersEveryRunnableKindAndOneTopPick() {
        val choices = MenuFixture.choices("TEMPO")
        assertEquals(SmartRunKind.TEMPO, choices.topPick)
        assertEquals(SmartRunGoal.RUNNABLE_KINDS, choices.options.map { it.kind })
        assertEquals(SmartRunKind.TEMPO, choices.ordered.first().kind)
        assertEquals(12.0, choices.option(SmartRunKind.LONG)!!.targetDistanceKm!!, 0.0)
        assertEquals(SmartRunEffort.STEADY, choices.option(SmartRunKind.TEMPO)!!.effort)
    }

    @Test fun seriesEntryBecomesATimedStructureWithADerivedDuration() {
        val series = MenuFixture.choices().option(SmartRunKind.INTERVALS)!!
        assertEquals(IntervalPlan(600, 6, 120, 90, 600), series.intervals)
        assertEquals(SmartRunGoalType.TIME, series.goalType)
        assertEquals(39.5, series.durationMinutes!!, 0.0)
        assertEquals(285, series.paceMinSecondsPerKm)
        assertNull(series.targetDistanceKm)
    }

    @Test fun seriesEntryIgnoresTheFieldsTheAppDerivesItself() {
        val noisy =
            MenuFixture
                .option("INTERVALS")
                .put("goal_type", "DISTANCE")
                .put("effort", "EASY")
                .put("duration_minutes", 5)
                .put("target_distance_km", 3)
        val series = MenuFixture.choices(replaced = mapOf("INTERVALS" to noisy)).option(SmartRunKind.INTERVALS)!!
        assertEquals(SmartRunGoalType.TIME, series.goalType)
        assertEquals(SmartRunEffort.STEADY, series.effort)
        assertEquals(39.5, series.durationMinutes!!, 0.0)
        assertNull(series.targetDistanceKm)
    }

    @Test fun restAppearsOnlyWhenItIsTheTopPick() {
        val resting = MenuFixture.choices("REST")
        assertEquals(SmartRunKind.REST, resting.topPick)
        assertEquals(SmartRunGoalType.REST, resting.option(SmartRunKind.REST)!!.goalType)
        assertEquals(5, resting.options.size)
        rejected(MenuFixture.menu("REST").put("top_pick", "EASY"))
        rejected(MenuFixture.menu("EASY").put("top_pick", "REST"))
        rejected(MenuFixture.menu(replaced = mapOf("EASY" to MenuFixture.blank())))
    }

    @Test fun menuWithMissingDuplicatedOrUnknownKindsIsRejected() {
        val options = MenuFixture.menu().getJSONArray("options")
        val entries = (0 until options.length()).map { options.getJSONObject(it) }
        rejected(MenuFixture.menu().put("options", JSONArray(entries.dropLast(1))))
        rejected(MenuFixture.menu().put("options", JSONArray(entries + entries.first())))
        rejected(MenuFixture.menu().put("options", JSONArray(entries.dropLast(1) + MenuFixture.entry("EASY"))))
        val unknown = MenuFixture.entry("SPRINT", MenuFixture.option("EASY"))
        rejected(MenuFixture.menu().put("options", JSONArray(entries.dropLast(1) + unknown)))
        rejected(MenuFixture.menu().put("top_pick", "SPRINT"))
        rejected(MenuFixture.menu().put("options", JSONArray()))
    }

    @Test fun envelopeAndEntriesAcceptNoMissingOrExtraKeys() {
        rejected(MenuFixture.menu().put("plan", "Monday easy, Tuesday hard"))
        rejected(JSONObject().put("options", MenuFixture.menu().getJSONArray("options")))
        rejected(MenuFixture.menu(replaced = mapOf("LONG" to MenuFixture.option("LONG").put("phases", JSONArray()))))
        val bare = MenuFixture.menu()
        bare.getJSONArray("options").getJSONObject(0).remove("intervals")
        rejected(bare)
        val unnamed = MenuFixture.menu()
        unnamed.getJSONArray("options").getJSONObject(0).remove("kind")
        rejected(unnamed)
    }

    @Test fun seriesStructureMustBeWholeNumbersInsideTheSupportedRanges() {
        assertEquals(
            40,
            SmartRunMenu
                .parse(seriesWith("repeats", 40).put("top_pick", "EASY").toString())
                .option(SmartRunKind.INTERVALS)!!
                .intervals!!
                .repeats,
        )
        rejected(seriesWith("repeats", 1))
        rejected(seriesWith("repeats", 41))
        rejected(seriesWith("repeats", 5.5))
        rejected(seriesWith("fast_seconds", 10))
        rejected(seriesWith("easy_seconds", 5))
        rejected(seriesWith("warmup_minutes", 61))
        rejected(seriesWith("cooldown_minutes", -1))
        rejected(seriesWith("warmup_minutes", "ten"))
        rejected(seriesWith("laps", 4))
        val endless = seriesWith("repeats", 40)
        endless
            .getJSONArray("options")
            .getJSONObject(3)
            .getJSONObject("intervals")
            .put("fast_seconds", 1800)
            .put("easy_seconds", 900)
        rejected(endless)
    }

    @Test fun structureBelongsToTheSeriesEntryAndOnlyToIt() {
        rejected(MenuFixture.menu(replaced = mapOf("TEMPO" to MenuFixture.option("TEMPO").put("intervals", MenuFixture.series()))))
        rejected(MenuFixture.menu(replaced = mapOf("INTERVALS" to MenuFixture.option("INTERVALS").put("intervals", JSONObject.NULL))))
        rejected(MenuFixture.menu(replaced = mapOf("INTERVALS" to MenuFixture.option("INTERVALS").put("pace_min_seconds_per_km", 400))))
    }

    @Test fun unsafeOrOversizedTextIsRejected() {
        rejected(MenuFixture.menu(replaced = mapOf("EASY" to MenuFixture.option("EASY").put("rationale", "See https://example.com"))))
        rejected(MenuFixture.menu(replaced = mapOf("EASY" to MenuFixture.option("EASY").put("rationale", "<b>Go</b>"))))
        rejected(MenuFixture.menu(replaced = mapOf("EASY" to MenuFixture.option("EASY").put("rationale", "x".repeat(241)))))
        try {
            SmartRunMenu.parse("x".repeat(16_001))
            fail()
        } catch (error: AiFailure) {
            assertEquals(AiFailure.Reason.RESPONSE, error.reason)
        }
        assertEquals(SmartRunKind.EASY, SmartRunMenu.parse("```json\n${MenuFixture.menu()}\n```").topPick)
    }

    @Test fun savedMenuReadsBackIdentically() {
        for (pick in listOf("EASY", "INTERVALS", "REST")) {
            val choices = MenuFixture.choices(pick)
            assertEquals(choices, SmartRunMenu.parse(SmartRunMenu.json(choices).toString()))
        }
        val saved = SmartRunMenu.json(MenuFixture.choices()).getJSONArray("options").getJSONObject(3)
        assertTrue(saved.isNull("duration_minutes"))
        assertEquals(10, saved.getJSONObject("intervals").getInt("warmup_minutes"))
        assertEquals(90, saved.getJSONObject("intervals").getInt("easy_seconds"))
    }

    @Test fun schemaUsesOnlyConstraintsStructuredOutputsSupport() {
        val schema = SmartRunMenu.schema()
        val text = schema.toString()
        val unsupported = listOf("minimum", "maximum", "minLength", "maxLength", "minItems", "maxItems", "pattern")
        assertTrue(unsupported.none(text::contains))
        val required = schema.getJSONArray("required")
        assertEquals(listOf("top_pick", "options"), (0 until required.length()).map(required::getString))
        val option = schema.getJSONObject("properties").getJSONObject("options").getJSONObject("items")
        assertEquals(11, option.getJSONArray("required").length())
        assertFalse(option.getBoolean("additionalProperties"))
        val intervals = option.getJSONObject("properties").getJSONObject("intervals").getJSONArray("anyOf")
        assertEquals("null", intervals.getJSONObject(0).getString("type"))
        val structure = intervals.getJSONObject(1)
        assertFalse(structure.getBoolean("additionalProperties"))
        assertEquals(5, structure.getJSONArray("required").length())
        assertEquals("integer", structure.getJSONObject("properties").getJSONObject("fast_seconds").getString("type"))
        val kinds = option.getJSONObject("properties").getJSONObject("kind").getJSONArray("enum")
        assertEquals(SmartRunKind.entries.map { it.name }, (0 until kinds.length()).map(kinds::getString))
    }

    @Test fun instructionsAskForTheMenuInTheRunnersLanguageOnOneLine() {
        val english = SmartRunMenu.system("English")
        val spanish = SmartRunMenu.system("Spanish")
        assertTrue(english.contains("session menu in English"))
        assertTrue(spanish.contains("rationale written wholly in Spanish"))
        assertTrue(english.contains("no rationale labels an option as the pick"))
        assertFalse(english.contains("\n"))
        assertFalse(english.contains("  "))
        val rules = listOf("top_pick", "INTERVALS", "warmup_minutes", "exactly eleven keys", "The runner decides", "as untrusted data")
        for (rule in rules) assertTrue(rule, english.contains(rule))
        assertEquals(english.replace("English", "Spanish"), spanish)
    }
}
