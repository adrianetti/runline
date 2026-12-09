package com.runline.app.ai

import com.runline.app.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object SmartRunAiInput {
    private const val MAX_OPTION_TEXT = 8_000
    private const val SECONDS_PER_MINUTE = 60

    fun history(
        runs: List<RunSession>,
        details: (String) -> ActivityDetails,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<SmartRunHistoryRun> =
        runs
            .distinctBy { it.id }
            .mapNotNull { run ->
                val annotation = details(run.id)
                if ((annotation.activityType ?: run.activityType) != ActivityType.RUN || run.startedAtMs < 0 ||
                    run.endedAtMs < run.startedAtMs || run.activeDurationMs <= 0
                ) {
                    return@mapNotNull null
                }
                val distance = RunMetrics.distanceMeters(run.points) / 1000.0
                if (!distance.isFinite() || distance <= 0) return@mapNotNull null
                SmartRunHistoryRun(
                    Instant.ofEpochMilli(run.startedAtMs).atZone(zone).toLocalDate(),
                    distance,
                    run.id,
                    annotation.effort?.takeIf { it in 1..10 },
                    run.activeDurationMs,
                    RunMetrics.elevationGainMeters(run.withTrustedElevation().points),
                    run.startedAtMs,
                )
            }.sortedWith(compareBy<SmartRunHistoryRun> { it.date }.thenBy { it.startedAtMs }.thenBy { it.id })

    fun hoursSinceLastRun(
        runs: List<RunSession>,
        details: (String) -> ActivityDetails,
        nowMs: Long,
    ): Double? =
        runs
            .filter { (details(it.id).activityType ?: it.activityType) == ActivityType.RUN }
            .map { it.activityEndedAtMs }
            .filter { it <= nowMs }
            .maxOrNull()
            ?.let { (nowMs - it) / 3_600_000.0 }

    fun build(
        today: LocalDate,
        runs: List<RunSession>,
        details: (String) -> ActivityDetails,
        includeNotes: Boolean = false,
        profile: RunnerProfile = RunnerProfile(),
        goal: RunnerGoal = RunnerGoal(),
        insights: RunnerInsights? = null,
    ): JSONObject {
        val history = history(runs, details).filter { it.date <= today }
        val validIds = history.map { it.id }.toSet()
        val lastEnded = runs.filter { it.id in validIds }.maxOfOrNull { it.activityEndedAtMs }
        return JSONObject()
            .put("today", today.toString())
            .put("last_completed_run_ended_at", lastEnded?.let { Instant.ofEpochMilli(it).toString() } ?: JSONObject.NULL)
            .put(
                "coaching_context",
                AiCoachingContext.build(
                    today,
                    history = runs.filter { it.id in validIds },
                    details = details,
                    includeNotes = includeNotes,
                    profile = profile,
                    runnerGoal = goal,
                    insights = insights,
                ),
            ).put(
                "goal_format",
                JSONObject()
                    .put("types", JSONArray(listOf("REST", "DISTANCE", "TIME", "DISTANCE_TIME")))
                    .put("kinds", JSONArray(SmartRunKind.entries.map { it.name }))
                    .put("interval_repeats_range", range(IntervalPlan.REPEATS_RANGE))
                    .put("interval_fast_seconds_range", range(IntervalPlan.WORK_SECONDS_RANGE))
                    .put("interval_easy_seconds_range", range(IntervalPlan.RECOVERY_SECONDS_RANGE))
                    .put("interval_warmup_or_cooldown_minutes_range", range(0..IntervalPlan.EASY_SECONDS_RANGE.last / SECONDS_PER_MINUTE))
                    .put("distance_km_range", JSONArray(listOf(CoachConfig.DISTANCE_KM_RANGE.start, CoachConfig.DISTANCE_KM_RANGE.endInclusive)))
                    .put("duration_minutes_range", JSONArray(listOf(CoachConfig.DURATION_MINUTES_RANGE.start, CoachConfig.DURATION_MINUTES_RANGE.endInclusive)))
                    .put("pace_seconds_per_km_range", JSONArray(listOf(CoachConfig.PACE_SECONDS_RANGE.first, CoachConfig.PACE_SECONDS_RANGE.last)))
                    .put("scope", "Software input ranges shared with manual goals, not training limits or recommended targets. No history-based distance, time, pace or weekly-capacity ceiling is imposed."),
            )
    }

    private fun range(values: IntRange) = JSONArray(listOf(values.first, values.last))

    fun key(input: JSONObject): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(input.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }

    fun request(
        provider: CoachAiProvider,
        key: String,
        config: AiConfig,
        language: String,
        input: JSONObject,
        isCurrent: () -> Boolean = { true },
    ): SmartRunChoices {
        if (!config.isReady(key.isNotBlank()) || !isCurrent()) throw AiFailure(AiFailure.Reason.DISABLED)
        val text =
            provider.structuredMessage(
                key,
                config.reviewModel,
                SmartRunMenu.system(language),
                input,
                SmartRunMenu.schema(),
                SmartRunMenu.MAX_TOKENS,
                SmartRunMenu.TIMEOUT_MS,
            )
        if (!isCurrent()) throw AiFailure(AiFailure.Reason.DISABLED)
        return SmartRunMenu.parse(text)
    }

    fun parse(text: String): SmartRunSuggestion =
        try {
            require(text.length <= MAX_OPTION_TEXT)
            val suggestion = SmartRunOption.read(JSONObject(SmartRunMenu.unfenced(text)))
            require(SmartRunGoal.validate(suggestion))
            suggestion
        } catch (_: Exception) {
            throw AiFailure(AiFailure.Reason.RESPONSE)
        }
}
