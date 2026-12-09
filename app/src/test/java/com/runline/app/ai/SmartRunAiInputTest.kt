package com.runline.app.ai

import com.runline.app.core.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SmartRunAiInputTest {
    private val today = LocalDate.of(2026, 11, 4)
    private val config = AiConfig(enabled = true)

    private fun run(
        id: String,
        day: LocalDate = today.minusDays(1),
    ): RunSession {
        val start =
            day
                .atTime(8, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        return RunSession(
            id,
            start,
            start + 1_800_000,
            1_800_000,
            (0..300).map { RunPoint(40.123456 + it * 10.0 / 111_195.0802, -3.123456, start + it * 6_000, 3f, 100.0) },
        )
    }

    private fun rest() =
        JSONObject()
            .put("goal_type", "REST")
            .put("effort", "RECOVERY")
            .put("target_distance_km", JSONObject.NULL)
            .put("min_distance_km", JSONObject.NULL)
            .put("max_distance_km", JSONObject.NULL)
            .put("pace_min_seconds_per_km", JSONObject.NULL)
            .put("pace_max_seconds_per_km", JSONObject.NULL)
            .put("duration_minutes", JSONObject.NULL)
            .put("rationale", "Keep recovery comfortable today.")

    private fun response(body: String) =
        AiHttpResponse(
            200,
            JSONObject()
                .put("stop_reason", "end_turn")
                .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", body)))
                .toString(),
        )

    private fun failure(
        reason: AiFailure.Reason,
        operation: () -> Unit,
    ) {
        try {
            operation()
            fail("Expected $reason")
        } catch (error: AiFailure) {
            assertEquals(reason, error.reason)
        }
    }

    @Test fun explicitRequestUsesSelectedModelAndCoordinateFreeConsentBoundedContext() {
        val runs = listOf(run("one"))
        val profile = RunnerProfile(RunningExperience.RETURNING, "PRIVATE preference", "PRIVATE health")
        val details: (String) -> ActivityDetails = { ActivityDetails("PRIVATE title", "PRIVATE notes", 8, photoIds = listOf("PRIVATE.jpg")) }
        val input = SmartRunAiInput.build(today, runs, details, profile = profile, goal = RunnerGoal("Half marathon in April"))
        var calls = 0
        val provider =
            AnthropicProvider(
                AiTransport { method, path, _, body, _ ->
                    calls++
                    assertEquals("POST", method)
                    assertEquals("/v1/messages", path)
                    val request = JSONObject(body!!)
                    assertEquals(config.reviewModel, request.getString("model"))
                    val envelope = request.getJSONObject("output_config").getJSONObject("format").getJSONObject("schema")
                    assertFalse(envelope.getBoolean("additionalProperties"))
                    assertEquals(
                        setOf("top_pick", "options"),
                        envelope
                            .getJSONObject("properties")
                            .keys()
                            .asSequence()
                            .toSet(),
                    )
                    val schema = envelope.getJSONObject("properties").getJSONObject("options").getJSONObject("items")
                    val names =
                        setOf(
                            "kind",
                            "intervals",
                            "goal_type",
                            "effort",
                            "target_distance_km",
                            "min_distance_km",
                            "max_distance_km",
                            "pace_min_seconds_per_km",
                            "pace_max_seconds_per_km",
                            "duration_minutes",
                            "rationale",
                        )
                    assertFalse(schema.getBoolean("additionalProperties"))
                    assertEquals(
                        names,
                        schema
                            .getJSONObject("properties")
                            .keys()
                            .asSequence()
                            .toSet(),
                    )
                    assertEquals(names, schema.getJSONArray("required").let { array -> (0 until array.length()).map { array.getString(it) }.toSet() })
                    val properties = schema.getJSONObject("properties")
                    assertEquals("string", properties.getJSONObject("effort").getString("type"))
                    assertEquals(
                        listOf("EASY", "RECOVERY", "STEADY"),
                        properties
                            .getJSONObject("effort")
                            .getJSONArray("enum")
                            .let { array -> (0 until array.length()).map { array.getString(it) } },
                    )
                    assertEquals(
                        listOf("integer", "null"),
                        properties
                            .getJSONObject("pace_min_seconds_per_km")
                            .getJSONArray("type")
                            .let { array -> (0 until array.length()).map { array.getString(it) } },
                    )
                    assertFalse(envelope.toString().contains("Half marathon"))
                    assertFalse(envelope.toString().contains("minimum"))
                    assertFalse(envelope.toString().contains("maxLength"))
                    assertTrue(request.getString("system").contains("For REST use effort EASY"))
                    assertTrue(request.getString("system").contains("Recorded history may be incomplete"))
                    assertFalse(body.contains("PRIVATE"))
                    assertFalse(body.contains("40.123456"))
                    assertFalse(body.contains("-3.123456"))
                    assertTrue(body.contains("Half marathon in April"))
                    response(MenuFixture.menu("REST", mapOf("REST" to rest())).toString())
                },
            )
        val choices = SmartRunAiInput.request(provider, "fake-key", config, "English", input)
        assertEquals(1, calls)
        assertEquals(SmartRunKind.REST, choices.topPick)
        assertEquals(SmartRunGoalType.REST, choices.option(SmartRunKind.REST)!!.goalType)
        assertEquals(SmartRunEffort.RECOVERY, choices.option(SmartRunKind.REST)!!.effort)
        assertEquals(SmartRunKind.entries.toSet(), choices.options.map { it.kind }.toSet())
        assertFalse(input.toString().contains("training_plan"))
        assertFalse(input.has("allowed_goal"))
        assertTrue(input.has("goal_format"))
        assertEquals(8, input.getJSONObject("coaching_context").getJSONObject("completed_training").getInt("last_recorded_effort_1_to_10"))
    }

    @Test fun runPausedOnSaturdayAndFinishedOnMondayCountsFromThePause() {
        val start =
            LocalDate
                .of(2026, 11, 14)
                .atTime(16, 26)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        val points = (0..470).map { RunPoint(37.17 + it * 15.0 / 111_195.0802, -3.6, start + it * 6_000L, 4f, 660.0) }
        val finishTap = start + 46 * 3_600_000L + 2 * 3_600_000L
        val paused = RunSession("saturday", start, finishTap, 2_820_000, points)
        val now = finishTap + 10 * 60_000L
        assertEquals(start + 2_820_000, paused.activityEndedAtMs)
        val hours = SmartRunAiInput.hoursSinceLastRun(listOf(paused), { ActivityDetails() }, now)!!
        assertEquals((now - start - 2_820_000) / 3_600_000.0, hours, 1e-9)
        assertTrue("hours=$hours", hours > 45)
        val input = SmartRunAiInput.build(LocalDate.of(2026, 11, 16), listOf(paused), { ActivityDetails() })
        assertEquals(
            java.time.Instant
                .ofEpochMilli(start + 2_820_000)
                .toString(),
            input.getString("last_completed_run_ended_at"),
        )
    }

    @Test fun activityEndKeepsMidRunPausesAndNeverLeavesTheRecordedSpan() {
        val start = 1_000_000L
        val points =
            (0..100).map { RunPoint(40.0 + it * 1e-4, -3.0, start + it * 6_000L, 4f, segment = 0) } +
                (0..100).map { RunPoint(40.02 + it * 1e-4, -3.0, start + 1_800_000 + it * 6_000L, 4f, segment = 1) }
        val run = RunSession("cafe", start, start + 2_405_000, 1_200_000, points)
        assertEquals(start + 2_400_000, run.activityEndedAtMs)
        assertEquals(start, RunSession("empty", start, start - 5, 0, emptyList()).activityEndedAtMs)
        assertEquals(start + 60_000, RunSession("no-fix", start, start + 9_000_000, 60_000, emptyList()).activityEndedAtMs)
        assertEquals(
            start + 30_000,
            RunSession(
                "clock",
                start,
                start + 30_000,
                60_000,
                listOf(RunPoint(40.0, -3.0, start + 99_000_000, 4f)),
            ).activityEndedAtMs,
        )
    }

    @Test fun providerDefaultMethodPreservesExistingFakesAndLocalValidation() {
        var calls = 0
        val provider =
            object : CoachAiProvider {
                override fun checkModel(
                    key: String,
                    model: String,
                ) = Unit

                override fun message(
                    key: String,
                    model: String,
                    system: String,
                    data: JSONObject,
                    maxTokens: Int,
                    timeoutMs: Int,
                ): String {
                    calls++
                    assertEquals(4096, maxTokens)
                    assertEquals(90_000, timeoutMs)
                    return MenuFixture.menu("REST", mapOf("REST" to rest().put("effort", "EASY"))).toString()
                }
            }
        assertEquals(
            SmartRunKind.REST,
            SmartRunAiInput
                .request(
                    provider,
                    "fake-key",
                    config,
                    "English",
                    JSONObject(),
                ).topPick,
        )
        assertEquals(1, calls)
    }

    @Test fun observedExtraFieldAndNullRestEffortRemainRejected() {
        val extraField = """{"goal_type":"DISTANCE","effort":"EASY","target_distance_km":6,"min_distance_km":4,"max_distance_km":8,"pace_min_seconds_per_km":360,"pace_max_seconds_per_km":420,"duration_minutes":null,"rationale":"You ran an easy 5 km yesterday and recent runs have all felt easy. A relaxed 6 km at a comfortable pace fits your half marathon aim and stays well within your recent running and load capacity.","rest_recommended":null}"""
        val nullEffort = """{"goal_type":"REST","effort":null,"target_distance_km":null,"min_distance_km":null,"max_distance_km":null,"pace_min_seconds_per_km":null,"pace_max_seconds_per_km":null,"duration_minutes":null,"rationale":"Ayer corriste 8,4 km con esfuerzo 8/10, bastante más duro que tus salidas habituales (3/10). Hoy descansar encaja bien y mantiene tu objetivo de media maratón con comodidad."}"""
        for ((kind, observed) in listOf("EASY" to extraField, "REST" to nullEffort)) {
            var calls = 0
            val provider =
                AnthropicProvider(
                    AiTransport { _, _, _, _, _ ->
                        calls++
                        response(MenuFixture.menu(kind, mapOf(kind to JSONObject(observed))).toString())
                    },
                )
            failure(AiFailure.Reason.RESPONSE) {
                SmartRunAiInput.request(provider, "fake-key", config, "English", JSONObject())
            }
            assertEquals(1, calls)
        }
        val validRest = JSONObject(nullEffort).put("effort", "EASY").toString()
        assertEquals(SmartRunGoalType.REST, SmartRunAiInput.parse(validRest).goalType)
    }

    @Test fun schemaCompliantShapeMustFitExistingManualGoalInputs() {
        var calls = 0
        val tooFar =
            rest()
                .put("goal_type", "DISTANCE")
                .put("effort", "EASY")
                .put("target_distance_km", 501)
                .put("min_distance_km", 490)
                .put("max_distance_km", 510)
        val provider =
            AnthropicProvider(
                AiTransport { _, _, _, body, _ ->
                    calls++
                    assertTrue(JSONObject(body!!).has("output_config"))
                    response(MenuFixture.menu(replaced = mapOf("EASY" to tooFar)).toString())
                },
            )
        failure(AiFailure.Reason.RESPONSE) {
            SmartRunAiInput.request(provider, "fake-key", config, "English", JSONObject())
        }
        assertEquals(1, calls)
    }

    @Test fun profileAndNotesRequireSeparateConsentAndRemainBounded() {
        val profile = RunnerProfile(RunningExperience.REGULAR, "p".repeat(900), "h".repeat(900), true)
        val input =
            SmartRunAiInput.build(
                today,
                listOf(run("one")),
                { ActivityDetails("t".repeat(900), "n".repeat(900), photoIds = listOf("DO_NOT_SEND_PHOTO")) },
                true,
                profile,
            )
        val context = input.getJSONObject("coaching_context")
        assertEquals(600, context.getJSONObject("runner_profile").getString("self_reported_health_notes").length)
        assertEquals(
            500,
            context
                .getJSONArray("recent_runs")
                .getJSONObject(0)
                .getString("user_notes")
                .length,
        )
        assertFalse(input.toString().contains("DO_NOT_SEND_PHOTO"))
    }

    @Test fun disabledOrAlreadyRevokedRequestNeverCallsProvider() {
        var calls = 0
        val provider =
            AnthropicProvider(
                AiTransport { _, _, _, _, _ ->
                    calls++
                    response(rest().toString())
                },
            )
        failure(AiFailure.Reason.DISABLED) { SmartRunAiInput.request(provider, "fake-key", AiConfig(), "English", JSONObject()) }
        failure(AiFailure.Reason.DISABLED) { SmartRunAiInput.request(provider, "fake-key", config, "English", JSONObject()) { false } }
        assertEquals(0, calls)
    }

    @Test fun inFlightPrivacyOrHistoryRevocationRejectsReturnedSuggestion() {
        var current = true
        var calls = 0
        val provider =
            AnthropicProvider(
                AiTransport { _, _, _, _, _ ->
                    calls++
                    current = false
                    response(rest().toString())
                },
            )
        failure(AiFailure.Reason.DISABLED) {
            SmartRunAiInput.request(provider, "fake-key", config, "English", JSONObject()) { current }
        }
        assertEquals(1, calls)
    }

    @Test fun unsafeStructuredOutputCannotSmuggleTargetsOrWorkoutPhases() {
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.parse(rest().put("phases", JSONArray()).toString()) }
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.parse(rest().put("target_distance_km", 10).toString()) }
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.parse(rest().put("effort", "ALL_OUT").toString()) }
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.parse(rest().put("duration_minutes", "20").toString()) }
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.parse(rest().put("rationale", "x".repeat(241)).toString()) }
    }

    @Test fun threeKmHistoryDoesNotClampAnAiChosenFiveKmProgression() {
        val runs = listOf(run("one"))
        val input = SmartRunAiInput.build(today, runs, { ActivityDetails(effort = 3) }, goal = RunnerGoal("Half marathon in April"))
        val json =
            rest()
                .put("goal_type", "DISTANCE")
                .put("effort", "EASY")
                .put("target_distance_km", 5)
                .put("min_distance_km", 4)
                .put("max_distance_km", 6)
                .put("rationale", "Build distance at a comfortable effort after your recent easy run.")
        var calls = 0
        val provider =
            AnthropicProvider(
                AiTransport { _, _, _, body, _ ->
                    calls++
                    val wire = JSONObject(JSONObject(body!!).getJSONArray("messages").getJSONObject(0).getString("content"))
                    assertFalse(wire.has("allowed_goal"))
                    assertFalse(wire.getJSONObject("goal_format").has("remaining_rolling_7_day_capacity_km"))
                    response(MenuFixture.menu(replaced = mapOf("EASY" to json)).toString())
                },
            )
        val result = SmartRunAiInput.request(provider, "fake-key", config, "English", input).option(SmartRunKind.EASY)!!
        assertEquals(1, calls)
        assertEquals(5.0, result.targetDistanceKm!!, 0.0)
        val applied = SmartRunGoal.toCoachConfig(result, CoachConfig())
        assertEquals(5.0, applied.distanceKm, 0.0)
        assertTrue(applied.isValid())
    }

    @Test fun responseValidationDoesNotHideAnotherHistoryDerivedPaceOrTimeCeiling() {
        val time =
            rest()
                .put("goal_type", "TIME")
                .put("effort", "EASY")
                .put("duration_minutes", 45)
                .put("pace_min_seconds_per_km", 360)
                .put("pace_max_seconds_per_km", 420)
        assertEquals(SmartRunGoalType.TIME, SmartRunAiInput.parse(time.toString()).goalType)
        val mixed =
            rest()
                .put("goal_type", "DISTANCE_TIME")
                .put("effort", "STEADY")
                .put("duration_minutes", 30)
                .put("target_distance_km", 5)
                .put("min_distance_km", 4.5)
                .put("max_distance_km", 5.5)
        assertEquals(SmartRunGoalType.DISTANCE_TIME, SmartRunAiInput.parse(mixed.toString()).goalType)
    }

    @Test fun malformedTruncatedAndFractionalPaceRepliesFailWithoutRetry() {
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.parse("{") }
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.parse(rest().put("pace_min_seconds_per_km", 300.5).toString()) }
        var calls = 0
        val provider =
            AnthropicProvider(
                AiTransport { _, _, _, _, _ ->
                    calls++
                    AiHttpResponse(
                        200,
                        """{"stop_reason":"max_tokens","content":[{"type":"text","text":"{}"}]}""",
                    )
                },
            )
        failure(AiFailure.Reason.RESPONSE) { SmartRunAiInput.request(provider, "fake-key", config, "English", JSONObject()) }
        assertEquals(1, calls)
    }

    @Test fun fingerprintIsStableForOrderingButChangesWithRelevantEffortGoalAndType() {
        val runs = listOf(run("one"), run("two", today.minusDays(3)))

        fun key(
            list: List<RunSession> = runs,
            effort: Int? = null,
            goal: String = "",
            type: ActivityType? = null,
        ) = SmartRunAiInput.key(SmartRunAiInput.build(today, list, { ActivityDetails(effort = effort, activityType = type) }, goal = RunnerGoal(goal)))
        val original = key()
        assertEquals(original, key(runs.reversed()))
        assertNotEquals(original, key(effort = 8))
        assertNotEquals(original, key(goal = "Run a half marathon"))
        assertNotEquals(original, key(type = ActivityType.WALK))
        assertNotEquals(original, key(list = emptyList()))
        assertTrue(original.matches(Regex("[0-9a-f]{64}")))
    }

    @Test fun setupFailureReleasesGateAndConcurrentActionsDoNotQueueCalls() {
        val gate = SmartRunRequestGate()
        try {
            gate.start { throw IllegalStateException("Synthetic setup failure") }
            fail()
        } catch (_: IllegalStateException) {
        }
        var submissions = 0
        assertTrue(gate.start { submissions++ })
        assertFalse(gate.start { submissions++ })
        assertEquals(1, submissions)
        gate.finished()
        assertTrue(gate.start { submissions++ })
        assertEquals(2, submissions)
        gate.finished()
    }
}
