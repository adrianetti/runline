package com.runline.app.ai

import com.runline.app.core.SmartRunChoices
import org.json.JSONArray
import org.json.JSONObject

object MenuFixture {
    private val runnable = listOf("EASY", "LONG", "TEMPO", "INTERVALS")

    fun blank(): JSONObject =
        JSONObject()
            .put("goal_type", "REST")
            .put("effort", "EASY")
            .put("target_distance_km", JSONObject.NULL)
            .put("min_distance_km", JSONObject.NULL)
            .put("max_distance_km", JSONObject.NULL)
            .put("pace_min_seconds_per_km", JSONObject.NULL)
            .put("pace_max_seconds_per_km", JSONObject.NULL)
            .put("duration_minutes", JSONObject.NULL)
            .put("rationale", "Fits the recent recorded pattern.")

    fun distance(
        target: Double,
        low: Double,
        high: Double,
    ): JSONObject =
        blank()
            .put("goal_type", "DISTANCE")
            .put("target_distance_km", target)
            .put("min_distance_km", low)
            .put("max_distance_km", high)

    fun series(): JSONObject =
        JSONObject()
            .put("warmup_minutes", 10)
            .put("repeats", 6)
            .put("fast_seconds", 120)
            .put("easy_seconds", 90)
            .put("cooldown_minutes", 10)

    fun option(kind: String): JSONObject =
        when (kind) {
            "EASY" -> distance(5.0, 4.0, 6.0)
            "LONG" -> distance(12.0, 10.0, 14.0)
            "TEMPO" -> blank().put("goal_type", "TIME").put("effort", "STEADY").put("duration_minutes", 30)
            "INTERVALS" -> intervals()
            else -> blank()
        }

    fun entry(
        kind: String,
        body: JSONObject = option(kind),
    ): JSONObject {
        val copy = JSONObject(body.toString())
        if (!copy.has("intervals")) copy.put("intervals", JSONObject.NULL)
        return copy.put("kind", kind)
    }

    fun menu(
        topPick: String = "EASY",
        replaced: Map<String, JSONObject> = emptyMap(),
    ): JSONObject {
        val kinds = runnable + listOfNotNull("REST".takeIf { topPick == it })
        return JSONObject()
            .put("top_pick", topPick)
            .put("options", JSONArray(kinds.map { entry(it, replaced[it] ?: option(it)) }))
    }

    fun choices(
        topPick: String = "EASY",
        replaced: Map<String, JSONObject> = emptyMap(),
    ): SmartRunChoices = SmartRunMenu.parse(menu(topPick, replaced).toString())

    private fun intervals(): JSONObject =
        blank()
            .put("goal_type", "TIME")
            .put("effort", "STEADY")
            .put("pace_min_seconds_per_km", 285)
            .put("pace_max_seconds_per_km", 300)
            .put("intervals", series())
}
