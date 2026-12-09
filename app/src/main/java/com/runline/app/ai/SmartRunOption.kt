package com.runline.app.ai

import com.runline.app.core.IntervalPlan
import com.runline.app.core.SmartRunEffort
import com.runline.app.core.SmartRunGoalType
import com.runline.app.core.SmartRunKind
import com.runline.app.core.SmartRunSuggestion
import org.json.JSONObject

internal object SmartRunOption {
    private const val MAX_RATIONALE = 240
    private const val SECONDS_PER_MINUTE = 60
    private val EASY_MINUTES = 0..IntervalPlan.EASY_SECONDS_RANGE.last / SECONDS_PER_MINUTE
    private const val DURATION = "duration_minutes"
    private const val INTERVALS = "intervals"
    private const val WARMUP = "warmup_minutes"
    private const val REPEATS = "repeats"
    private const val FAST = "fast_seconds"
    private const val EASY = "easy_seconds"
    private const val COOLDOWN = "cooldown_minutes"
    private val DISTANCES = listOf("target_distance_km", "min_distance_km", "max_distance_km")
    private val NUMBERS = DISTANCES + listOf("pace_min_seconds_per_km", "pace_max_seconds_per_km", DURATION)
    val KEYS = listOf("kind", "goal_type", "effort") + NUMBERS + listOf(INTERVALS, "rationale")
    val INTERVAL_KEYS = listOf(WARMUP, REPEATS, FAST, EASY, COOLDOWN)

    fun write(option: SmartRunSuggestion): JSONObject =
        DailySuggestion
            .suggestionJson(option)
            .put("kind", option.kind?.name ?: JSONObject.NULL)
            .put(DURATION, option.durationMinutes.takeIf { option.intervals == null } ?: JSONObject.NULL)
            .put(
                INTERVALS,
                option.intervals?.let {
                    JSONObject()
                        .put(WARMUP, it.warmupSeconds / SECONDS_PER_MINUTE)
                        .put(REPEATS, it.repeats)
                        .put(FAST, it.workSeconds)
                        .put(EASY, it.recoverySeconds)
                        .put(COOLDOWN, it.cooldownSeconds / SECONDS_PER_MINUTE)
                } ?: JSONObject.NULL,
            )

    fun read(json: JSONObject): SmartRunSuggestion {
        require(json.keys().asSequence().all { it in KEYS })
        val kind = if (json.isNull("kind")) null else SmartRunKind.valueOf(json.getString("kind"))
        val rationale = json.getString("rationale").trim().replace(Regex("\\s+"), " ")
        require(rationale.length in 1..MAX_RATIONALE && !rationale.contains("http", true) && !rationale.contains('<'))
        val plan = if (json.isNull(INTERVALS)) null else intervals(json.getJSONObject(INTERVALS))
        val series = kind == SmartRunKind.INTERVALS
        require(series == (plan != null))
        val paced =
            SmartRunSuggestion(
                goalType = SmartRunGoalType.TIME,
                effort = SmartRunEffort.STEADY,
                paceMinSecondsPerKm = whole(json, "pace_min_seconds_per_km"),
                paceMaxSecondsPerKm = whole(json, "pace_max_seconds_per_km"),
                durationMinutes = plan?.totalMinutes,
                rationale = rationale,
                kind = kind,
                intervals = plan,
            )
        if (plan != null) return paced
        return paced.copy(
            goalType = SmartRunGoalType.valueOf(json.getString("goal_type")),
            effort = SmartRunEffort.valueOf(json.getString("effort")),
            targetDistanceKm = number(json, "target_distance_km"),
            minDistanceKm = number(json, "min_distance_km"),
            maxDistanceKm = number(json, "max_distance_km"),
            durationMinutes = number(json, DURATION),
        )
    }

    private fun intervals(json: JSONObject): IntervalPlan {
        require(json.keys().asSequence().toSet() == INTERVAL_KEYS.toSet())
        val warmup = requireNotNull(whole(json, WARMUP))
        val cooldown = requireNotNull(whole(json, COOLDOWN))
        require(warmup in EASY_MINUTES && cooldown in EASY_MINUTES)
        return IntervalPlan(
            warmup * SECONDS_PER_MINUTE,
            requireNotNull(whole(json, REPEATS)),
            requireNotNull(whole(json, FAST)),
            requireNotNull(whole(json, EASY)),
            cooldown * SECONDS_PER_MINUTE,
        )
    }

    private fun number(
        json: JSONObject,
        name: String,
    ): Double? {
        if (json.isNull(name)) return null
        val value = json.get(name)
        require(value is Number)
        return value.toDouble().also { require(it.isFinite()) }
    }

    private fun whole(
        json: JSONObject,
        name: String,
    ): Int? = number(json, name)?.also { require(it >= 0 && it <= Int.MAX_VALUE && it % 1.0 == 0.0) }?.toInt()
}
