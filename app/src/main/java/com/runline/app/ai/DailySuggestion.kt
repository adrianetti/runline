package com.runline.app.ai

import com.runline.app.core.SmartRunChoices
import com.runline.app.core.SmartRunSuggestion
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class DailySuggestion(
    val day: String,
    val zone: String,
    val attemptedAt: Long,
    val inputKey: String,
    val token: String,
    val choices: SmartRunChoices? = null,
    val attemptedDays: List<String> = listOf(day),
) {
    fun canAutomaticallyRequest(
        today: LocalDate,
        now: Long,
        timeZone: String,
    ): Boolean =
        today.toString() !in attemptedDays && today.toString() > day && now >= attemptedAt &&
            (zone == timeZone || now - attemptedAt >= 20 * 60 * 60_000L)

    fun json() =
        JSONObject()
            .put("version", VERSION)
            .put("day", day)
            .put("zone", zone)
            .put("attempted_at", attemptedAt)
            .put("input_key", inputKey)
            .put("token", token)
            .put("days", JSONArray(attemptedDays.takeLast(14)))
            .put("result", choices?.let(SmartRunMenu::json) ?: JSONObject.NULL)

    companion object {
        private const val VERSION = 2
        private const val SINGLE_RESULT_VERSION = 1

        fun parse(text: String): DailySuggestion {
            require(text.length <= 16000)
            val j = JSONObject(text)
            val version = j.getInt("version")
            require(version in SINGLE_RESULT_VERSION..VERSION)
            LocalDate.parse(j.getString("day"))
            val days = j.getJSONArray("days")
            require(days.length() in 1..14)
            return DailySuggestion(
                j.getString("day"),
                j.getString("zone"),
                j.getLong("attempted_at"),
                j.getString("input_key"),
                j.getString("token"),
                j.optJSONObject("result")?.takeIf { version == VERSION }?.let { SmartRunMenu.parse(it.toString()) },
                (0 until days.length()).map { days.getString(it).also(LocalDate::parse) },
            )
        }

        fun suggestionJson(s: SmartRunSuggestion) =
            JSONObject()
                .put("goal_type", s.goalType.name)
                .put("effort", s.effort.name)
                .put("target_distance_km", s.targetDistanceKm ?: JSONObject.NULL)
                .put("min_distance_km", s.minDistanceKm ?: JSONObject.NULL)
                .put("max_distance_km", s.maxDistanceKm ?: JSONObject.NULL)
                .put("pace_min_seconds_per_km", s.paceMinSecondsPerKm ?: JSONObject.NULL)
                .put("pace_max_seconds_per_km", s.paceMaxSecondsPerKm ?: JSONObject.NULL)
                .put("duration_minutes", s.durationMinutes ?: JSONObject.NULL)
                .put("rationale", s.rationale)
    }
}
